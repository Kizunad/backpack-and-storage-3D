package dev.kizuna.backpack3d.item;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.protobuf.Descriptors.FieldDescriptor;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;
import com.google.protobuf.TextFormat;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Size;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.AccessoryItem;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.ContainerItem;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.ItemEntry;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.ItemRegistry;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.ModelAsset;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.ModelRenderMode;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.ModelSounds;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.OptionalField;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.SlingSide;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.TorsoFit;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.WaistFit;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.WearableItem;

import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.CustomValue;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 附属模组以 protobuf 清单登记物品，规则与 config.toml 一致：带格式版本、整份校验后才注册、
 * 拒绝未知字段与重复 ID。两端必须在物品注册表冻结前登记相同清单。
 */
public final class ItemRegistrations {
    public static final int FORMAT_VERSION = 1;
    // fabric.mod.json 的 custom 字段，值为一个或多个模组内资源路径。
    public static final String CUSTOM_KEY = "bs3d:item_registries";
    public static final int MAX_REGISTRY_BYTES = 256 * 1024;
    public static final int MAX_STACK_COUNT = 64;
    private static final String TEXT_SUFFIX = ".txtpb";
    private static final String BINARY_SUFFIX = ".binpb";
    private static final Logger LOG = LoggerFactory.getLogger("bs3d/item-registry");
    private static final Map<Identifier, BundledModel> BUNDLED = new LinkedHashMap<>();

    private ItemRegistrations() {}

    /**
     * 附属在自己的 main 入口调用；返回按清单顺序注册的物品。source 仅用于错误定位。
     * 不带清单目录，因此不能声明 container.asset，随 JAR 分发模型请使用 registerResource。
     */
    public static Map<Identifier, Item> register(String source, ItemRegistry registry) {
        return register(source, registry, null);
    }

    public static Map<Identifier, Item> registerBinary(String source, byte[] bytes) {
        return register(source, parseBinary(source, bytes), null);
    }

    public static Map<Identifier, Item> registerText(String source, String text) {
        return register(source, parseText(source, text), null);
    }

    /** 读取模组 JAR 内的清单；.txtpb 为文本格式，.binpb 为二进制格式。 */
    /**
     * 只解析、只校验文本清单里的挂件，不登记物品：附属在单元测试里核对自己的清单（层、格、过滤、图标、剪辑），
     * 不需要启动加载器。挂件字段的校验与正式登记相同；模型资产、物品组件不在这里查。
     */
    public static Map<Identifier, AccessoryType> accessoryTypes(String source, String text) {
        ItemRegistry registry = parseText(source, text);
        Map<Identifier, AccessoryType> types = new LinkedHashMap<>();
        for (int index = 0; index < registry.getItemsCount(); index++) {
            ItemEntry entry = registry.getItems(index);
            if (entry.hasAccessory()) {
                String location = source + " items[" + index + "]";
                AccessoryType type = accessoryType(location, entry);
                if (types.put(type.id(), type) != null) {
                    throw new IllegalArgumentException(location + "：清单内重复物品 ID：" + type.id());
                }
            }
        }
        return Map.copyOf(types);
    }

    public static Map<Identifier, Item> registerResource(ModContainer mod, String path) {
        String source = mod.getMetadata().getId() + ":" + path;
        requireResourcePath(source, path);
        Path file = mod.findPath(path)
                .orElseThrow(() -> new IllegalArgumentException(source + "：模组内找不到清单文件"));
        return registerManifest(source, file);
    }

    /** 已随附属 JAR 登记的模型；客户端资源加载器读取，服务端不使用。 */
    public static List<BundledModel> bundledModels() {
        return List.copyOf(BUNDLED.values());
    }

    static Map<Identifier, Item> registerManifest(String source, Path file) {
        // 模型资产路径相对于清单所在目录，与 config.toml 相对于 config/bs3d 相同。
        try {
            requireLength(source, Files.size(file));
            byte[] bytes = Files.readAllBytes(file);
            ItemRegistry registry = file.toString().endsWith(BINARY_SUFFIX)
                    ? parseBinary(source, bytes)
                    : parseText(source, new String(bytes, StandardCharsets.UTF_8));
            return register(source, registry, file.toAbsolutePath().getParent());
        } catch (IOException failed) {
            throw new IllegalArgumentException(source + "：读取失败", failed);
        }
    }

    private static Map<Identifier, Item> register(String source, ItemRegistry registry, Path assetRoot) {
        // 先校验整份清单；任一条目失败都不注册任何物品，避免加载顺序留下半份目录。
        requireKnownFields(registry, source);
        List<Prepared> prepared = prepare(source, registry, assetRoot);
        var items = new LinkedHashMap<Identifier, Item>();
        for (Prepared entry : prepared) {
            items.put(entry.id(), registerEntry(entry));
            entry.bundled().forEach(bundled -> BUNDLED.put(bundled.model(), bundled));
        }
        LOG.info("{}：已注册 {} 个物品", source, items.size());
        return Map.copyOf(items);
    }

    private static ItemRegistry parseBinary(String source, byte[] bytes) {
        requireLength(source, bytes.length);
        try {
            return ItemRegistry.parseFrom(bytes);
        } catch (InvalidProtocolBufferException invalid) {
            throw new IllegalArgumentException(source + "：protobuf 解析失败", invalid);
        }
    }

    private static ItemRegistry parseText(String source, String text) {
        // 默认解析器拒绝未知字段和重复的非 repeated 字段，拼写错误会直接定位。
        requireLength(source, text.getBytes(StandardCharsets.UTF_8).length);
        var builder = ItemRegistry.newBuilder();
        try {
            TextFormat.getParser().merge(text, builder);
        } catch (TextFormat.ParseException invalid) {
            throw new IllegalArgumentException(source + "：" + invalid.getMessage(), invalid);
        }
        return builder.build();
    }

    static void discover() {
        // 按模组 ID 排序，保证两端和多次启动的注册顺序一致；清单错误直接中止启动。
        var mods = new ArrayList<>(FabricLoader.getInstance().getAllMods());
        mods.sort(Comparator.comparing(mod -> mod.getMetadata().getId()));
        for (ModContainer mod : mods) {
            if (!mod.getMetadata().containsCustomValue(CUSTOM_KEY)) {
                continue;
            }
            for (String path : customPaths(mod)) {
                registerResource(mod, path);
            }
        }
    }

    private static List<String> customPaths(ModContainer mod) {
        // 允许单个字符串或字符串数组，其他类型说明作者写错了字段。
        String location = mod.getMetadata().getId() + " 的 " + CUSTOM_KEY;
        CustomValue value = mod.getMetadata().getCustomValue(CUSTOM_KEY);
        if (value.getType() == CustomValue.CvType.STRING) {
            return List.of(value.getAsString());
        }
        if (value.getType() != CustomValue.CvType.ARRAY) {
            throw new IllegalArgumentException(location + " 必须为字符串或字符串数组");
        }
        var paths = new ArrayList<String>();
        for (CustomValue element : value.getAsArray()) {
            if (element.getType() != CustomValue.CvType.STRING) {
                throw new IllegalArgumentException(location + " 只能包含字符串");
            }
            paths.add(element.getAsString());
        }
        return paths;
    }

    static List<Prepared> prepare(String source, ItemRegistry registry, Path assetRoot) {
        // 校验阶段只读注册表，不注册声音、物品或元数据。
        if (registry.getVersion() != FORMAT_VERSION) {
            throw new IllegalArgumentException(source + "：version 必须为 " + FORMAT_VERSION);
        }
        var prepared = new ArrayList<Prepared>();
        var identities = new HashSet<Identifier>();
        var models = new HashSet<Identifier>();
        for (int index = 0; index < registry.getItemsCount(); index++) {
            String location = source + " items[" + index + "]";
            Prepared entry = prepareEntry(location, registry.getItems(index), assetRoot);
            if (!identities.add(entry.id())) {
                throw new IllegalArgumentException(location + "：清单内重复物品 ID：" + entry.id());
            }
            // 同一模型只能由一个条目提供资产；其他共用外观的物品省略 asset 即可。
            for (BundledModel bundled : entry.bundled()) {
                if (BUNDLED.containsKey(bundled.model()) || !models.add(bundled.model())) {
                    throw new IllegalArgumentException(location + "：模型资产重复登记：" + bundled.model());
                }
            }
            prepared.add(entry);
        }
        return List.copyOf(prepared);
    }

    private static Prepared prepareEntry(String location, ItemEntry entry, Path assetRoot) {
        Identifier id = identifier(location, "id", entry.getId());
        if (id.getNamespace().equals(Identifier.DEFAULT_NAMESPACE)) {
            throw new IllegalArgumentException(location + "：id 不能使用 minecraft 命名空间");
        }
        if (BuiltInRegistries.ITEM.containsKey(id)) {
            throw new IllegalArgumentException(location + "：物品 ID 已被注册：" + id);
        }
        // 省略 creative_tab 时进入 bs3d 专属物品栏；显式写别的栏则只进那个栏。
        Identifier tab;
        if (entry.getHiddenFromCreative()) {
            if (!entry.getCreativeTab().isEmpty()) {
                throw new IllegalArgumentException(location + "：hidden_from_creative 和 creative_tab 不能同时写");
            }
            tab = null;
        } else if (entry.getCreativeTab().isEmpty()) {
            tab = ContainerItems.TAB.identifier();
        } else {
            tab = identifier(location, "creative_tab", entry.getCreativeTab());
        }
        var optional = optionalFields(location, entry.getOptionalFieldsList());
        var bundled = new ArrayList<BundledModel>();
        BundledModel own = prepareKind(location, entry, assetRoot);
        if (own != null) {
            bundled.add(own);
        }
        for (var variant : entry.getWearable().getVariantsList()) {
            if (variant.hasAsset()) {
                bundled.add(bundledModel(
                        location, "wearable.variants", variant.getModel(), variant.getAsset(), assetRoot));
            }
        }
        return new Prepared(id, entry, optional, tab, List.copyOf(bundled));
    }

    private static BundledModel prepareKind(String location, ItemEntry entry, Path assetRoot) {
        // 每种物品只校验自己的契约；资源检查完成后才允许整份清单进入注册阶段。
        BundledModel bundled = null;
        switch (entry.getKindCase()) {
            case PLAIN -> {
                int maxCount = entry.getPlain().getMaxCount();
                if (maxCount > MAX_STACK_COUNT) {
                    throw new IllegalArgumentException(location + "：plain.max_count 必须为 0..64");
                }
            }
            case CONTAINER -> {
                requireContainer(location, entry.getContainer());
                if (entry.getContainer().hasAsset()) {
                    bundled = bundledModel(
                            location,
                            "container",
                            entry.getContainer().getModel(),
                            entry.getContainer().getAsset(),
                            assetRoot);
                }
            }
            case WEARABLE -> {
                requireWearable(location, entry.getWearable());
                if (entry.getWearable().hasAsset()) {
                    bundled = bundledModel(
                            location,
                            "wearable",
                            entry.getWearable().getModel(),
                            entry.getWearable().getAsset(),
                            assetRoot);
                }
            }
            case ACCESSORY -> {
                accessoryType(location, entry);
                if (entry.getAccessory().hasAsset()) {
                    bundled = bundledModel(
                            location,
                            "accessory",
                            entry.getAccessory().getModel(),
                            entry.getAccessory().getAsset(),
                            assetRoot);
                }
            }
            default -> throw new IllegalArgumentException(
                    location + "：必须指定 plain、container、wearable 或 accessory");
        }
        return bundled;
    }

    private static void requireContainer(
            String location, ContainerItem container) {
        // 与 ContainerItems.register 的约束一致，并提前报告字段位置。
        if (container.getTitle().isBlank()) {
            throw new IllegalArgumentException(location + "：container.title 必须为非空字符串");
        }
        identifier(location, "container.model", container.getModel());
        requireSize(location, "container.inside", container.hasInside(), container.getInside());
        requireSize(location, "container.outside", container.hasOutside(), container.getOutside());
        var mounts = new HashSet<Mount>();
        for (Mount mount : container.getMountsList()) {
            if (mount == Mount.MOUNT_DEFAULT || mount == Mount.UNRECOGNIZED) {
                throw new IllegalArgumentException(location + "：container.mounts 含无效挂点");
            }
            if (!mounts.add(mount)) {
                throw new IllegalArgumentException(location + "：container.mounts 重复挂点：" + mount);
            }
        }
        WaistFit fit = container.getWaistFit();
        if (fit == WaistFit.UNRECOGNIZED) {
            throw new IllegalArgumentException(location + "：container.waist_fit 未知");
        }
        if (fit == WaistFit.WAIST_FIT_RING && !mounts.contains(Mount.WAIST_RIGHT_FRONT)) {
            throw new IllegalArgumentException(location + "：container.waist_fit 为整圈腰带时 mounts 必须含腰部挂点");
        }
        TorsoFit torsoFit = container.getTorsoFit();
        if (torsoFit == TorsoFit.UNRECOGNIZED) {
            throw new IllegalArgumentException(location + "：container.torso_fit 未知");
        }
        if (torsoFit == TorsoFit.TORSO_FIT_SLING
                && !container.getMountsList().equals(List.of(Mount.TORSO_FRONT))) {
            throw new IllegalArgumentException(location + "：container.torso_fit 为斜挎时 mounts 只能是 TORSO_FRONT");
        }
        SlingSide side = container.getSlingSide();
        if (side == SlingSide.UNRECOGNIZED) {
            throw new IllegalArgumentException(location + "：container.sling_side 未知");
        }
        if (side != SlingSide.SLING_SIDE_NONE && torsoFit != TorsoFit.TORSO_FIT_SLING) {
            throw new IllegalArgumentException(location + "：container.sling_side 只能和斜挎一起写");
        }
    }

    private static void requireWearable(String location, WearableItem wearable) {
        if (wearable.getTitle().isBlank()) {
            throw new IllegalArgumentException(location + "：wearable.title 必须为非空字符串");
        }
        identifier(location, "wearable.model", wearable.getModel());
        WearableLayers.validate(wearable.getSlotsList());
        waistHang(wearable);
        for (var variant : wearable.getVariantsList()) {
            if (!wearable.hasWaistHang()) {
                throw new IllegalArgumentException(location + "：wearable.variants 只能和 waist_hang 一起写");
            }
            identifier(location, "wearable.variants.model", variant.getModel());
        }
    }

    private static WaistHangs.Hang waistHang(WearableItem wearable) {
        if (!wearable.hasWaistHang()) {
            return null;
        }
        var hang = wearable.getWaistHang();
        return new WaistHangs.Hang(hang.getAngle(), hang.getAlternateAngle());
    }

    static AccessoryType accessoryType(String location, ItemEntry entry) {
        // 层、格、过滤、颜色、动作和肌肉都在 AccessoryType 里校验，错误补上清单位置。
        AccessoryItem accessory = entry.getAccessory();
        var offsetWithPack = accessory.hasOffsetWithPack()
                ? accessory.getOffsetWithPack()
                : accessory.getBinding().getOffset();
        try {
            return new AccessoryType(
                    Identifier.parse(entry.getId()),
                    accessory.getTitle(),
                    accessory.getModel(),
                    accessory.getBinding(),
                    offsetWithPack,
                    accessory.getSlotsList(),
                    AccessoryType.color(location, accessory.getColor()),
                    accessory.getIcon(),
                    accessory.getDrawTicks(),
                    accessory.getDrawAnimation(),
                    accessory.getDrawMusclesList(),
                    false,
                    accessory.hasRotationWithPack() ? accessory.getRotationWithPack() : null,
                    accessory.hasBesideSling() ? accessory.getBesideSling() : null,
                    accessory.getStowAnimation(),
                    accessory.getStowTicks(),
                    accessory.getWornUse(),
                    accessory.hasOtherSide() ? accessory.getOtherSide() : null);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException(location + "：accessory 不合法：" + invalid.getMessage(), invalid);
        }
    }

    private static BundledModel bundledModel(
            String location,
            String kind,
            String model,
            ModelAsset asset,
            Path root) {
        // 启动时只确认文件存在且位于清单目录内；几何、贴图和音频由客户端加载时校验。
        if (root == null) {
            throw new IllegalArgumentException(
                    location + "：" + kind + ".asset 只能在模组清单文件中声明，请使用 registerResource");
        }
        if (asset.getMode() == ModelRenderMode.UNRECOGNIZED) {
            throw new IllegalArgumentException(location + "：未知模型渲染模式");
        }
        Path file = bundledPath(location, kind + ".asset.file", root, asset.getFile(), ".bbmodel");
        var sounds = new LinkedHashMap<ContainerSounds.Action, Path>();
        ModelSounds configured = asset.getSounds();
        String soundLocation = location + "：" + kind + ".asset.sounds";
        putSound(soundLocation, root, sounds, ContainerSounds.Action.OPEN, configured.getOpen());
        putSound(soundLocation, root, sounds, ContainerSounds.Action.CLOSE, configured.getClose());
        putSound(soundLocation, root, sounds, ContainerSounds.Action.PLACE, configured.getPlace());
        putSound(soundLocation, root, sounds, ContainerSounds.Action.PICKUP, configured.getPickup());
        putSound(soundLocation, root, sounds, ContainerSounds.Action.TOUCH, configured.getTouch());
        String openAnimation = null;
        if (asset.hasOpenAnimation()) {
            openAnimation = asset.getOpenAnimation();
        }
        String closeAnimation = null;
        if (asset.hasCloseAnimation()) {
            closeAnimation = asset.getCloseAnimation();
        }
        return new BundledModel(
                identifier(location, kind + ".model", model),
                location,
                root,
                file,
                openAnimation,
                closeAnimation,
                Map.copyOf(sounds),
                asset.getMode());
    }

    private static void putSound(
            String location,
            Path root,
            Map<ContainerSounds.Action, Path> sounds,
            ContainerSounds.Action action,
            String value) {
        if (!value.isEmpty()) {
            String field = action.key();
            sounds.put(action, bundledPath(location, field, root, value, ".ogg"));
        }
    }

    private static Path bundledPath(
            String location, String field, Path root, String value, String suffix) {
        Path file;
        try {
            file = ResourcePaths.local(root, value, suffix);
        } catch (IOException | IllegalArgumentException invalid) {
            throw new IllegalArgumentException(location + "：" + field + " " + invalid.getMessage(), invalid);
        }
        if (!Files.isRegularFile(file)) {
            throw new IllegalArgumentException(location + "：" + field + " 指向的文件不存在：" + value);
        }
        return file;
    }

    private static void requireSize(String location, String field, boolean present, Size size) {
        if (!present || size.getWidth() < 1 || size.getHeight() < 1 || size.getDepth() < 1) {
            throw new IllegalArgumentException(location + "：" + field + " 的宽、高、深必须为正整数");
        }
    }

    private static Map<Identifier, JsonObject> optionalFields(
            String location, List<OptionalField> fields) {
        // JSON 只检查为对象；字段含义、单位与回退由对应附属负责。
        var optional = new LinkedHashMap<Identifier, JsonObject>();
        for (OptionalField field : fields) {
            Identifier id = identifier(location, "optional_fields.id", field.getId());
            JsonObject value;
            try {
                var parsed = JsonParser.parseString(field.getJson());
                if (!parsed.isJsonObject()) {
                    throw new IllegalArgumentException(location + "：optional_fields " + id + " 必须为 JSON 对象");
                }
                value = parsed.getAsJsonObject();
            } catch (JsonParseException invalid) {
                throw new IllegalArgumentException(location + "：optional_fields " + id + " 不是合法 JSON", invalid);
            }
            if (optional.put(id, value) != null) {
                throw new IllegalArgumentException(location + "：optional_fields 重复字段：" + id);
            }
        }
        return Map.copyOf(optional);
    }

    private static Item registerEntry(Prepared prepared) {
        ItemEntry entry = prepared.entry();
        Item item;
        if (entry.hasContainer()) {
            var container = entry.getContainer();
            var definition = new ContainerItems.Definition(
                    prepared.id(),
                    container.getTitle(),
                    container.getModel(),
                    container.getInside(),
                    container.getOutside(),
                    container.getMountsList(),
                    container.getWaistFit(),
                    container.getTorsoFit(),
                    container.getSlingSide());
            item = ContainerItems.register(
                    definition,
                    entry.getDescriptionTranslationKey(),
                    prepared.optional());
        } else if (entry.hasWearable()) {
            var wearable = entry.getWearable();
            var definition = new WearableItems.Definition(
                    prepared.id(), wearable.getTitle(), wearable.getModel(), wearable.getSlotsList(),
                    wearable.getExcludesList(), waistHang(wearable),
                    wearable.getVariantsList().stream().map(variant -> variant.getModel()).toList());
            item = WearableItems.register(
                    definition,
                    entry.getDescriptionTranslationKey(),
                    prepared.optional());
        } else if (entry.hasAccessory()) {
            item = AccessoryItems.register(
                    accessoryType(prepared.id().toString(), entry),
                    entry.getDescriptionTranslationKey(),
                    prepared.optional());
        } else {
            int maxCount = entry.getPlain().getMaxCount();
            ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, prepared.id());
            var settings = new Item.Properties().setId(key).stacksTo(maxCount == 0 ? MAX_STACK_COUNT : maxCount);
            item = Registry.register(BuiltInRegistries.ITEM, key, new Item(settings));
            ItemMetadata.register(item, entry.getDescriptionTranslationKey(), prepared.optional());
        }
        Item registered = item;
        if (prepared.tab() != null) {
            CreativeModeTabEvents.modifyOutputEvent(ResourceKey.create(Registries.CREATIVE_MODE_TAB, prepared.tab()))
                    .register(entries -> entries.accept(registered));
        }
        return item;
    }

    private static Identifier identifier(String location, String field, String value) {
        // 与 config.toml 相同，必须写完整命名空间，不接受旧短名称。
        Identifier id = value.contains(":") ? Identifier.tryParse(value) : null;
        if (id == null) {
            throw new IllegalArgumentException(location + "：" + field + " 必须为 namespace:path：" + value);
        }
        return id;
    }

    private static void requireKnownFields(Message message, String location) {
        // 二进制清单的未知字段会被 protobuf 保留，这里与文本格式、TOML 一样直接拒绝。
        if (!message.getUnknownFields().asMap().isEmpty()) {
            throw new IllegalArgumentException(location + "：含未知字段，请使用匹配版本的 item_registry.proto");
        }
        for (Map.Entry<FieldDescriptor, Object> field : message.getAllFields().entrySet()) {
            if (field.getKey().getJavaType() != FieldDescriptor.JavaType.MESSAGE) {
                continue;
            }
            if (field.getKey().isRepeated()) {
                for (Object element : (List<?>) field.getValue()) {
                    requireKnownFields((Message) element, location);
                }
            } else {
                requireKnownFields((Message) field.getValue(), location);
            }
        }
        // 未知枚举值在 proto3 中保留为 UNRECOGNIZED，由挂点校验报告。
    }

    private static void requireLength(String source, long bytes) {
        if (bytes > MAX_REGISTRY_BYTES) {
            throw new IllegalArgumentException(source + "：清单超过 256 KiB");
        }
    }

    private static void requireResourcePath(String source, String path) {
        // 只读取模组自身资源，禁止绝对路径、反斜杠和路径穿越。
        List<String> parts = Arrays.asList(path.split("/"));
        if (path.isEmpty()
                || path.startsWith("/")
                || path.contains("\\")
                || parts.contains("..")
                || !(path.endsWith(TEXT_SUFFIX) || path.endsWith(BINARY_SUFFIX))) {
            throw new IllegalArgumentException(
                    source + "：清单路径必须为模组内相对路径，并以 .txtpb 或 .binpb 结尾");
        }
    }

    record Prepared(
            Identifier id,
            ItemEntry entry,
            Map<Identifier, JsonObject> optional,
            // 条目所在的创造模式物品栏；清单省略时为 ContainerItems.TAB，hidden_from_creative 时为 null（不进任何栏）。
            Identifier tab,
            // 随 JAR 分发的模型资产，没有时为空；换用模型也在里面。
            List<BundledModel> bundled) {}

    /** 随附属 JAR 分发的模型，路径已校验并解析为清单所在文件系统内的绝对路径。 */
    public record BundledModel(
            // 对应 ContainerItem.model，与 config.toml 的模型 ID 同一命名空间。
            Identifier model,
            // 声明位置，用于日志定位。
            String source,
            // 清单所在目录；外部贴图的 relative_path 也不能越过它。
            Path root,
            Path file,
            // null 表示自动寻找 open/close，空字符串表示禁用。
            String openAnimation,
            String closeAnimation,
            Map<ContainerSounds.Action, Path> sounds,
            ModelRenderMode mode) {
        public BundledModel(
                Identifier model,
                String source,
                Path root,
                Path file,
                String openAnimation,
                String closeAnimation,
                Map<ContainerSounds.Action, Path> sounds) {
            this(model, source, root, file, openAnimation, closeAnimation, sounds,
                    ModelRenderMode.MODEL_RENDER_MODE_DEFAULT);
        }
    }
}

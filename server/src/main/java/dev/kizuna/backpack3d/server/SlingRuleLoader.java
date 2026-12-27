package dev.kizuna.backpack3d.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.kizuna.backpack3d.item.AccessoryType;
import dev.kizuna.backpack3d.item.SlingRules;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotFilter;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotSpec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WearableOffset;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WearableRotation;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WearableSlot;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 读取数据包 data/&lt;命名空间&gt;/bs3d/slings/*.json：命中的物品不用另做挂件，直接挂到身上。
 * 任一文件出错整份不换，保留上一次的规则。
 */
public final class SlingRuleLoader implements ResourceManagerReloadListener {
    public static final String DIRECTORY = "bs3d/slings";
    private static final int AXES = 3;

    @Override
    public void onResourceManagerReload(ResourceManager resources) {
        var files = resources.listResources(DIRECTORY, id -> id.getPath().endsWith(".json"));
        var entries = new ArrayList<>(files.entrySet());
        entries.sort(Map.Entry.comparingByKey());
        List<SlingRules.Rule> loaded = new ArrayList<>();
        for (var entry : entries) {
            loaded.add(read(entry.getKey(), entry.getValue()));
        }
        SlingRules.replace(loaded);
    }

    private static SlingRules.Rule read(Identifier file, Resource resource) {
        try (var reader = resource.openAsReader()) {
            JsonObject json = GsonHelper.convertToJsonObject(JsonParser.parseReader(reader), "直挂规则");
            return parse(file, json);
        } catch (IOException | JsonParseException | IllegalArgumentException failure) {
            throw new IllegalArgumentException("无法加载直挂规则 " + file + "：" + failure.getMessage(), failure);
        }
    }

    /** 文件 ID 去掉目录和后缀，作为规则 ID。 */
    public static SlingRules.Rule parse(Identifier file, JsonObject json) {
        String path = file.getPath();
        Identifier id = Identifier.fromNamespaceAndPath(file.getNamespace(),
                path.substring(DIRECTORY.length() + 1, path.length() - ".json".length()));
        boolean byItem = json.has("item");
        if (byItem == json.has("tag")) {
            throw new IllegalArgumentException("item 与 tag 必须恰好写一个");
        }
        var filter = QuickSlotFilter.newBuilder();
        Predicate<ItemStack> matches;
        if (byItem) {
            Identifier itemId = identifier(json, "item");
            Item item = BuiltInRegistries.ITEM.getOptional(itemId)
                    .orElseThrow(() -> new IllegalArgumentException("item 未注册：" + itemId));
            filter.setItem(itemId.toString());
            matches = stack -> stack.is(item);
        } else {
            Identifier tagId = identifier(json, "tag");
            TagKey<Item> tag = TagKey.create(Registries.ITEM, tagId);
            filter.setTag(tagId.toString());
            matches = stack -> stack.is(tag);
        }
        JsonObject binding = GsonHelper.getAsJsonObject(json, "binding");
        WearableOffset offset = offset(binding, "offset");
        WearableOffset withPack = offset;
        if (json.has("offset_with_pack")) {
            withPack = offset(json, "offset_with_pack");
        }
        var slot = WearableSlot.newBuilder()
                .setLayer(GsonHelper.getAsString(binding, "layer"))
                .setBone(GsonHelper.getAsString(binding, "bone"))
                .setOffset(offset);
        if (binding.has("rotation")) {
            float[] degrees = triple(binding, "rotation");
            slot.setRotation(WearableRotation.newBuilder().setX(degrees[0]).setY(degrees[1]).setZ(degrees[2]));
        }
        WearableRotation rotationWithPack = null;
        if (json.has("rotation_with_pack")) {
            float[] degrees = triple(json, "rotation_with_pack");
            rotationWithPack = WearableRotation.newBuilder().setX(degrees[0]).setY(degrees[1]).setZ(degrees[2]).build();
        }
        List<String> muscles = new ArrayList<>();
        for (var muscle : GsonHelper.getAsJsonArray(json, "draw_muscles")) {
            muscles.add(GsonHelper.convertToString(muscle, "draw_muscles"));
        }
        var type = new AccessoryType(
                id,
                id.toString(),
                "",
                slot.build(),
                withPack,
                List.of(QuickSlotSpec.newBuilder().setFilter(filter).build()),
                AccessoryType.color(id.toString(), GsonHelper.getAsString(json, "color")),
                GsonHelper.getAsString(json, "icon"),
                GsonHelper.getAsInt(json, "draw_ticks"),
                GsonHelper.getAsString(json, "draw_animation"),
                muscles,
                true,
                rotationWithPack,
                null,
                GsonHelper.getAsString(json, "stow_animation", ""),
                GsonHelper.getAsInt(json, "stow_ticks", 0),
                false,
                null);
        return new SlingRules.Rule(type, matches);
    }

    private static WearableOffset offset(JsonObject json, String field) {
        // 偏移写成 [x, y, z]，单位为方块；省略为零。
        if (!json.has(field)) {
            return WearableOffset.getDefaultInstance();
        }
        float[] values = triple(json, field);
        return WearableOffset.newBuilder().setX(values[0]).setY(values[1]).setZ(values[2]).build();
    }

    /** [x, y, z] 三个数；偏移单位为方块，旋转单位为度。 */
    private static float[] triple(JsonObject json, String field) {
        JsonArray values = GsonHelper.getAsJsonArray(json, field);
        if (values.size() != AXES) {
            throw new IllegalArgumentException(field + " 必须为 [x, y, z]");
        }
        return new float[] {
            GsonHelper.convertToFloat(values.get(0), field + ".x"),
            GsonHelper.convertToFloat(values.get(1), field + ".y"),
            GsonHelper.convertToFloat(values.get(2), field + ".z")};
    }

    private static Identifier identifier(JsonObject json, String field) {
        String value = GsonHelper.getAsString(json, field);
        Identifier id = value.contains(":") ? Identifier.tryParse(value) : null;
        if (id == null) {
            throw new IllegalArgumentException(field + " 必须为 namespace:path：" + value);
        }
        return id;
    }
}

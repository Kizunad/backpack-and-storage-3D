package dev.kizuna.backpack3d.item;

import com.google.gson.JsonObject;
import dev.kizuna.backpack3d.protocol.Messages;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.AccessoryContents;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.AccessorySlot;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * 登记挂件：真实、不可堆叠、带实例 UUID 的物品。格内物品存在挂件物品的 custom_data 里，
 * 所以脱下、收进容器、死亡掉落时内容都跟着挂件走。
 */
public final class AccessoryItems {
    private static final String DATA_KEY = "bs3d_accessory";
    private static final String ID_KEY = "id";
    private static final String CONTENTS_KEY = "contents";
    private static final Map<Item, AccessoryType> TYPES = new LinkedHashMap<>();

    private AccessoryItems() {}

    public static Item register(AccessoryType type, String descriptionTranslationKey,
                                Map<Identifier, JsonObject> optional) {
        // 注册表冻结前由两端共用清单调用；层、格和过滤条件不接受客户端改写。
        if (type.sling()) {
            throw new IllegalArgumentException("直挂规则不能注册成物品：" + type.id());
        }
        if (BuiltInRegistries.ITEM.containsKey(type.id())) {
            throw new IllegalArgumentException("挂件物品重复注册：" + type.id());
        }
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, type.id());
        Item item = Registry.register(BuiltInRegistries.ITEM, key, new AccessoryItem(key));
        TYPES.put(item, type);
        ItemMetadata.register(item, new ItemMetadata(descriptionTranslationKey, optional));
        return item;
    }

    public static Map<Item, AccessoryType> types() {
        return Map.copyOf(TYPES);
    }

    /** 登记挂件的类型；直挂物品不算，见 {@link #type}。 */
    public static AccessoryType definition(ItemStack stack) {
        return TYPES.get(stack.getItem());
    }

    /** 能挂到身上的类型：登记挂件，或命中直挂规则的物品。 */
    public static AccessoryType type(ItemStack stack) {
        AccessoryType registered = definition(stack);
        if (registered != null) {
            return registered;
        }
        return SlingRules.match(stack);
    }

    public static ItemStack create(Identifier type) {
        ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.getValue(type));
        if (definition(stack) == null) {
            throw new IllegalArgumentException("未注册的挂件：" + type);
        }
        initializeStack(stack);
        return stack;
    }

    public static void initializeStack(ItemStack stack) {
        // 只为全新挂件分配身份；已有但损坏的数据在读取时报告，不静默重建。
        if (definition(stack) == null || custom(stack).contains(DATA_KEY)) {
            return;
        }
        CompoundTag data = new CompoundTag();
        data.store(ID_KEY, UUIDUtil.CODEC, UUID.randomUUID());
        data.putByteArray(CONTENTS_KEY, AccessoryContents.getDefaultInstance().toByteArray());
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> root.put(DATA_KEY, data));
    }

    public static String identity(ItemStack stack) {
        var id = data(stack).flatMap(value -> value.read(ID_KEY, UUIDUtil.CODEC));
        if (id.isEmpty()) {
            throw new IllegalArgumentException("挂件缺少有效身份");
        }
        return id.get().toString();
    }

    /** 各格内容，长度等于类型声明的格数，空格为空栈。损坏或不合过滤的内容直接拒绝。 */
    public static List<ItemStack> contents(ItemStack stack, HolderLookup.Provider registries) {
        AccessoryType type = definition(stack);
        if (type == null) {
            throw new IllegalArgumentException("不是登记挂件");
        }
        identity(stack);
        byte[] bytes = data(stack).flatMap(value -> value.getByteArray(CONTENTS_KEY))
                .orElseThrow(() -> new IllegalArgumentException("挂件内容字段缺失或类型错误"));
        AccessoryContents stored;
        try {
            stored = AccessoryContents.parseFrom(bytes);
        } catch (com.google.protobuf.InvalidProtocolBufferException invalid) {
            throw new IllegalArgumentException("挂件内容损坏", invalid);
        }
        List<ItemStack> slots = new ArrayList<>();
        for (int index = 0; index < type.slots().size(); index++) {
            slots.add(ItemStack.EMPTY);
        }
        for (AccessorySlot slot : stored.getSlotsList()) {
            int index = slot.getIndex();
            if (index >= slots.size() || !slots.get(index).isEmpty()) {
                throw new IllegalArgumentException("挂件格序号越界或重复");
            }
            ItemStack content = StackCodec.decode(slot.getStackNbt(), registries);
            var spec = type.slots().get(index);
            if (content.isEmpty() || !QuickSlots.accepts(spec, content)
                    || content.getCount() > QuickSlots.capacity(spec, content)) {
                throw new IllegalArgumentException("挂件格内物品不合这一格");
            }
            slots.set(index, content);
        }
        return slots;
    }

    /** 写回全部格；只改传入的候选栈，身份不变。 */
    public static void setContents(ItemStack stack, List<ItemStack> slots, HolderLookup.Provider registries) {
        identity(stack);
        var contents = AccessoryContents.newBuilder();
        for (int index = 0; index < slots.size(); index++) {
            ItemStack content = slots.get(index);
            if (!content.isEmpty()) {
                contents.addSlots(AccessorySlot.newBuilder()
                        .setIndex(index)
                        .setStackNbt(StackCodec.encode(content, registries)));
            }
        }
        byte[] bytes = contents.build().toByteArray();
        if (bytes.length > Messages.MAX_SAVE_BYTES) {
            throw new IllegalArgumentException("挂件内容超过大小限制");
        }
        CustomData.update(DataComponents.CUSTOM_DATA, stack,
                root -> root.getCompound(DATA_KEY).orElseThrow().putByteArray(CONTENTS_KEY, bytes));
    }

    private static CompoundTag custom(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    private static Optional<CompoundTag> data(ItemStack stack) {
        return custom(stack).getCompound(DATA_KEY);
    }

    private static final class AccessoryItem extends Item {
        AccessoryItem(ResourceKey<Item> key) {
            super(new Item.Properties().setId(key).stacksTo(1));
        }

        @Override
        public void inventoryTick(ItemStack stack, ServerLevel level, Entity owner, EquipmentSlot slot) {
            initializeStack(stack);
        }
    }
}

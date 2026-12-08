package dev.kizuna.backpack3d.item;

import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotFilter;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotSpec;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;

/** 快捷格的过滤与容量；清单校验、转移和主手写回共用同一份判断。 */
public final class QuickSlots {
    public static final int MAX_SLOTS = 9;
    public static final int MAX_COUNT = 64;

    private QuickSlots() {}

    public static void validate(String location, QuickSlotSpec spec) {
        // 标签与物品可能由后加载的模组提供，只查写法；数据组件在注册阶段已经齐全，要求存在。
        QuickSlotFilter filter = spec.getFilter();
        switch (filter.getKindCase()) {
            case TAG -> identifier(location, "filter.tag", filter.getTag());
            case ITEM -> identifier(location, "filter.item", filter.getItem());
            case COMPONENT -> {
                Identifier id = identifier(location, "filter.component", filter.getComponent());
                if (!BuiltInRegistries.DATA_COMPONENT_TYPE.containsKey(id)) {
                    throw new IllegalArgumentException(location + "：filter.component 未注册：" + id);
                }
            }
            default -> throw new IllegalArgumentException(location + "：filter 必须指定 tag、item 或 component");
        }
        if (spec.getMaxCount() > MAX_COUNT) {
            throw new IllegalArgumentException(location + "：max_count 必须为 0.." + MAX_COUNT);
        }
        if (!spec.getOutline().isEmpty()) {
            identifier(location, "outline", spec.getOutline());
        }
    }

    public static boolean accepts(QuickSlotSpec spec, ItemStack stack) {
        // 容器、穿戴物和挂件有自己的身份与位置规则，不能塞进快捷格。
        if (stack.isEmpty()) {
            return true;
        }
        if (ContainerItems.definition(stack) != null
                || WearableItems.definition(stack) != null
                || AccessoryItems.definition(stack) != null) {
            return false;
        }
        QuickSlotFilter filter = spec.getFilter();
        return switch (filter.getKindCase()) {
            case TAG -> stack.is(TagKey.create(Registries.ITEM, Identifier.parse(filter.getTag())));
            case ITEM -> BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(Identifier.parse(filter.getItem()));
            case COMPONENT -> {
                var type = BuiltInRegistries.DATA_COMPONENT_TYPE.getValue(Identifier.parse(filter.getComponent()));
                yield type != null && stack.has(type);
            }
            default -> false;
        };
    }

    /** 这一格最多放几件这种物品。 */
    public static int capacity(QuickSlotSpec spec, ItemStack stack) {
        int own = stack.getMaxStackSize();
        if (spec.getMaxCount() == 0) {
            return own;
        }
        return Math.min(own, spec.getMaxCount());
    }

    /** 整栈能否放进这一格；不允许只放一部分。 */
    public static boolean fits(QuickSlotSpec spec, ItemStack held, ItemStack incoming) {
        if (incoming.isEmpty() || !accepts(spec, incoming)) {
            return false;
        }
        if (held.isEmpty()) {
            return incoming.getCount() <= capacity(spec, incoming);
        }
        return ItemStack.isSameItemSameComponents(held, incoming)
                && held.getCount() + incoming.getCount() <= capacity(spec, held);
    }

    private static Identifier identifier(String location, String field, String value) {
        Identifier id = value.contains(":") ? Identifier.tryParse(value) : null;
        if (id == null) {
            throw new IllegalArgumentException(location + "：" + field + " 必须为 namespace:path：" + value);
        }
        return id;
    }
}

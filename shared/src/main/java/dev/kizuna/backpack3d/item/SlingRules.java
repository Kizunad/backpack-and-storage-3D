package dev.kizuna.backpack3d.item;

import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotFilter;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotSpec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WearableOffset;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WearableSlot;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * 直挂规则：命中的物品不用另做挂件，直接挂到身上，自身就是一个快捷格（例如背上的弓）。
 * 规则由数据包 data/&lt;命名空间&gt;/bs3d/slings/*.json 提供，服务端重载时整份替换。
 */
public final class SlingRules {
    private static final String RETAINED_BONE = "chest";
    private static final int RETAINED_COLOR = 0xA0A0A0;
    private static final int RETAINED_DRAW_TICKS = 10;
    private static final String RETAINED_MUSCLE = "arm";
    private static volatile List<Rule> rules = List.of();

    private SlingRules() {}

    public static void replace(List<Rule> loaded) {
        rules = List.copyOf(loaded);
    }

    public static List<Rule> rules() {
        return rules;
    }

    /** 第一条命中的规则；按规则 ID 排序，结果稳定。挂件、容器和穿戴物从不命中。 */
    public static AccessoryType match(ItemStack stack) {
        if (stack.isEmpty() || stack.getCount() != 1
                || ContainerItems.definition(stack) != null
                || WearableItems.definition(stack) != null
                || AccessoryItems.definition(stack) != null) {
            return null;
        }
        for (Rule rule : rules) {
            if (rule.matches().test(stack)) {
                return rule.type();
            }
        }
        return null;
    }

    /**
     * 规则已被数据包撤掉、身上却还挂着的物品：照存档的层留着，只为让存档读得进来、玩家能取下。
     * 不进新的穿戴，也不提供取用动作以外的展示信息。
     */
    public static AccessoryType retained(ItemStack stack, String layer) {
        if (!AccessoryLayers.contains(layer)) {
            throw new IllegalArgumentException("直挂物品的挂件层无效：" + layer);
        }
        Identifier item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        var slot = QuickSlotSpec.newBuilder()
                .setFilter(QuickSlotFilter.newBuilder().setItem(item.toString()))
                .build();
        return new AccessoryType(
                Identifier.fromNamespaceAndPath("bs3d", "retained_sling"),
                stack.getHoverName().getString(),
                "",
                WearableSlot.newBuilder().setLayer(layer).setBone(RETAINED_BONE).build(),
                WearableOffset.getDefaultInstance(),
                List.of(slot),
                RETAINED_COLOR,
                "bs3d:retained_sling",
                RETAINED_DRAW_TICKS,
                "bs3d:retained_sling",
                List.of(RETAINED_MUSCLE),
                true);
    }

    /** matches 判断物品是否命中；type 的唯一一格描述物品自己。 */
    public record Rule(AccessoryType type, Predicate<ItemStack> matches) {
        public Rule {
            if (!type.sling()) {
                throw new IllegalArgumentException("直挂规则必须声明为直挂类型");
            }
        }
    }
}

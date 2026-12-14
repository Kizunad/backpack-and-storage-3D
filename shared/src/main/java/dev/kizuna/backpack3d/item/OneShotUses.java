package dev.kizuna.backpack3d.item;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 挂件栏里「选中就用一次」的东西：吃的、喝的（带可食用组件），以及别的附属登记进标签 {@code bs3d:one_shot_use} 的物品
 * （例如医疗附属的布条、绷带，右键自己挑伤处）。到手后服务端替玩家按一次右键，用完、用不了或被打断都收回。
 * 登记的物品要能只凭一次右键开始使用，不需要再对着什么点。
 */
public final class OneShotUses {
    public static final TagKey<Item> TAG =
            TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("bs3d", "one_shot_use"));

    private OneShotUses() {}

    public static boolean oneShot(ItemStack stack) {
        return !stack.isEmpty() && (stack.has(DataComponents.CONSUMABLE) || stack.is(TAG));
    }
}

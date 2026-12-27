package dev.kizuna.backpack3d.hand;

import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * 挂件栏此刻选中的那一格。
 *
 * @param accessoryId 挂件实例 ID
 * @param type 登记挂件的物品类型；直挂物品是物品本身的 ID
 * @param layer 挂件层
 * @param index 格序，从 0 起
 * @param stack 格内物品的副本；空格为空，还没到手时也照给格里的东西
 * @param hand 用哪只手；worn_use 的挂件是戴着它的那只
 * @param wornUse 戴在手臂上用，手里不画东西
 * @param ready 已经到手、也没在收回，此刻能用
 */
public record SelectedAccessory(String accessoryId, Identifier type, String layer, int index, ItemStack stack,
                                InteractionHand hand, boolean wornUse, boolean ready) {}

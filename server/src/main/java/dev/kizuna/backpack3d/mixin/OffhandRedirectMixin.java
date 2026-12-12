package dev.kizuna.backpack3d.mixin;

import dev.kizuna.backpack3d.hand.HeldHands;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 副手重定向，两端共用：主手拿不住、用副手从挂件取东西时，副手的读写（拿在手里、用、渲染、同步给别人）
 * 都落到挂件格上。按槽号读写原版背包（Inventory.getItem(40)、界面里的副手格）不经过这里，原版副手格里的东西原地不动。
 */
@Mixin(LivingEntity.class)
public abstract class OffhandRedirectMixin {
    @Inject(method = "getItemBySlot", at = @At("HEAD"), cancellable = true)
    private void bs3d$offhand(EquipmentSlot slot, CallbackInfoReturnable<ItemStack> callback) {
        if (slot == EquipmentSlot.OFFHAND && (Object) this instanceof Player player) {
            var hand = HeldHands.of(player, InteractionHand.OFF_HAND);
            if (hand != null) {
                callback.setReturnValue(hand.held());
            }
        }
    }

    @Inject(method = "setItemSlot", at = @At("HEAD"), cancellable = true)
    private void bs3d$setOffhand(EquipmentSlot slot, ItemStack stack, CallbackInfo callback) {
        if (slot == EquipmentSlot.OFFHAND && (Object) this instanceof Player player) {
            var hand = HeldHands.of(player, InteractionHand.OFF_HAND);
            if (hand != null) {
                hand.set(stack);
                callback.cancel();
            }
        }
    }
}

package dev.kizuna.backpack3d.mixin;

import dev.kizuna.backpack3d.hand.HeldHands;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 主手重定向，两端共用：挂件栏激活时，主手的读、写和 Q 丢出都落到挂件格上。
 * 按槽号读写原版栏（getItem、setItem）不受影响，别的模组直接读原版选中格读到的仍是原版那格。
 */
@Mixin(Inventory.class)
public abstract class SelectedItemMixin {
    @Shadow @Final public Player player;

    @Inject(method = "getSelectedItem", at = @At("HEAD"), cancellable = true)
    private void bs3d$held(CallbackInfoReturnable<ItemStack> callback) {
        var hand = HeldHands.of(player);
        if (hand != null) {
            callback.setReturnValue(hand.held());
        }
    }

    @Inject(method = "setSelectedItem", at = @At("HEAD"), cancellable = true)
    private void bs3d$set(ItemStack stack, CallbackInfoReturnable<ItemStack> callback) {
        var hand = HeldHands.of(player);
        if (hand != null) {
            callback.setReturnValue(hand.set(stack));
        }
    }

    @Inject(method = "removeFromSelected", at = @At("HEAD"), cancellable = true)
    private void bs3d$remove(boolean all, CallbackInfoReturnable<ItemStack> callback) {
        var hand = HeldHands.of(player);
        if (hand != null) {
            callback.setReturnValue(hand.remove(all));
        }
    }
}

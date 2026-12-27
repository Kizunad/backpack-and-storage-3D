package dev.kizuna.backpack3d.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.kizuna.backpack3d.client.HiddenHands;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 第一人称：用着戴在手臂上的东西时，那只手当空手画。 */
@Mixin(ItemInHandRenderer.class)
public abstract class HiddenHandFirstPersonMixin {
    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;getMainHandItem()Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack bs3d$mainHand(ItemStack held) {
        return bs3d$shown(held, InteractionHand.MAIN_HAND);
    }

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;getOffhandItem()Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack bs3d$offHand(ItemStack held) {
        return bs3d$shown(held, InteractionHand.OFF_HAND);
    }

    private static ItemStack bs3d$shown(ItemStack held, InteractionHand hand) {
        return HiddenHands.hidden(Minecraft.getInstance().player, hand) ? ItemStack.EMPTY : held;
    }
}

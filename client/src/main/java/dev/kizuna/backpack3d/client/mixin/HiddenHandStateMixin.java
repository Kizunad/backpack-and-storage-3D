package dev.kizuna.backpack3d.client.mixin;

import dev.kizuna.backpack3d.client.HiddenHands;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 第三人称快照：用着戴在手臂上的东西时，那只手里当空的画。PA 的人物也从这份快照取手持物。 */
@Mixin(ArmedEntityRenderState.class)
public abstract class HiddenHandStateMixin {
    @Inject(method = "extractArmedEntityRenderState", at = @At("TAIL"))
    private static void bs3d$hideWornUse(LivingEntity entity, ArmedEntityRenderState state, ItemModelResolver resolver,
                                         float partialTick, CallbackInfo callback) {
        if (HiddenHands.hidden(entity, HumanoidArm.RIGHT)) {
            state.rightHandItemState.clear();
            state.rightHandItemStack = ItemStack.EMPTY;
        }
        if (HiddenHands.hidden(entity, HumanoidArm.LEFT)) {
            state.leftHandItemState.clear();
            state.leftHandItemStack = ItemStack.EMPTY;
        }
    }
}

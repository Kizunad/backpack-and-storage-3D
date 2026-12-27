package dev.kizuna.backpack3d.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.kizuna.backpack3d.client.HiddenHands;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 手里不画东西的那条手臂也不摆持物的姿势。 */
@Mixin(AvatarRenderer.class)
public abstract class HiddenHandPoseMixin {
    @ModifyReturnValue(method = "getArmPose(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/world/entity/HumanoidArm;)"
            + "Lnet/minecraft/client/model/HumanoidModel$ArmPose;", at = @At("RETURN"))
    private static HumanoidModel.ArmPose bs3d$emptyPose(HumanoidModel.ArmPose pose, Avatar avatar, HumanoidArm arm) {
        return HiddenHands.hidden(avatar, arm) ? HumanoidModel.ArmPose.EMPTY : pose;
    }
}

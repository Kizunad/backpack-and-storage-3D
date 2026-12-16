package dev.kizuna.backpack3d.clienttest.mixin;

import dev.kizuna.backpack3d.clienttest.CloseCamera;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 拍特写用：镜头实体仍是玩家（第三人称，玩家照常画出来），只把镜头的位置和朝向换成指定值。 */
@Mixin(Camera.class)
public abstract class CloseCameraMixin {
    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void bs3dTest$closeUp(float partialTick, CallbackInfo ci) {
        CloseCamera.Pose pose = CloseCamera.pose;
        if (pose != null) {
            setRotation(pose.yaw(), pose.pitch());
            setPosition(pose.x(), pose.y(), pose.z());
        }
    }
}

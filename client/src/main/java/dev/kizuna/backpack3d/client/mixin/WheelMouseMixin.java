package dev.kizuna.backpack3d.client.mixin;

import dev.kizuna.backpack3d.client.AccessoryWheel;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 挂件轮盘开着时，转视角的鼠标移动交给轮盘当光标，视角不动。 */
@Mixin(MouseHandler.class)
public abstract class WheelMouseMixin {
    @Shadow private double accumulatedDX;
    @Shadow private double accumulatedDY;

    @Inject(method = "turnPlayer", at = @At("HEAD"), cancellable = true)
    private void bs3d$wheel(double movementTime, CallbackInfo callback) {
        AccessoryWheel wheel = AccessoryWheel.instance();
        if (wheel == null || !wheel.isOpen()) {
            return;
        }
        wheel.move(accumulatedDX, accumulatedDY);
        accumulatedDX = 0;
        accumulatedDY = 0;
        callback.cancel();
    }
}

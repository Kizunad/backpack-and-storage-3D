package dev.kizuna.backpack3d.clienttest.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 无头环境里窗口拿不到焦点，三维页每刻都会按失焦撤销拖动。
 * 合并实拍的一次拖动跨很多刻，所以只在那一段里当窗口有焦点；别的场景不受影响。
 */
@Mixin(Minecraft.class)
public abstract class WindowFocusMixin {
    @Inject(method = "isWindowActive", at = @At("HEAD"), cancellable = true)
    private void bs3dTest$focused(CallbackInfoReturnable<Boolean> result) {
        if ("merge".equals(System.getProperty("bs3d.clienttest"))) {
            result.setReturnValue(true);
        }
    }
}

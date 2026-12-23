package dev.kizuna.backpack3d.client.mixin;

import dev.kizuna.backpack3d.client.WornLayers;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 取渲染快照时把生物身上的装备外观挂上去；提交阶段只看快照，不再回世界里找实体。 */
@Mixin(LivingEntityRenderer.class)
public abstract class NpcAppearanceExtractMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;"
            + "Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V", at = @At("TAIL"))
    private void bs3d$npcAppearance(LivingEntity entity, LivingEntityRenderState state, float partialTick,
                                    CallbackInfo callback) {
        WornLayers.extract(entity, state);
    }
}

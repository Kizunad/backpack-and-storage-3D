package dev.kizuna.backpack3d.client.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.kizuna.backpack3d.client.ClientHeldHand;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 挂件轮盘选中吃的、喝的时，服务端替玩家开始用；玩家没按着右键，原版客户端下一刻就会发「松手」把它打断。
 * 这次使用是轮盘发起的，不需要按住右键，所以这一刻不松手，用完或被服务端打断时照常结束。
 */
@Mixin(Minecraft.class)
public abstract class OneShotUseMixin {
    @WrapWithCondition(method = "handleKeybinds", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;releaseUsingItem(Lnet/minecraft/world/entity/player/Player;)V"))
    private boolean bs3d$keepOneShot(MultiPlayerGameMode gameMode, Player player) {
        return !ClientHeldHand.oneShotInUse(player);
    }
}

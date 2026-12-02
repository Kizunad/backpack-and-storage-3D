package dev.kizuna.backpack3d.mixin;

import dev.kizuna.backpack3d.server.DeathDrops;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
public abstract class PlayerDeathMixin {
    @Inject(method = "dropEquipment", at = @At("HEAD"), cancellable = true)
    private void bs3d$dropWorn(ServerLevel level, CallbackInfo callback) {
        // 在原版清空背包之前落地：地面日志里的玩家文件仍带着原版槽位，崩溃恢复时不会少一份也不会多一份。
        if ((Object) this instanceof ServerPlayer player && !DeathDrops.drop(player, level)) {
            callback.cancel();
        }
    }
}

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
    @Inject(method = "dropEquipment", at = @At("HEAD"))
    private void bs3d$dropWorn(ServerLevel level, CallbackInfo callback) {
        // 在原版清空背包之前落地身体装备；和原版掉落一样只改内存，随这位玩家下一次保存一起落盘。
        if ((Object) this instanceof ServerPlayer player) {
            DeathDrops.drop(player, level);
        }
    }
}

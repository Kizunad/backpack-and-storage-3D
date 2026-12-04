package dev.kizuna.backpack3d.mixin;

import dev.kizuna.backpack3d.server.GroundInventory;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.PlayerDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerDataStorage.class)
public abstract class PlayerSaveMixin {
    @Inject(method = "save", at = @At("HEAD"), cancellable = true)
    private void bs3d$journalDeathDrops(Player player, CallbackInfo callback) {
        // 自动存档、下线、停服都从这里写玩家文件。死亡落下的地面包还没落盘时，先把它和这份玩家文件
        // 同一笔写进地面日志；写不进去就这次不写玩家文件，磁盘两边都留在死前。
        if (player instanceof ServerPlayer server && !GroundInventory.beforePlayerSave(server)) {
            callback.cancel();
        }
    }
}

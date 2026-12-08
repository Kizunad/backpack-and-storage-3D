package dev.kizuna.backpack3d.mixin;

import dev.kizuna.backpack3d.server.HeldRedirect;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** F 键和副手交换：挂件栏激活时按挂件格的过滤整笔交换或拒绝，不走原版的两步写入。 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class OffhandSwapMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    private void bs3d$swap(ServerboundPlayerActionPacket packet, CallbackInfo callback) {
        if (packet.getAction() != ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND) {
            return;
        }
        // 与原版第一行相同：不在主线程时转交主线程，这里抛出的异常由网络层照常吞掉。
        PacketUtils.ensureRunningOnSameThread(packet, (ServerGamePacketListenerImpl) (Object) this, player.level());
        if (player.isSpectator() || !HeldRedirect.active(player)) {
            return;
        }
        player.resetLastActionTime();
        HeldRedirect.swapOffhand(player);
        callback.cancel();
    }
}

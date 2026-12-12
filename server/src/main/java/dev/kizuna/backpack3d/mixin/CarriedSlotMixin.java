package dev.kizuna.backpack3d.mixin;

import dev.kizuna.backpack3d.server.HeldRedirect;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 原版换格（数字键、滚轮）：手里拿着挂件里的东西时先收回挂件，再照原版换到那一格。 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class CarriedSlotMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleSetCarriedItem", at = @At("HEAD"))
    private void bs3d$retract(ServerboundSetCarriedItemPacket packet, CallbackInfo callback) {
        // 与原版第一行相同：不在主线程时转交主线程。
        PacketUtils.ensureRunningOnSameThread(packet, (ServerGamePacketListenerImpl) (Object) this, player.level());
        if (HeldRedirect.active(player)) {
            HeldRedirect.switchBar(player, false, null);
        }
    }
}

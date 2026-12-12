package dev.kizuna.backpack3d.server;

import dev.kizuna.backpack3d.api.AccessoryDraw;
import dev.kizuna.backpack3d.api.AccessoryDraw.Draw;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;

/** 每位玩家正在取用的那一格；不存档，重新登录时选中格里的东西直接在手上。 */
final class AccessoryDraws {
    // 重生会换玩家对象，旧对象上的取用随它一起丢掉。
    private static final Map<ServerPlayer, Pending> PENDING = new WeakHashMap<>();

    private AccessoryDraws() {}

    private record Pending(QuickSlotRef ref, Draw draw, int readyAt) {}

    static void register() {
        // 东西还没到手：主手是空的，不让这几刻当空手打出去。
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                player instanceof ServerPlayer server && drawing(server) ? InteractionResult.FAIL : InteractionResult.PASS);
    }

    /** 选中格此刻还没到手。 */
    static boolean drawing(ServerPlayer player) {
        Pending pending = PENDING.get(player);
        return pending != null && pending.ref.equals(HeldRedirect.selected(player));
    }

    /** 主手刚换到另一格（或切回原版栏，draw 为 null）：先收掉上一次，再开始这一次。 */
    static void start(ServerPlayer player, QuickSlotRef ref, Draw draw) {
        cancel(player);
        var handler = AccessoryDraw.handler();
        if (draw == null || draw.stack().isEmpty() || handler == null) {
            return;
        }
        int ticks = handler.begin(player, draw);
        if (ticks > 0) {
            PENDING.put(player, new Pending(ref, draw, player.level().getServer().getTickCount() + ticks));
        }
    }

    /** 每刻末：到点就到手；选中格变了、格空了、挂件离身或人死了就取消。 */
    static void tick(ServerPlayer player) {
        Pending pending = PENDING.get(player);
        if (pending == null) {
            return;
        }
        if (!player.isAlive() || !pending.ref.equals(HeldRedirect.selected(player))
                || HeldRedirect.content(player, pending.ref).isEmpty()) {
            cancel(player);
        } else if (player.level().getServer().getTickCount() >= pending.readyAt) {
            PENDING.remove(player);
        }
    }

    private static void cancel(ServerPlayer player) {
        Pending pending = PENDING.remove(player);
        if (pending != null) {
            AccessoryDraw.handler().cancelled(player, pending.draw);
        }
    }
}

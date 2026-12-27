package dev.kizuna.backpack3d.server;

import dev.kizuna.backpack3d.api.AccessoryDraw;
import dev.kizuna.backpack3d.api.AccessoryDraw.Draw;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;

/**
 * 每位玩家正在取用或收回的那一格；不存档，重新登录时选中格里的东西直接在手上。
 *
 * <p>取用途中东西还在挂件里、手是空的。收回途中反过来：东西仍在手里，挂件栏照旧激活，到点才切回原版栏。
 * 收的时候被打、出手、用东西、换格，都在这一刻末尾立刻收完，不卡手也不掉东西；拿正在收的这件起一式，就留在手里不收了。
 */
public final class AccessoryDraws {
    // 重生会换玩家对象，旧对象上的取用、收回随它一起丢掉。
    private static final Map<ServerPlayer, Pending> DRAWING = new WeakHashMap<>();
    private static final Map<ServerPlayer, Stowing> STOWING = new WeakHashMap<>();

    private AccessoryDraws() {}

    private record Pending(QuickSlotRef ref, Draw draw, int readyAt) {}

    private static final class Stowing {
        private final QuickSlotRef ref;
        private final Draw draw;
        private final int doneAt;
        private boolean interrupted;

        Stowing(QuickSlotRef ref, Draw draw, int doneAt) {
            this.ref = ref;
            this.draw = draw;
            this.doneAt = doneAt;
        }
    }

    static void register() {
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            // 东西还没到手：主手是空的，不让这几刻当空手打出去。取到副手的不挡主手原来的兵器。
            if (player instanceof ServerPlayer server && drawing(server)
                    && HeldRedirect.heldBy(server) == InteractionHand.MAIN_HAND) {
                return InteractionResult.FAIL;
            }
            return acted(player);
        });
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> acted(player));
        UseItemCallback.EVENT.register((player, level, hand) -> acted(player));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> acted(player));
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> acted(player));
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (entity instanceof ServerPlayer player) {
                interruptStow(player);
            }
        });
        // 在原版保存玩家之前：正在收的当作已经收好，重新登录时手里是原版选中格。
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> finishStow(handler.getPlayer()));
    }

    private static InteractionResult acted(Player player) {
        if (player instanceof ServerPlayer server) {
            interruptStow(server);
        }
        return InteractionResult.PASS;
    }

    /** 选中格此刻还没到手。 */
    static boolean drawing(ServerPlayer player) {
        Pending pending = DRAWING.get(player);
        return pending != null && pending.ref.equals(HeldRedirect.selected(player));
    }

    /** 选中格正在收回：东西还在手里。 */
    static boolean stowing(ServerPlayer player) {
        Stowing stowing = STOWING.get(player);
        return stowing != null && stowing.ref.equals(HeldRedirect.selected(player));
    }

    /** 主手刚换到另一格（或切回原版栏，draw 为 null）：先收掉上一次，再开始这一次。 */
    static void start(ServerPlayer player, QuickSlotRef ref, Draw draw) {
        cancel(player);
        var handler = AccessoryDraw.handler();
        // 戴在手臂上用的空了也抬得起手，别的空格没什么可取。
        if (draw == null || draw.stack().isEmpty() && !draw.type().wornUse() || handler == null) {
            return;
        }
        int ticks = handler.begin(player, draw);
        if (ticks > 0) {
            DRAWING.put(player, new Pending(ref, draw, now(player) + ticks));
        }
    }

    /**
     * 轮盘上再选一次手里那格：清单写了收回动作就播完再切回原版栏，没写、还没到手、已经在收的都立刻切回。
     */
    public static void stow(ServerPlayer player) {
        QuickSlotRef ref = HeldRedirect.selected(player);
        var handler = AccessoryDraw.handler();
        if (ref != null && handler != null && !drawing(player) && !stowing(player)) {
            Draw draw = HeldRedirect.heldDraw(player);
            if (draw != null && draw.type().stowTicks() > 0 && (!draw.stack().isEmpty() || draw.type().wornUse())) {
                int ticks = handler.stow(player, draw);
                if (ticks > 0) {
                    if (player.isUsingItem() && player.getUsedItemHand() == draw.hand()) {
                        player.stopUsingItem();
                    }
                    STOWING.put(player, new Stowing(ref, draw, now(player) + ticks));
                    return;
                }
            }
        }
        HeldRedirect.switchBar(player, false, null);
    }

    /** 这一刻末尾立刻收完；这一刻里的出手仍算手里这件打的。 */
    public static void interruptStow(ServerPlayer player) {
        Stowing stowing = STOWING.get(player);
        if (stowing != null) {
            stowing.interrupted = true;
        }
    }

    /** 见 {@link AccessoryDraw#strikeWith}。 */
    public static void strikeWith(ServerPlayer player, InteractionHand hand) {
        // 戴在手臂上用的不在手里，手里那件是别的东西。
        if (stowing(player) && !STOWING.get(player).draw.type().wornUse() && HeldRedirect.heldBy(player) == hand) {
            cancel(player);
        } else {
            interruptStow(player);
        }
    }

    private static void finishStow(ServerPlayer player) {
        if (stowing(player)) {
            // switchBar 会停掉收回动作。
            HeldRedirect.switchBar(player, false, null);
        }
    }

    /** 每刻末：到点就到手或收好；选中格变了、格空了、挂件离身或人死了就取消。 */
    static void tick(ServerPlayer player) {
        Pending pending = DRAWING.get(player);
        if (pending != null) {
            if (!player.isAlive() || !pending.ref.equals(HeldRedirect.selected(player))
                    || emptied(player, pending.ref, pending.draw)) {
                cancel(player);
            } else if (now(player) >= pending.readyAt) {
                DRAWING.remove(player);
            }
        }
        Stowing stowing = STOWING.get(player);
        if (stowing == null) {
            return;
        }
        if (!stowing.ref.equals(HeldRedirect.selected(player))) {
            // 东西丢掉、挂件离身以后选中格自动挪到了邻格：玩家本来就在收，回原版栏，不把邻格的东西塞进手里。
            cancel(player);
            if (HeldRedirect.active(player)) {
                HeldRedirect.switchBar(player, false, null);
            }
        } else if (!player.isAlive() || stowing.interrupted || emptied(player, stowing.ref, stowing.draw)) {
            finishStow(player);
        } else if (now(player) >= stowing.doneAt) {
            // 东西已经回到挂件上，剪辑余下的收势照播，不停。
            STOWING.remove(player);
            HeldRedirect.switchBar(player, false, null);
        }
    }

    private static boolean emptied(ServerPlayer player, QuickSlotRef ref, Draw draw) {
        return !draw.type().wornUse() && HeldRedirect.content(player, ref).isEmpty();
    }

    private static int now(ServerPlayer player) {
        return player.level().getServer().getTickCount();
    }

    private static void cancel(ServerPlayer player) {
        Pending pending = DRAWING.remove(player);
        if (pending != null) {
            AccessoryDraw.handler().cancelled(player, pending.draw);
        }
        Stowing stowing = STOWING.remove(player);
        if (stowing != null) {
            AccessoryDraw.handler().stowCancelled(player, stowing.draw);
        }
    }
}

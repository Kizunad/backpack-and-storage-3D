package dev.kizuna.backpack3d.api;

import java.util.Objects;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;

/**
 * 「这只手现在能不能拿东西」的登记口。BS3D 自己不认身体，伤势由登记的附属（例如人体附属）判定。
 *
 * <ul>
 *   <li>调用时机：服务端主线程。轮盘取一格时问一次（主手能用用主手，否则副手，都不能就拒绝）；
 *       每个服务端刻末对正拿着挂件物品的那只手问一次（变成不能用就脱手掉落）；给本人发背包快照时两只手各问一次。
 *       每刻每位玩家最多问三次，判定要便宜、不改状态。</li>
 *   <li>没人登记时两只手都算能用。全服只能登记一个，重复登记抛错并写出两边的模组名。</li>
 *   <li>只管从挂件取出来的东西；普通主手、副手物品拿不住时怎么办归登记方自己。</li>
 * </ul>
 */
public final class HandUse {
    private static volatile Registration registration;

    private HandUse() {}

    /** 判定结果。不能用时 reason 是给玩家看的原因（翻译键），轮盘置灰时显示。 */
    public record Verdict(boolean usable, String reason) {
        public static final Verdict USABLE = new Verdict(true, "");

        public Verdict {
            Objects.requireNonNull(reason);
            if (!usable && reason.isBlank()) {
                throw new IllegalArgumentException("拿不住时要给出原因的翻译键");
            }
        }

        public static Verdict blocked(String reasonKey) {
            return new Verdict(false, reasonKey);
        }
    }

    @FunctionalInterface
    public interface Judge {
        /** 在服务端主线程调用；不得返回 null。 */
        Verdict check(ServerPlayer player, InteractionHand hand);
    }

    private record Registration(String modId, Judge judge) {}

    public static synchronized void register(String modId, Judge judge) {
        Objects.requireNonNull(modId);
        Objects.requireNonNull(judge);
        if (registration != null) {
            throw new IllegalStateException("持物手判定已由 " + registration.modId() + " 登记，" + modId + " 不能再登记");
        }
        registration = new Registration(modId, judge);
    }

    public static Verdict check(ServerPlayer player, InteractionHand hand) {
        Registration current = registration;
        if (current == null) {
            return Verdict.USABLE;
        }
        return Objects.requireNonNull(current.judge().check(player, hand),
                () -> current.modId() + " 的持物手判定返回了 null");
    }
}

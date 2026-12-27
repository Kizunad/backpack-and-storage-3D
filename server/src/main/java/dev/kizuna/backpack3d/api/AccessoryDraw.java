package dev.kizuna.backpack3d.api;

import dev.kizuna.backpack3d.item.AccessoryType;
import dev.kizuna.backpack3d.server.AccessoryDraws;
import java.util.Objects;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * 取用：挂件栏换到一格有东西的格时，物品要过几刻才到手里。BS3D 只管到手前主手为空、攻击被拒，
 * 以及换格、切栏、脱下时取消；多久到手、播什么动作由登记的附属按清单里的 draw_* 字段决定。
 * 没有附属登记时立刻到手。只在服务端主线程调用。
 *
 * <p>收回同理：轮盘上再选一次手里那格时，清单写了 stow_* 就先播收回动作，{@link Handler#stow} 说的刻数到了
 * 东西才回到挂件上；途中东西仍在手里，被打、出手、换格都立刻收完。
 */
public final class AccessoryDraw {
    private static Handler handler;

    private AccessoryDraw() {}

    /**
     * 一次取用。
     *
     * @param accessoryId 挂件实例 ID
     * @param type 挂件类型，drawTicks、drawAnimation、drawMuscles 都在里面；挂件给斜挎包让了位、
     *     清单又写了 beside_sling.draw_* 的，前两项已经换成那一组
     * @param index 格序，从 0 数
     * @param stack 格内物品的副本，改它不影响身上的物品
     * @param hand 拿到哪只手：主手拿不住时用副手（见 {@link HandUse}），动作应左右镜像
     */
    public record Draw(String accessoryId, AccessoryType type, int index, ItemStack stack, InteractionHand hand) {
        public Draw(String accessoryId, AccessoryType type, int index, ItemStack stack) {
            this(accessoryId, type, index, stack, InteractionHand.MAIN_HAND);
        }
    }

    public interface Handler {
        /** 开始取用，返回几刻后到手；0 表示立刻到手，不会再有 {@link #cancelled}。 */
        int begin(ServerPlayer player, Draw draw);

        /** 还没到手就换了格、切回原版栏、挂件离身、格空了或人死了。 */
        void cancelled(ServerPlayer player, Draw draw);

        /**
         * 开始收回，返回几刻后东西回到挂件上；0 表示立刻收好，不会再有 {@link #stowCancelled}。
         * 只有 draw.type() 写了 stowAnimation、stowTicks 才会调到。
         */
        default int stow(ServerPlayer player, Draw draw) {
            return 0;
        }

        /** 收到一半被打断，东西直接回到挂件上，或者要拿它出招而留在手里：停掉收回动作。按时收好的不调，剪辑的收势照播。 */
        default void stowCancelled(ServerPlayer player, Draw draw) {}
    }

    /**
     * 附属让玩家做别的动作（出招之类，不经过原版攻击和使用）时调：正在收回就在这一刻末尾立刻收完。没在收什么也不做。
     */
    public static void interruptStow(ServerPlayer player) {
        AccessoryDraws.interruptStow(player);
    }

    /**
     * 附属用某只手里的东西出招时调（招式有前摇，打出去那一下还要读手里的兵器）：正在收的就是这只手里这件，
     * 就不收了，东西留在手里，停掉收回动作；收的是别的，照 {@link #interruptStow} 立刻收完。没在收什么也不做。
     */
    public static void strikeWith(ServerPlayer player, InteractionHand hand) {
        AccessoryDraws.strikeWith(player, Objects.requireNonNull(hand, "hand"));
    }

    /** 模组初始化时登记，只能有一个。 */
    public static void register(Handler value) {
        Objects.requireNonNull(value, "handler");
        if (handler != null) {
            throw new IllegalStateException("取用处理者已登记过");
        }
        handler = value;
    }

    /** 已登记的处理者，没有为 null。 */
    public static Handler handler() {
        return handler;
    }
}

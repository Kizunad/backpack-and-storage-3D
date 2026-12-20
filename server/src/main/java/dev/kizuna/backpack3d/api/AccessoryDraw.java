package dev.kizuna.backpack3d.api;

import dev.kizuna.backpack3d.item.AccessoryType;
import java.util.Objects;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * 取用：挂件栏换到一格有东西的格时，物品要过几刻才到手里。BS3D 只管到手前主手为空、攻击被拒，
 * 以及换格、切栏、脱下时取消；多久到手、播什么动作由登记的附属按清单里的 draw_* 字段决定。
 * 没有附属登记时立刻到手。只在服务端主线程调用。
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

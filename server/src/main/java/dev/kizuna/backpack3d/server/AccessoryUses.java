package dev.kizuna.backpack3d.server;

import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * 一次性取用：格里是吃的、喝的（带可食用组件）时，选中它就是用一次。取用动作放完、东西到手那一刻开始吃或喝，
 * 进食、饮用时长照原版；用完、吃不下或被打断都自动切回原版栏，原来的主手回到手上。不存档。
 */
final class AccessoryUses {
    private static final Map<ServerPlayer, Pending> PENDING = new WeakHashMap<>();

    private AccessoryUses() {}

    private static final class Pending {
        private final QuickSlotRef ref;
        private boolean started;
        private InteractionHand hand;

        Pending(QuickSlotRef ref) {
            this.ref = ref;
        }
    }

    /** 这件东西选中就用掉一次，不留在手里。 */
    static boolean oneShot(ItemStack stack) {
        return !stack.isEmpty() && stack.has(DataComponents.CONSUMABLE);
    }

    /** 挂件栏刚换到 ref（null 是切回原版栏）：格里是一次性的东西就记下，等到手再用。 */
    static void selected(ServerPlayer player, QuickSlotRef ref, ItemStack content) {
        if (ref != null && oneShot(content)) {
            PENDING.put(player, new Pending(ref));
        } else {
            PENDING.remove(player);
        }
    }

    /** 每刻末，在取用到手判定之后：到手就开始用；用完或用不了就切回原版栏。 */
    static void tick(ServerPlayer player) {
        Pending pending = PENDING.get(player);
        if (pending == null) {
            return;
        }
        if (!player.isAlive()) {
            PENDING.remove(player);
            return;
        }
        if (!pending.ref.equals(HeldRedirect.selected(player))) {
            // 玩家换格时 selected 已经换掉了这条；还对不上只会是最后一个吃完、格空了、选中格自动挪到了邻格。
            PENDING.remove(player);
            if (pending.started && HeldRedirect.active(player)) {
                HeldRedirect.switchBar(player, false, null);
            }
            return;
        }
        if (AccessoryDraws.drawing(player)) {
            return;
        }
        if (!pending.started) {
            pending.started = true;
            pending.hand = HeldRedirect.heldBy(player);
            ItemStack stack = player.getItemInHand(pending.hand);
            if (!stack.isEmpty()) {
                // 和右键同一个入口：吃不下（饱了）就什么也不发生，下面直接收回。主手拿不住时用副手吃。
                player.gameMode.useItem(player, player.level(), stack, pending.hand);
            }
        }
        if (player.isUsingItem() && player.getUsedItemHand() == pending.hand) {
            return;
        }
        PENDING.remove(player);
        HeldRedirect.switchBar(player, false, null);
    }
}

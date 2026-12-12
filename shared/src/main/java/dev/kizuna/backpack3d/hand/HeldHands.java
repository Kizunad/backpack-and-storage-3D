package dev.kizuna.backpack3d.hand;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 从挂件取到手里时那只手的去处。原版 Inventory 的主手读、写、拿走，和副手的读写（LivingEntity 的
 * getItemBySlot、setItemSlot）都先问这里：服务端按玩家存档、客户端按本人快照给出当前挂件格；
 * 这只手没拿着挂件里的东西时返回 null，照原版走选中格或副手格。
 */
public final class HeldHands {
    private static final List<BiFunction<Player, InteractionHand, Hand>> RESOLVERS = new CopyOnWriteArrayList<>();

    private HeldHands() {}

    /** 服务端与客户端各登记一个；对不归自己管的玩家返回 null。 */
    public static void register(BiFunction<Player, InteractionHand, Hand> resolver) {
        RESOLVERS.add(resolver);
    }

    public static Hand of(Player player) {
        return of(player, InteractionHand.MAIN_HAND);
    }

    public static Hand of(Player player, InteractionHand which) {
        for (var resolver : RESOLVERS) {
            Hand hand = resolver.apply(player, which);
            if (hand != null) {
                return hand;
            }
        }
        return null;
    }

    /** 拿着当前挂件格的那只手。held 返回的是活栈：原版对它的就地修改（掉耐久、吃掉一个）都算数。 */
    public interface Hand {
        ItemStack held();

        /** 换成另一件，返回原来那件；放不进这一格的东西由实现另行安置，不吞物品。 */
        ItemStack set(ItemStack stack);

        /** 从这一格拿走一件或整组。 */
        ItemStack remove(boolean all);
    }
}

package dev.kizuna.backpack3d.client;

import dev.kizuna.backpack3d.hand.HeldHands;
import dev.kizuna.backpack3d.hand.SelectedAccessory;
import dev.kizuna.backpack3d.item.OneShotUses;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.State;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 本人客户端的持物手重定向（主手，主手拿不住时是副手）：照服务器快照里的快捷栏和挂件格给出主手，渲染、挖掘速度和使用预测都用它。
 * 本地预测的修改只改这份活栈，下一份快照内容不同时整份换掉，服务器为准。
 */
public final class ClientHeldHand {
    private static ClientHeldHand instance;

    private final Supplier<State> states;
    private State source;
    private QuickSlotRef ref;
    private ItemStack stack = ItemStack.EMPTY;

    ClientHeldHand(Supplier<State> states) {
        this.states = states;
    }

    void register() {
        instance = this;
        HeldHands.register(this::hand);
    }

    /**
     * 本人正用着挂件格里一次性的东西（吃的、喝的或登记成一次性的东西，轮盘选中时服务端替他开始用）：这时不按右键也不算松手。
     */
    public static boolean oneShotInUse(Player player) {
        ClientHeldHand self = instance;
        if (self == null || player != Minecraft.getInstance().player || !player.isUsingItem()) {
            return false;
        }
        State state = self.states.get();
        if (!state.getBar().getAccessory()) {
            return false;
        }
        InteractionHand redirected = state.getBar().getOffHand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        return player.getUsedItemHand() == redirected && OneShotUses.oneShot(player.getUseItem());
    }

    /** 本人挂件栏此刻选中的那一格，照最近一份快照；用着原版栏时为空。服务端同名入口是 WornAccessories.selected。 */
    public static Optional<SelectedAccessory> selected() {
        Minecraft minecraft = Minecraft.getInstance();
        if (instance == null || minecraft.player == null || minecraft.getConnection() == null) {
            return Optional.empty();
        }
        State state = instance.states.get();
        var bar = state.getBar();
        if (!bar.getAccessory()) {
            return Optional.empty();
        }
        InteractionHand hand = bar.getOffHand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        for (var accessory : state.getAccessoriesList()) {
            if (!accessory.getId().equals(bar.getSelected().getAccessory())) {
                continue;
            }
            int index = bar.getSelected().getSlot();
            ItemStack content = ItemStack.EMPTY;
            for (var slot : accessory.getSlotsList()) {
                if (slot.getIndex() == index && !slot.getStackNbt().isEmpty()) {
                    content = StackCodec.decode(slot.getStackNbt(), minecraft.getConnection().registryAccess());
                }
            }
            return Optional.of(new SelectedAccessory(accessory.getId(), Identifier.parse(accessory.getItemType()),
                    accessory.getBinding().getLayer(), index, content, hand, accessory.getWornUse(),
                    !bar.getDrawing() && !bar.getStowing()));
        }
        return Optional.empty();
    }

    private HeldHands.Hand hand(Player player, InteractionHand which) {
        Minecraft minecraft = Minecraft.getInstance();
        if (player != minecraft.player || minecraft.getConnection() == null) {
            return null;
        }
        State state = states.get();
        if (!state.getBar().getAccessory()) {
            source = null;
            return null;
        }
        // 主手拿不住时服务端让副手拿着；另一只手照原版。
        if (which != (state.getBar().getOffHand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND)) {
            return null;
        }
        if (state != source) {
            reload(state, minecraft);
        }
        return new HeldHands.Hand() {
            @Override
            public ItemStack held() {
                return stack;
            }

            @Override
            public ItemStack set(ItemStack next) {
                ItemStack previous = stack;
                stack = next;
                return previous;
            }

            @Override
            public ItemStack remove(boolean all) {
                if (stack.isEmpty()) {
                    return ItemStack.EMPTY;
                }
                return stack.split(all ? stack.getCount() : 1);
            }
        };
    }

    private void reload(State state, Minecraft minecraft) {
        // 同一格内容没变就沿用原对象，原版按对象判断「正在使用的物品」，换对象会打断拉弓。
        QuickSlotRef selected = state.getBar().getSelected();
        ItemStack next = ItemStack.EMPTY;
        var registries = minecraft.getConnection().registryAccess();
        for (var accessory : state.getAccessoriesList()) {
            // 服务端说还没到手，主手就是空的；到手时会再来一份快照。
            if (state.getBar().getDrawing() || !accessory.getId().equals(selected.getAccessory())) {
                continue;
            }
            for (var slot : accessory.getSlotsList()) {
                if (slot.getIndex() == selected.getSlot() && !slot.getStackNbt().isEmpty()) {
                    next = StackCodec.decode(slot.getStackNbt(), registries);
                }
            }
        }
        if (!selected.equals(ref) || !ItemStack.matches(stack, next)) {
            stack = next;
        }
        ref = selected;
        source = state;
    }
}

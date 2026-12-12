package dev.kizuna.backpack3d.client;

import dev.kizuna.backpack3d.hand.HeldHands;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.State;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 本人客户端的主手重定向：照服务器快照里的快捷栏和挂件格给出主手，渲染、挖掘速度和使用预测都用它。
 * 本地预测的修改只改这份活栈，下一份快照内容不同时整份换掉，服务器为准。
 */
final class ClientHeldHand {
    private final Supplier<State> states;
    private State source;
    private QuickSlotRef ref;
    private ItemStack stack = ItemStack.EMPTY;

    ClientHeldHand(Supplier<State> states) {
        this.states = states;
    }

    void register() {
        HeldHands.register(this::hand);
    }

    private HeldHands.Hand hand(Player player) {
        Minecraft minecraft = Minecraft.getInstance();
        if (player != minecraft.player || minecraft.getConnection() == null) {
            return null;
        }
        State state = states.get();
        if (!state.getBar().getAccessory()) {
            source = null;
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

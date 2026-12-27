package dev.kizuna.backpack3d.api;

import dev.kizuna.backpack3d.hand.SelectedAccessory;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.server.HeldRedirect;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.ContainerTree;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * 给附属读写玩家身上挂件格的入口（例如剑鞘读鞘里的剑、给它掉耐久）。
 * 写入走 BS3D 自己的存档修订号、保存和外观广播，不绕过格子的过滤条件与堆叠上限。
 */
public final class WornAccessories {
    private WornAccessories() {}

    /**
     * 身上一件挂件的一格。
     *
     * @param accessoryId 挂件实例 ID：登记挂件是物品身份，直挂物品是穿上时分配的 ID
     * @param type 登记挂件的物品类型；直挂物品是物品本身的 ID
     * @param layer 挂件层
     * @param index 格序，从 0 起
     * @param stack 格内物品的副本，改它不影响身上的物品
     * @param held 这一格此刻正被挂件栏当主手
     */
    public record Slot(String accessoryId, Identifier type, String layer, int index, ItemStack stack, boolean held) {}

    /** 按挂件栏顺序列出身上所有挂件的所有格，空格的 stack 为 {@link ItemStack#EMPTY}。 */
    public static List<Slot> slots(ServerPlayer player) {
        HeldRedirect.flush(player);
        var registries = player.registryAccess();
        SavedInventory data = ((PlayerStorage) player).bs3d$storedInventory();
        var bar = data.getBar();
        List<Slot> result = new ArrayList<>();
        for (var accessory : new ContainerTree(registries, data, new ArrayList<>()).accessories()) {
            Identifier type = Identifier.parse(accessory.getItemType());
            String layer = accessory.getBinding().getLayer();
            for (var slot : accessory.getSlotsList()) {
                ItemStack stack = slot.getStackNbt().isEmpty()
                        ? ItemStack.EMPTY : StackCodec.decode(slot.getStackNbt(), registries);
                boolean held = bar.getAccessory()
                        && bar.getSelected().getAccessory().equals(accessory.getId())
                        && bar.getSelected().getSlot() == slot.getIndex();
                result.add(new Slot(accessory.getId(), type, layer, slot.getIndex(), stack, held));
            }
        }
        return List.copyOf(result);
    }

    /** 挂件栏此刻选中的那一格，空格也算；用着原版栏时为空。客户端同名入口是 {@code ClientHeldHand.selected()}。 */
    public static Optional<SelectedAccessory> selected(ServerPlayer player) {
        return HeldRedirect.selection(player);
    }

    /**
     * 同一刻原子替换一格：格里现在的物品与 expected 完全相同（数量和全部组件，含耐久）才换。
     * 对不上、挂件不在身上、格序不存在、replacement 不合这一格的过滤或上限，都返回 false 且什么都不改。
     * 直挂物品（背上的弓）换成空就整件离身。
     */
    public static boolean replace(ServerPlayer player, String accessoryId, int index,
                                  ItemStack expected, ItemStack replacement) {
        Objects.requireNonNull(accessoryId, "accessoryId");
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(replacement, "replacement");
        boolean exists = slots(player).stream()
                .anyMatch(slot -> slot.accessoryId().equals(accessoryId) && slot.index() == index);
        return exists && HeldRedirect.replace(player, accessoryId, index, expected, replacement);
    }
}

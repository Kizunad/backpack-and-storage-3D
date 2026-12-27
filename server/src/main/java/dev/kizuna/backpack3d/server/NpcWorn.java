package dev.kizuna.backpack3d.server;

import dev.kizuna.backpack3d.api.NpcAppearance;
import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.item.SlingRules;
import dev.kizuna.backpack3d.item.WearableItems;
import dev.kizuna.backpack3d.protocol.PlayerSlots;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Placement;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.service.ContainerTree;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** 生物身上装备的算法：存法、互斥规则和外观都沿用玩家那一套，只是没有背包页、没有快捷栏。 */
public final class NpcWorn {
    /** 借一个空槽位过一遍正式的穿戴流程；不是生物真有的槽。 */
    private static final int SOURCE_SLOT = 0;

    private NpcWorn() {}

    /**
     * 把一件装备穿到已有的装备上，返回新的存档；层被占、挂点不对都抛 {@link IllegalArgumentException}，原存档不变。
     * placement 为 null 时按物品类型登记的位置穿。
     */
    public static SavedInventory wear(LivingEntity npc, SavedInventory before, ItemStack stack, Placement placement) {
        List<ItemStack> slots = new ArrayList<>(Collections.nCopies(Inventory.SLOT_OFFHAND, ItemStack.EMPTY));
        for (var equipment : PlayerSlots.ARMOR) {
            // 原版盔甲也占身体部位，和玩家一样不许同一部位再套一件甲层。
            slots.set(PlayerSlots.armorSlot(equipment), npc.getItemBySlot(equipment).copy());
        }
        ItemStack one = stack.copyWithCount(1);
        slots.set(SOURCE_SLOT, one);
        var tree = new ContainerTree(npc.registryAccess(), before, slots);
        var entry = tree.takePlayer(SOURCE_SLOT, one, UUID.randomUUID().toString(),
                VolumeServer.RULES.material(one).size());
        Placement target = placement;
        if (target == null) {
            target = defaultPlacement(before, one);
        }
        tree.wear(entry, target);
        return tree.saved(before).build();
    }

    private static Placement defaultPlacement(SavedInventory before, ItemStack stack) {
        var accessory = AccessoryItems.definition(stack);
        if (accessory != null) {
            // 能戴两侧的先戴清单里写在前面的那侧，占了就戴另一侧。
            String layer = accessory.layers().stream()
                    .filter(value -> before.getWornAccessoriesList().stream().noneMatch(worn -> worn.getLayer().equals(value)))
                    .findFirst().orElse(accessory.layer());
            return Placement.newBuilder().setWearableLayer(layer).build();
        }
        var wearable = WearableItems.definition(stack);
        if (wearable != null) {
            return Placement.newBuilder().setWearableLayer(wearable.slots().getFirst().getLayer()).build();
        }
        var container = ContainerItems.definition(stack);
        if (container != null && !container.mounts().isEmpty()) {
            return Placement.newBuilder().setMount(container.mounts().getFirst()).build();
        }
        var sling = SlingRules.match(stack);
        if (sling != null) {
            return Placement.newBuilder().setWearableLayer(sling.layer()).build();
        }
        throw new IllegalArgumentException("这件东西穿不到身上：" + stack);
    }

    /** 别人看到的样子；mainHand 里拿着的那件，匣里和背上不再画一份。 */
    public static NpcAppearance appearance(SavedInventory saved, ItemStack mainHand, HolderLookup.Provider registries) {
        var full = WornEquipmentSync.appearance(new UUID(0, 0), 0 /* entityId */, "", saved,
                inHand(saved, mainHand, registries), Set.of(), registries);
        return NpcAppearance.of(full.getModelsList());
    }

    private static QuickSlotRef inHand(SavedInventory saved, ItemStack mainHand, HolderLookup.Provider registries) {
        if (mainHand.isEmpty() || saved.getWornAccessoriesCount() == 0) {
            return null;
        }
        for (var accessory : new ContainerTree(registries, saved, new ArrayList<>()).accessories()) {
            for (var slot : accessory.getSlotsList()) {
                if (!slot.getStackNbt().isEmpty()
                        && StackCodec.decode(slot.getStackNbt(), registries)
                                .is(mainHand.getItem())) {
                    return QuickSlotRef.newBuilder().setAccessory(accessory.getId()).setSlot(slot.getIndex()).build();
                }
            }
        }
        return null;
    }
}

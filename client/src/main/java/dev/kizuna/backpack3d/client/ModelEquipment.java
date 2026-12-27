package dev.kizuna.backpack3d.client;

import dev.kizuna.backpack3d.item.AccessoryBones;
import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.AccessoryType;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.item.WearableItems;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Placement;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.State;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

/** 模型穿脱的共享目录；客户端只选择目标，服务器决定是否能转移。 */
public final class ModelEquipment {
    private ModelEquipment() {}

    /**
     * 带服务器快照：命中直挂规则的物品（背上的弓）按快照给出的挂件层；能戴两侧的挂件拖到哪一侧就戴哪一侧，
     * 没拖在两侧上就先戴清单里写在前面的那侧，占了戴另一侧。
     *
     * @param part 光标指着的身体部件，没指着为 null
     */
    public static Placement placement(ItemStack stack, State state, AccessoryBones.Part part) {
        var accessory = AccessoryItems.definition(stack);
        if (accessory != null && accessory.otherSide() != null) {
            return Placement.newBuilder().setWearableLayer(side(accessory, state, part)).build();
        }
        Placement placement = placement(stack);
        if (placement != null) {
            return placement;
        }
        String layer = state.getSlingLayersMap().get(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        if (layer == null) {
            return null;
        }
        return Placement.newBuilder().setWearableLayer(layer).build();
    }

    private static String side(AccessoryType type, State state, AccessoryBones.Part part) {
        for (String layer : type.layers()) {
            if (AccessoryBones.get(type.on(layer).binding().getBone()).part() == part) {
                return layer;
            }
        }
        for (String layer : type.layers()) {
            if (state.getAccessoriesList().stream().noneMatch(worn -> worn.getBinding().getLayer().equals(layer))) {
                return layer;
            }
        }
        return type.layer();
    }

    public static Placement placement(ItemStack stack) {
        // 多骨段与多层装备只提交一个声明层，不能在客户端拆开一件装备。
        var accessory = AccessoryItems.definition(stack);
        if (accessory != null) {
            return Placement.newBuilder().setWearableLayer(accessory.layer()).build();
        }
        var wearable = WearableItems.definition(stack);
        if (wearable != null) {
            return Placement.newBuilder().setWearableLayer(wearable.slots().getFirst().getLayer()).build();
        }
        var container = ContainerItems.definition(stack);
        if (container == null) {
            return null;
        }
        var mounts = container.mounts();
        if (mounts.isEmpty()) {
            return null;
        }
        return Placement.newBuilder().setMount(mounts.getFirst()).build();
    }

    public static List<Entry> worn(State state) {
        // 目录只收身上根装备，排除手持、地面和容器内部物品；套装按实例去重。
        var entries = new LinkedHashMap<String, Entry>();
        for (var container : state.getContainersList()) {
            if (container.getWorn()) {
                entries.put(container.getId(), new Entry(container.getId(),
                        ItemTitles.of(container.getItemType(), container.getTitle())));
            }
        }
        for (var wearable : state.getWearablesList()) {
            entries.put(wearable.getId(), new Entry(wearable.getId(),
                    ItemTitles.of(wearable.getItemType(), wearable.getTitle())));
        }
        for (var accessory : state.getAccessoriesList()) {
            entries.put(accessory.getId(), new Entry(accessory.getId(), accessory.getSling() ? accessory.getTitle()
                    : ItemTitles.of(accessory.getItemType(), accessory.getTitle())));
        }
        return List.copyOf(entries.values());
    }

    public record Entry(String id, String title) {}
}

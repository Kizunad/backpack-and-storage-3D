package dev.kizuna.backpack3d.server;

import dev.kizuna.backpack3d.api.AccessoryAppearance;
import dev.kizuna.backpack3d.api.WearableModels;
import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.item.WaistHangs;
import dev.kizuna.backpack3d.item.WearableItems;
import dev.kizuna.backpack3d.protocol.Messages;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.EquipmentAppearance;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornModel;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.SlingSide;
import dev.kizuna.backpack3d.service.ContainerTree;
import dev.kizuna.inventoryui.server.ServerConnection;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;

import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** 每条观察者连接只缓存其能看见的玩家外观；库存内容始终留在本人会话内。 */
final class WornEquipmentSync {
    private final ServerConnection<ServerPlayer> connection;
    private final Map<UUID, Observed> known = new HashMap<>();

    WornEquipmentSync(ServerConnection<ServerPlayer> connection) {
        this.connection = connection;
    }

    void tick() {
        // 握手未结束时禁止读取连接上下文；世界外观不要求玩家先打开背包 UI。
        if (!connection.supports(Messages.APPEARANCE)) {
            return;
        }
        ServerPlayer viewer = connection.context();
        var visible = new HashSet<UUID>();
        visible.add(viewer.getUUID());
        update(viewer);
        // 看得见谁由追踪事件记好，这里不再逐个玩家现查追踪集合。
        for (UUID tracked : TrackedPlayers.seenBy(viewer.getUUID())) {
            // 按所在世界找人，不查在线名单：别的模组放进世界、没有登录连接的玩家实体同样要同步外观。
            // 用实体表按 UUID 直取；getPlayerByUUID 逐个扫世界里的玩家，每位观察者每 tick 再乘一遍就是 O(n³)。
            if (!(viewer.level().getEntity(tracked) instanceof ServerPlayer player)) {
                continue;
            }
            visible.add(tracked);
            update(player);
        }

        // 离开距离、维度或服务器都撤销这位观察者的缓存，避免重新出现时沿用旧挂点。
        var entries = known.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (!visible.contains(entry.getKey())) {
                connection.send(
                        Messages.APPEARANCE,
                        entry.getValue().appearance().toBuilder()
                                .clearModels()
                                .setRemoved(true)
                                .build());
                entries.remove();
            }
        }
    }

    private void update(ServerPlayer player) {
        SavedInventory saved = ((PlayerStorage) player).bs3d$getInventory();
        Observed previous = known.get(player.getUUID());
        var level = player.level().dimension();
        // 到手的那件在手上，身上不再画一份；取用途中还在挂件里，照画。
        QuickSlotRef inHand = AccessoryDraws.drawing(player) ? null : HeldRedirect.selected(player);
        // 戴在手臂上用的不离开手臂：身上照画，改成告诉客户端那只手里不画。
        InteractionHand hidden = inHand == null ? null : HeldRedirect.wornHand(player);
        Set<String> lids = OpenLids.of(player.getUUID());
        // protobuf 存档不可变；未变更时不反复解码 NBT，重生实体仍会触发完整同步。
        if (previous != null
                && previous.saved() == saved
                && Objects.equals(previous.inHand(), inHand)
                && previous.hidden() == hidden
                && previous.lids().equals(lids)
                && previous.appearance().getEntityId() == player.getId()
                && previous.level() == level) {
            return;
        }
        String dimension = level.identifier().toString();
        EquipmentAppearance next = appearance(
                player.getUUID(), player.getId(), dimension, saved, hidden == null ? inHand : null, lids,
                player.registryAccess());
        if (hidden != null) {
            next = next.toBuilder()
                    .setMainHandHidden(hidden == InteractionHand.MAIN_HAND)
                    .setOffHandHidden(hidden == InteractionHand.OFF_HAND)
                    .build();
        }
        if (previous == null || !previous.appearance().equals(next)) {
            connection.send(Messages.APPEARANCE, next);
        }
        known.put(player.getUUID(), new Observed(saved, inHand, hidden, lids, level, next));
    }

    static EquipmentAppearance appearance(
            UUID player, int entityId, String dimension, SavedInventory saved, QuickSlotRef inHand,
            HolderLookup.Provider registries) {
        return appearance(player, entityId, dimension, saved, inHand, Set.of(), registries);
    }

    /** lids 是主人此刻在界面里开着的身上容器 ID（OpenLids）；对上的那只带 lid_open，别人看见盖子开着。 */
    static EquipmentAppearance appearance(
            UUID player, int entityId, String dimension, SavedInventory saved, QuickSlotRef inHand,
            Set<String> lids, HolderLookup.Provider registries) {
        var appearance =
                EquipmentAppearance.newBuilder()
                        .setPlayerUuid(player.toString())
                        .setEntityId(entityId)
                        .setDimension(dimension);
        for (var worn : saved.getWornList()) {
            // 只投影身体上的根容器，收纳在其中的容器不能重复穿到身上。
            var stack = StackCodec.decode(worn.getStackNbt(), registries);
            var type = ContainerItems.definition(stack);
            if (type != null && !type.mounts().isEmpty()) {
                WornModel model = WornModel.newBuilder()
                        .setItemType(type.id().toString())
                        .setMount(worn.getMount())
                        .setWaistAngleDegrees(worn.getWaistAngleDegrees())
                        // 合着时不写这一位，外观字节和改动前一样。
                        .setLidOpen(!lids.isEmpty() && lids.contains(ContainerItems.identity(stack)))
                        .build();
                appearance.addModels(model);
            }
        }
        addWearables(appearance, saved, registries);
        addAccessories(appearance, saved, inHand, registries);
        return appearance.build();
    }

    private static void addAccessories(EquipmentAppearance.Builder appearance,
                                        SavedInventory saved, QuickSlotRef inHand,
                                        HolderLookup.Provider registries) {
        // 旁观者看得到挂件模型和格里是什么种类（露出的剑柄、背上的弓），不带数量、附魔与名称。
        if (saved.getWornAccessoriesCount() == 0) {
            return;
        }
        var tree = new ContainerTree(registries, saved, new ArrayList<>());
        // 背后背着容器时，背上的挂件改用清单里的第二组偏移，挂到背包外沿，不穿模；
        // 写了 rotation_with_pack 的（长兵）同时换旋转，没写的旋转一字节不动。
        boolean pack = saved.getWornList().stream().anyMatch(worn -> worn.getMount() == Mount.TORSO_BACK);
        // 斜挎包垂在哪一侧；清单写了 beside_sling 的挂件在同侧时让开，没写的外观一字节不动。
        Set<SlingSide> slings = slingSides(saved, registries);
        for (var accessory : tree.accessories()) {
            boolean holding = inHand != null && inHand.getAccessory().equals(accessory.getId());
            if (holding && accessory.getSling()) {
                // 背上的弓拿在手里，背上就没有了。
                continue;
            }
            var binding = accessory.getBinding();
            if (pack) {
                var withPack = binding.toBuilder().setOffset(accessory.getOffsetWithPack());
                if (accessory.hasRotationWithPack()) {
                    withPack.setRotation(accessory.getRotationWithPack());
                }
                binding = withPack.build();
            }
            var type = accessory.getSling() ? null : AccessoryItems.types().get(
                    BuiltInRegistries.ITEM.getValue(Identifier.parse(accessory.getItemType())));
            if (type != null && type.yields(slings)) {
                var beside = binding.toBuilder().setOffset(type.besideSling().getOffset());
                if (type.besideSling().hasRotation()) {
                    beside.setRotation(type.besideSling().getRotation());
                }
                binding = beside.build();
            }
            var model = WornModel.newBuilder()
                    .setItemType(accessory.getItemType())
                    .setWearableSlot(binding);
            List<ItemStack> contents = new ArrayList<>();
            for (var slot : accessory.getSlotsList()) {
                String shown = "";
                ItemStack stack = ItemStack.EMPTY;
                boolean taken = holding && slot.getIndex() == inHand.getSlot();
                if (!taken && !slot.getStackNbt().isEmpty()) {
                    stack = StackCodec.decode(slot.getStackNbt(), registries);
                    shown = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                }
                contents.add(stack);
                model.addShownItems(shown);
            }
            if (!accessory.getSling()) {
                model.addAllVisibleSegments(
                        AccessoryAppearance.segments(Identifier.parse(accessory.getItemType()), contents));
            }
            appearance.addModels(model.build());
        }
    }

    private static void addWearables(EquipmentAppearance.Builder appearance,
                                      SavedInventory saved, HolderLookup.Provider registries) {
        // 旁观者只接收类型及每段挂点，实例 UUID、自定义名称和完整栈始终只发给本人。
        List<ItemStack> hanging = new ArrayList<>();
        for (var worn : saved.getWornWearablesList()) {
            var stack = StackCodec.decode(worn.getStackNbt(), registries);
            var type = WearableItems.definition(stack);
            if (type == null) {
                throw new IllegalArgumentException("存档含未注册的穿戴物品");
            }
            if (type.waistHang() != null) {
                hanging.add(stack);
                continue;
            }
            for (var slot : type.slots()) {
                WornModel model = WornModel.newBuilder()
                        .setItemType(type.id().toString())
                        .setWearableSlot(slot)
                        .build();
                appearance.addModels(model);
            }
        }
        addWaistHangs(appearance, hanging);
    }

    private static void addWaistHangs(EquipmentAppearance.Builder appearance, List<ItemStack> hanging) {
        // 器具照挂包的贴腰方式画：带腰角、不带骨挂点。
        var angles = WaistHangs.angles(hanging.stream()
                .map(stack -> WearableItems.definition(stack).waistHang()).toList());
        for (int index = 0; index < hanging.size(); index++) {
            ItemStack stack = hanging.get(index);
            Identifier type = WearableItems.definition(stack).id();
            appearance.addModels(WornModel.newBuilder()
                    .setItemType(type.toString())
                    .setMount(Mount.WAIST_RIGHT_FRONT)
                    .setWaistAngleDegrees(angles.get(index))
                    .setModel(WearableModels.variant(type, stack))
                    .build());
        }
    }

    /** saved 是不可变存档引用；inHand 是正拿在手里的挂件格，没有为 null；hidden 是不画东西的那只手，没有为 null；level 是当时所在维度的注册键；appearance 只保留可公开的装备外观。 */
    private record Observed(SavedInventory saved, QuickSlotRef inHand, InteractionHand hidden, Set<String> lids,
                            ResourceKey<Level> level,
                            EquipmentAppearance appearance) {}

    /** 身上斜挎的包垂在哪几侧；不垂在身侧的包（SLING_SIDE_NONE）没有挂件会认。 */
    static Set<SlingSide> slingSides(SavedInventory saved, HolderLookup.Provider registries) {
        Set<SlingSide> sides = EnumSet.noneOf(SlingSide.class);
        for (var worn : saved.getWornList()) {
            var bag = ContainerItems.definition(StackCodec.decode(worn.getStackNbt(), registries));
            if (bag != null) {
                sides.add(bag.slingSide());
            }
        }
        return sides;
    }
}

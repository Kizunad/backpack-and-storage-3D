package dev.kizuna.backpack3d.api;

import com.google.protobuf.InvalidProtocolBufferException;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.CarriedOrder;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Cell;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.PlayerAccount;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.server.VolumeServer;
import dev.kizuna.backpack3d.server.WearableEquipment;
import dev.kizuna.backpack3d.service.PouchRewrite;
import dev.kizuna.backpack3d.service.TransferService;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * 给自带写前日志的附属（货币结算）读写挂在腰上的小袋。写入分两步：{@link #image} 只算出改完以后的整份随身存档，
 * 不碰真实库存；附属把它和自己的流水一起刷盘后，再用 {@link #restore} 换入。玩家文件比流水旧时，重登照同一份存档补。
 */
public final class WornPouches {
    private WornPouches() {}

    /**
     * 腰上某只袋子里的一个单位格。
     *
     * @param container 袋子的实例 UUID
     * @param stack 格内物品的副本，空格为 {@link ItemStack#EMPTY}
     */
    public record PouchCell(String container, int x, int y, int z, ItemStack stack) {
        public PouchCell with(ItemStack replacement) {
            return new PouchCell(container, x, y, z, replacement);
        }

        /** 同一只袋子的同一格，不比内容。 */
        public boolean samePlace(PouchCell other) {
            return container.equals(other.container) && x == other.x && y == other.y && z == other.z;
        }
    }

    /**
     * 改完以后的随身库存，都是副本。
     *
     * @param data 整份随身存档的字节，交给 {@link #restore}
     * @param inventory 原版全部格；躺在格子里的容器会补上实例身份，所以要以这份为准
     */
    public record Image(byte[] data, List<ItemStack> inventory) {}

    /**
     * 正挂在腰上、类型合 types 的袋子，按腰角先后逐格列出空格和装着 contents 所认物品的格。
     * 装着别的东西的格不列；塞在别的包里、拿在手里、放在地上的袋子都不算。
     */
    public static List<PouchCell> cells(ServerPlayer player, Predicate<Identifier> types, Predicate<ItemStack> contents) {
        requireThread(player);
        var registries = player.registryAccess();
        SavedInventory data = ((PlayerStorage) player).bs3d$getInventory();
        List<PouchCell> cells = new ArrayList<>();
        var worn = data.getWornList().stream()
                .sorted(CarriedOrder.comparing(WornContainer::getMount, WornContainer::getWaistAngleDegrees)).toList();
        for (WornContainer container : worn) {
            // 背上的大包可能装满东西，附属又会隔几刻就问一遍：种类不对的不解开。
            if (!types.test(StackCodec.itemId(container.getStackNbt()))) {
                continue;
            }
            ItemStack pouch = StackCodec.decode(container.getStackNbt(), registries);
            var type = ContainerItems.definition(pouch);
            if (type == null || !type.waist()) {
                continue;
            }
            String id = ContainerItems.identity(pouch);
            var items = ContainerItems.contents(pouch).getItemsList();
            for (int y = 0; y < type.inside().getHeight(); y++) {
                for (int z = 0; z < type.inside().getDepth(); z++) {
                    for (int x = 0; x < type.inside().getWidth(); x++) {
                        Cell cell = Volumes.cell(x, y, z);
                        var held = items.stream().filter(item -> Volumes.overlaps(
                                item.getCell(), item.getSize(), cell, Volumes.UNIT)).findFirst();
                        ItemStack stack = held.map(item -> StackCodec.decode(item.getStackNbt(), registries))
                                .orElse(ItemStack.EMPTY);
                        boolean usable = held.isEmpty()
                                || held.get().getSize().equals(Volumes.UNIT) && contents.test(stack);
                        if (usable) {
                            cells.add(new PouchCell(id, x, y, z, stack));
                        }
                    }
                }
            }
        }
        return List.copyOf(cells);
    }

    /**
     * 算出「原版格换成 inventory、这些袋格换成 cells」以后的整份随身存档，走与正常转移同一套身份、容量和占层校验。
     * 任何一项不合就抛 {@link IllegalArgumentException}；成功与否都不改真实库存。
     */
    public static Image image(ServerPlayer player, List<ItemStack> inventory, List<PouchCell> cells) {
        requireThread(player);
        var account = new PlayerAccount(player);
        if (inventory.size() != account.inventory().size()) {
            throw new IllegalArgumentException("原版库存格数不符");
        }
        var candidate = PouchRewrite.prepare(account, inventory, cells,
                stack -> VolumeServer.RULES.material(stack).size());
        return new Image(candidate.data().toByteArray(), candidate.inventory());
    }

    /**
     * 换入 {@link #image} 算出的随身存档，发一次装备变更。原版格由调用方在这之前按同一份 image 写好；
     * 两边合起来不成立就抛 {@link IllegalArgumentException}，随身存档不变。
     */
    public static void restore(ServerPlayer player, byte[] data) {
        requireThread(player);
        var registries = player.registryAccess();
        SavedInventory saved;
        try {
            saved = SavedInventory.parseFrom(data);
        } catch (InvalidProtocolBufferException broken) {
            throw new IllegalArgumentException("随身存档损坏", broken);
        }
        var storage = (PlayerStorage) player;
        if (saved.equals(storage.bs3d$getInventory())) {
            return;
        }
        TransferService.validate(saved, registries);
        PouchRewrite.requireConsistent(registries, saved, new PlayerAccount(player).inventory());
        storage.bs3d$stageInventory(saved);
        WearableEquipment.CHANGED.invoker().changed(player);
    }

    private static void requireThread(ServerPlayer player) {
        if (!player.level().getServer().isSameThread()) {
            throw new IllegalStateException("随身库存只能在服务器主线程读写");
        }
    }
}

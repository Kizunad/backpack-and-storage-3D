package dev.kizuna.backpack3d.server;

import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.service.Account;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.TagValueOutput;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** 玩家身上的库存账户：只改内存，随原版玩家保存落盘；地面事务从这里取完整玩家 NBT 快照。 */
public final class PlayerAccount implements Account {
    private final ServerPlayer player;

    public PlayerAccount(ServerPlayer player) {
        this.player = player;
    }

    @Override
    public SavedInventory data() {
        return ((PlayerStorage) player).bs3d$getInventory();
    }

    @Override
    public List<ItemStack> inventory() {
        // 使用原版统一槽号，主背包、盔甲与副手一起参与事务。
        var inventory = player.getInventory();
        List<ItemStack> stacks = new ArrayList<>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            stacks.add(inventory.getItem(slot).copy());
        }
        return stacks;
    }

    @Override
    public int selectedSlot() {
        return player.getInventory().getSelectedSlot();
    }

    @Override
    public HolderLookup.Provider registries() {
        return player.registryAccess();
    }

    @Override
    public boolean creative() {
        // 装备卸下权限沿用宿主当前游戏模式。
        return player.isCreative();
    }

    @Override
    public int insertPlayer(List<ItemStack> inventory, ItemStack stack) {
        // 快捷取回使用原版菜单插入规则，Pocket 等槽位限制可在同一入口生效。
        return PlayerInsertion.insert(player, inventory, stack);
    }

    CompoundTag snapshot(SavedInventory next, List<ItemStack> inventory) throws IOException {
        var server = player.level().getServer();
        if (!server.isSameThread()) {
            throw new IOException("库存事务必须在服务器主线程执行");
        }
        var previous = data();
        var previousInventory = inventory();
        try {
            // 仅为生成完整 NBT 暂时应用候选；同一服务器调用内恢复，不发网络快照。
            apply(next, inventory);
            return saveTag();
        } finally {
            apply(previous, previousInventory);
        }
    }

    CompoundTag current() {
        // 玩家此刻的完整 NBT，与原版保存时写出的同一份。
        return saveTag();
    }

    void applyCommitted(SavedInventory next, List<ItemStack> inventory) {
        // 跨文件日志已持久化之后才能让客户端看到新库存；附属也只在这时收到一次装备变更。
        apply(next, inventory);
        notifyChanged();
        player.getInventory().setChanged();
        player.inventoryMenu.broadcastChanges();
    }

    @Override
    public void commit(SavedInventory next, List<ItemStack> inventory) throws IOException {
        // 只在玩家身上挪动（随身容器、原版槽位、原版页面里的箱子与工作站）只改内存，玩家文件跟原版一起
        // 在自动存档、下线、停服时写出。原版从箱子拿东西也是这样：玩家与区块同一次保存落盘，崩服时两边
        // 一起回到上次存档，不会出现「箱子回档、玩家手里还在」。涉及地面背包的转移另走 GroundJournal。
        var server = player.level().getServer();
        if (!server.isSameThread()) {
            throw new IOException("库存事务必须在服务器主线程执行");
        }
        applyCommitted(next, inventory);
    }

    private void notifyChanged() {
        WearableEquipment.CHANGED.invoker().changed(player);
    }

    private CompoundTag saveTag() {
        // 与原版 PlayerDataStorage 相同，带注册表上下文写出整份玩家数据；DataVersion 由玩家自身写入。
        try (var reporter = new ProblemReporter.ScopedCollector(player.problemPath(), LoggerFactory.getLogger("backpack_storage_3d"))) {
            var output = TagValueOutput.createWithContext(reporter, player.registryAccess());
            player.saveWithoutId(output);
            return output.buildResult();
        }
    }

    private void apply(SavedInventory data, List<ItemStack> inventory) {
        // 主背包、盔甲与副手从同一候选恢复，其他玩家字段不变。候选可能随后被换回，这里不发装备变更，
        // 否则附属会先看到候选、再看到回滚；正式生效后由 notifyChanged 发一次。
        ((PlayerStorage) player).bs3d$stageInventory(data);
        for (int index = 0; index < inventory.size(); index++) {
            player.getInventory().setItem(index, inventory.get(index).copy());
        }
    }
}

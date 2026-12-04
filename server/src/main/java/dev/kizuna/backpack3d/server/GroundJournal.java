package dev.kizuna.backpack3d.server;

import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 地面库存与玩家文件跨文件提交：先持久化可重放日志，再替换地面目录和每位相关玩家的最终快照。 */
final class GroundJournal {
    private static final int SINGLE_PLAYER_VERSION = 1;
    private static final int FORMAT_VERSION = 2;
    private final Path directory;
    private final Path playerDirectory;

    GroundJournal(Path directory, Path playerDirectory) {
        this.directory = directory;
        this.playerDirectory = playerDirectory;
    }

    Path inventoryFile() {
        return directory.resolve("ground.dat");
    }

    void commit(UUID player, CompoundTag playerNbt, CompoundTag groundNbt) throws IOException {
        commit(Map.of(player, playerNbt), groundNbt);
    }

    void commit(Map<UUID, CompoundTag> players, CompoundTag groundNbt) throws IOException {
        // 此文件写入成功即为提交点；之后的 I/O 错误不能当作未提交继续接受操作。
        // 一笔可带多位玩家：地面目录里有谁还没落盘的变化（例如死亡落包），谁的玩家文件就和这份目录一起写出。
        if (players.isEmpty()) {
            throw new IllegalArgumentException("地面日志至少要带一位玩家");
        }
        var list = new ListTag();
        for (var player : players.entrySet()) {
            var entry = new CompoundTag();
            entry.store("player", UUIDUtil.CODEC, player.getKey());
            entry.put("player_data", player.getValue().copy());
            list.add(entry);
        }
        var transaction = new CompoundTag();
        transaction.putInt("version", FORMAT_VERSION);
        transaction.put("players", list);
        transaction.put("ground_data", groundNbt.copy());
        AtomicNbtFiles.write(directory.resolve("pending.dat"), transaction);
        try {
            recover();
        } catch (IOException failure) {
            throw new RecoveryRequiredException(failure);
        }
    }

    void recover() throws IOException {
        Path pending = directory.resolve("pending.dat");
        if (!Files.exists(pending)) {
            return;
        }
        // 启服、玩家读档之前重放，不依赖上次区块保存到哪一步；重复重放结果相同。
        var transaction = NbtIo.readCompressed(pending, NbtAccounter.unlimitedHeap());
        var groundData = transaction.getCompound("ground_data");
        var players = players(transaction);
        if (groundData.isEmpty() || players.isEmpty()) {
            throw new IOException("地面背包恢复日志损坏，已停止加载");
        }
        AtomicNbtFiles.write(inventoryFile(), groundData.get());
        for (var player : players.entrySet()) {
            AtomicNbtFiles.write(playerDirectory.resolve(player.getKey() + ".dat"), player.getValue());
        }
        Files.delete(pending);
    }

    private static Map<UUID, CompoundTag> players(CompoundTag transaction) throws IOException {
        // 格式 1 只带一位玩家（升级前停机留下的日志也要能重放），格式 2 带一个列表。
        Map<UUID, CompoundTag> players = new LinkedHashMap<>();
        int version = transaction.getIntOr("version", 0);
        if (version == SINGLE_PLAYER_VERSION) {
            readPlayer(transaction, players);
        } else if (version == FORMAT_VERSION) {
            for (var entry : transaction.getListOrEmpty("players")) {
                if (!(entry instanceof CompoundTag player)) {
                    throw new IOException("地面背包恢复日志损坏，已停止加载");
                }
                readPlayer(player, players);
            }
        } else {
            throw new IOException("不支持的地面背包恢复日志版本：" + version);
        }
        return players;
    }

    private static void readPlayer(CompoundTag tag, Map<UUID, CompoundTag> players) throws IOException {
        var player = tag.read("player", UUIDUtil.CODEC);
        var data = tag.getCompound("player_data");
        if (player.isEmpty() || data.isEmpty()) {
            throw new IOException("地面背包恢复日志损坏，已停止加载");
        }
        players.put(player.get(), data.get());
    }

    /** 日志已提交但最终文件未全部写完，宿主必须停止写入并在下次启动恢复。 */
    static final class RecoveryRequiredException extends IOException {
        RecoveryRequiredException(IOException cause) {
            super("地面背包事务已记录，需要停止服务器并恢复", cause);
        }
    }
}

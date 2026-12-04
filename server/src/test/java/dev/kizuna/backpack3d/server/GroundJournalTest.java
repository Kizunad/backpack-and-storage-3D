package dev.kizuna.backpack3d.server;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

class GroundJournalTest {
    @TempDir Path root;

    @Test
    void completedJournalWritesBothSnapshots() throws Exception {
        var journal = new GroundJournal(root.resolve("ground"), root.resolve("players"));
        UUID player = UUID.randomUUID();
        journal.commit(player, value("hand", "empty"), value("ground", "bag"));
        assertEquals(
                "empty",
                read(root.resolve("players/" + player + ".dat"), "hand"));
        assertEquals(
                "bag", read(journal.inventoryFile(), "ground"));
        assertFalse(Files.exists(root.resolve("ground/pending.dat")));
    }

    @Test
    void oneJournalWritesEveryPlayerTiedToTheGround() throws Exception {
        // 死者还没保存时别人改了地面：死者和操作者的玩家文件与地面目录同一笔写出，少一份就可能复制或丢物。
        var journal = new GroundJournal(root.resolve("ground"), root.resolve("players"));
        UUID actor = UUID.randomUUID();
        UUID dead = UUID.randomUUID();
        Map<UUID, CompoundTag> players = new LinkedHashMap<>();
        players.put(actor, value("hand", "bag"));
        players.put(dead, value("hand", "nothing worn"));
        journal.commit(players, value("ground", "empty"));
        assertEquals("bag", read(root.resolve("players/" + actor + ".dat"), "hand"));
        assertEquals("nothing worn", read(root.resolve("players/" + dead + ".dat"), "hand"));
        assertEquals("empty", read(journal.inventoryFile(), "ground"));
    }

    @Test
    void singlePlayerJournalFromOlderBuildStillReplays() throws Exception {
        // 升级前停机留下的格式 1 日志只带一位玩家，新版本启动时照样重放。
        UUID player = UUID.randomUUID();
        var transaction = new CompoundTag();
        transaction.putInt("version", 1);
        transaction.store("player", UUIDUtil.CODEC, player);
        transaction.put("player_data", value("hand", "old"));
        transaction.put("ground_data", value("ground", "old bag"));
        AtomicNbtFiles.write(root.resolve("ground/pending.dat"), transaction);
        var journal = new GroundJournal(root.resolve("ground"), root.resolve("players"));
        journal.recover();
        assertEquals("old", read(root.resolve("players/" + player + ".dat"), "hand"));
        assertEquals("old bag", read(journal.inventoryFile(), "ground"));
        assertFalse(Files.exists(root.resolve("ground/pending.dat")));
    }

    @Test
    void atomicWriteAlsoFlushesItsDirectory() throws Exception {
        // 改名记在目录里，写完还要刷目录；本机文件系统必须支持，失败就当写入失败，不悄悄跳过。
        Path target = root.resolve("flushed/value.dat");
        AtomicNbtFiles.write(target, value("key", "value"));
        assertEquals("value", read(target, "key"));
        assertDoesNotThrow(() -> AtomicNbtFiles.syncDirectory(target.getParent()));
    }

    @Test
    void failedFinalWriteRecoversBothSidesOnRestart() throws Exception {
        Path blockedPlayers = root.resolve("players");
        Files.writeString(blockedPlayers, "not a directory");
        var journal = new GroundJournal(root.resolve("ground"), blockedPlayers);
        UUID player = UUID.randomUUID();
        assertThrows(
                GroundJournal.RecoveryRequiredException.class,
                () -> journal.commit(player, value("hand", "bag"), value("ground", "empty")));
        assertTrue(Files.exists(root.resolve("ground/pending.dat")));
        Files.delete(blockedPlayers);
        // 重启使用新对象，且重复恢复不会再次扣物品或更改最终快照。
        var restarted = new GroundJournal(root.resolve("ground"), blockedPlayers);
        restarted.recover();
        restarted.recover();
        assertEquals(
                "bag",
                read(root.resolve("players/" + player + ".dat"), "hand"));
        assertEquals(
                "empty",
                read(journal.inventoryFile(), "ground"));
    }

    @Test
    void failureBeforeJournalLeavesExistingInventoryUntouched() throws Exception {
        Path blockedGround = root.resolve("ground");
        Files.writeString(blockedGround, "blocked");
        UUID player = UUID.randomUUID();
        Path playerFile = root.resolve("players/" + player + ".dat");
        AtomicNbtFiles.write(playerFile, value("hand", "original"));
        var journal = new GroundJournal(blockedGround, root.resolve("players"));
        assertThrows(
                java.io.IOException.class,
                () -> journal.commit(player, value("hand", "changed"), value("ground", "bag")));
        assertEquals("original", read(playerFile, "hand"));
    }

    private static String read(Path file, String key) throws java.io.IOException {
        return NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getString(key).orElseThrow();
    }

    private static CompoundTag value(String key, String value) {
        var nbt = new CompoundTag();
        nbt.putString(key, value);
        return nbt;
    }
}

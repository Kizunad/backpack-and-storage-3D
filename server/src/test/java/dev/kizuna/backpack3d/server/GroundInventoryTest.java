package dev.kizuna.backpack3d.server;

import static org.junit.jupiter.api.Assertions.*;

import dev.kizuna.backpack3d.TestContainers;
import dev.kizuna.backpack3d.TestRegistries;
import dev.kizuna.backpack3d.item.ContainerItems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

class GroundInventoryTest {
    @BeforeAll
    static void bootstrap() {
        TestRegistries.bootstrap();
    }

    @Test
    void removedContainerOnGroundRejectsTheWholeCatalog() {
        // 已移除的背篓和其他未注册物品一样按损坏数据处理，整个地面目录拒绝加载。
        var stack = ContainerItems.create(TestContainers.POUCH);
        String id = ContainerItems.identity(stack);
        var entry = new GroundInventory.Entry(id, "minecraft:overworld", BlockPos.ZERO, 0, 0, stack);
        CompoundTag root = GroundInventory.write(Map.of(id, entry), TestRegistries.VANILLA);
        root.getListOrEmpty("bags").getCompoundOrEmpty(0).getCompoundOrEmpty("stack").putString("id", "bs3d:back_basket");
        assertThrows(IOException.class, () -> GroundInventory.read(root, TestRegistries.VANILLA));
    }

    @Test
    void catalogIsGroupedByDimensionAndChunkForChunkLoads() {
        // 载入区块只看本块的包：同块两包归一组，邻块、别的维度各自分开。
        var a = entry("minecraft:overworld", new BlockPos(1, 64, 1));
        var b = entry("minecraft:overworld", new BlockPos(15, 70, 15));
        var c = entry("minecraft:overworld", new BlockPos(16, 64, 1));
        var d = entry("minecraft:the_nether", new BlockPos(1, 64, 1));
        var grouped = GroundInventory.byChunk(List.of(a, b, c, d));
        assertEquals(3, grouped.size());
        assertEquals(List.of(a, b), grouped.get(GroundInventory.ChunkKey.of("minecraft:overworld", BlockPos.ZERO)));
        assertEquals(List.of(c), grouped.get(GroundInventory.ChunkKey.of("minecraft:overworld", new BlockPos(16, 0, 0))));
        assertEquals(List.of(d), grouped.get(GroundInventory.ChunkKey.of("minecraft:the_nether", BlockPos.ZERO)));
    }

    private static GroundInventory.Entry entry(String dimension, BlockPos pos) {
        return GroundInventory.Entry.dropped(ContainerItems.create(TestContainers.POUCH), dimension, pos, 0);
    }
}

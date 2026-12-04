package dev.kizuna.backpack3d.gametest;

import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.InventoryAccess;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.ContainerTree;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.LevelResource;

/**
 * 只在玩家身上的转移只改内存，玩家文件跟原版一起在自动存档、下线、停服时写出（停服走的也是
 * PlayerList.saveAll）。和原版从箱子拿东西一样：崩服时玩家与区块一起回到上次存档，不会一边回档一边留着。
 */
public final class PlayerSaveGameTest {
    private static final Identifier SACK = Identifier.fromNamespaceAndPath("bs3d", "ore_sack");
    private static final BlockPos CHEST = new BlockPos(1, 1, 1);
    private static final int CHEST_SLOT = 0;
    private static final int DIAMONDS = 5;
    private static final int APPLES = 3;

    @GameTest
    public void chestToBagLeavesPlayerFileUntilVanillaSaves(GameTestHelper context) throws IOException {
        // 箱子→随身袋之后不存档：磁盘上的玩家文件仍是转移前那份，箱子所在区块也没存，崩服丢掉内存后两边都回到转移前。
        // 若这里立即写玩家文件，崩服后箱子回档还有钻石，玩家文件里也有，就复制了一份。
        ServerPlayer player = context.makeMockServerPlayerInLevel();
        try {
            wearSack(player);
            context.setBlock(CHEST, Blocks.CHEST);
            ChestBlockEntity chest = context.getBlockEntity(CHEST, ChestBlockEntity.class);
            chest.setItem(CHEST_SLOT, new ItemStack(Items.DIAMOND, DIAMONDS));
            saveAll(context);
            byte[] before = Files.readAllBytes(file(context, player));
            store(context, player, chest.removeItemNoUpdate(CHEST_SLOT));
            context.assertTrue(chest.getItem(CHEST_SLOT).isEmpty(), "箱子里的钻石没被取走");
            context.assertTrue(Arrays.equals(before, Files.readAllBytes(file(context, player))),
                    "随身转移后玩家文件被立即改写");
            context.assertTrue(!saved(context, player).equals(storage(player).bs3d$getInventory()),
                    "不存档时磁盘上的库存不该已经是转移后的");
        } finally {
            context.getLevel().getServer().getPlayerList().remove(player);
        }
        context.succeed();
    }

    @GameTest
    public void transferredInventoryReadsBackAfterAutosaveAndLogout(GameTestHelper context) throws IOException {
        // 自动存档、下线（停服同走 saveAll）都把转移后的内存库存原样写出，读回来一致。
        ServerPlayer player = context.makeMockServerPlayerInLevel();
        wearSack(player);
        store(context, player, new ItemStack(Items.DIAMOND, DIAMONDS));
        saveAll(context);
        context.assertTrue(saved(context, player).equals(storage(player).bs3d$getInventory()),
                "自动存档读回的库存和内存不一致");
        store(context, player, new ItemStack(Items.APPLE, APPLES));
        SavedInventory beforeLogout = storage(player).bs3d$getInventory();
        context.getLevel().getServer().getPlayerList().remove(player);
        context.assertTrue(saved(context, player).equals(beforeLogout), "下线保存读回的库存和内存不一致");
        context.succeed();
    }

    private static void wearSack(ServerPlayer player) {
        // 穿戴是前置状态，直接写进内存；放东西走正式的随身收纳接口。
        var registries = player.registryAccess();
        var worn = WornContainer.newBuilder()
                .setStackNbt(StackCodec.encode(ContainerItems.create(SACK), registries))
                .setMount(Mount.WAIST_RIGHT_FRONT)
                .setWaistAngleDegrees(ContainerTree.defaultAngle(Mount.WAIST_RIGHT_FRONT))
                .build();
        storage(player).bs3d$setInventory(storage(player).bs3d$getInventory().toBuilder().addWorn(worn).build());
    }

    private static void store(GameTestHelper context, ServerPlayer player, ItemStack stack) throws IOException {
        context.assertTrue(InventoryAccess.tryStoreCarried(player, stack), "BS3D 收不下 " + stack);
    }

    private static void saveAll(GameTestHelper context) {
        context.getLevel().getServer().getPlayerList().saveAll();
    }

    private static Path file(GameTestHelper context, ServerPlayer player) {
        return context.getLevel().getServer().getWorldPath(LevelResource.PLAYER_DATA_DIR)
                .resolve(player.getStringUUID() + ".dat");
    }

    private static SavedInventory saved(GameTestHelper context, ServerPlayer player) throws IOException {
        var tag = NbtIo.readCompressed(file(context, player), NbtAccounter.unlimitedHeap());
        byte[] bytes = tag.getByteArray(PlayerStorage.NBT_KEY).orElseThrow();
        return SavedInventory.parseFrom(bytes);
    }

    private static PlayerStorage storage(ServerPlayer player) {
        return (PlayerStorage) player;
    }
}

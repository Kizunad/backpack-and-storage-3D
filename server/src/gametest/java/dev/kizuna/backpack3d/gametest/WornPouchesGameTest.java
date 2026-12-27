package dev.kizuna.backpack3d.gametest;

import dev.kizuna.backpack3d.api.WornPouches;
import dev.kizuna.backpack3d.api.WornPouches.PouchCell;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.PlayerAccount;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.ContainerTree;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** 腰上小袋的两步改写：先算整份存档、不碰真实库存，再照它换入。 */
public final class WornPouchesGameTest {
    private static final Identifier PURSE = Identifier.fromNamespaceAndPath("bs3d", "qian_dai");
    private static final int CELLS = 2;
    private static final int COUNT = 7;
    private static final int TOO_MANY = 65;

    @GameTest
    public void imageLeavesTheLiveInventoryAloneAndRestoreAppliesIt(GameTestHelper context) {
        ServerPlayer player = context.makeMockServerPlayerInLevel();
        try {
            wear(player);
            var before = data(player);
            var cells = cells(player);
            context.assertTrue(cells.size() == CELLS && cells.stream().allMatch(cell -> cell.stack().isEmpty()),
                    "空钱袋应当列出两个空格：" + cells);
            var filled = List.of(cells.get(0).with(new ItemStack(Items.GOLD_NUGGET, COUNT)), cells.get(1));

            var image = WornPouches.image(player, new PlayerAccount(player).inventory(), filled);
            context.assertTrue(data(player).equals(before), "只算候选时改了真实库存");

            WornPouches.restore(player, image.data());
            var after = cells(player);
            context.assertTrue(after.get(0).stack().is(Items.GOLD_NUGGET) && after.get(0).stack().getCount() == COUNT
                    && after.get(1).stack().isEmpty(), "换入后袋里不对：" + after);
            context.assertTrue(data(player).getRevision() == before.getRevision() + 1, "袋里变了却没推进修订号");

            var same = WornPouches.image(player, new PlayerAccount(player).inventory(), after);
            WornPouches.restore(player, same.data());
            context.assertTrue(data(player).getRevision() == before.getRevision() + 1, "袋里没变却推进了修订号");
        } finally {
            context.getLevel().getServer().getPlayerList().remove(player);
        }
        context.succeed();
    }

    @GameTest
    public void impossibleRewritesAreRefusedWhole(GameTestHelper context) {
        ServerPlayer player = context.makeMockServerPlayerInLevel();
        try {
            wear(player);
            var before = data(player);
            var cell = cells(player).getFirst();
            context.assertTrue(StackCodec.itemId(before.getWorn(0).getStackNbt()).equals(PURSE), "没解开时认错了种类");
            refuse(context, player, cell.with(new ItemStack(Items.GOLD_NUGGET, TOO_MANY)), "超过堆叠上限");
            refuse(context, player, cell.with(ContainerItems.create(PURSE)), "袋里再塞一只容器");
            refuse(context, player, new PouchCell(cell.container(), 0, 0, CELLS, new ItemStack(Items.GOLD_NUGGET)),
                    "袋子外面的格");
            context.assertTrue(data(player).equals(before), "被拒绝的改写动了库存");
        } finally {
            context.getLevel().getServer().getPlayerList().remove(player);
        }
        context.succeed();
    }

    private static void refuse(GameTestHelper context, ServerPlayer player, PouchCell cell, String what) {
        try {
            WornPouches.image(player, new PlayerAccount(player).inventory(), List.of(cell));
        } catch (IllegalArgumentException refused) {
            return;
        }
        context.fail("应当拒绝：" + what);
    }

    private static List<PouchCell> cells(ServerPlayer player) {
        return WornPouches.cells(player, PURSE::equals, stack -> stack.is(Items.GOLD_NUGGET));
    }

    private static void wear(ServerPlayer player) {
        var worn = WornContainer.newBuilder()
                .setStackNbt(StackCodec.encode(ContainerItems.create(PURSE), player.registryAccess()))
                .setMount(Mount.WAIST_RIGHT_FRONT)
                .setWaistAngleDegrees(ContainerTree.defaultAngle(Mount.WAIST_RIGHT_FRONT));
        var storage = (PlayerStorage) player;
        storage.bs3d$setInventory(data(player).toBuilder().addWorn(worn).build());
    }

    private static SavedInventory data(ServerPlayer player) {
        return ((PlayerStorage) player).bs3d$getInventory();
    }
}

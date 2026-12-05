package dev.kizuna.backpack3d.gametest;

import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.OrthogonalRotation;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Container;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Item;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.MoveRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Phase;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Size;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Transfer;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.ImmediateTransfer;
import dev.kizuna.backpack3d.server.PlayerAccount;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.server.VolumeServer;
import dev.kizuna.backpack3d.service.ContainerTree;
import dev.kizuna.backpack3d.service.TransferService;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * 快速存取在真服务器上的规矩：长条物品转个方向放得下就存进去；哪儿都放不下时库存和收据原样、给出原因；
 * 「优先存入」的容器先于腰挂；取出时先并进同种物品的堆、再找空格，物品栏满了拒绝。
 * 走会话处理 bs3d:move 用的同一个入口（ImmediateTransfer），物品占格读真数据包里的规则。
 */
public final class QuickStoreGameTest {
    private static final Identifier COIN_BOX = Identifier.fromNamespaceAndPath("bs3d", "coin_box");
    private static final Identifier POUCH = Identifier.fromNamespaceAndPath("bs3d", "herb_pouch");
    private static final Identifier BASKET = Identifier.fromNamespaceAndPath("bs3d", "gu_jia_bei_lou");
    /** 铁镐在数据包规则里竖着占两格；钱匣内部宽 2、高 1、深 1，竖着进不去，放倒正好。 */
    private static final Size UPRIGHT_TOOL = Volumes.size(1, 2, 1);
    private static final Size LYING_TOOL = Volumes.size(2, 1, 1);
    private static final BlockPos STAND = new BlockPos(1, 1, 1);
    private static final int FLOOR_SIDE = 3;
    private static final int STACK = 64;
    private static final int PARTIAL = 60;
    private static final int STORED = 10;
    private static final int PARTIAL_SLOT = 4;
    private static final String CARRIED_FULL = "随身容器里放不下";
    private static final String INVENTORY_FULL = "原版背包已满";

    @GameTest
    public void longItemIsStoredTurnedWhenUprightDoesNotFit(GameTestHelper context) throws IOException {
        ServerPlayer player = player(context);
        try {
            wear(player, worn(player, COIN_BOX, Mount.WAIST_RIGHT_FRONT));
            ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
            context.assertTrue(VolumeServer.RULES.material(pickaxe).size().equals(UPRIGHT_TOOL),
                    "夹具前提变了：铁镐的占格不是竖着两格，而是 " + VolumeServer.RULES.material(pickaxe).size());
            player.getInventory().setItem(0, pickaxe.copy());
            SavedInventory before = data(player);

            // 不试别的朝向：竖着进不了钱匣，拒绝，什么都没变。
            String refused = rejected(player, deposit(player, 0).setTarget(Volumes.CARRIED).setAutoPlace(true).build());
            context.assertTrue(CARRIED_FULL.equals(refused), "不试朝向时的拒绝原因不对：" + refused);
            context.assertTrue(data(player).equals(before), "被拒绝的存入改了业务库存");

            // 试遍朝向：放倒存进去。
            Transfer done = execute(player, deposit(player, 0).setTarget(Volumes.CARRIED).setAutoPlace(true)
                    .setAnyOrientation(true).build());
            context.assertTrue(done.getPhase() == Phase.COMPLETED, "试遍朝向后没有存成：" + done.getDetail());
            context.assertTrue(player.getInventory().getItem(0).isEmpty(), "存进去以后物品栏那一格还有东西");
            List<Item> stored = stored(player);
            context.assertTrue(stored.size() == 1, "钱匣里应当只有铁镐一件：" + stored.size());
            Item tool = stored.getFirst();
            context.assertTrue(tool.getOrientation() != 0, "铁镐应当是转过方向存的");
            context.assertTrue(tool.getSize().equals(LYING_TOOL), "铁镐应当放倒占两格宽：" + tool.getSize());
            context.assertTrue(OrthogonalRotation.size(UPRIGHT_TOOL, tool.getOrientation()).equals(LYING_TOOL),
                    "记下的朝向和占格对不上");
            context.assertTrue(ItemStack.matches(pickaxe, StackCodec.decode(tool.getStackNbt(), player.registryAccess())),
                    "存进去的不是原来那把铁镐");
            context.assertTrue(data(player).getRevision() == before.getRevision() + 1, "存入没有推进修订号");
            context.assertTrue(data(player).getReceiptsCount() == before.getReceiptsCount() + 1, "存入没有留下收据");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void nothingFitsLeavesInventoryAndReceiptsUntouchedAndSaysWhy(GameTestHelper context) throws IOException {
        ServerPlayer player = player(context);
        try {
            wear(player, worn(player, COIN_BOX, Mount.WAIST_RIGHT_FRONT));
            // 钱匣两格先占掉一格，剩下一格无论怎么转都放不下占两格的铁镐。
            player.getInventory().setItem(0, new ItemStack(Items.APPLE));
            execute(player, deposit(player, 0).setTarget(Volumes.CARRIED).setAutoPlace(true).build());
            ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
            pickaxe.setDamageValue(7);
            player.getInventory().setItem(2, pickaxe.copy());
            player.getInventory().setItem(5, new ItemStack(Items.BREAD, 3));
            SavedInventory before = data(player);
            List<ItemStack> inventory = snapshot(player);

            String refused = rejected(player, deposit(player, 2).setTarget(Volumes.CARRIED).setAutoPlace(true)
                    .setAnyOrientation(true).build());
            // 会话把这句原因原样写进回执的 detail，客户端状态行显示的就是它。
            context.assertTrue(CARRIED_FULL.equals(refused), "放不下时的原因不对：" + refused);
            context.assertTrue(data(player).equals(before), "放不下时业务库存或收据变了");
            context.assertTrue(data(player).getReceiptsCount() == before.getReceiptsCount(), "放不下时多了收据");
            context.assertTrue(same(inventory, snapshot(player)), "放不下时原版物品栏变了");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void preferredContainerIsFilledBeforeWaist(GameTestHelper context) throws IOException {
        ServerPlayer player = player(context);
        try {
            wear(player, worn(player, POUCH, Mount.WAIST_RIGHT_FRONT), worn(player, BASKET, Mount.TORSO_BACK));
            String pouch = bag(player, Mount.WAIST_RIGHT_FRONT);
            String basket = bag(player, Mount.TORSO_BACK);

            player.getInventory().setItem(0, new ItemStack(Items.APPLE));
            execute(player, deposit(player, 0).setTarget(Volumes.CARRIED).setAutoPlace(true)
                    .setAnyOrientation(true).setPreferred(basket).build());
            context.assertTrue(holder(player, Items.APPLE).equals(basket), "设了优先存入背篓，东西却没进背篓");

            // 对照：没设优先时同样的存入进腰挂。
            player.getInventory().setItem(0, new ItemStack(Items.BREAD));
            execute(player, deposit(player, 0).setTarget(Volumes.CARRIED).setAutoPlace(true)
                    .setAnyOrientation(true).build());
            context.assertTrue(holder(player, Items.BREAD).equals(pouch), "没设优先时应当先进腰挂");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void takingOutMergesIntoStacksFirstThenUsesEmptySlotAndRejectsWhenFull(GameTestHelper context)
            throws IOException {
        ServerPlayer player = player(context);
        try {
            wear(player, worn(player, BASKET, Mount.TORSO_BACK));
            player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, STORED));
            execute(player, deposit(player, 0).setTarget(Volumes.CARRIED).setAutoPlace(true).build());
            player.getInventory().setItem(0, new ItemStack(Items.IRON_PICKAXE));
            execute(player, deposit(player, 0).setTarget(Volumes.CARRIED).setAutoPlace(true).build());

            // 物品栏第 5 格有一堆差 4 个满的圆石：取出的 10 个先补满它，剩下 6 个进一个空格。
            player.getInventory().setItem(PARTIAL_SLOT, new ItemStack(Items.COBBLESTONE, PARTIAL));
            execute(player, take(player, Items.COBBLESTONE));
            Inventory inventory = player.getInventory();
            context.assertTrue(inventory.getItem(PARTIAL_SLOT).getCount() == STACK, "取出没有先并进已有的那一堆："
                    + inventory.getItem(PARTIAL_SLOT));
            int rest = 0;
            int restSlots = 0;
            for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (slot != PARTIAL_SLOT && stack.is(Items.COBBLESTONE)) {
                    rest += stack.getCount();
                    restSlots++;
                }
            }
            context.assertTrue(rest == PARTIAL + STORED - STACK && restSlots == 1,
                    "并堆剩下的应当整个进一个空格：" + rest + " 个分在 " + restSlots + " 格");
            context.assertTrue(stored(player).size() == 1, "圆石取出后背篓里应当只剩铁镐");

            // 物品栏 36 格全满、没有能并的堆：取铁镐被拒绝，两边都不变。
            for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
                inventory.setItem(slot, new ItemStack(Items.DIRT, STACK));
            }
            SavedInventory before = data(player);
            List<ItemStack> full = snapshot(player);
            String refused = rejected(player, take(player, Items.IRON_PICKAXE));
            context.assertTrue(INVENTORY_FULL.equals(refused), "物品栏满时的拒绝原因不对：" + refused);
            context.assertTrue(data(player).equals(before), "被拒绝的取出改了业务库存");
            context.assertTrue(same(full, snapshot(player)), "被拒绝的取出改了物品栏");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    // ---------------------------------------------------------------- 夹具

    private static ServerPlayer player(GameTestHelper context) {
        for (int x = 0; x < FLOOR_SIDE; x++) {
            for (int z = 0; z < FLOOR_SIDE; z++) {
                context.setBlock(x, 0, z, Blocks.STONE);
            }
        }
        ServerPlayer player = context.makeMockServerPlayerInLevel();
        Vec3 feet = context.absoluteVec(Vec3.atBottomCenterOf(STAND));
        player.snapTo(feet.x, feet.y, feet.z, 0, 0);
        // 原版测试玩家是创造模式；存取规矩按生存玩家验。
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        return player;
    }

    private static void remove(GameTestHelper context, ServerPlayer player) {
        context.getLevel().getServer().getPlayerList().remove(player);
    }

    private static WornContainer worn(ServerPlayer player, Identifier type, Mount mount) {
        return WornContainer.newBuilder()
                .setStackNbt(StackCodec.encode(ContainerItems.create(type), player.registryAccess()))
                .setMount(mount)
                .setWaistAngleDegrees(ContainerTree.defaultAngle(mount))
                .build();
    }

    /** 穿戴是前置状态，直接写存档；之后的存取都走正式入口。 */
    private static void wear(ServerPlayer player, WornContainer... worn) {
        var storage = (PlayerStorage) player;
        storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder().addAllWorn(List.of(worn)).build());
    }

    private static SavedInventory data(ServerPlayer player) {
        return ((PlayerStorage) player).bs3d$getInventory();
    }

    private static Transfer execute(ServerPlayer player, MoveRequest request) throws IOException {
        var service = new TransferService(stack -> VolumeServer.RULES.material(stack).size());
        return new ImmediateTransfer(service, VolumeServer.RULES).execute(new PlayerAccount(player), request);
    }

    /** 这次请求应当被拒绝；返回拒绝原因，没被拒绝就让用例失败。 */
    private static String rejected(ServerPlayer player, MoveRequest request) throws IOException {
        try {
            execute(player, request);
        } catch (IllegalArgumentException refusal) {
            return refusal.getMessage();
        }
        throw new IllegalStateException("本该被拒绝的请求通过了：" + request.getTarget());
    }

    private static MoveRequest.Builder deposit(ServerPlayer player, int slot) {
        return MoveRequest.newBuilder()
                .setOperation(UUID.randomUUID().toString())
                .setRevision(data(player).getRevision())
                .setPlayerSlot(slot)
                .setStackFingerprint(StackCodec.fingerprint(player.getInventory().getItem(slot), player.registryAccess()));
    }

    /** 把随身容器里这种物品自动取回物品栏。 */
    private static MoveRequest take(ServerPlayer player, net.minecraft.world.item.Item type) {
        String id = stored(player).stream()
                .filter(item -> StackCodec.decode(item.getStackNbt(), player.registryAccess()).is(type))
                .findFirst().orElseThrow().getId();
        return MoveRequest.newBuilder()
                .setOperation(UUID.randomUUID().toString())
                .setRevision(data(player).getRevision())
                .setItem(id)
                .setTarget(Volumes.PLAYER)
                .build();
    }

    private static ContainerTree tree(ServerPlayer player) {
        return new ContainerTree(player.registryAccess(), data(player), new PlayerAccount(player).inventory());
    }

    /** 随身容器里装着的物品，不含身上挂着的容器本身。 */
    private static List<Item> stored(ServerPlayer player) {
        return tree(player).items().stream()
                .filter(item -> !item.getContainer().equals(Volumes.WORN))
                .toList();
    }

    private static String bag(ServerPlayer player, Mount mount) {
        return tree(player).containers().stream()
                .filter(container -> container.getWorn() && container.getMount() == mount)
                .map(Container::getId)
                .findFirst().orElseThrow();
    }

    /** 这种物品现在装在哪件容器里。 */
    private static String holder(ServerPlayer player, net.minecraft.world.item.Item type) {
        return stored(player).stream()
                .filter(item -> StackCodec.decode(item.getStackNbt(), player.registryAccess()).is(type))
                .findFirst().orElseThrow().getContainer();
    }

    private static List<ItemStack> snapshot(ServerPlayer player) {
        List<ItemStack> copy = new ArrayList<>();
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            copy.add(player.getInventory().getItem(slot).copy());
        }
        return copy;
    }

    private static boolean same(List<ItemStack> left, List<ItemStack> right) {
        if (left.size() != right.size()) {
            return false;
        }
        for (int index = 0; index < left.size(); index++) {
            if (!ItemStack.matches(left.get(index), right.get(index))) {
                return false;
            }
        }
        return true;
    }
}

package dev.kizuna.backpack3d.gametest;

import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Item;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.MoveRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.ImmediateTransfer;
import dev.kizuna.backpack3d.server.InventoryAccess;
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
 * 按数量取出（{@link InventoryAccess#takeStored}）在真服务器上的规矩：取一个、取一部分、取整组；
 * 物品栏放不下所取的数量时整笔拒绝并说最多放得下几个；修订号过期、物品已不在时拒绝；库存一律不被改坏。
 */
public final class StoredTakeGameTest {
    private static final Identifier BASKET = Identifier.fromNamespaceAndPath("bs3d", "gu_jia_bei_lou");
    private static final Identifier POUCH = Identifier.fromNamespaceAndPath("bs3d", "herb_pouch");
    private static final BlockPos STAND = new BlockPos(1, 1, 1);
    private static final int FLOOR_SIDE = 3;
    private static final int STACK = 64;
    private static final int STORED = 10;
    private static final int HALF = 5;
    /** 物品栏上面三排的第一格：没有能并的栈时，取出的物品落在这里。 */
    private static final int FIRST_UPPER_SLOT = 9;
    private static final int HOTBAR_SLOT = 4;
    private static final int NEARLY_FULL = 60;
    private static final int ROOM_LEFT = 3;

    @GameTest
    public void takingOneLeavesTheRestWhereItWas(GameTestHelper context) throws IOException {
        ServerPlayer player = player(context);
        try {
            String id = basketOfCobblestone(player);
            Item before = item(player, id);
            long revision = data(player).getRevision();

            ItemStack moved = InventoryAccess.takeStored(player, revision, id, 1);

            context.assertTrue(moved.is(Items.COBBLESTONE) && moved.getCount() == 1, "返回的应当是取出的那一个：" + moved);
            context.assertTrue(data(player).getRevision() == revision + 1, "取出没有推进修订号");
            Item after = item(player, id);
            context.assertTrue(count(player, after) == STORED - 1, "背篓里应当剩 " + (STORED - 1) + " 个：" + count(player, after));
            context.assertTrue(after.getCell().equals(before.getCell()) && after.getOrientation() == before.getOrientation()
                    && after.getContainer().equals(before.getContainer()), "剩下的那组不该换位置或朝向");
            ItemStack taken = player.getInventory().getItem(FIRST_UPPER_SLOT);
            context.assertTrue(taken.is(Items.COBBLESTONE) && taken.getCount() == 1,
                    "取出的一个应当落在物品栏上面三排的第一格：" + taken);
            context.assertTrue(carried(player, Items.COBBLESTONE) == 1, "物品栏里应当只多一个圆石");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void takingHalfTopsUpStacksBeforeUsingAnEmptySlot(GameTestHelper context) throws IOException {
        ServerPlayer player = player(context);
        try {
            String id = basketOfCobblestone(player);
            // 快捷栏里有一堆差 4 个满的圆石：取 5 个，先补满它，剩 1 个进上面三排的第一格。
            player.getInventory().setItem(HOTBAR_SLOT, new ItemStack(Items.COBBLESTONE, NEARLY_FULL));

            InventoryAccess.takeStored(player, data(player).getRevision(), id, HALF);

            context.assertTrue(count(player, item(player, id)) == STORED - HALF, "背篓里应当剩一半");
            context.assertTrue(player.getInventory().getItem(HOTBAR_SLOT).getCount() == STACK,
                    "取出没有先并进已有的那一堆：" + player.getInventory().getItem(HOTBAR_SLOT));
            ItemStack rest = player.getInventory().getItem(FIRST_UPPER_SLOT);
            context.assertTrue(rest.is(Items.COBBLESTONE) && rest.getCount() == NEARLY_FULL + HALF - STACK,
                    "并堆剩下的应当进上面三排的第一格：" + rest);
            context.assertTrue(carried(player, Items.COBBLESTONE) == NEARLY_FULL + HALF, "物品栏里的圆石总数不对");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void takingTheWholeGroupRemovesItFromTheContainer(GameTestHelper context) throws IOException {
        ServerPlayer player = player(context);
        try {
            String id = basketOfCobblestone(player);

            InventoryAccess.takeStored(player, data(player).getRevision(), id, STORED);

            context.assertTrue(stored(player).stream().noneMatch(item -> item.getId().equals(id)),
                    "整组取走以后背篓里不该还有这一组");
            context.assertTrue(carried(player, Items.COBBLESTONE) == STORED, "整组应当都到了物品栏");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void moreThanTheInventoryCanHoldIsRefusedWholeAndSaysHowManyFit(GameTestHelper context) throws IOException {
        ServerPlayer player = player(context);
        try {
            String id = basketOfCobblestone(player);
            // 物品栏 36 格塞满泥土，只留一堆差 3 个满的圆石：最多还放得下 3 个。
            Inventory inventory = player.getInventory();
            for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
                inventory.setItem(slot, new ItemStack(Items.DIRT, STACK));
            }
            inventory.setItem(HOTBAR_SLOT, new ItemStack(Items.COBBLESTONE, STACK - ROOM_LEFT));
            SavedInventory before = data(player);
            List<ItemStack> held = snapshot(player);

            String refused = refused(player, before.getRevision(), id, HALF);
            context.assertTrue(("物品栏最多还能放 " + ROOM_LEFT + " 个").equals(refused), "拒绝原因不对：" + refused);
            context.assertTrue(data(player).equals(before), "被拒绝的取出改了业务库存");
            context.assertTrue(same(held, snapshot(player)), "被拒绝的取出改了物品栏");

            // 正好取放得下的数量：通过。
            InventoryAccess.takeStored(player, before.getRevision(), id, ROOM_LEFT);
            context.assertTrue(count(player, item(player, id)) == STORED - ROOM_LEFT, "取 3 个以后背篓里应当剩 7 个");
            context.assertTrue(inventory.getItem(HOTBAR_SLOT).getCount() == STACK, "3 个应当正好补满那一堆");

            // 现在一个都放不下：原因换成没有空位。
            SavedInventory full = data(player);
            String none = refused(player, full.getRevision(), id, 1);
            context.assertTrue("物品栏没有空位".equals(none), "一个都放不下时的原因不对：" + none);
            context.assertTrue(data(player).equals(full), "被拒绝的取出改了业务库存");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void staleRevisionOrGoneItemIsRefused(GameTestHelper context) throws IOException {
        ServerPlayer player = player(context);
        try {
            String id = basketOfCobblestone(player);
            long old = data(player).getRevision();
            // 别的操作先动了背包（这里是先取走一个）：拿旧修订号再取，拒绝。
            InventoryAccess.takeStored(player, old, id, 1);
            SavedInventory before = data(player);
            List<ItemStack> held = snapshot(player);
            String stale = refused(player, old, id, 1);
            context.assertTrue("背包已变化，请重新选择物品".equals(stale), "修订号过期时的原因不对：" + stale);
            context.assertTrue(data(player).equals(before) && same(held, snapshot(player)), "被拒绝的取出改了库存");

            // 这一组已经被整组取走：用最新的修订号取它，拒绝。
            InventoryAccess.takeStored(player, before.getRevision(), id, STORED - 1);
            SavedInventory emptied = data(player);
            String gone = refused(player, emptied.getRevision(), id, 1);
            context.assertTrue("物品已不存在".equals(gone), "物品已不在时的原因不对：" + gone);
            context.assertTrue(data(player).equals(emptied), "被拒绝的取出改了业务库存");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void countOutOfRangeAndContainersAreRefused(GameTestHelper context) throws IOException {
        ServerPlayer player = player(context);
        try {
            String id = basketOfCobblestone(player);
            // 背篓里再放一只灵草囊：容器不经按数量取出走。
            player.getInventory().setItem(0, ContainerItems.create(POUCH));
            execute(player, deposit(player, 0).setTarget(Volumes.CARRIED).setAutoPlace(true).build());
            String pouch = stored(player).stream()
                    .filter(item -> !item.getId().equals(id)).findFirst().orElseThrow().getId();
            SavedInventory before = data(player);
            List<ItemStack> held = snapshot(player);
            String range = "取出数量应当在 1 到 " + STORED + " 之间";

            String zero = refused(player, before.getRevision(), id, 0);
            context.assertTrue(range.equals(zero), "数量为 0 时的原因不对：" + zero);
            String tooMany = refused(player, before.getRevision(), id, STORED + 1);
            context.assertTrue(range.equals(tooMany), "数量超过这一组时的原因不对：" + tooMany);
            String container = refused(player, before.getRevision(), pouch, 1);
            context.assertTrue("容器、穿戴物品和挂件不能改写".equals(container), "取容器时的原因不对：" + container);
            context.assertTrue(data(player).equals(before) && same(held, snapshot(player)), "被拒绝的取出改了库存");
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

    /** 背上一只背篓，里面一组 10 个圆石，物品栏清空；返回这组圆石的实例号。穿戴是前置状态，直接写存档。 */
    private static String basketOfCobblestone(ServerPlayer player) throws IOException {
        var storage = (PlayerStorage) player;
        var worn = WornContainer.newBuilder()
                .setStackNbt(StackCodec.encode(ContainerItems.create(BASKET), player.registryAccess()))
                .setMount(Mount.TORSO_BACK)
                .setWaistAngleDegrees(ContainerTree.defaultAngle(Mount.TORSO_BACK))
                .build();
        storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder().addWorn(worn).build());
        player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, STORED));
        execute(player, deposit(player, 0).setTarget(Volumes.CARRIED).setAutoPlace(true).build());
        if (!player.getInventory().getItem(0).isEmpty()) {
            throw new IllegalStateException("夹具没有把圆石存进背篓");
        }
        return stored(player).getFirst().getId();
    }

    private static SavedInventory data(ServerPlayer player) {
        return ((PlayerStorage) player).bs3d$getInventory();
    }

    private static void execute(ServerPlayer player, MoveRequest request) throws IOException {
        var service = new TransferService(stack -> VolumeServer.RULES.material(stack).size());
        new ImmediateTransfer(service, VolumeServer.RULES).execute(new PlayerAccount(player), request);
    }

    private static MoveRequest.Builder deposit(ServerPlayer player, int slot) {
        return MoveRequest.newBuilder()
                .setOperation(UUID.randomUUID().toString())
                .setRevision(data(player).getRevision())
                .setPlayerSlot(slot)
                .setStackFingerprint(StackCodec.fingerprint(player.getInventory().getItem(slot), player.registryAccess()));
    }

    /** 这次取出应当被拒绝；返回拒绝原因，没被拒绝就让用例失败。 */
    private static String refused(ServerPlayer player, long revision, String item, int count) {
        try {
            InventoryAccess.takeStored(player, revision, item, count);
        } catch (IllegalArgumentException refusal) {
            return refusal.getMessage();
        }
        throw new IllegalStateException("本该被拒绝的取出通过了：" + count + " 个");
    }

    /** 随身容器里装着的物品，不含身上挂着的容器本身。 */
    private static List<Item> stored(ServerPlayer player) {
        return new ContainerTree(player.registryAccess(), data(player), new PlayerAccount(player).inventory())
                .items().stream()
                .filter(item -> !item.getContainer().equals(Volumes.WORN))
                .toList();
    }

    private static Item item(ServerPlayer player, String id) {
        return stored(player).stream().filter(item -> item.getId().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalStateException("随身容器里没有这一组了"));
    }

    private static int count(ServerPlayer player, Item item) {
        return StackCodec.decode(item.getStackNbt(), player.registryAccess()).getCount();
    }

    /** 物品栏 36 格里这种物品一共多少个。 */
    private static int carried(ServerPlayer player, net.minecraft.world.item.Item type) {
        int total = 0;
        for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(type)) {
                total += stack.getCount();
            }
        }
        return total;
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

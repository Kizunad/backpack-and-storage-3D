package dev.kizuna.backpack3d.gametest;

import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.Messages;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Item;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.MoveRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.GroundInventory;
import dev.kizuna.backpack3d.server.ImmediateTransfer;
import dev.kizuna.backpack3d.server.InventoryAccess;
import dev.kizuna.backpack3d.server.PlayerAccount;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.server.VolumeServer;
import dev.kizuna.backpack3d.service.ContainerTree;
import dev.kizuna.backpack3d.service.CursorTransfer;
import dev.kizuna.backpack3d.service.TransferService;
import dev.kizuna.inventoryui.protocol.pb.WireProtocol.Envelope;
import dev.kizuna.inventoryui.protocol.pb.WireProtocol.Kind;
import dev.kizuna.inventoryui.server.ServerModuleRegistry;
import dev.kizuna.inventoryui.server.ServerProtocol;
import dev.kizuna.inventoryui.server.ServerRouter;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 同种物品合并（用户 12-26：「为什么有些能堆叠的物品在背包里面不会自动堆叠」）：
 * 拖到没满的同种物品上并进去，并不完的留在来源；由服务端找位置的存入先补满再占空位。
 */
public final class StackMergeGameTest {
    /** 灵草囊内部 1×2×2，正好四格。 */
    private static final Identifier POUCH = Identifier.fromNamespaceAndPath("bs3d", "herb_pouch");
    private static final Identifier BASKET = Identifier.fromNamespaceAndPath("bs3d", "gu_jia_bei_lou");
    private static final BlockPos STAND = new BlockPos(3, 1, 3);
    private static final BlockPos BAG_FLOOR = new BlockPos(3, 0, 5);
    private static final int FLOOR_SIDE = 7;
    private static final int STACK = 64;
    private static final String BLOCKED = "目标格被占用或空间不足";

    @GameTest
    public void droppingOnTheSameItemMerges(GameTestHelper context) throws IOException {
        ServerPlayer player = player(context);
        try {
            wear(player, POUCH, Mount.WAIST_RIGHT_FRONT);
            store(player, new ItemStack(Items.APPLE, 10));
            Item held = stored(player).getFirst();
            give(player, new ItemStack(Items.APPLE, 20));
            execute(player, dropOn(player, held));
            context.assertTrue(player.getInventory().getItem(0).isEmpty(), "并完以后手里还有");
            Item merged = only(context, player);
            context.assertTrue(count(player, merged) == 30, "并完的数量不对：" + count(player, merged));
            context.assertTrue(merged.getId().equals(held.getId()) && merged.getCell().equals(held.getCell()),
                    "原来那组换了身份或挪了格子");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void overflowStaysAtTheSource(GameTestHelper context) throws IOException {
        ServerPlayer player = player(context);
        try {
            wear(player, POUCH, Mount.WAIST_RIGHT_FRONT);
            store(player, new ItemStack(Items.APPLE, 60));
            Item held = stored(player).getFirst();
            give(player, new ItemStack(Items.APPLE, 10));
            // 囊里还有空格也不另找：拖到哪组就只并那组。
            execute(player, dropOn(player, held));
            context.assertTrue(count(player, only(context, player)) == STACK, "没有并满");
            context.assertTrue(player.getInventory().getItem(0).getCount() == 6, "剩下的没留在手里");
            // 已经满了：拒绝，两边都不动。
            String refused = rejected(player, dropOn(player, held));
            context.assertTrue("这一组已经满了".equals(refused), "满了的原因不对：" + refused);
            context.assertTrue(player.getInventory().getItem(0).getCount() == 6, "被拒后手里的数量变了");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void overflowInsideTheBagKeepsItsCell(GameTestHelper context) throws IOException {
        // 内景里的一组拖到另一组上：剩下的还在自己原来的格子，实例号不变。
        ServerPlayer player = player(context);
        try {
            wear(player, POUCH, Mount.WAIST_RIGHT_FRONT);
            String pouch = bag(player, Mount.WAIST_RIGHT_FRONT);
            give(player, new ItemStack(Items.APPLE, 40));
            execute(player, deposit(player).setTarget(pouch).setCell(Volumes.cell(0, 0, 0)).build());
            give(player, new ItemStack(Items.APPLE, 30));
            execute(player, deposit(player).setTarget(pouch).setCell(Volumes.cell(0, 1, 1)).build());
            Item target = at(player, 0, 0, 0);
            Item moving = at(player, 0, 1, 1);
            execute(player, request(player).setItem(moving.getId()).setTarget(pouch).setCell(target.getCell()).build());
            context.assertTrue(count(player, at(player, 0, 0, 0)) == STACK, "没有并满");
            Item rest = at(player, 0, 1, 1);
            context.assertTrue(count(player, rest) == 6 && rest.getId().equals(moving.getId()), "剩下的没留在原来那格");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void differentDataDoesNotMerge(GameTestHelper context) throws IOException {
        // 改过名字的和没改过的不是同一种：拖上去被拒，自动存入另占一格。
        ServerPlayer player = player(context);
        try {
            wear(player, POUCH, Mount.WAIST_RIGHT_FRONT);
            store(player, new ItemStack(Items.APPLE, 10));
            Item held = stored(player).getFirst();
            ItemStack named = new ItemStack(Items.APPLE, 5);
            named.set(DataComponents.CUSTOM_NAME, Component.literal("供果"));
            give(player, named);
            String refused = rejected(player, dropOn(player, held));
            context.assertTrue(BLOCKED.equals(refused), "拒绝原因不对：" + refused);
            context.assertTrue(ItemStack.matches(player.getInventory().getItem(0), named), "被拒后手里的东西变了");
            execute(player, deposit(player).setTarget(Volumes.CARRIED).setAutoPlace(true).build());
            context.assertTrue(stored(player).size() == 2, "名字不同的叠到了一起");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void automaticStoreTopsUpFirst(GameTestHelper context) throws IOException {
        // 连存三次 30 个：64 + 26，占两格，不是三格。
        ServerPlayer player = player(context);
        try {
            wear(player, POUCH, Mount.WAIST_RIGHT_FRONT);
            for (int round = 0; round < 3; round++) {
                store(player, new ItemStack(Items.APPLE, 30));
            }
            List<Integer> counts = stored(player).stream().map(item -> count(player, item)).sorted().toList();
            context.assertTrue(counts.equals(List.of(26, STACK)), "三次存入以后各组是 " + counts);
            // 附属用的入口走同一条路。
            context.assertTrue(InventoryAccess.tryStoreCarried(player, new ItemStack(Items.APPLE, 38)), "附属入口没收下");
            context.assertTrue(stored(player).size() == 2 && total(player) == 2 * STACK, "附属入口没有先补满");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void fullBagTakesWhatStillMerges(GameTestHelper context) throws IOException {
        // 四格都占着，其中一组苹果 60 个：再存 10 个，并进 4 个，剩 6 个留在手里；附属入口只有整组收下和不收两种。
        ServerPlayer player = player(context);
        try {
            wear(player, POUCH, Mount.WAIST_RIGHT_FRONT);
            store(player, new ItemStack(Items.APPLE, 60));
            for (var filler : List.of(Items.BREAD, Items.CARROT, Items.POTATO)) {
                store(player, new ItemStack(filler));
            }
            SavedInventory before = data(player);
            ItemStack offered = new ItemStack(Items.APPLE, 10);
            context.assertTrue(!InventoryAccess.tryStoreCarried(player, offered), "附属入口收下了放不完的一组");
            context.assertTrue(offered.getCount() == 10 && data(player).equals(before), "附属入口没收却动了库存");
            store(player, offered);
            context.assertTrue(player.getInventory().getItem(0).getCount() == 6, "剩下的没留在手里");
            context.assertTrue(total(player) == STACK, "包里的苹果数不对：" + total(player));
            // 没有同种可补又没有空位：照旧整笔拒绝。
            String refused = rejected(player, deposit(player).setTarget(Volumes.CARRIED).setAutoPlace(true).build());
            context.assertTrue("随身容器里放不下".equals(refused), "放不下的原因不对：" + refused);
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void nestedBagsMergeToo(GameTestHelper context) throws IOException {
        // 背篓里套一只灵草囊，苹果在囊里：快捷存入补进囊里那组；直接拖到囊里那组上也一样。
        ServerPlayer player = player(context);
        try {
            wear(player, BASKET, Mount.TORSO_BACK);
            ItemStack pouch = ContainerItems.create(POUCH);
            String inner = ContainerItems.identity(pouch);
            store(player, pouch);
            give(player, new ItemStack(Items.APPLE, 10));
            execute(player, deposit(player).setTarget(inner).setAutoPlace(true).build());
            store(player, new ItemStack(Items.APPLE, 20));
            Item apples = apples(player).getFirst();
            context.assertTrue(apples(player).size() == 1 && apples.getContainer().equals(inner)
                    && count(player, apples) == 30, "快捷存入没补进子容器里那组");
            give(player, new ItemStack(Items.APPLE, 5));
            execute(player, dropOn(player, apples));
            context.assertTrue(apples(player).size() == 1 && total(player) == 35, "拖到子容器里那组上没有并进去");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void twoRequestsFromTheSameSnapshotCannotBothMerge(GameTestHelper context) throws IOException {
        // 同一份快照上发出两次合并：第二次修订号已经旧了，被拒，总数不变；重发第一次不会再并一遍。
        ServerPlayer player = player(context);
        try {
            wear(player, POUCH, Mount.WAIST_RIGHT_FRONT);
            store(player, new ItemStack(Items.APPLE, 60));
            Item held = stored(player).getFirst();
            give(player, new ItemStack(Items.APPLE, 10));
            MoveRequest first = dropOn(player, held);
            MoveRequest second = dropOn(player, held);
            execute(player, first);
            String refused = rejected(player, second);
            context.assertTrue("库存版本已变化，请重新选择物品".equals(refused), "旧快照的拒绝原因不对：" + refused);
            execute(player, first);
            context.assertTrue(total(player) + player.getInventory().getItem(0).getCount() == 70, "苹果总数变了");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void groundBagMergesForOnePlayerAtATime(GameTestHelper context) throws IOException {
        // 地面背包：第一位玩家打开着时第二位进不来，手里的不动；换手以后第二位接着并。总数一直不变。
        ServerPlayer first = player(context);
        ServerPlayer second = player(context);
        try {
            ItemStack pouch = ContainerItems.create(POUCH);
            String id = ContainerItems.identity(pouch);
            placeBag(context, first, pouch);
            try (var router = connect(context, first)) {
                InventoryAccess.openScene(first);
                ground(first, id, new ItemStack(Items.APPLE, 40));
                ground(first, id, new ItemStack(Items.APPLE, 20));
                context.assertTrue(first.containerMenu.getCarried().isEmpty(), "第一位玩家光标上还有剩");
                try (var other = connect(context, second)) {
                    InventoryAccess.openScene(second);
                    boolean refused = false;
                    try {
                        ground(second, id, new ItemStack(Items.APPLE, 10));
                    } catch (IllegalArgumentException busy) {
                        refused = true;
                    }
                    context.assertTrue(refused, "两位玩家同时动了同一只地面背包");
                    context.assertTrue(second.containerMenu.getCarried().getCount() == 10, "被拒后光标上的数量变了");
                }
            }
            GroundInventory.get(context.getLevel().getServer()).release(first.getUUID(), id);
            try (var router = connect(context, second)) {
                InventoryAccess.openScene(second);
                var contents = ContainerItems.contents(InventoryAccess.snapshot(second).ground().get(id));
                context.assertTrue(contents.getItemsCount() == 1, "地面背包里不是一组：" + contents.getItemsCount());
                // 指明那一格：并进 4 个，剩 6 个留在光标上，两边一起落盘。
                second.containerMenu.setCarried(new ItemStack(Items.APPLE, 10));
                var transaction = InventoryAccess.cursorTransaction(second);
                transaction.exchange(CursorTransfer.Request.store(
                        data(second).getRevision(), id, contents.getItems(0).getCell(), 0));
                transaction.commit();
                ItemStack merged = StackCodec.decode(ContainerItems.contents(
                        InventoryAccess.snapshot(second).ground().get(id)).getItems(0).getStackNbt(), second.registryAccess());
                context.assertTrue(merged.getCount() == STACK, "地面背包里没有并满：" + merged.getCount());
                context.assertTrue(second.containerMenu.getCarried().getCount() == 6, "剩下的没留在光标上");
            }
            GroundInventory.get(context.getLevel().getServer()).release(second.getUUID(), id);
        } finally {
            first.containerMenu.setCarried(ItemStack.EMPTY);
            second.containerMenu.setCarried(ItemStack.EMPTY);
            remove(context, first);
            remove(context, second);
        }
        context.succeed();
    }

    // ---------------------------------------------------------------- 夹具

    private static void ground(ServerPlayer player, String id, ItemStack stack) {
        player.containerMenu.setCarried(stack);
        var transaction = InventoryAccess.cursorTransaction(player);
        transaction.exchange(CursorTransfer.Request.autoStore(data(player).getRevision(), id, 0));
        transaction.commit();
    }

    private static void placeBag(GameTestHelper context, ServerPlayer player, ItemStack bag) {
        player.setItemInHand(InteractionHand.MAIN_HAND, bag);
        player.setShiftKeyDown(true);
        BlockPos floor = context.absolutePos(BAG_FLOOR);
        var hit = new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false /* inside */);
        InteractionResult result = GroundInventory.get(context.getLevel().getServer())
                .place(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        player.setShiftKeyDown(false);
        context.assertTrue(result.consumesAction() && player.getMainHandItem().isEmpty(), "地面背包没放下：" + result);
    }

    private static ServerRouter<ServerPlayer> connect(GameTestHelper context, ServerPlayer player) {
        // 地面背包的访问权挂在业务连接上；照真客户端走一次握手，关闭时一起释放。
        var registry = new ServerModuleRegistry<ServerPlayer>();
        new VolumeServer().register(context.getLevel().getServer(), registry);
        registry.freeze();
        var router = new ServerRouter<>(registry, () -> player, envelope -> { }, (message, failure) -> { });
        router.receive(Envelope.newBuilder()
                .setProtocol(ServerProtocol.VERSION)
                .setKind(Kind.HELLO)
                .putAllCapabilities(Messages.capabilities())
                .build()
                .toByteArray());
        return router;
    }

    private static ServerPlayer player(GameTestHelper context) {
        for (int x = 0; x < FLOOR_SIDE; x++) {
            for (int z = 0; z < FLOOR_SIDE; z++) {
                context.setBlock(x, 0, z, Blocks.STONE);
            }
        }
        ServerPlayer player = context.makeMockServerPlayerInLevel();
        Vec3 feet = context.absoluteVec(Vec3.atBottomCenterOf(STAND));
        player.snapTo(feet.x, feet.y, feet.z, 0, 0);
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        return player;
    }

    private static void remove(GameTestHelper context, ServerPlayer player) {
        context.getLevel().getServer().getPlayerList().remove(player);
    }

    private static void wear(ServerPlayer player, Identifier type, Mount mount) {
        var storage = (PlayerStorage) player;
        storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder()
                .addWorn(WornContainer.newBuilder()
                        .setStackNbt(StackCodec.encode(ContainerItems.create(type), player.registryAccess()))
                        .setMount(mount)
                        .setWaistAngleDegrees(ContainerTree.defaultAngle(mount)))
                .build());
    }

    private static void give(ServerPlayer player, ItemStack stack) {
        player.getInventory().setItem(0, stack.copy());
    }

    private static void store(ServerPlayer player, ItemStack stack) throws IOException {
        give(player, stack);
        execute(player, deposit(player).setTarget(Volumes.CARRIED).setAutoPlace(true).build());
    }

    private static SavedInventory data(ServerPlayer player) {
        return ((PlayerStorage) player).bs3d$getInventory();
    }

    private static MoveRequest.Builder request(ServerPlayer player) {
        return MoveRequest.newBuilder()
                .setOperation(UUID.randomUUID().toString())
                .setRevision(data(player).getRevision());
    }

    private static MoveRequest.Builder deposit(ServerPlayer player) {
        return request(player).setPlayerSlot(0)
                .setStackFingerprint(StackCodec.fingerprint(player.getInventory().getItem(0), player.registryAccess()));
    }

    /** 把手里那组拖到 held 上，和客户端发的一样：只给容器和那一格。 */
    private static MoveRequest dropOn(ServerPlayer player, Item held) {
        return deposit(player).setTarget(held.getContainer()).setCell(held.getCell()).build();
    }

    private static void execute(ServerPlayer player, MoveRequest request) throws IOException {
        var service = new TransferService(stack -> VolumeServer.RULES.material(stack).size());
        new ImmediateTransfer(service, VolumeServer.RULES).execute(new PlayerAccount(player), request);
    }

    private static String rejected(ServerPlayer player, MoveRequest request) throws IOException {
        try {
            execute(player, request);
        } catch (IllegalArgumentException refusal) {
            return refusal.getMessage();
        }
        throw new IllegalStateException("本该被拒绝的请求通过了：" + request.getTarget());
    }

    private static List<Item> stored(ServerPlayer player) {
        return new ContainerTree(player.registryAccess(), data(player), new PlayerAccount(player).inventory()).items()
                .stream().filter(item -> !item.getContainer().equals(Volumes.WORN)).toList();
    }

    private static List<Item> apples(ServerPlayer player) {
        return stored(player).stream().filter(item -> stack(player, item).is(Items.APPLE)).toList();
    }

    private static int total(ServerPlayer player) {
        return apples(player).stream().mapToInt(item -> count(player, item)).sum();
    }

    private static Item only(GameTestHelper context, ServerPlayer player) {
        List<Item> items = stored(player);
        context.assertTrue(items.size() == 1, "包里不是一组：" + items.size());
        return items.getFirst();
    }

    private static Item at(ServerPlayer player, int x, int y, int z) {
        return stored(player).stream().filter(item -> item.getCell().equals(Volumes.cell(x, y, z)))
                .findFirst().orElseThrow(() -> new IllegalStateException("这一格是空的"));
    }

    private static ItemStack stack(ServerPlayer player, Item item) {
        return StackCodec.decode(item.getStackNbt(), player.registryAccess());
    }

    private static int count(ServerPlayer player, Item item) {
        return stack(player, item).getCount();
    }

    private static String bag(ServerPlayer player, Mount mount) {
        return new ContainerTree(player.registryAccess(), data(player), new PlayerAccount(player).inventory()).containers()
                .stream().filter(container -> container.getWorn() && container.getMount() == mount)
                .findFirst().orElseThrow().getId();
    }
}

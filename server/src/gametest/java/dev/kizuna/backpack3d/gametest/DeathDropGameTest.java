package dev.kizuna.backpack3d.gametest;

import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.item.WearableItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.ContainerContents;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Size;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornWearable;
import dev.kizuna.backpack3d.server.DeathDrops;
import dev.kizuna.backpack3d.server.VolumeServer;
import dev.kizuna.backpack3d.server.VolumeSession;
import dev.kizuna.backpack3d.service.TransferService;
import dev.kizuna.backpack3d.protocol.Messages;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.State;
import java.lang.reflect.Field;
import dev.kizuna.backpack3d.server.GroundInventory;
import dev.kizuna.backpack3d.server.InventoryAccess;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.server.WearableEquipment;
import dev.kizuna.backpack3d.service.ContainerTree;
import dev.kizuna.backpack3d.world.GroundBagBlockEntity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 死亡掉落：keepInventory 关着时身体容器整件落成地面背包，放不下时整件掉成物品，非容器装备掉成物品；
 * 开着时全部保留。每条用例在一次服务器调用内改规则、致死、检查并还原规则，不和别的用例交错。
 */
public final class DeathDropGameTest {
    private static final Identifier SACK = Identifier.fromNamespaceAndPath("bs3d", "ore_sack");
    private static final Identifier FRAME = Identifier.fromNamespaceAndPath("bs3d", "za_pi_xing_nang");
    private static final Identifier CAPE = Identifier.fromNamespaceAndPath("bs3d_gametest", "death_cape");
    private static final int DIAMONDS = 5;
    private static final int APPLES = 3;
    private static final int IRON = 7;
    private static final int EMERALDS = 9;
    private static final int FLOOR_SIDE = 8;
    private static final BlockPos STAND = new BlockPos(3, 1, 3);
    // 地面背包和掉落物的搜索范围：死亡点外扩，单位为方块。
    private static final double DROP_SEARCH_BLOCKS = 4;
    // 站在包顶上取包：包高 18 像素，脚下垫高到包顶之上，单位为方块。
    private static final double ABOVE_BAG_BLOCKS = 1.2;
    private static final double CELL_CENTER = 0.5;
    // 装备变更事件只能注册、不能撤销：登记一次，只记录正在观察的玩家。
    private static final Map<ServerPlayer, List<SavedInventory>> WATCHED = new IdentityHashMap<>();

    static {
        WearableEquipment.CHANGED.register(player -> {
            var seen = WATCHED.get(player);
            if (seen != null) {
                seen.add(storage(player).bs3d$getInventory());
            }
        });
    }
    private static final String GROUND_FILE = "data/bs3d/ground.dat";
    private static final int VOID_DEPTH_BLOCKS = 10;
    private static final int SKY_HEIGHT_BLOCKS = 20;

    @GameTest
    public void deathPlacesWornContainersAsGroundBagsWithSameLayout(GameTestHelper context) {
        // ①⑥ 关着 keepInventory：两件身体容器原样落在死亡点附近，内容和布局一致；别的玩家能打开（取得访问权）
        // 并取走；重生后身上什么都不带；物品总数守恒。
        floor(context);
        ServerPlayer dead = player(context, STAND);
        ServerPlayer other = player(context, STAND.offset(0, 0, 2));
        boolean keep = keepInventory(context, false);
        try {
            equip(context, dead);
            SavedInventory before = storage(dead).bs3d$getInventory();
            List<ItemStack> worn = wornContainers(dead);
            int diamonds = total(dead, Items.DIAMOND);
            int apples = total(dead, Items.APPLE);
            BlockPos origin = dead.blockPosition();
            dead.kill(context.getLevel());

            List<GroundBagBlockEntity> bags = bagsNear(context, origin);
            context.assertTrue(bags.size() == worn.size(), "地面背包数量不对：" + bags.size());
            context.assertTrue(bags.stream().anyMatch(bag -> bag.getBlockPos().equals(origin)), "死亡方块上没有背包");
            context.assertTrue(storage(dead).bs3d$getInventory().getWornCount() == 0, "死者身上还挂着容器");
            context.assertTrue(storage(dead).bs3d$getInventory().getRevision() == before.getRevision() + 1,
                    "死亡掉落没有推进修订号");
            ServerPlayer respawned = respawn(context, dead);
            context.assertTrue(storage(respawned).bs3d$getInventory().getWornCount() == 0, "重生后身上还有容器");

            var ground = GroundInventory.get(context.getLevel().getServer());
            List<ItemStack> picked = new ArrayList<>();
            for (var bag : bags) {
                ground.acquire(other, bag.container());
                ground.release(other.getUUID(), bag.container());
                picked.add(pickUp(context, other, bag));
            }
            for (ItemStack original : worn) {
                String id = ContainerItems.identity(original);
                ItemStack back = picked.stream().filter(stack -> ContainerItems.identity(stack).equals(id))
                        .findFirst().orElseThrow(() -> context.assertionException("取回的包里没有 %s", id));
                context.assertTrue(ContainerItems.contents(back).equals(ContainerItems.contents(original)),
                        "地面背包的内容或布局变了：" + id);
            }
            int droppedDiamonds = looseCount(context, origin, Items.DIAMOND);
            int droppedApples = looseCount(context, origin, Items.APPLE);
            context.assertTrue(count(picked, Items.DIAMOND, dead.registryAccess()) + droppedDiamonds == diamonds, "钻石总数不守恒");
            context.assertTrue(count(picked, Items.APPLE, dead.registryAccess()) + droppedApples == apples, "苹果总数不守恒");
            remove(context, respawned);
        } finally {
            keepInventory(context, keep);
            remove(context, other);
        }
        context.succeed();
    }

    @GameTest
    public void deathWritesNothingUntilPlayerSaveThenBothSidesTogether(GameTestHelper context) throws IOException {
        // 死亡当下不单独写玩家文件，也不写地面目录：此时崩服，磁盘两边都是死前那份（原版掉出的物品实体也没存），
        // 和原版死亡一样整体回到上次存档。原版下一次保存这位玩家时，地面包和清空了身体装备的玩家文件同一笔写出。
        floor(context);
        ServerPlayer dead = player(context, STAND);
        boolean keep = keepInventory(context, false);
        try {
            equip(context, dead);
            dead.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.EMERALD, EMERALDS));
            List<ItemStack> worn = wornContainers(dead);
            saveAll(context);
            byte[] playerBefore = bytes(playerFile(context, dead));
            byte[] groundBefore = bytes(groundFile(context));
            dead.kill(context.getLevel());
            context.assertTrue(Arrays.equals(playerBefore, bytes(playerFile(context, dead))), "死亡当下就写了玩家文件");
            context.assertTrue(Arrays.equals(groundBefore, bytes(groundFile(context))), "死亡当下就写了地面目录");
            ServerPlayer respawned = respawn(context, dead);
            saveAll(context);
            context.assertTrue(savedInventory(context, respawned).getWornCount() == 0, "保存后的玩家文件里身上还挂着容器");
            String ground = NbtIo.readCompressed(groundFile(context), NbtAccounter.unlimitedHeap()).toString();
            for (ItemStack bag : worn) {
                context.assertTrue(ground.contains(ContainerItems.identity(bag)), "保存后的地面目录里没有落下的包");
            }
            remove(context, respawned);
        } finally {
            keepInventory(context, keep);
        }
        context.succeed();
    }

    @GameTest
    public void groundCommitByAnotherPlayerCarriesDeadPlayersFile(GameTestHelper context) throws IOException {
        // 死者还没保存，别人先取走了落下的包：这笔地面日志写出的目录里包已不在，死者的玩家文件必须同一笔写出，
        // 否则崩服后死者旧文件身上还挂着这只包，取包的人手里也有一份。
        floor(context);
        ServerPlayer dead = player(context, STAND);
        ServerPlayer other = player(context, STAND.offset(0, 0, 2));
        boolean keep = keepInventory(context, false);
        try {
            equip(context, dead);
            BlockPos origin = dead.blockPosition();
            dead.kill(context.getLevel());
            var bag = bagsNear(context, origin).getFirst();
            var ground = GroundInventory.get(context.getLevel().getServer());
            ground.acquire(other, bag.container());
            ground.release(other.getUUID(), bag.container());
            pickUp(context, other, bag);
            context.assertTrue(savedInventory(context, dead).getWornCount() == 0, "别人取包时死者的玩家文件没一起写出");
            remove(context, respawn(context, dead));
        } finally {
            keepInventory(context, keep);
            remove(context, other);
        }
        context.succeed();
    }

    @GameTest
    public void deathDropAnnouncesEquipmentChangeOnceWithoutCandidateRollback(GameTestHelper context) {
        // 生成日志快照时临时换入的候选不能当成装备变更发给附属：附属只应看到一次、且是最终的样子。
        floor(context);
        ServerPlayer dead = player(context, STAND);
        boolean keep = keepInventory(context, false);
        List<SavedInventory> seen = new ArrayList<>();
        try {
            equip(context, dead);
            WATCHED.put(dead, seen);
            dead.kill(context.getLevel());
            WATCHED.remove(dead);
            SavedInventory last = storage(dead).bs3d$getInventory();
            context.assertTrue(seen.size() == 1, "死亡落包发了 " + seen.size() + " 次装备变更");
            context.assertTrue(seen.getFirst().equals(last), "附属看到的不是最终装备");
            remove(context, respawn(context, dead));
        } finally {
            WATCHED.remove(dead);
            keepInventory(context, keep);
        }
        context.succeed();
    }

    @GameTest
    public void keepInventoryKeepsEverythingWorn(GameTestHelper context) {
        // ② 开着 keepInventory：死前死后身上的业务库存一样，地上没有背包也没有容器掉落物。
        floor(context);
        ServerPlayer dead = player(context, STAND);
        boolean keep = keepInventory(context, true);
        try {
            equip(context, dead);
            wear(dead, cape());
            SavedInventory before = storage(dead).bs3d$getInventory();
            BlockPos origin = dead.blockPosition();
            dead.kill(context.getLevel());
            context.assertTrue(bagsNear(context, origin).isEmpty(), "keepInventory 开着却落了地面背包");
            context.assertTrue(itemsNear(context, origin).isEmpty(), "keepInventory 开着却有掉落物");
            ServerPlayer respawned = respawn(context, dead);
            context.assertTrue(storage(respawned).bs3d$getInventory().equals(before), "重生后身上装备变了");
            remove(context, respawned);
        } finally {
            keepInventory(context, keep);
        }
        context.succeed();
    }

    @GameTest
    public void deathInLavaPlacesBagOnNearestDryGround(GameTestHelper context) {
        // ③ 死在岩浆池中央：背包不进岩浆，也不贴着岩浆，落在池外有支撑的格子上，内容守恒。
        floor(context);
        for (int x = 2; x <= 4; x++) {
            for (int z = 2; z <= 4; z++) {
                context.setBlock(x, 1, z, Blocks.LAVA);
            }
        }
        ServerPlayer dead = player(context, STAND);
        boolean keep = keepInventory(context, false);
        try {
            equip(context, dead);
            List<ItemStack> worn = wornContainers(dead);
            BlockPos origin = dead.blockPosition();
            dead.kill(context.getLevel());
            List<GroundBagBlockEntity> bags = bagsNear(context, origin);
            context.assertTrue(bags.size() == worn.size(), "岩浆里死亡后地面背包数量不对：" + bags.size());
            ServerLevel level = context.getLevel();
            for (var bag : bags) {
                BlockPos pos = bag.getBlockPos();
                context.assertTrue(level.getFluidState(pos).isEmpty(), "背包落进了流体：" + pos);
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    context.assertTrue(level.getFluidState(pos.relative(side)).isEmpty(), "背包贴着岩浆：" + pos);
                }
                context.assertTrue(level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP),
                        "背包下面没有支撑：" + pos);
                BlockPos offset = pos.subtract(origin);
                int reach = Math.max(Math.abs(offset.getX()), Math.max(Math.abs(offset.getY()), Math.abs(offset.getZ())));
                context.assertTrue(reach <= DeathDrops.SEARCH_RADIUS_BLOCKS, "落点超出搜索范围：" + pos);
            }
            pickUpAll(context, bags, worn);
            remove(context, respawn(context, dead));
        } finally {
            keepInventory(context, keep);
        }
        context.succeed();
    }

    @GameTest
    public void noRoomFallsBackToWholeContainerItems(GameTestHelper context) {
        // ④ 掉出世界底部和高过建筑上限两种放不下的情况：不落地面背包，每件容器整件掉成物品，里面的东西还在里面。
        ServerLevel level = context.getLevel();
        Vec3 column = context.absoluteVec(Vec3.atBottomCenterOf(STAND));
        double[] heights = {level.getMinY() - VOID_DEPTH_BLOCKS, level.getMaxY() + SKY_HEIGHT_BLOCKS};
        boolean keep = keepInventory(context, false);
        try {
            for (double height : heights) {
                ServerPlayer dead = player(context, STAND);
                dead.snapTo(column.x, height, column.z, 0, 0);
                equip(context, dead);
                List<ItemStack> worn = wornContainers(dead);
                int diamonds = total(dead, Items.DIAMOND);
                BlockPos origin = dead.blockPosition();
                dead.kill(level);
                context.assertTrue(bagsNear(context, origin).isEmpty(), "放不下时还是落了地面背包：" + height);
                List<ItemEntity> items = itemsNear(context, origin);
                for (ItemStack original : worn) {
                    String id = ContainerItems.identity(original);
                    ItemStack dropped = items.stream().map(ItemEntity::getItem)
                            .filter(stack -> ContainerItems.definition(stack) != null)
                            .filter(stack -> ContainerItems.identity(stack).equals(id))
                            .findFirst().orElseThrow(() -> context.assertionException("容器 %s 没有整件掉落", id));
                    context.assertTrue(ContainerItems.contents(dropped).equals(ContainerItems.contents(original)),
                            "掉落的容器里的东西变了：" + id);
                }
                context.assertTrue(looseCount(context, origin, Items.DIAMOND) == diamonds, "掉落后钻石数量不守恒");
                items.forEach(Entity::discard);
                remove(context, respawn(context, dead));
            }
        } finally {
            keepInventory(context, keep);
        }
        context.succeed();
    }

    @GameTest
    public void deathCancelsGroundAccessAndReturnsCursorBeforeDropping(GameTestHelper context) {
        // ⑤ 死时手上的事：正占着别人的地面背包、原版页面光标上拿着一摞绿宝石。死后访问权释放，别人立刻能打开；
        // 光标上的绿宝石先回背包再随原版掉落，数量不少不多；死者自己的包照常落地。
        floor(context);
        ServerLevel level = context.getLevel();
        ServerPlayer first = player(context, STAND);
        ServerPlayer holder = player(context, STAND.offset(2, 0, 0));
        ServerPlayer third = player(context, STAND.offset(0, 0, 2));
        boolean keep = keepInventory(context, false);
        try {
            equip(context, first);
            BlockPos firstOrigin = first.blockPosition();
            first.kill(level);
            var firstBag = bagsNear(context, firstOrigin).stream()
                    .filter(bag -> bag.getBlockPos().equals(firstOrigin)).findFirst()
                    .orElseThrow(() -> context.assertionException("第一位玩家没有落下背包"));
            var ground = GroundInventory.get(level.getServer());
            ground.acquire(holder, firstBag.container());
            assertBusy(context, ground, third, firstBag.container());

            equip(context, holder);
            List<String> holderIds = wornContainers(holder).stream().map(ContainerItems::identity).toList();
            holder.inventoryMenu.setCarried(new ItemStack(Items.EMERALD, EMERALDS));
            BlockPos holderOrigin = holder.blockPosition();
            holder.kill(level);

            ground.acquire(third, firstBag.container());
            ground.release(third.getUUID(), firstBag.container());
            context.assertTrue(holder.inventoryMenu.getCarried().isEmpty(), "死后光标上还拿着东西");
            context.assertTrue(looseCount(context, holderOrigin, Items.EMERALD) == EMERALDS, "光标上的绿宝石不守恒");
            long holderBags = bagsNear(context, holderOrigin).stream()
                    .filter(bag -> holderIds.contains(bag.container())).count();
            context.assertTrue(holderBags == holderIds.size(), "占着地面背包时死亡，自己的包没有落地");
            for (var bag : bagsNear(context, firstOrigin)) {
                pickUp(context, third, bag);
            }
            remove(context, respawn(context, first));
            remove(context, respawn(context, holder));
        } finally {
            keepInventory(context, keep);
            remove(context, third);
        }
        context.succeed();
    }

    @GameTest
    public void wornWearablesDropAsItems(GameTestHelper context) {
        // ⑦ 非容器装备照原版散成掉落物，不进地面背包；重生后身上没有。
        floor(context);
        ServerPlayer dead = player(context, STAND);
        boolean keep = keepInventory(context, false);
        try {
            ItemStack cape = cape();
            wear(dead, cape);
            String id = WearableItems.identity(cape);
            BlockPos origin = dead.blockPosition();
            dead.kill(context.getLevel());
            context.assertTrue(bagsNear(context, origin).isEmpty(), "只穿披风却落了地面背包");
            boolean dropped = itemsNear(context, origin).stream().map(ItemEntity::getItem)
                    .anyMatch(stack -> WearableItems.definition(stack) != null
                            && WearableItems.identity(stack).equals(id));
            context.assertTrue(dropped, "披风没有掉成掉落物");
            ServerPlayer respawned = respawn(context, dead);
            context.assertTrue(storage(respawned).bs3d$getInventory().getWornWearablesCount() == 0, "重生后还穿着披风");
            remove(context, respawned);
        } finally {
            keepInventory(context, keep);
        }
        context.succeed();
    }

    @GameTest
    public void groundRecoveryDropsOpenBagsWithoutBreakingTheSessionTick(GameTestHelper context) throws Exception {
        // 云审查 C1 轻 1：地面日志过了提交点没写完时地面库存进恢复态，GroundInventory.get 一律抛
        // IllegalStateException。开着地面背包的会话每 tick 都会碰地面库存，异常不能打进服务器循环：
        // tick 照常走完，地面窗口作废，快照里不再有它；再开地面背包是普通拒绝。整条在一次服务器调用里做完，
        // 恢复态只在这一段里开着，不和别的用例交错。
        floor(context);
        ServerPlayer dead = player(context, STAND);
        ServerPlayer viewer = player(context, STAND.offset(0, 0, 2));
        boolean keep = keepInventory(context, false);
        var server = context.getLevel().getServer();
        var ground = GroundInventory.get(server);
        Field recovering = GroundInventory.class.getDeclaredField("recoveryRequired");
        recovering.setAccessible(true);
        List<State> states = new ArrayList<>();
        VolumeSession session = null;
        String bag = null;
        try {
            equip(context, dead);
            BlockPos origin = dead.blockPosition();
            dead.kill(context.getLevel());
            List<GroundBagBlockEntity> bags = bagsNear(context, origin);
            context.assertTrue(!bags.isEmpty(), "死亡没有落下地面背包");
            bag = bags.getFirst().container();

            session = new VolumeSession(server, TestConnections.recording(viewer, Messages.STATE, states),
                    new TransferService(stack -> VolumeServer.RULES.material(stack).size()), VolumeServer.RULES);
            session.openGround(bag);
            context.assertTrue(states.getLast().getGroundRevisionsMap().containsKey(bag), "地面背包没有打开");

            recovering.setBoolean(ground, true);
            states.clear();
            session.tick();
            context.assertTrue(!states.isEmpty(), "恢复态下 tick 没有重发快照");
            context.assertTrue(states.getLast().getGroundRevisionsCount() == 0, "恢复态下快照里还有地面背包");
            boolean refused = false;
            try {
                session.openGround(bag);
            } catch (IllegalArgumentException expected) {
                refused = true;
            }
            context.assertTrue(refused, "恢复态下还能打开地面背包");
            session.tick();
            remove(context, respawn(context, dead));
        } finally {
            recovering.setBoolean(ground, false);
            if (session != null) {
                session.close();
            }
            if (bag != null) {
                ground.release(viewer.getUUID(), bag);
            }
            keepInventory(context, keep);
            remove(context, viewer);
        }
        context.succeed();
    }

    private static void floor(GameTestHelper context) {
        for (int x = 0; x < FLOOR_SIDE; x++) {
            for (int z = 0; z < FLOOR_SIDE; z++) {
                context.setBlock(x, 0, z, Blocks.STONE);
            }
        }
    }

    private static ServerPlayer player(GameTestHelper context, BlockPos relative) {
        // 原版测试玩家是创造模式；死亡掉落不看游戏模式，生存玩家走同一条原版掉落路径。
        ServerPlayer player = context.makeMockServerPlayerInLevel();
        // 没报过「客户端已载入」的玩家原版一律免伤，连 kill 也打不死；照真客户端补发这个包。
        player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
        Vec3 feet = context.absoluteVec(Vec3.atBottomCenterOf(relative));
        player.snapTo(feet.x, feet.y, feet.z, 0, 0);
        return player;
    }

    private static boolean keepInventory(GameTestHelper context, boolean value) {
        var level = context.getLevel();
        boolean previous = level.getGameRules().get(GameRules.KEEP_INVENTORY);
        level.getGameRules().set(GameRules.KEEP_INVENTORY, value, level.getServer());
        return previous;
    }

    private static void equip(GameTestHelper context, ServerPlayer player) {
        // 穿戴是前置状态，直接写存档；放东西走正式的随身收纳接口。
        var registries = player.registryAccess();
        var data = storage(player).bs3d$getInventory().toBuilder()
                .addWorn(worn(SACK, Mount.WAIST_RIGHT_FRONT, registries))
                .addWorn(worn(FRAME, Mount.TORSO_BACK, registries))
                .build();
        storage(player).bs3d$setInventory(data);
        store(context, player, new ItemStack(Items.DIAMOND, DIAMONDS));
        store(context, player, new ItemStack(Items.APPLE, APPLES));
        store(context, player, new ItemStack(Items.IRON_INGOT, IRON));
    }

    private static WornContainer worn(Identifier type, Mount mount, HolderLookup.Provider registries) {
        return WornContainer.newBuilder()
                .setStackNbt(StackCodec.encode(ContainerItems.create(type), registries))
                .setMount(mount)
                .setWaistAngleDegrees(ContainerTree.defaultAngle(mount))
                .build();
    }

    private static ItemStack cape() {
        return WearableItems.create(CAPE);
    }

    private static void wear(ServerPlayer player, ItemStack stack) {
        var type = WearableItems.definition(stack);
        var worn = WornWearable.newBuilder()
                .setId(WearableItems.identity(stack))
                .setStackNbt(StackCodec.encode(stack, player.registryAccess()))
                .addAllSlots(type.slots())
                .setBaseSize(Size.newBuilder().setWidth(1).setHeight(1).setDepth(1))
                .build();
        var data = storage(player).bs3d$getInventory().toBuilder().addWornWearables(worn).build();
        storage(player).bs3d$setInventory(data);
    }

    private static void store(GameTestHelper context, ServerPlayer player, ItemStack stack) {
        try {
            context.assertTrue(InventoryAccess.tryStoreCarried(player, stack.copy()), "BS3D 收不下 " + stack);
        } catch (IOException failure) {
            throw new IllegalStateException("BS3D 保存失败", failure);
        }
    }

    private static PlayerStorage storage(ServerPlayer player) {
        return (PlayerStorage) player;
    }

    private static List<ItemStack> wornContainers(ServerPlayer player) {
        List<ItemStack> stacks = new ArrayList<>();
        for (WornContainer worn : storage(player).bs3d$getInventory().getWornList()) {
            stacks.add(StackCodec.decode(worn.getStackNbt(), player.registryAccess()));
        }
        return stacks;
    }

    private static int total(ServerPlayer player, Item item) {
        return count(wornContainers(player), item, player.registryAccess());
    }

    private static int count(List<ItemStack> stacks, Item item, HolderLookup.Provider registries) {
        int total = 0;
        for (ItemStack stack : stacks) {
            total += count(stack, item, registries);
        }
        return total;
    }

    private static int count(ItemStack stack, Item item, HolderLookup.Provider registries) {
        // 容器里的嵌套内容按真实栈逐层展开。
        int total = stack.is(item) ? stack.getCount() : 0;
        if (ContainerItems.definition(stack) == null) {
            return total;
        }
        ContainerContents contents = ContainerItems.contents(stack);
        for (var stored : contents.getItemsList()) {
            total += count(StackCodec.decode(stored.getStackNbt(), registries), item, registries);
        }
        return total;
    }

    private static List<GroundBagBlockEntity> bagsNear(GameTestHelper context, BlockPos origin) {
        List<GroundBagBlockEntity> bags = new ArrayList<>();
        int radius = DeathDrops.SEARCH_RADIUS_BLOCKS;
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-radius, -radius, -radius),
                origin.offset(radius, radius, radius))) {
            if (context.getLevel().isLoaded(pos)
                    && context.getLevel().getBlockEntity(pos) instanceof GroundBagBlockEntity bag) {
                bags.add(bag);
            }
        }
        return bags;
    }

    private static List<ItemEntity> itemsNear(GameTestHelper context, BlockPos origin) {
        return context.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(origin).inflate(DROP_SEARCH_BLOCKS));
    }

    private static int looseCount(GameTestHelper context, BlockPos origin, Item item) {
        int total = 0;
        for (ItemEntity entity : itemsNear(context, origin)) {
            total += count(entity.getItem(), item, context.getLevel().registryAccess());
        }
        return total;
    }

    private static ItemStack pickUp(GameTestHelper context, ServerPlayer player, GroundBagBlockEntity bag) {
        // 站到包顶上空手潜行右键：走正式的收回入口，访问、视线和租约都照常检查。
        BlockPos pos = bag.getBlockPos();
        player.snapTo(pos.getX() + CELL_CENTER, pos.getY() + ABOVE_BAG_BLOCKS, pos.getZ() + CELL_CENTER, 0, 0);
        player.setShiftKeyDown(true);
        var ground = GroundInventory.get(context.getLevel().getServer());
        InteractionResult result = ground.use(player, InteractionHand.MAIN_HAND, bag);
        context.assertTrue(result == InteractionResult.CONSUME, "取不回地面背包：" + pos + " " + result);
        ItemStack picked = player.getMainHandItem().copy();
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setShiftKeyDown(false);
        context.assertTrue(context.getLevel().getBlockState(pos).isAir(), "收回后地上还有背包");
        return picked;
    }

    private static void pickUpAll(GameTestHelper context, List<GroundBagBlockEntity> bags, List<ItemStack> worn) {
        ServerPlayer picker = context.makeMockServerPlayerInLevel();
        try {
            for (var bag : bags) {
                ItemStack back = pickUp(context, picker, bag);
                String id = ContainerItems.identity(back);
                ItemStack original = worn.stream().filter(stack -> ContainerItems.identity(stack).equals(id))
                        .findFirst().orElseThrow(() -> context.assertionException("多出一件包 %s", id));
                context.assertTrue(ContainerItems.contents(back).equals(ContainerItems.contents(original)),
                        "地面背包的内容或布局变了：" + id);
            }
        } finally {
            remove(context, picker);
        }
    }

    private static void assertBusy(GameTestHelper context, GroundInventory ground, ServerPlayer player, String id) {
        try {
            ground.acquire(player, id);
        } catch (IllegalArgumentException busy) {
            return;
        }
        throw context.assertionException("别人占着的地面背包又被打开了：%s", id);
    }

    private static void saveAll(GameTestHelper context) {
        context.getLevel().getServer().getPlayerList().saveAll();
    }

    private static Path playerFile(GameTestHelper context, ServerPlayer player) {
        return context.getLevel().getServer().getWorldPath(LevelResource.PLAYER_DATA_DIR)
                .resolve(player.getStringUUID() + ".dat");
    }

    private static Path groundFile(GameTestHelper context) {
        return context.getLevel().getServer().getWorldPath(LevelResource.ROOT).resolve(GROUND_FILE);
    }

    private static byte[] bytes(Path file) throws IOException {
        return Files.exists(file) ? Files.readAllBytes(file) : new byte[0];
    }

    private static SavedInventory savedInventory(GameTestHelper context, ServerPlayer player) throws IOException {
        CompoundTag saved = NbtIo.readCompressed(playerFile(context, player), NbtAccounter.unlimitedHeap());
        return SavedInventory.parseFrom(saved.getByteArray(PlayerStorage.NBT_KEY).orElseThrow());
    }

    private static ServerPlayer respawn(GameTestHelper context, ServerPlayer dead) {
        return context.getLevel().getServer().getPlayerList().respawn(dead, false, Entity.RemovalReason.KILLED);
    }

    private static void remove(GameTestHelper context, ServerPlayer player) {
        context.getLevel().getServer().getPlayerList().remove(player);
    }
}

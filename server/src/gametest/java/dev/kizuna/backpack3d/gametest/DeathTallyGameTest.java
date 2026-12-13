package dev.kizuna.backpack3d.gametest;

import static dev.kizuna.backpack3d.gametest.AccessoryFixtures.*;

import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.item.WearableItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Size;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornAccessory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornWearable;
import dev.kizuna.backpack3d.server.DeathDrops;
import dev.kizuna.backpack3d.server.GroundInventory;
import dev.kizuna.backpack3d.server.HeldRedirect;
import dev.kizuna.backpack3d.server.InventoryAccess;
import dev.kizuna.backpack3d.service.ContainerTree;
import dev.kizuna.backpack3d.world.GroundBagBlockEntity;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;

/**
 * 死亡清点（orch 12-14「玩家死亡时会不会丢东西」）：身上每一处都放已知物品——原版快捷栏、背包、盔甲、副手、
 * 光标、2×2 合成格、两件身体容器里、披风、两件登记挂件的格子里、直挂的弓，挂件栏开着且主手指向挂件格——
 * keepInventory 关着时死亡，再把地面背包（取回后展开）、附近掉落物、重生后的身上逐种加总，必须和死前一件不差。
 */
public final class DeathTallyGameTest {
    private static final Identifier SACK = Identifier.fromNamespaceAndPath("bs3d", "ore_sack");
    private static final Identifier FRAME = Identifier.fromNamespaceAndPath("bs3d", "za_pi_xing_nang");
    private static final Identifier CAPE = Identifier.fromNamespaceAndPath("bs3d_gametest", "death_cape");
    // 死亡掉落随机抛出，离死亡点至多约七格；地面背包在 DeathDrops 的搜索半径内。
    private static final double LOOSE_SEARCH_BLOCKS = 12;
    private static final double ABOVE_BAG_BLOCKS = 1.2;
    private static final double CELL_CENTER = 0.5;
    private static final int CRAFT_SLOT = 1;

    @GameTest
    public void deathLosesNothingFromAnywhereOnTheBody(GameTestHelper context) {
        ServerPlayer dead = player(context);
        var level = context.getLevel();
        boolean keep = level.getGameRules().get(GameRules.KEEP_INVENTORY);
        level.getGameRules().set(GameRules.KEEP_INVENTORY, false, level.getServer());
        ServerPlayer respawned = null;
        ServerPlayer picker = null;
        try {
            var registries = dead.registryAccess();
            dress(context, dead);
            Map<String, Integer> before = onBody(dead);
            context.assertTrue(before.size() >= 15, "夹具没把东西放全：" + before);
            BlockPos origin = dead.blockPosition();
            dead.kill(level);

            Map<String, Integer> after = new TreeMap<>();
            // 先数掉落物，再让拾包人上场，免得拾包人顺手捡走掉落物。
            for (ItemEntity entity : level.getEntitiesOfClass(ItemEntity.class,
                    new AABB(origin).inflate(LOOSE_SEARCH_BLOCKS))) {
                tally(after, entity.getItem(), registries);
            }
            respawned = level.getServer().getPlayerList().respawn(dead, false, Entity.RemovalReason.KILLED);
            add(after, onBody(respawned));
            picker = context.makeMockServerPlayerInLevel();
            for (GroundBagBlockEntity bag : bagsNear(context, origin)) {
                tally(after, pickUp(context, picker, bag), registries);
            }
            context.assertTrue(after.equals(before), "死亡前后物品对不上：" + difference(before, after));
        } finally {
            level.getGameRules().set(GameRules.KEEP_INVENTORY, keep, level.getServer());
            remove(context, respawned == null ? dead : respawned);
            if (picker != null) {
                remove(context, picker);
            }
        }
        context.succeed();
    }

    private static void dress(GameTestHelper context, ServerPlayer player) {
        var registries = player.registryAccess();
        // 挂件先穿：穿戴借用 SOURCE_SLOT 中转，之后再往原版槽里放东西。
        String roll = wear(player, accessory(player, TOOL_ROLL,
                tools(new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.STONE_AXE))), TOOL_LAYER);
        wear(player, accessory(player, FOOD_POUCH, List.of(
                new ItemStack(Items.BREAD, 5), new ItemStack(Items.COOKED_BEEF, 2), ItemStack.EMPTY)), FOOD_LAYER);
        player.getInventory().setItem(SOURCE_SLOT, new ItemStack(Items.BOW));
        wearFromSlot(player, SOURCE_SLOT, BOW_LAYER);
        // 两件身体容器，经正式随身收纳放东西；一件披风。
        var data = data(player).toBuilder()
                .addWorn(container(SACK, Mount.WAIST_RIGHT_FRONT, registries))
                .addWorn(container(FRAME, Mount.TORSO_BACK, registries))
                .build();
        storage(player).bs3d$setInventory(data);
        store(context, player, new ItemStack(Items.DIAMOND, 5));
        store(context, player, new ItemStack(Items.APPLE, 3));
        store(context, player, new ItemStack(Items.IRON_INGOT, 7));
        wearCape(player);
        // 原版各处。
        var inventory = player.getInventory();
        inventory.setItem(0, new ItemStack(Items.COBBLESTONE, 64));
        inventory.setItem(4, new ItemStack(Items.TORCH, 17));
        inventory.setItem(SOURCE_SLOT, new ItemStack(Items.OAK_LOG, 20));
        inventory.setItem(30, new ItemStack(Items.ARROW, 33));
        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        player.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.LEATHER_BOOTS));
        player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        player.inventoryMenu.getCraftSlots().setItem(CRAFT_SLOT, new ItemStack(Items.STICK, 4));
        player.inventoryMenu.setCarried(new ItemStack(Items.FLINT, 6));
        // 挂件栏开着、主手指向工具套里的镐：主手是挂件格里那件真实物品。
        HeldRedirect.switchBar(player, true, ref(roll, PICKAXE_SLOT));
        context.assertTrue(HeldRedirect.active(player), "挂件栏没开");
    }

    /** 身上每一处的物品逐种加总；容器和登记挂件按真实内容逐层展开，容器、挂件本身也算一件。 */
    private static Map<String, Integer> onBody(ServerPlayer player) {
        var registries = player.registryAccess();
        Map<String, Integer> totals = new TreeMap<>();
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            tally(totals, inventory.getItem(slot), registries);
        }
        var craft = player.inventoryMenu.getCraftSlots();
        for (int slot = 0; slot < craft.getContainerSize(); slot++) {
            tally(totals, craft.getItem(slot), registries);
        }
        tally(totals, player.inventoryMenu.getCarried(), registries);
        SavedInventory data = data(player);
        for (WornContainer worn : data.getWornList()) {
            tally(totals, StackCodec.decode(worn.getStackNbt(), registries), registries);
        }
        for (WornWearable worn : data.getWornWearablesList()) {
            tally(totals, StackCodec.decode(worn.getStackNbt(), registries), registries);
        }
        for (WornAccessory worn : data.getWornAccessoriesList()) {
            tally(totals, StackCodec.decode(worn.getStackNbt(), registries), registries);
        }
        return totals;
    }

    private static void tally(Map<String, Integer> totals, ItemStack stack, HolderLookup.Provider registries) {
        if (stack.isEmpty()) {
            return;
        }
        totals.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount(), Integer::sum);
        if (ContainerItems.definition(stack) != null) {
            for (var stored : ContainerItems.contents(stack).getItemsList()) {
                tally(totals, StackCodec.decode(stored.getStackNbt(), registries), registries);
            }
        } else if (AccessoryItems.definition(stack) != null) {
            for (ItemStack inside : AccessoryItems.contents(stack, registries)) {
                tally(totals, inside, registries);
            }
        }
    }

    private static void add(Map<String, Integer> totals, Map<String, Integer> more) {
        more.forEach((item, count) -> totals.merge(item, count, Integer::sum));
    }

    private static String difference(Map<String, Integer> before, Map<String, Integer> after) {
        // 只列对不上的种类：死前数量 → 死后数量。
        Map<String, String> diff = new TreeMap<>();
        for (String item : before.keySet()) {
            if (!before.get(item).equals(after.get(item))) {
                diff.put(item, before.get(item) + "→" + after.getOrDefault(item, 0));
            }
        }
        for (String item : after.keySet()) {
            if (!before.containsKey(item)) {
                diff.put(item, "0→" + after.get(item));
            }
        }
        return diff.toString();
    }

    private static WornContainer container(Identifier type, Mount mount, HolderLookup.Provider registries) {
        return WornContainer.newBuilder()
                .setStackNbt(StackCodec.encode(ContainerItems.create(type), registries))
                .setMount(mount)
                .setWaistAngleDegrees(ContainerTree.defaultAngle(mount))
                .build();
    }

    private static void wearCape(ServerPlayer player) {
        ItemStack cape = WearableItems.create(CAPE);
        var type = WearableItems.definition(cape);
        var worn = WornWearable.newBuilder()
                .setId(WearableItems.identity(cape))
                .setStackNbt(StackCodec.encode(cape, player.registryAccess()))
                .addAllSlots(type.slots())
                .setBaseSize(Size.newBuilder().setWidth(1).setHeight(1).setDepth(1))
                .build();
        storage(player).bs3d$setInventory(data(player).toBuilder().addWornWearables(worn).build());
    }

    private static void store(GameTestHelper context, ServerPlayer player, ItemStack stack) {
        try {
            context.assertTrue(InventoryAccess.tryStoreCarried(player, stack.copy()), "BS3D 收不下 " + stack);
        } catch (IOException failure) {
            throw new IllegalStateException("BS3D 保存失败", failure);
        }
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

    private static ItemStack pickUp(GameTestHelper context, ServerPlayer player, GroundBagBlockEntity bag) {
        // 站到包顶上空手潜行右键：走正式的收回入口。
        BlockPos pos = bag.getBlockPos().immutable();
        player.snapTo(pos.getX() + CELL_CENTER, pos.getY() + ABOVE_BAG_BLOCKS, pos.getZ() + CELL_CENTER, 0, 0);
        player.setShiftKeyDown(true);
        InteractionResult result = GroundInventory.get(context.getLevel().getServer())
                .use(player, InteractionHand.MAIN_HAND, bag);
        context.assertTrue(result == InteractionResult.CONSUME, "取不回地面背包：" + pos + " " + result);
        ItemStack picked = player.getMainHandItem().copy();
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setShiftKeyDown(false);
        return picked;
    }
}

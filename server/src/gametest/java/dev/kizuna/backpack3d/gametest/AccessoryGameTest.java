package dev.kizuna.backpack3d.gametest;

import static dev.kizuna.backpack3d.gametest.AccessoryFixtures.*;

import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.HeldRedirect;
import dev.kizuna.backpack3d.service.ContainerTree;
import dev.kizuna.backpack3d.service.TransferService;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;

/** 第 3 刀：挂件种类、快捷格过滤、直挂规则、存档升级、死亡掉落。都走正式转移入口。 */
public final class AccessoryGameTest {
    private static final Identifier SACK = Identifier.fromNamespaceAndPath("bs3d", "ore_sack");
    private static final double DROP_SEARCH_BLOCKS = 4;
    private static final int BREAD = 5;

    @GameTest
    public void accessoryKeepsContentsAndIdentityThroughWearStoreAndTakeOut(GameTestHelper context) {
        // 穿上、脱下、收进容器再取出：内容和 UUID 都不变。
        ServerPlayer player = player(context);
        try {
            var registries = player.registryAccess();
            ItemStack roll = accessory(player, TOOL_ROLL,
                    List.of(new ItemStack(Items.IRON_PICKAXE), ItemStack.EMPTY, ItemStack.EMPTY,
                            ItemStack.EMPTY, new ItemStack(Items.SHEARS)));
            String id = AccessoryItems.identity(roll);
            var original = AccessoryItems.contents(roll, registries);
            context.assertTrue(wear(player, roll, TOOL_LAYER).equals(id), "穿上后身份变了");
            context.assertTrue(player.getInventory().getItem(SOURCE_SLOT).isEmpty(), "穿上后原版槽里还留着挂件");
            SavedInventory worn = data(player);
            context.assertTrue(worn.getFormatVersion() == TransferService.SAVE_VERSION, "存档没升到格式 5");

            // 腰挂一只矿石袋当收纳目标，再把挂件整件收进去。
            String sack = equipSack(player);
            commit(player, request(player).setItem(id).setTarget(sack).setAutoPlace(true).build());
            context.assertTrue(data(player).getWornAccessoriesCount() == 0, "收进容器后身上还挂着");
            ItemStack stored = storedIn(player, sack, id);
            context.assertTrue(AccessoryItems.identity(stored).equals(id), "收进容器后身份变了");
            context.assertTrue(sameContents(AccessoryItems.contents(stored, registries), original), "收进容器后内容变了");

            // 从容器取回原版背包，再穿上，再脱到原版背包。
            commit(player, request(player).setItem(id).setTarget(Volumes.PLAYER).build());
            int slot = slotOf(player, id);
            context.assertTrue(slot >= 0, "取出后原版背包里找不到挂件");
            wearFromSlot(player, slot, TOOL_LAYER);
            commit(player, request(player).setItem(id).setTarget(Volumes.PLAYER).build());
            ItemStack back = player.getInventory().getItem(slotOf(player, id));
            context.assertTrue(AccessoryItems.identity(back).equals(id), "脱下后身份变了");
            context.assertTrue(sameContents(AccessoryItems.contents(back, registries), original), "脱下后内容变了");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void quickSlotsOnlyAcceptTheirOwnKind(GameTestHelper context) {
        // 剑放进食物囊被拒；工具套五格各只收对应的种类；被拒时库存与修订号都不变。
        ServerPlayer player = player(context);
        try {
            String pouch = wear(player, accessory(player, FOOD_POUCH, List.of(
                    ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY)), FOOD_LAYER);
            String roll = wear(player, accessory(player, TOOL_ROLL, List.of(
                    ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY)), TOOL_LAYER);
            assertRejected(context, player, new ItemStack(Items.IRON_SWORD), pouch, 0, "剑进了食物囊");
            assertAccepted(context, player, new ItemStack(Items.BREAD, BREAD), pouch, 0);
            context.assertTrue(slot(player, FOOD_LAYER, 0).getCount() == BREAD, "面包没进食物囊");

            List<ItemStack> tools = List.of(new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.IRON_AXE),
                    new ItemStack(Items.IRON_SHOVEL), new ItemStack(Items.IRON_HOE), new ItemStack(Items.SHEARS));
            for (int tool = 0; tool < tools.size(); tool++) {
                for (int target = 0; target < tools.size(); target++) {
                    if (target != tool) {
                        assertRejected(context, player, tools.get(tool), roll, target,
                                tools.get(tool).getItem() + " 进了工具套第 " + target + " 格");
                    }
                }
                assertAccepted(context, player, tools.get(tool), roll, tool);
            }
            for (int slot = 0; slot < tools.size(); slot++) {
                context.assertTrue(slot(player, TOOL_LAYER, slot).is(tools.get(slot).getItem()),
                        "工具套第 " + slot + " 格放的不对");
            }
            // 格里已有一把镐，再放一把（max_count 1）也被拒。
            assertRejected(context, player, new ItemStack(Items.STONE_PICKAXE), roll, PICKAXE_SLOT, "镐格放进了第二把");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void slungBowWearsByRuleAndComesOffAsPlainBow(GameTestHelper context) {
        // 原版弓按直挂规则穿上，脱下后还是普通的弓：组件一点不多。
        ServerPlayer player = player(context);
        try {
            ItemStack bow = new ItemStack(Items.BOW);
            bow.setDamageValue(3);
            ItemStack original = bow.copy();
            player.getInventory().setItem(SOURCE_SLOT, bow);
            wearFromSlot(player, SOURCE_SLOT, BOW_LAYER);
            var worn = worn(player, BOW_LAYER);
            ItemStack onBack = StackCodec.decode(worn.getStackNbt(), player.registryAccess());
            context.assertTrue(ItemStack.matches(onBack, original), "背上的弓不是原来那把");
            var accessories = new ContainerTree(player.registryAccess(), data(player), new ArrayList<>()).accessories();
            context.assertTrue(accessories.size() == 1 && accessories.get(0).getSling()
                    && accessories.get(0).getSlotsCount() == 1, "直挂的弓没有成为一格");

            // 剑匣层不收弓：放错层拒绝。
            player.getInventory().setItem(SOURCE_SLOT, new ItemStack(Items.BOW));
            long revision = data(player).getRevision();
            boolean refused = false;
            try {
                wearFromSlot(player, SOURCE_SLOT, SWORD_LAYER);
            } catch (IllegalArgumentException expected) {
                refused = true;
            }
            context.assertTrue(refused && data(player).getRevision() == revision, "弓挂到了剑匣的位置");
            player.getInventory().setItem(SOURCE_SLOT, ItemStack.EMPTY);

            commit(player, request(player).setItem(worn.getId()).setTarget(Volumes.PLAYER).build());
            context.assertTrue(data(player).getWornAccessoriesCount() == 0, "脱下后背上还有弓");
            ItemStack back = ItemStack.EMPTY;
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                if (player.getInventory().getItem(slot).is(Items.BOW)) {
                    back = player.getInventory().getItem(slot);
                }
            }
            context.assertTrue(ItemStack.matches(back, original), "脱下的弓和原来不一样：" + back.getComponentsPatch());
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void formatFourSaveLoadsAndUpgradesOnNextTransfer(GameTestHelper context) {
        // 格式 4 的存档能读入，下一次转移时升级到 5。
        ServerPlayer player = player(context);
        try {
            var registries = player.registryAccess();
            SavedInventory old = SavedInventory.newBuilder()
                    .setFormatVersion(4)
                    .setRevision(7)
                    .addWorn(WornContainer.newBuilder()
                            .setStackNbt(StackCodec.encode(ContainerItems.create(SACK), registries))
                            .setMount(Mount.WAIST_RIGHT_FRONT)
                            .setWaistAngleDegrees(ContainerTree.defaultAngle(Mount.WAIST_RIGHT_FRONT)))
                    .build();
            TransferService.validate(old, registries);
            storage(player).bs3d$setInventory(old);
            context.assertTrue(data(player).getFormatVersion() == 4, "读入时就改了格式");
            String pouch = wear(player, accessory(player, FOOD_POUCH,
                    List.of(ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY)), FOOD_LAYER);
            context.assertTrue(data(player).getFormatVersion() == TransferService.SAVE_VERSION, "转移后没升到格式 5");
            context.assertTrue(data(player).getWornCount() == 1, "升级时丢了旧的腰挂容器");
            context.assertTrue(!pouch.isEmpty(), "升级后挂件没穿上");

            boolean refused = false;
            try {
                TransferService.validate(old.toBuilder().addWornAccessories(worn(player, FOOD_LAYER)).build(), registries);
            } catch (IllegalArgumentException expected) {
                refused = true;
            }
            context.assertTrue(refused, "格式 4 存档里带挂件居然通过校验");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void deathDropsAccessoryWithContentsInside(GameTestHelper context) {
        // keepInventory 关着时死亡：挂件整件掉成物品，内容留在挂件物品里，快捷栏回到原版栏。
        ServerPlayer player = player(context);
        var level = context.getLevel();
        boolean keep = level.getGameRules().get(GameRules.KEEP_INVENTORY);
        level.getGameRules().set(GameRules.KEEP_INVENTORY, false, level.getServer());
        try {
            var registries = player.registryAccess();
            String id = wear(player, accessory(player, TOOL_ROLL, List.of(new ItemStack(Items.IRON_PICKAXE),
                    ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY)), TOOL_LAYER);
            HeldRedirect.switchBar(player, true, ref(id, PICKAXE_SLOT));
            BlockPos origin = player.blockPosition();
            player.kill(level);
            context.assertTrue(data(player).getWornAccessoriesCount() == 0, "死后身上还挂着");
            context.assertTrue(!data(player).getBar().getAccessory(), "死后快捷栏没回到原版栏");
            ItemStack dropped = level.getEntitiesOfClass(ItemEntity.class, new AABB(origin).inflate(DROP_SEARCH_BLOCKS))
                    .stream().map(ItemEntity::getItem)
                    .filter(stack -> AccessoryItems.definition(stack) != null)
                    .findFirst().orElseThrow(() -> context.assertionException("工具套没有掉成物品"));
            context.assertTrue(AccessoryItems.identity(dropped).equals(id), "掉落的挂件身份变了");
            context.assertTrue(AccessoryItems.contents(dropped, registries).get(PICKAXE_SLOT).is(Items.IRON_PICKAXE),
                    "掉落的工具套里没有镐");
            long loosePickaxes = level.getEntitiesOfClass(ItemEntity.class, new AABB(origin).inflate(DROP_SEARCH_BLOCKS))
                    .stream().filter(entity -> entity.getItem().is(Items.IRON_PICKAXE)).count();
            context.assertTrue(loosePickaxes == 0, "镐被单独掉出来了，多了一份");
        } finally {
            level.getGameRules().set(GameRules.KEEP_INVENTORY, keep, level.getServer());
            remove(context, player);
        }
        context.succeed();
    }

    private static String equipSack(ServerPlayer player) {
        var registries = player.registryAccess();
        ItemStack sack = ContainerItems.create(SACK);
        var data = data(player).toBuilder().addWorn(WornContainer.newBuilder()
                .setStackNbt(StackCodec.encode(sack, registries))
                .setMount(Mount.WAIST_RIGHT_FRONT)
                .setWaistAngleDegrees(ContainerTree.defaultAngle(Mount.WAIST_RIGHT_FRONT)))
                .build();
        storage(player).bs3d$setInventory(data);
        return ContainerItems.identity(sack);
    }

    private static ItemStack storedIn(ServerPlayer player, String container, String item) {
        for (var worn : data(player).getWornList()) {
            ItemStack stack = StackCodec.decode(worn.getStackNbt(), player.registryAccess());
            if (!ContainerItems.identity(stack).equals(container)) {
                continue;
            }
            for (var stored : ContainerItems.contents(stack).getItemsList()) {
                if (stored.getId().equals(item)) {
                    return StackCodec.decode(stored.getStackNbt(), player.registryAccess());
                }
            }
        }
        throw new IllegalStateException("容器里没有 " + item);
    }

    private static int slotOf(ServerPlayer player, String id) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (AccessoryItems.definition(stack) != null && AccessoryItems.identity(stack).equals(id)) {
                return slot;
            }
        }
        return -1;
    }

    private static boolean sameContents(List<ItemStack> first, List<ItemStack> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int index = 0; index < first.size(); index++) {
            if (!ItemStack.matches(first.get(index), second.get(index))) {
                return false;
            }
        }
        return true;
    }

    private static void storeQuick(ServerPlayer player, ItemStack stack, String accessory, int slot) {
        player.getInventory().setItem(SOURCE_SLOT, stack.copy());
        commit(player, request(player)
                .setPlayerSlot(SOURCE_SLOT)
                .setStackFingerprint(StackCodec.fingerprint(stack, player.registryAccess()))
                .setTarget(Volumes.QUICK)
                .setQuickTarget(ref(accessory, slot))
                .build());
    }

    private static void assertAccepted(GameTestHelper context, ServerPlayer player, ItemStack stack,
                                       String accessory, int slot) {
        storeQuick(player, stack, accessory, slot);
        context.assertTrue(player.getInventory().getItem(SOURCE_SLOT).isEmpty(), "放进快捷格后原版槽还有东西");
    }

    private static void assertRejected(GameTestHelper context, ServerPlayer player, ItemStack stack,
                                       String accessory, int slot, String message) {
        SavedInventory before = data(player);
        boolean refused = false;
        try {
            storeQuick(player, stack, accessory, slot);
        } catch (IllegalArgumentException expected) {
            refused = true;
        }
        context.assertTrue(refused, message);
        context.assertTrue(data(player).equals(before), message + "（被拒后库存变了）");
        context.assertTrue(ItemStack.matches(player.getInventory().getItem(SOURCE_SLOT), stack),
                message + "（被拒后来源物品变了）");
        player.getInventory().setItem(SOURCE_SLOT, ItemStack.EMPTY);
    }
}

package dev.kizuna.backpack3d.gametest;

import static dev.kizuna.backpack3d.gametest.AccessoryFixtures.*;

import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.server.HeldRedirect;
import dev.kizuna.backpack3d.server.PlayerStorage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;

/**
 * 第 4 刀：挂件栏激活时主手重定向到挂件格。挖掘、进食、射箭、用坏、丢出、换副手、切栏打断、
 * 重新登录、伪造请求，都在真服务器上走原版入口，再读 BS3D 存档核对挂件里那件真实物品。
 */
public final class HeldRedirectGameTest {
    private static final BlockPos ORE = new BlockPos(4, 1, 3);
    private static final int BREAD = 3;
    private static final int ARROWS = 8;
    private static final int APPLES = 4;
    private static final int HUNGRY = 10;
    // 弓拉满要 20 刻，单位为刻。
    private static final int FULL_DRAW_TICKS = 20;
    private static final double SEARCH_BLOCKS = 6;
    private static final int VANILLA_SLOT = 0;
    /** 背包里、不在快捷栏的一格：拿走的面包放这里，不和主手重定向混在一起数。 */
    private static final int BACKPACK_SLOT = 20;

    @GameTest
    public void pickaxeFromToolRollMinesStoneAndWearsInPlace(GameTestHelper context) {
        // 工具套里的镐挖石头：石头碎了，耐久减少，减少后的镐仍在挂件里，原版栏选中格不受影响。
        ServerPlayer player = player(context);
        try {
            String roll = wear(player, accessory(player, TOOL_ROLL, tools(new ItemStack(Items.IRON_PICKAXE))), TOOL_LAYER);
            player.getInventory().setItem(VANILLA_SLOT, new ItemStack(Items.APPLE, APPLES));
            HeldRedirect.switchBar(player, true, ref(roll, PICKAXE_SLOT));
            context.assertTrue(player.getMainHandItem().is(Items.IRON_PICKAXE), "主手不是工具套里的镐");
            BlockPos ore = context.absolutePos(ORE);
            context.getLevel().setBlockAndUpdate(ore, Blocks.STONE.defaultBlockState());
            context.assertTrue(player.gameMode.destroyBlock(ore), "挖不动石头");
            context.assertTrue(context.getLevel().getBlockState(ore).isAir(), "石头还在");
            ItemStack stored = slot(player, TOOL_LAYER, PICKAXE_SLOT);
            context.assertTrue(stored.is(Items.IRON_PICKAXE) && stored.getDamageValue() == 1,
                    "挂件里的镐耐久没减：" + stored.getDamageValue());
            ItemStack vanilla = player.getInventory().getItem(VANILLA_SLOT);
            context.assertTrue(vanilla.is(Items.APPLE) && vanilla.getCount() == APPLES, "原版选中格被动了");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void eatingFromFoodPouchTakesOne(GameTestHelper context) {
        // 食物囊里吃一个，数量减一，剩下的还在挂件里。
        ServerPlayer player = player(context);
        try {
            String pouch = wear(player, pouch(player, new ItemStack(Items.BREAD, BREAD)), FOOD_LAYER);
            HeldRedirect.switchBar(player, true, ref(pouch, 0));
            player.getFoodData().setFoodLevel(HUNGRY);
            player.startUsingItem(InteractionHand.MAIN_HAND);
            context.assertTrue(player.isUsingItem(), "没开始吃");
            complete(player);
            context.assertTrue(player.getFoodData().getFoodLevel() > HUNGRY, "吃了没长饱食度");
            context.assertTrue(slot(player, FOOD_LAYER, 0).getCount() == BREAD - 1,
                    "食物囊里的面包没减一：" + slot(player, FOOD_LAYER, 0).getCount());
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void takingOneAfterAnotherSaveWriteStillCounts(GameTestHelper context) {
        // 别的附属在同一刻里先改了 BS3D 存档（例如医疗附属读满时先穿上绷带），再扣手里那一件：扣的这一件也要记进挂件。
        ServerPlayer player = player(context);
        try {
            String pouch = wear(player, pouch(player, new ItemStack(Items.BREAD, BREAD)), FOOD_LAYER);
            HeldRedirect.switchBar(player, true, ref(pouch, 0));
            ItemStack held = player.getMainHandItem();
            context.assertTrue(held.is(Items.BREAD), "主手应当是食物囊里的面包");
            PlayerStorage storage = (PlayerStorage) player;
            SavedInventory before = storage.bs3d$getInventory();
            storage.bs3d$setInventory(before.toBuilder().setRevision(before.getRevision() + 1).build());
            held.shrink(1);
            context.assertTrue(player.getMainHandItem().getCount() == BREAD - 1,
                    "主手应当还是扣过的那一摞：" + player.getMainHandItem().getCount());
            context.assertTrue(slot(player, FOOD_LAYER, 0).getCount() == BREAD - 1,
                    "存档被换过之后扣的那一件没记进食物囊：" + slot(player, FOOD_LAYER, 0).getCount());
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void slotChangedBySaveWriteWinsOverHand(GameTestHelper context) {
        // 反向：同一刻里别人换存档时也改了这一格（拿走两个面包进背包），手里那一摞再扣一个。
        // 以存档为准：格里剩一个、手里跟着变成一个、背包里两个，面包不多出来也不少。
        ServerPlayer player = player(context);
        try {
            String pouch = wear(player, pouch(player, new ItemStack(Items.BREAD, BREAD)), FOOD_LAYER);
            HeldRedirect.switchBar(player, true, ref(pouch, 0));
            ItemStack held = player.getMainHandItem();
            context.assertTrue(held.is(Items.BREAD), "主手应当是食物囊里的面包");
            PlayerStorage storage = (PlayerStorage) player;
            SavedInventory before = storage.bs3d$getInventory();
            var builder = before.toBuilder().setRevision(before.getRevision() + 1);
            for (int index = 0; index < builder.getWornAccessoriesCount(); index++) {
                var worn = builder.getWornAccessories(index);
                if (!worn.getId().equals(pouch)) {
                    continue;
                }
                ItemStack stack = StackCodec.decode(worn.getStackNbt(), player.registryAccess());
                List<ItemStack> contents = AccessoryItems.contents(stack, player.registryAccess());
                contents.set(0, new ItemStack(Items.BREAD, 1));
                AccessoryItems.setContents(stack, contents, player.registryAccess());
                builder.setWornAccessories(index,
                        worn.toBuilder().setStackNbt(StackCodec.encode(stack, player.registryAccess())));
            }
            storage.bs3d$setInventory(builder.build());
            player.getInventory().setItem(BACKPACK_SLOT, new ItemStack(Items.BREAD, BREAD - 1));
            held.shrink(1);
            context.assertTrue(slot(player, FOOD_LAYER, 0).getCount() == 1,
                    "这一格被存档改过，应当以存档为准剩一个：" + slot(player, FOOD_LAYER, 0).getCount());
            context.assertTrue(player.getMainHandItem().getCount() == 1,
                    "主手应当跟着存档变成一个：" + player.getMainHandItem().getCount());
            int total = slot(player, FOOD_LAYER, 0).getCount() + player.getInventory().getItem(BACKPACK_SLOT).getCount();
            context.assertTrue(total == BREAD, "面包总数应当还是 " + BREAD + "，实际 " + total);
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void slungBowDrawsFullAndShootsArrow(GameTestHelper context) {
        // 背上的弓拉满，射出箭：箭从原版背包扣，弓的耐久写回背上那把。
        ServerPlayer player = player(context);
        try {
            player.getInventory().setItem(SOURCE_SLOT, new ItemStack(Items.BOW));
            wearFromSlot(player, SOURCE_SLOT, BOW_LAYER);
            String bow = worn(player, BOW_LAYER).getId();
            player.getInventory().setItem(SOURCE_SLOT + 1, new ItemStack(Items.ARROW, ARROWS));
            HeldRedirect.switchBar(player, true, ref(bow, 0));
            context.assertTrue(player.getMainHandItem().is(Items.BOW), "主手不是背上的弓");
            player.startUsingItem(InteractionHand.MAIN_HAND);
            context.assertTrue(player.isUsingItem(), "没开始拉弓");
            drawFor(player, FULL_DRAW_TICKS);
            player.releaseUsingItem();
            var arrows = context.getLevel().getEntitiesOfClass(AbstractArrow.class,
                    new AABB(player.blockPosition()).inflate(SEARCH_BLOCKS));
            context.assertTrue(arrows.size() == 1, "没射出箭：" + arrows.size());
            context.assertTrue(player.getInventory().getItem(SOURCE_SLOT + 1).getCount() == ARROWS - 1, "箭没少一支");
            ItemStack onBack = StackCodec.decode(worn(player, BOW_LAYER).getStackNbt(), player.registryAccess());
            context.assertTrue(onBack.is(Items.BOW) && onBack.getDamageValue() == 1, "背上的弓耐久没减");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void brokenToolLeavesSlotEmptyAndSelectionInPlace(GameTestHelper context) {
        // 只剩一点耐久的镐挖一下就坏：格变空，选中不动，主手是空的。
        ServerPlayer player = player(context);
        try {
            ItemStack worn = new ItemStack(Items.IRON_PICKAXE);
            worn.setDamageValue(worn.getMaxDamage() - 1);
            String roll = wear(player, accessory(player, TOOL_ROLL, tools(worn)), TOOL_LAYER);
            QuickSlotRef selected = ref(roll, PICKAXE_SLOT);
            HeldRedirect.switchBar(player, true, selected);
            BlockPos ore = context.absolutePos(ORE);
            context.getLevel().setBlockAndUpdate(ore, Blocks.STONE.defaultBlockState());
            player.gameMode.destroyBlock(ore);
            context.assertTrue(slot(player, TOOL_LAYER, PICKAXE_SLOT).isEmpty(), "镐坏了格却不空");
            context.assertTrue(data(player).getBar().getAccessory()
                    && data(player).getBar().getSelected().equals(selected), "镐坏了选中格却变了");
            context.assertTrue(player.getMainHandItem().isEmpty(), "镐坏了主手还拿着东西");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void dropKeyThrowsFromSlot(GameTestHelper context) {
        // Q 丢一个，Ctrl+Q 丢整组，都从挂件格里出；原版栏不动。
        ServerPlayer player = player(context);
        try {
            String pouch = wear(player, pouch(player, new ItemStack(Items.BREAD, BREAD)), FOOD_LAYER);
            HeldRedirect.switchBar(player, true, ref(pouch, 0));
            player.getInventory().setItem(VANILLA_SLOT, new ItemStack(Items.APPLE, APPLES));
            player.connection.handlePlayerAction(action(ServerboundPlayerActionPacket.Action.DROP_ITEM));
            context.assertTrue(slot(player, FOOD_LAYER, 0).getCount() == BREAD - 1, "Q 没从食物囊丢出一个");
            context.assertTrue(looseBread(context, player) == 1, "地上没有丢出的面包");
            player.connection.handlePlayerAction(action(ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS));
            context.assertTrue(slot(player, FOOD_LAYER, 0).isEmpty(), "Ctrl+Q 没丢出整组");
            context.assertTrue(looseBread(context, player) == BREAD, "地上的面包总数不对");
            context.assertTrue(player.getInventory().getItem(VANILLA_SLOT).getCount() == APPLES, "原版选中格被丢了");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void offhandSwapIsRefusedForBoundItem(GameTestHelper context) {
        // 从挂件拿到手里的东西是绑定的：F 换副手三种情况（副手空、放得进、放不进）都不换，挂件和副手都不动。
        ServerPlayer player = player(context);
        try {
            String pouch = wear(player, pouch(player, new ItemStack(Items.BREAD, BREAD)), FOOD_LAYER);
            HeldRedirect.switchBar(player, true, ref(pouch, 0));
            var swap = action(ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND);
            for (ItemStack offhand : List.of(ItemStack.EMPTY, new ItemStack(Items.APPLE, APPLES),
                    new ItemStack(Items.IRON_SWORD))) {
                player.setItemInHand(InteractionHand.OFF_HAND, offhand.copy());
                SavedInventory before = data(player);
                player.connection.handlePlayerAction(swap);
                context.assertTrue(ItemStack.matches(player.getOffhandItem(), offhand), "副手变了：" + offhand);
                context.assertTrue(data(player).equals(before), "F 之后挂件变了：副手 " + offhand);
                context.assertTrue(player.getMainHandItem().is(Items.BREAD), "F 之后主手不是食物囊里的面包");
            }
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void switchingBarInterruptsEating(GameTestHelper context) {
        // 正在吃时切回原版栏，进食被打断，面包一个不少。
        ServerPlayer player = player(context);
        try {
            String pouch = wear(player, pouch(player, new ItemStack(Items.BREAD, BREAD)), FOOD_LAYER);
            HeldRedirect.switchBar(player, true, ref(pouch, 0));
            player.getFoodData().setFoodLevel(HUNGRY);
            player.startUsingItem(InteractionHand.MAIN_HAND);
            context.assertTrue(player.isUsingItem(), "没开始吃");
            HeldRedirect.switchBar(player, false, null);
            context.assertTrue(!player.isUsingItem(), "切栏没打断进食");
            context.assertTrue(slot(player, FOOD_LAYER, 0).getCount() == BREAD, "打断后面包少了");
            context.assertTrue(!player.getMainHandItem().is(Items.BREAD), "切回原版栏后主手还是面包");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void relogKeepsBarAndSelection(GameTestHelper context) {
        // 照原版玩家存档写出，清空后再读回：当前栏、挂件栏选中格和原版选中格都保留，主手照旧是那一格。
        ServerPlayer player = player(context);
        try {
            String roll = wear(player, accessory(player, TOOL_ROLL,
                    tools(new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.IRON_AXE))), TOOL_LAYER);
            player.getInventory().setSelectedSlot(VANILLA_SLOT + 2);
            HeldRedirect.switchBar(player, true, ref(roll, AXE_SLOT));
            var bar = data(player).getBar();
            CompoundTag saved = save(player);

            storage(player).bs3d$setInventory(dev.kizuna.backpack3d.service.TransferService.empty());
            player.getInventory().setSelectedSlot(VANILLA_SLOT);
            context.assertTrue(!player.getMainHandItem().is(Items.IRON_AXE), "清空后主手还是斧");
            load(player, saved);
            context.assertTrue(data(player).getBar().equals(bar), "重新登录后快捷栏变了");
            context.assertTrue(player.getInventory().getSelectedSlot() == VANILLA_SLOT + 2, "原版选中格没保留");
            context.assertTrue(player.getMainHandItem().is(Items.IRON_AXE), "重新登录后主手不是工具套里的斧");
            HeldRedirect.switchBar(player, false, null);
            HeldRedirect.switchBar(player, true, null);
            context.assertTrue(data(player).getBar().getSelected().equals(ref(roll, AXE_SLOT)), "来回切丢了挂件栏选中格");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void forgedSelectionsAreRefused(GameTestHelper context) {
        // 伪造格序号、对没穿戴的挂件切栏、身上没挂件时切栏，都拒绝，存档不变。
        ServerPlayer player = player(context);
        try {
            assertRefused(context, player, () -> HeldRedirect.switchBar(player, true, null), "身上没挂件也切到了挂件栏");
            String pouch = wear(player, pouch(player, new ItemStack(Items.BREAD, BREAD)), FOOD_LAYER);
            int beyond = 3;
            assertRefused(context, player, () -> HeldRedirect.switchBar(player, true, ref(pouch, beyond)),
                    "伪造格序号也切过去了");
            String stranger = UUID.randomUUID().toString();
            assertRefused(context, player, () -> HeldRedirect.switchBar(player, true, ref(stranger, 0)),
                    "没穿戴的挂件也切过去了");

            // 挂件在原版背包里（没穿上）也不行。
            ItemStack loose = accessory(player, TOOL_ROLL, tools(new ItemStack(Items.IRON_PICKAXE)));
            player.getInventory().setItem(SOURCE_SLOT + 1, loose);
            String looseId = AccessoryItems.identity(loose);
            assertRefused(context, player, () -> HeldRedirect.switchBar(player, true, ref(looseId, PICKAXE_SLOT)),
                    "背包里没穿的挂件也切过去了");
            context.assertTrue(!player.getMainHandItem().is(Items.IRON_PICKAXE), "主手拿到了没穿的挂件里的镐");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    private static ItemStack pouch(ServerPlayer player, ItemStack first) {
        return accessory(player, FOOD_POUCH, List.of(first, ItemStack.EMPTY, ItemStack.EMPTY));
    }

    private static ServerboundPlayerActionPacket action(ServerboundPlayerActionPacket.Action action) {
        return new ServerboundPlayerActionPacket(action, BlockPos.ZERO, Direction.DOWN);
    }

    private static int looseBread(GameTestHelper context, ServerPlayer player) {
        return context.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(player.blockPosition()).inflate(SEARCH_BLOCKS))
                .stream().filter(entity -> entity.getItem().is(Items.BREAD))
                .mapToInt(entity -> entity.getItem().getCount()).sum();
    }

    private static void complete(ServerPlayer player) {
        // 原版每 tick 倒数，到零时调这个受保护方法；测试里直接走到那一步，后面的写入路径与原版相同。
        try {
            Method complete = LivingEntity.class.getDeclaredMethod("completeUsingItem");
            complete.setAccessible(true);
            complete.invoke(player);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("调不到 completeUsingItem", failure);
        }
    }

    private static void drawFor(ServerPlayer player, int ticks) {
        // 拉弓的时长只看「剩余刻数」；直接倒推到已经拉了 ticks 刻。
        try {
            Field remaining = LivingEntity.class.getDeclaredField("useItemRemaining");
            remaining.setAccessible(true);
            remaining.setInt(player, player.getUseItem().getUseDuration(player) - ticks);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("改不了 useItemRemaining", failure);
        }
    }

    private static CompoundTag save(ServerPlayer player) {
        try (var reporter = new ProblemReporter.ScopedCollector(player.problemPath(),
                org.slf4j.LoggerFactory.getLogger("bs3d_gametest"))) {
            var output = TagValueOutput.createWithContext(reporter, player.registryAccess());
            player.saveWithoutId(output);
            return output.buildResult();
        }
    }

    private static void load(ServerPlayer player, CompoundTag tag) {
        try (var reporter = new ProblemReporter.ScopedCollector(player.problemPath(),
                org.slf4j.LoggerFactory.getLogger("bs3d_gametest"))) {
            player.load(TagValueInput.create(reporter, player.registryAccess(), tag));
        }
    }

    private static void assertRefused(GameTestHelper context, ServerPlayer player, Runnable action, String message) {
        SavedInventory before = data(player);
        boolean refused = false;
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            refused = true;
        }
        context.assertTrue(refused, message);
        context.assertTrue(data(player).equals(before), message + "（存档变了）");
    }
}

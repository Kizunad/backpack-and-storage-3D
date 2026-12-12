package dev.kizuna.backpack3d.gametest;

import static dev.kizuna.backpack3d.gametest.AccessoryFixtures.*;

import dev.kizuna.backpack3d.server.HeldRedirect;
import java.lang.reflect.Method;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 第 7 刀挂件轮盘的服务端一侧。轮盘松开时客户端只发切栏请求：取一格是 switchBar(true, 格)，
 * 再选手里那格是 switchBar(false)。这里核对取、收、换格、原版换格自动收回，和吃的喝的选中就用一次。
 */
public final class AccessoryWheelGameTest {
    private static final int BREAD = 3;
    private static final int APPLES = 4;
    private static final int HUNGRY = 10;
    private static final int FULL = 20;
    private static final int VANILLA_SLOT = 0;
    private static final int OTHER_VANILLA_SLOT = 4;

    @GameTest
    public void takeThenRetractSameSlot(GameTestHelper context) {
        // 取镐：镐到主手，东西还在挂件里，原版背包里没有它（拖不走）；收回：主手回到原版选中格的苹果，镐在挂件里。
        ServerPlayer player = player(context);
        try {
            String roll = wear(player, accessory(player, TOOL_ROLL, tools(new ItemStack(Items.IRON_PICKAXE))), TOOL_LAYER);
            player.getInventory().setItem(VANILLA_SLOT, new ItemStack(Items.APPLE, APPLES));
            HeldRedirect.switchBar(player, true, ref(roll, PICKAXE_SLOT));
            context.assertTrue(player.getMainHandItem().is(Items.IRON_PICKAXE), "取了镐主手却不是镐");
            context.assertTrue(!player.getInventory().contains(new ItemStack(Items.IRON_PICKAXE)),
                    "取出的镐进了原版背包，能被拖走");
            context.assertTrue(slot(player, TOOL_LAYER, PICKAXE_SLOT).is(Items.IRON_PICKAXE), "取出后挂件里没有镐");
            HeldRedirect.switchBar(player, false, null);
            context.assertTrue(!HeldRedirect.active(player), "收回后还在挂件栏");
            context.assertTrue(player.getMainHandItem().is(Items.APPLE), "收回后主手不是原来的苹果");
            context.assertTrue(slot(player, TOOL_LAYER, PICKAXE_SLOT).is(Items.IRON_PICKAXE), "收回后镐不在挂件里");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void choosingAnotherSlotSwapsWithoutVanillaInBetween(GameTestHelper context) {
        // 拿着镐选斧：直接换成斧，镐回到挂件，中间不经过原版栏。
        ServerPlayer player = player(context);
        try {
            String roll = wear(player, accessory(player, TOOL_ROLL,
                    tools(new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.IRON_AXE))), TOOL_LAYER);
            HeldRedirect.switchBar(player, true, ref(roll, PICKAXE_SLOT));
            HeldRedirect.switchBar(player, true, ref(roll, AXE_SLOT));
            context.assertTrue(HeldRedirect.active(player), "换格后掉回了原版栏");
            context.assertTrue(player.getMainHandItem().is(Items.IRON_AXE), "拿镐选斧，主手不是斧");
            context.assertTrue(slot(player, TOOL_LAYER, PICKAXE_SLOT).is(Items.IRON_PICKAXE)
                    && slot(player, TOOL_LAYER, AXE_SLOT).is(Items.IRON_AXE), "换格后挂件里的镐、斧不对");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void vanillaSlotChangeRetractsAccessory(GameTestHelper context) {
        // 拿着挂件里的镐按原版数字键换格：服务端收到原版换格包，先收回挂件，再照原版换到那一格。
        ServerPlayer player = player(context);
        try {
            String roll = wear(player, accessory(player, TOOL_ROLL, tools(new ItemStack(Items.IRON_PICKAXE))), TOOL_LAYER);
            player.getInventory().setItem(OTHER_VANILLA_SLOT, new ItemStack(Items.APPLE, APPLES));
            HeldRedirect.switchBar(player, true, ref(roll, PICKAXE_SLOT));
            player.connection.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(OTHER_VANILLA_SLOT));
            context.assertTrue(!HeldRedirect.active(player), "原版换格后挂件没收回");
            context.assertTrue(player.getInventory().getSelectedSlot() == OTHER_VANILLA_SLOT, "原版没换到那一格");
            context.assertTrue(player.getMainHandItem().is(Items.APPLE), "原版换格后主手不是那一格的苹果");
            context.assertTrue(slot(player, TOOL_LAYER, PICKAXE_SLOT).is(Items.IRON_PICKAXE), "收回后镐不在挂件里");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest(maxTicks = 40)
    public void foodIsEatenOnceThenHandReturns(GameTestHelper context) {
        // 选中食物囊的面包：到手就开始吃（不用再按右键），吃完面包少一个，自动回到原版栏，主手是原来的苹果。
        ServerPlayer player = player(context);
        String pouch = wear(player, accessory(player, FOOD_POUCH,
                List.of(new ItemStack(Items.BREAD, BREAD), ItemStack.EMPTY, ItemStack.EMPTY)), FOOD_LAYER);
        player.getInventory().setItem(VANILLA_SLOT, new ItemStack(Items.APPLE, APPLES));
        player.getFoodData().setFoodLevel(HUNGRY);
        HeldRedirect.switchBar(player, true, ref(pouch, 0));
        context.startSequence()
                .thenExecuteAfter(1, () -> {
                    context.assertTrue(player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND
                            && player.getUseItem().is(Items.BREAD), "选中面包后没自己开始吃");
                    complete(player);
                })
                .thenExecuteAfter(1, () -> {
                    context.assertTrue(player.getFoodData().getFoodLevel() > HUNGRY, "吃了没长饱食度");
                    context.assertTrue(slot(player, FOOD_LAYER, 0).getCount() == BREAD - 1,
                            "面包没少一个：" + slot(player, FOOD_LAYER, 0).getCount());
                    context.assertTrue(!HeldRedirect.active(player), "吃完没回到原版栏");
                    context.assertTrue(player.getMainHandItem().is(Items.APPLE), "吃完主手不是原来的苹果");
                    remove(context, player);
                })
                .thenSucceed();
    }

    @GameTest(maxTicks = 40)
    public void lastFoodEatenStillReturnsToVanilla(GameTestHelper context) {
        // 只剩一个：吃完格空了，选中格会自动挪到邻格；照样回原版栏，不把邻格的东西塞到手里。
        ServerPlayer player = player(context);
        String pouch = wear(player, accessory(player, FOOD_POUCH,
                List.of(new ItemStack(Items.BREAD), new ItemStack(Items.APPLE, APPLES), ItemStack.EMPTY)), FOOD_LAYER);
        player.getFoodData().setFoodLevel(HUNGRY);
        HeldRedirect.switchBar(player, true, ref(pouch, 0));
        context.startSequence()
                .thenExecuteAfter(1, () -> {
                    context.assertTrue(player.isUsingItem(), "选中最后一个面包后没开始吃");
                    complete(player);
                })
                .thenExecuteAfter(1, () -> {
                    context.assertTrue(slot(player, FOOD_LAYER, 0).isEmpty(), "最后一个面包吃完格没空");
                    context.assertTrue(!HeldRedirect.active(player), "吃完最后一个没回原版栏");
                    context.assertTrue(slot(player, FOOD_LAYER, 1).getCount() == APPLES, "邻格的苹果被动了");
                    remove(context, player);
                })
                .thenSucceed();
    }

    @GameTest(maxTicks = 40)
    public void fullStomachUsesNothingAndReturns(GameTestHelper context) {
        // 饱着选面包：原版吃不下，什么也不发生，面包一个不少，回到原版栏。
        ServerPlayer player = player(context);
        String pouch = wear(player, accessory(player, FOOD_POUCH,
                List.of(new ItemStack(Items.BREAD, BREAD), ItemStack.EMPTY, ItemStack.EMPTY)), FOOD_LAYER);
        player.getFoodData().setFoodLevel(FULL);
        HeldRedirect.switchBar(player, true, ref(pouch, 0));
        context.startSequence()
                .thenExecuteAfter(2, () -> {
                    context.assertTrue(!player.isUsingItem(), "饱着也开始吃了");
                    context.assertTrue(slot(player, FOOD_LAYER, 0).getCount() == BREAD, "饱着面包少了");
                    context.assertTrue(!HeldRedirect.active(player), "吃不下没回原版栏");
                    remove(context, player);
                })
                .thenSucceed();
    }

    @GameTest
    public void toolIsNotUsedOnSelect(GameTestHelper context) {
        // 开关类（工具、武器）选中只是拿在手里，不自己用，也不自己收回。
        ServerPlayer player = player(context);
        String roll = wear(player, accessory(player, TOOL_ROLL, tools(new ItemStack(Items.IRON_PICKAXE))), TOOL_LAYER);
        HeldRedirect.switchBar(player, true, ref(roll, PICKAXE_SLOT));
        context.startSequence()
                .thenExecuteAfter(2, () -> {
                    context.assertTrue(HeldRedirect.active(player) && player.getMainHandItem().is(Items.IRON_PICKAXE),
                            "选中镐过两刻手里没镐了");
                    context.assertTrue(!player.isUsingItem(), "选中镐自己用了起来");
                    remove(context, player);
                })
                .thenSucceed();
    }

    private static void complete(ServerPlayer player) {
        // 原版每刻倒数，到零时调这个受保护方法；测试玩家不走那一刻，直接走到这一步，后面的写入路径与原版相同。
        try {
            Method complete = LivingEntity.class.getDeclaredMethod("completeUsingItem");
            complete.setAccessible(true);
            complete.invoke(player);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("调不到 completeUsingItem", failure);
        }
    }
}

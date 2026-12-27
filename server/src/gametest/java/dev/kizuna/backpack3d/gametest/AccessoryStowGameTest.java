package dev.kizuna.backpack3d.gametest;

import static dev.kizuna.backpack3d.gametest.AccessoryDrawGameTest.finish;
import static dev.kizuna.backpack3d.gametest.AccessoryDrawGameTest.watch;
import static dev.kizuna.backpack3d.gametest.AccessoryFixtures.*;

import dev.kizuna.backpack3d.api.WornAccessories;
import dev.kizuna.backpack3d.server.AccessoryDraws;
import dev.kizuna.backpack3d.server.HeldRedirect;
import java.util.List;
import java.util.function.BiConsumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

/** 收回动作：到点东西才回到挂件上；途中被打、出手、换格、断手、丢出、死亡都立刻收完，剑始终只有一把。 */
public final class AccessoryStowGameTest {
    private static final Identifier SHEATH = Identifier.fromNamespaceAndPath("bs3d_gametest", "stow_sheath");
    private static final int STOW_TICKS = 6;
    private static final int OTHER_SLOT = 1;
    private static final double SEARCH_BLOCKS = 4;

    /** 剑在第 0 格、已经拿在手里，原版选中格放着面包。 */
    private record Scene(GameTestHelper context, ServerPlayer player, AccessoryDrawGameTest.Log log, String sheath) {
        static Scene holding(GameTestHelper context, ItemStack second) {
            ServerPlayer player = AccessoryFixtures.player(context);
            var log = watch(player, 0);
            player.getInventory().setItem(0, new ItemStack(Items.BREAD));
            String sheath = wear(player, accessory(player, SHEATH, List.of(new ItemStack(Items.IRON_SWORD), second)),
                    SWORD_LAYER);
            HeldRedirect.switchBar(player, true, ref(sheath, 0));
            context.assertTrue(player.getMainHandItem().is(Items.IRON_SWORD), "剑没拿到手");
            return new Scene(context, player, log, sheath);
        }

        void beginStow() {
            AccessoryDraws.stow(player);
            context.assertTrue(log.stowed().size() == 1, "没开始收回：" + log.stowed());
            context.assertTrue(player.getMainHandItem().is(Items.IRON_SWORD) && HeldRedirect.active(player),
                    "刚开始收剑就不在手里了");
        }

        /** 剑回到了鞘里、手里是原版选中格的面包，全身上下只有一把剑。 */
        void assertStowed(String when) {
            context.assertTrue(!HeldRedirect.active(player), when + "：没回到原版栏");
            context.assertTrue(player.getMainHandItem().is(Items.BREAD), when + "：手里不是原版选中格的东西");
            context.assertTrue(slot(player, SWORD_LAYER, 0).is(Items.IRON_SWORD), when + "：剑不在鞘里");
            assertOneSword(when);
        }

        void assertOneSword(String when) {
            long worn = WornAccessories.slots(player).stream().filter(slot -> slot.stack().is(Items.IRON_SWORD)).count();
            int carried = player.getInventory().countItem(Items.IRON_SWORD);
            long dropped = context.getLevel().getEntitiesOfClass(ItemEntity.class,
                            new AABB(player.blockPosition()).inflate(SEARCH_BLOCKS)).stream()
                    .filter(entity -> entity.getItem().is(Items.IRON_SWORD)).count();
            // 剑拿在手里时背包统计会把主手也算进去，这里只在收完以后调用。
            context.assertTrue(worn + carried + dropped == 1,
                    when + "：剑的数量不对，身上 " + worn + "、背包 " + carried + "、地上 " + dropped);
        }
    }

    @GameTest(maxTicks = 40)
    public void theSwordGoesBackOnlyWhenTheMotionReachesIt(GameTestHelper context) {
        Scene scene = Scene.holding(context, ItemStack.EMPTY);
        scene.beginStow();
        context.assertTrue(!WornAccessories.selected(scene.player).orElseThrow().ready(), "收回途中还报可以用");
        context.runAfterDelay(STOW_TICKS - 2, () -> context.assertTrue(
                scene.player.getMainHandItem().is(Items.IRON_SWORD), "没到时刻剑就回鞘了"));
        context.runAfterDelay(STOW_TICKS + 2, () -> {
            scene.assertStowed("到点");
            context.assertTrue(scene.log.stowCancelled().isEmpty(), "按时收好却停了动作，收势放不完");
            finish(context, scene.player);
        });
    }

    @GameTest
    public void anAccessoryWithoutTheFieldsStowsAtOnce(GameTestHelper context) {
        ServerPlayer player = player(context);
        var log = watch(player, 0);
        String roll = wear(player, accessory(player, TOOL_ROLL, tools(new ItemStack(Items.IRON_PICKAXE))), TOOL_LAYER);
        HeldRedirect.switchBar(player, true, ref(roll, PICKAXE_SLOT));
        AccessoryDraws.stow(player);
        context.assertTrue(!HeldRedirect.active(player) && player.getMainHandItem().isEmpty(), "没写收回动作却没立刻收回");
        context.assertTrue(log.stowed().isEmpty(), "没写收回动作也去问了处理者");
        finish(context, player);
    }

    @GameTest(maxTicks = 40)
    public void beingHitFinishesAtOnce(GameTestHelper context) {
        interrupted(context, "挨打", (scene, player) ->
                player.hurtServer(context.getLevel(), context.getLevel().damageSources().generic(), 1));
    }

    @GameTest(maxTicks = 40)
    public void attackingStillStrikesWithTheSword(GameTestHelper context) {
        interrupted(context, "出手", (scene, player) -> {
            var pig = context.spawn(EntityTypes.PIG, STAND.east());
            player.attack(pig);
            // 这一下仍是剑打的：同一刻里剑还在手上，掉了一点耐久。
            context.assertTrue(player.getMainHandItem().is(Items.IRON_SWORD)
                    && player.getMainHandItem().getDamageValue() == 1, "出手那一下不是剑打的");
        });
    }

    @GameTest(maxTicks = 40)
    public void addonMovesInterruptTheStow(GameTestHelper context) {
        interrupted(context, "附属出招", (scene, player) ->
                dev.kizuna.backpack3d.api.AccessoryDraw.interruptStow(player));
    }

    @GameTest(maxTicks = 40)
    public void aMoveWithTheOtherHandInterruptsTheStow(GameTestHelper context) {
        interrupted(context, "用副手出招", (scene, player) ->
                dev.kizuna.backpack3d.api.AccessoryDraw.strikeWith(player, InteractionHand.OFF_HAND));
    }

    @GameTest(maxTicks = 40)
    public void aMoveWithTheSwordKeepsItInTheHand(GameTestHelper context) {
        Scene scene = Scene.holding(context, ItemStack.EMPTY);
        scene.beginStow();
        dev.kizuna.backpack3d.api.AccessoryDraw.strikeWith(scene.player, InteractionHand.MAIN_HAND);
        context.assertTrue(scene.log.stowCancelled().size() == 1, "拿这把剑出招，收回动作没停");
        // 原来收好的时刻过了，剑还在手里，也还能再收。
        context.runAfterDelay(STOW_TICKS + 2, () -> {
            context.assertTrue(HeldRedirect.active(scene.player) && scene.player.getMainHandItem().is(Items.IRON_SWORD),
                    "出招途中剑被收走了");
            context.assertTrue(WornAccessories.selected(scene.player).orElseThrow().ready(), "剑留在手里却报用不了");
            AccessoryDraws.stow(scene.player);
            context.assertTrue(scene.log.stowed().size() == 2, "出过招以后收不了剑");
            finish(context, scene.player);
        });
    }

    private static void interrupted(GameTestHelper context, String cause, BiConsumer<Scene, ServerPlayer> act) {
        Scene scene = Scene.holding(context, ItemStack.EMPTY);
        scene.beginStow();
        act.accept(scene, scene.player);
        context.runAfterDelay(1, () -> {
            scene.assertStowed(cause);
            context.assertTrue(scene.log.stowCancelled().size() == 1, cause + "：收回动作没停");
            finish(context, scene.player);
        });
    }

    @GameTest
    public void numberKeyAndSecondPickFinishAtOnce(GameTestHelper context) {
        Scene scene = Scene.holding(context, ItemStack.EMPTY);
        scene.beginStow();
        scene.player.connection.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(1));
        context.assertTrue(!HeldRedirect.active(scene.player) && scene.player.getMainHandItem().isEmpty(),
                "数字键换格没立刻收完");
        scene.assertOneSword("数字键");
        scene.player.connection.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(0));
        HeldRedirect.switchBar(scene.player, true, ref(scene.sheath, 0));
        AccessoryDraws.stow(scene.player);
        AccessoryDraws.stow(scene.player);
        scene.assertStowed("轮盘再点一次");
        context.assertTrue(scene.log.stowed().size() == 2 && scene.log.stowCancelled().size() == 2, "两次收回没都停掉动作");
        finish(context, scene.player);
    }

    @GameTest(maxTicks = 40)
    public void takingAnotherSlotPutsTheFirstBack(GameTestHelper context) {
        Scene scene = Scene.holding(context, new ItemStack(Items.GOLDEN_SWORD));
        scene.beginStow();
        HeldRedirect.switchBar(scene.player, true, ref(scene.sheath, OTHER_SLOT));
        context.assertTrue(scene.player.getMainHandItem().is(Items.GOLDEN_SWORD)
                && slot(scene.player, SWORD_LAYER, 0).is(Items.IRON_SWORD), "换拿第二把时第一把没回鞘");
        context.assertTrue(scene.log.stowCancelled().size() == 1, "换拿另一格，收回动作没停");
        // 原来那次收回到点以后不能把新拿的也收走。
        context.runAfterDelay(STOW_TICKS + 2, () -> {
            context.assertTrue(scene.player.getMainHandItem().is(Items.GOLDEN_SWORD), "旧的收回把新拿的剑收走了");
            finish(context, scene.player);
        });
    }

    @GameTest(maxTicks = 40)
    public void losingTheHandKeepsTheSwordInTheSheath(GameTestHelper context) {
        Scene scene = Scene.holding(context, ItemStack.EMPTY);
        scene.beginStow();
        HandUseGameTest.block(scene.player, InteractionHand.MAIN_HAND);
        context.runAfterDelay(1, () -> {
            HandUseGameTest.unblock(scene.player);
            scene.assertStowed("收的途中断手");
            finish(context, scene.player);
        });
    }

    @GameTest(maxTicks = 40)
    public void throwingTheSwordEndsTheStow(GameTestHelper context) {
        Scene scene = Scene.holding(context, ItemStack.EMPTY);
        scene.beginStow();
        scene.player.drop(true);
        context.runAfterDelay(1, () -> {
            context.assertTrue(!HeldRedirect.active(scene.player), "剑丢掉了还停在挂件栏");
            context.assertTrue(slot(scene.player, SWORD_LAYER, 0).isEmpty(), "剑丢掉了鞘里还有一把");
            scene.assertOneSword("丢出");
            finish(context, scene.player);
        });
    }

    @GameTest(maxTicks = 40)
    public void dyingMidwayLeavesNothingInTheHand(GameTestHelper context) {
        Scene scene = Scene.holding(context, ItemStack.EMPTY);
        scene.beginStow();
        scene.player.setHealth(0);
        context.runAfterDelay(1, () -> {
            context.assertTrue(!HeldRedirect.active(scene.player), "死在收回途中，还停在挂件栏");
            scene.assertOneSword("死亡");
            finish(context, scene.player);
        });
    }
}

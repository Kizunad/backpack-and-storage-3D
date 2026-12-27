package dev.kizuna.backpack3d.gametest;

import static dev.kizuna.backpack3d.gametest.AccessoryFixtures.*;

import dev.kizuna.backpack3d.api.HandUse;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.server.HeldRedirect;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

/**
 * 持物手判定（{@link HandUse}）：用一个假的判定，只对本组用例的玩家说「这只手拿不住」。
 * 主手拿不住用副手取、收；两只手都拿不住不让取；拿着的那只手变成拿不住时东西脱手掉在脚边。
 */
public final class HandUseGameTest {
    static final String REASON = "bs3d_gametest.hand_blocked";
    private static final double SEARCH_BLOCKS = 4;
    private static final int APPLES = 4;
    private static final Map<UUID, Set<InteractionHand>> BLOCKED = new ConcurrentHashMap<>();

    static {
        HandUse.register("bs3d_gametest", (player, hand) ->
                BLOCKED.getOrDefault(player.getUUID(), Set.of()).contains(hand)
                        ? HandUse.Verdict.blocked(REASON) : HandUse.Verdict.USABLE);
    }

    @GameTest
    public void brokenMainHandTakesWithOffhand(GameTestHelper context) {
        // 主手拿不住：镐拿到副手（副手原来的苹果原地不动、界面里的副手格还是苹果），主手照旧是原版选中格；再选同一格收回。
        ServerPlayer player = player(context);
        try {
            block(player, InteractionHand.MAIN_HAND);
            String roll = wear(player, accessory(player, TOOL_ROLL, tools(new ItemStack(Items.IRON_PICKAXE))), TOOL_LAYER);
            player.getInventory().setItem(0, new ItemStack(Items.BREAD));
            player.getInventory().setItem(net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND,
                    new ItemStack(Items.APPLE, APPLES));
            HeldRedirect.switchBar(player, true, ref(roll, PICKAXE_SLOT));
            context.assertTrue(HeldRedirect.heldBy(player) == InteractionHand.OFF_HAND, "主手拿不住却没用副手");
            context.assertTrue(player.getOffhandItem().is(Items.IRON_PICKAXE), "副手里不是镐");
            context.assertTrue(player.getMainHandItem().is(Items.BREAD), "主手不是原版选中格的面包");
            context.assertTrue(player.getInventory().getItem(net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND)
                    .is(Items.APPLE), "原版副手格里的苹果被动了");
            HeldRedirect.switchBar(player, false, null);
            context.assertTrue(player.getOffhandItem().is(Items.APPLE) && player.getOffhandItem().getCount() == APPLES,
                    "收回后副手不是原来的苹果");
            context.assertTrue(slot(player, TOOL_LAYER, PICKAXE_SLOT).is(Items.IRON_PICKAXE), "收回后镐不在挂件里");
        } finally {
            BLOCKED.remove(player.getUUID());
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void bothHandsBrokenRefuseTaking(GameTestHelper context) {
        ServerPlayer player = player(context);
        try {
            block(player, InteractionHand.MAIN_HAND, InteractionHand.OFF_HAND);
            String roll = wear(player, accessory(player, TOOL_ROLL, tools(new ItemStack(Items.IRON_PICKAXE))), TOOL_LAYER);
            SavedInventory before = data(player);
            boolean refused = false;
            try {
                HeldRedirect.switchBar(player, true, ref(roll, PICKAXE_SLOT));
            } catch (IllegalArgumentException expected) {
                refused = true;
            }
            context.assertTrue(refused, "两只手都拿不住也取出来了");
            context.assertTrue(data(player).equals(before), "拒绝后存档变了");
            context.assertTrue(!player.getMainHandItem().is(Items.IRON_PICKAXE)
                    && !player.getOffhandItem().is(Items.IRON_PICKAXE), "两只手都拿不住手里却有镐");
        } finally {
            BLOCKED.remove(player.getUUID());
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest(maxTicks = 20)
    public void handLosingGripDropsTheItem(GameTestHelper context) {
        // 拿着镐时主手变成拿不住：下一刻末镐掉在脚边，工具套那一格空了，回到原版栏。
        ServerPlayer player = player(context);
        String roll = wear(player, accessory(player, TOOL_ROLL, tools(new ItemStack(Items.IRON_PICKAXE))), TOOL_LAYER);
        HeldRedirect.switchBar(player, true, ref(roll, PICKAXE_SLOT));
        context.assertTrue(player.getMainHandItem().is(Items.IRON_PICKAXE), "没取到镐");
        block(player, InteractionHand.MAIN_HAND);
        context.startSequence()
                .thenExecuteAfter(1, () -> {
                    try {
                        context.assertTrue(!HeldRedirect.active(player), "手拿不住了还在挂件栏");
                        context.assertTrue(slot(player, TOOL_LAYER, PICKAXE_SLOT).isEmpty(), "脱手后工具套里还有镐");
                        long dropped = context.getLevel().getEntitiesOfClass(ItemEntity.class,
                                        new AABB(player.blockPosition()).inflate(SEARCH_BLOCKS)).stream()
                                .filter(entity -> entity.getItem().is(Items.IRON_PICKAXE)).count();
                        context.assertTrue(dropped == 1, "脚边没有掉下的镐：" + dropped);
                    } finally {
                        BLOCKED.remove(player.getUUID());
                        remove(context, player);
                    }
                })
                .thenSucceed();
    }

    static void unblock(ServerPlayer player) {
        BLOCKED.remove(player.getUUID());
    }

    static void block(ServerPlayer player, InteractionHand... hands) {
        Set<InteractionHand> set = EnumSet.noneOf(InteractionHand.class);
        set.addAll(java.util.List.of(hands));
        BLOCKED.put(player.getUUID(), set);
    }
}

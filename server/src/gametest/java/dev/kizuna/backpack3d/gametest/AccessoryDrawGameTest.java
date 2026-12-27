package dev.kizuna.backpack3d.gametest;

import static dev.kizuna.backpack3d.gametest.AccessoryFixtures.*;

import dev.kizuna.backpack3d.api.AccessoryDraw;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.HeldRedirect;
import dev.kizuna.backpack3d.service.ContainerTree;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** 取用：到手前主手为空、东西仍在挂件里、打不出去；换格、切栏、脱下都取消；空格和没登记的人不等。 */
public final class AccessoryDrawGameTest {
    private static final int DRAW_TICKS = 8;
    private static final int APPLES = 4;
    // 只接管本组用例的玩家，别的用例照旧立刻到手。
    private static final Map<UUID, Log> LOGS = new ConcurrentHashMap<>();

    /** stowTicks 为 0 时收回照旧立刻完成。 */
    record Log(List<AccessoryDraw.Draw> begun, List<AccessoryDraw.Draw> cancelled,
               List<AccessoryDraw.Draw> stowed, List<AccessoryDraw.Draw> stowCancelled, int drawTicks) {}

    static {
        AccessoryDraw.register(new AccessoryDraw.Handler() {
            @Override
            public int begin(ServerPlayer player, AccessoryDraw.Draw draw) {
                Log log = LOGS.get(player.getUUID());
                if (log == null) {
                    return 0;
                }
                log.begun.add(draw);
                return log.drawTicks;
            }

            @Override
            public void cancelled(ServerPlayer player, AccessoryDraw.Draw draw) {
                LOGS.get(player.getUUID()).cancelled.add(draw);
            }

            @Override
            public int stow(ServerPlayer player, AccessoryDraw.Draw draw) {
                Log log = LOGS.get(player.getUUID());
                if (log == null) {
                    return 0;
                }
                log.stowed.add(draw);
                return draw.type().stowTicks();
            }

            @Override
            public void stowCancelled(ServerPlayer player, AccessoryDraw.Draw draw) {
                LOGS.get(player.getUUID()).stowCancelled.add(draw);
            }
        });
    }

    @GameTest(maxTicks = 60)
    public void handStaysEmptyUntilTheDrawEnds(GameTestHelper context) {
        ServerPlayer player = player(context);
        Log log = watch(player);
        String roll = wear(player, accessory(player, TOOL_ROLL, tools(new ItemStack(Items.IRON_PICKAXE))), TOOL_LAYER);
        HeldRedirect.switchBar(player, true, ref(roll, PICKAXE_SLOT));
        context.assertTrue(player.getMainHandItem().isEmpty(), "刚切格镐就在手里了");
        context.assertTrue(slot(player, TOOL_LAYER, PICKAXE_SLOT).is(Items.IRON_PICKAXE), "取用途中镐不在挂件里");
        context.assertTrue(log.begun.size() == 1 && log.begun.getFirst().type().id().equals(TOOL_ROLL)
                && log.begun.getFirst().index() == PICKAXE_SLOT, "处理者没收到这一格：" + log.begun);

        // 到手前攻击不算数；别的逻辑往主手塞东西进原版栏，不顶掉挂件里的镐。
        var target = context.spawn(EntityTypes.PIG, STAND.east());
        float health = target.getHealth();
        player.attack(target);
        context.assertTrue(target.getHealth() == health, "还没到手就打中了");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.APPLE, APPLES));
        context.assertTrue(player.getInventory().contains(new ItemStack(Items.APPLE))
                && slot(player, TOOL_LAYER, PICKAXE_SLOT).is(Items.IRON_PICKAXE), "塞进主手的苹果没进原版栏或顶掉了镐");

        context.runAfterDelay(DRAW_TICKS - 2, () ->
                context.assertTrue(player.getMainHandItem().isEmpty(), "没到时刻镐就到手了"));
        context.runAfterDelay(DRAW_TICKS + 2, () -> {
            context.assertTrue(player.getMainHandItem().is(Items.IRON_PICKAXE), "到了时刻镐还没到手");
            context.assertTrue(log.cancelled.isEmpty(), "正常到手却报了取消");
            finish(context, player);
        });
    }

    @GameTest
    public void aSatchelOnTheSameSideSwitchesToTheBesideDraw(GameTestHelper context) {
        // 食物囊夹具写了左侧让位的取用剪辑：左侧垂着布挎包才换，右侧的皮挎包不换。
        ServerPlayer player = player(context);
        Log log = watch(player);
        String pouch = wear(player, accessory(player, FOOD_POUCH, List.of(new ItemStack(Items.APPLE))), FOOD_LAYER);
        var plain = data(player);
        for (String bag : List.of("pi_kua_bao", "bu_kua_bao")) {
            storage(player).bs3d$setInventory(plain.toBuilder()
                    .addWorn(WornContainer.newBuilder()
                            .setStackNbt(StackCodec.encode(ContainerItems.create(
                                    Identifier.fromNamespaceAndPath("bs3d", bag)), player.registryAccess()))
                            .setMount(Mount.TORSO_FRONT)
                            .setWaistAngleDegrees(ContainerTree.defaultAngle(Mount.TORSO_FRONT)))
                    .build());
            HeldRedirect.switchBar(player, true, ref(pouch, 0));
            var type = log.begun.getLast().type();
            boolean beside = bag.equals("bu_kua_bao");
            context.assertTrue(type.drawAnimation().equals("bs3d_gametest:draw_food_pouch" + (beside ? "_beside" : ""))
                    && type.drawTicks() == (beside ? 9 : 6), bag + "：取用剪辑不对 " + type.drawAnimation());
            HeldRedirect.switchBar(player, false, null);
        }
        context.assertTrue(log.begun.size() == 2 && log.cancelled.size() == 2, "取用次数不对：" + log.begun.size());
        finish(context, player);
    }

    @GameTest(maxTicks = 60)
    public void changingSlotOrBarCancelsTheDraw(GameTestHelper context) {
        ServerPlayer player = player(context);
        Log log = watch(player);
        List<ItemStack> tools = new ArrayList<>(tools(new ItemStack(Items.IRON_PICKAXE)));
        tools.set(AXE_SLOT, new ItemStack(Items.IRON_AXE));
        String roll = wear(player, accessory(player, TOOL_ROLL, tools), TOOL_LAYER);
        HeldRedirect.switchBar(player, true, ref(roll, PICKAXE_SLOT));
        HeldRedirect.switchBar(player, true, ref(roll, AXE_SLOT));
        context.assertTrue(log.begun.size() == 2 && log.cancelled.size() == 1
                && log.cancelled.getFirst().index() == PICKAXE_SLOT, "换格没取消上一次：" + log.cancelled);
        // 空格不耗时，也不算一次取用。
        HeldRedirect.switchBar(player, true, ref(roll, SHEARS_SLOT));
        context.assertTrue(log.begun.size() == 2 && log.cancelled.size() == 2, "切到空格还在取用");
        HeldRedirect.switchBar(player, true, ref(roll, AXE_SLOT));
        HeldRedirect.switchBar(player, false, null);
        context.assertTrue(log.begun.size() == 3 && log.cancelled.size() == 3, "切回原版栏没取消");
        context.runAfterDelay(DRAW_TICKS + 2, () -> {
            context.assertTrue(player.getMainHandItem().isEmpty(), "取消以后斧头还是到了手里");
            finish(context, player);
        });
    }

    @GameTest(maxTicks = 60)
    public void takingTheItemOutCancelsTheDraw(GameTestHelper context) {
        ServerPlayer player = player(context);
        Log log = watch(player);
        ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
        String roll = wear(player, accessory(player, TOOL_ROLL, tools(pickaxe)), TOOL_LAYER);
        HeldRedirect.switchBar(player, true, ref(roll, PICKAXE_SLOT));
        context.assertTrue(HeldRedirect.replace(player, roll, PICKAXE_SLOT, pickaxe, ItemStack.EMPTY), "格里的镐拿不走");
        context.runAfterDelay(2, () -> {
            context.assertTrue(log.cancelled.size() == 1, "东西没了，取用没取消");
            finish(context, player);
        });
    }

    private static Log watch(ServerPlayer player) {
        return watch(player, DRAW_TICKS);
    }

    /** 接管这位玩家的取用和收回；drawTicks 为 0 是取用立刻到手。处理者全服只能登记一个，收回的用例也借这里。 */
    static Log watch(ServerPlayer player, int drawTicks) {
        Log log = new Log(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), drawTicks);
        LOGS.put(player.getUUID(), log);
        return log;
    }

    static void finish(GameTestHelper context, ServerPlayer player) {
        LOGS.remove(player.getUUID());
        remove(context, player);
        context.succeed();
    }
}

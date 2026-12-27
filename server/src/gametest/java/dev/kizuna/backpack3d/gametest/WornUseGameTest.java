package dev.kizuna.backpack3d.gametest;

import static dev.kizuna.backpack3d.gametest.AccessoryDrawGameTest.finish;
import static dev.kizuna.backpack3d.gametest.AccessoryDrawGameTest.watch;
import static dev.kizuna.backpack3d.gametest.AccessoryFixtures.*;

import dev.kizuna.backpack3d.api.WornAccessories;
import dev.kizuna.backpack3d.server.AccessoryDraws;
import dev.kizuna.backpack3d.protocol.Messages;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.EquipmentAppearance;
import dev.kizuna.backpack3d.server.HeldRedirect;
import dev.kizuna.backpack3d.server.VolumeServer;
import dev.kizuna.backpack3d.server.VolumeSession;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

/** 戴在手臂上用的挂件（worn_use、other_side）和三格镖囊。 */
public final class WornUseGameTest {
    private static final Identifier TUBE = Identifier.fromNamespaceAndPath("bs3d_gametest", "arm_tube");
    private static final Identifier POUCH = Identifier.fromNamespaceAndPath("bs3d_gametest", "dart_pouch");
    private static final Identifier RATION = Identifier.fromNamespaceAndPath("bs3d_gametest", "arm_ration");
    private static final String LEFT = "acc_left_forearm";
    private static final String RIGHT = "acc_right_forearm";
    private static final String THIGH = "acc_left_thigh";
    private static final int BOLTS = 6;
    private static final int DARTS = 8;
    private static final int HUNGRY = 10;
    private static final double SEARCH_BLOCKS = 4;

    private static ItemStack tube(ServerPlayer player, int bolts) {
        return accessory(player, TUBE, List.of(bolts == 0 ? ItemStack.EMPTY : new ItemStack(Items.ARROW, bolts)));
    }

    @GameTest
    public void leftTubeLeavesTheSwordInTheRightHand(GameTestHelper context) {
        ServerPlayer player = player(context);
        var log = watch(player, 0);
        player.setMainArm(HumanoidArm.RIGHT);
        player.getInventory().setItem(0, new ItemStack(Items.IRON_SWORD));
        String left = wear(player, tube(player, BOLTS), LEFT);
        String right = wear(player, tube(player, 1), RIGHT);
        HeldRedirect.switchBar(player, true, ref(left, 0));
        context.assertTrue(player.getMainHandItem().is(Items.IRON_SWORD), "选中左臂的筒，右手的剑没了");
        context.assertTrue(player.getOffhandItem().getCount() == BOLTS, "左手用不到筒里的箭");
        var selected = WornAccessories.selected(player).orElseThrow();
        context.assertTrue(selected.layer().equals(LEFT) && selected.hand() == InteractionHand.OFF_HAND
                && selected.wornUse() && selected.ready() && selected.type().equals(TUBE), "查询口不对：" + selected);
        context.assertTrue(log.begun().getLast().type().drawAnimation().equals("bs3d_gametest:draw_arm_tube"),
                "左臂播的不是左臂那段");
        HeldRedirect.switchBar(player, true, ref(right, 0));
        context.assertTrue(player.getMainHandItem().is(Items.ARROW) && player.getOffhandItem().isEmpty(),
                "选中右臂的筒没换到主手");
        context.assertTrue(log.begun().getLast().type().drawAnimation().equals("bs3d_gametest:draw_arm_tube_right")
                && log.begun().getLast().type().drawTicks() == 9, "右臂播的不是右臂那段");
        HeldRedirect.switchBar(player, false, null);
        context.assertTrue(WornAccessories.selected(player).isEmpty(), "回到原版栏还报着选中");
        finish(context, player);
    }

    @GameTest
    public void leftHandedPlayersGetTheClipThatMirrorsOntoTheSameArm(GameTestHelper context) {
        ServerPlayer player = player(context);
        var log = watch(player, 0);
        player.setMainArm(HumanoidArm.LEFT);
        String left = wear(player, tube(player, BOLTS), LEFT);
        HeldRedirect.switchBar(player, true, ref(left, 0));
        context.assertTrue(HeldRedirect.heldBy(player) == InteractionHand.MAIN_HAND, "惯用左手，左臂的筒没算主手");
        // PA 给惯用左手的人把剪辑左右镜像：右臂那段镜像过来动的是左臂。
        context.assertTrue(log.begun().getLast().type().drawAnimation().equals("bs3d_gametest:draw_arm_tube_right"),
                "惯用左手给错了剪辑：" + log.begun().getLast().type().drawAnimation());
        finish(context, player);
    }

    @GameTest(maxTicks = 40)
    public void withoutAMirroredClipTheOneShotItemIsStillUsed(GameTestHelper context) {
        ServerPlayer player = player(context);
        var log = watch(player, 0);
        player.setMainArm(HumanoidArm.LEFT);
        player.getFoodData().setFoodLevel(HUNGRY);
        String ration = wear(player, accessory(player, RATION, List.of(new ItemStack(Items.BREAD, 2))), LEFT);
        HeldRedirect.switchBar(player, true, ref(ration, 0));
        context.runAfterDelay(2, () -> {
            context.assertTrue(log.begun().isEmpty(), "没有另一侧的剪辑，却播了会镜像到另一条手臂的那段");
            context.assertTrue(player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND,
                    "没有剪辑可播，选中面包后就不吃了");
            finish(context, player);
        });
    }

    @GameTest
    public void eachSideTakesOneAndOtherLayersRefuse(GameTestHelper context) {
        ServerPlayer player = player(context);
        wear(player, tube(player, BOLTS), LEFT);
        for (String layer : List.of(LEFT, THIGH, SWORD_LAYER)) {
            boolean refused = false;
            try {
                wear(player, tube(player, 1), layer);
            } catch (IllegalArgumentException expected) {
                refused = true;
            }
            context.assertTrue(refused, "筒不该能戴到 " + layer);
        }
        player.getInventory().setItem(SOURCE_SLOT, ItemStack.EMPTY);
        wear(player, tube(player, 1), RIGHT);
        // 存档重读一遍，两侧各归各的层和位置。
        var layers = WornAccessories.slots(player).stream().map(WornAccessories.Slot::layer).toList();
        context.assertTrue(layers.equals(List.of(RIGHT, LEFT)), "两只筒的层不对：" + layers);
        remove(context, player);
        context.succeed();
    }

    @GameTest(maxTicks = 40)
    public void aBrokenArmOnlyStopsItsOwnTube(GameTestHelper context) {
        ServerPlayer player = player(context);
        var log = watch(player, 0);
        player.setMainArm(HumanoidArm.RIGHT);
        String left = wear(player, tube(player, BOLTS), LEFT);
        String right = wear(player, tube(player, BOLTS), RIGHT);
        HeldRedirect.switchBar(player, true, ref(left, 0));
        HandUseGameTest.block(player, InteractionHand.OFF_HAND);
        context.runAfterDelay(1, () -> {
            try {
                context.assertTrue(!HeldRedirect.active(player), "左手用不了了，左臂的筒还举着");
                context.assertTrue(slot(player, LEFT, 0).getCount() == BOLTS, "筒里的箭少了");
                context.assertTrue(context.getLevel().getEntitiesOfClass(ItemEntity.class,
                        new AABB(player.blockPosition()).inflate(SEARCH_BLOCKS)).isEmpty(), "箭掉到地上了");
                boolean refused = false;
                try {
                    HeldRedirect.switchBar(player, true, ref(left, 0));
                } catch (IllegalArgumentException expected) {
                    refused = true;
                }
                context.assertTrue(refused && !HeldRedirect.active(player), "左手用不了，左臂的筒还选得上（或换到了右手）");
                HeldRedirect.switchBar(player, true, ref(right, 0));
                context.assertTrue(player.getMainHandItem().getCount() == BOLTS, "右臂的筒受了左手牵连");
            } finally {
                HandUseGameTest.unblock(player);
            }
            context.assertTrue(log.begun().size() == 2, "取用次数不对：" + log.begun().size());
            finish(context, player);
        });
    }

    @GameTest(maxTicks = 60)
    public void anEmptyTubeCanBeRaisedAndLowered(GameTestHelper context) {
        ServerPlayer player = player(context);
        int raise = 4;
        var log = watch(player, raise);
        player.setMainArm(HumanoidArm.RIGHT);
        player.getInventory().setItem(0, new ItemStack(Items.IRON_SWORD));
        String left = wear(player, tube(player, 0), LEFT);
        HeldRedirect.switchBar(player, true, ref(left, 0));
        context.assertTrue(log.begun().size() == 1 && !WornAccessories.selected(player).orElseThrow().ready(),
                "空筒没播抬臂");
        // 抬左臂时右手的剑照样能打。
        var pig = context.spawn(EntityTypes.PIG, STAND.east());
        float health = pig.getHealth();
        player.attack(pig);
        context.assertTrue(pig.getHealth() < health, "抬左臂的时候右手的剑打不出去");
        context.runAfterDelay(raise + 2, () -> {
            var selected = WornAccessories.selected(player).orElseThrow();
            context.assertTrue(selected.ready() && selected.stack().isEmpty() && log.cancelled().isEmpty(),
                    "空筒抬不稳：" + selected);
            AccessoryDraws.stow(player);
            context.assertTrue(log.stowed().size() == 1, "空筒放下没有动作");
        });
        context.runAfterDelay(raise + 2 + 5 + 2, () -> {
            context.assertTrue(!HeldRedirect.active(player), "空筒没放下");
            finish(context, player);
        });
    }

    @GameTest
    public void theArmShowsTheTubeAndTheHandShowsNothing(GameTestHelper context) throws ReflectiveOperationException {
        ServerPlayer player = player(context);
        player.setMainArm(HumanoidArm.RIGHT);
        String left = wear(player, tube(player, BOLTS), LEFT);
        String sword = wear(player, accessory(player, SWORD_CASE, List.of(new ItemStack(Items.IRON_SWORD), ItemStack.EMPTY)),
                SWORD_LAYER);
        List<EquipmentAppearance> sent = new ArrayList<>();
        var session = new VolumeSession(context.getLevel().getServer(),
                TestConnections.recording(player, Messages.APPEARANCE, sent), service(), VolumeServer.RULES);
        session.tick();
        var idle = sent.getLast();
        context.assertTrue(!idle.getMainHandHidden() && !idle.getOffHandHidden(), "没选筒就藏了手里的东西");
        HeldRedirect.switchBar(player, true, ref(left, 0));
        session.tick();
        var using = sent.getLast();
        context.assertTrue(using.getOffHandHidden() && !using.getMainHandHidden(), "用着左臂的筒，藏的手不对：" + using);
        context.assertTrue(using.getModelsList().equals(idle.getModelsList()), "用着筒的时候手臂上的筒或箭没照画");
        // 换成一般挂件：手里照画，匣里那一格画空。
        HeldRedirect.switchBar(player, true, ref(sword, 0));
        session.tick();
        var holding = sent.getLast();
        context.assertTrue(!holding.getMainHandHidden() && !holding.getOffHandHidden(), "拿着剑却藏了手");
        context.assertTrue(!holding.getModelsList().equals(idle.getModelsList()), "剑在手里，匣里还画着一把");
        session.close();
        remove(context, player);
        context.succeed();
    }

    @GameTest
    public void pouchHoldsThreeKindsUpToEight(GameTestHelper context) {
        ServerPlayer player = player(context);
        String pouch = wear(player, accessory(player, POUCH, List.of(new ItemStack(Items.ARROW, DARTS),
                new ItemStack(Items.SPECTRAL_ARROW, DARTS), ItemStack.EMPTY)), THIGH);
        HeldRedirect.switchBar(player, true, ref(pouch, 1));
        context.assertTrue(player.getMainHandItem().is(Items.SPECTRAL_ARROW)
                && player.getMainHandItem().getCount() == DARTS, "第二格取不出来");
        // 投出一枚只减数量，手里还是同一个对象，不打断瞄准。
        ItemStack held = player.getMainHandItem();
        held.shrink(1);
        HeldRedirect.flush(player);
        context.assertTrue(player.getMainHandItem() == held && slot(player, THIGH, 1).getCount() == DARTS - 1,
                "投出一枚后手里换了对象或囊里没减");
        context.assertTrue(!WornAccessories.replace(player, pouch, 2, ItemStack.EMPTY, new ItemStack(Items.ARROW, DARTS + 1)),
                "一格塞进了九枚");
        context.assertTrue(!WornAccessories.replace(player, pouch, 2, ItemStack.EMPTY, new ItemStack(Items.STICK)),
                "镖囊收了别的东西");
        remove(context, player);
        context.succeed();
    }
}

package dev.kizuna.backpack3d.gametest;

import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.Messages;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.EquipmentAppearance;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.LidRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.OpenLids;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.server.VolumeServer;
import dev.kizuna.backpack3d.server.VolumeSession;
import dev.kizuna.backpack3d.service.ContainerTree;
import dev.kizuna.backpack3d.service.TransferService;
import dev.kizuna.inventoryui.server.ServerConnection;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 打开背包界面时，世界里身上那只包的盖子跟着开合：本人开包记进服务端，看得见他的人收到的外观里那只包带 lid_open；
 * 关包、倒下、下线、换维度都不留「开着」。
 * 测试假玩家没有客户端，开合请求直接交给本人的会话（和真请求走同一个入口 VolumeSession.lid），
 * 追踪登记照 WornEquipmentSyncGameTest 的做法在同步前一刻写进 TrackedPlayers。
 */
public final class WornLidGameTest {
    // 两名测试玩家放进世界后等几刻，让实体表登记完，单位为刻。
    private static final int SETTLE_TICKS = 10;
    private static final double APART_BLOCKS = 2;
    // 一只腰挂、一只背后：只开腰上那只，背上那只必须仍是合着的。
    private static final Identifier POUCH = Identifier.fromNamespaceAndPath("bs3d", "ore_sack");
    private static final Identifier PACK = Identifier.fromNamespaceAndPath("bs3d", "za_pi_xing_nang");

    @GameTest(maxTicks = SETTLE_TICKS + 20)
    public void openLidReachesViewerAndCloseClearsIt(GameTestHelper context) throws ReflectiveOperationException {
        var fixture = new Fixture(context);
        context.runAfterDelay(SETTLE_TICKS, () -> fixture.run(() -> {
            fixture.open();
            context.assertTrue(OpenLids.of(fixture.wearer.getUUID()).equals(Set.of(fixture.pouchId)),
                    "开包后服务端没记到开着的那只：" + OpenLids.of(fixture.wearer.getUUID()));
            fixture.viewerSession.tick();
            fixture.expectLid(true, "开包后");
            // 全部合上（关界面）。
            fixture.close("");
            context.assertTrue(OpenLids.of(fixture.wearer.getUUID()).isEmpty(), "关包后服务端还记着开着");
            fixture.viewerSession.tick();
            fixture.expectLid(false, "关包后");
            // 单只合上同样清掉。
            fixture.open();
            fixture.close(fixture.pouchId);
            context.assertTrue(OpenLids.of(fixture.wearer.getUUID()).isEmpty(), "合上单只后服务端还记着开着");
            // 不在身上的 ID 不记、不报错。
            fixture.wearerSession.lid(LidRequest.newBuilder().setSession(fixture.wearerConnection.id())
                    .setContainer(UUID.randomUUID().toString()).setOpen(true).build());
            context.assertTrue(OpenLids.of(fixture.wearer.getUUID()).isEmpty(), "不在身上的容器被记成开着");
        }));
    }

    @GameTest(maxTicks = SETTLE_TICKS + 20)
    public void deathAndDisconnectDoNotLeaveLidOpen(GameTestHelper context) throws ReflectiveOperationException {
        var fixture = new Fixture(context);
        context.runAfterDelay(SETTLE_TICKS, () -> fixture.run(() -> {
            fixture.open();
            fixture.viewerSession.tick();
            fixture.expectLid(true, "倒下前");
            // 走死亡钩子（PlayerDeathMixin 调的同一个入口）。
            try {
                Method died = VolumeServer.class.getDeclaredMethod("died", ServerPlayer.class);
                died.setAccessible(true);
                died.invoke(null, fixture.wearer);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("调不到死亡钩子", e);
            }
            context.assertTrue(OpenLids.of(fixture.wearer.getUUID()).isEmpty(), "倒下后还记着开着");
            fixture.viewerSession.tick();
            fixture.expectLid(false, "倒下后");
            // 下线：会话关闭时清。
            fixture.open();
            context.assertTrue(!OpenLids.of(fixture.wearer.getUUID()).isEmpty(), "重开没记上");
            fixture.wearerSession.close();
            context.assertTrue(OpenLids.of(fixture.wearer.getUUID()).isEmpty(), "下线后还记着开着");
        }));
    }

    @GameTest(maxTicks = SETTLE_TICKS + 20)
    public void dimensionChangeClosesLid(GameTestHelper context) throws ReflectiveOperationException {
        var fixture = new Fixture(context);
        context.runAfterDelay(SETTLE_TICKS, () -> fixture.run(() -> {
            fixture.open();
            var nether = context.getLevel().getServer().getLevel(Level.NETHER);
            context.assertTrue(nether != null, "测试服没有下界");
            fixture.wearer.teleportTo(nether, 0.5, 128, 0.5, Set.of(), 0, 0, false);
            fixture.wearerSession.tick();
            context.assertTrue(OpenLids.of(fixture.wearer.getUUID()).isEmpty(),
                    "换到 " + fixture.wearer.level().dimension().identifier() + " 后还记着开着");
        }));
    }

    /** 观察者、穿着两只包的主人、两人各自的会话。 */
    private static final class Fixture {
        final GameTestHelper context;
        final ServerPlayer viewer;
        final ServerPlayer wearer;
        final String pouchId;
        final List<EquipmentAppearance> sent = new ArrayList<>();
        final VolumeSession viewerSession;
        final ServerConnection<ServerPlayer> wearerConnection;
        final VolumeSession wearerSession;
        final Method started;
        final Method left;

        Fixture(GameTestHelper context) throws ReflectiveOperationException {
            this.context = context;
            viewer = context.makeMockServerPlayerInLevel();
            wearer = context.makeMockServerPlayerInLevel();
            Vec3 feet = context.absoluteVec(new Vec3(2.5, 1, 2.5));
            viewer.snapTo(feet.x, feet.y, feet.z, 0, 0);
            wearer.snapTo(feet.x + APART_BLOCKS, feet.y, feet.z, 0, 0);
            var registries = wearer.registryAccess();
            var pouch = ContainerItems.create(POUCH);
            pouchId = ContainerItems.identity(pouch);
            var storage = (PlayerStorage) wearer;
            storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder()
                    .addWorn(WornContainer.newBuilder()
                            .setStackNbt(StackCodec.encode(pouch, registries))
                            .setMount(Mount.WAIST_RIGHT_FRONT)
                            .setWaistAngleDegrees(ContainerTree.defaultAngle(Mount.WAIST_RIGHT_FRONT)))
                    .addWorn(WornContainer.newBuilder()
                            .setStackNbt(StackCodec.encode(ContainerItems.create(PACK), registries))
                            .setMount(Mount.TORSO_BACK)
                            .setWaistAngleDegrees(ContainerTree.defaultAngle(Mount.TORSO_BACK)))
                    .build());
            var server = context.getLevel().getServer();
            var service = new TransferService(stack -> VolumeServer.RULES.material(stack).size());
            viewerSession = new VolumeSession(server, TestConnections.recording(viewer, Messages.APPEARANCE, sent),
                    service, VolumeServer.RULES);
            wearerConnection = TestConnections.recording(wearer, "", new ArrayList<EquipmentAppearance>());
            wearerSession = new VolumeSession(server, wearerConnection, service, VolumeServer.RULES);
            Class<?> tracked = Class.forName("dev.kizuna.backpack3d.server.TrackedPlayers");
            started = tracked.getDeclaredMethod("started", UUID.class, UUID.class);
            left = tracked.getDeclaredMethod("left", UUID.class);
            started.setAccessible(true);
            left.setAccessible(true);
        }

        void open() {
            context.assertTrue(wearerSession.lid(LidRequest.newBuilder().setSession(wearerConnection.id())
                    .setContainer(pouchId).setOpen(true).build()), "本人连接的开包请求被当成别人的");
        }

        void close(String id) {
            wearerSession.lid(LidRequest.newBuilder().setSession(wearerConnection.id())
                    .setContainer(id).setOpen(false).build());
        }

        /** 观察者最近收到的这名主人的外观里，腰上那只是否开着；背上那只始终合着。 */
        void expectLid(boolean open, String when) {
            String wanted = wearer.getUUID().toString();
            EquipmentAppearance last = null;
            for (var appearance : sent) {
                if (appearance.getPlayerUuid().equals(wanted) && !appearance.getRemoved()) {
                    last = appearance;
                }
            }
            context.assertTrue(last != null, when + "观察者没收到主人的外观（共 " + sent.size() + " 条）");
            context.assertTrue(last.getModelsCount() == 2, when + "外观里应有两只包，实际 " + last.getModelsCount());
            for (var model : last.getModelsList()) {
                boolean expected = open && model.getItemType().equals(POUCH.toString());
                context.assertTrue(model.getLidOpen() == expected,
                        when + "外观里 " + model.getItemType() + " 的 lid_open 应为 " + expected);
            }
        }

        void run(Runnable body) {
            try {
                // 追踪登记放在同步前一刻：等待期间原版可能按假玩家的区块状态发停止追踪，把先登记的清掉。
                started.invoke(null, viewer.getUUID(), wearer.getUUID());
                body.run();
                context.succeed();
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("写不进测试玩家的追踪登记", e);
            } finally {
                viewerSession.close();
                wearerSession.close();
                try {
                    left.invoke(null, viewer.getUUID());
                    left.invoke(null, wearer.getUUID());
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("清不掉测试玩家的追踪登记", e);
                }
                var players = context.getLevel().getServer().getPlayerList();
                players.remove(viewer);
                players.remove(wearer);
            }
        }
    }
}

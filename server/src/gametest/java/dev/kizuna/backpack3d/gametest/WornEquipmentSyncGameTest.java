package dev.kizuna.backpack3d.gametest;

import dev.kizuna.backpack3d.protocol.Messages;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.EquipmentAppearance;
import dev.kizuna.backpack3d.server.VolumeServer;
import dev.kizuna.backpack3d.server.VolumeSession;
import dev.kizuna.backpack3d.service.TransferService;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * 云审查 C1 轻 3：穿戴外观同步按 UUID 从世界实体表直取被追踪的玩家，不再逐个扫世界里的玩家。
 * 这条用例核对换了查法以后，观察者看得见的玩家照样收到外观。
 * 测试假玩家没有客户端，原版不一定给它们发追踪事件；追踪登记在同步前一刻直接写进 TrackedPlayers，这里只验按 UUID 找人这一步。
 */
public final class WornEquipmentSyncGameTest {
    // 两名测试玩家放进世界后等几刻再同步，让实体表登记完，单位为刻。
    private static final int TRACK_TICKS = 10;
    private static final double APART_BLOCKS = 2;

    @GameTest(maxTicks = TRACK_TICKS + 20)
    public void trackedPlayerAppearanceReachesTheViewer(GameTestHelper context) throws ReflectiveOperationException {
        ServerPlayer viewer = context.makeMockServerPlayerInLevel();
        ServerPlayer wearer = context.makeMockServerPlayerInLevel();
        Vec3 feet = context.absoluteVec(new Vec3(2.5, 1, 2.5));
        viewer.snapTo(feet.x, feet.y, feet.z, 0, 0);
        wearer.snapTo(feet.x + APART_BLOCKS, feet.y, feet.z, 0, 0);
        List<EquipmentAppearance> sent = new ArrayList<>();
        var server = context.getLevel().getServer();
        Class<?> tracked = Class.forName("dev.kizuna.backpack3d.server.TrackedPlayers");
        Method started = tracked.getDeclaredMethod("started", UUID.class, UUID.class);
        Method left = tracked.getDeclaredMethod("left", UUID.class);
        started.setAccessible(true);
        left.setAccessible(true);
        VolumeSession session = new VolumeSession(server, TestConnections.recording(viewer, Messages.APPEARANCE, sent),
                new TransferService(stack -> VolumeServer.RULES.material(stack).size()), VolumeServer.RULES);
        context.runAfterDelay(TRACK_TICKS, () -> {
            try {
                // 追踪登记放在同步前一刻：等待期间原版可能按假玩家的区块状态发停止追踪，把先登记的清掉。
                started.invoke(null, viewer.getUUID(), wearer.getUUID());
                Method seenBy = tracked.getDeclaredMethod("seenBy", UUID.class);
                seenBy.setAccessible(true);
                int seen = ((java.util.Set<?>) seenBy.invoke(null, viewer.getUUID())).size();
                session.tick();
                String wanted = wearer.getUUID().toString();
                context.assertTrue(sent.stream().anyMatch(appearance -> appearance.getPlayerUuid().equals(wanted)
                                && !appearance.getRemoved() && appearance.getEntityId() == wearer.getId()),
                        "观察者没收到看得见的玩家的外观；实际发出 " + sent.size() + " 条，实体表"
                                + (context.getLevel().getEntity(wearer.getUUID()) == null ? "查不到" : "查得到")
                                + "穿戴者，追踪登记 " + seen + " 人，观察者"
                                + (viewer.level() == context.getLevel() ? "在" : "不在") + "测试世界");
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("写不进测试玩家的追踪登记", e);
            } finally {
                session.close();
                forget(left, viewer.getUUID());
                forget(left, wearer.getUUID());
                server.getPlayerList().remove(viewer);
                server.getPlayerList().remove(wearer);
            }
            context.succeed();
        });
    }

    private static void forget(Method left, UUID player) {
        try {
            left.invoke(null, player);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("清不掉测试玩家的追踪登记", e);
        }
    }
}

package dev.kizuna.backpack3d.server;

import dev.kizuna.backpack3d.api.NpcEquipment;
import dev.kizuna.backpack3d.protocol.Messages;
import dev.kizuna.backpack3d.service.TransferService;
import dev.kizuna.inventoryui.server.ServerModuleRegistry;
import dev.kizuna.inventoryui.server.fabric.FabricServerModule;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.PackType;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Framework 独占通道，业务只管理每连接即时事务与物品规则。 */
public final class VolumeServer implements ModInitializer, FabricServerModule {
    public static final HandlingRules RULES = new HandlingRules();
    private static final Set<VolumeSession> SESSIONS = new HashSet<>();

    @Override
    public void onInitialize() {
        PlayerContainerLimits.register();
        HeldRedirect.register();
        AccessoryDraws.register();
        QuickBarCommand.register();
        GroundInventory.register();
        TrackedPlayers.register();
        NpcEquipment.register();
        ResourceLoader.get(PackType.SERVER_DATA)
                .registerReloadListener(Identifier.fromNamespaceAndPath("bs3d", "handling_rules"), RULES);
        ResourceLoader.get(PackType.SERVER_DATA)
                .registerReloadListener(Identifier.fromNamespaceAndPath("bs3d", "sling_rules"), new SlingRuleLoader());
        ServerTickEvents.END_SERVER_TICK.register(
                server -> {
                    // 挂件栏的活栈每 tick 末写回一次，掉耐久、吃掉一个都能及时同步给客户端。
                    server.getPlayerList().getPlayers().forEach(HeldRedirect::flush);
                    server.getPlayerList().getPlayers().forEach(HeldRedirect::checkGrip);
                    server.getPlayerList().getPlayers().forEach(AccessoryDraws::tick);
                    server.getPlayerList().getPlayers().forEach(AccessoryUses::tick);
                    // 关闭回调可能移除会话，遍历快照避免同 tick 的回收影响其他玩家。
                    for (var session : List.copyOf(SESSIONS)) {
                        if (session.server() == server) {
                            session.tick();
                        }
                    }
                });
    }

    @Override
    public void register(
            MinecraftServer server, ServerModuleRegistry<ServerPlayer> registry) {
        var service = new TransferService(stack -> RULES.material(stack).size());
        registry.register(
                Messages.MODULE,
                Messages.capabilities(),
                connection -> {
                    // 工厂此时尚未完成握手，构造阶段不读取玩家或发送状态。
                    var session = new VolumeSession(server, connection, service, RULES);
                    SESSIONS.add(session);
                    return session;
                });
    }

    static void forget(VolumeSession session) {
        SESSIONS.remove(session);
    }

    public static VolumeSession session(ServerPlayer player) {
        // 原版右键也必须通过已协商的业务连接打开，缺少客户端模块时明确报错。
        var session = findSession(player);
        if (session == null) {
            throw new IllegalArgumentException("请等待背包模块连接就绪");
        }
        return session;
    }

    static void died(ServerPlayer player) {
        // 没走握手的玩家（别的模组放进来的）也可能留着开盖记录，不经会话直接清。
        OpenLids.clear(player.getUUID());
        var session = findSession(player);
        if (session != null) {
            session.died();
        }
    }

    static VolumeSession findSession(ServerPlayer player) {
        // 附属可以在 BS3D 握手前读取个人库存，但不能提前取得地面容器访问权。
        return SESSIONS.stream()
                .filter(session -> session.belongsTo(player))
                .findFirst()
                .orElse(null);
    }
}

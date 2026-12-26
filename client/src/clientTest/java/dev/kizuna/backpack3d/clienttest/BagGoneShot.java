package dev.kizuna.backpack3d.clienttest;

import dev.kizuna.backpack3d.client.VolumeModule;
import dev.kizuna.backpack3d.client.VolumeScreen;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.GroundInventory;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.TransferService;
import dev.kizuna.inventoryui.client.ClientModule;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 三维背包页开着时，画着的包从清单里消失，页面要照常画下去：先是放在地上的包（人被带到够不着的地方），再是身上的包。
 * 鼠标一直停在人物上，手里没有拖东西。
 */
public final class BagGoneShot implements FabricClientGameTest {
    private static final String BAG = "xing_jun_bei_nang";
    private static final int SETTLE_TICKS = 20;
    /** 地上的包 5 格内够得着，挪开这么远就从页面里消失。 */
    private static final int AWAY_BLOCKS = 12;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"gone".equals(System.getProperty("bs3d.clienttest"))) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var host = world.getServer();
            host.runCommand("time set noon");
            host.runCommand("gamemode survival @a");
            context.waitFor(client -> module().ready());
            Vec3 stand = host.computeOnServer(BagGoneShot::platform);
            teleport(host, stand);
            context.waitTicks(SETTLE_TICKS);

            host.runOnServer(server -> placeInFront(server, stand));
            open(context);
            gone(context, "地上的包", "ground", () -> teleport(host, stand.add(AWAY_BLOCKS, 0, 0)));

            host.runOnServer(server -> wear(server, true));
            open(context);
            gone(context, "身上的包", "worn", () -> host.runOnServer(server -> wear(server, false)));
        }
        System.out.println("BS3D_BAG_GONE_OK");
    }

    /** 等包画出来，让它消失，再画一阵；页面必须还开着。 */
    private static void gone(ClientGameTestContext context, String name, String shot, Runnable leave) {
        context.waitFor(client -> !shown().isEmpty());
        String id = context.computeOnClient(client -> shown());
        context.waitTicks(SETTLE_TICKS);
        if (context.computeOnClient(client -> ((VolumeScreen) client.gui.screen()).bagBounds(id)) == null) {
            throw new AssertionError(name + "没有画在页面里");
        }
        context.takeScreenshot("gone-" + shot + "-before");
        System.out.println("BS3D_BAG_GONE " + name + "：画出来了，现在让它消失");
        leave.run();
        context.waitFor(client -> shown().isEmpty());
        context.waitTicks(SETTLE_TICKS);
        if (!context.computeOnClient(client -> client.gui.screen() instanceof VolumeScreen)) {
            throw new AssertionError(name + "消失后页面被关掉了");
        }
        context.takeScreenshot("gone-" + shot + "-after");
        System.out.println("BS3D_BAG_GONE " + name + "：消失后页面照常");
        context.runOnClient(client -> ((VolumeScreen) client.gui.screen()).onClose());
        context.waitFor(client -> client.gui.screen() == null);
    }

    private static void open(ClientGameTestContext context) {
        context.runOnClient(client -> module().open());
        context.waitFor(client -> client.gui.screen() instanceof VolumeScreen);
        // 人物中轴横向 18%，躯干大约在 45% 高；setCursorPos 用窗口像素。
        double[] at = context.computeOnClient(client -> new double[] {
                client.getWindow().getScreenWidth() * 0.18, client.getWindow().getScreenHeight() * 0.45});
        context.getInput().setCursorPos(at[0], at[1]);
    }

    /** 高处铺一条石台，两头都站得住、中间没有遮挡；返回站立点。 */
    private static Vec3 platform(MinecraftServer server) {
        var level = server.overworld();
        BlockPos origin = new BlockPos(0, 200, 0);
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-2, 0, -2), origin.offset(AWAY_BLOCKS + 2, 0, 3))) {
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        }
        return Vec3.atBottomCenterOf(origin.above());
    }

    private static void teleport(TestServerContext host, Vec3 feet) {
        host.runCommand(String.format(Locale.ROOT, "tp @a %.3f %.3f %.3f 0 30", feet.x, feet.y, feet.z));
    }

    /** 走玩家潜行右键放包的同一个入口，放在面前两格。 */
    private static void placeInFront(MinecraftServer server, Vec3 stand) {
        var player = server.getPlayerList().getPlayers().getFirst();
        player.setItemInHand(InteractionHand.MAIN_HAND, bag());
        BlockPos floor = BlockPos.containing(stand).offset(0, -1, 2);
        player.setShiftKeyDown(true);
        var result = GroundInventory.get(server).place(new UseOnContext(player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false)));
        player.setShiftKeyDown(false);
        if (!result.consumesAction()) {
            throw new AssertionError("包没有放到地上");
        }
    }

    private static void wear(MinecraftServer server, boolean on) {
        var player = server.getPlayerList().getPlayers().getFirst();
        var storage = (PlayerStorage) player;
        var next = storage.bs3d$getInventory().toBuilder()
                .setFormatVersion(TransferService.SAVE_VERSION)
                .setRevision(storage.bs3d$getInventory().getRevision() + 1)
                .clearWorn();
        if (on) {
            next.addWorn(WornContainer.newBuilder()
                    .setStackNbt(StackCodec.encode(bag(), server.registryAccess()))
                    .setMount(Mount.TORSO_BACK));
        }
        storage.bs3d$setInventory(next.build());
    }

    private static ItemStack bag() {
        return ContainerItems.create(Identifier.fromNamespaceAndPath("bs3d", BAG));
    }

    /** 页面里画着的第一只包（身上的或地上的），没有就是空串。 */
    private static String shown() {
        return module().state().getContainersList().stream()
                .filter(container -> container.getWorn() || container.getGrounded())
                .map(container -> container.getId())
                .findFirst()
                .orElse("");
    }

    private static VolumeModule module() {
        return FabricLoader.getInstance().getEntrypoints("kizuna_inventory_ui", ClientModule.class).stream()
                .filter(value -> value instanceof VolumeModule)
                .map(VolumeModule.class::cast)
                .findFirst()
                .orElseThrow();
    }
}

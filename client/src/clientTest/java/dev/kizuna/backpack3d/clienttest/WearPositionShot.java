package dev.kizuna.backpack3d.clienttest;

import dev.kizuna.backpack3d.client.VolumeModule;
import dev.kizuna.backpack3d.client.VolumeScreen;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Phase;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.TransferService;
import dev.kizuna.inventoryui.client.ClientModule;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * 照玩家的做法在三维页里把包从手上拖到人物身上：行军背囊、网兜、布胸兜两两先后穿，人物正面朝外和背面朝外各拖一遍。
 * 每次记下服务端的答复和状态行，被拒的拍一张；最后在物品栏里拍提示框，再拍一张背包图鉴。
 */
public final class WearPositionShot implements FabricClientGameTest {
    private static final String PACK = "xing_jun_bei_nang";
    private static final String SLING = "wang_dou";
    private static final String CHEST = "xiong_dou";
    private static final int HAND = 0;
    private static final int SETTLE_TICKS = 20;
    private static final int SCAN_STEP = 3;
    /** 右键拖这么多像素正好转半圈（每像素 0.7°）。 */
    private static final double HALF_TURN_PIXELS = 180 / 0.7;

    private record Case(String first, String second, boolean fits) {
    }

    private static final List<Case> CASES = List.of(
            new Case(PACK, SLING, true), new Case(SLING, PACK, true),
            new Case(PACK, CHEST, true), new Case(CHEST, PACK, true),
            new Case(CHEST, SLING, false), new Case(SLING, CHEST, false));

    /** 每次的结果，结尾连着再打一遍，只留日志末尾时也看得全。 */
    private static final List<String> LINES = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"wear".equals(System.getProperty("bs3d.clienttest"))) {
            return;
        }
        var wrong = new ArrayList<String>();
        LINES.clear();
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var host = world.getServer();
            host.runCommand("time set noon");
            host.runCommand("gamemode survival @a");
            context.waitFor(client -> module().ready());
            context.runOnClient(client -> client.player.getInventory().setSelectedSlot(HAND));
            for (boolean turned : new boolean[] {false, true}) {
                for (Case pair : CASES) {
                    run(context, host, pair, turned, wrong);
                }
            }
            tooltips(context, host);
            host.runCommand("dialog show @a bs3d:bag_guide");
            context.waitFor(client -> client.gui.screen() != null);
            context.waitTicks(SETTLE_TICKS);
            context.takeScreenshot("wear-guide");
            context.runOnClient(client -> client.gui.setScreen(null));
        }
        System.out.println("BS3D_WEAR 汇总\n" + String.join("\n", LINES));
        if (!wrong.isEmpty()) {
            throw new AssertionError("和规则不符：" + String.join("；", wrong));
        }
        System.out.println("BS3D_WEAR_POSITION_OK");
    }

    private static void run(ClientGameTestContext context, TestServerContext host, Case pair, boolean turned,
            List<String> wrong) {
        host.runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            var storage = (PlayerStorage) player;
            storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder()
                    .setFormatVersion(TransferService.SAVE_VERSION)
                    .setRevision(storage.bs3d$getInventory().getRevision() + 1).clearWorn().build());
            player.getInventory().clearContent();
        });
        context.runOnClient(client -> module().open());
        context.waitFor(client -> client.gui.screen() instanceof VolumeScreen && worn().isEmpty());
        context.waitTicks(SETTLE_TICKS);
        if (turned) {
            context.runOnClient(client -> {
                var screen = (VolumeScreen) client.gui.screen();
                screen.mouseClicked(mouse(20, 60, GLFW.GLFW_MOUSE_BUTTON_RIGHT), false);
                screen.mouseDragged(mouse(20 + HALF_TURN_PIXELS, 60, GLFW.GLFW_MOUSE_BUTTON_RIGHT), HALF_TURN_PIXELS, 0);
                screen.mouseReleased(mouse(20 + HALF_TURN_PIXELS, 60, GLFW.GLFW_MOUSE_BUTTON_RIGHT));
            });
            context.waitTicks(SETTLE_TICKS);
        }
        String side = turned ? "背面" : "正面";
        drag(context, host, pair.first());
        Phase phase = drag(context, host, pair.second());
        String status = context.computeOnClient(client -> module().status());
        String worn = context.computeOnClient(client -> worn());
        report(side + " 先" + pair.first() + " 后" + pair.second() + " -> " + phase
                + " 身上=" + worn + " 状态行=" + status);
        context.takeScreenshot("wear-" + (turned ? "back" : "front") + "-" + pair.first() + "-" + pair.second());
        if ((phase == Phase.COMPLETED) != pair.fits()) {
            wrong.add(side + " 先" + pair.first() + " 后" + pair.second() + " " + phase + " " + status);
        }
        context.runOnClient(client -> ((VolumeScreen) client.gui.screen()).onClose());
        context.waitFor(client -> client.gui.screen() == null);
    }

    /** 主手换成这件包，在人物手上按下、拖到躯干上松开，等服务端答复。 */
    private static Phase drag(ClientGameTestContext context, TestServerContext host, String id) {
        host.runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            player.getInventory().setItem(HAND, bag(id));
            player.inventoryMenu.broadcastChanges();
        });
        String preview = VolumeModule.playerSlotPreviewId(HAND);
        var item = bag(id).getItem();
        context.waitFor(client -> module().stack(preview).is(item) && !module().busy());
        context.waitTicks(SETTLE_TICKS);
        String before = context.computeOnClient(client -> module().state().getTransfer().getOperation());
        context.runOnClient(client -> {
            var screen = (VolumeScreen) client.gui.screen();
            int[] from = hand(screen);
            int[] to = torso(client, screen, preview);
            screen.mouseClicked(mouse(from[0], from[1], GLFW.GLFW_MOUSE_BUTTON_LEFT), false);
            screen.mouseDragged(mouse(to[0], to[1], GLFW.GLFW_MOUSE_BUTTON_LEFT), to[0] - from[0], to[1] - from[1]);
            screen.mouseReleased(mouse(to[0], to[1], GLFW.GLFW_MOUSE_BUTTON_LEFT));
        });
        context.waitFor(client -> !module().busy()
                && !module().state().getTransfer().getOperation().equals(before));
        context.waitTicks(SETTLE_TICKS);
        return context.computeOnClient(client -> module().state().getTransfer().getPhase());
    }

    private static int[] hand(VolumeScreen screen) {
        float[] bounds = screen.playerSlotBounds(HAND);
        for (int y = (int) Math.ceil(bounds[1]); y < bounds[3]; y++) {
            for (int x = (int) Math.ceil(bounds[0]); x < bounds[2]; x++) {
                if (screen.playerSlotAt(x, y) == HAND) {
                    return new int[] {x, y};
                }
            }
        }
        throw new AssertionError("人物手上那一格看不见");
    }

    /**
     * 能把这件包穿上的落点的正中间。只认一侧的包（背负件、胸挂）在另一侧朝外时没有精确落点，
     * 改放在人物身上任意一点的正中间，界面会按它登记的位置穿。
     */
    private static int[] torso(Minecraft client, VolumeScreen screen, String preview) {
        int width = client.getWindow().getGuiScaledWidth() / 3;
        int height = client.getWindow().getGuiScaledHeight();
        long sumX = 0;
        long sumY = 0;
        int count = 0;
        for (int y = 0; y < height; y += SCAN_STEP) {
            for (int x = 0; x < width; x += SCAN_STEP) {
                if (screen.containerPlacementAt(x, y, preview) != null) {
                    sumX += x;
                    sumY += y;
                    count++;
                }
            }
        }
        if (count > 0) {
            return new int[] {(int) (sumX / count), (int) (sumY / count)};
        }
        // 人物中轴和 VolumeScreen 的取景一致：横向 18%，脚底在 77% 高，躯干大约在 45%。
        return new int[] {(int) (client.getWindow().getGuiScaledWidth() * 0.18), (int) (height * 0.45)};
    }

    /** 物品栏里把鼠标放到三件包上，各拍一张提示框。 */
    private static void tooltips(ClientGameTestContext context, TestServerContext host) {
        for (String id : List.of(SLING, CHEST, PACK)) {
            var item = bag(id).getItem();
            host.runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                player.getInventory().clearContent();
                player.getInventory().setItem(HAND, bag(id));
                player.inventoryMenu.broadcastChanges();
            });
            context.waitFor(client -> client.player.getInventory().getItem(HAND).is(item));
            context.runOnClient(client -> client.gui.setScreen(new InventoryScreen(client.player)));
            context.waitTicks(SETTLE_TICKS);
            // 物品栏面板 176×166 居中，快捷栏第一格中心在面板内 (16, 150)；鼠标用窗口像素。
            double[] at = context.computeOnClient(client -> {
                var window = client.getWindow();
                double scale = window.getGuiScale();
                return new double[] {((window.getGuiScaledWidth() - 176) / 2 + 16) * scale,
                        ((window.getGuiScaledHeight() - 166) / 2 + 150) * scale};
            });
            context.getInput().setCursorPos(at[0], at[1]);
            context.waitTicks(SETTLE_TICKS);
            context.takeScreenshot("wear-tooltip-" + id);
            List<String> lines = context.computeOnClient(client -> net.minecraft.client.gui.screens.Screen
                    .getTooltipFromItem(client, client.player.getInventory().getItem(HAND)).stream()
                    .map(net.minecraft.network.chat.Component::getString).toList());
            report("提示框 " + id + " " + lines);
            context.runOnClient(client -> client.gui.setScreen(null));
            context.waitFor(client -> client.gui.screen() == null);
        }
    }

    private static void report(String line) {
        LINES.add(line);
        System.out.println("BS3D_WEAR " + line);
    }

    private static ItemStack bag(String id) {
        return ContainerItems.create(Identifier.fromNamespaceAndPath("bs3d", id));
    }

    private static String worn() {
        return module().state().getContainersList().stream()
                .filter(container -> container.getWorn())
                .map(container -> container.getTitle() + "@" + container.getMount())
                .collect(Collectors.joining(","));
    }

    private static MouseButtonEvent mouse(double x, double y, int button) {
        return new MouseButtonEvent(x, y, new MouseButtonInfo(button, 0));
    }

    private static VolumeModule module() {
        return FabricLoader.getInstance().getEntrypoints("kizuna_inventory_ui", ClientModule.class).stream()
                .filter(value -> value instanceof VolumeModule)
                .map(VolumeModule.class::cast)
                .findFirst()
                .orElseThrow();
    }
}

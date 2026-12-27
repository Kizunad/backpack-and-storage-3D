package dev.kizuna.backpack3d.clienttest;

import dev.kizuna.backpack3d.client.VolumeModule;
import dev.kizuna.backpack3d.client.VolumeScreen;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.ContainerTree;
import dev.kizuna.inventoryui.client.ClientModule;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

/**
 * 同种物品合并的实拍：三维页里把手上的苹果往包里拖四次。第一次落在空格上，后面三次都落在那组苹果上，
 * 20、40、60、64，最后剩 6 个留在手上；从头到尾包里只有一组。画面存成 {@code merge-<序号>.png}，拼成一段录像。
 */
public final class StackMergeShot implements FabricClientGameTest {
    private static final String BAG = "za_pi_xing_nang";
    private static final int HAND = 0;
    private static final int SETTLE_TICKS = 10;
    /** 从手上拖到落点分几步走，每步拍一张。 */
    private static final int DRAG_STEPS = 12;
    private static final int HOLD_FRAMES = 6;
    private int frame;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"merge".equals(System.getProperty("bs3d.clienttest"))) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var host = world.getServer();
            host.runCommand("time set noon");
            host.runCommand("weather clear");
            host.runCommand("gamemode survival @a");
            context.waitFor(client -> module().ready());
            context.runOnClient(client -> client.player.getInventory().setSelectedSlot(HAND));
            host.runOnServer(server -> wear(server.getPlayerList().getPlayers().getFirst()));
            context.waitFor(client -> !bagId().isEmpty());
            context.runOnClient(client -> module().open());
            context.waitFor(client -> client.gui.screen() instanceof VolumeScreen);
            context.waitTicks(SETTLE_TICKS);
            context.runOnClient(client -> screen(client).openContainer(bagId()));
            // 开盖动画放完、内景画出来以后才有格子可落。
            context.waitFor(client -> {
                var window = screen(client).window(bagId());
                return window != null && emptyCell(screen(client)) != null;
            });
            context.waitTicks(SETTLE_TICKS);

            int[] given = {20, 20, 20, 10};
            int[] stored = {20, 40, 60, 64};
            for (int round = 0; round < given.length; round++) {
                hand(context, host, given[round]);
                drag(context);
                int expected = stored[round];
                int left = round == given.length - 1 ? 6 : 0;
                context.waitFor(client -> client.player.getInventory().getItem(HAND).getCount() == left);
                List<Integer> counts = context.computeOnClient(client -> module().state().getItemsList().stream()
                        .filter(item -> item.getContainer().equals(bagId()))
                        .map(item -> module().stack(item.getId()).getCount()).toList());
                System.out.println("BS3D_MERGE 第 " + (round + 1) + " 次：包里 " + counts + "，手上 " + left);
                if (!counts.equals(List.of(expected))) {
                    throw new AssertionError("第 " + (round + 1) + " 次放完包里是 " + counts + "，应当只有一组 " + expected);
                }
                hold(context);
            }
        }
        System.out.println("BS3D_STACK_MERGE_OK frames=" + frame);
    }

    private void drag(ClientGameTestContext context) {
        String before = context.computeOnClient(client -> module().state().getTransfer().getOperation());
        int[] from = context.computeOnClient(client -> handPoint(screen(client)));
        int[] to = context.computeOnClient(client -> {
            int[] apples = applePoint(screen(client));
            return apples == null ? emptyCell(screen(client)) : apples;
        });
        point(context, from[0], from[1]);
        hold(context);
        // 人物待机时手臂会晃，按下的同一刻重新取点，不用停留之前的旧点。
        String pressed = context.computeOnClient(client -> {
            int[] now = handPoint(screen(client));
            from[0] = now[0];
            from[1] = now[1];
            screen(client).mouseClicked(mouse(from[0], from[1]), false);
            return screen(client).selectedItem();
        });
        if (pressed.isEmpty()) {
            throw new AssertionError("按下没有抓到手上的苹果：" + from[0] + "，" + from[1]);
        }
        double lastX = from[0];
        double lastY = from[1];
        for (int step = 1; step <= DRAG_STEPS; step++) {
            double x = from[0] + (to[0] - from[0]) * (double) step / DRAG_STEPS;
            double y = from[1] + (to[1] - from[1]) * (double) step / DRAG_STEPS;
            double dx = x - lastX;
            double dy = y - lastY;
            point(context, x, y);
            context.runOnClient(client -> screen(client).mouseDragged(mouse(x, y), dx, dy));
            shot(context);
            lastX = x;
            lastY = y;
        }
        hold(context);
        String state = context.computeOnClient(client -> "选中 " + screen(client).selectedItem()
                + "，落点物品 " + screen(client).itemAt(bagId(), to[0], to[1])
                + "，落点格 " + screen(client).cellAt(bagId(), to[0], to[1])
                + "，有焦点 " + client.isWindowActive());
        System.out.println("BS3D_MERGE 松手前：" + state.replace('\n', ' '));
        context.runOnClient(client -> screen(client).mouseReleased(mouse(to[0], to[1])));
        boolean sent = context.computeOnClient(client ->
                module().busy() || !module().state().getTransfer().getOperation().equals(before));
        if (!sent) {
            throw new AssertionError("松手没有发出存入：" + state.replace('\n', ' '));
        }
        context.waitFor(client -> !module().busy() && !module().state().getTransfer().getOperation().equals(before));
    }

    private static void point(ClientGameTestContext context, double x, double y) {
        // 鼠标用窗口像素，悬停预览读的是真实光标位置。
        double scale = context.computeOnClient(client -> (double) client.getWindow().getGuiScale());
        context.getInput().setCursorPos(x * scale, y * scale);
        context.waitTick();
    }

    private void hold(ClientGameTestContext context) {
        for (int count = 0; count < HOLD_FRAMES; count++) {
            shot(context);
        }
    }

    private void shot(ClientGameTestContext context) {
        context.takeScreenshot("merge-%04d".formatted(frame++));
    }

    private static void hand(ClientGameTestContext context, TestServerContext host, int count) {
        host.runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            player.getInventory().setItem(HAND, new ItemStack(Items.APPLE, count));
            player.inventoryMenu.broadcastChanges();
        });
        context.waitFor(client -> {
            var slot = module().playerSlot(HAND);
            return slot != null && !slot.getStackNbt().isEmpty() && StackCodec.decode(slot.getStackNbt(),
                    client.getConnection().registryAccess()).getCount() == count && !module().busy();
        });
        context.waitTicks(SETTLE_TICKS);
    }

    private static int[] handPoint(VolumeScreen screen) {
        float[] bounds = screen.playerSlotBounds(HAND);
        int[] point = middle((int) Math.ceil(bounds[0]), (int) Math.ceil(bounds[1]), bounds[2], bounds[3], 1,
                (x, y) -> screen.playerSlotAt(x, y) == HAND);
        if (point == null) {
            throw new AssertionError("人物手上那一格看不见");
        }
        return point;
    }

    /** 包里那组苹果画在屏幕上的正中间；还没有苹果时为 null。 */
    private static int[] applePoint(VolumeScreen screen) {
        return inWindow(screen, (x, y) -> !screen.itemAt(bagId(), x, y).isEmpty());
    }

    /** 内景里能落东西的格子区域的正中间；内景还没画出来时为 null。 */
    private static int[] emptyCell(VolumeScreen screen) {
        return inWindow(screen, (x, y) -> screen.itemAt(bagId(), x, y).isEmpty() && screen.cellAt(bagId(), x, y) != null);
    }

    private interface Hit {
        boolean at(int x, int y);
    }

    private static int[] inWindow(VolumeScreen screen, Hit hit) {
        var window = screen.window(bagId()).bounds();
        try {
            return middle((int) window.x(), (int) window.y(),
                    window.x() + window.width(), window.y() + window.height(), 2, hit);
        } catch (NullPointerException notDrawnYet) {
            return null;
        }
    }

    /** 离命中区正中最近的命中点；命中区中间有空洞时也不会落空。没有命中时为 null。 */
    private static int[] middle(int left, int top, double right, double bottom, int step, Hit hit) {
        List<int[]> hits = new ArrayList<>();
        for (int y = top; y < bottom; y += step) {
            for (int x = left; x < right; x += step) {
                if (hit.at(x, y)) {
                    hits.add(new int[] {x, y});
                }
            }
        }
        double centerX = hits.stream().mapToInt(point -> point[0]).average().orElse(0);
        double centerY = hits.stream().mapToInt(point -> point[1]).average().orElse(0);
        return hits.stream()
                .min(Comparator.comparingDouble(point -> Math.hypot(point[0] - centerX, point[1] - centerY)))
                .orElse(null);
    }

    private static void wear(net.minecraft.server.level.ServerPlayer player) {
        // 穿戴是前置状态，直接写存档；存取走正式请求。
        var storage = (PlayerStorage) player;
        storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder()
                .setRevision(storage.bs3d$getInventory().getRevision() + 1)
                .clearWorn()
                .addWorn(WornContainer.newBuilder()
                        .setStackNbt(StackCodec.encode(
                                ContainerItems.create(Identifier.fromNamespaceAndPath("bs3d", BAG)), player.registryAccess()))
                        .setMount(Mount.TORSO_BACK)
                        .setWaistAngleDegrees(ContainerTree.defaultAngle(Mount.TORSO_BACK)))
                .build());
    }

    private static String bagId() {
        return module().state().getContainersList().stream()
                .filter(container -> container.getWorn() && container.getItemType().equals("bs3d:" + BAG))
                .map(container -> container.getId())
                .findFirst().orElse("");
    }

    private static VolumeScreen screen(Minecraft client) {
        return (VolumeScreen) client.gui.screen();
    }

    private static MouseButtonEvent mouse(double x, double y) {
        return new MouseButtonEvent(x, y, new MouseButtonInfo(GLFW.GLFW_MOUSE_BUTTON_LEFT, 0));
    }

    private static VolumeModule module() {
        return FabricLoader.getInstance().getEntrypoints("kizuna_inventory_ui", ClientModule.class).stream()
                .filter(value -> value instanceof VolumeModule)
                .map(VolumeModule.class::cast)
                .findFirst()
                .orElseThrow();
    }
}

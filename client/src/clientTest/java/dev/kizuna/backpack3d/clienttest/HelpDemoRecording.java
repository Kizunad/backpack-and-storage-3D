package dev.kizuna.backpack3d.clienttest;

import dev.kizuna.backpack3d.client.ControlsDemos;
import dev.kizuna.backpack3d.client.ControlsHelp;
import dev.kizuna.backpack3d.client.InteriorRenderer.Rect;
import dev.kizuna.backpack3d.client.VolumeModule;
import dev.kizuna.backpack3d.client.VolumeScreen;
import dev.kizuna.inventoryui.client.ClientModule;
import dev.kizuna.inventoryui.client.scene.SceneLibrary;
import dev.kizuna.inventoryui.client.scene.ScenePane;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import org.lwjgl.glfw.GLFW;

/**
 * 帮助面板里的立体示范：进单机世界打开 3D 背包，点右上角的 i，正文一屏放不下就滚到底再拍一张，
 * 再把面板顶上的示范按钮挨个点一遍。
 * 每一段从头放到尾，隔几刻截一张图（{@code help-<序号>-<名字>.png}），核对画面里有方块或者人、
 * 出现过按键提示、步数和数据里写的一样；再点一下同一个按钮回到文字。最后按 ESC 只关帮助，背包还开着。
 */
public final class HelpDemoRecording implements FabricClientGameTest {
    /** 同一测试模组里有几段录像，各自的运行任务用这个属性选一段；这一段叫 {@link #SCENE}。 */
    private static final String SELECT = "bs3d.clienttest";
    private static final String SCENE = "help";
    private static final int SETTLE_TICKS = 20;
    private static final int FILM_INTERVAL_TICKS = 5;
    /** 一段示范最多拍这么多张；放不完就算失败。 */
    private static final int MAX_FRAMES = 120;
    /** 帮助正文最多滚这么多格滚轮；还没到底就算失败。 */
    private static final int MAX_SCROLL_NOTCHES = 60;
    // 帮助按钮画在右上角，离右边和上边各 22 个 GUI 像素是它的圆心。
    private static final int HELP_BUTTON_INSET = 22;
    private int frame;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!SCENE.equals(System.getProperty(SELECT))) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            context.waitFor(client -> module().ready());
            context.runOnClient(client -> module().open());
            context.waitFor(client -> client.gui.screen() instanceof VolumeScreen);
            context.waitTicks(SETTLE_TICKS);

            context.runOnClient(client -> {
                VolumeScreen screen = screen(client);
                click(screen, screen.width - HELP_BUTTON_INSET, HELP_BUTTON_INSET);
            });
            context.waitTicks(SETTLE_TICKS);
            require(context.computeOnClient(client -> help(client).visible()), "点 i 没有展开帮助");
            shot(context, "text");
            readToEnd(context);

            for (String name : ControlsDemos.NAMES) {
                play(context, name);
            }

            context.runOnClient(client -> screen(client).keyPressed(new KeyEvent(GLFW.GLFW_KEY_ESCAPE, 0, 0)));
            context.waitTicks(SETTLE_TICKS);
            require(context.computeOnClient(client -> client.gui.screen() instanceof VolumeScreen
                    && !help(client).visible()), "ESC 应该只关帮助，背包界面留着");
        }
        System.out.println("BS3D_HELP_DEMOS_OK frames=" + frame);
    }

    private void readToEnd(ClientGameTestContext context) {
        // 窗口矮时正文一屏放不下：滚轮得能滚到底，滚到底再拍一张，最后一行和滚动条都在图上。
        if (!context.computeOnClient(client -> help(client).scrollable())) {
            return;
        }
        context.runOnClient(client -> {
            VolumeScreen screen = screen(client);
            for (int notch = 0; notch < MAX_SCROLL_NOTCHES && !screen.help().scrolledToEnd(); notch++) {
                screen.mouseScrolled(screen.width - HELP_BUTTON_INSET, screen.height / 2.0, 0, -1);
            }
        });
        context.waitTicks(2);
        require(context.computeOnClient(client -> help(client).scrolledToEnd()), "帮助正文滚不到底");
        shot(context, "text");
    }

    private void play(ClientGameTestContext context, String name) {
        // 点这一段的按钮，跟着示范自己的进度拍到放完。
        int expectedSteps = context.computeOnClient(client -> SceneLibrary.find(ControlsDemos.scene(name))
                .orElseThrow(() -> new AssertionError("读不到示范数据 " + name)).steps().size());
        context.runOnClient(client -> clickChip(client, name));
        context.waitTicks(2);
        require(context.computeOnClient(client -> help(client).playing().equals(name)), "点了按钮没有放 " + name);
        boolean prompted = false;
        boolean drawn = false;
        boolean named = false;
        boolean finished = false;
        for (int taken = 0; taken < MAX_FRAMES && !finished; taken++) {
            context.waitTicks(FILM_INTERVAL_TICKS);
            shot(context, name);
            prompted |= context.computeOnClient(client -> pane(client).view().lastFrame()
                    .map(shown -> !shown.prompts().isEmpty()).orElse(false));
            drawn |= context.computeOnClient(client -> pane(client).view().lastShot()
                    .map(shown -> shown.mesh().blockCount() > 0 || !shown.actors().isEmpty()).orElse(false));
            named |= context.computeOnClient(client -> pane(client).view().lastShot()
                    .map(shown -> shown.actors().stream().anyMatch(actor -> actor.state().nameTag != null))
                    .orElse(false));
            finished = context.computeOnClient(client -> pane(client).view().timeline().finished());
        }
        require(finished, name + " 没有放完");
        require(drawn, name + " 的画面里没有方块也没有人");
        require(prompted, name + " 里没出现过按键提示");
        // 玩家就站在示范小人的坐标附近，原版会给它画名牌；示范里不该有。
        require(!named, name + " 里的人头上带着名牌");
        int steps = context.computeOnClient(client -> pane(client).view().timeline().stepCount());
        require(steps == expectedSteps, name + " 应有 " + expectedSteps + " 步，实际 " + steps);

        context.runOnClient(client -> clickChip(client, name));
        context.waitTicks(2);
        require(context.computeOnClient(client -> help(client).playing().isEmpty() && help(client).visible()),
                "再点一下 " + name + " 的按钮应该回到文字");
    }

    private static void clickChip(Minecraft client, String name) {
        Rect chip = help(client).chipArea(name)
                .orElseThrow(() -> new AssertionError("帮助面板上没有 " + name + " 的按钮"));
        click(screen(client), chip.x() + chip.width() / 2.0, chip.y() + chip.height() / 2.0);
    }

    private static void click(VolumeScreen screen, double x, double y) {
        // 经过界面自己的按下和松开，帮助拦不拦得住也在这条路上。
        MouseButtonEvent event = new MouseButtonEvent(x, y, new MouseButtonInfo(GLFW.GLFW_MOUSE_BUTTON_LEFT, 0));
        screen.mouseClicked(event, false /* doubled */);
        screen.mouseReleased(event);
    }

    private static VolumeScreen screen(Minecraft client) {
        return (VolumeScreen) client.gui.screen();
    }

    private static ControlsHelp help(Minecraft client) {
        return screen(client).help();
    }

    private static ScenePane pane(Minecraft client) {
        return help(client).demo().orElseThrow(() -> new AssertionError("示范放到一半不见了"));
    }

    private static VolumeModule module() {
        return FabricLoader.getInstance().getEntrypoints("kizuna_inventory_ui", ClientModule.class).stream()
                .filter(value -> value instanceof VolumeModule)
                .map(VolumeModule.class::cast)
                .findFirst()
                .orElseThrow();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private void shot(ClientGameTestContext context, String name) {
        frame++;
        context.takeScreenshot(String.format(Locale.ROOT, "help-%03d-%s", frame, name));
    }
}

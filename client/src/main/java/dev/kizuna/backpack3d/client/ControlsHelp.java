package dev.kizuna.backpack3d.client;

import dev.kizuna.backpack3d.client.InteriorRenderer.Rect;
import dev.kizuna.inventoryui.client.InventoryUiClient;
import dev.kizuna.inventoryui.client.scene.ScenePane;
import dev.kizuna.inventoryui.theme.ThemeTokens;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * 右上角的按需帮助；展开后独占输入，避免点说明时穿透到模型或物品。
 * 面板顶上一排按钮各放一段立体示范（{@link ControlsDemos}），示范就演在面板里，再点一下同一个按钮回到文字。
 */
public final class ControlsHelp {
    // 尺寸均为 GUI 逻辑像素。
    private static final int MARGIN = 12;
    private static final int RADIUS = 10;
    private static final int BORDER = 1;
    private static final int GAP = 6;
    private static final int PADDING = 10;
    private static final int PANEL_WIDTH = 290;
    private static final int LINE_GAP = 4;
    /** 文字一屏放不下时，右边留白里那根滚动条的宽，和滑块最短的长度。 */
    private static final int SCROLLBAR_WIDTH = 2;
    private static final int SCROLLBAR_MIN_LENGTH = 12;
    private static final int CHIP_PADDING = 4;
    private static final int CHIP_GAP = 4;
    /** 示范面板最多这么高；窗口矮时让到窗口底边为止。 */
    private static final int DEMO_HEIGHT = 230;
    /** 帮助正文各行的语言键后缀，照这个顺序排。 */
    private static final List<String> LINES = List.of("view", "layers", "items", "rotate", "containers", "nested",
            "hands", "ground", "windows", "keys");
    private final VolumeModule module;
    private boolean visible;
    private Rect button;
    private Rect panel;
    private int scroll;
    private int maxScroll;
    private final List<Chip> chips = new ArrayList<>();
    private String playing = "";
    private ScenePane demo;
    private Rect demoArea;

    /** 面板顶上的一个示范按钮和它这一帧占的地方。 */
    private record Chip(String name, Rect area) { }

    ControlsHelp(VolumeModule module) {
        this.module = module;
    }

    void resize(int width) {
        button = new Rect(width - MARGIN - RADIUS * 2, MARGIN, RADIUS * 2, RADIUS * 2);
    }

    public boolean visible() {
        return visible;
    }

    void close() {
        visible = false;
        stopDemo();
    }

    /** 正在放哪一段示范；没在放时是空串。 */
    public String playing() {
        return playing;
    }

    /** 正在放的示范面板；没在放时为空。 */
    public Optional<ScenePane> demo() {
        return Optional.ofNullable(demo);
    }

    /** 放这一段示范；已经在放它就收起来回到文字。示范数据读不到时什么也不做。 */
    public void toggleDemo(String name) {
        boolean same = playing.equals(name);
        stopDemo();
        if (same) {
            return;
        }
        ControlsDemos.script(name, module).ifPresent(script -> {
            demo = new ScenePane(script, ControlsDemos.theme());
            playing = name;
        });
    }

    /** 收起示范并释放它占的东西；帮助关上、界面被换掉时都要调。 */
    void stopDemo() {
        if (demo != null) {
            demo.close();
            demo = null;
        }
        demoArea = null;
        playing = "";
    }

    boolean captures(double x, double y) {
        return visible || containsButton(x, y);
    }

    boolean mouseClicked(double x, double y, int mouseButton) {
        // 图标切换帮助；展开时点外面也只关闭帮助，不执行背后的库存动作。
        if (containsButton(x, y)) {
            if (mouseButton == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                visible = !visible;
                if (!visible) {
                    stopDemo();
                }
            }
            return true;
        }
        if (!visible) {
            return false;
        }
        if (mouseButton == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            for (Chip chip : chips) {
                if (chip.area().contains(x, y)) {
                    toggleDemo(chip.name());
                    return true;
                }
            }
        }
        if (demo != null && demoArea != null && demoArea.contains(x, y)) {
            // 示范面板自己管播放按钮、时间条和拖着转。
            demo.mouseClicked(x, y, mouseButton);
            return true;
        }
        if (mouseButton == GLFW.GLFW_MOUSE_BUTTON_LEFT && (panel == null || !panel.contains(x, y))) {
            close();
        }
        return true;
    }

    void mouseDragged(double dx, double dy) {
        if (demo != null) {
            demo.mouseDragged(dx, dy);
        }
    }

    void mouseReleased() {
        if (demo != null) {
            demo.mouseReleased();
        }
    }

    /** 示范放着时，播放、前后翻步这些键归示范面板。 */
    boolean keyPressed(int key) {
        return demo != null && demo.keyPressed(key);
    }

    void scroll(double x, double y, double amount, Font font) {
        // 小窗口中仍能读完整说明，滚轮只滚帮助，不影响背后的内景缩放；光标在示范画面上时滚轮缩放示范。
        if (demo != null) {
            if (demoArea != null && demoArea.contains(x, y)) {
                demo.mouseScrolled(x, y, amount);
            }
            return;
        }
        int lineHeight = font.lineHeight + LINE_GAP;
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (amount * lineHeight)));
    }

    void draw(
            GuiGraphicsExtractor context,
            Font font,
            int width,
            int mouseX,
            int mouseY,
            String status) {
        // 面板文字跟随实际按键绑定；正常页面只保留 i，不重复展示操作说明。
        if (visible) {
            drawPanel(context, font, width, mouseX, mouseY, status);
        }
        int centerX = button.x() + RADIUS;
        int centerY = button.y() + RADIUS;
        int borderColor =
                color(
                        containsButton(mouseX, mouseY) || visible
                                ? ThemeTokens.ACCENT
                                : ThemeTokens.BORDER);
        circle(context, centerX, centerY, RADIUS, borderColor);
        circle(context, centerX, centerY, RADIUS - BORDER, color(ThemeTokens.PANEL));
        context.centeredText(
                font, "i", centerX, centerY - font.lineHeight / 2, color(ThemeTokens.TEXT));
    }

    private void drawPanel(
            GuiGraphicsExtractor context, Font font, int width, int mouseX, int mouseY, String status) {
        // 顶上是标题和一排示范按钮，不跟着滚；下面要么是正在放的示范，要么是能滚的文字。
        int panelWidth = Math.min(PANEL_WIDTH, width - MARGIN * 2);
        int textWidth = panelWidth - PADDING * 2;
        int left = width - MARGIN - panelWidth;
        int top = button.bottom() + GAP;
        int lineHeight = font.lineHeight + LINE_GAP;
        int headerHeight = layoutChips(font, left + PADDING, top + PADDING + lineHeight, textWidth) + lineHeight;
        int available = context.guiHeight() - top - MARGIN - PADDING * 2 - headerHeight;
        List<String> lines = demo == null ? text(font, textWidth, status) : List.of();
        int contentHeight = demo == null ? lines.size() * lineHeight : DEMO_HEIGHT;
        int bodyHeight = Math.max(lineHeight, Math.min(contentHeight, available));
        int panelHeight = PADDING * 2 + headerHeight + bodyHeight;
        panel = new Rect(left, top, panelWidth, panelHeight);
        context.fill(left, top, left + panelWidth, top + panelHeight, color(ThemeTokens.PANEL));
        context.outline(left, top, panelWidth, panelHeight, color(ThemeTokens.BORDER));
        context.text(font, Component.translatable("bs3d.help.title"), left + PADDING, top + PADDING,
                color(ThemeTokens.TEXT), false /* shadow */);
        drawChips(context, font, mouseX, mouseY);
        int bodyTop = top + PADDING + headerHeight;
        if (demo != null) {
            demoArea = new Rect(left + PADDING, bodyTop, textWidth, bodyHeight);
            demo.extract(context, demoArea.x(), demoArea.y(), demoArea.width(), demoArea.height(), mouseX, mouseY);
            return;
        }
        maxScroll = Math.max(0, contentHeight - bodyHeight);
        scroll = Math.min(scroll, maxScroll);
        context.enableScissor(left + PADDING, bodyTop, panel.right() - PADDING, bodyTop + bodyHeight);
        try {
            int y = bodyTop - scroll;
            for (String line : lines) {
                context.text(font, line, left + PADDING, y, color(ThemeTokens.TEXT), false /* shadow */);
                y += lineHeight;
            }
        } finally {
            context.disableScissor();
        }
        drawScrollbar(context, bodyTop, bodyHeight, contentHeight);
    }

    /** 正文一屏放不下时在右边留白里画一根滚动条，让人知道下面还有、现在看到哪了。 */
    private void drawScrollbar(GuiGraphicsExtractor context, int bodyTop, int bodyHeight, int contentHeight) {
        if (maxScroll <= 0) {
            return;
        }
        int trackLeft = panel.right() - (PADDING + SCROLLBAR_WIDTH) / 2;
        int thumbLength = Math.max(SCROLLBAR_MIN_LENGTH, bodyHeight * bodyHeight / contentHeight);
        int thumbTop = bodyTop + (bodyHeight - thumbLength) * scroll / maxScroll;
        context.fill(trackLeft, bodyTop, trackLeft + SCROLLBAR_WIDTH, bodyTop + bodyHeight, color(ThemeTokens.BORDER));
        context.fill(trackLeft, thumbTop, trackLeft + SCROLLBAR_WIDTH, thumbTop + thumbLength,
                color(ThemeTokens.MUTED_TEXT));
    }

    /** 帮助正文是不是一屏放不下、得滚着看。 */
    public boolean scrollable() {
        return maxScroll > 0;
    }

    /** 正文是不是已经滚到底了。 */
    public boolean scrolledToEnd() {
        return scroll >= maxScroll;
    }

    private List<String> text(Font font, int textWidth, String status) {
        // 按键名跟随实际绑定：打开背包键（默认 B），和配置里的左右转、上下转键。断行不用原版的，见 HelpTextWrap。
        String open = module.openKeyName();
        String yaw = module.rotateYaw().getDisplayName().getString();
        String pitch = module.rotatePitch().getDisplayName().getString();
        List<String> lines = new ArrayList<>();
        for (String line : LINES) {
            String sentence = Component.translatable("bs3d.help.line." + line, open, yaw, pitch).getString();
            lines.addAll(HelpTextWrap.wrap(sentence, textWidth, font::width));
        }
        lines.addAll(HelpTextWrap.wrap(Component.translatable("bs3d.help.status", status).getString(), textWidth,
                font::width));
        return lines;
    }

    /**
     * 把示范按钮从左往右排，排不下就换行。
     *
     * @return 这排按钮一共占多高
     */
    private int layoutChips(Font font, int left, int top, int rowWidth) {
        chips.clear();
        int chipHeight = font.lineHeight + CHIP_PADDING * 2;
        int x = left + font.width(Component.translatable("bs3d.help.demos")) + CHIP_GAP;
        int y = top;
        for (String name : ControlsDemos.NAMES) {
            int chipWidth = font.width(ControlsDemos.chip(name)) + CHIP_PADDING * 2;
            if (x + chipWidth > left + rowWidth && x > left) {
                x = left;
                y += chipHeight + CHIP_GAP;
            }
            chips.add(new Chip(name, new Rect(x, y, chipWidth, chipHeight)));
            x += chipWidth + CHIP_GAP;
        }
        return y + chipHeight + CHIP_GAP - top;
    }

    private void drawChips(GuiGraphicsExtractor context, Font font, int mouseX, int mouseY) {
        // 正在放的那一段和光标指着的按钮用强调色描边。
        if (chips.isEmpty()) {
            return;
        }
        Rect first = chips.getFirst().area();
        Component label = Component.translatable("bs3d.help.demos");
        context.text(font, label, first.x() - CHIP_GAP - font.width(label), first.y() + CHIP_PADDING,
                color(ThemeTokens.MUTED_TEXT), false /* shadow */);
        for (Chip chip : chips) {
            Rect area = chip.area();
            boolean lit = chip.name().equals(playing) || area.contains(mouseX, mouseY);
            context.fill(area.x(), area.y(), area.right(), area.bottom(), color(ThemeTokens.CONTROL));
            context.outline(area.x(), area.y(), area.width(), area.height(),
                    color(lit ? ThemeTokens.ACCENT : ThemeTokens.BORDER));
            context.text(font, ControlsDemos.chip(chip.name()), area.x() + CHIP_PADDING, area.y() + CHIP_PADDING,
                    color(chip.name().equals(playing) ? ThemeTokens.ACCENT : ThemeTokens.TEXT), false /* shadow */);
        }
    }

    /** 这一段示范的按钮这一帧画在哪（界面坐标）；帮助没展开过时为空。 */
    public Optional<Rect> chipArea(String name) {
        return chips.stream().filter(chip -> chip.name().equals(name)).map(Chip::area).findFirst();
    }

    private boolean containsButton(double x, double y) {
        if (button == null) {
            return false;
        }
        double dx = x - (button.x() + RADIUS);
        double dy = y - (button.y() + RADIUS);
        return dx * dx + dy * dy <= RADIUS * RADIUS;
    }

    private static void circle(
            GuiGraphicsExtractor context, int centerX, int centerY, int radius, int color) {
        // 每行填充圆内弦段，绘制和点击都使用同一半径，不依赖额外贴图。
        for (int y = -radius; y <= radius; y++) {
            int halfWidth = (int) Math.sqrt(radius * radius - y * y);
            context.fill(
                    centerX - halfWidth,
                    centerY + y,
                    centerX + halfWidth + 1,
                    centerY + y + 1,
                    color);
        }
    }

    private static int color(String token) {
        return InventoryUiClient.runtime().color(token);
    }
}

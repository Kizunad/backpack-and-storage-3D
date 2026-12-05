package dev.kizuna.backpack3d.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * 内景右上角的「水平拖动方向」小按钮：背包界面和工作站面板都经 {@link InteriorRenderer} 画同一个。
 *
 * <p>图标是两段相对的弧形箭头，跟随时顺时针、反向时左右镜像；悬停显示当前方向，左键点一下切换。
 */
final class DragDirectionButton {
    static final int SIZE = 13;
    private static final int INSET = 2;
    private static final int GLYPH = 9;
    private static final int BACKGROUND = 0x90000000;
    private static final int BACKGROUND_HOVER = 0xC0383838;
    private static final int BORDER_HOVER = 0xFFFFFFFF;
    private static final int ICON = 0xFFD8D8D8;
    private static final int ICON_HOVER = 0xFFFFFFFF;
    // 9×9 像素：上弧从左到右、右端向下的箭头；下弧是它转半圈。每行列出点亮的列。
    private static final int[][] ARROWS = {
        {2, 3, 4, 5}, {1, 6}, {0, 5, 6, 7}, {0, 6}, {}, {8, 2}, {8, 3, 2, 1}, {7, 2}, {6, 5, 4, 3}
    };
    private InteriorRenderer.Rect rect;

    /** 放在视口右上角，视口太小时不画也不接点击。 */
    void layout(InteriorRenderer.Rect view) {
        rect =
                view.width() < SIZE + INSET * 2 || view.height() < SIZE + INSET * 2
                        ? null
                        : new InteriorRenderer.Rect(view.x() + view.width() - SIZE - INSET, view.y() + INSET, SIZE, SIZE);
    }

    /** 固定镜头的内景没有这个按钮：不画，也不接点击。 */
    void hide() {
        rect = null;
    }

    boolean contains(double x, double y) {
        return rect != null && rect.contains(x, y);
    }

    void draw(GuiGraphicsExtractor context, int mouseX, int mouseY) {
        if (rect == null) {
            return;
        }
        boolean hover = contains(mouseX, mouseY);
        int x = rect.x();
        int y = rect.y();
        context.fill(x, y, x + SIZE, y + SIZE, hover ? BACKGROUND_HOVER : BACKGROUND);
        if (hover) {
            context.outline(x, y, SIZE, SIZE, BORDER_HOVER);
        }
        boolean mirrored = DragDirection.mode() == DragDirection.Mode.REVERSE;
        int left = x + (SIZE - GLYPH) / 2;
        int top = y + (SIZE - GLYPH) / 2;
        for (int row = 0; row < ARROWS.length; row++) {
            for (int column : ARROWS[row]) {
                int px = left + (mirrored ? GLYPH - 1 - column : column);
                context.fill(px, top + row, px + 1, top + row + 1, hover ? ICON_HOVER : ICON);
            }
        }
        if (hover) {
            context.setTooltipForNextFrame(Minecraft.getInstance().font, tooltip(), mouseX, mouseY);
        }
    }

    /** 左键点中就切换；其他键点在按钮上也吞掉，不让它变成拖动相机。 */
    boolean press(double x, double y, int button) {
        if (!contains(x, y)) {
            return false;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            DragDirection.toggle();
        }
        return true;
    }

    static Component tooltip() {
        return Component.translatable(
                "bs3d.interior.drag_direction",
                Component.translatable("bs3d.interior.drag_direction." + DragDirection.mode().id()));
    }
}

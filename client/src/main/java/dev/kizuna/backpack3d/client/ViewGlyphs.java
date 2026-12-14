package dev.kizuna.backpack3d.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

/** 切换视图的两个按钮图形，直接用像素画，不依赖字体里有没有这两个符号。按钮是 12×12 GUI 像素。 */
public final class ViewGlyphs {
    public static final int SIZE = 12;
    /** 四个角标各自的拐角离按钮边多远：向外张开的贴着边，向里收拢的靠中间。 */
    private static final int OUTER_INSET = 2;
    private static final int INNER_INSET = 4;
    private static final int ARM = 3;

    public enum Glyph {
        /** 四个角向外张开：换到完整视图，自己摆放。 */
        FULL("bs3d.view.full"),
        /** 四个角向里收拢：回到简化视图。 */
        SIMPLE("bs3d.view.simple");

        /** 悬停提示的语言键。 */
        private final String hintKey;

        Glyph(String hintKey) {
            this.hintKey = hintKey;
        }

        /** 鼠标停在按钮上时的提示；同一个按钮画在哪一页都是这一句。 */
        public String hint() {
            return I18n.get(hintKey);
        }
    }

    /** 按钮各部分的颜色，ARGB。 */
    public record Colors(int face, int edge, int ink) {}

    private ViewGlyphs() {}

    public static void draw(GuiGraphicsExtractor context, Glyph glyph, int x, int y, Colors colors) {
        context.fill(x, y, x + SIZE, y + SIZE, colors.face());
        context.outline(x, y, SIZE, SIZE, colors.edge());
        // 每个角标是一横一竖两条 1 像素的线，在拐角处相接。张开时拐角在外、两臂朝里；收拢时拐角在里、两臂朝外。
        boolean open = glyph == Glyph.FULL;
        int inset = open ? OUTER_INSET : INNER_INSET;
        int near = inset;
        int far = SIZE - 1 - inset;
        for (int corner = 0; corner < 4; corner++) {
            boolean right = (corner & 1) != 0;
            boolean bottom = (corner & 2) != 0;
            int cornerX = x + (right ? far : near);
            int cornerY = y + (bottom ? far : near);
            // 张开：臂伸向按钮中心；收拢：臂伸向按钮的边。
            int towardX = right == open ? -1 : 1;
            int towardY = bottom == open ? -1 : 1;
            line(context, cornerX, cornerY, towardX, 0, colors.ink());
            line(context, cornerX, cornerY, 0, towardY, colors.ink());
        }
    }

    private static void line(GuiGraphicsExtractor context, int x, int y, int stepX, int stepY, int color) {
        for (int step = 0; step < ARM; step++) {
            int px = x + stepX * step;
            int py = y + stepY * step;
            context.fill(px, py, px + 1, py + 1, color);
        }
    }

    public static boolean contains(int x, int y, double pointX, double pointY) {
        return pointX >= x && pointX < x + SIZE && pointY >= y && pointY < y + SIZE;
    }
}

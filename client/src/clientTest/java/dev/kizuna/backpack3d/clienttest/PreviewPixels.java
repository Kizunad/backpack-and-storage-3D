package dev.kizuna.backpack3d.clienttest;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * 比较两张三维页截图里人物预览所在的那块：人物取景按 VolumeScreen 的比例摆（中心在宽度 0.18、脚底在高度 0.77、
 * 每方块 0.3 屏高），只看躯干到头顶、左右各六成方块，挂件条在脚下不算进去。
 */
final class PreviewPixels {
    static final int MIN_ACCESSORY_PIXELS = 2000;
    private static final float CENTER = 0.18f;
    private static final float BASELINE = 0.77f;
    private static final float SCALE = 0.3f;
    private static final float HALF_WIDTH_BLOCKS = 0.6f;
    private static final float TOP_BLOCKS = 1.9f;
    private static final float BOTTOM_BLOCKS = 0.2f;
    // 颜色在对照图同一块里不到这么多像素，才算「新颜色」。
    private static final int SEEN_PIXELS = 3;

    private PreviewPixels() {}

    static int changedInFigure(Path before, Path after) {
        BufferedImage a = read(before);
        BufferedImage b = read(after);
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) {
            throw new AssertionError("两张截图尺寸不同");
        }
        float scale = SCALE * a.getHeight();
        int cx = Math.round(CENTER * a.getWidth());
        int base = Math.round(BASELINE * a.getHeight());
        int x0 = Math.max(0, Math.round(cx - HALF_WIDTH_BLOCKS * scale));
        int x1 = Math.min(a.getWidth(), Math.round(cx + HALF_WIDTH_BLOCKS * scale));
        int y0 = Math.max(0, Math.round(base - TOP_BLOCKS * scale));
        int y1 = Math.min(a.getHeight(), Math.round(base - BOTTOM_BLOCKS * scale));
        // 数「新颜色」像素而不是逐像素比：人物待机时手臂会摆，逐像素比会把摆动算进去。
        var seen = new java.util.HashMap<Integer, Integer>();
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                seen.merge(colourBin(a.getRGB(x, y)), 1, Integer::sum);
            }
        }
        int changed = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                if (seen.getOrDefault(colourBin(b.getRGB(x, y)), 0) < SEEN_PIXELS) {
                    changed++;
                }
            }
        }
        return changed;
    }

    /** 每通道 16 级一档。 */
    private static int colourBin(int rgb) {
        return ((rgb >> 20) & 0xF) << 8 | ((rgb >> 12) & 0xF) << 4 | ((rgb >> 4) & 0xF);
    }

    private static BufferedImage read(Path path) {
        try {
            return ImageIO.read(path.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

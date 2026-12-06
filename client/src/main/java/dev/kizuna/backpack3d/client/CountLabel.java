package dev.kizuna.backpack3d.client;

/**
 * 内景里物品旁的数量小字怎么画。字色取主题的文字色；原版的字影是把字色压暗后偏一个像素再画一遍，
 * 浅字压出深影能把字托出来，深字压出来的影和字几乎同色，只会把笔画糊成一团。所以只有浅字才带影。
 */
final class CountLabel {
    private static final int CHANNEL_MAX = 0xFF;
    /** 亮度公式里红、绿、蓝各占的千分比。 */
    private static final int RED_WEIGHT = 299;
    private static final int GREEN_WEIGHT = 587;
    private static final int BLUE_WEIGHT = 114;
    private static final int WEIGHT_TOTAL = 1000;

    private CountLabel() {}

    /** 这个字色要不要带字影：亮度过半（浅字，配深底主题）才带。 */
    static boolean shadowed(int textColor) {
        int red = textColor >> 16 & CHANNEL_MAX;
        int green = textColor >> 8 & CHANNEL_MAX;
        int blue = textColor & CHANNEL_MAX;
        int luminance = red * RED_WEIGHT + green * GREEN_WEIGHT + blue * BLUE_WEIGHT;
        return luminance * 2 >= CHANNEL_MAX * WEIGHT_TOTAL;
    }
}

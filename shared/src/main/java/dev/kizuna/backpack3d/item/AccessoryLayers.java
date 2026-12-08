package dev.kizuna.backpack3d.item;

import java.util.List;
import java.util.Map;

/**
 * 挂件自己的五个冲突层，每层最多一件；不占外观层、甲层和容器挂点。
 * 列表顺序也是挂件栏的组顺序：剑匣、弓、工具套、食物囊、医药匣。
 */
public final class AccessoryLayers {
    public static final String BACK_RIGHT = "acc_back_right";
    public static final String BACK_LEFT = "acc_back_left";
    public static final String RIGHT_THIGH = "acc_right_thigh";
    public static final String LEFT_HIP = "acc_left_hip";
    public static final String LEFT_ARM = "acc_left_arm";
    public static final List<String> ORDER = List.of(BACK_RIGHT, BACK_LEFT, RIGHT_THIGH, LEFT_HIP, LEFT_ARM);
    private static final Map<String, String> LABELS = Map.of(
            BACK_RIGHT, "背后右侧", BACK_LEFT, "背后左侧", RIGHT_THIGH, "右大腿",
            LEFT_HIP, "左后腰", LEFT_ARM, "左上臂");

    private AccessoryLayers() {}

    public static boolean contains(String layer) {
        return ORDER.contains(layer);
    }

    public static int order(String layer) {
        int index = ORDER.indexOf(layer);
        if (index < 0) {
            throw new IllegalArgumentException("不是挂件层：" + layer);
        }
        return index;
    }

    public static String label(String layer) {
        return LABELS.getOrDefault(layer, layer);
    }
}

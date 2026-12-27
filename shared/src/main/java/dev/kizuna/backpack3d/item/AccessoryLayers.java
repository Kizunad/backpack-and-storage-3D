package dev.kizuna.backpack3d.item;

import java.util.List;
import java.util.Map;

/**
 * 挂件自己的冲突层，每层最多一件；不占外观层、甲层和容器挂点。
 * 列表顺序也是挂件栏的组顺序：剑匣、弓、工具套、食物囊、医药匣、长兵、左大腿、右小臂、左小臂。
 * 新层只加在最后，旧存档的层和顺序不变。
 */
public final class AccessoryLayers {
    public static final String BACK_RIGHT = "acc_back_right";
    public static final String BACK_LEFT = "acc_back_left";
    public static final String RIGHT_THIGH = "acc_right_thigh";
    public static final String LEFT_HIP = "acc_left_hip";
    public static final String LEFT_ARM = "acc_left_arm";
    /** 背后长兵：矛、棍、三叉戟，在弓外面一层，杆头在右肩后上方。 */
    public static final String BACK_LONG = "acc_back_long";
    /** 左大腿外侧：镖囊一类，和右大腿的工具套能同时戴。 */
    public static final String LEFT_THIGH = "acc_left_thigh";
    /** 小臂：绑在袖子里的筒一类。 */
    public static final String RIGHT_FOREARM = "acc_right_forearm";
    public static final String LEFT_FOREARM = "acc_left_forearm";
    public static final List<String> ORDER = List.of(BACK_RIGHT, BACK_LEFT, RIGHT_THIGH, LEFT_HIP, LEFT_ARM, BACK_LONG,
            LEFT_THIGH, RIGHT_FOREARM, LEFT_FOREARM);
    private static final Map<String, String> LABELS = Map.of(
            BACK_RIGHT, "背后右侧", BACK_LEFT, "背后左侧", RIGHT_THIGH, "右大腿",
            LEFT_HIP, "左后腰", LEFT_ARM, "左上臂", BACK_LONG, "背后长兵",
            LEFT_THIGH, "左大腿", RIGHT_FOREARM, "右小臂", LEFT_FOREARM, "左小臂");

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

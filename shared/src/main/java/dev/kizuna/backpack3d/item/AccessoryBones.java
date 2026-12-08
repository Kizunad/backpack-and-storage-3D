package dev.kizuna.backpack3d.item;

import java.util.Map;
import java.util.Set;

/**
 * 挂件可以绑的骨。骨名与 Gear 穿搭骨架（rig.json）同名，挂件清单与穿戴物写法一致。
 * 每根骨跟着一个原版人物部件动；坐标是人物模型像素，脚底 y=0、头顶 y=32 向上为正。
 */
public final class AccessoryBones {
    /** 原版人物部件名。 */
    public enum Part { HEAD, BODY, LEFT_ARM, RIGHT_ARM, LEFT_LEG, RIGHT_LEG }

    /**
     * @param part 跟着动的原版部件
     * @param pivot 骨枢轴
     * @param partPivot 部件自己的转动枢轴
     */
    public record Bone(String name, Part part, float[] pivot, float[] partPivot) {}

    private static final Map<String, Bone> BONES = Map.ofEntries(
            bone("head", Part.HEAD, 0, 24, 0, 0, 24, 0),
            bone("chest", Part.BODY, 0, 20, 0, 0, 24, 0),
            bone("waist", Part.BODY, 0, 16, 0, 0, 24, 0),
            bone("pelvis", Part.BODY, 0, 12, 0, 0, 24, 0),
            bone("r_upper_arm", Part.RIGHT_ARM, -5, 22, 0, -5, 22, 0),
            bone("l_upper_arm", Part.LEFT_ARM, 5, 22, 0, 5, 22, 0),
            bone("r_forearm", Part.RIGHT_ARM, -6, 19, 0, -5, 22, 0),
            bone("l_forearm", Part.LEFT_ARM, 6, 19, 0, 5, 22, 0),
            bone("r_thigh", Part.RIGHT_LEG, -1.9f, 12, 0, -1.9f, 12, 0),
            bone("l_thigh", Part.LEFT_LEG, 1.9f, 12, 0, 1.9f, 12, 0),
            bone("r_shin", Part.RIGHT_LEG, -1.9f, 6, 0, -1.9f, 12, 0),
            bone("l_shin", Part.LEFT_LEG, 1.9f, 6, 0, 1.9f, 12, 0),
            bone("r_foot", Part.RIGHT_LEG, -1.9f, 1, 0, -1.9f, 12, 0),
            bone("l_foot", Part.LEFT_LEG, 1.9f, 1, 0, 1.9f, 12, 0));

    private AccessoryBones() {}

    private static Map.Entry<String, Bone> bone(String name, Part part,
            float x, float y, float z, float partX, float partY, float partZ) {
        return Map.entry(name, new Bone(name, part, new float[] {x, y, z}, new float[] {partX, partY, partZ}));
    }

    public static boolean contains(String name) {
        return BONES.containsKey(name);
    }

    public static Bone get(String name) {
        Bone bone = BONES.get(name);
        if (bone == null) {
            throw new IllegalArgumentException("挂件不能绑这根骨：" + name);
        }
        return bone;
    }

    public static Set<String> names() {
        return BONES.keySet();
    }
}

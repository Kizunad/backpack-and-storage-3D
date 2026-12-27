package dev.kizuna.backpack3d.item;

import java.util.ArrayList;
import java.util.List;

/**
 * 挂在腰上的非容器穿戴物（随身工作台、小熔炉这类器具）：各占腰上一处，和挂包抢位置，但不计入挂包数量上限。
 * 挂在哪由身上现有的几件按穿上的先后算出来，不另存角度。服务端校验、外观同步和测试共用这一份规则。
 */
public final class WaistHangs {
    /** 每人身上最多挂几件器具，和挂包的上限各算各的。 */
    public static final int MAX_WORN = 2;
    /** 两样东西在腰环上至少隔开这么多度，否则算抢了同一处。单位为度。 */
    public static final float CLEARANCE_DEGREES = 40;

    private WaistHangs() {}

    /**
     * @param angle 首选的腰角，[0,360)，0 为正前、90 为人物左侧，和挂包同一套
     * @param alternate 首选位置被先穿的器具占着时改挂到这里
     */
    public record Hang(float angle, float alternate) {
        public Hang {
            requireAngle("angle", angle);
            requireAngle("alternate_angle", alternate);
            if (distance(angle, alternate) < CLEARANCE_DEGREES) {
                throw new IllegalArgumentException("wearable.waist_hang 的两个角度至少隔开 "
                        + (int) CLEARANCE_DEGREES + " 度");
            }
        }

        private static void requireAngle(String field, float value) {
            if (!Float.isFinite(value) || value < 0 || value >= ContainerItems.FULL_CIRCLE_DEGREES) {
                throw new IllegalArgumentException("wearable.waist_hang." + field + " 必须位于 [0,360)");
            }
        }
    }

    /** 按穿上的先后给每件定腰角：先挂首选，被占了挂备用；数量超限或两处都被占时抛出。 */
    public static List<Float> angles(List<Hang> worn) {
        if (worn.size() > MAX_WORN) {
            throw new IllegalArgumentException("身上最多挂 " + MAX_WORN + " 件器具");
        }
        List<Float> angles = new ArrayList<>();
        for (Hang hang : worn) {
            if (free(angles, hang.angle())) {
                angles.add(hang.angle());
            } else if (free(angles, hang.alternate())) {
                angles.add(hang.alternate());
            } else {
                throw new IllegalArgumentException("腰上没有地方挂这件器具");
            }
        }
        return List.copyOf(angles);
    }

    /** 这个腰角离已经挂着的每一件都够远。 */
    public static boolean free(List<Float> taken, float angle) {
        return taken.stream().allMatch(other -> distance(other, angle) >= CLEARANCE_DEGREES);
    }

    private static float distance(float first, float second) {
        float apart = Math.abs(first - second) % ContainerItems.FULL_CIRCLE_DEGREES;
        return Math.min(apart, ContainerItems.FULL_CIRCLE_DEGREES - apart);
    }
}

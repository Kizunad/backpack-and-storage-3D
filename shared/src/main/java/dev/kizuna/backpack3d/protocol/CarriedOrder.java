package dev.kizuna.backpack3d.protocol;

import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;

import java.util.Comparator;

/**
 * 随身根容器的先后：腰挂按腰角从正前起，然后胸前，最后背后。
 * 服务端自动寻位和客户端简化面板排块用同一套顺序，面板上从上到下就是自动放入时试的先后。
 */
public final class CarriedOrder {
    private static final int WAIST = 0;
    private static final int FRONT = 1;
    private static final int BACK = 2;
    private static final int OTHER = 3;

    private CarriedOrder() {}

    /** 挂点属于哪一段：腰挂、胸前、背后；别的挂点排在最后。 */
    public static int group(Mount mount) {
        return switch (mount) {
            case WAIST_RIGHT_FRONT, WAIST_LEFT_FRONT, WAIST_RIGHT_BACK, WAIST_LEFT_BACK -> WAIST;
            case TORSO_FRONT -> FRONT;
            case TORSO_BACK -> BACK;
            default -> OTHER;
        };
    }

    /** 同一段里的先后：只有腰挂看腰角，胸背各只有一件。 */
    public static float angle(Mount mount, float waistAngleDegrees) {
        return group(mount) == WAIST ? waistAngleDegrees : 0;
    }

    public static <T> Comparator<T> comparing(
            java.util.function.Function<T, Mount> mount, java.util.function.ToDoubleFunction<T> waistAngle) {
        return Comparator.<T>comparingInt(value -> group(mount.apply(value)))
                .thenComparingDouble(value -> angle(mount.apply(value), (float) waistAngle.applyAsDouble(value)));
    }
}

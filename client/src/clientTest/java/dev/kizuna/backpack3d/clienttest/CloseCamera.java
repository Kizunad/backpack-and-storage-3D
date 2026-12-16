package dev.kizuna.backpack3d.clienttest;

/** 特写镜头的开关：非空时 CloseCameraMixin 把镜头摆到这里。只在客户端线程读写。 */
public final class CloseCamera {
    public record Pose(double x, double y, double z, float yaw, float pitch) {}

    public static volatile Pose pose;

    private CloseCamera() {}
}

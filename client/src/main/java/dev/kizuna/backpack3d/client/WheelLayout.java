package dev.kizuna.backpack3d.client;

import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Accessory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickBar;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import java.util.ArrayList;
import java.util.List;

/**
 * 挂件轮盘的排布和判定，不碰 Minecraft：每个挂件格一个扇区，按挂件栏顺序从正上方顺时针排，
 * 挂件和挂件之间多留一段空。光标离中心太近、或指着空格，都算没选。
 */
final class WheelLayout {
    /** 一格的边长（像素），和原版快捷栏一格一样。 */
    static final int CELL = 22;
    /** 相邻两格中心在圆周上至少隔这么远。 */
    static final double PITCH = 25;
    /** 挂件之间额外留出的空，按格数算。 */
    static final double GROUP_GAP = 0.6;
    static final int MIN_RADIUS = 44;
    /** 光标在半径的这个比例以内算停在中心。 */
    static final double DEAD_ZONE = 0.4;

    /** 一个扇区：哪件挂件的第几格、它在第几组、圆周上的角度（弧度，0 在正上方、顺时针为正）、格是不是空的。 */
    record Sector(QuickSlotRef ref, int group, double angle, boolean empty) {
        double x(double radius) {
            return Math.sin(angle) * radius;
        }

        double y(double radius) {
            return -Math.cos(angle) * radius;
        }
    }

    /** 每组（一件挂件）的中线角度，组图标画在这里的外侧。 */
    record Group(Accessory accessory, double angle) {}

    private final List<Sector> sectors = new ArrayList<>();
    private final List<Group> groups = new ArrayList<>();
    private final double radius;

    WheelLayout(List<Accessory> accessories) {
        int cells = 0;
        for (Accessory accessory : accessories) {
            cells += accessory.getSlotsCount();
        }
        double units = cells + GROUP_GAP * accessories.size();
        radius = Math.max(MIN_RADIUS, units * PITCH / (2 * Math.PI));
        double step = units == 0 ? 0 : 2 * Math.PI / units;
        // 第一格的左边缘在正上方；组间的空一半在组前、一半在组后，首尾两组之间也是一整段空。
        double at = -step * (GROUP_GAP / 2);
        for (int group = 0; group < accessories.size(); group++) {
            Accessory accessory = accessories.get(group);
            at += step * GROUP_GAP / 2;
            double first = at;
            for (var slot : accessory.getSlotsList()) {
                QuickSlotRef ref = QuickSlotRef.newBuilder()
                        .setAccessory(accessory.getId()).setSlot(slot.getIndex()).build();
                sectors.add(new Sector(ref, group, at + step / 2, slot.getStackNbt().isEmpty()));
                at += step;
            }
            groups.add(new Group(accessory, (first + at) / 2));
            at += step * GROUP_GAP / 2;
        }
    }

    double radius() {
        return radius;
    }

    List<Sector> sectors() {
        return sectors;
    }

    List<Group> groups() {
        return groups;
    }

    /** 光标（相对轮盘中心，向下为正）指着的扇区；停在中心或指着空格为 null。 */
    Sector hit(double x, double y) {
        if (sectors.isEmpty() || Math.hypot(x, y) < radius * DEAD_ZONE) {
            return null;
        }
        double angle = Math.atan2(x, -y);
        Sector best = null;
        double nearest = Double.MAX_VALUE;
        for (Sector sector : sectors) {
            double distance = Math.abs(wrap(angle - sector.angle()));
            if (distance < nearest) {
                nearest = distance;
                best = sector;
            }
        }
        return best.empty() ? null : best;
    }

    /** 把光标拉回到轮盘外圈以内，甩鼠标甩出去后往回拉一点就能换格。 */
    static double[] clamp(double x, double y, double limit) {
        double length = Math.hypot(x, y);
        if (length <= limit) {
            return new double[] {x, y};
        }
        return new double[] {x / length * limit, y / length * limit};
    }

    /**
     * 松开轮盘时要发的切栏请求：选中的正是手里那格（含正在取用）就收回、切回原版栏；否则取这一格。
     *
     * @return null 表示什么也不发
     */
    static Choice choose(QuickBar bar, Sector chosen) {
        if (chosen == null) {
            return null;
        }
        if (bar.getAccessory() && bar.getSelected().equals(chosen.ref())) {
            return new Choice(false, null);
        }
        return new Choice(true, chosen.ref());
    }

    record Choice(boolean accessory, QuickSlotRef select) {}

    private static double wrap(double angle) {
        double turn = 2 * Math.PI;
        angle = angle % turn;
        if (angle > Math.PI) {
            angle -= turn;
        } else if (angle < -Math.PI) {
            angle += turn;
        }
        return angle;
    }
}

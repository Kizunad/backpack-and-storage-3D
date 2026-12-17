package dev.kizuna.backpack3d.item;

import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotSpec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WearableOffset;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WearableRotation;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WearableSlot;
import java.util.HashSet;
import java.util.List;
import net.minecraft.resources.Identifier;

/**
 * 一种挂件的完整声明。登记挂件来自物品清单；直挂规则（例如背上的弓）来自数据包，
 * 物品本身就是唯一的一格，slots 只有一项，描述它自己。
 */
public record AccessoryType(
        // 挂件物品类型 ID；直挂规则为规则文件 ID。
        Identifier id,
        String title,
        // 模型 ID；直挂物品为空字符串，由渲染附属照物品本身绘制。
        String model,
        // 挂件层、骨名和偏移；层必须是 AccessoryLayers 之一。
        WearableSlot binding,
        // 身上有背包时改用的偏移。
        WearableOffset offsetWithPack,
        List<QuickSlotSpec> slots,
        // 0xRRGGBB，挂件栏格边色。
        int color,
        // 组图标贴图 ID。
        String icon,
        // 基础取用刻数，素质缩放之前。
        int drawTicks,
        // 取用动作剪辑 ID，每种挂件各自一段。
        String drawAnimation,
        // 取用动作参与的肌肉 ID，素质缩放按它们取。
        List<String> drawMuscles,
        boolean sling,
        // 身上有背包时改用的旋转；null 表示照 binding.rotation 不变。
        WearableRotation rotationWithPack) {
    public static final int MAX_DRAW_TICKS = 200;
    private static final String NAME_PATTERN = "[a-z][a-z0-9_:./-]*";
    private static final int COLOR_MASK = 0xFFFFFF;

    public AccessoryType {
        String location = "挂件 " + id;
        if (title.isBlank()) {
            throw new IllegalArgumentException(location + "：title 必须为非空字符串");
        }
        if (!sling && (Identifier.tryParse(model) == null || !model.contains(":"))) {
            throw new IllegalArgumentException(location + "：model 必须为完整 ID");
        }
        if (!AccessoryLayers.contains(binding.getLayer())) {
            throw new IllegalArgumentException(location + "：layer 必须是挂件层之一：" + binding.getLayer());
        }
        if (!AccessoryBones.contains(binding.getBone()) || !binding.getSegment().isEmpty()) {
            throw new IllegalArgumentException(location + "：binding.bone 必须是挂件骨之一（"
                    + String.join("、", new java.util.TreeSet<>(AccessoryBones.names())) + "），不写 segment："
                    + binding.getBone());
        }
        requireFinite(location, binding.getOffset());
        requireFinite(location, offsetWithPack);
        var rotation = binding.getRotation();
        if (!Float.isFinite(rotation.getX()) || !Float.isFinite(rotation.getY()) || !Float.isFinite(rotation.getZ())) {
            throw new IllegalArgumentException(location + "：binding.rotation 必须为有限数值");
        }
        if (slots.isEmpty() || slots.size() > QuickSlots.MAX_SLOTS) {
            throw new IllegalArgumentException(location + "：slots 数量必须为 1.." + QuickSlots.MAX_SLOTS);
        }
        if (sling && slots.size() != 1) {
            throw new IllegalArgumentException(location + "：直挂物品只有自己这一格");
        }
        for (int index = 0; index < slots.size(); index++) {
            QuickSlots.validate(location + " slots[" + index + "]", slots.get(index));
        }
        if ((color & ~COLOR_MASK) != 0) {
            throw new IllegalArgumentException(location + "：color 必须为 #RRGGBB");
        }
        if (Identifier.tryParse(icon) == null || !icon.contains(":")) {
            throw new IllegalArgumentException(location + "：icon 必须为完整贴图 ID");
        }
        if (drawTicks < 1 || drawTicks > MAX_DRAW_TICKS) {
            throw new IllegalArgumentException(location + "：draw_ticks 必须为 1.." + MAX_DRAW_TICKS);
        }
        if (Identifier.tryParse(drawAnimation) == null || !drawAnimation.contains(":")) {
            throw new IllegalArgumentException(location + "：draw_animation 必须为完整剪辑 ID");
        }
        if (drawMuscles.isEmpty() || new HashSet<>(drawMuscles).size() != drawMuscles.size()
                || drawMuscles.stream().anyMatch(muscle -> !muscle.matches(NAME_PATTERN))) {
            throw new IllegalArgumentException(location + "：draw_muscles 至少一项、不重复、写法合法");
        }
        if (rotationWithPack != null && (!Float.isFinite(rotationWithPack.getX())
                || !Float.isFinite(rotationWithPack.getY()) || !Float.isFinite(rotationWithPack.getZ()))) {
            throw new IllegalArgumentException(location + "：rotation_with_pack 必须为有限数值");
        }
        slots = List.copyOf(slots);
        drawMuscles = List.copyOf(drawMuscles);
    }

    /** 没有 rotation_with_pack 的挂件（0.1.2 以前的写法）。 */
    public AccessoryType(Identifier id, String title, String model, WearableSlot binding, WearableOffset offsetWithPack,
                         List<QuickSlotSpec> slots, int color, String icon, int drawTicks, String drawAnimation,
                         List<String> drawMuscles, boolean sling) {
        this(id, title, model, binding, offsetWithPack, slots, color, icon, drawTicks, drawAnimation, drawMuscles, sling,
                null);
    }

    public String layer() {
        return binding.getLayer();
    }

    /** 解析 #RRGGBB。 */
    public static int color(String location, String value) {
        if (!value.matches("#[0-9A-Fa-f]{6}")) {
            throw new IllegalArgumentException(location + "：color 必须为 #RRGGBB：" + value);
        }
        return Integer.parseInt(value.substring(1), 16);
    }

    private static void requireFinite(String location, WearableOffset offset) {
        if (!Float.isFinite(offset.getX()) || !Float.isFinite(offset.getY()) || !Float.isFinite(offset.getZ())) {
            throw new IllegalArgumentException(location + "：offset 必须为有限数值");
        }
    }
}

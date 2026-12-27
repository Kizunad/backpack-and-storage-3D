package dev.kizuna.backpack3d.item;

import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotSpec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WearableOffset;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WearableRotation;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WearableSlot;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.BesideSling;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.OtherSide;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.SlingSide;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.HumanoidArm;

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
        WearableRotation rotationWithPack,
        // 同侧垂着斜挎包时改用的偏移和旋转；null 表示不让位。直挂规则没有这一项。
        BesideSling besideSling,
        // 收回动作剪辑 ID，和 stowTicks 一起写；空串表示立刻收回。
        String stowAnimation,
        // 从开始收到东西回到挂件上的基础刻数，素质缩放之前；0 表示立刻收回。
        int stowTicks,
        // 戴在哪条手臂上就用哪条手臂，见 arm()。
        boolean wornUse,
        // 戴在另一侧时改用的声明；null 表示只能戴一侧。
        OtherSide otherSide) {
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
        requireFinite(location, "binding.rotation", rotation);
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
        requireDraw(location, drawTicks, drawAnimation);
        requireStow(location, stowTicks, stowAnimation);
        if (wornUse && (sling || armOf(binding) == null)) {
            throw new IllegalArgumentException(location + "：worn_use 只能写给绑在手臂骨上的挂件：" + binding.getBone());
        }
        if (otherSide != null) {
            requireOtherSide(location, binding, otherSide, wornUse);
            if (sling || besideSling != null) {
                throw new IllegalArgumentException(location + "：other_side 不能和 beside_sling 或直挂规则一起写");
            }
        }
        if (drawMuscles.isEmpty() || new HashSet<>(drawMuscles).size() != drawMuscles.size()
                || drawMuscles.stream().anyMatch(muscle -> !muscle.matches(NAME_PATTERN))) {
            throw new IllegalArgumentException(location + "：draw_muscles 至少一项、不重复、写法合法");
        }
        if (rotationWithPack != null) {
            requireFinite(location, "rotation_with_pack", rotationWithPack);
        }
        if (besideSling != null) {
            if (besideSling.getSide() != SlingSide.SLING_SIDE_LEFT && besideSling.getSide() != SlingSide.SLING_SIDE_RIGHT) {
                throw new IllegalArgumentException(location + "：beside_sling.side 必须为左或右");
            }
            if (!besideSling.hasOffset()) {
                throw new IllegalArgumentException(location + "：beside_sling.offset 必填");
            }
            requireFinite(location, besideSling.getOffset());
            requireFinite(location, "beside_sling.rotation", besideSling.getRotation());
            // 只写一个的也在这里报错：缺的那个是 0 或空串，过不了校验。
            if (besideSling.getDrawTicks() != 0 || !besideSling.getDrawAnimation().isEmpty()) {
                requireDraw(location + " beside_sling", besideSling.getDrawTicks(), besideSling.getDrawAnimation());
            }
            requireStow(location + " beside_sling", besideSling.getStowTicks(), besideSling.getStowAnimation());
        }
        slots = List.copyOf(slots);
        drawMuscles = List.copyOf(drawMuscles);
    }

    /** 没有收回动作、worn_use 和 other_side 的挂件。 */
    public AccessoryType(Identifier id, String title, String model, WearableSlot binding, WearableOffset offsetWithPack,
                         List<QuickSlotSpec> slots, int color, String icon, int drawTicks, String drawAnimation,
                         List<String> drawMuscles, boolean sling, WearableRotation rotationWithPack,
                         BesideSling besideSling) {
        this(id, title, model, binding, offsetWithPack, slots, color, icon, drawTicks, drawAnimation, drawMuscles, sling,
                rotationWithPack, besideSling, "", 0, false, null);
    }

    /** 没有 rotation_with_pack 的挂件（0.1.2 以前的写法）。 */
    public AccessoryType(Identifier id, String title, String model, WearableSlot binding, WearableOffset offsetWithPack,
                         List<QuickSlotSpec> slots, int color, String icon, int drawTicks, String drawAnimation,
                         List<String> drawMuscles, boolean sling) {
        this(id, title, model, binding, offsetWithPack, slots, color, icon, drawTicks, drawAnimation, drawMuscles, sling,
                null, null);
    }

    /** 没有 beside_sling 的挂件和直挂规则。 */
    public AccessoryType(Identifier id, String title, String model, WearableSlot binding, WearableOffset offsetWithPack,
                         List<QuickSlotSpec> slots, int color, String icon, int drawTicks, String drawAnimation,
                         List<String> drawMuscles, boolean sling, WearableRotation rotationWithPack) {
        this(id, title, model, binding, offsetWithPack, slots, color, icon, drawTicks, drawAnimation, drawMuscles, sling,
                rotationWithPack, null);
    }

    public String layer() {
        return binding.getLayer();
    }

    /** slings 里的某一侧垂着斜挎包时，这件挂件该不该让位。 */
    public boolean yields(Set<SlingSide> slings) {
        return besideSling != null && slings.contains(besideSling.getSide());
    }

    /** 能戴的挂件层，清单里先写的在前。 */
    public List<String> layers() {
        return otherSide == null ? List.of(layer()) : List.of(layer(), otherSide.getBinding().getLayer());
    }

    /** 戴在这一层时的声明：自己的层就是自己，另一侧换成 other_side 那一份；两边都不是返回 null。 */
    public AccessoryType on(String layer) {
        if (layer.equals(layer())) {
            return this;
        }
        if (otherSide == null || !layer.equals(otherSide.getBinding().getLayer())) {
            return null;
        }
        // 换过去以后原来那一侧就是它的另一侧，来回换结果不变。
        var back = OtherSide.newBuilder().setBinding(binding).setDrawAnimation(drawAnimation).setDrawTicks(drawTicks)
                .setStowAnimation(stowAnimation).setStowTicks(stowTicks).addAllDrawMuscles(drawMuscles).build();
        List<String> muscles = otherSide.getDrawMusclesCount() == 0 ? drawMuscles : otherSide.getDrawMusclesList();
        return new AccessoryType(id, title, model, otherSide.getBinding(), otherSide.getBinding().getOffset(), slots, color,
                icon, otherSide.getDrawTicks(), otherSide.getDrawAnimation(), muscles, sling, null, null,
                otherSide.getStowAnimation(), otherSide.getStowTicks(), wornUse, back);
    }

    /** worn_use 的挂件戴在哪条手臂上；别的挂件为 null。 */
    public HumanoidArm arm() {
        return wornUse ? armOf(binding) : null;
    }

    /**
     * 动作会被左右镜像（惯用左手）时该给哪段剪辑：另一侧那段镜像过来，正好动的是戴着它的这条手臂。
     * 位置和肌肉仍是这一侧的。没写 other_side 就没有能用的剪辑，返回 null。
     */
    public AccessoryType mirroredClips() {
        if (otherSide == null) {
            return null;
        }
        return new AccessoryType(id, title, model, binding, offsetWithPack, slots, color, icon, otherSide.getDrawTicks(),
                otherSide.getDrawAnimation(), drawMuscles, sling, rotationWithPack, besideSling,
                otherSide.getStowAnimation(), otherSide.getStowTicks(), wornUse, otherSide);
    }

    /** 骨在哪条手臂上；不在手臂上返回 null。 */
    public static HumanoidArm armOf(WearableSlot binding) {
        return switch (AccessoryBones.get(binding.getBone()).part()) {
            case LEFT_ARM -> HumanoidArm.LEFT;
            case RIGHT_ARM -> HumanoidArm.RIGHT;
            default -> null;
        };
    }

    /** 取用、收回时按哪份声明来：让了位的换成 beside_sling 写的那几段，取用没写照自己的，收回没写就立刻收回。 */
    public AccessoryType drawnBeside(Set<SlingSide> slings) {
        if (!yields(slings)) {
            return this;
        }
        boolean own = besideSling.getDrawAnimation().isEmpty();
        if (own && stowTicks == besideSling.getStowTicks() && stowAnimation.equals(besideSling.getStowAnimation())) {
            return this;
        }
        return new AccessoryType(id, title, model, binding, offsetWithPack, slots, color, icon,
                own ? drawTicks : besideSling.getDrawTicks(), own ? drawAnimation : besideSling.getDrawAnimation(),
                drawMuscles, sling, rotationWithPack, besideSling,
                besideSling.getStowAnimation(), besideSling.getStowTicks(), wornUse, otherSide);
    }

    /** 解析 #RRGGBB。 */
    public static int color(String location, String value) {
        if (!value.matches("#[0-9A-Fa-f]{6}")) {
            throw new IllegalArgumentException(location + "：color 必须为 #RRGGBB：" + value);
        }
        return Integer.parseInt(value.substring(1), 16);
    }

    private static void requireOtherSide(String location, WearableSlot binding, OtherSide other, boolean wornUse) {
        String at = location + " other_side";
        WearableSlot there = other.getBinding();
        if (!AccessoryLayers.contains(there.getLayer()) || there.getLayer().equals(binding.getLayer())) {
            throw new IllegalArgumentException(at + "：layer 必须是另一个挂件层：" + there.getLayer());
        }
        if (!AccessoryBones.contains(there.getBone()) || !there.getSegment().isEmpty()) {
            throw new IllegalArgumentException(at + "：binding.bone 必须是挂件骨之一，不写 segment：" + there.getBone());
        }
        requireFinite(at, there.getOffset());
        requireFinite(at, "binding.rotation", there.getRotation());
        requireDraw(at, other.getDrawTicks(), other.getDrawAnimation());
        requireStow(at, other.getStowTicks(), other.getStowAnimation());
        if (wornUse && (armOf(there) == null || armOf(there) == armOf(binding))) {
            throw new IllegalArgumentException(at + "：worn_use 的挂件两侧必须各在一条手臂上：" + there.getBone());
        }
        List<String> muscles = other.getDrawMusclesList();
        if (new HashSet<>(muscles).size() != muscles.size()
                || muscles.stream().anyMatch(muscle -> !muscle.matches(NAME_PATTERN))) {
            throw new IllegalArgumentException(at + "：draw_muscles 不能重复，必须是合法的肌肉 ID：" + muscles);
        }
    }

    private static void requireStow(String location, int ticks, String animation) {
        if (ticks == 0 && animation.isEmpty()) {
            return;
        }
        if (ticks < 1 || ticks > MAX_DRAW_TICKS) {
            throw new IllegalArgumentException(location + "：stow_ticks 必须为 1.." + MAX_DRAW_TICKS + "，和 stow_animation 一起写");
        }
        if (Identifier.tryParse(animation) == null || !animation.contains(":")) {
            throw new IllegalArgumentException(location + "：stow_animation 必须为完整剪辑 ID，和 stow_ticks 一起写");
        }
    }

    private static void requireDraw(String location, int ticks, String animation) {
        if (ticks < 1 || ticks > MAX_DRAW_TICKS) {
            throw new IllegalArgumentException(location + "：draw_ticks 必须为 1.." + MAX_DRAW_TICKS);
        }
        if (Identifier.tryParse(animation) == null || !animation.contains(":")) {
            throw new IllegalArgumentException(location + "：draw_animation 必须为完整剪辑 ID");
        }
    }

    private static void requireFinite(String location, String field, WearableRotation rotation) {
        if (!Float.isFinite(rotation.getX()) || !Float.isFinite(rotation.getY()) || !Float.isFinite(rotation.getZ())) {
            throw new IllegalArgumentException(location + "：" + field + " 必须为有限数值");
        }
    }

    private static void requireFinite(String location, WearableOffset offset) {
        if (!Float.isFinite(offset.getX()) || !Float.isFinite(offset.getY()) || !Float.isFinite(offset.getZ())) {
            throw new IllegalArgumentException(location + "：offset 必须为有限数值");
        }
    }
}

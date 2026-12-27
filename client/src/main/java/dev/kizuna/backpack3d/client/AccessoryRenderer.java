package dev.kizuna.backpack3d.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.kizuna.backpack3d.item.AccessoryBones;
import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.AccessoryLayers;
import dev.kizuna.backpack3d.item.AccessoryType;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WearableRotation;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornModel;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.item.MissingItemModel;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 按权威外观把身上的挂件画在它绑的骨上：登记挂件画清单里的模型（服务端给了可见段就只画那几组），
 * 直挂物品（背上的弓）画物品本身。骨跟着人物这一帧的姿势动，走路、蹲下、挥手、取用动作都跟着。
 */
final class AccessoryRenderer {
    private static final Logger LOG = LoggerFactory.getLogger("backpack_storage_3d");
    private static final float PIXELS_PER_BLOCK = 16;
    // 直挂物品按原版物品模型画，一格见方；背上的弓大约与躯干同高。
    private static final float SLING_ITEM_BLOCKS = 0.9f;
    private final EquipmentAppearances appearances;
    private final Map<String, AccessoryType> types = new HashMap<>();
    private final Set<String> warned = new HashSet<>();

    AccessoryRenderer(EquipmentAppearances appearances) {
        this.appearances = appearances;
    }

    /** matrices 是渲染层收到的人物根矩阵，还没进任何部件。 */
    void render(HumanoidRenderState state, HumanoidModel<?> model, PoseStack matrices, SubmitNodeCollector collector,
                int light) {
        if (state.isInvisible) {
            return;
        }
        var owner = appearances.worn(state);
        if (owner.models().isEmpty()) {
            return;
        }
        int overlay = LivingEntityRenderer.getOverlayCoords(state, 0);
        Map<String, AccessoryType> types = types();
        for (WornModel worn : owner.models()) {
            if (!worn.hasWearableSlot() || !AccessoryLayers.contains(worn.getWearableSlot().getLayer())) {
                continue;
            }
            var slot = worn.getWearableSlot();
            if (!AccessoryBones.contains(slot.getBone())) {
                warnOnce("挂件骨 " + slot.getBone() + " 不认识，跳过绘制 " + worn.getItemType());
                continue;
            }
            var bound = ModelAsset.copy(matrices);
            toBone(bound, state, model, AccessoryBones.get(slot.getBone()));
            var offset = slot.getOffset();
            bound.translate(offset.getX() * PIXELS_PER_BLOCK, offset.getY() * PIXELS_PER_BLOCK,
                    offset.getZ() * PIXELS_PER_BLOCK);
            rotate(bound, slot.getRotation());
            AccessoryType type = types.get(worn.getItemType());
            if (type != null) {
                renderModel(bound, type, worn.getVisibleSegmentsList(), collector, light, overlay);
            } else {
                renderSling(bound, worn.getItemType(), collector, light, overlay, owner.owner().hashCode());
            }
        }
    }

    /** 有附属登记跟骨变换就用它的（带着动作姿态），没有才跟原版部件。 */
    private static void toBone(PoseStack matrices, HumanoidRenderState state, HumanoidModel<?> model,
                               AccessoryBones.Bone bone) {
        var transform = WornPreview.boneTransform();
        if (transform == null) {
            toBone(matrices, model, bone);
            return;
        }
        matrices.mulPose(transform.transform(state, model, bone.name()));
    }

    /**
     * 进到骨枢轴：先套原版部件的变换（已含走路、蹲伏、挥臂），再补骨枢轴相对部件枢轴的差。
     * 之后的单位是模型像素、y 向上，与 Gear 穿搭的刚性绑定同一算法。
     */
    static void toBone(PoseStack matrices, HumanoidModel<?> model, AccessoryBones.Bone bone) {
        part(model, bone.part()).translateAndRotate(matrices);
        float[] pivot = bone.pivot();
        float[] part = bone.partPivot();
        matrices.translate((pivot[0] - part[0]) / PIXELS_PER_BLOCK, (part[1] - pivot[1]) / PIXELS_PER_BLOCK,
                (pivot[2] - part[2]) / PIXELS_PER_BLOCK);
        matrices.scale(1 / PIXELS_PER_BLOCK, -1 / PIXELS_PER_BLOCK, 1 / PIXELS_PER_BLOCK);
    }

    /** 与 Blockbench 相同的 ZYX：顶点先绕 x、再绕 y、最后绕 z。坐标系是骨枢轴下的像素系，y 向上、+x 人物左侧。 */
    static void rotate(PoseStack matrices, WearableRotation rotation) {
        matrices.mulPose(Axis.ZP.rotationDegrees(rotation.getZ()));
        matrices.mulPose(Axis.YP.rotationDegrees(rotation.getY()));
        matrices.mulPose(Axis.XP.rotationDegrees(rotation.getX()));
    }

    private static ModelPart part(HumanoidModel<?> model, AccessoryBones.Part part) {
        return switch (part) {
            case HEAD -> model.head;
            case BODY -> model.body;
            case LEFT_ARM -> model.leftArm;
            case RIGHT_ARM -> model.rightArm;
            case LEFT_LEG -> model.leftLeg;
            case RIGHT_LEG -> model.rightLeg;
        };
    }

    private void renderModel(PoseStack bound, AccessoryType type, List<String> visible,
                             SubmitNodeCollector collector, int light, int overlay) {
        // 每帧重新取资源：F3+T 换了模型不会继续画旧的。
        ModelAsset asset = ModelResources.find(type.model());
        if (asset == null) {
            return;
        }
        if (visible.isEmpty()) {
            asset.render(bound, collector, 0, null, light, overlay);
            return;
        }
        for (String name : visible) {
            if (asset.hasSegment(name)) {
                asset.segment(name).render(bound, collector, 0, null, light, overlay);
            } else {
                warnOnce("挂件模型 " + type.model() + " 没有顶层组 " + name + "（或不是 raw_segments 模式），这一段不画");
            }
        }
    }

    private void renderSling(PoseStack bound, String itemType, SubmitNodeCollector collector, int light,
                             int overlay, int seed) {
        Identifier id = Identifier.tryParse(itemType);
        var item = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        if (item == null) {
            warnOnce("直挂物品 " + itemType + " 本机没有，跳过绘制");
            return;
        }
        // 回到方块单位按原版物品模型画；旁观者只知道物品种类，画默认外观，不带附魔光效与耐久。
        bound.scale(PIXELS_PER_BLOCK * SLING_ITEM_BLOCKS, PIXELS_PER_BLOCK * SLING_ITEM_BLOCKS,
                PIXELS_PER_BLOCK * SLING_ITEM_BLOCKS);
        var client = Minecraft.getInstance();
        var stack = new ItemStack(item);
        Identifier worn = wornModel(id);
        // 有专给身上画的那份定义（多半是立体模型）就用它；没有时 26.2 返回缺失模型，照旧画原来那份。
        if (!(client.getModelManager().getItemModel(worn) instanceof MissingItemModel)) {
            stack.set(DataComponents.ITEM_MODEL, worn);
        }
        var state = new ItemStackRenderState();
        client.getItemModelResolver().updateForTopItem(
                state, stack, ItemDisplayContext.FIXED, client.level, null, seed);
        state.submit(bound, collector, light, overlay, 0);
    }

    /** 直挂物品挂在身上时专用的物品定义：assets/&lt;命名空间&gt;/items/bs3d_worn/&lt;物品路径&gt;.json。 */
    static Identifier wornModel(Identifier item) {
        return item.withPrefix("bs3d_worn/");
    }

    private Map<String, AccessoryType> types() {
        // 登记只增不减，数目没变就用上次的表：一条街几十个人，不值得每人每帧重建。
        var registered = AccessoryItems.types().values();
        if (types.size() != registered.size()) {
            types.clear();
            for (var type : registered) {
                types.put(type.id().toString(), type);
            }
        }
        return types;
    }

    private void warnOnce(String message) {
        if (warned.add(message)) {
            LOG.warn(message);
        }
    }
}

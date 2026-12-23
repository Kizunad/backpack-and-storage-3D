package dev.kizuna.backpack3d.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.kizuna.backpack3d.api.NpcEquipment;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornModel;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 给用玩家身体模型画的生物（剧情人物、路人、掌柜）加上身上装备的渲染层。
 * 渲染器自己在构造时调一次 {@code addLayer(WornLayers.npc(this))}；画什么由 BS3D 和登记进来的附属决定。
 */
public final class WornLayers {
    private static final Logger LOG = LoggerFactory.getLogger("backpack_storage_3d");
    /** 挂件是几个像素的小东西，隔这么远已看不清。单位为格。 */
    static final double ACCESSORY_BLOCKS = 24;
    /** 背包和甲再远也不画。单位为格。 */
    static final double EQUIPMENT_BLOCKS = 48;
    private static final RenderStateDataKey<Worn> WORN = RenderStateDataKey.create(() -> "bs3d npc worn");
    private static final Map<String, Drawer> DRAWERS = new LinkedHashMap<>();
    private static final Set<String> WARNED = new HashSet<>();

    private WornLayers() {}

    /** 这一帧要画在某个人身上的装备；owner 是实体 UUID。 */
    public record Worn(UUID owner, List<WornModel> models) {
        static final Worn NONE = new Worn(new UUID(0, 0), List.of());
    }

    /** 画身上装备的一方。matrices 是人物根矩阵，还没进任何部件；要改就先复制。 */
    @FunctionalInterface
    public interface Drawer {
        void draw(PoseStack matrices, SubmitNodeCollector collector, int light, HumanoidRenderState state,
                  HumanoidModel<?> model, Worn worn);
    }

    /** 附属在客户端初始化时登记自己的画法（例如 Gear 的甲），每个模组一个。 */
    public static void register(String modId, Drawer drawer) {
        Objects.requireNonNull(drawer, "drawer");
        if (DRAWERS.putIfAbsent(Objects.requireNonNull(modId, "modId"), drawer) != null) {
            throw new IllegalStateException(modId + " 已经登记过生物装备的画法");
        }
    }

    /** 加给生物渲染器的层；模型要用玩家的身体尺寸，村民那种厚身体套上会穿模。 */
    public static <S extends HumanoidRenderState, M extends HumanoidModel<S>> RenderLayer<S, M> npc(
            RenderLayerParent<S, M> parent) {
        return new Layer<>(parent);
    }

    /** 快照里带着的生物装备；没穿或离得太远时为 null。 */
    static Worn of(LivingEntityRenderState state) {
        return state.getData(WORN);
    }

    /** 由取快照的钩子调用。 */
    public static void extract(LivingEntity entity, LivingEntityRenderState state) {
        if (entity instanceof Player) {
            return;
        }
        var appearance = NpcEquipment.appearance(entity);
        if (appearance == null) {
            return;
        }
        List<WornModel> models = visible(state.distanceToCameraSq, appearance.models(),
                appearance.withoutAccessories());
        if (!models.isEmpty()) {
            state.setData(WORN, new Worn(entity.getUUID(), models));
        }
    }

    static List<WornModel> visible(double distanceSquared, List<WornModel> all, List<WornModel> withoutAccessories) {
        if (distanceSquared > EQUIPMENT_BLOCKS * EQUIPMENT_BLOCKS) {
            return List.of();
        }
        if (distanceSquared > ACCESSORY_BLOCKS * ACCESSORY_BLOCKS) {
            return withoutAccessories;
        }
        return all;
    }

    private static final class Layer<S extends HumanoidRenderState, M extends HumanoidModel<S>>
            extends RenderLayer<S, M> {
        Layer(RenderLayerParent<S, M> parent) {
            super(parent);
        }

        @Override
        public void submit(PoseStack matrices, SubmitNodeCollector collector, int light, S state, float yRot,
                           float xRot) {
            Worn worn = of(state);
            if (worn == null || state.isInvisible) {
                return;
            }
            for (var entry : DRAWERS.entrySet()) {
                draw(entry.getKey(), entry.getValue(), matrices, collector, light, state, getParentModel(), worn);
            }
        }
    }

    private static void draw(String owner, Drawer drawer, PoseStack matrices, SubmitNodeCollector collector, int light,
                             HumanoidRenderState state, HumanoidModel<?> model, Worn worn) {
        try {
            drawer.draw(matrices, collector, light, state, model, worn);
        } catch (RuntimeException failure) {
            // 正式包里画坏一件只是不画、记一次警告，不能让整个画面崩掉；开发和测试照抛，好当场看见。
            if (FabricLoader.getInstance().isDevelopmentEnvironment()) {
                throw failure;
            }
            if (WARNED.add(owner)) {
                LOG.warn("生物身上的装备画不出来（{}），这一部分不画", owner, failure);
            }
        }
    }
}

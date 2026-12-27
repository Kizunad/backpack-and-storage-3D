package dev.kizuna.backpack3d.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.item.WearableItems;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 绘制权威外观缓存中的已装备容器，不使用本地库存推测其他玩家的装备。
 * 主人开着这只包的界面时（外观里 lid_open），播模型自己的开盖片段并停在开处，界面关了再合上；
 * 没有开合片段的包开不开都画成一样。
 */
final class WorldEquipmentRenderer {
    private static final Logger LOG = LoggerFactory.getLogger("backpack_storage_3d");
    private static final float TICKS_PER_SECOND = 20;
    // 这么久没画到的包（人走出视野、换了包）丢掉它的开合进度，下次从合着开始。
    private static final long STALE_NANOS = 2_000_000_000L;
    private final EquipmentAppearances appearances;
    private final Map<Identifier, ContainerItems.Definition> types = new HashMap<>();
    private final Map<Identifier, WearableItems.Definition> hangs = new HashMap<>();
    private final Map<String, Lid> lids = new HashMap<>();
    private final Set<String> warned = new HashSet<>();
    private final boolean strict = development();

    WorldEquipmentRenderer(EquipmentAppearances appearances) {
        this.appearances = appearances;
        for (var type : ContainerItems.types().values()) {
            types.put(type.id(), type);
        }
        for (var type : WearableItems.types().values()) {
            if (type.waistHang() != null) {
                hangs.put(type.id(), type);
            }
        }
    }

    void render(HumanoidRenderState state, PoseStack body, SubmitNodeCollector collector, int light) {
        // 隐身及旁观者不显示悬空背包；正常人物继承原版的光照、受伤叠色和躯干动作。
        if (state.isInvisible) {
            return;
        }
        var owner = appearances.worn(state);
        var models = owner.models();
        if (models.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        int overlay = LivingEntityRenderer.getOverlayCoords(state, 0);
        for (int index = 0; index < models.size(); index++) {
            var worn = models.get(index);
            var type = types.get(Identifier.tryParse(worn.getItemType()));
            if (type == null || type.mounts().isEmpty()) {
                continue;
            }
            var asset = ModelResources.find(type.model());
            if (asset == null) {
                continue;
            }
            var matrices = ModelAsset.copy(body);
            WornModelTransform.apply(matrices, asset, type, worn.getMount(), worn.getWaistAngleDegrees());
            String key = key(owner.owner(), index, worn.getItemType());
            BagAnimation.Sample pose = pose(key, worn.getLidOpen(), asset, state.ageInTicks, now);
            if (pose == BagAnimation.Sample.CLOSED) {
                asset.render(matrices, collector, 0, null, light, overlay);
                continue;
            }
            var closed = ModelAsset.copy(matrices);
            try {
                asset.render(matrices, collector, pose, null, light, overlay);
            } catch (RuntimeException failure) {
                // 正式包里开盖画坏了就退回合着的样子、记一次警告；开发和测试照抛，好当场看见。
                if (strict) {
                    throw failure;
                }
                if (warned.add(worn.getItemType())) {
                    LOG.warn("身上的 {} 画开盖出错，退回合着的样子", worn.getItemType(), failure);
                }
                lids.remove(key);
                asset.render(closed, collector, 0, null, light, overlay);
            }
        }
        prune(now);
    }

    /** 画挂在腰上的器具。世界和界面预览都走这里；和挂包同一套贴腰变换、跟同一段骨盆。 */
    void renderHangs(HumanoidRenderState state, PoseStack body, SubmitNodeCollector collector, int light) {
        if (hangs.isEmpty() || state.isInvisible) {
            return;
        }
        int overlay = LivingEntityRenderer.getOverlayCoords(state, 0);
        for (var worn : appearances.worn(state).models()) {
            var type = hangs.get(Identifier.tryParse(worn.getItemType()));
            if (type == null) {
                continue;
            }
            var asset = ModelResources.find(worn.getModel().isEmpty() ? type.model() : worn.getModel());
            if (asset == null) {
                continue;
            }
            var matrices = ModelAsset.copy(body);
            WornPreview.applyAttachmentTransforms(matrices, state, worn.getMount());
            WornModelTransform.apply(matrices, asset, WornModelTransform.Fit.WAIST_HANGING, worn.getMount(),
                    worn.getWaistAngleDegrees());
            asset.render(matrices, collector, 0, null, light, overlay);
        }
    }

    /**
     * 推进这只包的开合，返回这一帧的姿态；合着且没在动就是 CLOSED，不占记录。
     * 按人物的 ageInTicks 推进，不按墙钟：同一刻画两遍（录像补帧、镜子）不会快一倍，单机暂停时也停住。
     */
    private BagAnimation.Sample pose(String key, boolean open, ModelAsset asset, float age, long now) {
        var lid = lids.get(key);
        if (lid == null) {
            if (!open) {
                return BagAnimation.Sample.CLOSED;
            }
            lid = new Lid(new BagAnimation(), age, now);
            lids.put(key, lid);
        }
        // 每帧按资源重配时长：F3+T 换了模型立刻用新片段；没有开合片段的时长为 0，姿态等于不动。
        lid.animation.configure(asset);
        if (open) {
            lid.animation.open();
        } else {
            lid.animation.close();
        }
        // 重生后 ageInTicks 从 0 重数，差为负时 advance 按 0 算。
        lid.animation.advance((age - lid.age) / TICKS_PER_SECOND);
        lid.age = age;
        lid.seen = now;
        if (lid.animation.atRest()) {
            lids.remove(key);
            return BagAnimation.Sample.CLOSED;
        }
        return lid.animation.sample();
    }

    private void prune(long now) {
        lids.values().removeIf(lid -> now - lid.seen > STALE_NANOS);
    }

    /** 同一人身上可能挂两只同种的包，按外观里的次序区分；次序变了最多让某只从头再开一次。 */
    private static String key(UUID owner, int index, String itemType) {
        return owner + "|" + index + "|" + itemType;
    }

    private static boolean development() {
        try {
            return FabricLoader.getInstance().isDevelopmentEnvironment();
        } catch (RuntimeException | LinkageError noLoader) {
            return true;
        }
    }

    private static final class Lid {
        private final BagAnimation animation;
        private float age;
        private long seen;

        private Lid(BagAnimation animation, float age, long seen) {
            this.animation = animation;
            this.age = age;
            this.seen = seen;
        }
    }
}

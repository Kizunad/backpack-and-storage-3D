package dev.kizuna.backpack3d.client;

import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.EquipmentAppearance;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornModel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;

/** 连接内的公开外观缓存；实体尚未生成时也可收包，绘制时再核对实体与维度。 */
public final class EquipmentAppearances {
    private final Map<UUID, EquipmentAppearance> players = new HashMap<>();

    public void accept(EquipmentAppearance appearance) {
        // 空 models 是卸装快照；removed 才表示不再跟踪这个玩家。
        UUID player = UUID.fromString(appearance.getPlayerUuid());
        if (appearance.getRemoved()) {
            players.remove(player);
        } else {
            players.put(player, appearance);
        }
    }

    public List<WornModel> models(UUID player, int entityId, String dimension) {
        return current(player, entityId, dimension).getModelsList();
    }

    /** 这只手正用着戴在手臂上的东西，手里不画。 */
    public boolean handHidden(UUID player, int entityId, String dimension, InteractionHand hand) {
        var appearance = current(player, entityId, dimension);
        return hand == InteractionHand.MAIN_HAND ? appearance.getMainHandHidden() : appearance.getOffHandHidden();
    }

    private EquipmentAppearance current(UUID player, int entityId, String dimension) {
        var appearance = players.get(player);
        // 原版实体 ID 会复用，切维度/重生时也不能将旧外观套给新实体。
        if (appearance == null
                || appearance.getEntityId() != entityId
                || !appearance.getDimension().equals(dimension)) {
            return EquipmentAppearance.getDefaultInstance();
        }
        return appearance;
    }

    /**
     * 这份快照的主人身上该画什么：生物的已挂在快照上，玩家的按实体和维度查缓存；没有就是空的，不返回 null。
     * 附属画身上的东西都从这里取，不用分玩家和生物。
     */
    public WornLayers.Worn worn(HumanoidRenderState state) {
        WornLayers.Worn npc = WornLayers.of(state);
        if (npc != null) {
            return npc;
        }
        var level = Minecraft.getInstance().level;
        if (level == null || !(state instanceof AvatarRenderState avatar) || avatar.isSpectator) {
            return WornLayers.Worn.NONE;
        }
        // 渲染快照只带实体 ID；不在世界中的展示用人物（界面自建的快照）没有权威外观。
        var player = level.getEntity(avatar.id);
        if (player == null) {
            return WornLayers.Worn.NONE;
        }
        return new WornLayers.Worn(player.getUUID(),
                models(player.getUUID(), avatar.id, level.dimension().identifier().toString()));
    }

    public void clear() {
        players.clear();
    }
}

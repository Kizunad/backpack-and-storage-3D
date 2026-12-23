package dev.kizuna.backpack3d.api;

import com.google.protobuf.InvalidProtocolBufferException;
import dev.kizuna.backpack3d.item.AccessoryLayers;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.EquipmentAppearance;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornModel;
import io.netty.handler.codec.DecoderException;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * 生物身上看得见的装备，和玩家外观用同一套 {@link WornModel}：只有物品种类、挂点和可见段，不带名字、附魔和容器内容。
 *
 * @param models 全部装备
 * @param withoutAccessories 去掉小挂件以后的，给离得远时画；预先算好，免得每帧筛
 */
public record NpcAppearance(List<WornModel> models, List<WornModel> withoutAccessories) {
    /** 一个生物的外观最多这么多字节，远大于穿满一身，只防坏数据。 */
    private static final int MAX_BYTES = 1 << 16;
    static final StreamCodec<RegistryFriendlyByteBuf, NpcAppearance> STREAM_CODEC = StreamCodec.of(
            (buffer, value) -> ByteBufCodecs.byteArray(MAX_BYTES).encode(buffer, value.bytes()),
            buffer -> read(ByteBufCodecs.byteArray(MAX_BYTES).decode(buffer)));

    public NpcAppearance {
        models = List.copyOf(models);
        withoutAccessories = List.copyOf(withoutAccessories);
    }

    public static NpcAppearance of(List<WornModel> models) {
        return new NpcAppearance(models, models.stream().filter(model -> !accessory(model)).toList());
    }

    private static boolean accessory(WornModel model) {
        return model.hasWearableSlot() && AccessoryLayers.contains(model.getWearableSlot().getLayer());
    }

    byte[] bytes() {
        return EquipmentAppearance.newBuilder().addAllModels(models).build().toByteArray();
    }

    static NpcAppearance read(byte[] bytes) {
        try {
            return of(EquipmentAppearance.parseFrom(bytes).getModelsList());
        } catch (InvalidProtocolBufferException failure) {
            throw new DecoderException("生物装备外观读不出来", failure);
        }
    }
}

package dev.kizuna.backpack3d.protocol;

import static dev.kizuna.inventoryui.protocol.pb.WireProtocol.Direction.CLIENT_TO_SERVER;
import static dev.kizuna.inventoryui.protocol.pb.WireProtocol.Direction.SERVER_TO_CLIENT;

import com.google.protobuf.Message;

import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.BarRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.CancelRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.CloseGroundRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.EquipRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.EquipmentAppearance;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.GroundOpened;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.LidRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.MoveRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.OpenRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Phase;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.State;
import dev.kizuna.inventoryui.protocol.pb.WireProtocol;

import java.util.Map;

/** 两端共享消息标识，公共信封继续使用 Framework wire v2。 */
public final class Messages {
    public static final String MODULE = "bs3d:inventory";
    public static final String OPEN = "bs3d:open";
    public static final String MOVE = "bs3d:move";
    public static final String CANCEL = "bs3d:cancel";
    public static final String STATE = "bs3d:state";
    public static final String EQUIP = "bs3d:equip";
    public static final String APPEARANCE = "bs3d:appearance";
    public static final String GROUND_OPENED = "bs3d:ground_opened";
    public static final String CLOSE_GROUND = "bs3d:close_ground";
    public static final String BAR = "bs3d:bar";
    /** 可选：只让别人看见身上的包开合。两端都不要求对方有，0.1.1.x 的另一端照常握手。 */
    public static final String LID = "bs3d:lid";
    public static final int VERSION = 10;
    public static final int MAX_NBT_MEMORY_BYTES = 262_144;
    public static final int MAX_NBT_BYTES = 16_384;
    public static final int MAX_NBT_DEPTH = 32;
    public static final int MAX_SAVE_BYTES = 196_608;
    public static final int RECEIPT_LIMIT = 128;
    public static final int TICKS_PER_SECOND = 20;
    private static final int RETIRED_ELAPSED_FIELD = 3;
    private static final int RETIRED_DURATION_FIELD = 4;

    public static <T extends Message> T validatePayload(T value) {
        // Protobuf 保留字段以未知字段解码，必须在业务分派前拒绝旧计时和未知阶段。
        if (value instanceof State state) {
            var transfer = state.getTransfer();
            RetiredTiming.validate(transfer, RETIRED_ELAPSED_FIELD, RETIRED_DURATION_FIELD);
            if (transfer.getPhase() == Phase.UNRECOGNIZED) {
                throw new IllegalArgumentException("转移阶段无效");
            }
        }
        return value;
    }

    private Messages() {}

    public static Map<String, WireProtocol.Capability> capabilities() {
        return Map.of(
                OPEN, capability(OpenRequest.getDefaultInstance(), CLIENT_TO_SERVER),
                MOVE, capability(MoveRequest.getDefaultInstance(), CLIENT_TO_SERVER),
                EQUIP, capability(EquipRequest.getDefaultInstance(), CLIENT_TO_SERVER),
                CANCEL, capability(CancelRequest.getDefaultInstance(), CLIENT_TO_SERVER),
                STATE, capability(State.getDefaultInstance(), SERVER_TO_CLIENT),
                APPEARANCE, capability(EquipmentAppearance.getDefaultInstance(), SERVER_TO_CLIENT),
                GROUND_OPENED, capability(GroundOpened.getDefaultInstance(), SERVER_TO_CLIENT),
                CLOSE_GROUND,
                        capability(CloseGroundRequest.getDefaultInstance(), CLIENT_TO_SERVER),
                BAR, capability(BarRequest.getDefaultInstance(), CLIENT_TO_SERVER),
                LID, capability(LidRequest.getDefaultInstance(), CLIENT_TO_SERVER, false));
    }

    /** 这条消息缺了另一端也能握手；新加的消息一律可选，旧版两端照常互连，不涨 VERSION。 */
    public static boolean required(String message) {
        return !LID.equals(message);
    }

    private static WireProtocol.Capability capability(
            Message sample, WireProtocol.Direction direction) {
        return capability(sample, direction, true);
    }

    private static WireProtocol.Capability capability(
            Message sample, WireProtocol.Direction direction, boolean required) {
        // 描述符来自 protoc；调用点显式写出方向，避免用布尔值猜测收发关系。
        String payloadType = sample.getDescriptorForType().getFullName();
        return WireProtocol.Capability.newBuilder()
                .setModule(MODULE)
                .setVersion(VERSION)
                .setRequired(required)
                .setPayloadType(payloadType)
                .setDirection(direction)
                .build();
    }
}

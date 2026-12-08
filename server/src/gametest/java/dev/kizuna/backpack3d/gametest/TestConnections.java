package dev.kizuna.backpack3d.gametest;

import com.google.protobuf.Message;
import dev.kizuna.inventoryui.server.ServerConnection;
import java.lang.reflect.Constructor;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerPlayer;

/** 不经过握手的单模块连接，给直接驱动 VolumeSession 的用例用。 */
final class TestConnections {
    private TestConnections() {}

    /**
     * 上下文固定是这位玩家，所有消息都算已协商；名为 kept 的包收进 sink，别的包丢掉。
     * Framework 的构造器不公开（连接只该由握手产生），这里用反射拿。
     */
    @SuppressWarnings("unchecked")
    static <T extends Message> ServerConnection<ServerPlayer> recording(ServerPlayer player, String kept, List<T> sink)
            throws ReflectiveOperationException {
        Constructor<?> constructor = ServerConnection.class.getDeclaredConstructor(
                String.class, Supplier.class, BiConsumer.class, Predicate.class);
        constructor.setAccessible(true);
        Supplier<ServerPlayer> context = () -> player;
        BiConsumer<String, Message> outbound = (message, value) -> {
            if (message.equals(kept)) {
                sink.add((T) value);
            }
        };
        Predicate<String> supported = message -> true;
        return (ServerConnection<ServerPlayer>) constructor.newInstance(
                UUID.randomUUID().toString(), context, outbound, supported);
    }
}

package dev.kizuna.backpack3d.api;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 挂件外观的可见段：附属按格内物品决定挂件模型画哪几个顶层组（例如剑鞘里是整剑、带裂口的剑还是断剑）。
 * 只在服务端算，结果随外观广播；旁观者的客户端拿不到格内物品的耐久和组件，只照名单画。
 * 模型须是 raw_segments 渲染模式，组名即模型的顶层组名。没登记的挂件整件都画。
 */
public final class AccessoryAppearance {
    private static final Logger LOGGER = LoggerFactory.getLogger("backpack_storage_3d");
    private static final Map<Identifier, Function<List<ItemStack>, List<String>>> RESOLVERS =
            new ConcurrentHashMap<>();

    private AccessoryAppearance() {}

    /**
     * 给一种登记挂件定可见段。入参是按格序排列的格内物品副本，空格为 {@link ItemStack#EMPTY}；
     * 返回要画的顶层组名，返回空表示整件都画。同一种挂件只能登记一次。
     */
    public static void register(Identifier accessoryType, Function<List<ItemStack>, List<String>> segments) {
        Objects.requireNonNull(accessoryType, "accessoryType");
        Objects.requireNonNull(segments, "segments");
        if (RESOLVERS.putIfAbsent(accessoryType, segments) != null) {
            throw new IllegalStateException("挂件可见段已登记过：" + accessoryType);
        }
    }

    /** 外观同步用：算出这件挂件要画的组；没登记、算错或返回空都表示整件画。 */
    public static List<String> segments(Identifier accessoryType, List<ItemStack> contents) {
        var resolver = RESOLVERS.get(accessoryType);
        if (resolver == null) {
            return List.of();
        }
        List<String> copies = null;
        try {
            List<String> result = resolver.apply(contents.stream().map(ItemStack::copy).toList());
            copies = result == null ? List.of() : List.copyOf(result);
        } catch (RuntimeException failure) {
            // 附属的解析器出错不能打断每刻的外观同步；照整件画并记下来。
            LOGGER.error("挂件 {} 的可见段解析出错，照整件画", accessoryType, failure);
            return List.of();
        }
        return copies;
    }

    /** 只给测试用：清掉某种挂件的登记。 */
    static void forget(Identifier accessoryType) {
        RESOLVERS.remove(accessoryType);
    }
}

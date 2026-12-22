package dev.kizuna.backpack3d.server;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 谁正开着身上哪几只容器的界面（容器实例 ID），只用来让别人在世界里看见盖子开合，不授予任何访问权。
 * 由本人的 VolumeSession 写；外观同步每 tick 按 UUID 直取，不为此再扫一遍会话表。
 * 存进来的集合都是不可变副本，外观同步拿它和上次的比 equals 就知道要不要重发。
 */
public final class OpenLids {
    // 背包界面同时最多并排两个内景窗口；留些余量，防客户端乱发把表撑大。
    static final int MAX_OPEN = 8;
    private static final Map<UUID, Set<String>> OPEN = new HashMap<>();

    private OpenLids() {}

    /** 这名玩家此刻开着的身上容器；没有为空集。 */
    public static Set<String> of(UUID player) {
        return OPEN.getOrDefault(player, Set.of());
    }

    /**
     * 按一次开合请求改这名玩家的记录。worn 是他此刻身上的根容器 ID：不在身上的（地面包、收在别的包里的）不记。
     * id 为空且 open 为 false 是全部合上。返回记录是否变了。
     */
    static boolean apply(UUID player, String id, boolean open, Set<String> worn) {
        Set<String> before = of(player);
        var after = new LinkedHashSet<>(before);
        if (id.isEmpty()) {
            if (open) {
                return false;
            }
            after.clear();
        } else if (open) {
            if (!worn.contains(id) || after.size() >= MAX_OPEN) {
                return false;
            }
            after.add(id);
        } else {
            after.remove(id);
        }
        // 已经卸下的容器顺手清掉，留着会在重新穿上时误画成开着。
        after.retainAll(worn);
        if (after.equals(before)) {
            return false;
        }
        if (after.isEmpty()) {
            OPEN.remove(player);
        } else {
            OPEN.put(player, Set.copyOf(after));
        }
        return true;
    }

    /** 下线、死亡、换维度：一律当合上。 */
    static void clear(UUID player) {
        OPEN.remove(player);
    }
}

package dev.kizuna.backpack3d.server;

import dev.kizuna.backpack3d.item.SlingRules;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

/** 直挂规则展开成「物品 ID → 挂件层」，随快照发给客户端选落点；规则重载后重算一次。 */
final class SlingLayers {
    private static List<SlingRules.Rule> computedFor = List.of();
    private static Map<String, String> layers = Map.of();

    private SlingLayers() {}

    static synchronized Map<String, String> current() {
        List<SlingRules.Rule> rules = SlingRules.rules();
        if (rules == computedFor) {
            return layers;
        }
        var next = new LinkedHashMap<String, String>();
        for (var item : BuiltInRegistries.ITEM) {
            var type = SlingRules.match(new ItemStack(item));
            if (type != null) {
                next.put(BuiltInRegistries.ITEM.getKey(item).toString(), type.layer());
            }
        }
        computedFor = rules;
        layers = Map.copyOf(next);
        return layers;
    }
}

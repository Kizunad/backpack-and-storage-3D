package dev.kizuna.backpack3d.api;

import dev.kizuna.backpack3d.item.WearableItems;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * 腰挂穿戴物按自身状态换一个模型画（例如熔炉点着时换成炉口发亮的那个）。换用的模型写在清单的 variants 里。
 * 只在服务端算，结果随外观广播；旁观者拿到的只有模型 ID，看不到物品里装了什么。
 */
public final class WearableModels {
    private static final Map<Identifier, Rule> RULES = new ConcurrentHashMap<>();

    private WearableModels() {}

    /**
     * 物品登记之后、服务器开始前调用，同一类型只能登记一次。
     *
     * @param model 清单里给这种物品写的 variants 之一
     * @param when 只读传入的栈，返回 true 时改画 model
     */
    public static void register(Identifier type, Identifier model, Predicate<ItemStack> when) {
        Objects.requireNonNull(when, "when");
        var definition = WearableItems.types().values().stream()
                .filter(value -> value.id().equals(type))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未注册的穿戴物品：" + type));
        if (definition.waistHang() == null || !definition.variants().contains(model.toString())) {
            throw new IllegalArgumentException("清单没有给 " + type + " 写这个换用模型：" + model);
        }
        if (RULES.putIfAbsent(type, new Rule(model.toString(), when)) != null) {
            throw new IllegalStateException("穿戴物的换用模型已登记过：" + type);
        }
    }

    /** 外观同步用；照清单里的 model 画时返回空串。 */
    public static String variant(Identifier type, ItemStack stack) {
        Rule rule = RULES.get(type);
        return rule != null && rule.when().test(stack) ? rule.model() : "";
    }

    private record Rule(String model, Predicate<ItemStack> when) {}
}

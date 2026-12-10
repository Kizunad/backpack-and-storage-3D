package dev.kizuna.backpack3d.item;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * 由主人附属接管穿脱的穿戴物（比如医疗附属的夹板、绷带）。登记了的类型：
 * <ul>
 *   <li>玩家不能自己穿：拖到人物模型、光标穿戴一律拒绝，只能由附属在服务端经
 *       {@code InventoryAccess.wear} 穿上（同一套占层和互斥校验）；</li>
 *   <li>穿在身上时只能经「脱掉」列表取回原版背包，不能拖进容器、拿到光标上；</li>
 *   <li>取下时由 {@link Handler#takenOff} 决定放回背包的东西，空栈表示用掉了、不放回；</li>
 *   <li>{@link Handler#warning} 给出时，「脱掉」列表先显示那句话，再点一次才取下。</li>
 * </ul>
 * 两个方法都只读传入的栈、不能有副作用；取下的后果由附属在 {@code WearableEquipment.CHANGED} 里按真实穿戴状态处理。
 */
public final class WearableRemoval {
    private static final Map<Identifier, Handler> HANDLERS = new ConcurrentHashMap<>();

    private WearableRemoval() {}

    /** 在物品登记之后、服务器开始前调用；同一类型只能登记一次。 */
    public static void register(Identifier type, Handler handler) {
        if (HANDLERS.putIfAbsent(type, handler) != null) {
            throw new IllegalArgumentException("穿戴物的取下处理重复登记：" + type);
        }
    }

    /** 没登记或不是穿戴物时为 null。 */
    public static Handler handler(ItemStack stack) {
        var type = WearableItems.definition(stack);
        return type == null ? null : HANDLERS.get(type.id());
    }

    public static boolean managed(ItemStack stack) {
        return handler(stack) != null;
    }

    public interface Handler {
        /** 取下前要先给玩家看的话；不用提示时返回 null。 */
        Warning warning(ItemStack worn);

        /** 取下后放回原版背包的东西：普通物品（不能是 BS3D 容器、穿戴物或挂件），空栈表示不放回。 */
        ItemStack takenOff(ItemStack worn);
    }

    /**
     * @param translationKey 提示文字的翻译键，客户端照本地语言显示
     * @param untilGameTime 世界游戏刻；到了这一刻（含）以后不再提示，传 {@link Long#MAX_VALUE} 表示一直提示
     */
    public record Warning(String translationKey, long untilGameTime) {
        public Warning {
            if (translationKey.isBlank()) {
                throw new IllegalArgumentException("取下提示必须有翻译键");
            }
        }
    }
}

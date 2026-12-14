package dev.kizuna.backpack3d.client;

import java.util.function.BiFunction;
import net.minecraft.locale.Language;
import net.minecraft.resources.Identifier;

/**
 * 装备、容器、挂件在界面上的名称：服务端发来物品类型 ID 和目录 title，客户端先查物品自己的
 * 语言键 item.&lt;命名空间&gt;.&lt;路径&gt;，缺键时原样显示 title。各附属 zh_cn 的物品名与 title 相同，中文画面不变。
 */
public final class ItemTitles {
    private ItemTitles() {
    }

    public static String of(String itemType, String title) {
        return of(itemType, title, Language.getInstance()::getOrDefault);
    }

    /** 查语言的办法由调用方给：(键, 回落) → 文字；单测用固定表。 */
    static String of(String itemType, String title, BiFunction<String, String, String> language) {
        if (itemType == null || itemType.isEmpty()) {
            return title;
        }
        Identifier id = Identifier.tryParse(itemType);
        if (id == null) {
            return title;
        }
        return language.apply(key(id), title);
    }

    static String key(Identifier id) {
        // 与原版 Util.makeDescriptionId("item", id) 相同：路径里的斜杠换成点。
        return "item." + id.getNamespace() + "." + id.getPath().replace('/', '.');
    }
}

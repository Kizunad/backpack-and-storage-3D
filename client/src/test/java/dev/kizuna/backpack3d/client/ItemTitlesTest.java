package dev.kizuna.backpack3d.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

class ItemTitlesTest {
    private static final Map<String, String> ENGLISH = Map.of(
            "item.meridian_medical.worn_cloth_strip_head", "Cloth Strip on head",
            "item.demo.deep.pouch", "Deep Pouch");
    private static final BiFunction<String, String, String> LANGUAGE = ENGLISH::getOrDefault;

    @Test
    void itemTypeUsesTheItemsOwnLanguageKey() {
        assertEquals("Cloth Strip on head",
                ItemTitles.of("meridian_medical:worn_cloth_strip_head", "布条（头部）", LANGUAGE));
        // 路径里的斜杠和原版物品键一样换成点。
        assertEquals("Deep Pouch", ItemTitles.of("demo:deep/pouch", "深袋", LANGUAGE));
    }

    @Test
    void missingKeyOrTypeFallsBackToTheCatalogTitle() {
        assertEquals("夹板（左前臂）", ItemTitles.of("meridian_medical:worn_splint_left_forearm", "夹板（左前臂）", LANGUAGE));
        // 旧服务端不发 item_type：照旧显示 title。
        assertEquals("草药袋", ItemTitles.of("", "草药袋", LANGUAGE));
        assertEquals("草药袋", ItemTitles.of("not a valid id", "草药袋", LANGUAGE));
    }
}

package dev.kizuna.backpack3d.item;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** 衣裳三层有自己的中文名，和甲层、披风都能同穿，同层仍只容一件。 */
class WearableLayersTest {
    private static final List<String> CLOTHES =
            List.of(WearableLayers.CLOTH_BODY, WearableLayers.CLOTH_LEGS, WearableLayers.BELT);

    @Test
    void clothesHaveReadableNames() {
        assertEquals(List.of("上衣", "下裳", "腰带"), CLOTHES.stream().map(WearableLayers::label).toList());
    }

    @Test
    void clothesGoUnderArmorButNotTwoInOneLayer() {
        var others = List.of(WearableLayers.ARMOR_BODY, WearableLayers.ARMOR_LEGS, WearableLayers.ARMOR_ARMS, "cape");
        for (String cloth : CLOTHES) {
            assertTrue(WearableLayers.conflicts(cloth, cloth), cloth);
            assertFalse(AccessoryLayers.contains(cloth), cloth + " 不能同时是挂件层");
            for (String other : others) {
                assertFalse(WearableLayers.conflicts(cloth, other), cloth + " / " + other);
            }
        }
    }
}

package dev.kizuna.backpack3d.client;

import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.kizuna.backpack3d.protocol.Volumes;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class InteriorRotationTest {
    @ParameterizedTest
    @ValueSource(ints = {-12, 12})
    void horizontalDragMovesTheFrontOfTheInteriorInTheSameScreenDirection(int dragX) {
        var interior = new InteriorRenderer();
        var bounds = new InteriorRenderer.Rect(0, 0, 200, 200);
        var size = Volumes.size(2, 2, 2);
        // 以容器中心为原点，跟踪朝向玩家的一面。
        float before = interior.sceneTransform(bounds, size).project(0, 0, 1).x;

        interior.rotate(dragX, 0);

        float after = interior.sceneTransform(bounds, size).project(0, 0, 1).x;
        assertTrue(dragX > 0 ? after > before : after < before,
                () -> "拖动 " + dragX + "，正面 X 坐标从 " + before + " 变为 " + after);
    }
}

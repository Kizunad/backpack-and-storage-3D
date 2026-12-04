package dev.kizuna.backpack3d.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.kizuna.backpack3d.protocol.Volumes;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class InteriorRotationTest {
    @AfterEach
    void restoreDefault() {
        DragDirection.use(DragDirection.DEFAULT);
    }

    @ParameterizedTest
    @CsvSource({"FOLLOW, -12", "FOLLOW, 12", "REVERSE, -12", "REVERSE, 12"})
    void horizontalDragMovesTheFrontOfTheInteriorAsTheSettingSays(DragDirection.Mode mode, int dragX) {
        DragDirection.use(mode);
        var interior = new InteriorRenderer();
        var bounds = new InteriorRenderer.Rect(0, 0, 200, 200);
        var size = Volumes.size(2, 2, 2);
        // 以容器中心为原点，跟踪朝向玩家的一面。
        float before = interior.sceneTransform(bounds, size).project(0, 0, 1).x;

        interior.rotate(dragX, 0);

        float after = interior.sceneTransform(bounds, size).project(0, 0, 1).x;
        // 跟随：正面与鼠标同向移动；反向：正面与鼠标反向移动。
        boolean sameWay = dragX > 0 ? after > before : after < before;
        assertTrue(mode == DragDirection.Mode.FOLLOW ? sameWay : !sameWay && after != before,
                () -> mode + " 下拖动 " + dragX + "，正面 X 坐标从 " + before + " 变为 " + after);
    }

    @ParameterizedTest
    @ValueSource(strings = {"FOLLOW", "REVERSE"})
    void verticalDragIgnoresTheHorizontalSetting(DragDirection.Mode mode) {
        DragDirection.use(DragDirection.Mode.FOLLOW);
        var reference = new InteriorRenderer();
        reference.rotate(0, 15);
        DragDirection.use(mode);
        var interior = new InteriorRenderer();
        interior.rotate(0, 15);
        var bounds = new InteriorRenderer.Rect(0, 0, 200, 200);
        var size = Volumes.size(2, 2, 2);
        assertEquals(
                reference.sceneTransform(bounds, size).project(0, 1, 0).y,
                interior.sceneTransform(bounds, size).project(0, 1, 0).y,
                1e-4);
    }
}

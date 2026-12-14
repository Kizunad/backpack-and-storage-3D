package dev.kizuna.backpack3d.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class EquipmentMenuTextTest {
    @Test
    void englishWarningBreaksBetweenWords() {
        assertEquals(List.of("Removing now ends faster", "health recovery."),
                EquipmentMenu.statusLines("Removing now ends faster health recovery.", 30, String::length));
    }

    @Test
    void emptyStatusStillTakesOneLine() {
        assertEquals(List.of(""), EquipmentMenu.statusLines("", 30, String::length));
    }

    @Test
    void longRowLabelKeepsTheWholeName() {
        assertEquals(List.of("Click again to remove Splint", "on left forearm"),
                EquipmentMenu.labelLines("Click again to remove Splint on left forearm", 30, String::length));
    }

    @Test
    void shortRowLabelStaysOnOneLine() {
        assertEquals(List.of("脱掉 夹板（左前臂）"),
                EquipmentMenu.labelLines("脱掉 夹板（左前臂）", 22, String::length));
    }

    @Test
    void rowLabelNeverNeedsMoreThanTheRowHeight() {
        assertEquals(2, EquipmentMenu.labelLines("one two three four five six", 5, String::length).size());
    }

    @Test
    void panelNeverRunsPastItsArea() {
        // 区域高 172（简化视图里到原版格子上沿为止），标题一行、底行折两行：面板连同上下边距不超过 172。
        int rows = EquipmentMenu.rows(172, 2);
        assertEquals(4, rows);
        assertEquals(true, 8 + (1 + rows + 2) * 20 <= 172);
    }

    @Test
    void fullScreenKeepsEightRows() {
        assertEquals(8, EquipmentMenu.rows(232, 1));
    }

    @Test
    void tinyAreaStillShowsOneRow() {
        assertEquals(1, EquipmentMenu.rows(40, 3));
    }
}

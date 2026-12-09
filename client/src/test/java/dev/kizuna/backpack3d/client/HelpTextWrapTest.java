package dev.kizuna.backpack3d.client;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class HelpTextWrapTest {
    @Test
    void chineseBreaksBetweenAnyTwoCharacters() {
        assertEquals(List.of("一二三四", "五六七八", "九十"), wrap("一二三四五六七八九十", 4));
    }

    @Test
    void lineKeepsFillingPastASpaceInsteadOfBreakingThere() {
        // 原版在「按」后面的空格处断，上一行只剩半截。
        assertEquals(List.of("拿着背包按 Shift+右键", "能放到地上"), wrap("拿着背包按 Shift+右键能放到地上", 14));
    }

    @Test
    void latinWordsAndKeyCombosStayWhole() {
        assertEquals(List.of("按", "B+左键"), wrap("按 B+左键", 4));
        assertEquals(List.of("hold Shift", "to reverse"), wrap("hold Shift to reverse", 10));
    }

    @Test
    void punctuationNeverStartsALine() {
        assertEquals(List.of("一二三", "四，五六"), wrap("一二三四，五六", 4));
    }

    @Test
    void wordWiderThanALineIsSplitNotLost() {
        assertEquals(List.of("conf", "ig.t", "oml"), wrap("config.toml", 4));
    }

    @Test
    void everyWidthKeepsAllTheTextAndNoLineIsTooWide() {
        String text = "旋转键去 config/bs3d/config.toml 的 controls 表里改，改完按 F3+T 重载；开背包的键在游戏设置里改。";
        for (int width = 1; width <= text.length(); width++) {
            List<String> lines = wrap(text, width);
            assertEquals(text.replace(" ", ""), String.join("", lines).replace(" ", ""));
            int limit = width;
            assertTrue(lines.stream().allMatch(line -> line.length() <= limit));
        }
    }

    private static List<String> wrap(String text, int maxWidth) {
        // 每个字算一格宽。
        return HelpTextWrap.wrap(text, maxWidth, String::length);
    }
}

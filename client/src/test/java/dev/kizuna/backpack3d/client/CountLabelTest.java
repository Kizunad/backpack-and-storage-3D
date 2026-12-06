package dev.kizuna.backpack3d.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.kizuna.inventoryui.theme.BuiltinThemes;
import dev.kizuna.inventoryui.theme.ThemeTokens;
import java.util.List;
import org.junit.jupiter.api.Test;

final class CountLabelTest {
    @Test
    void lightTextKeepsItsShadowAndDarkTextDropsIt() {
        assertTrue(CountLabel.shadowed(0xFFFFFFFF));
        assertTrue(CountLabel.shadowed(0xFFE8E0D0));
        assertFalse(CountLabel.shadowed(0xFF000000));
        assertFalse(CountLabel.shadowed(0xFF2A2622));
    }

    @Test
    void alphaDoesNotCount() {
        assertEquals(CountLabel.shadowed(0xFF2A2622), CountLabel.shadowed(0x802A2622));
        assertEquals(CountLabel.shadowed(0xFFE8E0D0), CountLabel.shadowed(0x00E8E0D0));
    }

    @Test
    void onlyTheLightBuiltinThemesDropTheShadow() {
        // 浅底、文字色是深色的两套：宣纸、浅色。
        for (var theme : List.of(BuiltinThemes.XUAN_PAPER, BuiltinThemes.LIGHT)) {
            assertFalse(CountLabel.shadowed(BuiltinThemes.color(theme, ThemeTokens.TEXT)), theme.toString());
        }
        for (var theme : List.of(
                BuiltinThemes.GLASS, BuiltinThemes.INK_JADE, BuiltinThemes.XUAN_HUANG, BuiltinThemes.DARK)) {
            assertTrue(CountLabel.shadowed(BuiltinThemes.color(theme, ThemeTokens.TEXT)), theme.toString());
        }
    }
}

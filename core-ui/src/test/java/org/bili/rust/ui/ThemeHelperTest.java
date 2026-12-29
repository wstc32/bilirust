package org.bili.rust.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ThemeHelperTest {
    @Test
    public void allPalettesMeetWcagAaHeaderContrast() {
        for (ThemeHelper.Palette p : ThemeHelper.PALETTES) {
            double ratio = ThemeHelper.contrastRatio(p.headerFg, p.headerBg);
            assertTrue(
                    "Palette " + p.name + " header contrast " + ratio + " < 4.5",
                    ratio >= 4.5);
        }
    }

    @Test
    public void contrastOnColorPicksLegibleForeground() {
        assertEquals(0xFF18191C, ThemeHelper.contrastOnColor(0xFFFFFFFF));
        assertEquals(0xFF18191C, ThemeHelper.contrastOnColor(0xFFFBC02D));
        assertEquals(0xFF18191C, ThemeHelper.contrastOnColor(0xFF8BC34A));
        assertEquals(0xFFFFFFFF, ThemeHelper.contrastOnColor(0xFF18181D));
        assertEquals(0xFFFFFFFF, ThemeHelper.contrastOnColor(0xFF8E24AA));
        assertEquals(0xFFFFFFFF, ThemeHelper.contrastOnColor(0xFFD4346B));
    }

    @Test
    public void contrastRatioMatchesKnownExtremes() {
        double bw = ThemeHelper.contrastRatio(0xFF000000, 0xFFFFFFFF);
        assertTrue("Expected ~21:1, got " + bw, bw > 20.9 && bw <= 21.01);
        double same = ThemeHelper.contrastRatio(0xFF8E24AA, 0xFF8E24AA);
        assertEquals(1.0, same, 1e-6);
    }
}

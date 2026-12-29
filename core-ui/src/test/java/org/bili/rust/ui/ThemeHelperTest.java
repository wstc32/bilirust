package org.bili.rust.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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

    @Test
    public void allPalettesMineCardTopColorHasAaContrast() {
        for (ThemeHelper.Palette p : ThemeHelper.PALETTES) {
            int topLight = ThemeHelper.mineCardTopColor(p);
            int fgLight = ThemeHelper.contrastOnColor(topLight);
            int subLight = ThemeHelper.secondaryOnColor(topLight);
            assertTrue(
                    "Palette " + p.name + " mine primary contrast < 4.5",
                    ThemeHelper.contrastRatio(fgLight, topLight) >= 4.5);
            assertTrue(
                    "Palette " + p.name + " mine secondary contrast < 4.5",
                    ThemeHelper.contrastRatio(subLight, topLight) >= 4.5);

            ThemeHelper.Palette night = new ThemeHelper.Palette(
                    p.id, p.name, p.accentColor, 0xFF18181D, 0xFFF4F4F5, true, p.badgeText);
            int topNight = ThemeHelper.mineCardTopColor(night);
            int fgNight = ThemeHelper.contrastOnColor(topNight);
            int subNight = ThemeHelper.secondaryOnColor(topNight);
            assertTrue(
                    "Palette " + p.name + " (night) mine primary contrast < 4.5",
                    ThemeHelper.contrastRatio(fgNight, topNight) >= 4.5);
            assertTrue(
                    "Palette " + p.name + " (night) mine secondary contrast < 4.5",
                    ThemeHelper.contrastRatio(subNight, topNight) >= 4.5);
        }
    }

    @Test
    public void secondaryOnColorAlwaysMeetsWcagAa() {
        for (ThemeHelper.Palette p : ThemeHelper.PALETTES) {
            int sub = ThemeHelper.secondaryOnColor(p.headerBg);
            double ratio = ThemeHelper.contrastRatio(sub, p.headerBg);
            assertTrue(
                    "Palette " + p.name + " secondary header contrast " + ratio + " < 4.5",
                    ratio >= 4.5);
        }
    }

    @Test
    public void isLightBackgroundMatchesStatusBarPolarity() {
        assertTrue(ThemeHelper.isLightBackground(ThemeHelper.paletteById(0).headerBg)); // 简洁白
        assertFalse(ThemeHelper.isLightBackground(ThemeHelper.paletteById(1).headerBg)); // 少女粉
        assertFalse(ThemeHelper.isLightBackground(ThemeHelper.paletteById(2).headerBg)); // 主题黑
        assertFalse(ThemeHelper.isLightBackground(ThemeHelper.paletteById(3).headerBg)); // 高能红
        assertTrue(ThemeHelper.isLightBackground(ThemeHelper.paletteById(4).headerBg)); // 咸蛋黄
        assertTrue(ThemeHelper.isLightBackground(ThemeHelper.paletteById(5).headerBg)); // 早苗绿
        assertFalse(ThemeHelper.isLightBackground(ThemeHelper.paletteById(6).headerBg)); // 宝石蓝
        assertFalse(ThemeHelper.isLightBackground(ThemeHelper.paletteById(7).headerBg)); // 罗兰紫

        // Mine card top on daylight Gem Blue is a light pastel tint -> dark status bar icons
        assertTrue(ThemeHelper.isLightBackground(
                ThemeHelper.mineCardTopColor(ThemeHelper.paletteById(6))));
        // Mine card top on night theme is dark -> light status bar icons
        assertFalse(ThemeHelper.isLightBackground(
                ThemeHelper.mineCardTopColor(ThemeHelper.paletteById(2))));
    }
}

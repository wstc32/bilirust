package org.bili.rust.ui;

import org.bili.rust.bridge.BiliModels;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class SplashLogicTest {

    @Test
    public void clampDurationMs_respectsBoundsAndDefault() {
        assertEquals(SplashLogic.DEFAULT_DURATION_MS, SplashLogic.clampDurationMs(0));
        assertEquals(SplashLogic.DEFAULT_DURATION_MS, SplashLogic.clampDurationMs(-2));
        assertEquals(SplashLogic.MIN_DURATION_MS, SplashLogic.clampDurationMs(1));
        assertEquals(3000, SplashLogic.clampDurationMs(3));
        assertEquals(SplashLogic.MAX_DURATION_MS, SplashLogic.clampDurationMs(9));
    }

    @Test
    public void sanitizeSelectedIds_dropsLegacyPresetsAndKeepsValid() {
        Set<String> raw = new LinkedHashSet<>(Arrays.asList(
                "off_13th", "vip_wish1", "official:34", "official:bad", "file:/data/a.jpg", " ", ""));
        Set<String> cleaned = SplashLogic.sanitizeSelectedIds(raw);
        assertEquals(2, cleaned.size());
        assertTrue(cleaned.contains("official:34"));
        assertTrue(cleaned.contains("file:/data/a.jpg"));
        assertFalse(cleaned.contains("off_13th"));
        assertFalse(cleaned.contains("vip_wish1"));
    }

    @Test
    public void isWithinValidityWindow_checksOpenAndClosedBounds() {
        assertTrue(SplashLogic.isWithinValidityWindow(0, 0, 1000));
        assertTrue(SplashLogic.isWithinValidityWindow(500, 1500, 1000));
        assertFalse(SplashLogic.isWithinValidityWindow(1200, 1500, 1000));
        assertFalse(SplashLogic.isWithinValidityWindow(500, 900, 1000));
    }

    @Test
    public void chooseColdStartItem_prioritizesEasterEggThenSelectedThenOfficialThenFallback() {
        BiliModels.SplashBundle bundle = new BiliModels.SplashBundle();
        BiliModels.SplashItem brand = new BiliModels.SplashItem();
        brand.id = 10;
        brand.title = "BW 2020";
        bundle.items.add(brand);

        BiliModels.SplashItem egg = new BiliModels.SplashItem();
        egg.id = 34;
        egg.title = "元旦";
        egg.beginTime = 900;
        egg.endTime = 1100;
        egg.isEasterEgg = true;
        bundle.items.add(egg);
        bundle.selectedEasterEgg = egg;

        SplashLogic.FileChecker allCached = key -> "/cache/" + key.replace(':', '_');
        SplashLogic.ColdStartChoice pickedEgg = SplashLogic.chooseColdStartItem(
                bundle, Collections.singleton("official:10"), 1000, allCached, new Random(1));
        assertNotNull(pickedEgg);
        assertEquals("official:34", pickedEgg.key);

        // Expired easter egg falls back to user-selected cached item.
        SplashLogic.ColdStartChoice pickedSelected = SplashLogic.chooseColdStartItem(
                bundle, Collections.singleton("official:10"), 2000, allCached, new Random(1));
        assertNotNull(pickedSelected);
        assertEquals("official:10", pickedSelected.key);

        // Empty selection falls back to any valid cached official item.
        SplashLogic.ColdStartChoice pickedAny = SplashLogic.chooseColdStartItem(
                bundle, Collections.emptySet(), 2000, allCached, new Random(1));
        assertNotNull(pickedAny);
        assertEquals("official:10", pickedAny.key);

        // Nothing cached -> null (brand fallback).
        SplashLogic.ColdStartChoice none = SplashLogic.chooseColdStartItem(
                bundle, Collections.emptySet(), 2000, key -> null, new Random(1));
        assertNull(none);
    }

    @Test
    public void formatSettingsSummary_matchesBehavior() {
        assertEquals("已关闭", SplashLogic.formatSettingsSummary(false, 3));
        assertEquals("已开启 · 自动官方开屏", SplashLogic.formatSettingsSummary(true, 0));
        assertEquals("已开启 · 2 张", SplashLogic.formatSettingsSummary(true, 2));
    }
}

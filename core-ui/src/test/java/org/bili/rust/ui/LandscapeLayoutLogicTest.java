package org.bili.rust.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class LandscapeLayoutLogicTest {

    @Test
    public void narrowPhoneScreensKeepZeroExtraPaddingAndSingleColumn() {
        assertFalse(LandscapeLayoutLogic.isWideScreen(390f));
        assertFalse(LandscapeLayoutLogic.isLandscapeTablet(560f, 360f));
        assertEquals(16, LandscapeLayoutLogic.centeredSidePaddingDp(390f, 760, 16));
        assertEquals(0, LandscapeLayoutLogic.centeredSidePaddingDp(412f, 840, 0));
        assertEquals(1, LandscapeLayoutLogic.mineLibraryColumns(390f));
        assertEquals(1, LandscapeLayoutLogic.mineActionColumns(390f));
        assertEquals(1, LandscapeLayoutLogic.upSpaceGridColumns(360f));
    }

    @Test
    public void wideLandscapeTabletsCenterContentColumns() {
        assertTrue(LandscapeLayoutLogic.isWideScreen(960f));
        assertTrue(LandscapeLayoutLogic.isLandscapeTablet(960f, 600f));
        assertFalse(LandscapeLayoutLogic.isLandscapeTablet(600f, 960f));

        // 960dp tablet with 760dp reader max width -> 100dp each side
        assertEquals(100, LandscapeLayoutLogic.centeredSidePaddingDp(960f, 760, 16));
        // 1280dp tablet with 840dp form/mine max width -> 220dp each side
        assertEquals(220, LandscapeLayoutLogic.centeredSidePaddingDp(1280f, 840, 24));
        // 876dp content width (960 - 84 sidebar) with 840dp mine max width -> min 24dp
        assertEquals(24, LandscapeLayoutLogic.centeredSidePaddingDp(876f, 840, 24));
        // 960dp tablet with 460dp QR card -> 250dp each side
        assertEquals(250, LandscapeLayoutLogic.centeredSidePaddingDp(960f, 460, 24));
    }

    @Test
    public void dialogWidthsAndHeightsClampCleanly() {
        assertEquals(359, LandscapeLayoutLogic.dialogWidthDp(390f, 580, 0.92f));
        assertEquals(580, LandscapeLayoutLogic.dialogWidthDp(960f, 580, 0.92f));
        assertEquals(760, LandscapeLayoutLogic.dialogWidthDp(1280f, 760, 0.94f));
        assertEquals(546, LandscapeLayoutLogic.dialogWidthDp(620f, 760, 0.94f));
        assertEquals(510, LandscapeLayoutLogic.dialogMaxHeightDp(600f, 0.85f));
    }

    @Test
    public void multiColumnThresholdsForMineAndUpSpace() {
        assertEquals(1, LandscapeLayoutLogic.mineLibraryColumns(600f));
        assertEquals(2, LandscapeLayoutLogic.mineLibraryColumns(640f));
        assertEquals(2, LandscapeLayoutLogic.mineLibraryColumns(876f));
        assertEquals(2, LandscapeLayoutLogic.mineActionColumns(876f));
        assertEquals(1, LandscapeLayoutLogic.upSpaceGridColumns(500f));
        assertEquals(2, LandscapeLayoutLogic.upSpaceGridColumns(760f));
    }

    @Test
    public void shortLandscapeDetectionExcludesPortraitTabletAndTv() {
        assertTrue(LandscapeLayoutLogic.isShortLandscape(800f, 360f));
        assertTrue(LandscapeLayoutLogic.isShortLandscape(640f, 360f));
        assertFalse(LandscapeLayoutLogic.isShortLandscape(390f, 844f));
        assertFalse(LandscapeLayoutLogic.isShortLandscape(560f, 360f));
        assertFalse(LandscapeLayoutLogic.isShortLandscape(960f, 600f));
        assertFalse(LandscapeLayoutLogic.isShortLandscape(960f, 540f));
        assertFalse(LandscapeLayoutLogic.isShortLandscape(800f, 0f));
    }

    @Test
    public void phoneLandscapeColumnsAndExplicitOverrides() {
        assertEquals(2, LandscapeLayoutLogic.phoneLandscapeColumns(640f));
        assertEquals(3, LandscapeLayoutLogic.phoneLandscapeColumns(700f));
        assertEquals(3, LandscapeLayoutLogic.phoneLandscapeColumns(800f));
        assertEquals(3, LandscapeLayoutLogic.phoneLandscapeColumns(900f));
        assertEquals(4, LandscapeLayoutLogic.phoneLandscapeColumns(1000f));

        // Portrait unset -> 1; wide landscape unset -> phoneLandscapeColumns
        assertEquals(1, LandscapeLayoutLogic.resolvePhoneFeedColumns(0, false, 380f, 390f, 844f));
        assertEquals(3, LandscapeLayoutLogic.resolvePhoneFeedColumns(0, false, 790f, 800f, 360f));
        assertEquals(2, LandscapeLayoutLogic.resolvePhoneFeedColumns(0, false, 630f, 640f, 360f));

        // Explicit 1..5 honoured verbatim in both orientations
        for (int c = 1; c <= 5; c++) {
            assertEquals(c, LandscapeLayoutLogic.resolvePhoneFeedColumns(c, true, 380f, 390f, 844f));
            assertEquals(c, LandscapeLayoutLogic.resolvePhoneFeedColumns(c, true, 790f, 800f, 360f));
        }

        // Explicit auto (0): portrait uses CompactLayoutLogic.autoColumns, landscape uses phoneLandscapeColumns
        assertEquals(CompactLayoutLogic.autoColumns(380f),
                LandscapeLayoutLogic.resolvePhoneFeedColumns(0, true, 380f, 390f, 844f));
        assertEquals(3, LandscapeLayoutLogic.resolvePhoneFeedColumns(0, true, 790f, 800f, 360f));
    }

    @Test
    public void shortLandscapeMaxWidthSettingsAndLiveDrawer() {
        // Go short landscape narrows 840->640 and 760->680; smaller caps untouched
        assertEquals(640, LandscapeLayoutLogic.effectiveMaxWidthDp(840, 800f, 360f));
        assertEquals(680, LandscapeLayoutLogic.effectiveMaxWidthDp(760, 800f, 360f));
        assertEquals(460, LandscapeLayoutLogic.effectiveMaxWidthDp(460, 800f, 360f));

        // HD tablet, TV, Go portrait untouched
        assertEquals(840, LandscapeLayoutLogic.effectiveMaxWidthDp(840, 960f, 600f));
        assertEquals(760, LandscapeLayoutLogic.effectiveMaxWidthDp(760, 960f, 600f));
        assertEquals(840, LandscapeLayoutLogic.effectiveMaxWidthDp(840, 960f, 540f));
        assertEquals(840, LandscapeLayoutLogic.effectiveMaxWidthDp(840, 390f, 844f));

        // Settings two-pane disabled in Go short landscape, enabled on HD & TV
        assertFalse(LandscapeLayoutLogic.shouldUseSettingsTwoPane(800f, 360f));
        assertFalse(LandscapeLayoutLogic.shouldUseSettingsTwoPane(390f, 844f));
        assertTrue(LandscapeLayoutLogic.shouldUseSettingsTwoPane(960f, 600f));
        assertTrue(LandscapeLayoutLogic.shouldUseSettingsTwoPane(960f, 540f));

        // Phone live drawer capped at <=320dp and <=45% width
        assertEquals(320, LandscapeLayoutLogic.phoneLiveDrawerWidthDp(800f));
        assertEquals(288, LandscapeLayoutLogic.phoneLiveDrawerWidthDp(640f));
    }

    @Test
    public void tvSafePaddingAndGridHelpers() {
        assertEquals(48, LandscapeLayoutLogic.tvSafeHorizontalPaddingDp(0));
        assertEquals(56, LandscapeLayoutLogic.tvSafeHorizontalPaddingDp(56));
        assertEquals(27, LandscapeLayoutLogic.tvSafeVerticalPaddingDp(0));
        assertEquals(40, LandscapeLayoutLogic.tvSafeVerticalPaddingDp(40));

        assertEquals(4, LandscapeLayoutLogic.tvGridColumns(960f));
        assertEquals(5, LandscapeLayoutLogic.tvGridColumns(1280f));
        assertEquals(2, LandscapeLayoutLogic.tvSearchResultColumns(960f, 370f));
        assertEquals(3, LandscapeLayoutLogic.tvSearchResultColumns(1280f, 370f));
        assertEquals(5, LandscapeLayoutLogic.tvBangumiColumns(960f));
        assertEquals(6, LandscapeLayoutLogic.tvBangumiColumns(1280f));
    }

    @Test
    public void bottomNavPortraitAndShortLandscapeClamping() {
        // K90 portrait vs short landscape, HD tablet & TV untouched
        assertFalse(LandscapeLayoutLogic.isShortLandscape(385f, 837f));
        assertTrue(LandscapeLayoutLogic.isShortLandscape(837f, 385f));
        assertFalse(LandscapeLayoutLogic.isShortLandscape(960f, 600f));
        assertFalse(LandscapeLayoutLogic.isShortLandscape(960f, 540f));

        // Inset clamping
        assertEquals(0, LandscapeLayoutLogic.clampedBottomNavInsetDp(-10));
        assertEquals(0, LandscapeLayoutLogic.clampedBottomNavInsetDp(0));
        assertEquals(24, LandscapeLayoutLogic.clampedBottomNavInsetDp(24));
        assertEquals(48, LandscapeLayoutLogic.clampedBottomNavInsetDp(48));
        assertEquals(64, LandscapeLayoutLogic.clampedBottomNavInsetDp(64));
        assertEquals(64, LandscapeLayoutLogic.clampedBottomNavInsetDp(500));
        assertEquals(64, LandscapeLayoutLogic.clampedBottomNavInsetDp(2000));

        // Height clamping
        assertEquals(68, LandscapeLayoutLogic.clampedBottomNavHeightDp(44, 24));
        assertEquals(108, LandscapeLayoutLogic.clampedBottomNavHeightDp(44, 800));
        assertEquals(60, LandscapeLayoutLogic.clampedBottomNavHeightDp(0, 16));

        // Min-height resolution (never returns 0 on portrait!)
        assertEquals(132, LandscapeLayoutLogic.resolveBottomNavMinHeightPx(true, 240, 3f));
        assertEquals(240, LandscapeLayoutLogic.resolveBottomNavMinHeightPx(false, 240, 3f));
        assertEquals(240, LandscapeLayoutLogic.resolveBottomNavMinHeightPx(false, 0, 3f));
    }
}

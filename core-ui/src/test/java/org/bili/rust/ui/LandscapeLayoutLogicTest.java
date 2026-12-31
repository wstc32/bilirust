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
}

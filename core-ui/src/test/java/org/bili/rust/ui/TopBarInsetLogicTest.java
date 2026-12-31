package org.bili.rust.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TopBarInsetLogicTest {
    @Test
    public void oldScrollCollapseGeometryOverlapsStatusBar() {
        // Old bug: no scrim (0), paddingTop=120 inside AppBarLayout, collapsed offset=-162
        int collapsedTop = TopBarInsetLogic.contentTopInWindowPx(0, -162, 120);
        assertEquals(-42, collapsedTop);
        assertTrue(TopBarInsetLogic.overlapsStatusBar(collapsedTop, 120));

        // Mid-scroll overlap: offset=-30 puts content top at 90px < 120px status bar height
        int midScrollTop = TopBarInsetLogic.contentTopInWindowPx(0, -30, 120);
        assertEquals(90, midScrollTop);
        assertTrue(TopBarInsetLogic.overlapsStatusBar(midScrollTop, 120));
    }

    @Test
    public void fixedScrimAndPinnedTopBarNeverOverlapStatusBar() {
        int scrim = TopBarInsetLogic.scrimHeightPx(120);
        assertEquals(120, scrim);
        int contentTop = TopBarInsetLogic.contentTopInWindowPx(scrim, 0, 0);
        assertEquals(120, contentTop);
        assertFalse(TopBarInsetLogic.overlapsStatusBar(contentTop, 120));
    }

    @Test
    public void childTopPaddingRespectsScrimOwnership() {
        assertEquals(48, TopBarInsetLogic.childTopPaddingPx(48, 120, true));
        assertEquals(168, TopBarInsetLogic.childTopPaddingPx(48, 120, false));
    }

    @Test
    public void headerInsetTopRespectsScrimOwnership() {
        assertEquals(0, TopBarInsetLogic.headerInsetTopPx(120, true));
        assertEquals(120, TopBarInsetLogic.headerInsetTopPx(120, false));
    }

    @Test
    public void refreshOffsetsRespectScrimOwnership() {
        assertEquals(0, TopBarInsetLogic.refreshStartOffsetPx(120, true));
        assertEquals(144, TopBarInsetLogic.refreshEndOffsetPx(120, 144, true));

        assertEquals(120, TopBarInsetLogic.refreshStartOffsetPx(120, false));
        assertEquals(264, TopBarInsetLogic.refreshEndOffsetPx(120, 144, false));
    }

    @Test
    public void zeroAndNegativeInputsAreClamped() {
        assertEquals(0, TopBarInsetLogic.scrimHeightPx(0));
        assertEquals(0, TopBarInsetLogic.scrimHeightPx(-40));

        assertEquals(0, TopBarInsetLogic.childTopPaddingPx(-16, -24, true));
        assertEquals(0, TopBarInsetLogic.childTopPaddingPx(-16, -24, false));
        assertEquals(32, TopBarInsetLogic.childTopPaddingPx(32, -24, false));

        assertEquals(0, TopBarInsetLogic.headerInsetTopPx(-10, false));
        assertEquals(0, TopBarInsetLogic.headerInsetTopPx(0, false));

        assertEquals(0, TopBarInsetLogic.refreshStartOffsetPx(-12, false));
        assertEquals(0, TopBarInsetLogic.refreshEndOffsetPx(-12, -48, false));
        assertEquals(144, TopBarInsetLogic.refreshEndOffsetPx(-12, 144, false));

        assertEquals(-10, TopBarInsetLogic.contentTopInWindowPx(-50, -10, -20));
        assertFalse(TopBarInsetLogic.overlapsStatusBar(-10, 0));
        assertFalse(TopBarInsetLogic.overlapsStatusBar(-10, -5));
    }

    @Test
    public void effectiveStatusBarInsetFallsBackWhenReportedZero() {
        assertEquals(72, TopBarInsetLogic.effectiveStatusBarInsetPx(72, 48));
        assertEquals(48, TopBarInsetLogic.effectiveStatusBarInsetPx(0, 48));
        assertEquals(48, TopBarInsetLogic.effectiveStatusBarInsetPx(-5, 48));
        assertEquals(0, TopBarInsetLogic.effectiveStatusBarInsetPx(0, -10));
    }

    @Test
    public void refreshHiddenStartOffsetStaysAboveViewport() {
        assertEquals(-96, TopBarInsetLogic.refreshHiddenStartOffsetPx(72, 96, true));
        assertEquals(-24, TopBarInsetLogic.refreshHiddenStartOffsetPx(72, 96, false));
        assertEquals(0, TopBarInsetLogic.refreshHiddenStartOffsetPx(0, -10, true));
    }
}

package org.bili.rust.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class PortraitStickyLogicTest {
    @Test
    public void miniHeightIs169() {
        assertEquals(608, PortraitStickyLogic.miniHeightPx(1080));
        assertEquals(0, PortraitStickyLogic.miniHeightPx(0));
    }

    @Test
    public void heightFollowsScrollAndClamps() {
        int expanded = 1600, mini = 608;
        assertEquals(expanded, PortraitStickyLogic.heightForScroll(0, expanded, mini));
        assertEquals(expanded, PortraitStickyLogic.heightForScroll(-50, expanded, mini));
        int mid = PortraitStickyLogic.heightForScroll(496, expanded, mini);
        assertTrue(mid < expanded && mid > mini);
        assertEquals(mini, PortraitStickyLogic.heightForScroll(992, expanded, mini));
        assertEquals(mini, PortraitStickyLogic.heightForScroll(5000, expanded, mini));
    }

    @Test
    public void isMiniOnlyAtEnd() {
        assertFalse(PortraitStickyLogic.isMini(0, 1600, 608));
        assertFalse(PortraitStickyLogic.isMini(500, 1600, 608));
        assertTrue(PortraitStickyLogic.isMini(992, 1600, 608));
        assertFalse(PortraitStickyLogic.isMini(992, 608, 608));
    }
}

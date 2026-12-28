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
    public void pullUpShrinksPlayerBeforeScrollingContent() {
        int range = 992;
        // Stage 1: expanded, content at top -> all delta shrinks player.
        int[] r = PortraitStickyLogic.consume(300, 0, range, 0);
        assertEquals(300, r[0]);
        assertEquals(0, r[1]);
        // Crossing into mini: remainder scrolls content (stage 2).
        r = PortraitStickyLogic.consume(300, 900, range, 0);
        assertEquals(92, r[0]);
        assertEquals(208, r[1]);
        // Fully mini: everything scrolls content.
        r = PortraitStickyLogic.consume(300, range, range, 500);
        assertEquals(0, r[0]);
        assertEquals(300, r[1]);
    }

    @Test
    public void pullDownScrollsContentToTopBeforeExpanding() {
        int range = 992;
        // Content not at top: pull-down only scrolls content, player stays mini.
        int[] r = PortraitStickyLogic.consume(-300, range, range, 800);
        assertEquals(0, r[0]);
        assertEquals(-300, r[1]);
        // Reaching the top mid-gesture: remainder expands the player.
        r = PortraitStickyLogic.consume(-300, range, range, 120);
        assertEquals(-180, r[0]);
        assertEquals(-120, r[1]);
        // At top: pull-down expands; past expanded the remainder is dropped.
        r = PortraitStickyLogic.consume(-300, 200, range, 0);
        assertEquals(-200, r[0]);
        assertEquals(0, r[1]);
        assertTrue(PortraitStickyLogic.isContentAtTop(0));
        assertTrue(PortraitStickyLogic.isContentAtTop(1));
        assertFalse(PortraitStickyLogic.isContentAtTop(50));
    }

    @Test
    public void threeStagesRoundTrip() {
        int range = 992, collapse = 0, contentY = 0;
        // Up: shrink fully, then scroll content 600.
        int[] r = PortraitStickyLogic.consume(1592, collapse, range, contentY);
        collapse += r[0]; contentY += r[1];
        assertEquals(range, collapse);
        assertEquals(600, contentY);
        // Down 400: content only, still mini.
        r = PortraitStickyLogic.consume(-400, collapse, range, contentY);
        collapse += r[0]; contentY += r[1];
        assertEquals(range, collapse);
        assertEquals(200, contentY);
        // Down 500: content to top (200), then expand 300.
        r = PortraitStickyLogic.consume(-500, collapse, range, contentY);
        collapse += r[0]; contentY += r[1];
        assertEquals(range - 300, collapse);
        assertEquals(0, contentY);
    }

    @Test
    public void snapThresholdHalfway() {
        assertEquals(0, PortraitStickyLogic.snapTargetPx(100, 992, 0));
        assertEquals(992, PortraitStickyLogic.snapTargetPx(400, 992, 0));
        assertEquals(992, PortraitStickyLogic.snapTargetPx(600, 992, 0));
        assertEquals(-1, PortraitStickyLogic.snapTargetPx(0, 992, 0));
        assertEquals(-1, PortraitStickyLogic.snapTargetPx(992, 992, 0));
        // Content scrolled: collapse pinned at mini, no snap.
        assertEquals(-1, PortraitStickyLogic.snapTargetPx(500, 992, 300));
    }

    @Test
    public void snapCompletesDeliberateDragEitherDirection() {
        // Light pull-up past small fraction finishes shrinking.
        assertEquals(992, PortraitStickyLogic.snapTargetPx(120, 992, 0, 30));
        assertEquals(0, PortraitStickyLogic.snapTargetPx(40, 992, 0, 30));
        // Light pull-down from mini finishes expanding (was: snapped back
        // to mini unless >80% expanded -- felt undraggable).
        assertEquals(0, PortraitStickyLogic.snapTargetPx(880, 992, 0, -30));
        assertEquals(992, PortraitStickyLogic.snapTargetPx(970, 992, 0, -30));
    }

    @Test
    public void playbackNeverInterruptedByCollapse() {
        // Was playing, paused mid-collapse -> resume.
        assertTrue(PortraitStickyLogic.shouldResumePlayback(true, false, true));
        // User pause at rest is respected.
        assertFalse(PortraitStickyLogic.shouldResumePlayback(true, false, false));
        // Still playing / was already paused -> nothing to do.
        assertFalse(PortraitStickyLogic.shouldResumePlayback(true, true, true));
        assertFalse(PortraitStickyLogic.shouldResumePlayback(false, false, true));
    }

    @Test
    public void isMiniOnlyAtEnd() {
        assertFalse(PortraitStickyLogic.isMini(0, 1600, 608));
        assertFalse(PortraitStickyLogic.isMini(500, 1600, 608));
        assertTrue(PortraitStickyLogic.isMini(992, 1600, 608));
        assertFalse(PortraitStickyLogic.isMini(992, 608, 608));
    }
}

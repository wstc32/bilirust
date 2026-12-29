package org.bili.rust.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SwipeNavLogicTest {
    @Test public void edgeZoneReservedForSystemBack() {
        assertTrue(SwipeNavLogic.startsInEdgeZone(10f, 1000f, 72f));
        assertTrue(SwipeNavLogic.startsInEdgeZone(990f, 1000f, 72f));
        assertFalse(SwipeNavLogic.startsInEdgeZone(500f, 1000f, 72f));
    }

    @Test public void horizontalMustDominateVertical() {
        assertEquals(SwipeNavLogic.Claim.HORIZONTAL, SwipeNavLogic.claim(-80f, 20f, 24f));
        assertEquals(SwipeNavLogic.Claim.VERTICAL, SwipeNavLogic.claim(20f, -80f, 24f));
        assertEquals(SwipeNavLogic.Claim.NONE, SwipeNavLogic.claim(40f, 40f, 24f));
        assertEquals(SwipeNavLogic.Claim.NONE, SwipeNavLogic.claim(10f, 2f, 24f));
    }

    @Test public void followDampedAtEnds() {
        assertEquals(-100f, SwipeNavLogic.tabFollowOffset(-100f, 1, 6), 0.01f);
        assertEquals(-35f, SwipeNavLogic.tabFollowOffset(-100f, 5, 6), 0.01f);
        assertEquals(35f, SwipeNavLogic.tabFollowOffset(100f, 0, 6), 0.01f);
    }

    @Test public void indicatorTracksDragAndClamps() {
        assertEquals(1.5f, SwipeNavLogic.indicatorPosition(-500f, 1000f, 1, 6), 0.01f);
        assertEquals(0f, SwipeNavLogic.indicatorPosition(900f, 1000f, 0, 6), 0.01f);
        assertEquals(5f, SwipeNavLogic.indicatorPosition(-900f, 1000f, 5, 6), 0.01f);
    }

    @Test public void commitByDistanceOrFlingOnly() {
        assertEquals(2, SwipeNavLogic.tabCommitTarget(-300f, 0f, 1000f, 1, 6));
        assertEquals(0, SwipeNavLogic.tabCommitTarget(300f, 0f, 1000f, 1, 6));
        assertEquals(2, SwipeNavLogic.tabCommitTarget(-60f, -1200f, 1000f, 1, 6));
        assertEquals(-1, SwipeNavLogic.tabCommitTarget(-100f, -200f, 1000f, 1, 6));
        assertEquals(-1, SwipeNavLogic.tabCommitTarget(-400f, 0f, 1000f, 5, 6));
        assertEquals(-1, SwipeNavLogic.tabCommitTarget(400f, 0f, 1000f, 0, 6));
    }

    @Test public void oneWaySwipesArePaired() {
        // Light drags and bare flings never commit (mis-touch guard).
        assertFalse(SwipeNavLogic.oneWayCommit(-300f, 0f, 1000f, true));
        assertFalse(SwipeNavLogic.oneWayCommit(-100f, -2000f, 1000f, true));
        assertFalse(SwipeNavLogic.oneWayCommit(300f, 0f, 1000f, false));
        // Large drag commits; substantial drag + clear fling commits.
        assertTrue(SwipeNavLogic.oneWayCommit(-600f, 0f, 1000f, true));
        assertTrue(SwipeNavLogic.oneWayCommit(-450f, -1500f, 1000f, true));
        assertTrue(SwipeNavLogic.oneWayCommit(600f, 0f, 1000f, false));
        assertFalse(SwipeNavLogic.oneWayCommit(600f, 0f, 1000f, true));
        assertFalse(SwipeNavLogic.oneWayCommit(-600f, 0f, 1000f, false));
        assertEquals(0f, SwipeNavLogic.oneWayFollowOffset(50f, true), 0.01f);
        assertEquals(0f, SwipeNavLogic.oneWayFollowOffset(-50f, false), 0.01f);
    }

    @Test public void settleDurationClampedAndVelocityAware() {
        long shortSlow = SwipeNavLogic.settleDurationMs(100f, 1000f, 0f);
        long fullSlow = SwipeNavLogic.settleDurationMs(1000f, 1000f, 0f);
        long fullFast = SwipeNavLogic.settleDurationMs(1000f, 1000f, 3500f);
        assertTrue(shortSlow >= 140L && shortSlow <= 260L);
        assertTrue(fullSlow >= 140L && fullSlow <= 260L);
        assertTrue(fullSlow > shortSlow);
        assertTrue(fullFast < fullSlow);
        assertTrue(fullFast >= 140L);
    }

    @Test public void tabStripTargetCentersAndClamps() {
        assertEquals(0, SwipeNavLogic.tabStripTargetScrollX(20, 80, 400, 1000));
        assertEquals(340, SwipeNavLogic.tabStripTargetScrollX(500, 80, 400, 1000));
        assertEquals(600, SwipeNavLogic.tabStripTargetScrollX(900, 100, 400, 1000));
        assertEquals(0, SwipeNavLogic.tabStripTargetScrollX(100, 80, 400, 300));
    }

    @Test public void tvNavScrollMovesOnlyOutsideSafeMargin() {
        // Already comfortably visible inside [40, 360] -> stay at 0
        assertEquals(0, SwipeNavLogic.tvNavScrollTarget(0, 400, 60, 160, 40));
        // Overflows right edge -> scroll just enough
        assertEquals(80, SwipeNavLogic.tvNavScrollTarget(0, 400, 340, 440, 40));
        // Enters left margin -> scroll back just enough
        assertEquals(20, SwipeNavLogic.tvNavScrollTarget(100, 400, 60, 160, 40));
    }

    @Test public void stripScrollIsStrictlyMonotonicAndLandsExact() {
        int[] lefts = {8, 80, 168, 280, 376, 480, 590};
        int[] widths = {72, 88, 112, 96, 104, 110, 86};
        int stripW = 320;
        int contentW = 684;
        float prev = -1f;
        for (int i = 0; i <= 60; i++) {
            float pos = i / 10f;
            float s = SwipeNavLogic.interpolateStripScrollX(pos, lefts, widths, stripW, contentW);
            assertTrue("stripScroll must be non-decreasing at pos=" + pos, s >= prev);
            prev = s;
        }
        assertEquals(0f, SwipeNavLogic.interpolateStripScrollX(0f, lefts, widths, stripW, contentW), 0.001f);
        assertEquals(contentW - stripW,
                SwipeNavLogic.interpolateStripScrollX(6f, lefts, widths, stripW, contentW), 0.001f);
        float backPrev = contentW;
        for (int i = 60; i >= 0; i--) {
            float pos = i / 10f;
            float s = SwipeNavLogic.interpolateStripScrollX(pos, lefts, widths, stripW, contentW);
            assertTrue("stripScroll backward must be non-increasing at pos=" + pos, s <= backPrev);
            backPrev = s;
        }
    }

    @Test public void indicatorBoundsAreStrictlyMonotonicAndWidthBounded() {
        int[] lefts = {8, 80, 168, 280};
        int[] widths = {72, 88, 112, 96};
        float[] out = new float[2];
        float minW = 18f, maxW = 28f;
        float prevCenter = -1f;
        for (int i = 0; i <= 30; i++) {
            float pos = i / 10f;
            SwipeNavLogic.interpolateIndicatorBounds(pos, lefts, widths, 0.55f, minW, maxW, out);
            assertTrue("indicator width out of bounds: " + out[1], out[1] >= minW - 0.001f && out[1] <= maxW + 0.001f);
            float center = out[0] + out[1] * 0.5f;
            assertTrue("indicator center must strictly advance", center > prevCenter);
            prevCenter = center;
        }
        // Empty input safe
        SwipeNavLogic.interpolateIndicatorBounds(0f, new int[0], new int[0], 0.55f, minW, maxW, out);
        assertEquals(0f, out[0], 0.001f);
        assertEquals(0f, out[1], 0.001f);
    }

    @Test public void subpixelScrollSplitPreservesExactFloat() {
        float[] samples = {0f, 0.25f, 12.75f, 100.0f, 234.999f};
        for (float v : samples) {
            int i = SwipeNavLogic.splitScrollInt(v);
            float f = SwipeNavLogic.splitScrollFrac(v);
            assertTrue(f >= 0f && f < 1f);
            assertEquals(v, i + f, 0.0001f);
        }
        assertEquals(0f, SwipeNavLogic.splitScrollFrac(42f), 0.0001f);
        assertEquals(0, SwipeNavLogic.splitScrollInt(-5f));
        assertEquals(0f, SwipeNavLogic.splitScrollFrac(-5f), 0.0001f);
    }

    @Test public void unifiedPagePositionLocksFeedAndPreviewWithZeroSeam() {
        float width = 1080f;
        int startIdx = 2;
        int neighborIdx = 3;
        float prevFeed = Float.MAX_VALUE;
        for (int i = 0; i <= 20; i++) {
            float p = startIdx + (i / 20f);
            float feedX = SwipeNavLogic.feedTranslationXForPosition(p, startIdx, width);
            float previewX = SwipeNavLogic.previewTranslationXForPosition(p, neighborIdx, width);
            assertEquals(width, previewX - feedX, 0.001f);
            assertTrue("feedX must monotonically decrease moving right", feedX < prevFeed);
            prevFeed = feedX;
        }
        // Reverse swipe (2 -> 1)
        float prevFeedBack = -Float.MAX_VALUE;
        for (int i = 0; i <= 20; i++) {
            float p = startIdx - (i / 20f);
            float feedX = SwipeNavLogic.feedTranslationXForPosition(p, startIdx, width);
            float previewX = SwipeNavLogic.previewTranslationXForPosition(p, 1, width);
            assertEquals(-width, previewX - feedX, 0.001f);
            assertTrue("feedX must monotonically increase moving left", feedX > prevFeedBack);
            prevFeedBack = feedX;
        }
    }
}

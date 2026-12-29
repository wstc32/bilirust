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
}

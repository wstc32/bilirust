package org.bili.rust.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LiveDanmakuPacingTest {
    @Test public void burstIsStaggeredOneByOne() {
        long t0 = LiveDanmakuPacing.schedule(10_000L, 0L);
        long t1 = LiveDanmakuPacing.schedule(10_000L, t0);
        long t2 = LiveDanmakuPacing.schedule(10_000L, t1);
        assertEquals(10_040L, t0);
        assertEquals(t0 + LiveDanmakuPacing.STAGGER_MS, t1);
        assertEquals(t1 + LiveDanmakuPacing.STAGGER_MS, t2);
    }

    @Test public void staleQueueDropsInsteadOfTrailing() {
        assertEquals(-1L, LiveDanmakuPacing.schedule(10_000L, 20_000L));
    }

    @Test public void idleRoomShowsImmediately() {
        assertEquals(50_040L, LiveDanmakuPacing.schedule(50_000L, 10_000L));
    }

    @Test public void trackTailDelayMatchesReferenceFactor() {
        // 200px text at 100px/s: 200 * 1.05 / 100 = 2.1s before re-entry.
        assertEquals(2100L, LiveDanmakuPacing.trackTailDelayMs(200f, 100f));
        assertTrue(LiveDanmakuPacing.trackTailDelayMs(0f, 100f) == 0L);
    }
}

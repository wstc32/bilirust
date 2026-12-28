package org.bili.rust.player;

import org.junit.Test;
import static org.junit.Assert.*;

public final class TvSeekLogicTest {
    @Test public void tapIsStepHoldScrubs() {
        assertTrue(TvSeekLogic.isTap(200));
        assertFalse(TvSeekLogic.isTap(900));
        assertEquals(0, TvSeekLogic.velocityMsPerSec(300, 600_000));
        assertEquals(10_000L, TvSeekLogic.TAP_STEP_MS);
    }
    @Test public void velocityAcceleratesPastThresholds() {
        long d = 3_600_000L;
        assertTrue(TvSeekLogic.velocityMsPerSec(1_000, d)
                < TvSeekLogic.velocityMsPerSec(2_000, d));
        assertTrue(TvSeekLogic.velocityMsPerSec(2_000, d)
                < TvSeekLogic.velocityMsPerSec(4_000, d));
        assertTrue(TvSeekLogic.velocityMsPerSec(4_000, d)
                < TvSeekLogic.velocityMsPerSec(6_000, d));
    }
    @Test public void shortVideoVelocityCappedAndClamped() {
        assertTrue(TvSeekLogic.velocityMsPerSec(9_000, 120_000) <= 15_000L);
        assertEquals(120_000L, TvSeekLogic.advance(119_000, 1, 9_000, 500, 120_000));
        assertEquals(0L, TvSeekLogic.advance(1_000, -1, 9_000, 500, 120_000));
    }
}

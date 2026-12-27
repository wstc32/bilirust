package org.bili.rust.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class LiveCoStreamLogicTest {
    @Test
    public void compositeAspectsRecognised_singleStreamsNot() {
        assertTrue(LiveCoStreamLogic.isCoStream(1.0f, false, false));   // 双人分屏
        assertTrue(LiveCoStreamLogic.isCoStream(1.125f, false, false)); // 两竖屏并排
        assertTrue(LiveCoStreamLogic.isCoStream(1.11f, false, false));  // 多人PK
        assertFalse(LiveCoStreamLogic.isCoStream(0.5625f, false, false)); // 单竖屏 9:16
        assertFalse(LiveCoStreamLogic.isCoStream(1.777f, false, false));  // 横屏 16:9
        assertFalse(LiveCoStreamLogic.isCoStream(0f, false, false));
    }

    @Test
    public void roomFlagCounts_voiceNever() {
        assertTrue(LiveCoStreamLogic.isCoStream(1.777f, true, false));
        assertFalse(LiveCoStreamLogic.isCoStream(1.0f, true, true));
    }

    @Test
    public void boxHeightFitCappedForChat() {
        assertEquals(1080, LiveCoStreamLogic.videoBoxHeightPx(1080, 2400, 1.0f));
        assertEquals((int) (2400 * 0.58f),
                LiveCoStreamLogic.videoBoxHeightPx(1080, 2400, 0.5625f));
    }
}

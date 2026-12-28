package org.bili.rust.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public final class ImageLoadLogicTest {
    @Test public void coverTierMatchesDisplaySize() {
        // Before: every cover requested 720w. After (density 2.75):
        // 5-col card 72dp=198px -> 240w, 3-col 120dp=330px -> 360w,
        // 2-col 180dp=495px -> 640w, single 360dp=990px -> 1024w.
        assertEquals(240, ImageLoadLogic.tierWidth(198));
        assertEquals(360, ImageLoadLogic.tierWidth(330));
        assertEquals(640, ImageLoadLogic.tierWidth(495));
        assertEquals(1024, ImageLoadLogic.tierWidth(990));
        assertEquals(1280, ImageLoadLogic.tierWidth(4000));
        // Pixel-area vs old fixed 720w: 5-col is 1/9, 3-col 1/4.
        assertEquals(1.0 / 9, Math.pow(240.0 / 720, 2), 0.001);
        assertEquals(0.25, Math.pow(360.0 / 720, 2), 0.001);
    }
    @Test public void sizedUrlBucketsAndKeepsAspect() {
        String u = "https://i0.hdslb.com/bfs/archive/x.jpg";
        assertEquals(u + "@360w_203h_1c.webp", ImageLoadLogic.sizedUrl(u, 330, 186));
        // Already-sized and non-CDN URLs untouched.
        assertEquals(u + "@720w", ImageLoadLogic.sizedUrl(u + "@720w", 330, 186));
        assertEquals("https://example.com/a.jpg",
                ImageLoadLogic.sizedUrl("https://example.com/a.jpg", 330, 186));
        assertEquals(u, ImageLoadLogic.baseUrl(u + "@360w_203h_1c.webp"));
    }
    @Test public void avatarTierSmall() {
        // 24dp avatar @2.75 = 66px -> 96 tier (was fixed 128).
        assertEquals(96, ImageLoadLogic.avatarTierWidth(66));
        assertEquals(64, ImageLoadLogic.avatarTierWidth(40));
        assertEquals(128, ImageLoadLogic.avatarTierWidth(0));
    }
    @Test public void visibleFirstPriority() {
        assertTrue(ImageLoadLogic.visiblePriority(false)
                < ImageLoadLogic.visiblePriority(true));
        assertTrue(ImageLoadLogic.visiblePriority(true)
                < ImageLoadLogic.PRIORITY_PREFETCH);
        assertTrue(ImageLoadLogic.PRIORITY_SMALL_VISIBLE
                < ImageLoadLogic.PRIORITY_SMALL_PREFETCH);
    }
    @Test public void queuedFetchCancelledWhenNoWaiter() {
        assertFalse(ImageLoadLogic.shouldFetchQueued(0, false));
        assertTrue(ImageLoadLogic.shouldFetchQueued(1, false));
        assertTrue(ImageLoadLogic.shouldFetchQueued(0, true));
    }
    @Test public void fastScrollDetection() {
        assertTrue(ImageLoadLogic.isFastScroll(80, 2.75f));
        assertFalse(ImageLoadLogic.isFastScroll(30, 2.75f));
        assertTrue(ImageLoadLogic.isFastScroll(-80, 2.75f));
    }
    @Test public void prefetchNextTwoRows() {
        assertArrayEquals(new int[]{12, 16}, ImageLoadLogic.prefetchRange(10, 2, 100));
        assertArrayEquals(new int[]{5, 9}, ImageLoadLogic.prefetchRange(0, 5, 9));
        assertArrayEquals(new int[]{9, 9}, ImageLoadLogic.prefetchRange(8, 5, 9));
    }
    @Test public void diskTrimAmortised() {
        long cap = 64L * 1024 * 1024;
        assertEquals(0, ImageLoadLogic.diskBytesToEvict(cap, cap));
        assertTrue(ImageLoadLogic.diskBytesToEvict(cap + 1, cap) > cap / 10);
    }
    @Test public void decodeSampleCapsOversize() {
        assertEquals(1, ImageLoadLogic.sampleSize(640, 360, 800, 2_000_000));
        assertEquals(2, ImageLoadLogic.sampleSize(1920, 1080, 1280, 2_000_000));
        assertEquals(4, ImageLoadLogic.sampleSize(4000, 3000, 1280, 2_000_000));
    }
}

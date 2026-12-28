package org.bili.rust.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public final class FeedPagingLogicTest {
    @Test public void staggeredSpansTakeMax() {
        assertEquals(17, FeedPagingLogic.lastVisibleFromSpans(new int[]{15, 17}));
        assertEquals(-1, FeedPagingLogic.lastVisibleFromSpans(null));
        assertEquals(-1, FeedPagingLogic.lastVisibleFromSpans(new int[]{-1, -1}));
    }
    @Test public void nearBottomTriggersPerColumns() {
        // 20 items, 2 cols: threshold 6 -> trigger from item 14.
        assertFalse(FeedPagingLogic.shouldLoadMore(13, 20, 2));
        assertTrue(FeedPagingLogic.shouldLoadMore(14, 20, 2));
        // Single column threshold floor is 4.
        assertFalse(FeedPagingLogic.shouldLoadMore(15, 20, 1));
        assertTrue(FeedPagingLogic.shouldLoadMore(16, 20, 1));
        assertFalse(FeedPagingLogic.shouldLoadMore(-1, 0, 2));
    }
    @Test public void emptyAppendChainsBounded() {
        assertTrue(FeedPagingLogic.shouldChainAfterEmptyAppend(0, 0));
        assertTrue(FeedPagingLogic.shouldChainAfterEmptyAppend(0, 2));
        assertFalse(FeedPagingLogic.shouldChainAfterEmptyAppend(0, 3));
        assertFalse(FeedPagingLogic.shouldChainAfterEmptyAppend(5, 0));
    }
    @Test public void errorRetryBoundedWithBackoff() {
        assertTrue(FeedPagingLogic.shouldRetryAfterError(0));
        assertTrue(FeedPagingLogic.shouldRetryAfterError(1));
        assertFalse(FeedPagingLogic.shouldRetryAfterError(2));
        assertTrue(FeedPagingLogic.retryDelayMs(1) > FeedPagingLogic.retryDelayMs(0));
    }
}

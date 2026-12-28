package org.bili.rust.ui;

/** Pure paging decisions for infinite feeds (unit-testable, no Android deps).
 *
 * Root-cause note: the phone feed defaults to 2 columns backed by a
 * StaggeredGridLayoutManager, but the scroll listener only handled
 * LinearLayoutManager, so near-bottom load-more never fired in the
 * default double-column mode. Callers must feed the last visible
 * position from whichever LayoutManager is active (staggered returns
 * one position per span; take the max). */
public final class FeedPagingLogic {
    private FeedPagingLogic() {}

    /** Max consecutive empty appends (all duplicates / filtered out)
     *  we auto-chain through before waiting for the next scroll. */
    public static final int MAX_EMPTY_CHAIN = 3;
    /** Max automatic retries of the same cursor after a failure. */
    public static final int MAX_ERROR_RETRIES = 2;

    /** Items from the end at which to prefetch: ~3 rows ahead. */
    public static int prefetchThreshold(int columns) {
        return Math.max(4, Math.max(1, columns) * 3);
    }

    public static boolean shouldLoadMore(int lastVisible, int total, int columns) {
        if (total <= 0 || lastVisible < 0) return false;
        return lastVisible >= total - prefetchThreshold(columns);
    }

    /** StaggeredGridLayoutManager.findLastVisibleItemPositions(null). */
    public static int lastVisibleFromSpans(int[] positions) {
        int max = -1;
        if (positions != null) {
            for (int p : positions) if (p > max) max = p;
        }
        return max;
    }

    /** After an append that added nothing (duplicate page / all filtered),
     *  chain to the next cursor instead of stalling at the bottom,
     *  but bound the chain so a broken endpoint cannot loop forever. */
    public static boolean shouldChainAfterEmptyAppend(int added, int consecutiveEmpty) {
        return added <= 0 && consecutiveEmpty < MAX_EMPTY_CHAIN;
    }

    public static boolean shouldRetryAfterError(int retriesSoFar) {
        return retriesSoFar < MAX_ERROR_RETRIES;
    }

    /** Backoff before retrying the same (uncommitted) cursor. */
    public static long retryDelayMs(int retriesSoFar) {
        return retriesSoFar <= 0 ? 800L : 1600L;
    }
}

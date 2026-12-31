package org.bili.rust.ui;

/** Pure image-loading decisions: CDN size tiers, queue priority,
 *  prefetch range, fast-scroll detection, disk-cache trimming.
 *
 *  Visible-first rule: what the user can see loads/decodes first;
 *  off-screen prefetch is lowest priority, items flashed past in a
 *  fast fling drop below settled-visible items, and small images
 *  (avatars/emotes) run on a reserved lane so a big cover/original
 *  download can never block them. */
public final class ImageLoadLogic {
    private ImageLoadLogic() {}

    // Queue priorities (lower runs first) within the main pool.
    /** First-screen visible (TV hero + first row): loads before all else. */
    public static final int PRIORITY_FIRST_SCREEN = 0;
    public static final int PRIORITY_VISIBLE = 1;
    /** Below-fold rows on TV home: after the first screen paints. */
    public static final int PRIORITY_BELOW_FOLD = 2;
    public static final int PRIORITY_FAST_SCROLL = 2;
    public static final int PRIORITY_PREFETCH = 3;
    // Within the reserved small-image pool.
    public static final int PRIORITY_SMALL_VISIBLE = 0;
    public static final int PRIORITY_SMALL_PREFETCH = 1;

    /** CDN width tiers. Bucketing display widths up to a tier means
     *  column-count changes often reuse the same cached image, and
     *  narrow cards stop downloading full 720w covers. */
    static final int[] COVER_TIERS = {160, 240, 360, 480, 640, 800, 1024, 1280};
    static final int[] AVATAR_TIERS = {64, 96, 128, 192};

    public static int tierWidth(int displayPx) {
        return tier(displayPx, COVER_TIERS, 720);
    }

    public static int avatarTierWidth(int displayPx) {
        return tier(displayPx, AVATAR_TIERS, 128);
    }

    private static int tier(int displayPx, int[] tiers, int fallback) {
        if (displayPx <= 0) return fallback;
        for (int t : tiers) if (displayPx <= t) return t;
        return tiers[tiers.length - 1];
    }

    /** hdslb CDN URL at the tier for the display size (aspect kept
     *  from wantW/wantH, default 16:9). Non-CDN or already-sized
     *  URLs pass through unchanged. */
    public static String sizedUrl(String url, int wantW, int wantH) {
        if (url == null || !url.contains("hdslb.com") || url.contains("@")) return url;
        int tw = tierWidth(wantW);
        int th = (wantW > 0 && wantH > 0)
                ? Math.max(1, Math.round(tw * (float) wantH / wantW))
                : Math.round(tw * 9f / 16f);
        return url + "@" + tw + "w_" + th + "h_1c.webp";
    }

    public static String avatarUrl(String url, int displayPx) {
        if (url == null || !url.contains("hdslb.com") || url.contains("@")) return url;
        int t = avatarTierWidth(displayPx);
        return url + "@" + t + "w_" + t + "h_1c.webp";
    }

    /** URL without its CDN size suffix: identity of the image across
     *  tiers, used to show a cached smaller tier as placeholder. */
    public static String baseUrl(String url) {
        if (url == null) return "";
        if (url.contains("hdslb.com")) {
            int at = url.indexOf('@');
            if (at > 0) return url.substring(0, at);
        }
        return url;
    }

    /** Main-pool priority for a visible item: settled-visible first,
     *  items bound mid-fling (likely to be skipped) below them. */
    public static int visiblePriority(boolean fastScrolling) {
        return fastScrolling ? PRIORITY_FAST_SCROLL : PRIORITY_VISIBLE;
    }

    /** A queued fetch is worth running only if some waiter still
     *  wants it or it is an explicit prefetch. */
    public static boolean shouldFetchQueued(int liveWaiters, boolean prefetch) {
        return liveWaiters > 0 || prefetch;
    }

    /** Fast fling: large per-event scroll delta (~20dp/event). */
    public static boolean isFastScroll(int dyPx, float density) {
        return Math.abs(dyPx) > 20f * Math.max(0.5f, density);
    }

    /** Prefetch is paused during fast flings and while video playback is active
     *  so background image decoding/downloading never competes with streaming. */
    public static boolean shouldPrefetch(boolean fastScrolling, boolean playbackActive) {
        return !fastScrolling && !playbackActive;
    }

    /** Prefetch window: the next two rows below the bound position.
     *  Returns {startInclusive, endExclusive}, empty when at end. */
    public static int[] prefetchRange(int position, int columns, int itemCount) {
        int cols = Math.max(1, columns);
        int start = Math.min(itemCount, position + cols);
        int end = Math.min(itemCount, position + cols * 3);
        if (end < start) end = start;
        return new int[]{start, end};
    }

    /** Bytes to evict from the disk cache: trim to 80% of cap once
     *  over it, so trimming is amortised instead of per-write. */
    public static long diskBytesToEvict(long totalBytes, long capBytes) {
        if (totalBytes <= capBytes) return 0;
        return totalBytes - capBytes * 4 / 5;
    }

    /** Power-of-two decode sample keeping both dimensions at or
     *  above the target where possible (CDN tiers normally make
     *  this 1; it guards oversized non-CDN originals). */
    public static int sampleSize(int srcW, int srcH, int maxDim, long maxPixels) {
        int sample = 1;
        while (srcW / sample > maxDim || srcH / sample > maxDim
                || (long) (srcW / sample) * (srcH / sample) > maxPixels) {
            sample *= 2;
        }
        return sample;
    }
}

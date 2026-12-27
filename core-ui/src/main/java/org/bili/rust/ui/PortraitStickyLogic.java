package org.bili.rust.ui;

/**
 * Pure geometry for the portrait-video sticky mini player (#1):
 * scrolling the page up shrinks the player from its expanded portrait
 * height to a 16:9 mini height pinned at the top; scrolling back to the
 * top restores it. Height is a deterministic function of scrollY so the
 * shrink follows the finger with no feedback loop.
 */
public final class PortraitStickyLogic {
    private PortraitStickyLogic() {}

    /** 16:9 mini height for a given player width. */
    public static int miniHeightPx(int widthPx) {
        return Math.max(0, Math.round(widthPx * 9f / 16f));
    }

    /** Scroll distance over which the shrink happens. */
    public static int shrinkRangePx(int expandedPx, int miniPx) {
        return Math.max(0, expandedPx - miniPx);
    }

    /** 0 = fully expanded, 1 = fully mini. */
    public static float progress(int scrollYPx, int expandedPx, int miniPx) {
        int range = shrinkRangePx(expandedPx, miniPx);
        if (range <= 0) return 0f;
        float p = (float) scrollYPx / range;
        return Math.max(0f, Math.min(1f, p));
    }

    /** Player height for a scroll offset; clamps at both ends. */
    public static int heightForScroll(int scrollYPx, int expandedPx, int miniPx) {
        if (expandedPx <= miniPx) return expandedPx;
        float p = progress(scrollYPx, expandedPx, miniPx);
        return Math.round(expandedPx - p * (expandedPx - miniPx));
    }

    public static boolean isMini(int scrollYPx, int expandedPx, int miniPx) {
        return shrinkRangePx(expandedPx, miniPx) > 0
                && progress(scrollYPx, expandedPx, miniPx) >= 0.98f;
    }
}

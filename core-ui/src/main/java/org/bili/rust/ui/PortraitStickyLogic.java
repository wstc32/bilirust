package org.bili.rust.ui;

/**
 * Pure geometry + nested-scroll arbitration for the portrait-video sticky
 * mini player.
 *
 * Three stages, finger-following in both directions:
 *   1. pull up:   player shrinks expanded -> 16:9 mini, content stays put;
 *   2. pull up:   content (related/comments) scrolls, player stays mini;
 *   3. pull down: content scrolls back to its top first, and only once it
 *      is at the top does the player expand again — it must never grow
 *      over content the user is still reading.
 *
 * The old model (height = f(contentScrollY)) ran stages 1+2 at the same
 * time and started expanding on any pull-down, covering content.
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
    public static float progress(int collapsePx, int expandedPx, int miniPx) {
        int range = shrinkRangePx(expandedPx, miniPx);
        if (range <= 0) return 0f;
        float p = (float) collapsePx / range;
        return Math.max(0f, Math.min(1f, p));
    }

    /** Player height for a collapse offset; clamps at both ends. */
    public static int heightForCollapse(int collapsePx, int expandedPx, int miniPx) {
        if (expandedPx <= miniPx) return expandedPx;
        int range = shrinkRangePx(expandedPx, miniPx);
        int c = Math.max(0, Math.min(range, collapsePx));
        return expandedPx - c;
    }

    /** Legacy name kept for callers/tests: scrollY is now the collapse offset. */
    public static int heightForScroll(int scrollYPx, int expandedPx, int miniPx) {
        return heightForCollapse(scrollYPx, expandedPx, miniPx);
    }

    public static boolean isMini(int collapsePx, int expandedPx, int miniPx) {
        return shrinkRangePx(expandedPx, miniPx) > 0
                && progress(collapsePx, expandedPx, miniPx) >= 0.98f;
    }

    /** Content counts as at-top within 1px (rounding from flings). */
    public static boolean isContentAtTop(int contentScrollYPx) {
        return contentScrollYPx <= 1;
    }

    /**
     * Distribute one scroll delta between player collapse and content.
     *
     * @param dyPx           &gt;0 finger up / scroll forward, &lt;0 pull down
     * @param collapsePx     current collapse in [0, rangePx]
     * @param rangePx        expanded-mini distance
     * @param contentScrollY current content scroll offset (&gt;=0)
     * @return {collapseDelta, contentDelta}; the two sum to dyPx unless the
     *         gesture runs past both ends (fully expanded + content at top
     *         pulling down), where the remainder is dropped (no overscroll
     *         expansion beyond the expanded height).
     */
    public static int[] consume(int dyPx, int collapsePx, int rangePx,
                                int contentScrollYPx) {
        int collapse = Math.max(0, Math.min(Math.max(0, rangePx), collapsePx));
        int contentY = Math.max(0, contentScrollYPx);
        if (dyPx > 0) {
            int collapseDelta = Math.min(dyPx, Math.max(0, rangePx - collapse));
            return new int[]{collapseDelta, dyPx - collapseDelta};
        }
        if (dyPx < 0) {
            // Content returns to its top first; only the remainder expands.
            int contentDelta = Math.max(dyPx, -contentY);
            int remaining = dyPx - contentDelta;
            int collapseDelta = Math.max(remaining, -collapse);
            return new int[]{collapseDelta, contentDelta};
        }
        return new int[]{0, 0};
    }

    /**
     * Snap target when the finger lifts mid-collapse with content at top:
     * past half -> mini, otherwise back to expanded. Returns -1 for no
     * snap (already at an end, or content scrolled so collapse is pinned).
     */
    public static int snapTargetPx(int collapsePx, int rangePx, int contentScrollYPx) {
        if (rangePx <= 0 || !isContentAtTop(contentScrollYPx)) return -1;
        if (collapsePx <= 0 || collapsePx >= rangePx) return -1;
        return collapsePx * 5 >= rangePx ? rangePx : 0;
    }

    /**
     * Direction-aware snap: a deliberate drag in either direction completes
     * that direction once it passes a small fraction of the range, instead
     * of snapping back (pull-down from mini used to need >80% expansion to
     * stick, which felt like the player could not be dragged at all).
     * lastDeltaPx >0 = last movement shrinking, <0 = expanding.
     */
    public static int snapTargetPx(int collapsePx, int rangePx,
                                   int contentScrollYPx, int lastDeltaPx) {
        if (rangePx <= 0 || !isContentAtTop(contentScrollYPx)) return -1;
        if (collapsePx <= 0 || collapsePx >= rangePx) return -1;
        int small = Math.max(24, rangePx / 12);
        if (lastDeltaPx > 0) return collapsePx >= small ? rangePx : 0;
        if (lastDeltaPx < 0) return collapsePx <= rangePx - small ? 0 : rangePx;
        return snapTargetPx(collapsePx, rangePx, contentScrollYPx);
    }

    /** Minimum uniform scale allowed during sticky collapse FIT scaling. */
    public static final float MIN_FIT_SCALE = 0.01f;

    /**
     * Uniform FIT scale factor derived strictly from current container height
     * divided by the expanded portrait height, clamped to (0, 1].
     */
    public static float fitScale(int currentHeightPx, int expandedHeightPx) {
        if (expandedHeightPx <= 0 || currentHeightPx >= expandedHeightPx) {
            return 1f;
        }
        if (currentHeightPx <= 0) {
            return MIN_FIT_SCALE;
        }
        float s = (float) currentHeightPx / (float) expandedHeightPx;
        return Math.max(MIN_FIT_SCALE, Math.min(1f, s));
    }

    /** Scaled video content height for the given container/expanded heights. */
    public static int fitHeightPx(int currentHeightPx, int expandedHeightPx) {
        if (expandedHeightPx <= 0) {
            return Math.max(0, currentHeightPx);
        }
        return Math.round(expandedHeightPx * fitScale(currentHeightPx, expandedHeightPx));
    }

    /** Scaled video content width preserving aspect ratio within expandedWidthPx. */
    public static int fitWidthPx(int expandedWidthPx, int currentHeightPx, int expandedHeightPx) {
        if (expandedWidthPx <= 0) {
            return 0;
        }
        return Math.min(expandedWidthPx,
                Math.max(0, Math.round(expandedWidthPx * fitScale(currentHeightPx, expandedHeightPx))));
    }

    /**
     * Vertical translation placing a fixed expandedHeightPx view's center at
     * the center of a clipped currentHeightPx container (top=0, bottom=currentHeightPx).
     */
    public static float centerTranslationYPx(int currentHeightPx, int expandedHeightPx) {
        if (expandedHeightPx <= 0 || currentHeightPx >= expandedHeightPx) {
            return 0f;
        }
        int clampedH = Math.max(0, currentHeightPx);
        return -((expandedHeightPx - clampedH) / 2f);
    }

    /** Single-side black letterbox width when scaledWidthPx sits centered in containerWidthPx. */
    public static float sideLetterboxPx(int containerWidthPx, int scaledWidthPx) {
        return Math.max(0f, (containerWidthPx - Math.max(0, scaledWidthPx)) / 2f);
    }

    /**
     * Playback must never stop because of shrink/expand: if it was playing
     * when the collapse started moving and is paused now while the collapse
     * is still changing (and the user did not pause), resume it. A user
     * pause at rest (collapse not changing) is respected.
     */
    public static boolean shouldResumePlayback(boolean wasPlayWhenReady,
                                               boolean isPlayWhenReady,
                                               boolean collapseChanging) {
        return wasPlayWhenReady && !isPlayWhenReady && collapseChanging;
    }
}

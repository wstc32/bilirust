package org.bili.rust.ui;

/**
 * Pure gesture arbitration shared by the three swipe surfaces:
 * home tab strip (left/right between tabs), video detail (left swipe into
 * UP space) and UP space (right swipe back). Kept Android-free so the
 * arbitration rules are unit-tested, not eyeballed.
 *
 * Rules:
 * - A gesture starting inside the system back-gesture edge zone is never
 *   claimed, so edge swipes keep meaning "back" and cannot double-fire.
 * - Horizontal wins only when clearly dominant over vertical, so vertical
 *   page scroll / sticky shrink and the player vertical gestures keep
 *   their drags; once claimed, direction is locked for the gesture.
 * - Follow-hand translation is damped at the ends (no neighbour tab).
 * - Commit on distance (&gt;25% width) or a clear fling in the swipe
 *   direction; otherwise snap back.
 */
public final class SwipeNavLogic {
    private SwipeNavLogic() {}

    public enum Claim { NONE, HORIZONTAL, VERTICAL }

    /** Edge zone (px) reserved for the system back gesture. */
    public static boolean startsInEdgeZone(float downX, float width, float edgePx) {
        return downX < edgePx || downX > width - edgePx;
    }

    public static Claim claim(float dx, float dy, float slopPx) {
        float ax = Math.abs(dx), ay = Math.abs(dy);
        if (ax > slopPx && ax > ay * 1.5f) return Claim.HORIZONTAL;
        if (ay > slopPx && ay > ax * 1.5f) return Claim.VERTICAL;
        return Claim.NONE;
    }

    /**
     * Follow-hand offset for tab paging: full follow when a neighbour
     * exists in the drag direction, rubber-band (0.35x) at the ends.
     * dx &lt; 0 = finger moving left = next tab.
     */
    public static float tabFollowOffset(float dx, int index, int count) {
        if (dx < 0 && index >= count - 1) return dx * 0.35f;
        if (dx > 0 && index <= 0) return dx * 0.35f;
        return dx;
    }

    /** Indicator position (tab index + fraction) while dragging. */
    public static float indicatorPosition(float dx, float width, int index, int count) {
        if (width <= 0 || count <= 0) return index;
        float pos = index - dx / width;
        return Math.max(0f, Math.min(count - 1f, pos));
    }

    /**
     * Target tab on release, or -1 to snap back. Fling velocity is px/s,
     * negative = moving left.
     */
    public static int tabCommitTarget(float dx, float velocityX, float width,
                                      int index, int count) {
        int dir = 0;
        if (dx < -width * 0.25f || velocityX < -900f) dir = 1;
        else if (dx > width * 0.25f || velocityX > 900f) dir = -1;
        if (dir == 0) return -1;
        int target = index + dir;
        return (target < 0 || target >= count) ? -1 : target;
    }

    /**
     * One-way swipe (detail -> UP space is left, UP space -> back is
     * right). Deliberately insensitive: a light/short drag or a bare
     * fling never commits (mis-touch guard); it takes a large drag
     * (55% of width), or a substantial drag (40%) finished with a
     * clear fling. Anything less snaps back.
     */
    public static boolean oneWayCommit(float dx, float velocityX, float width,
                                       boolean leftward) {
        float dist = leftward ? -dx : dx;
        float vel = leftward ? -velocityX : velocityX;
        return dist > width * 0.55f || (dist > width * 0.40f && vel > 1200f);
    }

    /** Follow offset for a one-way swipe: only the intended direction moves. */
    public static float oneWayFollowOffset(float dx, boolean leftward) {
        if (leftward) return Math.min(0f, dx);
        return Math.max(0f, dx);
    }

    /**
     * Adaptive settle duration in ms based on remaining travel fraction and
     * release fling velocity, clamped to [140, 260] ms for crisp no-overshoot feel.
     */
    public static long settleDurationMs(float remainingPx, float totalPx, float velocityPxPerSec) {
        float ratio = totalPx > 0f ? Math.min(1f, Math.max(0f, Math.abs(remainingPx) / totalPx)) : 1f;
        float base = 150f + 110f * ratio;
        float speedFactor = Math.min(1f, Math.abs(velocityPxPerSec) / 3000f);
        float adjusted = base * (1f - 0.30f * speedFactor);
        return Math.round(Math.max(140f, Math.min(260f, adjusted)));
    }

    /**
     * Target horizontal scrollX that centers a tab inside a scrollable strip,
     * clamped cleanly to [0, maxScroll].
     */
    public static int tabStripTargetScrollX(int tabLeft, int tabWidth, int stripWidth, int contentWidth) {
        return Math.round(tabStripExactScrollX(tabLeft, tabWidth, stripWidth, contentWidth));
    }

    /**
     * Exact float horizontal scrollX that centers a tab inside a scrollable strip,
     * clamped cleanly to [0, maxScroll].
     */
    public static float tabStripExactScrollX(float tabLeft, float tabWidth,
                                             float stripWidth, float contentWidth) {
        float maxScroll = Math.max(0f, contentWidth - stripWidth);
        if (maxScroll == 0f) return 0f;
        float target = tabLeft + (tabWidth - stripWidth) * 0.5f;
        return Math.max(0f, Math.min(maxScroll, target));
    }

    /**
     * Exact float horizontal scrollX interpolated across fractional tab position
     * from a single continuous clock/value with zero integer rounding.
     */
    public static float interpolateStripScrollX(float pos, int[] tabLefts, int[] tabWidths,
                                                int stripWidth, int contentWidth) {
        int count = Math.min(tabLefts != null ? tabLefts.length : 0,
                tabWidths != null ? tabWidths.length : 0);
        if (count == 0 || stripWidth <= 0) return 0f;
        float clamped = Math.max(0f, Math.min(count - 1f, pos));
        int base = (int) Math.floor(clamped);
        float frac = clamped - base;
        float start = tabStripExactScrollX(tabLefts[base], tabWidths[base], stripWidth, contentWidth);
        if (base + 1 < count && frac > 0f) {
            float end = tabStripExactScrollX(
                    tabLefts[base + 1], tabWidths[base + 1], stripWidth, contentWidth);
            return start + (end - start) * frac;
        }
        return start;
    }

    /**
     * Exact float indicator [left, width] in strip-content coordinates interpolated
     * linearly between adjacent tabs. Writes outLeftWidth[0] = left, outLeftWidth[1] = width.
     */
    public static void interpolateIndicatorBounds(float pos, int[] tabLefts, int[] tabWidths,
                                                  float widthRatio, float minWidth, float maxWidth,
                                                  float[] outLeftWidth) {
        if (outLeftWidth == null || outLeftWidth.length < 2) return;
        int count = Math.min(tabLefts != null ? tabLefts.length : 0,
                tabWidths != null ? tabWidths.length : 0);
        if (count == 0) {
            outLeftWidth[0] = 0f;
            outLeftWidth[1] = 0f;
            return;
        }
        float clamped = Math.max(0f, Math.min(count - 1f, pos));
        int base = (int) Math.floor(clamped);
        float frac = clamped - base;
        float startW = Math.max(minWidth, Math.min(maxWidth, tabWidths[base] * widthRatio));
        float startL = tabLefts[base] + (tabWidths[base] - startW) * 0.5f;
        if (base + 1 < count && frac > 0f) {
            float endW = Math.max(minWidth, Math.min(maxWidth, tabWidths[base + 1] * widthRatio));
            float endL = tabLefts[base + 1] + (tabWidths[base + 1] - endW) * 0.5f;
            outLeftWidth[0] = startL + (endL - startL) * frac;
            outLeftWidth[1] = startW + (endW - startW) * frac;
        } else {
            outLeftWidth[0] = startL;
            outLeftWidth[1] = startW;
        }
    }

    /** Integer portion for scrollTo(int, 0) paired with splitScrollFrac translationX. */
    public static int splitScrollInt(float exactScrollX) {
        return Math.max(0, (int) Math.floor(Math.max(0f, exactScrollX)));
    }

    /** Subpixel remainder in [0, 1) to apply as -frac child translationX. */
    public static float splitScrollFrac(float exactScrollX) {
        float clamped = Math.max(0f, exactScrollX);
        return clamped - splitScrollInt(clamped);
    }

    /** TranslationX for the outgoing/current feed derived from unified pagePos. */
    public static float feedTranslationXForPosition(float pagePos, int startIdx, float pageWidth) {
        return (startIdx - pagePos) * pageWidth;
    }

    /** TranslationX for the incoming/neighbor preview derived from unified pagePos. */
    public static float previewTranslationXForPosition(float pagePos, int neighborIdx, float pageWidth) {
        return (neighborIdx - pagePos) * pageWidth;
    }

    /**
     * Minimal horizontal scroll target for a focused TV nav pill or tablet chip:
     * only scrolls when the item enters or leaves the safe margin inside the viewport.
     */
    public static int tvNavScrollTarget(int currentScrollX, int viewportWidth,
                                        int itemLeft, int itemRight, int marginPx) {
        if (viewportWidth <= 0) return Math.max(0, currentScrollX);
        int visibleStart = currentScrollX + marginPx;
        int visibleEnd = currentScrollX + viewportWidth - marginPx;
        if (itemLeft < visibleStart) {
            return Math.max(0, itemLeft - marginPx);
        }
        if (itemRight > visibleEnd) {
            return Math.max(0, itemRight - viewportWidth + marginPx);
        }
        return Math.max(0, currentScrollX);
    }
}

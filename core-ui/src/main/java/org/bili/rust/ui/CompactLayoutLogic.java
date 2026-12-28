package org.bili.rust.ui;

/** Pure "shrink components, keep everything visible" decisions.
 *  Crowded scenes scale icons/text/padding down and ellipsize text,
 *  but never hide a control, never shrink a touch target below 40dp,
 *  and never let a card get narrower than a readable minimum. */
public final class CompactLayoutLogic {
    private CompactLayoutLogic() {}

    /** Minimum readable video-card width. Below this the title/UP row
     *  degenerates to ellipses, so column counts are clamped by it. */
    public static final float MIN_CARD_WIDTH_DP = 160f;
    public static final float MIN_TOUCH_DP = 40f;

    /** Largest column count whose cards stay >= MIN_CARD_WIDTH_DP
     *  inside the *content* width (screen minus sidebar/padding). */
    public static int maxColumnsForWidth(float contentWidthDp) {
        if (contentWidthDp <= 0) return 1;
        return Math.max(1, (int) (contentWidthDp / MIN_CARD_WIDTH_DP));
    }

    /** Clamp a user-chosen column count (0 = auto) to what fits. */
    public static int clampColumns(int requested, float contentWidthDp) {
        if (requested <= 0) return requested;
        return Math.min(requested, maxColumnsForWidth(contentWidthDp));
    }

    /** Auto columns: aim ~270dp cards, at least 2 when the content
     *  area can hold two readable cards, never above the clamp. */
    public static int autoColumns(float contentWidthDp) {
        int max = maxColumnsForWidth(contentWidthDp);
        if (max < 2) return 1;
        int aim = (int) (contentWidthDp / 270f);
        return Math.max(2, Math.min(max, Math.max(2, aim)));
    }

    /** HD sidebar: full 200dp only when content still gets >= 2
     *  readable columns; otherwise collapse to a 64dp icon rail. */
    public static float sidebarWidthDp(float screenWidthDp) {
        if (screenWidthDp - 200f >= MIN_CARD_WIDTH_DP * 2) return 200f;
        return 64f;
    }

    public static boolean sidebarCollapsed(float screenWidthDp) {
        return sidebarWidthDp(screenWidthDp) <= 64f;
    }

    /** Scale factor for icons/text in a crowded row: 1.0 at >=400dp
     *  available, shrinking to 0.82 at 280dp, floored there. */
    public static float crowdScale(float availableDp) {
        if (availableDp >= 400f) return 1f;
        if (availableDp <= 280f) return 0.82f;
        return 0.82f + (availableDp - 280f) / 120f * 0.18f;
    }

    /** Touch target after crowd scaling, never below the 40dp floor. */
    public static float touchTargetDp(float baseDp, float availableDp) {
        return Math.max(MIN_TOUCH_DP, baseDp * crowdScale(availableDp));
    }

    /** Card info-layer text size by actual card width: capsules and
     *  meta shrink on narrow cards instead of covering the cover. */
    public static float capsuleTextSp(float cardWidthDp) {
        if (cardWidthDp >= 240f) return 11.5f;
        if (cardWidthDp >= 180f) return 10.5f;
        return 10f;
    }
}

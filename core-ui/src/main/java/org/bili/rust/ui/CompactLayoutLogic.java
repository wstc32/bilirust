package org.bili.rust.ui;

/** Pure "shrink components, keep everything visible" decisions.
 *
 *  Owner rule (2026-12-28): a user-chosen column count is never
 *  blocked by screen width -- choosing 1..5 columns yields exactly
 *  that many columns, and the card components (title, capsules,
 *  UP row) shrink to stay presentable instead of anything being
 *  hidden. Only *auto* mode and the HD sidebar still reason about
 *  a readable minimum card width. Touch targets never go below
 *  40dp and the cover keeps its 16:9 ratio at every column count. */
public final class CompactLayoutLogic {
    private CompactLayoutLogic() {}

    /** Minimum readable video-card width, used by auto mode and the
     *  sidebar only -- never to override an explicit user choice. */
    public static final float MIN_CARD_WIDTH_DP = 160f;
    public static final float MIN_TOUCH_DP = 40f;
    public static final int MAX_USER_COLUMNS = 5;

    /** Largest column count whose cards stay >= MIN_CARD_WIDTH_DP
     *  inside the *content* width (screen minus sidebar/padding). */
    public static int maxColumnsForWidth(float contentWidthDp) {
        if (contentWidthDp <= 0) return 1;
        return Math.max(1, (int) (contentWidthDp / MIN_CARD_WIDTH_DP));
    }

    /** Explicit user choice: 0 = auto, otherwise exactly the chosen
     *  1..5 columns regardless of screen width. */
    public static int userColumns(int requested) {
        if (requested <= 0) return 0;
        return Math.min(MAX_USER_COLUMNS, requested);
    }

    /** Kept for call-site compatibility; width no longer clamps an
     *  explicit choice (components shrink instead, see class doc). */
    public static int clampColumns(int requested, float contentWidthDp) {
        return userColumns(requested);
    }

    /** Resolve the effective column count.
     *  @param requested      stored choice, 0 = auto
     *  @param hasExplicit    whether the user ever picked (distinguishes
     *                        "never set" from an explicit auto pick)
     *  @param defaultColumns column count when never set (Go: 1,
     *                        HD: 0 meaning auto)
     *  @param contentWidthDp content width for auto mode */
    public static int resolveColumns(int requested, boolean hasExplicit,
                                     int defaultColumns, float contentWidthDp) {
        if (!hasExplicit) {
            return defaultColumns > 0 ? userColumns(defaultColumns)
                    : autoColumns(contentWidthDp);
        }
        int user = userColumns(requested);
        return user > 0 ? user : autoColumns(contentWidthDp);
    }

    /** Auto columns: aim ~270dp cards, at least 2 when the content
     *  area can hold two readable cards, never above the readable max. */
    public static int autoColumns(float contentWidthDp) {
        int max = maxColumnsForWidth(contentWidthDp);
        if (max < 2) return 1;
        int aim = (int) (contentWidthDp / 270f);
        return Math.max(2, Math.min(max, Math.max(2, aim)));
    }

    /** HD left rail: the Go bottom bar rotated vertical -- icon over
     *  label (首页/动态/直播/我的) in an 84dp rail at every tablet
     *  width, 72dp in narrow split windows. The old 200dp sidebar
     *  ate a fifth of the screen and duplicated the mine page. */
    public static float sidebarWidthDp(float screenWidthDp) {
        return screenWidthDp >= 600f ? 84f : 72f;
    }

    /** Secondary sidebar rows are icon-only in the narrow rail;
     *  account name / section labels live in the mine page. */
    public static boolean sidebarCollapsed(float screenWidthDp) {
        return true;
    }

    /** HD dynamic feed columns (YouTube-tablet style): cards stay
     *  ~260-300dp instead of one Go card stretched across the
     *  tablet. Header strip always spans the full row. */
    public static int dynamicColumns(float contentWidthDp) {
        if (contentWidthDp >= 1180f) return 4;
        if (contentWidthDp >= 820f) return 3;
        if (contentWidthDp >= 500f) return 2;
        return 1;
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

    /** Title size by actual card width: single-column cards get a
     *  large bold title, multi-column cards scale down but stay
     *  readable down to 5 columns on a phone. */
    public static float titleTextSp(float cardWidthDp) {
        if (cardWidthDp >= 340f) return 17.5f;
        if (cardWidthDp >= 260f) return 15.5f;
        if (cardWidthDp >= 200f) return 14.5f;
        if (cardWidthDp >= 160f) return 13.5f;
        if (cardWidthDp >= 125f) return 12.5f;
        if (cardWidthDp >= 95f) return 11.5f;
        return 10.5f;
    }

    /** UP/meta row size by actual card width. */
    public static float metaTextSp(float cardWidthDp) {
        if (cardWidthDp >= 300f) return 12.5f;
        if (cardWidthDp >= 180f) return 11.5f;
        if (cardWidthDp >= 120f) return 10.5f;
        return 10f;
    }

    /** Card info-layer text size by actual card width: capsules
     *  shrink on narrow cards instead of covering the cover. */
    public static float capsuleTextSp(float cardWidthDp) {
        if (cardWidthDp >= 240f) return 11.5f;
        if (cardWidthDp >= 180f) return 10.5f;
        if (cardWidthDp >= 140f) return 10f;
        if (cardWidthDp >= 110f) return 9.5f;
        return 9f;
    }

    /** Danmaku count joins play+duration only when the cover is
     *  wide enough for all three without overlap; narrower cards
     *  keep play (left) + duration (right). */
    public static boolean showDanmakuOnCover(float cardWidthDp) {
        return cardWidthDp >= 150f;
    }

    /** Full meta (UP + plays + time) only on wide cards; narrower
     *  cards show the UP name alone so it is never truncated by
     *  the plays/time suffix (plays already sit on the cover). */
    public static boolean showFullMeta(float cardWidthDp) {
        return cardWidthDp >= 250f;
    }
}

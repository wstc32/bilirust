package org.bili.rust.ui;

/**
 * Pure dynamic-detail geometry and UI state decisions (unit-testable, no Android views).
 */
public final class DynamicDetailLogic {
    private DynamicDetailLogic() {}

    /** Cap single media height at 60% of window height so chrome, text and actions stay reachable. */
    public static final float MAX_HEIGHT_SCREEN_RATIO = 0.60f;
    /** Cap single media height relative to its rendered container width. */
    public static final float MAX_HEIGHT_WIDTH_RATIO = 1.15f;
    /** Fixed crop height ratio for long images (width * 1.05). */
    public static final float LONG_IMAGE_WIDTH_RATIO = 1.05f;
    /** Fallback aspect ratio when image dimension metadata is missing or invalid. */
    public static final float FALLBACK_ASPECT_RATIO = 0.75f;
    /** Minimum media height floor in dp (clamped down if the container cap is smaller). */
    public static final int MIN_HEIGHT_DP = 140;
    /** Minimum assumed content width in dp to guard against degenerate layout passes. */
    public static final float MIN_CONTENT_WIDTH_DP = 160f;
    /** Total horizontal inner padding inside a forwarded dynamic card (12dp * 2). */
    public static final float FORWARD_CARD_HORIZONTAL_PADDING_DP = 24f;

    /**
     * Rendered content width in dp after applying the shared centered max-width rule
     * (including Go short-landscape narrowing via {@link LandscapeLayoutLogic#effectiveMaxWidthDp}).
     */
    public static float contentWidthDp(float windowWidthDp, float windowHeightDp,
                                       int maxWidthDp, int minSideDp) {
        int effectiveMax = LandscapeLayoutLogic.effectiveMaxWidthDp(
                maxWidthDp, windowWidthDp, windowHeightDp);
        int sidePad = LandscapeLayoutLogic.centeredSidePaddingDp(
                windowWidthDp, effectiveMax, minSideDp);
        return Math.max(MIN_CONTENT_WIDTH_DP, windowWidthDp - sidePad * 2f);
    }

    /** Available media width inside a forwarded card nested in {@code contentWidthDp}. */
    public static float forwardContentWidthDp(float contentWidthDp) {
        return Math.max(MIN_CONTENT_WIDTH_DP, contentWidthDp - FORWARD_CARD_HORIZONTAL_PADDING_DP);
    }

    /**
     * Capped single-image height in dp:
     * height = clamp(rawH, min(MIN_HEIGHT_DP, cap), cap)
     * where cap = min(round(w * 1.15), round(windowHeightDp * 0.60)).
     */
    public static int singleImageHeightDp(float contentWidthDp, float windowHeightDp,
                                          int imgW, int imgH, boolean isLong) {
        float w = Math.max(MIN_CONTENT_WIDTH_DP, contentWidthDp);
        int widthCap = Math.round(w * MAX_HEIGHT_WIDTH_RATIO);
        int screenCap = windowHeightDp > 0f
                ? Math.round(windowHeightDp * MAX_HEIGHT_SCREEN_RATIO)
                : widthCap;
        int cap = Math.max(1, Math.min(widthCap, screenCap));
        int floor = Math.min(MIN_HEIGHT_DP, cap);

        int rawH;
        if (imgW <= 0 || imgH <= 0) {
            rawH = Math.round(w * FALLBACK_ASPECT_RATIO);
        } else if (isLong || (long) imgH * 2L > (long) imgW * 5L) {
            rawH = Math.round(w * LONG_IMAGE_WIDTH_RATIO);
        } else {
            rawH = Math.round(w * ((float) imgH / (float) imgW));
        }
        return Math.max(floor, Math.min(cap, rawH));
    }

    /** Compact count label next to the "评论" heading; empty when count <= 0. */
    public static String commentCountLabel(long count) {
        return count > 0 ? FormatUtils.formatCount(count) : "";
    }

    /**
     * Top comment status line. Returns empty string once comments are loaded so the
     * verbose 2-line banner stays hidden during normal reading.
     */
    public static String commentStatusText(boolean supported, boolean loading,
                                           boolean hasError, String errorMessage,
                                           int loadedCount, boolean isEnd) {
        if (!supported) return "该动态暂不支持评论";
        if (hasError) return "评论加载失败: " + (errorMessage != null ? errorMessage : "");
        if (loading && loadedCount == 0) return "评论加载中…";
        if (loadedCount == 0 && isEnd) return "暂无评论，来抢沙发";
        return "";
    }

    /** Lightweight footer text below loaded comments; empty when nothing is loaded yet. */
    public static String commentFooterText(int loadedCount, boolean isEnd) {
        if (loadedCount <= 0) return "";
        return isEnd ? "没有更多评论了" : "加载更多评论…";
    }

    /** Whether the composer send button should look active (brand pink). */
    public static boolean canSendComment(CharSequence text, boolean hasAttachment, boolean sending) {
        if (sending) return false;
        if (hasAttachment) return true;
        return text != null && text.toString().trim().length() > 0;
    }
}

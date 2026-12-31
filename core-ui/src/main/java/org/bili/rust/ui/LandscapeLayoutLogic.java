package org.bili.rust.ui;

/**
 * Pure width-aware layout geometry for HD tablets and wide landscape windows.
 * On narrow screens (< 600dp, i.e. Go phone), centered padding is 0 extra dp
 * and grid helpers keep single-column behavior unchanged.
 */
public final class LandscapeLayoutLogic {
    private LandscapeLayoutLogic() {}

    public static final float TABLET_MIN_WIDTH_DP = 600f;
    public static final int READER_MAX_WIDTH_DP = 760;
    public static final int FORM_MAX_WIDTH_DP = 840;
    public static final int MINE_MAX_WIDTH_DP = 840;
    public static final int DIALOG_STANDARD_MAX_DP = 580;
    public static final int DIALOG_CONTENT_MAX_DP = 760;
    public static final int QR_CARD_MAX_DP = 460;
    public static final int SCAN_OVERLAY_MAX_DP = 640;

    public static boolean isWideScreen(float widthDp) {
        return widthDp >= TABLET_MIN_WIDTH_DP;
    }

    public static boolean isLandscapeTablet(float widthDp, float heightDp) {
        return isWideScreen(widthDp) && widthDp > heightDp;
    }

    /**
     * Horizontal side padding (per side, in dp) that centers content within
     * {@code maxContentWidthDp} on wide screens while preserving {@code minSidePaddingDp}
     * on narrow screens.
     */
    public static int centeredSidePaddingDp(float availableWidthDp,
                                             int maxContentWidthDp,
                                             int minSidePaddingDp) {
        int minPad = Math.max(0, minSidePaddingDp);
        if (!isWideScreen(availableWidthDp) || maxContentWidthDp <= 0) {
            return minPad;
        }
        int computed = Math.round((availableWidthDp - maxContentWidthDp) / 2f);
        return Math.max(minPad, computed);
    }

    public static int dialogWidthDp(float windowWidthDp, int maxDialogWidthDp, float narrowRatio) {
        float w = Math.max(240f, windowWidthDp);
        int maxW = Math.max(220, maxDialogWidthDp);
        if (isWideScreen(w)) {
            return Math.min(maxW, Math.round(w * 0.88f));
        }
        float ratio = Math.max(0.5f, Math.min(1f, narrowRatio));
        return Math.min(maxW, Math.round(w * ratio));
    }

    public static int dialogMaxHeightDp(float windowHeightDp, float ratio) {
        float h = Math.max(240f, windowHeightDp);
        float r = Math.max(0.4f, Math.min(0.95f, ratio));
        return Math.round(h * r);
    }

    public static int mineLibraryColumns(float contentWidthDp) {
        return contentWidthDp >= 640f ? 2 : 1;
    }

    public static int mineActionColumns(float contentWidthDp) {
        return contentWidthDp >= 640f ? 2 : 1;
    }

    public static int upSpaceGridColumns(float dialogWidthDp) {
        return dialogWidthDp >= 560f ? 2 : 1;
    }
}

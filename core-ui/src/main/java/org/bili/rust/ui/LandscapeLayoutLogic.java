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

    // Go short-landscape (e.g. ~800x360dp) thresholds & caps
    public static final float SHORT_LANDSCAPE_MAX_HEIGHT_DP = 500f;
    public static final int SHORT_LANDSCAPE_FORM_MAX_DP = 640;
    public static final int SHORT_LANDSCAPE_READER_MAX_DP = 680;
    public static final int PHONE_LIVE_DRAWER_MAX_DP = 320;
    public static final int BOTTOM_NAV_COMPACT_HEIGHT_DP = 44;
    public static final int BOTTOM_NAV_DEFAULT_MIN_HEIGHT_DP = 80;
    public static final int BOTTOM_NAV_MAX_SAFE_INSET_DP = 64;

    // TV overscan safe margins (~5% of 960x540dp)
    public static final int TV_OVERSCAN_H_DP = 48;
    public static final int TV_OVERSCAN_V_DP = 27;

    public static boolean isWideScreen(float widthDp) {
        return widthDp >= TABLET_MIN_WIDTH_DP;
    }

    public static boolean isLandscapeTablet(float widthDp, float heightDp) {
        return isWideScreen(widthDp) && widthDp > heightDp;
    }

    /**
     * Short landscape window (typical Go phone rotated: ~800x360dp).
     * HD tablets (~960x600dp) and TV (~960x540dp) return false so their paths stay unchanged.
     */
    public static boolean isShortLandscape(float widthDp, float heightDp) {
        return isWideScreen(widthDp) && widthDp > heightDp
                && heightDp > 0f && heightDp < SHORT_LANDSCAPE_MAX_HEIGHT_DP;
    }

    /**
     * Go landscape feed column count targeting ~260dp cards, clamped to 2..4.
     * Used only for unset default and explicit auto when rotated wide.
     */
    public static int phoneLandscapeColumns(float contentWidthDp) {
        return Math.max(2, Math.min(4, Math.round(Math.max(0f, contentWidthDp) / 260f)));
    }

    /**
     * Effective Go feed column count:
     * - Explicit user pick 1..5 is honoured verbatim regardless of orientation/width.
     * - Explicit auto uses phoneLandscapeColumns in wide landscape, autoColumns otherwise.
     * - Unset default is 1 in portrait and phoneLandscapeColumns in wide landscape.
     */
    public static int resolvePhoneFeedColumns(int requested, boolean hasExplicit,
                                              float contentWidthDp,
                                              float windowWidthDp, float windowHeightDp) {
        boolean wideLand = isLandscapeTablet(windowWidthDp, windowHeightDp);
        if (hasExplicit) {
            int user = CompactLayoutLogic.userColumns(requested);
            if (user > 0) return user;
            return wideLand
                    ? phoneLandscapeColumns(contentWidthDp)
                    : CompactLayoutLogic.autoColumns(contentWidthDp);
        }
        return wideLand ? phoneLandscapeColumns(contentWidthDp) : 1;
    }

    /**
     * Narrows HD 760/840dp caps in Go short landscape so content truly centers on ~800dp width.
     * HD tablets, TV, and Go portrait keep {@code baseMaxWidthDp} unchanged.
     */
    public static int effectiveMaxWidthDp(int baseMaxWidthDp, float windowWidthDp, float windowHeightDp) {
        if (!isShortLandscape(windowWidthDp, windowHeightDp)) {
            return baseMaxWidthDp;
        }
        if (baseMaxWidthDp >= FORM_MAX_WIDTH_DP) {
            return SHORT_LANDSCAPE_FORM_MAX_DP;
        }
        if (baseMaxWidthDp >= READER_MAX_WIDTH_DP) {
            return SHORT_LANDSCAPE_READER_MAX_DP;
        }
        return baseMaxWidthDp;
    }

    public static boolean shouldUseSettingsTwoPane(float widthDp, float heightDp) {
        return isWideScreen(widthDp) && !isShortLandscape(widthDp, heightDp);
    }

    public static int phoneLiveDrawerWidthDp(float windowWidthDp) {
        return Math.min(PHONE_LIVE_DRAWER_MAX_DP, Math.round(Math.max(240f, windowWidthDp) * 0.45f));
    }

    public static int clampedBottomNavInsetDp(int insetDp) {
        return Math.max(0, Math.min(BOTTOM_NAV_MAX_SAFE_INSET_DP, insetDp));
    }

    public static int clampedBottomNavHeightDp(int baseHeightDp, int insetDp) {
        return Math.max(BOTTOM_NAV_COMPACT_HEIGHT_DP, baseHeightDp)
                + clampedBottomNavInsetDp(insetDp);
    }

    public static int resolveBottomNavMinHeightPx(boolean shortLandscape,
                                                  int originalMinHeightPx,
                                                  float density) {
        float d = Math.max(1f, density);
        if (shortLandscape) {
            return Math.round(BOTTOM_NAV_COMPACT_HEIGHT_DP * d);
        }
        if (originalMinHeightPx > 0) {
            return originalMinHeightPx;
        }
        return Math.round(BOTTOM_NAV_DEFAULT_MIN_HEIGHT_DP * d);
    }

    public static int tvSafeHorizontalPaddingDp(int insetDp) {
        return Math.max(TV_OVERSCAN_H_DP, Math.max(0, insetDp));
    }

    public static int tvSafeVerticalPaddingDp(int insetDp) {
        return Math.max(TV_OVERSCAN_V_DP, Math.max(0, insetDp));
    }

    public static int tvGridColumns(float widthDp) {
        return Math.max(3, Math.min(6, Math.round(widthDp / 270f)));
    }

    public static int tvSearchResultColumns(float widthDp, float keyboardPaneDp) {
        float avail = Math.max(240f, widthDp - TV_OVERSCAN_H_DP * 2f - keyboardPaneDp - 34f);
        return Math.max(2, Math.min(4, Math.round(avail / 240f)));
    }

    public static int tvBangumiColumns(float widthDp) {
        return Math.max(3, Math.min(6, Math.round(Math.max(240f, widthDp - TV_OVERSCAN_H_DP * 2f) / 175f)));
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

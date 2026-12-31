package org.bili.rust.ui;

/**
 * Pure geometry helpers for status-bar scrim sizing and top safe-inset distribution
 * across Phone and Tablet main shells.
 */
public final class TopBarInsetLogic {
    private TopBarInsetLogic() {}

    public static int scrimHeightPx(int safeInsetTop) {
        return Math.max(0, safeInsetTop);
    }

    public static int childTopPaddingPx(int baseTopPadding, int safeInsetTop, boolean handledByScrim) {
        return Math.max(0, baseTopPadding) + (handledByScrim ? 0 : Math.max(0, safeInsetTop));
    }

    public static int headerInsetTopPx(int safeInsetTop, boolean handledByScrim) {
        return handledByScrim ? 0 : Math.max(0, safeInsetTop);
    }

    public static int contentTopInWindowPx(int scrimHeightPx, int appBarOffsetPx, int topPaddingPx) {
        return Math.max(0, scrimHeightPx) + Math.max(0, topPaddingPx) + appBarOffsetPx;
    }

    public static boolean overlapsStatusBar(int contentTopPx, int safeInsetTop) {
        return safeInsetTop > 0 && contentTopPx < safeInsetTop;
    }

    public static int refreshStartOffsetPx(int safeInsetTop, boolean handledByScrim) {
        return handledByScrim ? 0 : Math.max(0, safeInsetTop);
    }

    public static int refreshEndOffsetPx(int safeInsetTop, int pullDistancePx, boolean handledByScrim) {
        return refreshStartOffsetPx(safeInsetTop, handledByScrim) + Math.max(0, pullDistancePx);
    }

    /** Prefer the live WindowInsets top value; fall back to android:dimen/status_bar_height if 0. */
    public static int effectiveStatusBarInsetPx(int reportedInsetTopPx, int fallbackStatusBarHeightPx) {
        return reportedInsetTopPx > 0 ? reportedInsetTopPx : Math.max(0, fallbackStatusBarHeightPx);
    }

    /** Resting start offset above the top edge so the refresh spinner stays hidden until pulled. */
    public static int refreshHiddenStartOffsetPx(int safeInsetTop, int circleDiameterPx, boolean handledByScrim) {
        return refreshStartOffsetPx(safeInsetTop, handledByScrim) - Math.max(0, circleDiameterPx);
    }
}

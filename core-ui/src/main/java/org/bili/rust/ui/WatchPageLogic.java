package org.bili.rust.ui;

/**
 * Below-player state for the phone watch page: related videos and the
 * expanded comment list are mutually exclusive. When comments are
 * expanded the related list hides completely — it used to sit right
 * above the docked comment composer, so swiping through comments
 * easily mistouched a recommended video. Collapsing comments restores
 * the related list. The composer itself is always docked at the bottom
 * safe area and is not part of this state.
 */
public final class WatchPageLogic {
    private WatchPageLogic() {}

    /** Related list visible only when comments are collapsed (never live). */
    public static boolean relatedVisible(boolean commentsExpanded, boolean isLive) {
        return !commentsExpanded && !isLive;
    }

    /** Full comment list visible only in the expanded state (never live). */
    public static boolean commentListVisible(boolean commentsExpanded, boolean isLive) {
        return commentsExpanded && !isLive;
    }

    /** Collapsed preview (精选评论) shows when the full list does not. */
    public static boolean commentPreviewVisible(boolean commentsExpanded, boolean isLive) {
        return !commentsExpanded && !isLive;
    }
}

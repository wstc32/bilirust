package org.bili.rust.ui;

/**
 * Pure state machine for tablet live room layouts and fullscreen behavior.
 * Keeps landscape fullscreen drawer completely separate from phone portrait bubble overlays.
 */
public final class LiveFullscreenLogic {
    private LiveFullscreenLogic() {}

    public enum Mode {
        SPLIT_PANE,
        LANDSCAPE_FULLSCREEN,
        LANDSCAPE_FULLSCREEN_CHAT,
        PORTRAIT_FULLSCREEN_BUBBLE
    }

    public enum BackAction {
        EXIT_FULLSCREEN,
        EXIT_ROOM
    }

    public static Mode resolveMode(boolean isLandscapeWindow,
                                   float windowWidthDp,
                                   boolean userFullscreen,
                                   boolean landscapeChatOpen,
                                   boolean isPortraitStream,
                                   boolean isVoiceRoom,
                                   boolean isCoStream) {
        if (!isLandscapeWindow && !isCoStream && (isPortraitStream || isVoiceRoom)) {
            return Mode.PORTRAIT_FULLSCREEN_BUBBLE;
        }
        if (userFullscreen) {
            if (isLandscapeWindow) {
                return landscapeChatOpen
                        ? Mode.LANDSCAPE_FULLSCREEN_CHAT
                        : Mode.LANDSCAPE_FULLSCREEN;
            }
            return Mode.LANDSCAPE_FULLSCREEN;
        }
        return Mode.SPLIT_PANE;
    }

    public static BackAction onBackAction(Mode mode) {
        if (mode == Mode.LANDSCAPE_FULLSCREEN || mode == Mode.LANDSCAPE_FULLSCREEN_CHAT) {
            return BackAction.EXIT_FULLSCREEN;
        }
        return BackAction.EXIT_ROOM;
    }

    public static int splitChatPaneWidthDp(float windowWidthDp) {
        return Math.max(320, Math.min(380, Math.round(windowWidthDp * 0.35f)));
    }

    public static boolean shouldUsePortraitBubble(Mode mode) {
        return mode == Mode.PORTRAIT_FULLSCREEN_BUBBLE;
    }

    public static boolean shouldUseLandscapeDrawer(Mode mode) {
        return mode == Mode.LANDSCAPE_FULLSCREEN_CHAT;
    }

    public static boolean shouldSyncTopChromeWithController(Mode mode) {
        return mode == Mode.LANDSCAPE_FULLSCREEN || mode == Mode.LANDSCAPE_FULLSCREEN_CHAT;
    }
}

package org.bili.rust.ui;

/**
 * Co-stream （连线） recognition + layout math, pure for unit tests.
 *
 * The server composites co-stream seats into one stream: two portrait
 * seats side by side land near 1:1..1.13, three seats (big left + two
 * right) near 1:1, multi-seat PK main+column near 1.1. A single portrait
 * stream is ~0.56 (9:16) and a normal landscape stream >=1.5 (16:9 /
 * 16:10), so the 0.80..1.35 band in a portrait window is the composite
 * signature. An explicit room-field flag from Rust also counts.
 * Voice halls are never co-stream presentation.
 */
public final class LiveCoStreamLogic {
    private LiveCoStreamLogic() {}

    public static boolean isCoStream(float aspect, boolean roomFlag, boolean voiceRoom) {
        if (voiceRoom) return false;
        if (roomFlag) return true;
        return aspect >= 0.80f && aspect <= 1.35f;
    }

    /** Video box height for full-width FIT (never crop the composite). */
    public static int videoBoxHeightPx(int screenW, int screenH, float aspect) {
        if (screenW <= 0 || aspect <= 0f) return 0;
        int boxH = Math.round(screenW / aspect);
        // Keep room for the chat bubbles + input below (official layout).
        int cap = (int) (screenH * 0.58f);
        return Math.min(boxH, cap);
    }
}

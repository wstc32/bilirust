package org.bili.rust.player;

/**
 * Live danmaku pacing, modelled on the reference implementation checked
 * read-only on the owner's 2060 machine (wiliwili-yoga LiveDanmakuCore):
 * incoming messages join a bounded queue (cap 100, oldest dropped) and are
 * promoted to screen one at a time only when a scroll track's tail has
 * entered (track free time = start + textLength * 1.05 / speed), with each
 * promoted item in a batch staggered by 80ms so a burst never lands in the
 * same frame. Here the stagger is doubled to 160ms for the one-by-one feel
 * and the queue lag is capped so stale danmaku is dropped instead of
 * trailing the room by seconds.
 */
public final class LiveDanmakuPacing {
    private LiveDanmakuPacing() {}

    /** Per-item stagger when scheduling a burst (ms). */
    public static final long STAGGER_MS = 160L;
    /** Max scheduling lag behind wall clock; beyond it, drop the item. */
    public static final long MAX_LAG_MS = 4_000L;
    /** Bounded queue, as in the reference (cap 100). */
    public static final int MAX_QUEUE = 100;

    /**
     * Scheduled on-screen time for the next queued item, or -1 to drop it
     * (queue already trailing too far behind the room).
     */
    public static long schedule(long nowMs, long lastScheduledMs) {
        long at = Math.max(nowMs + 40L, lastScheduledMs + STAGGER_MS);
        if (at - nowMs > MAX_LAG_MS) return -1L;
        return at;
    }

    /** Track tail-entry delay: how long until the next item may enter the
     *  same track without overlap (length * 1.05 / speed). */
    public static long trackTailDelayMs(float textWidthPx, float speedPxPerSec) {
        if (speedPxPerSec <= 0f) return 0L;
        return Math.round(textWidthPx * 1.05f / speedPxPerSec * 1000f);
    }
}

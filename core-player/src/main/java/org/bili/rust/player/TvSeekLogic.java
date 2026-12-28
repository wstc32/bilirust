package org.bili.rust.player;

/**
 * TV remote seek: tap = one step, long-press = scrub preview that
 * accelerates past hold thresholds. Pure logic, unit-tested.
 */
public final class TvSeekLogic {
    public static final long TAP_STEP_MS = 10_000L;
    public static final long HOLD_THRESHOLD_MS = 600L;

    private TvSeekLogic() {}

    /** Scrub velocity (ms of video per real second) by hold time. */
    public static long velocityMsPerSec(long holdMs, long durationMs) {
        long v;
        if (holdMs < HOLD_THRESHOLD_MS) v = 0;
        else if (holdMs < 1_500L) v = 15_000L;
        else if (holdMs < 3_000L) v = 45_000L;
        else if (holdMs < 5_000L) v = 120_000L;
        else v = 300_000L;
        if (durationMs > 0) {
            // Never cross the whole video in under ~8 seconds.
            v = Math.min(v, Math.max(15_000L, durationMs / 8L));
        }
        return v;
    }

    public static boolean isTap(long holdMs) {
        return holdMs < HOLD_THRESHOLD_MS;
    }

    public static long clampTarget(long targetMs, long durationMs) {
        long max = durationMs > 0 ? durationMs : Long.MAX_VALUE;
        return Math.max(0L, Math.min(max, targetMs));
    }

    /** Advance a scrub target by one tick. */
    public static long advance(long targetMs, int direction, long holdMs,
                               long tickMs, long durationMs) {
        long delta = velocityMsPerSec(holdMs, durationMs) * tickMs / 1000L;
        return clampTarget(targetMs + direction * delta, durationMs);
    }
}

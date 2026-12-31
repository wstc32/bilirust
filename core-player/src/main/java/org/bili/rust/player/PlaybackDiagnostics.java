package org.bili.rust.player;

import android.util.Log;

/**
 * Sanitized diagnostic logging helper for playback lifecycle, startup latency, buffering stats,
 * error codes, failover/downgrade actions, and LoadControl parameters.
 *
 * <p>Uses {@link Log#w(String, String)} so release builds and OEM ROM logd filters retain entries.
 * Never logs URLs, query parameters, cookies, tokens, or access keys.
 */
public final class PlaybackDiagnostics {
    public static final String TAG = "BiliPlay";

    private PlaybackDiagnostics() {}

    /**
     * Produces a sanitized short tag for a video or live room without exposing full identifiers
     * or any URL/query content.
     */
    public static String sanitizeVideoTag(String bvid, long liveRoomId) {
        if (liveRoomId > 0L) {
            return "live:" + (Math.abs(liveRoomId) % 10_000L);
        }
        if (bvid == null) {
            return "none";
        }
        String trimmed = bvid.trim();
        if (trimmed.isEmpty()) {
            return "none";
        }
        // Defensively strip any URL/query if a caller ever passed unexpected text.
        if (trimmed.contains("://") || trimmed.contains("?") || trimmed.contains("&") || trimmed.contains("=")) {
            int hash = Math.abs(trimmed.hashCode()) % 10_000;
            return "ref:" + hash;
        }
        if (trimmed.length() > 4) {
            return "bv:..." + trimmed.substring(trimmed.length() - 4);
        }
        return "bv:" + trimmed;
    }

    public static String formatLoadControl(PlaybackBufferConfig cfg) {
        if (cfg == null) {
            return "load_control=null";
        }
        return "load_control"
                + " min_ms=" + cfg.minBufferMs
                + " max_ms=" + cfg.maxBufferMs
                + " play_ms=" + cfg.bufferForPlaybackMs
                + " rebuf_ms=" + cfg.bufferForPlaybackAfterRebufferMs
                + " back_ms=" + cfg.backBufferMs
                + " target_mb=" + (cfg.targetBufferBytes / (1024 * 1024))
                + " conn_ms=" + cfg.connectTimeoutMs
                + " read_ms=" + cfg.readTimeoutMs
                + " retries=" + cfg.maxSameUrlRetries
                + " low_ram=" + cfg.lowRam;
    }

    public static String formatFirstFrame(String videoTag, long startupMs, int qn, int backupIdx) {
        return "first_frame"
                + " v=" + safeField(videoTag)
                + " startup_ms=" + Math.max(0L, startupMs)
                + " qn=" + qn
                + " backup=" + backupIdx;
    }

    public static String formatBufferingSummary(
            String videoTag, int bufCount, long totalBufMs, long currentStallMs) {
        return "buffering"
                + " v=" + safeField(videoTag)
                + " count=" + Math.max(0, bufCount)
                + " total_ms=" + Math.max(0L, totalBufMs)
                + " last_ms=" + Math.max(0L, currentStallMs);
    }

    public static String formatError(
            String videoTag, int errorCode, String errorName, int backupIdx, String action) {
        return "error"
                + " v=" + safeField(videoTag)
                + " code=" + errorCode
                + " name=" + safeField(errorName)
                + " backup=" + backupIdx
                + " action=" + safeField(action);
    }

    public static String formatRecovery(
            String videoTag,
            String action,
            int fromQn,
            int toQn,
            int backupIdx,
            int attempt,
            String reason) {
        return "recovery"
                + " v=" + safeField(videoTag)
                + " action=" + safeField(action)
                + " from_qn=" + fromQn
                + " to_qn=" + toQn
                + " backup=" + backupIdx
                + " attempt=" + attempt
                + " reason=" + safeField(reason);
    }

    public static String formatLifecycle(
            String host, String event, String videoTag, int instanceHash) {
        return "lifecycle"
                + " host=" + safeField(host)
                + " event=" + safeField(event)
                + " v=" + safeField(videoTag)
                + " inst=" + Integer.toHexString(instanceHash);
    }

    private static String safeField(String s) {
        if (s == null || s.isEmpty()) return "-";
        // Defensively guard against accidental URL/query leakage.
        if (s.contains("://") || s.contains("?") || s.contains("cookie") || s.contains("access_key")) {
            return "redacted";
        }
        return s.replace(' ', '_');
    }

    private static void emitWarn(String message) {
        try {
            Log.w(TAG, message);
        } catch (Throwable ignored) {
            // Safe no-op in pure JVM unit tests or restricted environments.
        }
    }

    public static void logLoadControl(PlaybackBufferConfig cfg) {
        emitWarn(formatLoadControl(cfg));
    }

    public static void logFirstFrame(String videoTag, long startupMs, int qn, int backupIdx) {
        emitWarn(formatFirstFrame(videoTag, startupMs, qn, backupIdx));
    }

    public static void logBufferingSummary(
            String videoTag, int bufCount, long totalBufMs, long currentStallMs) {
        emitWarn(formatBufferingSummary(videoTag, bufCount, totalBufMs, currentStallMs));
    }

    public static void logError(
            String videoTag, int errorCode, String errorName, int backupIdx, String action) {
        emitWarn(formatError(videoTag, errorCode, errorName, backupIdx, action));
    }

    public static void logRecovery(
            String videoTag,
            String action,
            int fromQn,
            int toQn,
            int backupIdx,
            int attempt,
            String reason) {
        emitWarn(formatRecovery(videoTag, action, fromQn, toQn, backupIdx, attempt, reason));
    }

    public static void logLifecycle(
            String host, String event, String videoTag, int instanceHash) {
        emitWarn(formatLifecycle(host, event, videoTag, instanceHash));
    }
}

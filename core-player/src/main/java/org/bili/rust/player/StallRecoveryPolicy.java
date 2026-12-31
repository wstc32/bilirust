package org.bili.rust.player;

import java.util.List;

/**
 * Pure stall-detection and self-healing escalation policy.
 *
 * <p>Escalation ladder:
 * <ol>
 *   <li>Switch to next DASH backup URL / CDN node</li>
 *   <li>Step down one quality tier from available tracks</li>
 *   <li>Switch to compatible AVC/H.264 stream</li>
 *   <li>Switch to durl fallback stream if available</li>
 *   <li>Give up and notify user clearly (bounded by {@link #MAX_RECOVERY_ATTEMPTS})</li>
 * </ol>
 */
public final class StallRecoveryPolicy {
    public static final long STARTUP_STALL_THRESHOLD_MS = 10_000L;
    public static final long REBUFFER_STALL_THRESHOLD_MS = 8_000L;
    public static final long RECOVERY_COOLDOWN_MS = 5_000L;
    public static final long STABLE_RESET_MS = 15_000L;
    public static final int MAX_RECOVERY_ATTEMPTS = 4;

    public enum Action {
        NONE,
        SWITCH_BACKUP,
        DOWNGRADE_QUALITY,
        AVC_FALLBACK,
        DURL_FALLBACK,
        GIVE_UP
    }

    public static final class Decision {
        public final Action action;
        public final int targetQn;
        public final String reasonCode;
        public final String userMessage;

        public Decision(Action action, int targetQn, String reasonCode, String userMessage) {
            this.action = action;
            this.targetQn = targetQn;
            this.reasonCode = reasonCode != null ? reasonCode : "";
            this.userMessage = userMessage != null ? userMessage : "";
        }
    }

    private StallRecoveryPolicy() {}

    public static boolean isStallTimedOut(
            boolean hasStartedPlayback,
            long bufferingDurationMs,
            long sinceLastRecoveryMs) {
        long threshold = hasStartedPlayback ? REBUFFER_STALL_THRESHOLD_MS : STARTUP_STALL_THRESHOLD_MS;
        return bufferingDurationMs >= threshold && sinceLastRecoveryMs >= RECOVERY_COOLDOWN_MS;
    }

    public static boolean shouldResetAttempts(boolean isPlaying, long stablePlayingDurationMs) {
        return isPlaying && stablePlayingDurationMs >= STABLE_RESET_MS;
    }

    /**
     * Returns the highest available qn strictly lower than {@code currentQn}, or 0 if none.
     */
    public static int findNextLowerQn(int currentQn, List<Integer> availableQns) {
        if (currentQn <= 0 || availableQns == null || availableQns.isEmpty()) {
            return 0;
        }
        int best = 0;
        for (Integer qnObj : availableQns) {
            if (qnObj == null) continue;
            int qn = qnObj;
            if (qn > 0 && qn < currentQn && qn > best) {
                best = qn;
            }
        }
        return best;
    }

    public static String qnShortLabel(int qn) {
        switch (qn) {
            case 127: return "8K";
            case 126: return "杜比视界";
            case 125: return "HDR";
            case 120: return "4K";
            case 116: return "1080P60";
            case 112: return "1080P+";
            case 80: return "1080P";
            case 64: return "720P";
            case 32: return "480P";
            case 16: return "360P";
            default: return qn + "P";
        }
    }

    public static Decision decideNextAction(
            int attemptsUsed,
            int currentBackupIndex,
            int maxBackups,
            int currentQn,
            List<Integer> availableQns,
            boolean forceAvcFallback,
            boolean triedDurlFallback,
            boolean hasDurlFallback) {
        if (attemptsUsed >= MAX_RECOVERY_ATTEMPTS) {
            return new Decision(
                    Action.GIVE_UP,
                    0,
                    "stall_exhausted",
                    "网络持续卡顿，请检查网络或手动切换低画质");
        }
        if (currentBackupIndex < maxBackups) {
            return new Decision(
                    Action.SWITCH_BACKUP,
                    0,
                    "stall_switch_backup",
                    "网络卡顿，已自动切换播放线路");
        }
        int lowerQn = findNextLowerQn(currentQn, availableQns);
        if (lowerQn > 0) {
            return new Decision(
                    Action.DOWNGRADE_QUALITY,
                    lowerQn,
                    "stall_downgrade_qn",
                    "网络卡顿，已自动降至 " + qnShortLabel(lowerQn));
        }
        if (!forceAvcFallback) {
            return new Decision(
                    Action.AVC_FALLBACK,
                    0,
                    "stall_avc_fallback",
                    "播放卡顿，已切换兼容编码线路 (AVC)");
        }
        if (!triedDurlFallback && hasDurlFallback) {
            return new Decision(
                    Action.DURL_FALLBACK,
                    0,
                    "stall_durl_fallback",
                    "网络卡顿，已切换备用兼容线路");
        }
        return new Decision(
                Action.GIVE_UP,
                0,
                "stall_exhausted",
                "网络持续卡顿，请检查网络或手动切换低画质");
    }
}

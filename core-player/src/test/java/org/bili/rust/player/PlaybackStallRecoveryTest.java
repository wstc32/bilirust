package org.bili.rust.player;

import androidx.media3.common.C;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlaybackStallRecoveryTest {

    @Test
    public void stallTimeoutRespectsStartupRebufferAndCooldown() {
        // Before first playback: threshold is 10s
        assertFalse(StallRecoveryPolicy.isStallTimedOut(false, 9_999L, 60_000L));
        assertTrue(StallRecoveryPolicy.isStallTimedOut(false, 10_000L, 60_000L));
        // After playback started: threshold is 8s
        assertFalse(StallRecoveryPolicy.isStallTimedOut(true, 7_999L, 60_000L));
        assertTrue(StallRecoveryPolicy.isStallTimedOut(true, 8_000L, 60_000L));
        // Cooldown prevents rapid thrashing
        assertFalse(StallRecoveryPolicy.isStallTimedOut(true, 12_000L, 4_999L));
        assertTrue(StallRecoveryPolicy.isStallTimedOut(true, 12_000L, 5_000L));
    }

    @Test
    public void escalationLadderSwitchesBackupThenDowngradesThenAvcThenDurlThenGivesUp() {
        List<Integer> qns = Arrays.asList(120, 80, 64, 32);

        // 1. Backup available -> SWITCH_BACKUP
        StallRecoveryPolicy.Decision d1 = StallRecoveryPolicy.decideNextAction(
                0, 0, 2, 120, qns, false, false, true);
        assertEquals(StallRecoveryPolicy.Action.SWITCH_BACKUP, d1.action);
        assertEquals("stall_switch_backup", d1.reasonCode);
        assertTrue(d1.userMessage.contains("切换播放线路"));

        // 2. Backups exhausted -> downgrade one tier (120 -> 80)
        StallRecoveryPolicy.Decision d2 = StallRecoveryPolicy.decideNextAction(
                1, 2, 2, 120, qns, false, false, true);
        assertEquals(StallRecoveryPolicy.Action.DOWNGRADE_QUALITY, d2.action);
        assertEquals(80, d2.targetQn);
        assertTrue(d2.userMessage.contains("1080P"));

        // 3. Downgrade 80 -> 64 -> 32
        assertEquals(64, StallRecoveryPolicy.findNextLowerQn(80, qns));
        assertEquals(32, StallRecoveryPolicy.findNextLowerQn(64, qns));
        assertEquals(0, StallRecoveryPolicy.findNextLowerQn(32, qns));

        // 4. Backups and lower qualities exhausted -> AVC_FALLBACK
        StallRecoveryPolicy.Decision d3 = StallRecoveryPolicy.decideNextAction(
                2, 2, 2, 32, qns, false, false, true);
        assertEquals(StallRecoveryPolicy.Action.AVC_FALLBACK, d3.action);
        assertTrue(d3.userMessage.contains("AVC"));

        // 5. AVC already forced -> DURL_FALLBACK
        StallRecoveryPolicy.Decision d4 = StallRecoveryPolicy.decideNextAction(
                3, 2, 2, 32, qns, true, false, true);
        assertEquals(StallRecoveryPolicy.Action.DURL_FALLBACK, d4.action);

        // 6. All exhausted -> GIVE_UP
        StallRecoveryPolicy.Decision d5 = StallRecoveryPolicy.decideNextAction(
                3, 2, 2, 32, Collections.singletonList(32), true, true, true);
        assertEquals(StallRecoveryPolicy.Action.GIVE_UP, d5.action);
    }

    @Test
    public void attemptCapPreventsInfiniteRecoveryLoop() {
        List<Integer> qns = Arrays.asList(120, 80, 64, 32);
        StallRecoveryPolicy.Decision d = StallRecoveryPolicy.decideNextAction(
                StallRecoveryPolicy.MAX_RECOVERY_ATTEMPTS, 0, 5, 120, qns, false, false, true);
        assertEquals(StallRecoveryPolicy.Action.GIVE_UP, d.action);
        assertEquals("stall_exhausted", d.reasonCode);
    }

    @Test
    public void stablePlaybackResetsAttempts() {
        assertFalse(StallRecoveryPolicy.shouldResetAttempts(false, 20_000L));
        assertFalse(StallRecoveryPolicy.shouldResetAttempts(true, 14_999L));
        assertTrue(StallRecoveryPolicy.shouldResetAttempts(true, 15_000L));
    }

    @Test
    public void loadControlParametersAndTargetBytesRespectInvariantsAndMemoryCaps() {
        PlaybackBufferConfig normal = PlaybackBufferConfig.forDevice(false);
        assertTrue(normal.bufferForPlaybackMs < normal.bufferForPlaybackAfterRebufferMs);
        assertTrue(normal.bufferForPlaybackAfterRebufferMs <= normal.minBufferMs);
        assertTrue(normal.minBufferMs <= normal.maxBufferMs);
        assertEquals(PlaybackBufferConfig.TARGET_BYTES_DEFAULT, normal.targetBufferBytes);

        assertEquals(PlaybackBufferConfig.TARGET_BYTES_HIGH_BITRATE,
                PlaybackBufferConfig.computeTargetBufferBytes(15_000_000L, false, false));
        assertEquals(PlaybackBufferConfig.TARGET_BYTES_LOW_RAM,
                PlaybackBufferConfig.computeTargetBufferBytes(15_000_000L, true, false));
        assertEquals(PlaybackBufferConfig.TARGET_BYTES_AUDIO_ONLY,
                PlaybackBufferConfig.computeTargetBufferBytes(15_000_000L, false, true));
    }

    @Test
    public void fastFailoverPolicyRejects4xxAndCapsRetries() {
        assertEquals(C.TIME_UNSET, FastFailoverLoadErrorHandlingPolicy.computeRetryDelayMs(1, 403, false));
        assertEquals(C.TIME_UNSET, FastFailoverLoadErrorHandlingPolicy.computeRetryDelayMs(1, 404, false));
        assertEquals(C.TIME_UNSET, FastFailoverLoadErrorHandlingPolicy.computeRetryDelayMs(1, 410, false));
        assertEquals(C.TIME_UNSET, FastFailoverLoadErrorHandlingPolicy.computeRetryDelayMs(1, 416, false));
        assertEquals(C.TIME_UNSET, FastFailoverLoadErrorHandlingPolicy.computeRetryDelayMs(1, 0, true));

        assertEquals(FastFailoverLoadErrorHandlingPolicy.QUICK_RETRY_DELAY_MS,
                FastFailoverLoadErrorHandlingPolicy.computeRetryDelayMs(1, 500, false));
        assertEquals(C.TIME_UNSET,
                FastFailoverLoadErrorHandlingPolicy.computeRetryDelayMs(2, 500, false));
    }

    @Test
    public void playbackDiagnosticsSanitizesSensitiveInputs() {
        assertEquals("bv:...9XYZ", PlaybackDiagnostics.sanitizeVideoTag("BV123456789XYZ", 0));
        assertEquals("live:4321", PlaybackDiagnostics.sanitizeVideoTag("BV123456789XYZ", 99884321L));
        String urlAttempt = PlaybackDiagnostics.sanitizeVideoTag(
                "https://upos.example/seg.m4s?token=secret&access_key=abc", 0);
        assertFalse(urlAttempt.contains("https"));
        assertFalse(urlAttempt.contains("secret"));
        assertFalse(urlAttempt.contains("access_key"));
        assertTrue(urlAttempt.startsWith("ref:"));

        String lc = PlaybackDiagnostics.formatLoadControl(PlaybackBufferConfig.forDevice(false));
        assertTrue(lc.contains("min_ms=15000"));
        assertTrue(lc.contains("max_ms=30000"));
        assertTrue(lc.contains("read_ms=6000"));

        String err = PlaybackDiagnostics.formatError("bv:...9XYZ", 2001, "IO_NET", 1, "dash_switch_backup");
        assertTrue(err.contains("code=2001"));
        assertTrue(err.contains("action=dash_switch_backup"));

        String redacted = PlaybackDiagnostics.formatError(
                "https://secret.example?cookie=1", 2001, "IO", 0, "fail");
        assertFalse(redacted.contains("secret"));
        assertFalse(redacted.contains("cookie"));
        assertTrue(redacted.contains("v=redacted"));
    }
}

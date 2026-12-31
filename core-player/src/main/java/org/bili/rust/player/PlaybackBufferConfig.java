package org.bili.rust.player;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultLoadControl;

/**
 * Pure buffer and HTTP timeout configuration for BiliRust ExoPlayer instances.
 *
 * <p>Rationale:
 * <ul>
 *   <li>MIN/MAX_BUFFER_MS (15s / 30s): Media3 defaults (50s / 50s) hold far too much encoded data
 *       on a single session while fighting memory pressure (observed PSS ~185MB). 15s-30s keeps
 *       smooth playback through typical mobile jitter without hoarding RAM or saturating CDN links.</li>
 *   <li>BUFFER_FOR_PLAYBACK_MS (1.5s) / AFTER_REBUFFER_MS (3s): faster first-frame startup and
 *       quicker recovery from brief stalls compared to Media3 defaults (2.5s / 5s).</li>
 *   <li>BACK_BUFFER_MS (5s): light short rewind window without wasting memory.</li>
 *   <li>CONNECT_TIMEOUT_MS (5s) / READ_TIMEOUT_MS (6s) + MAX_SAME_URL_RETRIES (1): caps worst-case
 *       single-node stall before failing over to backup CDN URLs (~12s instead of ~42s+).</li>
 *   <li>targetBufferBytes caps total buffer memory explicitly (prioritizeTimeOverSizeThresholds=false)
 *       to prevent OOM on high-bitrate 4K/HDR streams or low-RAM TV boxes.</li>
 * </ul>
 */
public final class PlaybackBufferConfig {
    public static final int MIN_BUFFER_MS = 15_000;
    public static final int MAX_BUFFER_MS = 30_000;
    public static final int BUFFER_FOR_PLAYBACK_MS = 1_500;
    public static final int BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 3_000;
    public static final int BACK_BUFFER_MS = 5_000;

    public static final int CONNECT_TIMEOUT_MS = 5_000;
    public static final int READ_TIMEOUT_MS = 6_000;
    public static final int MAX_SAME_URL_RETRIES = 1;

    public static final int TARGET_BYTES_AUDIO_ONLY = 4 * 1024 * 1024;
    public static final int TARGET_BYTES_LOW_RAM = 16 * 1024 * 1024;
    public static final int TARGET_BYTES_DEFAULT = 24 * 1024 * 1024;
    public static final int TARGET_BYTES_HIGH_BITRATE = 32 * 1024 * 1024;
    public static final long HIGH_BITRATE_THRESHOLD_BPS = 12_000_000L;

    public final int minBufferMs;
    public final int maxBufferMs;
    public final int bufferForPlaybackMs;
    public final int bufferForPlaybackAfterRebufferMs;
    public final int backBufferMs;
    public final int targetBufferBytes;
    public final int connectTimeoutMs;
    public final int readTimeoutMs;
    public final int maxSameUrlRetries;
    public final boolean lowRam;

    public PlaybackBufferConfig(
            int minBufferMs,
            int maxBufferMs,
            int bufferForPlaybackMs,
            int bufferForPlaybackAfterRebufferMs,
            int backBufferMs,
            int targetBufferBytes,
            int connectTimeoutMs,
            int readTimeoutMs,
            int maxSameUrlRetries,
            boolean lowRam) {
        this.minBufferMs = minBufferMs;
        this.maxBufferMs = maxBufferMs;
        this.bufferForPlaybackMs = bufferForPlaybackMs;
        this.bufferForPlaybackAfterRebufferMs = bufferForPlaybackAfterRebufferMs;
        this.backBufferMs = backBufferMs;
        this.targetBufferBytes = targetBufferBytes;
        this.connectTimeoutMs = connectTimeoutMs;
        this.readTimeoutMs = readTimeoutMs;
        this.maxSameUrlRetries = maxSameUrlRetries;
        this.lowRam = lowRam;
    }

    /**
     * Computes an explicit target buffer byte cap to prevent OOM while keeping enough headroom
     * for high-bitrate streams.
     */
    public static int computeTargetBufferBytes(
            long estimatedBitrateBps, boolean isLowRam, boolean isAudioOnly) {
        if (isAudioOnly) {
            return TARGET_BYTES_AUDIO_ONLY;
        }
        if (isLowRam) {
            return TARGET_BYTES_LOW_RAM;
        }
        if (estimatedBitrateBps >= HIGH_BITRATE_THRESHOLD_BPS) {
            return TARGET_BYTES_HIGH_BITRATE;
        }
        return TARGET_BYTES_DEFAULT;
    }

    public static PlaybackBufferConfig forDevice(boolean isLowRam) {
        return forDevice(isLowRam, 0L, false);
    }

    public static PlaybackBufferConfig forDevice(
            boolean isLowRam, long estimatedBitrateBps, boolean isAudioOnly) {
        int targetBytes = computeTargetBufferBytes(estimatedBitrateBps, isLowRam, isAudioOnly);
        return new PlaybackBufferConfig(
                MIN_BUFFER_MS,
                MAX_BUFFER_MS,
                BUFFER_FOR_PLAYBACK_MS,
                BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
                BACK_BUFFER_MS,
                targetBytes,
                CONNECT_TIMEOUT_MS,
                READ_TIMEOUT_MS,
                MAX_SAME_URL_RETRIES,
                isLowRam);
    }

    @OptIn(markerClass = UnstableApi.class)
    public DefaultLoadControl buildLoadControl() {
        return new DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                        minBufferMs,
                        maxBufferMs,
                        bufferForPlaybackMs,
                        bufferForPlaybackAfterRebufferMs)
                .setTargetBufferBytes(targetBufferBytes)
                .setPrioritizeTimeOverSizeThresholds(false)
                .setBackBuffer(backBufferMs, false)
                .build();
    }
}

package org.bili.rust.player;

import android.opengl.GLES20;
import android.os.SystemClock;

import androidx.annotation.OptIn;
import androidx.media3.common.util.Size;
import androidx.media3.common.util.UnstableApi;

/**
 * Shared frame-timing stats for quality filter tiers (CAS/FSR1/NIS/SGSR1),
 * used by the auto-tier calibration climb: start at the safe CAS tier,
 * measure real frame intervals during stable playback, and only climb to a
 * higher tier when there is clear headroom. Also captures the GL renderer
 * string once for GPU identification.
 */
@OptIn(markerClass = UnstableApi.class)
public final class QualityFilterStats {

    private QualityFilterStats() {}

    public static volatile String glRenderer = "";
    public static volatile String glVendor = "";

    private static long lastDrawMs = 0;
    private static long lastPtsUs = -1;
    private static int frames = 0;
    private static int slowFrames = 0;
    private static long wallSumMs = 0;
    private static long ptsSumMs = 0;
    private static long windowStartMs = 0;

    public static synchronized void resetWindow() {
        frames = 0;
        slowFrames = 0;
        wallSumMs = 0;
        ptsSumMs = 0;
        lastDrawMs = 0;
        lastPtsUs = -1;
        windowStartMs = SystemClock.elapsedRealtime();
    }

    /** Called on the GL thread from every quality filter pass. */
    public static synchronized void recordFrame(long presentationTimeUs) {
        if (glRenderer.isEmpty()) {
            try {
                String r = GLES20.glGetString(GLES20.GL_RENDERER);
                String v = GLES20.glGetString(GLES20.GL_VENDOR);
                if (r != null) glRenderer = r;
                if (v != null) glVendor = v;
            } catch (Throwable ignored) {}
        }
        long now = SystemClock.elapsedRealtime();
        if (windowStartMs == 0) windowStartMs = now;
        if (lastDrawMs > 0 && lastPtsUs >= 0) {
            long wallMs = now - lastDrawMs;
            long ptsMs = (presentationTimeUs - lastPtsUs) / 1000;
            // Ignore pauses/seeks and non-standard frame durations.
            if (wallMs > 0 && wallMs < 500 && ptsMs >= 8 && ptsMs <= 50) {
                frames++;
                wallSumMs += wallMs;
                ptsSumMs += ptsMs;
                if (wallMs > ptsMs * 1.6) slowFrames++;
            }
        }
        lastDrawMs = now;
        lastPtsUs = presentationTimeUs;
    }

    public static synchronized int frames() { return frames; }

    public static synchronized long windowMs() {
        return windowStartMs == 0 ? 0 : SystemClock.elapsedRealtime() - windowStartMs;
    }

    /** Fraction of frames whose wall interval exceeded 1.6x frame duration. */
    public static synchronized float slowRatio() {
        return frames == 0 ? 0f : (float) slowFrames / frames;
    }

    /** Mean wall interval / mean frame duration; ~1.0 means keeping up. */
    public static synchronized float loadRatio() {
        return ptsSumMs == 0 ? 0f : (float) wallSumMs / (float) ptsSumMs;
    }

    public static synchronized float avgFrameMs() {
        return frames == 0 ? 0f : (float) wallSumMs / frames;
    }

    /** Shared upscale output sizing: towards display, 1x..2x, bounded 4K. */
    public static Size upscaleSize(int inputWidth, int inputHeight,
                                   int targetWidth, int targetHeight) {
        int outW = inputWidth;
        int outH = inputHeight;
        if (targetWidth > 0 && targetHeight > 0) {
            float scale = Math.min(
                    (float) targetWidth / inputWidth,
                    (float) targetHeight / inputHeight);
            scale = Math.max(1.0f, Math.min(2.0f, scale));
            outW = Math.round(inputWidth * scale);
            outH = Math.round(inputHeight * scale);
        } else {
            outW = Math.round(inputWidth * 1.5f);
            outH = Math.round(inputHeight * 1.5f);
        }
        while ((long) outW * outH > 3840L * 2160L) {
            outW = Math.round(outW * 0.9f);
            outH = Math.round(outH * 0.9f);
        }
        return new Size(Math.max(1, outW), Math.max(1, outH));
    }
}

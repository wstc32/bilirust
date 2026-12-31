package org.bili.rust.player;

import android.util.Log;

import org.bili.rust.bridge.BiliModels;

import java.util.List;

/**
 * Sanitized diagnostic logging helper for video quality selection and fallback.
 * Never logs URLs, cookies, access keys, or query parameters.
 */
public final class QualityDiagnostics {
    public static final String TAG = "BiliQuality";

    private QualityDiagnostics() {}

    public static String formatTrackIds(List<BiliModels.DashTrack> tracks) {
        if (tracks == null || tracks.isEmpty()) return "[]";
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < tracks.size(); i++) {
            if (i > 0) sb.append(',');
            BiliModels.DashTrack t = tracks.get(i);
            sb.append(t != null ? t.id : 0);
        }
        sb.append(']');
        return sb.toString();
    }

    public static String formatLogLine(
            BiliModels.PlayStreamInfo stream,
            BiliModels.DashTrack chosenVideo,
            boolean forceAvcFallback,
            String overrideReason) {
        String endpoint = stream != null && stream.sourceEndpoint != null && !stream.sourceEndpoint.isEmpty()
                ? stream.sourceEndpoint : "unknown";
        int reqQn = stream != null && stream.requestedQn > 0
                ? stream.requestedQn
                : (stream != null ? stream.quality : 0);
        boolean tryLook = stream != null && stream.tryLookUsed;
        String tracks = stream != null ? formatTrackIds(stream.dashVideos) : "[]";
        int chosenId = chosenVideo != null ? chosenVideo.id : 0;
        String res = chosenVideo != null ? (chosenVideo.width + "x" + chosenVideo.height) : "0x0";
        long bw = chosenVideo != null ? chosenVideo.bandwidth : 0L;
        String codec = chosenVideo != null && chosenVideo.codecs != null && !chosenVideo.codecs.isEmpty()
                ? chosenVideo.codecs : "-";
        String reason = (overrideReason != null && !overrideReason.isEmpty())
                ? overrideReason
                : (forceAvcFallback
                        ? "decoder_avc_fallback"
                        : (stream != null && stream.fallbackReason != null ? stream.fallbackReason : ""));
        if (reason.isEmpty()) reason = "none";
        return "endpoint=" + endpoint
                + " req_qn=" + reqQn
                + " try_look=" + tryLook
                + " tracks=" + tracks
                + " chosen_id=" + chosenId
                + " res=" + res
                + " bw=" + bw
                + " codec=" + codec
                + " fallback_reason=" + reason;
    }

    public static void logStreamSelection(
            BiliModels.PlayStreamInfo stream,
            BiliModels.DashTrack chosenVideo,
            boolean forceAvcFallback,
            String overrideReason) {
        try {
            // Use Log.w so release builds and OEM ROM logd filters never suppress BiliQuality.
            Log.w(TAG, formatLogLine(stream, chosenVideo, forceAvcFallback, overrideReason));
        } catch (Throwable ignored) {
            // Safe no-op in pure JVM unit tests or restricted environments.
        }
    }
}

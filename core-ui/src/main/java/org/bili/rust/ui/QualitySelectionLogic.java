package org.bili.rust.ui;

import org.bili.rust.bridge.BiliModels;

/**
 * Pure JVM-testable quality menu, effective-qn resolution, and fallback notice logic
 * shared across Go (Phone), HD (Tablet), and TV players.
 */
public final class QualitySelectionLogic {
    public static final String UNDELIVERED_SUFFIX = "（未下发）";

    private QualitySelectionLogic() {}

    public static boolean hasDashTrack(BiliModels.PlayStreamInfo stream, int qn) {
        if (stream == null || stream.dashVideos == null || qn <= 0) return false;
        for (BiliModels.DashTrack t : stream.dashVideos) {
            if (t != null && t.id == qn) return true;
        }
        return false;
    }

    public static int resolveEffectiveQn(
            BiliModels.PlayStreamInfo stream,
            int requestedQn,
            int activeTrackId) {
        if (activeTrackId > 0) return activeTrackId;
        if (stream == null) return requestedQn;
        if (requestedQn > 0 && hasDashTrack(stream, requestedQn)) return requestedQn;
        if (stream.dashVideos != null && !stream.dashVideos.isEmpty()) {
            int bestLe = 0;
            int bestAny = 0;
            for (BiliModels.DashTrack t : stream.dashVideos) {
                if (t == null || t.id <= 0) continue;
                if (t.id > bestAny) bestAny = t.id;
                if (requestedQn > 0 && t.id <= requestedQn && t.id > bestLe) {
                    bestLe = t.id;
                }
            }
            if (bestLe > 0) return bestLe;
            if (bestAny > 0) return bestAny;
        }
        return stream.quality > 0 ? stream.quality : requestedQn;
    }

    public static String formatMenuOptionLabel(
            BiliModels.QualityOption opt,
            BiliModels.PlayStreamInfo stream) {
        if (opt == null) return "";
        String base = (opt.desc != null && !opt.desc.isEmpty())
                ? opt.desc
                : QualitySheetDialog.defaultQnDesc(opt.qn);
        if (stream != null && stream.dashVideos != null && !stream.dashVideos.isEmpty()
                && !hasDashTrack(stream, opt.qn)) {
            return base + UNDELIVERED_SUFFIX;
        }
        return base;
    }

    public static String buildFallbackNotice(
            int requestedQn,
            int actualQn,
            BiliModels.PlayStreamInfo stream,
            boolean decoderFallback) {
        if (requestedQn <= 0 || actualQn <= 0 || actualQn >= requestedQn) {
            return null;
        }
        String reqDesc = QualitySheetDialog.defaultQnDesc(requestedQn);
        String actualDesc = QualitySheetDialog.defaultQnDesc(actualQn);
        if (decoderFallback) {
            return "设备解码不支持 " + reqDesc + "，已回退至 " + actualDesc;
        }
        if (stream != null && "mp4_fallback".equals(stream.fallbackReason)) {
            return "DASH 流不可用，已回退至 MP4 " + actualDesc;
        }
        return "服务端未下发 " + reqDesc + " 轨，当前最高 " + actualDesc;
    }

    /**
     * Pure helper deciding which preference bucket to store a user's explicit VOD quality choice.
     * Never clamps high qn (112/120/126/127) downward.
     */
    public static boolean shouldPersistToWifiFull(boolean isWifi, boolean isFullscreen) {
        return isWifi && isFullscreen;
    }
}

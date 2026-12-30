package org.bili.rust.player;

import android.content.Context;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;

import androidx.annotation.OptIn;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.RenderersFactory;

import org.bili.rust.bridge.BiliModels;

import java.util.List;
import java.util.Locale;

/**
 * Multi-SoC Hardware Decode Optimizer for Qualcomm, MediaTek, Unisoc (Spreadtrum),
 * Kirin, Exynos, Amlogic, Rockchip, and Allwinner devices.
 *
 * Detects real MediaCodec hardware decoders at runtime and configures Media3
 * with safe decoder fallback so niche/low-end chips never black-screen or crash.
 */
public final class HardwareCodecOptimizer {
    public enum SocFamily {
        QUALCOMM,
        MEDIATEK_FLAGSHIP,
        MEDIATEK_MID_LOW,
        UNISOC,
        KIRIN_FLAGSHIP,
        KIRIN_LEGACY,
        EXYNOS_FLAGSHIP,
        EXYNOS_LEGACY,
        X86_GENERIC,
        TV_BOX_CHIP,
        GENERIC
    }

    public static final class DeviceCodecProfile {
        public final SocFamily socFamily;
        public final String socTag;
        public final boolean hwAvc;
        public final boolean hwHevc;
        public final boolean hwAv1;
        public final boolean preferAsyncQueueing;
        public final boolean preferAvcFirst;

        DeviceCodecProfile(SocFamily socFamily, String socTag, boolean hwAvc, boolean hwHevc,
                           boolean hwAv1, boolean preferAsyncQueueing, boolean preferAvcFirst) {
            this.socFamily = socFamily;
            this.socTag = socTag;
            this.hwAvc = hwAvc;
            this.hwHevc = hwHevc;
            this.hwAv1 = hwAv1;
            this.preferAsyncQueueing = preferAsyncQueueing;
            this.preferAvcFirst = preferAvcFirst;
        }
    }

    private static volatile DeviceCodecProfile cachedProfile;

    private HardwareCodecOptimizer() {}

    public static DeviceCodecProfile getProfile() {
        if (cachedProfile != null) return cachedProfile;
        synchronized (HardwareCodecOptimizer.class) {
            if (cachedProfile == null) {
                cachedProfile = probeDevice();
            }
        }
        return cachedProfile;
    }

    private static DeviceCodecProfile probeDevice() {
        StringBuilder sb = new StringBuilder();
        if (Build.HARDWARE != null) sb.append(Build.HARDWARE).append(' ');
        if (Build.BOARD != null) sb.append(Build.BOARD).append(' ');
        if (Build.PRODUCT != null) sb.append(Build.PRODUCT).append(' ');
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (Build.SOC_MANUFACTURER != null) sb.append(Build.SOC_MANUFACTURER).append(' ');
            if (Build.SOC_MODEL != null) sb.append(Build.SOC_MODEL).append(' ');
        }
        String raw = sb.toString().toLowerCase(Locale.US);

        SocFamily family = detectSoc(raw);
        boolean hwAvc = hasHardwareDecoder(MimeTypes.VIDEO_H264);
        boolean hwHevc = hasHardwareDecoder(MimeTypes.VIDEO_H265);
        boolean hwAv1 = hasHardwareDecoder(MimeTypes.VIDEO_AV1);

        // Conservative driver protection for Unisoc / Spreadtrum / legacy Kirin / legacy Exynos /
        // low-end MTK / x86 / TV box chips: disable aggressive async MediaCodec queueing & prefer
        // rock-solid AVC first to prevent green-screen, OMX/C2 deadlocks, or unsupported 10-bit/AV1 stalls.
        boolean isNicheOrConservative = (family == SocFamily.UNISOC
                || family == SocFamily.MEDIATEK_MID_LOW
                || family == SocFamily.KIRIN_LEGACY
                || family == SocFamily.EXYNOS_LEGACY
                || family == SocFamily.X86_GENERIC
                || family == SocFamily.TV_BOX_CHIP);

        boolean preferAsync = !isNicheOrConservative && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
        boolean preferAvc = isNicheOrConservative || !hwHevc;

        // Treat AV1 as hardware-safe only on flagship Qualcomm/MTK/Exynos/Kirin with modern Android.
        boolean safeAv1 = hwAv1 && !isNicheOrConservative && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;

        return new DeviceCodecProfile(family, raw.trim(), hwAvc, hwHevc, safeAv1, preferAsync, preferAvc);
    }

    static SocFamily detectSoc(String raw) {
        if (raw == null) return SocFamily.GENERIC;
        if (raw.contains("unisoc") || raw.contains("sprd") || raw.contains("ums")
                || raw.contains("sp98") || raw.contains("sc98") || raw.contains("tiger")
                || raw.contains("t606") || raw.contains("t610") || raw.contains("t612")
                || raw.contains("t616") || raw.contains("t618") || raw.contains("t760")
                || raw.contains("t820")) {
            return SocFamily.UNISOC;
        }
        if (raw.contains("qcom") || raw.contains("qualcomm") || raw.contains("snapdragon")
                || raw.contains("sm8") || raw.contains("sm7") || raw.contains("sm6")
                || raw.contains("sdm") || raw.contains("kalama") || raw.contains("pineapple")
                || raw.contains("taro") || raw.contains("lahaina")) {
            return SocFamily.QUALCOMM;
        }
        // Match mid/low-end MediaTek SoCs BEFORE broad "mediatek" / flagship rules
        if (raw.contains("helio") || raw.contains("mt67") || raw.contains("mt6833")
                || raw.contains("mt6853") || raw.contains("mt6855") || raw.contains("mt6873")
                || raw.contains("mt6877") || raw.contains("mt81") || raw.contains("mt87")) {
            return SocFamily.MEDIATEK_MID_LOW;
        }
        if (raw.contains("mt69") || raw.contains("mt689") || raw.contains("mt688")
                || raw.contains("dimensity")) {
            return SocFamily.MEDIATEK_FLAGSHIP;
        }
        if (raw.contains("mediatek") || raw.contains("mt68") || raw.contains("mtk")) {
            return SocFamily.MEDIATEK_MID_LOW;
        }
        if (raw.contains("kirin") || raw.contains("hisilicon") || raw.contains("hi36") || raw.contains("hi62")
                || raw.contains("balong") || raw.contains("baltimore") || raw.contains("charlotte")) {
            if (raw.contains("9000") || raw.contains("990") || raw.contains("9010") || raw.contains("9020")) {
                return SocFamily.KIRIN_FLAGSHIP;
            }
            return SocFamily.KIRIN_LEGACY;
        }
        if (raw.contains("exynos") || raw.contains("s5e") || raw.contains("universal") || raw.contains("erd")) {
            if (raw.contains("2100") || raw.contains("2200") || raw.contains("2400") || raw.contains("1480") || raw.contains("1580")) {
                return SocFamily.EXYNOS_FLAGSHIP;
            }
            return SocFamily.EXYNOS_LEGACY;
        }
        if (raw.contains("x86") || raw.contains("intel") || raw.contains("amd") || raw.contains("atom")
                || raw.contains("goldfish") || raw.contains("ranchu") || raw.contains("vbox")) {
            return SocFamily.X86_GENERIC;
        }
        if (raw.contains("amlogic") || raw.contains("meson") || raw.contains("rk3") || raw.contains("rk2")
                || raw.contains("rockchip") || raw.contains("sun50i") || raw.contains("allwinner")
                || raw.contains("mstar") || raw.contains("hisilicon_tv")) {
            return SocFamily.TV_BOX_CHIP;
        }
        return SocFamily.GENERIC;
    }

    private static boolean hasHardwareDecoder(String mimeType) {
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (info.isEncoder()) continue;
                String name = info.getName().toLowerCase(Locale.US);
                boolean isSw = name.startsWith("omx.google.")
                        || name.startsWith("c2.android.")
                        || name.contains(".sw.")
                        || name.contains("ffmpeg")
                        || name.contains("dav1d");
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    if (info.isSoftwareOnly()) isSw = true;
                }
                if (isSw) continue;
                for (String type : info.getSupportedTypes()) {
                    if (type.equalsIgnoreCase(mimeType)) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    @OptIn(markerClass = UnstableApi.class)
    public static RenderersFactory buildRenderersFactory(Context ctx) {
        DeviceCodecProfile p = getProfile();
        DefaultRenderersFactory factory = new DefaultRenderersFactory(ctx)
                .setEnableDecoderFallback(true)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER);
        if (p.preferAsyncQueueing) {
            factory.forceEnableMediaCodecAsynchronousQueueing();
        } else {
            factory.forceDisableMediaCodecAsynchronousQueueing();
        }
        return factory;
    }

    /**
     * Picks the most compatible and efficient DASH video track for the detected SoC.
     */
    public static BiliModels.DashTrack selectOptimalVideoTrack(
            List<BiliModels.DashTrack> tracks, int targetQn, boolean forceAvcFallback) {
        return selectOptimalVideoTrack(tracks, targetQn, forceAvcFallback, getProfile());
    }

    /**
     * Deterministic overload accepting an explicit {@link DeviceCodecProfile} so JVM unit tests
     * can verify track selection across flagship and AVC-first devices without Android codecs.
     */
    static BiliModels.DashTrack selectOptimalVideoTrack(
            List<BiliModels.DashTrack> tracks,
            int targetQn,
            boolean forceAvcFallback,
            DeviceCodecProfile p) {
        if (tracks == null || tracks.isEmpty()) return null;
        boolean wantAvcOnly = forceAvcFallback || p.preferAvcFirst;

        BiliModels.DashTrack avcMatch = null;
        BiliModels.DashTrack hevcMatch = null;
        BiliModels.DashTrack hevc10Match = null;
        BiliModels.DashTrack dvMatch = null;
        BiliModels.DashTrack av1Match = null;
        BiliModels.DashTrack anyQnMatch = null;
        BiliModels.DashTrack anyAvc = null;

        for (BiliModels.DashTrack t : tracks) {
            String c = t.codecs != null ? t.codecs.toLowerCase(Locale.US) : "";
            boolean isAvc = c.startsWith("avc");
            boolean isDv = c.startsWith("dvh1") || c.startsWith("dvhe")
                    || c.startsWith("dav1") || c.startsWith("dvav") || c.startsWith("dva1");
            boolean isHevc10 = c.startsWith("hev1.2.") || c.startsWith("hvc1.2.");
            boolean isHevc = c.startsWith("hev") || c.startsWith("hvc");
            boolean isAv1 = c.startsWith("av01");

            if (isAvc && (anyAvc == null || t.id > anyAvc.id || (t.id == anyAvc.id && t.bandwidth > anyAvc.bandwidth))) {
                anyAvc = t;
            }

            if (t.id == targetQn) {
                if (anyQnMatch == null || t.bandwidth > anyQnMatch.bandwidth) anyQnMatch = t;
                if (isDv && (dvMatch == null || t.bandwidth > dvMatch.bandwidth)) dvMatch = t;
                else if (isHevc10 && (hevc10Match == null || t.bandwidth > hevc10Match.bandwidth)) hevc10Match = t;
                else if (isAvc && (avcMatch == null || t.bandwidth > avcMatch.bandwidth)) avcMatch = t;
                else if (isHevc && (hevcMatch == null || t.bandwidth > hevcMatch.bandwidth)) hevcMatch = t;
                else if (isAv1 && (av1Match == null || t.bandwidth > av1Match.bandwidth)) av1Match = t;
            }
        }

        // Dolby Vision (qn=126) or HDR10/10-bit (qn=125): prioritize native DV / HEVC Main10 tracks directly
        if (!forceAvcFallback) {
            if (targetQn == 126 && dvMatch != null) return dvMatch;
            if ((targetQn == 125 || targetQn == 126) && hevc10Match != null) return hevc10Match;
        }

        if (forceAvcFallback) {
            if (avcMatch != null) return avcMatch;
            if (anyAvc != null) return anyAvc;
            return anyQnMatch != null ? anyQnMatch : tracks.get(0);
        }

        if (wantAvcOnly) {
            // Prefer AVC at the requested qn, but never silently downgrade targetQn (e.g. 4K 120)
            // to a lower-resolution AVC track (e.g. 1080P 80) when targetQn is HEVC/AV1-only.
            if (avcMatch != null) return avcMatch;
            if (p.hwHevc && hevcMatch != null) return hevcMatch;
            if (p.hwHevc && hevc10Match != null) return hevc10Match;
            if (p.hwAv1 && av1Match != null) return av1Match;
            if (anyQnMatch != null) return anyQnMatch;
            if (anyAvc != null) return anyAvc;
            return tracks.get(0);
        }

        // Flagship Qualcomm / Dimensity / Kirin / Exynos:
        // Prefer 10-bit HEVC when available, then HEVC, then AV1 (if safe), then AVC.
        if (p.hwHevc && hevc10Match != null) return hevc10Match;
        if (p.hwHevc && hevcMatch != null) return hevcMatch;
        if (p.hwAv1 && av1Match != null) return av1Match;
        if (avcMatch != null) return avcMatch;
        return anyQnMatch != null ? anyQnMatch : tracks.get(0);
    }
}

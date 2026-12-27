package org.bili.rust.player;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.Spatializer;
import android.os.Build;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;

import androidx.media3.common.MimeTypes;

import org.bili.rust.bridge.BiliModels;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Unified HDR / Dolby Vision / HDR10 / HDR10+ / HLG / 10-bit / Dolby Atmos / Hi-Res
 * hardware capability detector and runtime activation engine for Phone, Tablet, and TV.
 */
public final class HdrDolbyEngine {

    public static final class Capabilities {
        public boolean displayDolbyVision;
        public boolean displayHdr10;
        public boolean displayHdr10Plus;
        public boolean displayHlg;
        public boolean displayWideColor;
        public float maxLuminanceNits;

        public boolean decoderDolbyVision;
        public boolean decoderHevc10Bit;
        public boolean decoderAv110Bit;

        public boolean audioDolbyAtmos;     // E-AC-3 JOC / Spatializer / HDMI passthrough
        public boolean audioDolbyDigital;   // E-AC-3 / AC-3
        public boolean audioFlacHiRes;      // FLAC lossless
        public boolean spatialAudioReady;

        public boolean supportsAnyHdrDisplay() {
            return displayDolbyVision || displayHdr10 || displayHdr10Plus || displayHlg;
        }

        public boolean supportsTrueDolbyVision() {
            return displayDolbyVision && decoderDolbyVision;
        }

        public boolean supportsTrueHdr10() {
            return (displayHdr10 || displayHdr10Plus || displayHlg) && decoderHevc10Bit;
        }

        public String buildBadgeSummary() {
            List<String> tags = new ArrayList<>();
            if (supportsTrueDolbyVision()) tags.add("杜比视界");
            else if (decoderDolbyVision) tags.add("杜比视界(映射)");

            if (displayHdr10Plus) tags.add("HDR10+");
            else if (supportsTrueHdr10()) tags.add("HDR10");
            else if (displayHlg) tags.add("HLG");

            if (decoderHevc10Bit || decoderAv110Bit) tags.add("10-bit");
            if (audioDolbyAtmos) tags.add("杜比全景声");
            else if (audioDolbyDigital) tags.add("杜比音效");
            if (audioFlacHiRes) tags.add("Hi-Res");
            if (displayWideColor && !supportsAnyHdrDisplay()) tags.add("P3广色域");

            if (tags.isEmpty()) return "SDR 标准色域";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < tags.size(); i++) {
                if (i > 0) sb.append(" · ");
                sb.append(tags.get(i));
            }
            return sb.toString();
        }

        public String buildDetailedReport() {
            StringBuilder sb = new StringBuilder();
            sb.append("屏幕显示：");
            if (supportsAnyHdrDisplay()) {
                List<String> d = new ArrayList<>();
                if (displayDolbyVision) d.add("Dolby Vision");
                if (displayHdr10Plus) d.add("HDR10+");
                if (displayHdr10) d.add("HDR10");
                if (displayHlg) d.add("HLG");
                for (int i = 0; i < d.size(); i++) {
                    if (i > 0) sb.append(" / ");
                    sb.append(d.get(i));
                }
                if (maxLuminanceNits > 0) {
                    sb.append("（峰值 ").append(Math.round(maxLuminanceNits)).append(" nits）");
                }
            } else {
                sb.append(displayWideColor ? "DCI-P3 广色域 SDR" : "标准 SDR");
            }
            sb.append("\n视频硬解：");
            sb.append(decoderDolbyVision ? "杜比视界（支持） " : "杜比视界- ");
            sb.append(decoderHevc10Bit ? "HEVC 10-bit（支持） " : "HEVC 8-bit ");
            sb.append(decoderAv110Bit ? "AV1 10-bit（支持）" : "");
            sb.append("\n音频引擎：");
            sb.append(audioDolbyAtmos ? "杜比全景声(Atmos)（支持） " : (audioDolbyDigital ? "杜比音效(DD+)（支持） " : "立体声 "));
            if (spatialAudioReady) sb.append("空间音频（支持） ");
            if (audioFlacHiRes) sb.append("Hi-Res 无损（支持）");
            return sb.toString().trim();
        }
    }

    private static volatile Capabilities cached;

    private HdrDolbyEngine() {}

    public static Capabilities probe(Context ctx) {
        if (cached != null) return cached;
        synchronized (HdrDolbyEngine.class) {
            if (cached != null) return cached;
            Capabilities c = new Capabilities();
            probeDisplay(ctx, c);
            probeDecoders(c);
            probeAudio(ctx, c);
            cached = c;
            return c;
        }
    }

    private static void probeDisplay(Context ctx, Capabilities c) {
        try {
            Display display = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    display = ctx.getDisplay();
                } catch (Throwable ignored) {}
            }
            if (display == null) {
                WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
                if (wm != null) display = wm.getDefaultDisplay();
            }
            if (display == null) return;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                c.displayWideColor = display.isWideColorGamut();
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                Display.HdrCapabilities hdr = display.getHdrCapabilities();
                if (hdr != null) {
                    c.maxLuminanceNits = hdr.getDesiredMaxLuminance();
                    int[] types = hdr.getSupportedHdrTypes();
                    if (types != null) {
                        for (int t : types) {
                            if (t == Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) c.displayDolbyVision = true;
                            else if (t == Display.HdrCapabilities.HDR_TYPE_HDR10) c.displayHdr10 = true;
                            else if (t == Display.HdrCapabilities.HDR_TYPE_HLG) c.displayHlg = true;
                            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                                    && t == Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS) {
                                c.displayHdr10Plus = true;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void probeDecoders(Capabilities c) {
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (info.isEncoder()) continue;
                for (String type : info.getSupportedTypes()) {
                    if (type.equalsIgnoreCase(MimeTypes.VIDEO_DOLBY_VISION)) {
                        c.decoderDolbyVision = true;
                    } else if (type.equalsIgnoreCase(MimeTypes.VIDEO_H265)) {
                        try {
                            MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(type);
                            if (caps != null && caps.profileLevels != null) {
                                for (MediaCodecInfo.CodecProfileLevel pl : caps.profileLevels) {
                                    if (pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
                                            || pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10
                                            || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                                            && pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus)) {
                                        c.decoderHevc10Bit = true;
                                        break;
                                    }
                                }
                            }
                        } catch (Throwable ignored) {}
                    } else if (type.equalsIgnoreCase(MimeTypes.VIDEO_AV1)) {
                        try {
                            MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(type);
                            if (caps != null && caps.profileLevels != null) {
                                for (MediaCodecInfo.CodecProfileLevel pl : caps.profileLevels) {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                                            && (pl.profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10
                                            || pl.profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10
                                            || pl.profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10Plus)) {
                                        c.decoderAv110Bit = true;
                                        break;
                                    }
                                }
                            }
                        } catch (Throwable ignored) {}
                    } else if (type.equalsIgnoreCase(MimeTypes.AUDIO_E_AC3_JOC)) {
                        c.audioDolbyAtmos = true;
                        c.audioDolbyDigital = true;
                    } else if (type.equalsIgnoreCase(MimeTypes.AUDIO_E_AC3)
                            || type.equalsIgnoreCase(MimeTypes.AUDIO_AC3)) {
                        c.audioDolbyDigital = true;
                    } else if (type.equalsIgnoreCase(MimeTypes.AUDIO_FLAC)) {
                        c.audioFlacHiRes = true;
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void probeAudio(Context ctx, Capabilities c) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            // Check Android 12L+ Spatializer (supports virtualized Dolby Atmos / multi-channel spatialization)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) {
                try {
                    Spatializer sp = am.getSpatializer();
                    if (sp != null && sp.isAvailable()) {
                        c.spatialAudioReady = true;
                        AudioFormat fmt = new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_E_AC3_JOC)
                                .setSampleRate(48000)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_5POINT1)
                                .build();
                        AudioAttributes attrs = new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                                .build();
                        if (sp.canBeSpatialized(attrs, fmt)) {
                            c.audioDolbyAtmos = true;
                        }
                    }
                } catch (Throwable ignored) {}
            }
            // Check connected HDMI / eARC / Bluetooth / Speaker audio output encodings (crucial for TV & Tablets)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AudioDeviceInfo[] outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
                if (outs != null) {
                    for (AudioDeviceInfo dev : outs) {
                        int[] encs = dev.getEncodings();
                        if (encs == null) continue;
                        for (int enc : encs) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && enc == AudioFormat.ENCODING_E_AC3_JOC) {
                                c.audioDolbyAtmos = true;
                                c.audioDolbyDigital = true;
                            } else if (enc == AudioFormat.ENCODING_E_AC3 || enc == AudioFormat.ENCODING_AC3) {
                                c.audioDolbyDigital = true;
                            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && enc == AudioFormat.ENCODING_DOLBY_TRUEHD) {
                                c.audioDolbyAtmos = true;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Activates hardware HDR / Dolby Vision / Wide Color Gamut color mode on the Activity window.
     * Call in PlayerActivity onCreate and whenever switching between HDR and SDR tracks.
     */
    public static void activateWindowColorMode(Activity activity, boolean preferHdr) {
        if (activity == null) return;
        Window window = activity.getWindow();
        if (window == null) return;
        Capabilities caps = probe(activity);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                if (preferHdr && caps.supportsAnyHdrDisplay()) {
                    window.setColorMode(ActivityInfo.COLOR_MODE_HDR);
                } else if (caps.displayWideColor) {
                    window.setColorMode(ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT);
                } else {
                    window.setColorMode(ActivityInfo.COLOR_MODE_DEFAULT);
                }
            } catch (Throwable ignored) {}
        }
    }

    /**
     * Detects whether a Bilibili DASH track is HDR / Dolby Vision / 10-bit.
     * Used to bypass 8-bit SDR OpenGL shaders so true 10-bit HDR / Dolby Vision frames
     * reach the hardware compositor (HWC) without tone-mapping degradation.
     */
    public static boolean isHdrOr10BitTrack(BiliModels.DashTrack track, int qn) {
        if (qn == 125 || qn == 126) return true;
        if (track == null || track.codecs == null) return false;
        String c = track.codecs.toLowerCase(Locale.US);
        // Dolby Vision: dvh1 / dvhe / dav1
        if (c.startsWith("dvh1") || c.startsWith("dvhe") || c.startsWith("dav1")) return true;
        // HEVC Main10 (10-bit): hev1.2.x or hvc1.2.x
        if (c.startsWith("hev1.2.") || c.startsWith("hvc1.2.")) return true;
        // AV1 10-bit: av01.0.xxM.10 or av01.0.xxH.10
        if (c.startsWith("av01.") && c.contains(".10")) return true;
        return false;
    }

    /**
     * Returns a concise active stream badge (e.g. "杜比视界", "HDR10 · 10-bit", "10-bit", or "")
     * for displaying on the player UI.
     */
    public static String describeTrackSpec(BiliModels.DashTrack video, BiliModels.DashTrack audio, int qn) {
        List<String> parts = new ArrayList<>();
        String vc = (video != null && video.codecs != null) ? video.codecs.toLowerCase(Locale.US) : "";
        if (qn == 126 || vc.startsWith("dvh1") || vc.startsWith("dvhe") || vc.startsWith("dav1")) {
            parts.add("杜比视界");
        } else if (qn == 125) {
            parts.add("HDR 真彩");
        } else if (vc.startsWith("hev1.2.") || vc.startsWith("hvc1.2.") || (vc.startsWith("av01.") && vc.contains(".10"))) {
            parts.add("10-bit");
        }
        if (audio != null) {
            String ac = audio.codecs != null ? audio.codecs.toLowerCase(Locale.US) : "";
            if (audio.id == 30250 || ac.contains("ec-3")) parts.add("杜比全景声");
            else if (audio.id == 30251 || ac.contains("flac")) parts.add("Hi-Res");
        }
        if (parts.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(" · ");
            sb.append(parts.get(i));
        }
        return sb.toString();
    }
}

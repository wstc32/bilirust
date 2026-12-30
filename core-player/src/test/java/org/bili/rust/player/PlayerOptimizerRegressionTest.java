package org.bili.rust.player;

import org.bili.rust.bridge.BiliModels;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class PlayerOptimizerRegressionTest {

    @Test
    public void detectSoc_matchesMidLowMediaTekBeforeFlagship() {
        assertEquals(
                HardwareCodecOptimizer.SocFamily.MEDIATEK_MID_LOW,
                HardwareCodecOptimizer.detectSoc("mediatek mt6765 helio p35")
        );
        assertEquals(
                HardwareCodecOptimizer.SocFamily.MEDIATEK_MID_LOW,
                HardwareCodecOptimizer.detectSoc("mediatek mt6833 dimensity 700")
        );
        assertEquals(
                HardwareCodecOptimizer.SocFamily.MEDIATEK_MID_LOW,
                HardwareCodecOptimizer.detectSoc("mediatek helio g99")
        );
        assertEquals(
                HardwareCodecOptimizer.SocFamily.MEDIATEK_FLAGSHIP,
                HardwareCodecOptimizer.detectSoc("mediatek mt6989 dimensity 9300")
        );
        assertEquals(
                HardwareCodecOptimizer.SocFamily.QUALCOMM,
                HardwareCodecOptimizer.detectSoc("qcom sm8650 snapdragon 8 gen 3")
        );
    }

    @Test
    public void pickTrackUrl_cyclesThroughBackupUrlsSafely() {
        BiliModels.DashTrack track = new BiliModels.DashTrack();
        track.baseUrl = "https://primary.example/seg.m4s";
        track.backupUrls.add("https://backup1.example/seg.m4s");
        track.backupUrls.add("https://backup2.example/seg.m4s");

        assertEquals("https://primary.example/seg.m4s", BiliPlayerController.pickTrackUrl(track, 0));
        assertEquals("https://backup1.example/seg.m4s", BiliPlayerController.pickTrackUrl(track, 1));
        assertEquals("https://backup2.example/seg.m4s", BiliPlayerController.pickTrackUrl(track, 2));
        assertEquals("https://primary.example/seg.m4s", BiliPlayerController.pickTrackUrl(track, 99));
        assertEquals("", BiliPlayerController.pickTrackUrl(null, 0));
    }

    @Test
    public void computeMaxBackups_considersAudioBackupUrlsWhenVideoHasNone() {
        BiliModels.DashTrack video = new BiliModels.DashTrack();
        video.baseUrl = "https://v.example/v.m4s";
        BiliModels.DashTrack audio = new BiliModels.DashTrack();
        audio.baseUrl = "https://a.example/a.m4s";
        audio.backupUrls.add("https://a-bak1.example/a.m4s");
        audio.backupUrls.add("https://a-bak2.example/a.m4s");

        assertEquals(2, BiliPlayerController.computeMaxBackups(video, audio));
        assertEquals(0, BiliPlayerController.computeMaxBackups(video, null));
        assertEquals(0, BiliPlayerController.computeMaxBackups(null, null));
    }

    @Test
    public void selectOptimalVideoTrack_doesNotDowngrade4kHevc10OnPreferAvcDevice() {
        BiliModels.DashTrack t4kHevc10 = makeTrack(120, "hev1.2.4.L150.90", 3840, 2160, 18_000_000L);
        BiliModels.DashTrack t1080Avc = makeTrack(80, "avc1.640028", 1920, 1080, 4_000_000L);
        HardwareCodecOptimizer.DeviceCodecProfile avcFirst = new HardwareCodecOptimizer.DeviceCodecProfile(
                HardwareCodecOptimizer.SocFamily.MEDIATEK_MID_LOW, "test", true, true, false, false, true);

        BiliModels.DashTrack picked = HardwareCodecOptimizer.selectOptimalVideoTrack(
                java.util.Arrays.asList(t4kHevc10, t1080Avc), 120, false, avcFirst);
        assertEquals(120, picked.id);

        // On actual decoder error (forceAvcFallback=true), fall back to AVC
        BiliModels.DashTrack fallback = HardwareCodecOptimizer.selectOptimalVideoTrack(
                java.util.Arrays.asList(t4kHevc10, t1080Avc), 120, true, avcFirst);
        assertEquals(80, fallback.id);
    }

    @Test
    public void selectOptimalVideoTrack_matchesAllDolbyVisionCodecs() {
        String[] dvCodecs = {"dvh1.05.06", "dvhe.05.06", "dav1.10.08", "dvav.09.06", "dva1.09.06"};
        HardwareCodecOptimizer.DeviceCodecProfile flagship = new HardwareCodecOptimizer.DeviceCodecProfile(
                HardwareCodecOptimizer.SocFamily.QUALCOMM, "test", true, true, true, true, false);
        for (String codec : dvCodecs) {
            BiliModels.DashTrack dv = makeTrack(126, codec, 3840, 2160, 20_000_000L);
            BiliModels.DashTrack avc = makeTrack(126, "avc1.640032", 3840, 2160, 16_000_000L);
            BiliModels.DashTrack picked = HardwareCodecOptimizer.selectOptimalVideoTrack(
                    java.util.Arrays.asList(avc, dv), 126, false, flagship);
            assertEquals("Failed for codec " + codec, codec, picked.codecs);
        }
    }

    @Test
    public void qualityDiagnostics_formatsSanitizedLineWithoutCredentials() {
        BiliModels.PlayStreamInfo stream = new BiliModels.PlayStreamInfo();
        stream.sourceEndpoint = "ugc_non_wbi";
        stream.requestedQn = 120;
        stream.tryLookUsed = true;
        stream.fallbackReason = "server_no_track";
        stream.durlFallback = "https://secret.example/video?SESSDATA=abc&access_key=xyz";
        BiliModels.DashTrack t80 = makeTrack(80, "avc1.640028", 1920, 1080, 4_200_000L);
        t80.baseUrl = "https://cdn.example/seg.m4s?token=secret123";
        stream.dashVideos.add(t80);

        String line = QualityDiagnostics.formatLogLine(stream, t80, false, "");
        assertEquals(
                "endpoint=ugc_non_wbi req_qn=120 try_look=true tracks=[80] chosen_id=80 res=1920x1080 bw=4200000 codec=avc1.640028 fallback_reason=server_no_track",
                line);
        assertEquals(false, line.contains("http"));
        assertEquals(false, line.contains("SESSDATA"));
        assertEquals(false, line.contains("access_key"));
        assertEquals(false, line.contains("token"));
    }

    @Test
    public void shouldRenewStreamOnHttpError_coversHighTierTrialAndDeadline() {
        long now = 1_700_000_000L;
        // (a) UGC try_look=true, isPreview=false -> true
        assertEquals(true, BiliPlayerController.shouldRenewStreamOnHttpError(
                false, false, true, 80, now + 3600, now, 0));
        // (b) 4K quality=120, isPreview=false -> true
        assertEquals(true, BiliPlayerController.shouldRenewStreamOnHttpError(
                false, false, false, 120, now + 3600, now, 0));
        // (c) expired (or within 60s of expiring) expiresAtSec -> true
        assertEquals(true, BiliPlayerController.shouldRenewStreamOnHttpError(
                false, false, false, 80, now + 30, now, 0));
        // (d) consecutiveRenewals >= 2 -> false (no infinite loop)
        assertEquals(false, BiliPlayerController.shouldRenewStreamOnHttpError(
                true, true, true, 120, now - 10, now, 2));
        // (e) normal non-expired 1080P with trialEnabled=false, tryLookUsed=false -> false
        assertEquals(false, BiliPlayerController.shouldRenewStreamOnHttpError(
                false, false, false, 80, now + 3600, now, 0));
    }

    private static BiliModels.DashTrack makeTrack(int id, String codecs, int w, int h, long bw) {
        BiliModels.DashTrack t = new BiliModels.DashTrack();
        t.id = id;
        t.codecs = codecs;
        t.width = w;
        t.height = h;
        t.bandwidth = bw;
        return t;
    }
}

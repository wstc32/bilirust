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
}

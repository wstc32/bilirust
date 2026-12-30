package org.bili.rust.ui;

import org.bili.rust.bridge.BiliModels;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class QualitySelectionLogicTest {

    @Test
    public void resolveEffectiveQn_prefersActiveTrackThenDeliveredHighQn() {
        BiliModels.PlayStreamInfo s = new BiliModels.PlayStreamInfo();
        // Server reported stream.quality=80 even though dash delivered 120
        s.quality = 80;
        s.dashVideos.add(makeTrack(80));
        s.dashVideos.add(makeTrack(120));

        assertEquals(120, QualitySelectionLogic.resolveEffectiveQn(s, 120, 0));
        // If player actually picked track 80 (e.g. decoder fallback), honor activeTrackId
        assertEquals(80, QualitySelectionLogic.resolveEffectiveQn(s, 120, 80));

        // Server omits 120 -> picks highest <= requested
        BiliModels.PlayStreamInfo capped = new BiliModels.PlayStreamInfo();
        capped.quality = 120;
        capped.dashVideos.add(makeTrack(64));
        capped.dashVideos.add(makeTrack(80));
        assertEquals(80, QualitySelectionLogic.resolveEffectiveQn(capped, 120, 0));
    }

    @Test
    public void formatMenuOptionLabel_marksUndeliveredQualities() {
        BiliModels.PlayStreamInfo s = new BiliModels.PlayStreamInfo();
        s.dashVideos.add(makeTrack(80));
        s.dashVideos.add(makeTrack(64));

        BiliModels.QualityOption q120 = makeOpt(120, "4K 超清");
        BiliModels.QualityOption q80 = makeOpt(80, "1080P 高清");

        assertEquals("4K 超清（未下发）", QualitySelectionLogic.formatMenuOptionLabel(q120, s));
        assertEquals("1080P 高清", QualitySelectionLogic.formatMenuOptionLabel(q80, s));
        assertFalse(QualitySelectionLogic.hasDashTrack(s, 120));
        assertTrue(QualitySelectionLogic.hasDashTrack(s, 80));

        // When no dash tracks are loaded yet, do not label as undelivered
        BiliModels.PlayStreamInfo empty = new BiliModels.PlayStreamInfo();
        assertEquals("4K 超清", QualitySelectionLogic.formatMenuOptionLabel(q120, empty));
    }

    @Test
    public void buildFallbackNotice_handlesMatchServerCapDecoderAndMp4() {
        BiliModels.PlayStreamInfo s = new BiliModels.PlayStreamInfo();
        s.dashVideos.add(makeTrack(80));

        assertNull(QualitySelectionLogic.buildFallbackNotice(120, 120, s, false));
        assertNull(QualitySelectionLogic.buildFallbackNotice(80, 120, s, false));
        assertEquals(
                "服务端未下发 4K 超清 轨，当前最高 1080P 高清",
                QualitySelectionLogic.buildFallbackNotice(120, 80, s, false));
        assertEquals(
                "设备解码不支持 4K 超清，已回退至 1080P 高清",
                QualitySelectionLogic.buildFallbackNotice(120, 80, s, true));

        BiliModels.PlayStreamInfo mp4 = new BiliModels.PlayStreamInfo();
        mp4.fallbackReason = "mp4_fallback";
        assertEquals(
                "DASH 流不可用，已回退至 MP4 1080P 高清",
                QualitySelectionLogic.buildFallbackNotice(120, 80, mp4, false));
    }

    private static BiliModels.DashTrack makeTrack(int id) {
        BiliModels.DashTrack t = new BiliModels.DashTrack();
        t.id = id;
        return t;
    }

    private static BiliModels.QualityOption makeOpt(int qn, String desc) {
        BiliModels.QualityOption o = new BiliModels.QualityOption();
        o.qn = qn;
        o.desc = desc;
        return o;
    }
}

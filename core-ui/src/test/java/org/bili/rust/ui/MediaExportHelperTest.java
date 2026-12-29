package org.bili.rust.ui;

import org.bili.rust.bridge.BiliModels;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;

public final class MediaExportHelperTest {

    @Test
    public void stripCoverCdnSuffix_normalizesAndRemovesAtSuffix() {
        assertEquals(
                "https://i0.hdslb.com/bfs/archive/abc123.jpg",
                MediaExportHelper.stripCoverCdnSuffix("//i0.hdslb.com/bfs/archive/abc123.jpg@672w_378h_1c.webp")
        );
        assertEquals(
                "https://i1.hdslb.com/bfs/archive/xyz.png?v=1",
                MediaExportHelper.stripCoverCdnSuffix("http://i1.hdslb.com/bfs/archive/xyz.png@480w.avif?v=1")
        );
        assertEquals(
                "https://i2.hdslb.com/bfs/archive/plain.jpg",
                MediaExportHelper.stripCoverCdnSuffix("https://i2.hdslb.com/bfs/archive/plain.jpg")
        );
        assertEquals("", MediaExportHelper.stripCoverCdnSuffix("   "));
    }

    @Test
    public void sanitizeFileName_cleansIllegalCharsAndTruncates() {
        assertEquals("我的视频 4K 测试", MediaExportHelper.sanitizeFileName("我的视频:4K/测试?*", "BV1xx"));
        assertEquals("BV1xx", MediaExportHelper.sanitizeFileName("...   ///   ", "BV1xx"));
        StringBuilder longTitle = new StringBuilder();
        for (int i = 0; i < 120; i++) longTitle.append('a');
        assertEquals(80, MediaExportHelper.sanitizeFileName(longTitle.toString(), "BV1xx").length());
    }

    @Test
    public void formatSrtFromCues_formatsStandardSrt() {
        BiliModels.SubtitleCue c1 = new BiliModels.SubtitleCue();
        c1.fromMs = 1250L;
        c1.toMs = 3500L;
        c1.content = "你好";
        BiliModels.SubtitleCue c2 = new BiliModels.SubtitleCue();
        c2.fromMs = 3_661_005L;
        c2.toMs = 3_662_100L;
        c2.content = "世界";

        String srt = MediaExportHelper.formatSrtFromCues(Arrays.asList(c1, c2));
        String expected = "1\n00:00:01,250 --> 00:00:03,500\n你好\n\n"
                + "2\n01:01:01,005 --> 01:01:02,100\n世界\n\n";
        assertEquals(expected, srt);
        assertEquals("", MediaExportHelper.formatSrtFromCues(Collections.emptyList()));
    }
}

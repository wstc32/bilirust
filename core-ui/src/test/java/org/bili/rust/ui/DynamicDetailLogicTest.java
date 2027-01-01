package org.bili.rust.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class DynamicDetailLogicTest {

    @Test
    public void contentWidthDpRespectsWideAndShortLandscapeCaps() {
        // Go portrait 393x851: narrow screen keeps 16dp min side padding.
        assertEquals(361f, DynamicDetailLogic.contentWidthDp(
                393f, 851f, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 16), 0.01f);

        // Go short-landscape 800x360: effective max narrows from 760 to 680.
        assertEquals(680f, DynamicDetailLogic.contentWidthDp(
                800f, 360f, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 16), 0.01f);

        // HD tablet landscape 1024x640: capped at READER_MAX_WIDTH_DP (760).
        assertEquals(760f, DynamicDetailLogic.contentWidthDp(
                1024f, 640f, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 16), 0.01f);

        // Degenerate zero width falls back safely to MIN_CONTENT_WIDTH_DP.
        assertEquals(160f, DynamicDetailLogic.contentWidthDp(
                0f, 640f, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 16), 0.01f);

        // Forward card subtracts 24dp horizontal card padding and respects floor.
        assertEquals(337f, DynamicDetailLogic.forwardContentWidthDp(361f), 0.01f);
        assertEquals(160f, DynamicDetailLogic.forwardContentWidthDp(170f), 0.01f);
    }

    @Test
    public void singleImageHeightDpCoversStandardRatiosOnPhonePortrait() {
        float w = 361f;
        float h = 851f; // screenCap = round(851 * 0.60) = 511, widthCap = round(361 * 1.15) = 415 -> cap = 415

        // Landscape 16:9
        assertEquals(203, DynamicDetailLogic.singleImageHeightDp(w, h, 1600, 900, false));
        // Landscape 4:3
        assertEquals(271, DynamicDetailLogic.singleImageHeightDp(w, h, 1200, 900, false));
        // Square 1:1
        assertEquals(361, DynamicDetailLogic.singleImageHeightDp(w, h, 1000, 1000, false));
        // Portrait 3:4 (481 raw) capped to widthCap = 415
        assertEquals(415, DynamicDetailLogic.singleImageHeightDp(w, h, 900, 1200, false));
        // Tall portrait 9:16 (642 raw) capped to widthCap = 415
        assertEquals(415, DynamicDetailLogic.singleImageHeightDp(w, h, 900, 1600, false));
    }

    @Test
    public void singleImageHeightDpHandlesLongImages() {
        float w = 361f;
        float h = 851f; // cap = 415
        // Explicit isLong flag -> w * 1.05 = 379 (< cap 415)
        assertEquals(379, DynamicDetailLogic.singleImageHeightDp(w, h, 800, 1200, true));
        // Implicit long image (height > 2.5 * width) -> w * 1.05 = 379
        assertEquals(379, DynamicDetailLogic.singleImageHeightDp(w, h, 800, 2200, false));
        // Exactly 2.5x width is not strictly > 2.5x, so it hits portrait cap 415
        assertEquals(415, DynamicDetailLogic.singleImageHeightDp(w, h, 800, 2000, false));
    }

    @Test
    public void singleImageHeightDpHandlesAbnormalMetaAndFloor() {
        float w = 361f;
        float h = 851f;
        // Missing / zero / negative dimensions use fallback aspect (0.75 * 361 = 271)
        assertEquals(271, DynamicDetailLogic.singleImageHeightDp(w, h, 0, 0, false));
        assertEquals(271, DynamicDetailLogic.singleImageHeightDp(w, h, -100, 500, false));
        assertEquals(271, DynamicDetailLogic.singleImageHeightDp(w, h, 500, -100, false));
        // Non-positive window height falls back to widthCap only
        assertEquals(415, DynamicDetailLogic.singleImageHeightDp(w, 0f, 900, 1600, false));
        // Ultra-wide 4:1 (90 raw) clamps up to MIN_HEIGHT_DP = 140
        assertEquals(140, DynamicDetailLogic.singleImageHeightDp(w, h, 2000, 500, false));
    }

    @Test
    public void singleImageHeightDpCapsByScreenHeightOnWideScreens() {
        // HD tablet landscape 1024x640 -> contentW = 760, widthCap = 874, screenCap = round(640*0.60) = 384
        float tabletW = DynamicDetailLogic.contentWidthDp(
                1024f, 640f, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 16);
        assertEquals(384, DynamicDetailLogic.singleImageHeightDp(tabletW, 640f, 1000, 1000, false));
        assertEquals(384, DynamicDetailLogic.singleImageHeightDp(tabletW, 640f, 800, 2400, true));

        // Go short-landscape 800x360 -> contentW = 680, widthCap = 782, screenCap = round(360*0.60) = 216
        float shortW = DynamicDetailLogic.contentWidthDp(
                800f, 360f, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 16);
        assertEquals(216, DynamicDetailLogic.singleImageHeightDp(shortW, 360f, 1000, 1000, false));
        assertEquals(216, DynamicDetailLogic.singleImageHeightDp(shortW, 360f, 800, 2400, true));
    }

    @Test
    public void commentLabelsAndStatusStates() {
        assertEquals("", DynamicDetailLogic.commentCountLabel(0));
        assertEquals("", DynamicDetailLogic.commentCountLabel(-5));
        assertEquals("52", DynamicDetailLogic.commentCountLabel(52));
        assertEquals("1.2万", DynamicDetailLogic.commentCountLabel(12000));

        assertEquals("该动态暂不支持评论",
                DynamicDetailLogic.commentStatusText(false, false, false, null, 0, true));
        assertEquals("评论加载失败: timeout",
                DynamicDetailLogic.commentStatusText(true, false, true, "timeout", 0, false));
        assertEquals("评论加载失败: ",
                DynamicDetailLogic.commentStatusText(true, false, true, null, 3, false));
        assertEquals("评论加载中…",
                DynamicDetailLogic.commentStatusText(true, true, false, null, 0, false));
        assertEquals("暂无评论，来抢沙发",
                DynamicDetailLogic.commentStatusText(true, false, false, null, 0, true));
        // Once comments are loaded, top status stays empty (hidden).
        assertEquals("", DynamicDetailLogic.commentStatusText(true, true, false, null, 5, false));
        assertEquals("", DynamicDetailLogic.commentStatusText(true, false, false, null, 5, true));

        assertEquals("", DynamicDetailLogic.commentFooterText(0, false));
        assertEquals("", DynamicDetailLogic.commentFooterText(0, true));
        assertEquals("加载更多评论…", DynamicDetailLogic.commentFooterText(10, false));
        assertEquals("没有更多评论了", DynamicDetailLogic.commentFooterText(10, true));
    }

    @Test
    public void canSendCommentReflectsTextAttachmentAndSending() {
        assertFalse(DynamicDetailLogic.canSendComment(null, false, false));
        assertFalse(DynamicDetailLogic.canSendComment("", false, false));
        assertFalse(DynamicDetailLogic.canSendComment("   \n\t ", false, false));
        assertTrue(DynamicDetailLogic.canSendComment("你好", false, false));
        assertTrue(DynamicDetailLogic.canSendComment("", true, false));
        assertFalse(DynamicDetailLogic.canSendComment("你好", true, true));
    }
}

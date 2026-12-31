package org.bili.rust.ui;

import org.bili.rust.bridge.BiliModels;
import org.junit.Test;

import java.util.Collections;
import java.util.HashSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class DynamicFeedLogicTest {

    private static BiliModels.DynamicItem item(boolean paid, boolean ad, long mid) {
        BiliModels.DynamicItem d = new BiliModels.DynamicItem();
        d.isPaid = paid;
        d.isAd = ad;
        d.authorMid = mid;
        return d;
    }

    @Test
    public void paidHiddenByDefaultShownWhenOptedIn_adAlwaysHidden() {
        assertTrue(DynamicFeedLogic.isFiltered(item(true, false, 1), false));
        assertFalse(DynamicFeedLogic.isFiltered(item(true, false, 1), true));
        assertTrue(DynamicFeedLogic.isFiltered(item(false, true, 1), true));
        assertFalse(DynamicFeedLogic.isFiltered(item(false, false, 1), false));
    }

    @Test
    public void blockedMidHidden() {
        assertFalse(DynamicFeedLogic.isVisible(item(false, false, 9), false,
                new HashSet<>(Collections.singletonList(9L))));
        assertTrue(DynamicFeedLogic.isVisible(item(false, false, 8), false,
                new HashSet<>(Collections.singletonList(9L))));
    }

    @Test
    public void statLabelCountOrPlain() {
        assertEquals("转发", DynamicFeedLogic.statLabel("转发", 0));
        assertEquals("点赞 1.2万", DynamicFeedLogic.statLabel("点赞", 12000));
    }

    @Test
    public void fullTextThreshold() {
        assertFalse(DynamicFeedLogic.needsFullText("短动态"));
        assertTrue(DynamicFeedLogic.needsFullText("长".repeat(141)));
        assertTrue(DynamicFeedLogic.needsFullText("长".repeat(101)));
        assertFalse(DynamicFeedLogic.needsFullText("长".repeat(90)));
        assertTrue(DynamicFeedLogic.needsFullText("a\nb\nc\nd\ne"));
        // Multi-column truncates earlier (3 lines / >65 chars).
        assertFalse(DynamicFeedLogic.needsFullText("长".repeat(65), 2));
        assertTrue(DynamicFeedLogic.needsFullText("长".repeat(66), 2));
        assertFalse(DynamicFeedLogic.needsFullText("a\nb\nc", 3));
        assertTrue(DynamicFeedLogic.needsFullText("a\nb\nc\nd", 3));
        assertEquals(4, DynamicFeedLogic.bodyMaxLines(1, false));
        assertEquals(3, DynamicFeedLogic.bodyMaxLines(1, true));
        assertEquals(3, DynamicFeedLogic.bodyMaxLines(2, false));
        assertEquals(3, DynamicFeedLogic.bodyMaxLines(3, false));
    }

    @Test
    public void singleImageAspectPortraitCapped() {
        // Landscape 16:9 in a 340dp card.
        assertEquals(191, DynamicFeedLogic.singleImageHeightDp(340, 1600, 900));
        // Portrait 3:4 shown fully.
        assertEquals(453, DynamicFeedLogic.singleImageHeightDp(340, 900, 1200));
        // Taller than 3:4 capped at 4:3 height (FIT_CENTER inside).
        assertEquals(453, DynamicFeedLogic.singleImageHeightDp(340, 800, 1600));
        // Long image fixed crop.
        assertEquals(320, DynamicFeedLogic.singleImageHeightDp(340, 800, 2400));
        assertEquals(230, DynamicFeedLogic.singleImageHeightDp(340, 0, 0));

        // Multi-column (>=2): single image capped at 1:1 card width.
        assertEquals(260, DynamicFeedLogic.singleImageHeightDp(260, 900, 1200, 2));
        assertEquals(260, DynamicFeedLogic.singleImageHeightDp(260, 800, 1600, 3));
        assertEquals(260, DynamicFeedLogic.singleImageHeightDp(260, 800, 2400, 3));
        assertEquals(146, DynamicFeedLogic.singleImageHeightDp(260, 1600, 900, 2));
        assertEquals(117, DynamicFeedLogic.singleImageHeightDp(260, 2000, 400, 2));
        assertEquals(195, DynamicFeedLogic.singleImageHeightDp(260, 0, 0, 2));
        // Single-column overload delegates to original 3:4 cap.
        assertEquals(453, DynamicFeedLogic.singleImageHeightDp(340, 900, 1200, 1));
    }

    @Test
    public void bodyPlanTextAndImagesBothShown() {
        DynamicFeedLogic.BodyPlan p = DynamicFeedLogic.planBody("标题", "正文文字", 3);
        assertTrue(p.showTitle);
        assertTrue(p.showBody);
        assertTrue(p.showImages);
        assertEquals("text_image", p.kind);
    }

    @Test
    public void bodyPlanPureTextAndPureImage() {
        DynamicFeedLogic.BodyPlan text = DynamicFeedLogic.planBody("", "只有文字", 0);
        assertTrue(text.showBody);
        assertFalse(text.showImages);
        assertEquals("text_only", text.kind);
        DynamicFeedLogic.BodyPlan img = DynamicFeedLogic.planBody("", "", 2);
        assertFalse(img.showBody);
        assertTrue(img.showImages);
        assertEquals("image_only", img.kind);
    }

    @Test
    public void bodyPlanSummaryDuplicateKeepsBodyDropsTitle() {
        // 摘要/标题与正文完全相同：只去一，且保正文不保标题
        DynamicFeedLogic.BodyPlan p = DynamicFeedLogic.planBody("同一段", "同一段", 1);
        assertFalse(p.showTitle);
        assertTrue(p.showBody);
        assertTrue(p.showImages);
        assertEquals("text_image", p.kind);
        // 标题是正文第一行：正文完整保留
        DynamicFeedLogic.BodyPlan firstLine =
                DynamicFeedLogic.planBody("标题行", "标题行\n正文继续", 1);
        assertFalse(firstLine.showTitle);
        assertTrue(firstLine.showBody);
        assertTrue(firstLine.showImages);
    }

    @Test
    public void feedTabsServerTypeAndUpFilter() {
        assertEquals("all", DynamicFeedLogic.serverTypeForTab("all"));
        assertEquals("video", DynamicFeedLogic.serverTypeForTab("video"));
        assertEquals("pgc", DynamicFeedLogic.serverTypeForTab("pgc"));
        assertEquals("article", DynamicFeedLogic.serverTypeForTab("article"));
        // UP tab has no server type: fetch all, filter PGC client-side.
        assertEquals("all", DynamicFeedLogic.serverTypeForTab("up"));
        BiliModels.DynamicItem pgc = new BiliModels.DynamicItem();
        pgc.kind = "pgc";
        BiliModels.DynamicItem draw = new BiliModels.DynamicItem();
        draw.kind = "draw";
        assertFalse(DynamicFeedLogic.matchesTab(pgc, "up"));
        assertTrue(DynamicFeedLogic.matchesTab(draw, "up"));
        assertTrue(DynamicFeedLogic.matchesTab(pgc, "all"));
        assertTrue(DynamicFeedLogic.matchesTab(pgc, "pgc"));
    }

    @Test
    public void topicKeywordStripsHashes() {
        assertEquals("日常", DynamicFeedLogic.topicKeyword("#日常#"));
        assertEquals("日常", DynamicFeedLogic.topicKeyword("日常"));
    }
}

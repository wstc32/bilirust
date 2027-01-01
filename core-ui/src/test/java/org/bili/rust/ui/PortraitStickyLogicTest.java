package org.bili.rust.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class PortraitStickyLogicTest {
    @Test
    public void miniHeightIs169() {
        assertEquals(608, PortraitStickyLogic.miniHeightPx(1080));
        assertEquals(0, PortraitStickyLogic.miniHeightPx(0));
    }

    @Test
    public void heightFollowsScrollAndClamps() {
        int expanded = 1600, mini = 608;
        assertEquals(expanded, PortraitStickyLogic.heightForScroll(0, expanded, mini));
        assertEquals(expanded, PortraitStickyLogic.heightForScroll(-50, expanded, mini));
        int mid = PortraitStickyLogic.heightForScroll(496, expanded, mini);
        assertTrue(mid < expanded && mid > mini);
        assertEquals(mini, PortraitStickyLogic.heightForScroll(992, expanded, mini));
        assertEquals(mini, PortraitStickyLogic.heightForScroll(5000, expanded, mini));
    }

    @Test
    public void pullUpShrinksPlayerBeforeScrollingContent() {
        int range = 992;
        // Stage 1: expanded, content at top -> all delta shrinks player.
        int[] r = PortraitStickyLogic.consume(300, 0, range, 0);
        assertEquals(300, r[0]);
        assertEquals(0, r[1]);
        // Crossing into mini: remainder scrolls content (stage 2).
        r = PortraitStickyLogic.consume(300, 900, range, 0);
        assertEquals(92, r[0]);
        assertEquals(208, r[1]);
        // Fully mini: everything scrolls content.
        r = PortraitStickyLogic.consume(300, range, range, 500);
        assertEquals(0, r[0]);
        assertEquals(300, r[1]);
    }

    @Test
    public void pullDownScrollsContentToTopBeforeExpanding() {
        int range = 992;
        // Content not at top: pull-down only scrolls content, player stays mini.
        int[] r = PortraitStickyLogic.consume(-300, range, range, 800);
        assertEquals(0, r[0]);
        assertEquals(-300, r[1]);
        // Reaching the top mid-gesture: remainder expands the player.
        r = PortraitStickyLogic.consume(-300, range, range, 120);
        assertEquals(-180, r[0]);
        assertEquals(-120, r[1]);
        // At top: pull-down expands; past expanded the remainder is dropped.
        r = PortraitStickyLogic.consume(-300, 200, range, 0);
        assertEquals(-200, r[0]);
        assertEquals(0, r[1]);
        assertTrue(PortraitStickyLogic.isContentAtTop(0));
        assertTrue(PortraitStickyLogic.isContentAtTop(1));
        assertFalse(PortraitStickyLogic.isContentAtTop(50));
    }

    @Test
    public void threeStagesRoundTrip() {
        int range = 992, collapse = 0, contentY = 0;
        // Up: shrink fully, then scroll content 600.
        int[] r = PortraitStickyLogic.consume(1592, collapse, range, contentY);
        collapse += r[0]; contentY += r[1];
        assertEquals(range, collapse);
        assertEquals(600, contentY);
        // Down 400: content only, still mini.
        r = PortraitStickyLogic.consume(-400, collapse, range, contentY);
        collapse += r[0]; contentY += r[1];
        assertEquals(range, collapse);
        assertEquals(200, contentY);
        // Down 500: content to top (200), then expand 300.
        r = PortraitStickyLogic.consume(-500, collapse, range, contentY);
        collapse += r[0]; contentY += r[1];
        assertEquals(range - 300, collapse);
        assertEquals(0, contentY);
    }

    @Test
    public void snapThresholdHalfway() {
        assertEquals(0, PortraitStickyLogic.snapTargetPx(100, 992, 0));
        assertEquals(992, PortraitStickyLogic.snapTargetPx(400, 992, 0));
        assertEquals(992, PortraitStickyLogic.snapTargetPx(600, 992, 0));
        assertEquals(-1, PortraitStickyLogic.snapTargetPx(0, 992, 0));
        assertEquals(-1, PortraitStickyLogic.snapTargetPx(992, 992, 0));
        // Content scrolled: collapse pinned at mini, no snap.
        assertEquals(-1, PortraitStickyLogic.snapTargetPx(500, 992, 300));
    }

    @Test
    public void snapCompletesDeliberateDragEitherDirection() {
        // Light pull-up past small fraction finishes shrinking.
        assertEquals(992, PortraitStickyLogic.snapTargetPx(120, 992, 0, 30));
        assertEquals(0, PortraitStickyLogic.snapTargetPx(40, 992, 0, 30));
        // Light pull-down from mini finishes expanding (was: snapped back
        // to mini unless >80% expanded -- felt undraggable).
        assertEquals(0, PortraitStickyLogic.snapTargetPx(880, 992, 0, -30));
        assertEquals(992, PortraitStickyLogic.snapTargetPx(970, 992, 0, -30));
    }

    @Test
    public void playbackNeverInterruptedByCollapse() {
        // Was playing, paused mid-collapse -> resume.
        assertTrue(PortraitStickyLogic.shouldResumePlayback(true, false, true));
        // User pause at rest is respected.
        assertFalse(PortraitStickyLogic.shouldResumePlayback(true, false, false));
        // Still playing / was already paused -> nothing to do.
        assertFalse(PortraitStickyLogic.shouldResumePlayback(true, true, true));
        assertFalse(PortraitStickyLogic.shouldResumePlayback(false, false, true));
    }

    @Test
    public void isMiniOnlyAtEnd() {
        assertFalse(PortraitStickyLogic.isMini(0, 1600, 608));
        assertFalse(PortraitStickyLogic.isMini(500, 1600, 608));
        assertTrue(PortraitStickyLogic.isMini(992, 1600, 608));
        assertFalse(PortraitStickyLogic.isMini(992, 608, 608));
    }

    @Test
    public void fitGeometryExpandedMiniAndCentering() {
        int containerW = 1080;
        int expanded = 1920; // 9:16 portrait filling width
        int mini = PortraitStickyLogic.miniHeightPx(containerW); // 608

        // Expanded: exact 1.0x, no translation, no letterbox.
        assertEquals(1f, PortraitStickyLogic.fitScale(expanded, expanded), 0f);
        assertEquals(expanded, PortraitStickyLogic.fitHeightPx(expanded, expanded));
        assertEquals(containerW, PortraitStickyLogic.fitWidthPx(containerW, expanded, expanded));
        assertEquals(0f, PortraitStickyLogic.centerTranslationYPx(expanded, expanded), 0f);
        assertEquals(0f, PortraitStickyLogic.sideLetterboxPx(containerW, containerW), 0f);

        // Mini: scale = mini / expanded, height == mini, width <= containerW preserving ratio.
        float miniScale = PortraitStickyLogic.fitScale(mini, expanded);
        assertEquals((float) mini / expanded, miniScale, 1e-6f);
        int fitH = PortraitStickyLogic.fitHeightPx(mini, expanded);
        int fitW = PortraitStickyLogic.fitWidthPx(containerW, mini, expanded);
        assertEquals(mini, fitH);
        assertTrue(fitW > 0 && fitW <= containerW);
        float origRatio = (float) containerW / expanded;
        float scaledRatio = (float) fitW / fitH;
        assertEquals(origRatio, scaledRatio, 0.01f);
        assertEquals((containerW - fitW) / 2f,
                PortraitStickyLogic.sideLetterboxPx(containerW, fitW), 0.5f);
        assertTrue(PortraitStickyLogic.sideLetterboxPx(containerW, fitW) > 0f);

        // Scaled content centered inside expanded playerView with translationY
        // lands exactly at top=0, bottom=mini inside clipped container.
        float transY = PortraitStickyLogic.centerTranslationYPx(mini, expanded);
        float scaledTop = expanded / 2f - (expanded / 2f) * miniScale + transY;
        float scaledBottom = expanded / 2f + (expanded / 2f) * miniScale + transY;
        assertEquals(0f, scaledTop, 0.01f);
        assertEquals((float) mini, scaledBottom, 0.01f);
    }

    @Test
    public void fitScaleIsMonotonicAcrossCollapse() {
        int containerW = 1080;
        int expanded = 1600;
        int mini = PortraitStickyLogic.miniHeightPx(containerW);
        int range = PortraitStickyLogic.shrinkRangePx(expanded, mini);
        float prevScale = 1.0001f;
        int prevW = containerW + 1;
        for (int c = 0; c <= range; c += 64) {
            int h = PortraitStickyLogic.heightForCollapse(c, expanded, mini);
            float s = PortraitStickyLogic.fitScale(h, expanded);
            int w = PortraitStickyLogic.fitWidthPx(containerW, h, expanded);
            assertTrue(s > 0f && s <= 1f && s <= prevScale);
            assertTrue(w <= prevW && w <= containerW);
            assertEquals(h, PortraitStickyLogic.fitHeightPx(h, expanded));
            prevScale = s;
            prevW = w;
        }
        int endH = PortraitStickyLogic.heightForCollapse(range, expanded, mini);
        assertEquals((float) mini / expanded, PortraitStickyLogic.fitScale(endH, expanded), 1e-6f);
    }

    @Test
    public void fitGeometryClampsAbnormalInputs() {
        // Non-positive expanded height -> safe 1f / 0f.
        assertEquals(1f, PortraitStickyLogic.fitScale(500, 0), 0f);
        assertEquals(1f, PortraitStickyLogic.fitScale(500, -100), 0f);
        assertEquals(0f, PortraitStickyLogic.centerTranslationYPx(500, 0), 0f);
        assertEquals(0f, PortraitStickyLogic.centerTranslationYPx(500, -100), 0f);
        assertEquals(500, PortraitStickyLogic.fitHeightPx(500, 0));
        assertEquals(0, PortraitStickyLogic.fitHeightPx(-10, 0));

        // Height larger than expanded -> clamp to 1f / 0f.
        assertEquals(1f, PortraitStickyLogic.fitScale(2000, 1600), 0f);
        assertEquals(1600, PortraitStickyLogic.fitHeightPx(2000, 1600));
        assertEquals(1080, PortraitStickyLogic.fitWidthPx(1080, 2000, 1600));
        assertEquals(0f, PortraitStickyLogic.centerTranslationYPx(2000, 1600), 0f);

        // Zero / negative height -> clamp to MIN_FIT_SCALE in (0, 1], never NaN.
        assertEquals(PortraitStickyLogic.MIN_FIT_SCALE, PortraitStickyLogic.fitScale(0, 1600), 0f);
        assertEquals(PortraitStickyLogic.MIN_FIT_SCALE, PortraitStickyLogic.fitScale(-50, 1600), 0f);
        assertFalse(Float.isNaN(PortraitStickyLogic.fitScale(-50, 1600)));
        assertEquals(-800f, PortraitStickyLogic.centerTranslationYPx(0, 1600), 0f);
        assertEquals(-800f, PortraitStickyLogic.centerTranslationYPx(-50, 1600), 0f);

        // Negative / zero width -> 0 width, non-negative letterbox.
        assertEquals(0, PortraitStickyLogic.fitWidthPx(0, 608, 1600));
        assertEquals(0, PortraitStickyLogic.fitWidthPx(-100, 608, 1600));
        assertEquals(540f, PortraitStickyLogic.sideLetterboxPx(1080, -20), 0f);
        assertEquals(0f, PortraitStickyLogic.sideLetterboxPx(1080, 1200), 0f);
    }
}

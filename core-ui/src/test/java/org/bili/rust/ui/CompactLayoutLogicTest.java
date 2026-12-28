package org.bili.rust.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public final class CompactLayoutLogicTest {
    @Test public void userColumnsNeverClampedByWidth() {
        // Owner rule: choosing 5 columns on a 400dp phone yields 5;
        // components shrink instead of the choice being blocked.
        assertEquals(5, CompactLayoutLogic.clampColumns(5, 400f));
        assertEquals(3, CompactLayoutLogic.clampColumns(3, 360f));
        assertEquals(1, CompactLayoutLogic.clampColumns(1, 1280f));
        assertEquals(0, CompactLayoutLogic.clampColumns(0, 400f));
        assertEquals(5, CompactLayoutLogic.userColumns(9));
        // Readable-max still exists for auto/sidebar reasoning.
        assertEquals(2, CompactLayoutLogic.maxColumnsForWidth(400f));
    }
    @Test public void goDefaultsToSingleColumnWhenUnset() {
        // Never set -> Go default 1 column even on a wide window.
        assertEquals(1, CompactLayoutLogic.resolveColumns(0, false, 1, 400f));
        assertEquals(1, CompactLayoutLogic.resolveColumns(0, false, 1, 900f));
        // Explicit auto pick is preserved (not forced to 1).
        assertEquals(2, CompactLayoutLogic.resolveColumns(0, true, 1, 400f));
        // Explicit choice preserved verbatim.
        assertEquals(4, CompactLayoutLogic.resolveColumns(4, true, 1, 400f));
        // HD default (0) means auto when unset.
        assertTrue(CompactLayoutLogic.resolveColumns(0, false, 0, 900f) >= 3);
    }
    @Test public void autoColumnsAtLeastTwoWhenRoom() {
        assertEquals(2, CompactLayoutLogic.autoColumns(400f));
        assertEquals(1, CompactLayoutLogic.autoColumns(300f));
        assertTrue(CompactLayoutLogic.autoColumns(1280f) >= 4);
    }
    @Test public void sidebarGraduatedAndContentMonotonic() {
        // HD rail = Go bottom bar vertical: 84dp, never 200dp.
        assertEquals(84f, CompactLayoutLogic.sidebarWidthDp(1280f), 0.01f);
        assertEquals(84f, CompactLayoutLogic.sidebarWidthDp(680f), 0.01f);
        assertEquals(72f, CompactLayoutLogic.sidebarWidthDp(500f), 0.01f);
        assertEquals(72f, CompactLayoutLogic.sidebarWidthDp(360f), 0.01f);
        assertTrue(CompactLayoutLogic.sidebarCollapsed(500f));
        assertTrue(CompactLayoutLogic.sidebarCollapsed(800f));
        // Widening the window never shrinks the content area.
        float prev = 0f;
        for (float w = 320f; w <= 1400f; w += 20f) {
            float content = w - CompactLayoutLogic.sidebarWidthDp(w);
            assertTrue("content shrank at " + w, content >= prev - 0.01f);
            prev = content;
        }
        // Folded (500dp, rail) still fits 2 auto columns.
        assertEquals(2, CompactLayoutLogic.autoColumns(500f - 72f));
        // HD dynamic: multi-column, cards never stretched full-width.
        assertEquals(2, CompactLayoutLogic.dynamicColumns(516f));
        assertEquals(3, CompactLayoutLogic.dynamicColumns(876f));
        assertEquals(4, CompactLayoutLogic.dynamicColumns(1280f));
        assertEquals(1, CompactLayoutLogic.dynamicColumns(400f));
    }
    @Test public void titleScalesWithCardWidth() {
        assertEquals(17.5f, CompactLayoutLogic.titleTextSp(360f), 0.01f);
        // HD double-column card (~300dp) stays comfortably readable.
        assertTrue(CompactLayoutLogic.titleTextSp(300f) >= 15f);
        assertTrue(CompactLayoutLogic.titleTextSp(180f) >= 13.5f);
        float prev = Float.MAX_VALUE;
        for (float w : new float[]{360f, 300f, 220f, 180f, 140f, 110f, 72f}) {
            float sp = CompactLayoutLogic.titleTextSp(w);
            assertTrue(sp <= prev);
            prev = sp;
        }
    }
    @Test public void crowdedCardShrinksNotHides() {
        assertTrue(CompactLayoutLogic.touchTargetDp(44f, 280f) >= 40f);
        assertTrue(CompactLayoutLogic.capsuleTextSp(72f)
                < CompactLayoutLogic.capsuleTextSp(160f));
        assertTrue(CompactLayoutLogic.capsuleTextSp(160f)
                < CompactLayoutLogic.capsuleTextSp(300f));
        // 5 columns on a phone (~72dp cards): play+duration only,
        // UP name alone; HD double (~300dp): everything shown.
        assertFalse(CompactLayoutLogic.showDanmakuOnCover(72f));
        assertTrue(CompactLayoutLogic.showDanmakuOnCover(300f));
        assertFalse(CompactLayoutLogic.showFullMeta(180f));
        assertTrue(CompactLayoutLogic.showFullMeta(300f));
    }
}

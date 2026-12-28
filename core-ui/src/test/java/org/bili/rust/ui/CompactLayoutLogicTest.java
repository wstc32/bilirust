package org.bili.rust.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public final class CompactLayoutLogicTest {
    @Test public void fiveColumnsClampedOnPhone() {
        // 400dp phone: at most 2 readable (>=160dp) cards.
        assertEquals(2, CompactLayoutLogic.maxColumnsForWidth(400f));
        assertEquals(2, CompactLayoutLogic.clampColumns(5, 400f));
        assertEquals(0, CompactLayoutLogic.clampColumns(0, 400f));
        assertEquals(5, CompactLayoutLogic.clampColumns(5, 900f));
    }
    @Test public void autoColumnsAtLeastTwoWhenRoom() {
        assertEquals(2, CompactLayoutLogic.autoColumns(400f));
        assertEquals(1, CompactLayoutLogic.autoColumns(300f));
        assertTrue(CompactLayoutLogic.autoColumns(1280f) >= 4);
    }
    @Test public void sidebarCollapsesToKeepTwoColumns() {
        assertEquals(200f, CompactLayoutLogic.sidebarWidthDp(1280f), 0.01f);
        assertEquals(64f, CompactLayoutLogic.sidebarWidthDp(500f), 0.01f);
        assertTrue(CompactLayoutLogic.sidebarCollapsed(500f));
        // 500dp screen, collapsed rail -> content 436dp -> 2 columns.
        assertEquals(2, CompactLayoutLogic.autoColumns(500f - 64f));
    }
    @Test public void touchFloorAndCapsuleShrink() {
        assertTrue(CompactLayoutLogic.touchTargetDp(44f, 280f) >= 40f);
        assertTrue(CompactLayoutLogic.capsuleTextSp(160f) < CompactLayoutLogic.capsuleTextSp(300f));
    }
}

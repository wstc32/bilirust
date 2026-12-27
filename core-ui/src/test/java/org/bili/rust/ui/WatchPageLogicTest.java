package org.bili.rust.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WatchPageLogicTest {

    @Test
    public void expandedCommentsHideRelated() {
        assertFalse(WatchPageLogic.relatedVisible(true, false));
        assertTrue(WatchPageLogic.commentListVisible(true, false));
        assertFalse(WatchPageLogic.commentPreviewVisible(true, false));
    }

    @Test
    public void collapsedCommentsRestoreRelated() {
        assertTrue(WatchPageLogic.relatedVisible(false, false));
        assertFalse(WatchPageLogic.commentListVisible(false, false));
        assertTrue(WatchPageLogic.commentPreviewVisible(false, false));
    }

    @Test
    public void relatedAndCommentListNeverBothVisible() {
        for (boolean expanded : new boolean[]{false, true}) {
            for (boolean live : new boolean[]{false, true}) {
                assertFalse(WatchPageLogic.relatedVisible(expanded, live)
                        && WatchPageLogic.commentListVisible(expanded, live));
            }
        }
    }

    @Test
    public void liveRoomShowsNeither() {
        assertFalse(WatchPageLogic.relatedVisible(false, true));
        assertFalse(WatchPageLogic.relatedVisible(true, true));
        assertFalse(WatchPageLogic.commentListVisible(true, true));
        assertFalse(WatchPageLogic.commentPreviewVisible(false, true));
    }
}

package org.bili.rust.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlayerSourceSwitchLogicTest {

    @Test
    public void resetForNewSourceIncrementsGenerationAndClearsStaleFields() {
        PlayerSourceSwitchLogic.SessionState prev = PlayerSourceSwitchLogic.SessionState.empty();
        prev.loadGen = 3;
        prev.bvid = "BVoldVideo111";
        prev.aid = 999L;
        prev.cid = 888L;
        prev.ownerMid = 777L;
        prev.ownerName = "OldUp";
        prev.isLiked = true;
        prev.isFaved = true;
        prev.isFollowing = true;
        prev.replyNextOffset = "cursor_old";
        prev.replyIsEnd = false;
        prev.loadingReplies = true;
        prev.replyTotalHint = 500;
        prev.pendingUserRequestedQn = 120;
        prev.commentsExpanded = true;
        prev.didAutoOpenComments = true;

        PlayerSourceSwitchLogic.SessionState next = PlayerSourceSwitchLogic.resetForNewSource(
                prev, "BVnewVideo222", 0L, 0L, 0L, 0L, 12_000L, 80, "https://pic/new.jpg", false);

        assertEquals(4, next.loadGen);
        assertEquals("BVnewVideo222", next.bvid);
        assertEquals(0L, next.liveRoomId);
        assertEquals(0L, next.aid);
        assertEquals(0L, next.cid);
        assertEquals(0L, next.ownerMid);
        assertEquals("", next.ownerName);
        assertFalse(next.isLiked);
        assertFalse(next.isFaved);
        assertFalse(next.isFollowing);
        assertEquals("", next.replyNextOffset);
        assertTrue(next.replyIsEnd);
        assertFalse(next.loadingReplies);
        assertEquals(0, next.replyTotalHint);
        assertEquals(0, next.pendingUserRequestedQn);
        assertFalse(next.commentsExpanded);
        assertFalse(next.didAutoOpenComments);
        assertEquals(12_000L, next.initialSeekMs);
        assertEquals(80, next.currentQn);
        assertEquals("https://pic/new.jpg", next.coverUrl);
    }

    @Test
    public void staleGenerationAndProgressSavingGuardsWork() {
        assertTrue(PlayerSourceSwitchLogic.isStaleGeneration(1, 2));
        assertFalse(PlayerSourceSwitchLogic.isStaleGeneration(2, 2));

        PlayerSourceSwitchLogic.SessionState vod = PlayerSourceSwitchLogic.SessionState.empty();
        vod.bvid = "BV123";
        assertFalse(PlayerSourceSwitchLogic.shouldSavePreviousProgress(vod, 3_000L));
        assertTrue(PlayerSourceSwitchLogic.shouldSavePreviousProgress(vod, 3_001L));

        PlayerSourceSwitchLogic.SessionState live = PlayerSourceSwitchLogic.SessionState.empty();
        live.liveRoomId = 12345L;
        assertFalse(PlayerSourceSwitchLogic.shouldSavePreviousProgress(live, 60_000L));

        assertFalse(PlayerSourceSwitchLogic.shouldFinishActivityOnSelfSwitch());
    }

    @Test
    public void imagePrefetchThrottlesDuringPlaybackAndFastScroll() {
        assertTrue(ImageLoadLogic.shouldPrefetch(false, false));
        assertFalse(ImageLoadLogic.shouldPrefetch(true, false));
        assertFalse(ImageLoadLogic.shouldPrefetch(false, true));
        assertFalse(ImageLoadLogic.shouldPrefetch(true, true));
    }
}

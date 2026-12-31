package org.bili.rust.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class LiveFullscreenLogicTest {

    @Test
    public void defaultLandscapeUsesSplitPane() {
        LiveFullscreenLogic.Mode mode = LiveFullscreenLogic.resolveMode(
                true, 960f, false, false, false, false, false);
        assertEquals(LiveFullscreenLogic.Mode.SPLIT_PANE, mode);
        assertEquals(LiveFullscreenLogic.BackAction.EXIT_ROOM, LiveFullscreenLogic.onBackAction(mode));
        assertFalse(LiveFullscreenLogic.shouldUsePortraitBubble(mode));
        assertFalse(LiveFullscreenLogic.shouldUseLandscapeDrawer(mode));
        assertFalse(LiveFullscreenLogic.shouldSyncTopChromeWithController(mode));
    }

    @Test
    public void landscapeFullscreenAndChatDrawerAreSeparateFromPortraitBubble() {
        LiveFullscreenLogic.Mode fs = LiveFullscreenLogic.resolveMode(
                true, 960f, true, false, false, false, false);
        assertEquals(LiveFullscreenLogic.Mode.LANDSCAPE_FULLSCREEN, fs);
        assertEquals(LiveFullscreenLogic.BackAction.EXIT_FULLSCREEN, LiveFullscreenLogic.onBackAction(fs));
        assertFalse(LiveFullscreenLogic.shouldUsePortraitBubble(fs));
        assertFalse(LiveFullscreenLogic.shouldUseLandscapeDrawer(fs));
        assertTrue(LiveFullscreenLogic.shouldSyncTopChromeWithController(fs));

        LiveFullscreenLogic.Mode fsChat = LiveFullscreenLogic.resolveMode(
                true, 960f, true, true, false, false, false);
        assertEquals(LiveFullscreenLogic.Mode.LANDSCAPE_FULLSCREEN_CHAT, fsChat);
        assertEquals(LiveFullscreenLogic.BackAction.EXIT_FULLSCREEN, LiveFullscreenLogic.onBackAction(fsChat));
        assertFalse(LiveFullscreenLogic.shouldUsePortraitBubble(fsChat));
        assertTrue(LiveFullscreenLogic.shouldUseLandscapeDrawer(fsChat));
        assertTrue(LiveFullscreenLogic.shouldSyncTopChromeWithController(fsChat));
    }

    @Test
    public void portraitStreamAndVoiceRoomUseBubbleOnlyInPortraitWindow() {
        LiveFullscreenLogic.Mode portraitLive = LiveFullscreenLogic.resolveMode(
                false, 400f, false, false, true, false, false);
        assertEquals(LiveFullscreenLogic.Mode.PORTRAIT_FULLSCREEN_BUBBLE, portraitLive);
        assertTrue(LiveFullscreenLogic.shouldUsePortraitBubble(portraitLive));
        assertEquals(LiveFullscreenLogic.BackAction.EXIT_ROOM, LiveFullscreenLogic.onBackAction(portraitLive));

        LiveFullscreenLogic.Mode voicePortrait = LiveFullscreenLogic.resolveMode(
                false, 600f, false, false, false, true, false);
        assertEquals(LiveFullscreenLogic.Mode.PORTRAIT_FULLSCREEN_BUBBLE, voicePortrait);

        // Rotating portrait stream to landscape must NEVER keep portrait bubble mode.
        LiveFullscreenLogic.Mode portraitLiveInLandscape = LiveFullscreenLogic.resolveMode(
                true, 960f, true, false, true, false, false);
        assertEquals(LiveFullscreenLogic.Mode.LANDSCAPE_FULLSCREEN, portraitLiveInLandscape);
        assertFalse(LiveFullscreenLogic.shouldUsePortraitBubble(portraitLiveInLandscape));

        LiveFullscreenLogic.Mode portraitLiveInLandscapeSplit = LiveFullscreenLogic.resolveMode(
                true, 960f, false, false, true, false, false);
        assertEquals(LiveFullscreenLogic.Mode.SPLIT_PANE, portraitLiveInLandscapeSplit);
    }

    @Test
    public void coStreamNeverUsesPortraitBubble() {
        LiveFullscreenLogic.Mode mode = LiveFullscreenLogic.resolveMode(
                false, 600f, false, false, true, false, true);
        assertEquals(LiveFullscreenLogic.Mode.SPLIT_PANE, mode);
        assertFalse(LiveFullscreenLogic.shouldUsePortraitBubble(mode));

        LiveFullscreenLogic.Mode fs = LiveFullscreenLogic.resolveMode(
                false, 600f, true, false, true, false, true);
        assertEquals(LiveFullscreenLogic.Mode.LANDSCAPE_FULLSCREEN, fs);
    }

    @Test
    public void splitChatPaneWidthClampedBetween320And380() {
        assertEquals(320, LiveFullscreenLogic.splitChatPaneWidthDp(720f));
        assertEquals(336, LiveFullscreenLogic.splitChatPaneWidthDp(960f));
        assertEquals(380, LiveFullscreenLogic.splitChatPaneWidthDp(1280f));
    }
}

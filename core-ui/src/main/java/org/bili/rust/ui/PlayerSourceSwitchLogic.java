package org.bili.rust.ui;

/**
 * Pure state-reset logic for singleTop player activity source switching (Go / HD / TV).
 * Ensures switching to a recommended/related video or live room never leaks stale metadata,
 * replies, progress, or quality requests from the previous item.
 */
public final class PlayerSourceSwitchLogic {
    public static final long MIN_SAVE_PROGRESS_MS = 3_000L;

    public static final class SessionState {
        public int loadGen;
        public String bvid;
        public long liveRoomId;
        public long aid;
        public long cid;
        public long seasonId;
        public long epId;
        public long initialSeekMs;
        public int currentQn;
        public int pendingUserRequestedQn;
        public int currentAudioId;
        public long ownerMid;
        public String ownerName;
        public String ownerFace;
        public String coverUrl;
        public boolean isLiked;
        public boolean isFaved;
        public boolean isFollowing;
        public String replyNextOffset;
        public boolean replyIsEnd;
        public boolean loadingReplies;
        public boolean replyLoadFailed;
        public int replyTotalHint;
        public boolean commentsExpanded;
        public boolean openCommentsOnStart;
        public boolean didAutoOpenComments;
        public int currentPgcIndex;
        public String pgcSeasonTitle;

        public static SessionState empty() {
            SessionState s = new SessionState();
            s.bvid = "";
            s.ownerName = "";
            s.ownerFace = "";
            s.coverUrl = "";
            s.replyNextOffset = "";
            s.replyIsEnd = true;
            s.currentPgcIndex = -1;
            s.pgcSeasonTitle = "";
            return s;
        }
    }

    private PlayerSourceSwitchLogic() {}

    public static boolean shouldSavePreviousProgress(SessionState prev, long currentPosMs) {
        if (prev == null) return false;
        if (prev.liveRoomId > 0L) return false;
        if (prev.bvid == null || prev.bvid.trim().isEmpty()) return false;
        return currentPosMs > MIN_SAVE_PROGRESS_MS;
    }

    public static SessionState resetForNewSource(
            SessionState prev,
            String nextBvid,
            long nextLiveRoomId,
            long nextCid,
            long nextSeasonId,
            long nextEpId,
            long nextPosMs,
            int resolvedInitialQn,
            String nextPic,
            boolean openComments) {
        SessionState next = SessionState.empty();
        next.loadGen = (prev != null ? prev.loadGen : 0) + 1;
        next.bvid = nextBvid != null ? nextBvid : "";
        next.liveRoomId = Math.max(0L, nextLiveRoomId);
        next.cid = Math.max(0L, nextCid);
        next.seasonId = Math.max(0L, nextSeasonId);
        next.epId = Math.max(0L, nextEpId);
        next.initialSeekMs = Math.max(0L, nextPosMs);
        next.currentQn = resolvedInitialQn > 0 ? resolvedInitialQn : 80;
        next.coverUrl = nextPic != null ? nextPic : "";
        next.openCommentsOnStart = openComments;
        return next;
    }

    public static boolean isStaleGeneration(int capturedGen, int currentGen) {
        return capturedGen != currentGen;
    }

    /**
     * With launchMode="singleTop" on PhonePlayerActivity / TabletPlayerActivity / TvPlayerActivity,
     * self-switches must NOT call finish() after startActivity(); otherwise Android destroys the
     * activity instead of reusing it via onNewIntent().
     */
    public static boolean shouldFinishActivityOnSelfSwitch() {
        return false;
    }
}

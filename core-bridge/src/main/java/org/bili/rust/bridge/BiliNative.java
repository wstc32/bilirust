package org.bili.rust.bridge;

/**
 * Pure Java JNI bridge to Rust libbili_core.so.
 * Every method returns a JSON envelope: {"ok":true,"data":...} or {"ok":false,"error":"..."}.
 */
public final class BiliNative {
    static {
        System.loadLibrary("bili_core");
    }

    private BiliNative() {}

    public static native String nativeVersion();
    public static native String nativeSetSession(String sessionJson);
    public static native String nativeSetIncognito(boolean enabled);

    public static native String nativeGetHomeFeed(int freshIdx, int pageSize);
    public static native String nativeGetPopular(int pn, int ps);
    public static native String nativeGetRegionFeed(int rid, int pn, int ps);
    public static native String nativeGetBangumiSections(int seasonType, int page);
    public static native String nativeGetSplashList(int width, int height);
    public static native String nativeResolveBangumiEp(long epId);
    public static native String nativeGetBangumiDetail(long seasonId, long epId);
    public static native String nativeSearchSuggest(String term);
    public static native String nativeSearchVideos(String keyword, int page);
    public static native String nativeGetVideoDetail(String bvid);
    public static native String nativeGetRelatedVideos(String bvid);
    public static native String nativeGetPlayUrl(String bvid, long cid, int qn);
    public static native String nativeGetPlayUrlMp4(String bvid, long cid, int qn);
    public static native String nativeSetRoamingConfig(String configJson);
    public static native String nativeSetSponsorBlockApi(String apiUrl);
    public static native String nativeTestRoamingServers();
    public static native String nativeTestUposServers();
    public static native String nativeExportRoamingConfig();
    public static native String nativeImportRoamingConfig(String rawJson);
    public static native String nativeResolveEffectiveQn(boolean isWifi, boolean isFullscreen, boolean isLive, boolean isMini);
    public static native String nativeGetRoamingBangumiSections(String area, int seasonType, int page);
    public static native String nativeDownloadVideo(String bvid, long cid, long epId, String destPath, int qn);
    public static native String nativeGetPgcPlayUrl(String bvid, long cid, long epId, long seasonId, int qn);
    public static native String nativeGetDanmaku(long aid, long cid, long segmentIndex, String filterJson);
    public static native String nativeGetDmMask(String bvid, long cid);
    public static native String nativeGetDmMaskSegment(String maskUrl, long segmentIndex);
    public static native String nativeGetSubtitleList(String bvid, long cid);
    public static native String nativeFetchSubtitleCues(String subtitleUrl, boolean convertToSimplified);
    public static native String nativeParseSubtitleContent(String rawContent, boolean convertToSimplified);
    public static native String nativeGetReplies(long aid, String nextOffset);
    public static native String nativeGetRepliesSorted(long aid, String nextOffset, int mode);
    public static native String nativeGetSponsorSegments(String bvid);

    public static native String nativeGetHistory(int ps);
    public static native String nativeGetHistoryPaged(long max, long viewAt, int ps);
    public static native String nativeGetWatchLater();
    public static native String nativeGetFavFolders(long mid);
    public static native String nativeGetFavResources(long mediaId, int pn, int ps);
    public static native String nativeGetDynamicFeed(String offset, String feedType);
    public static native String nativePublishDynamic(String title, String text, String picsJson,
            boolean closeComment, boolean onlyFans, long timerPubTime,
            long voteId, String voteTitle, String atJson);
    public static native String nativeCreateVote(String title, String optionsJson);
    public static native String nativeGetDynamicDetail(String idStr);
    public static native String nativeGetArticleDetail(long id);
    public static native String nativeGetRepliesTyped(long oid, int replyType, String nextOffset, int mode);
    public static native String nativeGetSubRepliesTyped(long oid, int replyType, long root, int pn, int ps);
    public static native String nativePostReplyTyped(long oid, int replyType, String message, long root, long parent, String picturesJson);
    public static native String nativeUploadReplyImage(byte[] bytes, String filename, String mime);
    public static native String nativeParseLiveDanmakuEvent(String rawJson);
    public static native String nativeGetLiveRooms(int page, int pageSize);
    public static native String nativeGetLivePlayUrl(long roomId, int qn);
    public static native String nativeGetLiveRoomInfo(long roomId);
    public static native String nativeGetLiveDanmuInfo(long roomId);
    public static native String nativeGetLiveDanmakuHistory(long roomId);
    public static native String nativeSendLiveDanmaku(long roomId, String msg);

    public static native String nativeLikeVideo(String bvid, boolean like);
    public static native String nativeCoinVideo(String bvid, int multiply, boolean selectLike);
    public static native String nativeFavoriteVideo(long aid, String addMediaIds, String delMediaIds);
    public static native String nativeAddWatchLater(String bvid);
    public static native String nativeTripleVideo(String bvid);
    public static native String nativeShareVideo(String bvid);
    public static native String nativeLikeReply(long aid, long rpid, boolean like);
    public static native String nativeSendDanmaku(String bvid, long cid, String msg, long progressMs, int mode, int color);
    public static native String nativePostReply(long aid, String message, long root, long parent);
    public static native String nativeGetMessageFeed(String kind);
    public static native String nativeGetMessageFeedPaged(String kind, long cursorId, long cursorTime, int page, int ps);
    public static native String nativeGetMessageSessions();
    public static native String nativeGetMessageSessionsPaged(long endTs, int size);
    public static native String nativeGetSessionMsgs(long talkerId, long sessionType, long endSeqno);
    public static native String nativeSendPrivateMessage(long receiverId, long receiverType, String text);

    public static native String nativeQrGenerate(String flavor);
    public static native String nativeQrPoll(String qrcodeKey, String flavor);
    public static native String nativeQrRenderMatrix(String content);
    public static native String nativeRefreshProfile();
    public static native String nativeConfirmQrLogin(String qrInput);
    /** publicEnv=true 公共环境（一天有效期），false 安全环境。 */
    public static native String nativeConfirmQrLoginEnv(String qrInput, boolean publicEnv);

    public static native String nativeCastDiscover(int timeoutMs);
    public static native String nativeCastSendCommand(String host, int port, String cmd,
            String bvid, long cid, String title, long posMs, int qn, boolean danmaku,
            float speed, int volume, String pin);
    public static native String nativeCastGetStatus(String host, int port);
    public static native String nativeCastSendDlna(String controlUrl, String mediaUrl, String title);

    public static native String nativeTvReceiverStart(String deviceName, String pin, int port);
    public static native String nativeTvReceiverStop();
    public static native String nativeTvReceiverPollCommand();
    public static native String nativeTvReceiverWaitCommand(int timeoutMs);
    public static native String nativeTvReceiverUpdateStatus(boolean playing, String bvid,
            String title, long posMs, long durationMs, boolean danmakuEnabled, int qn,
            float speed, int volume, boolean live);

    public static native String nativeSearchVideosOrdered(String keyword, int page, String order);
    public static native String nativeGetHotSearch();
    public static native String nativeGetSubReplies(long aid, long root, int pn, int ps);
    public static native String nativeGetUserCard(long mid);
    public static native String nativeGetUserVideos(long mid, int pn, int ps);
    public static native String nativeGetRelation(long fid);
    public static native String nativeModifyRelation(long fid, int act);
    public static native String nativeGetRelations(long mid, String kind, int pn, int ps);
    public static native String nativeGetUnreadCount();
    public static native String nativeDeleteHistory(long aid);
    public static native String nativeRemoveWatchLater(long aid);
    public static native String nativeReportHeartbeat(long aid, long cid, long playedTimeSec);
}

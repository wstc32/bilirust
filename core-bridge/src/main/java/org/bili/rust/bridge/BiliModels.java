package org.bili.rust.bridge;

import java.util.ArrayList;
import java.util.List;

public final class BiliModels {
    private BiliModels() {}

    public static final class VideoCard {
        public String bvid = "";
        public long aid;
        public long cid;
        public String title = "";
        public String pic = "";
        public String ownerName = "";
        public long ownerMid;
        public String ownerFace = "";
        public long duration;
        public long view;
        public long danmaku;
        public long pubdate;
        /** Manuscript labels from Rust （付费/充电专属/直播回放/合集...); empty = none. */
        public final java.util.List<String> labels = new ArrayList<>();
        /** Paid/charge-exclusive (Rust explicit fields); hidden by default. */
        public boolean isPaid;
        /** Real watch progress in seconds from history cursor (-1 = finished, 0 = unknown). */
        public long progress;
        /** Comment timestamp jump target (ms); 0 = start. */
        public long startMs;
        /** PGC (bangumi / movie / documentary) identifiers when opened from Bangumi UI. */
        public long seasonId;
        public long epId;
    }

    public static final class BangumiItem {
        public long seasonId; public long epId;
        public String title = ""; public String cover = "";
        public String indexShow = ""; public String score = "";
        public String stat = ""; public String badge = "";
    }
    public static final class BangumiEpisode {
        public long epId; public String bvid = ""; public long cid;
        public String title = ""; public String longTitle = ""; public String badge = "";
    }
    public static final class BangumiDetail {
        public long seasonId; public String title = ""; public String cover = "";
        public String evaluate = ""; public String indexShow = "";
        public final java.util.List<BangumiEpisode> episodes = new ArrayList<>();
    }
    public static final class BangumiSection {
        public String title = "";
        public final java.util.List<BangumiItem> items = new ArrayList<>();
    }

    public static final class VideoPage {
        public long cid;
        public int page;
        public String part = "";
        public long duration;
        public int width;
        public int height;
        public int rotate;
        public boolean isPortrait;
    }

    public static final class VideoDetail {
        public String bvid = "";
        public long aid;
        public long cid;
        public String title = "";
        public String desc = "";
        public String pic = "";
        public String ownerName = "";
        public long ownerMid;
        public String ownerFace = "";
        public long duration;
        public long view;
        public long danmaku;
        public long reply;
        public long favorite;
        public long coin;
        public long like;
        public final List<VideoPage> pages = new ArrayList<>();
        public int width;
        public int height;
        public boolean isPortrait;
    }

    public static final class DashTrack {
        public int id;
        public String baseUrl = "";
        public final List<String> backupUrls = new ArrayList<>();
        public long bandwidth;
        public String mimeType = "";
        public String codecs = "";
        public int width;
        public int height;
        public String frameRate = "";
    }

    public static final class QualityOption {
        public int qn;
        public String desc = "";
    }

    public static final class PlayStreamInfo {
        public int quality;
        public final List<QualityOption> acceptQualities = new ArrayList<>();
        public final List<DashTrack> dashVideos = new ArrayList<>();
        public final List<DashTrack> dashAudios = new ArrayList<>();
        public String durlFallback = "";
        public String referer = "https://www.bilibili.com/";
        public String userAgent = "Mozilla/5.0";
        public int width;
        public int height;
        public boolean isPortrait;
        public boolean isPreview;
        public int requestedQn;
        public String sourceEndpoint = "";
        public boolean tryLookUsed;
        public String fallbackReason = "";
        public long expiresAtSec;
    }

    public static final class SubtitleTrack {
        public long id;
        public String lan = "";
        public String lanDoc = "";
        public String subtitleUrl = "";
        public int aiType;
        public int aiStatus;
        public boolean isAi;
        public boolean isTranslation;
        public boolean isConvertedZhCn;
    }

    public static final class SubtitleListResponse {
        public final List<SubtitleTrack> tracks = new ArrayList<>();
        public boolean needLoginSubtitle;
        public String source = "";
    }

    public static final class SubtitleCue {
        public long fromMs;
        public long toMs;
        public String content = "";
        public int location = 2;
    }

    public static final class DanmakuItem {
        public long id;
        public int progressMs;
        public int mode;
        public int fontsize;
        public int color;
        public String content = "";
        public int repeatCount = 1;
    }

    public static final class DmMaskInfo {
        public String maskUrl = "";
        public int fps = 30;
    }
    public static final class DmMaskFrame {
        public long timeMs;
        public String path = "";
    }
    /** Rich segment from Rust: kind=text|emoji|topic|web|at|goods. */
    public static final class RichSegment {
        public String kind = "text";
        public String text = "";
        public String url = "";
        public int size = 1;
        /** Target mid/topic id for at/topic segments. */
        public long rid;
        public String jumpUrl = "";
        public String price = "";
    }

    public static final class ReplyPicture {
        public String url = "";
        public int width;
        public int height;
        public long sizeKb;
    }

    public static final class ReplyItem {
        public long rpid;
        public String uname = "";
        public String avatar = "";
        public String message = "";
        public final List<RichSegment> segments = new ArrayList<>();
        public final List<ReplyPicture> pictures = new ArrayList<>();
        public long like;
        public long ctime;
        public long rcount;
    }

    public static final class ReplyPage {
        public final List<ReplyItem> items = new ArrayList<>();
        public String nextOffset = "";
        public boolean isEnd = true;
        public long totalCount = 0;
    }

    public static final class MessageItem {
        public long id;
        public String kind = "";
        public long senderMid;
        public String senderName = "";
        public String senderAvatar = "";
        public String content = "";
        public String targetTitle = "";
        public String bvid = "";
        public String dynamicId = "";
        public String uri = "";
        public long timeSec;
    }

    /** Private-message session row; no VIP fields by design (never rendered). */
    public static final class MessageSession {
        public long talkerId;
        public long sessionType;
        public String name = "";
        public String face = "";
        public String summary = "";
        public long timeSec;
        public long unreadCount;
        public boolean isDnd;
        public boolean isFollow;
        public long systemMsgType;
        public long officialType = -1;
        public long liveStatus;
    }

    public static final class HistoryPage {
        public final List<VideoCard> items = new ArrayList<>();
        public long nextMax;
        public long nextViewAt;
        public boolean hasMore;
    }

    public static final class MessageFeedPage {
        public final List<MessageItem> items = new ArrayList<>();
        public long cursorId;
        public long cursorTime;
        public int nextPage = 1;
        public boolean isEnd;
    }

    public static final class MessageSessionPage {
        public final List<MessageSession> items = new ArrayList<>();
        public long nextEndTs;
        public boolean hasMore;
    }

    /** One private-message bubble. */
    public static final class PrivateMessage {
        public long seqno;
        public long senderUid;
        public String senderName = "";
        public String senderFace = "";
        public long msgType;
        public String text = "";
        public String imageUrl = "";
        public String bvid = "";
        public String uri = "";
        public long timestamp;
        public boolean isSelf;
        public boolean recalled;
    }

    public static final class FavFolder {
        public long id;
        public long fid;
        public long mid;
        public String title = "";
        public long mediaCount;
    }

    /** One followed-users dynamic entry (图文/视频/转发/专栏/直播推荐). */
    public static final class DynamicItem {
        public String idStr = "";
        public String kind = "";
        public String authorName = "";
        public long authorMid;
        public String authorFace = "";
        public long pubTs;
        public String pubTime = "";
        public String text = "";
        public final List<RichSegment> segments = new ArrayList<>();
        public long commentOid;
        public int commentType = 17;
        public String title = "";
        public final List<String> images = new ArrayList<>();
        public final List<DynamicImage> imageMetas = new ArrayList<>();
        /** text_only|text_image|image_only|article|video|live|forward (Rust). */
        public String bodyKind = "";
        public VideoCard video;
        public long liveRoomId;
        /** 1=live, 0=ended (filtered in Rust feed), -1=unknown. */
        public int liveStatus = -1;
        public final java.util.List<String> labels = new ArrayList<>();
        public DynamicItem forward;
        public long forwardCount;
        public long commentCount;
        public long likeCount;
        public boolean isArticle;
        public long articleId;
        public String articleSummary = "";
        public String articleCover = "";
        public long articleView;
        /** 投稿了视频/投稿了文章/直播了... (Rust pub_action or derived). */
        public String actionText = "";
        public String authorPendant = "";
        /** -1 none, 0 personal, 1 institution. */
        public int authorOfficialType = -1;
        public String authorOfficialDesc = "";
        /** Parsed for filtering decisions only; never rendered (no VIP badge). */
        public int authorVipType;
        public int authorVipStatus;
        public String decorationUrl = "";
        public long liveOnline;
        /** Goods attachment: text-only degradation, no shopping card. */
        public String goodsTitle = "";
        public boolean isPaid;
        public boolean isAd;
    }

    public static final class ArticleNode {
        /** paragraph|heading|image|quote */
        public String kind = "paragraph";
        public String text = "";
        public String url = "";
        public int level;
    }

    public static final class ArticleDetail {
        public long id;
        public String title = "";
        public String summary = "";
        public String cover = "";
        public String authorName = "";
        public long authorMid;
        public String authorFace = "";
        public long view;
        public long reply;
        public long like;
        public final List<ArticleNode> nodes = new ArrayList<>();
    }

    public static final class DynamicImage {
        public String url = "";
        public int width;
        public int height;
        public boolean isLong() { return width > 0 && height > width * 5 / 2; }
    }

    /** Top-strip UP （最常访问/最新未读） from Rust up_list parsing. */
    public static final class DynamicUp {
        public long mid;
        public String name = "";
        public String face = "";
        public boolean hasUpdate;
        public int liveStatus = -1;
        public long liveRoomId;
        public String pendant = "";
        public int officialType = -1;
        public int vipType;
        public int vipStatus;
    }

    public static final class DynamicFeedPage {
        /** Video-only projection (TV grid / type=video feed). */
        public final List<VideoCard> items = new ArrayList<>();
        /** Full mixed entries (Phone/Tablet / type=all feed). */
        public final List<DynamicItem> dynamics = new ArrayList<>();
        public final List<DynamicUp> upList = new ArrayList<>();
        public long liveUpCount;
        public String offset = "";
        public boolean hasMore;
    }

    public static final class LiveRoomCard {
        public long roomId;
        public long uid;
        public String title = "";
        public String uname = "";
        public String face = "";
        public String cover = "";
        public String areaName = "";
        public long online;
    }

    public static final class LiveStreamInfo {
        public long roomId;
        public String playUrl = "";
        public final List<String> backupUrls = new ArrayList<>();
        public boolean isHls;
        public boolean isPortrait;
        public int qn;
        public final List<Integer> acceptQn = new ArrayList<>();
        public String referer = "https://live.bilibili.com/";
        public String userAgent = "Mozilla/5.0";
    }

    public static final class LiveRoomInfo {
        public long roomId;
        public long uid;
        public String title = "";
        public String areaName = "";
        public long online;
        public int liveStatus = 1;
        public String uname = "";
        public String face = "";
        public long fans;
        public long likeCount;
        public boolean isFollowing;
        public String cover = "";
        public String parentAreaName = "";
        /** Voice/chat hall: cover + mic seats UI, no video frame. */
        public boolean isVoice;
        public final List<LiveSeat> seats = new ArrayList<>();
        /** Explicit co-stream room-field flag; aspect is the fallback. */
        public boolean isCoStream;
        public final List<LiveSeat> participants = new ArrayList<>();
    }

    public static final class LiveSeat {
        public long uid;
        public String uname = "";
        public String face = "";
        /** 心动值 when reported; 0 = hide. */
        public long heart;
        public boolean isAdmin;
    }

    public static final class LiveDanmakuMsg {
        public long uid;
        public String uname = "";
        public String text = "";
        public String timeline = "";
        public String medalName = "";
        public int medalLevel;
        /** danmu|enter|follow|share (Rust-parsed WS event). */
        public String kind = "danmu";
        public int userLevel;
        public boolean isAdmin;
        public long medalColor;
    }

    public static final class SponsorSegment {
        public String category = "sponsor";
        public double startSec;
        public double endSec;
        public String uuid = "";
    }

    public static final class QrCodeInfo {
        public String url = "";
        public String qrcodeKey = "";
        public String authCode = "";
        public String flavor = "";
    }

    public static final class QrMatrix {
        public int size;
        public String modules = "";
    }

    public static final class LiveDanmuInfo {
        public long roomId;
        public String host = "";
        public int port = 2243;
        public int wssPort = 443;
        public int wsPort = 2244;
        public String token = "";
        public long uid;
        public String buvid3 = "";
    }

    public static final class SplashItem {
        public long id;
        public String title = "";
        public String thumb = "";
        public String logoUrl = "";
        public String mode = "";
        public String source = "brand";
        public long beginTime;
        public long endTime;
        public int duration = 3;
        /** Null when API omits probability; 0.0..=1.0 when provided. */
        public Double probability;
        public String uri = "";
        public boolean isEasterEgg;
    }

    public static final class SplashBundle {
        public final List<SplashItem> items = new ArrayList<>();
        public SplashItem selectedEasterEgg;
        public long pullInterval;
    }

    public static final class AccountSession {
        public long mid;
        public String uname = "";
        public String face = "";
        public String sessdata = "";
        public String biliJct = "";
        public String dedeUserid = "";
        public String buvid3 = "";
        public int level;
        public double coins;
        public long currentExp;
        public long nextExp;
        public long dynamicCount;
        public long following;
        public long follower;
        public double bcoin;
        public boolean seniorMember;
        public String accessToken = "";
        public String accessTokenFlavor = "";
        public String refreshToken = "";
        public String appAccessToken = "";
        public String appRefreshToken = "";
        public String buvid = "";
        /** Normalized birthday ("MMDD") from real account profile; empty if unknown. */
        public String birthday = "";
    }

    public static final class QrPollResult {
        public long code;
        public String message = "";
        public boolean loggedIn;
        public AccountSession session;
    }

    public static final class CastDevice {
        public String id = "";
        public String name = "";
        public String host = "";
        public int port;
        public String protocol = "bilicast";
        public String controlUrl = "";
        public boolean pinRequired;
    }

    public static final class CastCommand {
        public String cmd = "";
        public String bvid = "";
        public long cid;
        public String title = "";
        public long posMs;
        public int qn = 80;
        public boolean danmaku = true;
        public float speed = 1.0f;
        public int volume = -1;
        public String pin = "";
    }

    public static final class TvPlaybackStatus {
        public boolean playing;
        public String bvid = "";
        public String title = "";
        public long posMs;
        public long durationMs;
        public boolean danmakuEnabled = true;
        public int qn = 80;
        public float speed = 1.0f;
        /** TV media volume percent 0..100, -1 when the TV build does not report it. */
        public int volume = -1;
        public boolean live;
    }

    public static final class UserCardInfo {
        public long mid;
        public String name = "";
        public String face = "";
        public String sign = "";
        public int level;
        public long fans;
        public long attention;
        public long archiveCount;
        public long likeNum;
        public boolean following;
    }

    public static final class RelationUser {
        public long mid;
        public String uname = "";
        public String face = "";
        public String sign = "";
        public int attribute;
        public long officialType = -1;
        public long mtime;
    }

    public static final class HotSearchItem {
        public String keyword = "";
        public String showName = "";
        public String icon = "";
        public String tag = "";
    }

    public static final class UnreadCount {
        public long reply;
        public long at;
        public long like;
        public long sysMsg;
        public long chat;
        public long total;
    }

    public static final class ServerTestResult {
        public String area = "";
        public String server = "";
        public boolean ok;
        public int statusCode;
        public long latencyMs;
        public String error = "";
    }

    public static final class UposTestResult {
        public String id = "";
        public String label = "";
        public String host = "";
        public boolean ok;
        public int statusCode;
        public long latencyMs;
        public String error = "";
    }

    public static final class DownloadResult {
        public String path = "";
        public long bytes;
        public int threadsUsed;
        public int quality;
    }
}

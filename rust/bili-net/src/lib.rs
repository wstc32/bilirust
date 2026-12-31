pub mod roaming;
pub mod subtitle;
pub mod wbi;

pub use roaming::{
    parse_roaming_server_list, roaming_base_url, DownloadResult, RoamingConfig, ServerTestResult,
    UposPreset, UposTestResult, DEFAULT_ROAMING_CN_SERVER, DEFAULT_ROAMING_HK_SERVER,
    DEFAULT_ROAMING_TH_SERVER, DEFAULT_ROAMING_TW_SERVER, ROAMING_REQUEST_TIMEOUT,
};
pub use subtitle::{
    normalize_subtitle_url, parse_bcc_subtitles, parse_subtitle_list, trad_to_simp, SubtitleCue,
    SubtitleListResponse, SubtitleTrack,
};

use bili_danmaku::{process_danmaku, DanmakuFilterConfig, FlatDanmaku};
use bili_proto::{
    decode_grpc_frame, encode_grpc_frame, encode_metadata_header, grpc_paths, BiliDevice,
    BiliMetadata, BiliNetwork, DmSegMobileReply, DmSegMobileReq,
};
use prost::Message;
use reqwest::header::{HeaderMap, HeaderValue, COOKIE, REFERER, USER_AGENT};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::BTreeMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Arc;
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use thiserror::Error;
use tokio::sync::RwLock;

const DEFAULT_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
const DEFAULT_REFERER: &str = "https://www.bilibili.com/";
const DEFAULT_SPONSOR_BLOCK_API: &str = "https://bsb.prts.cc/api/skipSegments";

#[derive(Debug, Error)]
pub enum NetError {
    #[error("http error: {0}")]
    Http(#[from] reqwest::Error),
    #[error("json parse error: {0}")]
    Json(#[from] serde_json::Error),
    #[error("proto error: {0}")]
    Proto(#[from] bili_proto::ProtoError),
    #[error("protobuf decode error: {0}")]
    ProstDecode(#[from] prost::DecodeError),
    #[error("api error ({code}): {message}")]
    Api { code: i64, message: String },
    #[error("invalid response: {0}")]
    Invalid(String),
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct AccountSession {
    pub mid: i64,
    pub uname: String,
    pub face: String,
    pub sessdata: String,
    pub bili_jct: String,
    pub dede_userid: String,
    pub buvid3: String,
    pub level: i32,
    pub coins: f64,
    pub current_exp: i64,
    pub next_exp: i64,
    pub dynamic_count: i64,
    pub following: i64,
    pub follower: i64,
    #[serde(default)]
    pub bcoin: f64,
    #[serde(default)]
    pub senior_member: bool,
    /// Own-device app credential (HD/TV auth_code poll). Bound to the
    /// appkey that issued it; must NOT be used to authorize another
    /// device's web QR (that yields -663 鉴权失败).
    #[serde(default)]
    pub access_token: String,
    #[serde(default)]
    pub access_token_flavor: String,
    #[serde(default)]
    pub refresh_token: String,
    /// Mobile-app (mobi_app=android) credential used by Go to
    /// authorize HD/TV/web QR logins. Kept separate from the
    /// own-device TV/HD credential above.
    #[serde(default)]
    pub app_access_token: String,
    #[serde(default)]
    pub app_refresh_token: String,
    /// Persistent device fingerprint (XY + md5), generated once and
    /// reused; randomising it per request trips risk control.
    #[serde(default)]
    pub buvid: String,
    /// Normalized birthday ("MMDD") from real account profile; empty if unknown.
    #[serde(default)]
    pub birthday: String,
}

impl AccountSession {
    pub fn cookie_header(&self, incognito: bool) -> String {
        if incognito {
            // Strict mid=0 anonymous isolation: never leak real buvid3 or SESSDATA
            return "buvid3=BILI-ANON-00000000-0000-0000-0000-000000000000infoc".to_string();
        }
        let mut parts = Vec::new();
        if !self.sessdata.is_empty() {
            parts.push(format!("SESSDATA={}", self.sessdata));
        }
        if !self.bili_jct.is_empty() {
            parts.push(format!("bili_jct={}", self.bili_jct));
        }
        if !self.dede_userid.is_empty() {
            parts.push(format!("DedeUserID={}", self.dede_userid));
        }
        if !self.buvid3.is_empty() {
            parts.push(format!("buvid3={}", self.buvid3));
        }
        parts.join("; ")
    }
}

#[derive(Debug, Clone)]
struct WbiKeys {
    img_key: String,
    sub_key: String,
    fetched_at: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default, PartialEq)]
pub struct SplashItem {
    pub id: i64,
    pub title: String,
    pub thumb: String,
    pub logo_url: String,
    pub mode: String,
    pub source: String,
    pub begin_time: i64,
    pub end_time: i64,
    pub duration: i32,
    pub probability: Option<f64>,
    pub uri: String,
    pub is_easter_egg: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default, PartialEq)]
pub struct SplashBundle {
    pub items: Vec<SplashItem>,
    pub selected_easter_egg: Option<SplashItem>,
    pub pull_interval: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VideoCard {
    pub bvid: String,
    pub aid: i64,
    pub cid: i64,
    pub title: String,
    pub pic: String,
    pub owner_name: String,
    pub owner_mid: i64,
    pub owner_face: String,
    pub duration: i64,
    pub view: i64,
    pub danmaku: i64,
    pub pubdate: i64,
    /// Official-style manuscript labels （付费稿件/充电专属/直播回放/合集/badge text...).
    /// Empty = no label, UI must not reserve space.
    #[serde(default)]
    pub labels: Vec<String>,
    /// Paid / charge-exclusive manuscript (explicit API fields only).
    /// UI hides these by default (设置「显示付费内容」default off).
    #[serde(default)]
    pub is_paid: bool,
    /// Real watch progress in seconds from history cursor (-1 = finished, 0 = unknown/unwatched).
    #[serde(default)]
    pub progress: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BangumiItem {
    pub season_id: i64,
    pub ep_id: i64,
    pub title: String,
    pub cover: String,
    pub index_show: String,
    pub score: String,
    pub stat: String,
    /// Only non-commercial badge kept (独家); 会员 badges dropped.
    pub badge: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BangumiEpisode {
    pub ep_id: i64,
    pub bvid: String,
    pub cid: i64,
    pub title: String,
    pub long_title: String,
    pub badge: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BangumiDetail {
    pub season_id: i64,
    pub title: String,
    pub cover: String,
    pub evaluate: String,
    pub index_show: String,
    pub episodes: Vec<BangumiEpisode>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BangumiSection {
    pub title: String,
    pub items: Vec<BangumiItem>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VideoPage {
    pub cid: i64,
    pub page: i32,
    pub part: String,
    pub duration: i64,
    #[serde(default)]
    pub width: i32,
    #[serde(default)]
    pub height: i32,
    #[serde(default)]
    pub rotate: i32,
    #[serde(default)]
    pub is_portrait: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VideoDetail {
    pub bvid: String,
    pub aid: i64,
    pub cid: i64,
    pub title: String,
    pub desc: String,
    pub pic: String,
    pub owner_name: String,
    pub owner_mid: i64,
    pub owner_face: String,
    pub duration: i64,
    pub view: i64,
    pub danmaku: i64,
    pub reply: i64,
    pub favorite: i64,
    pub coin: i64,
    pub like: i64,
    pub pages: Vec<VideoPage>,
    #[serde(default)]
    pub width: i32,
    #[serde(default)]
    pub height: i32,
    #[serde(default)]
    pub is_portrait: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DashMediaTrack {
    pub id: i32,
    pub base_url: String,
    pub backup_urls: Vec<String>,
    pub bandwidth: i64,
    pub mime_type: String,
    pub codecs: String,
    pub width: i32,
    pub height: i32,
    pub frame_rate: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct QualityOption {
    pub qn: i32,
    pub desc: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlayStreamInfo {
    pub quality: i32,
    pub accept_qualities: Vec<QualityOption>,
    pub dash_videos: Vec<DashMediaTrack>,
    pub dash_audios: Vec<DashMediaTrack>,
    pub durl_fallback: String,
    pub referer: String,
    pub user_agent: String,
    #[serde(default)]
    pub width: i32,
    #[serde(default)]
    pub height: i32,
    #[serde(default)]
    pub is_portrait: bool,
    #[serde(default)]
    pub is_preview: bool,
    #[serde(default)]
    pub requested_qn: i32,
    #[serde(default)]
    pub source_endpoint: String,
    #[serde(default)]
    pub try_look_used: bool,
    #[serde(default)]
    pub fallback_reason: String,
    #[serde(default)]
    pub expires_at_sec: i64,
}

/// One rich-text segment: plain text or an inline emote image.
/// Spliced collectible emotes (前部/中部/后部) arrive as consecutive
/// emoji segments with no separator; the UI must render them gapless.
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct RichSegment {
    /// "text" | "emoji" | "topic" | "web" | "at" | "goods"
    pub kind: String,
    pub text: String,
    #[serde(default)]
    pub url: String,
    /// Emote display size class from the API (1=small, 2=large).
    #[serde(default)]
    pub size: i32,
    /// Target id for at/topic segments (rich node `rid`), 0 otherwise.
    #[serde(default)]
    pub rid: i64,
    /// Jump target for web/goods segments; empty = no link.
    #[serde(default)]
    pub jump_url: String,
    /// Display price for goods segments (API text, never invented).
    #[serde(default)]
    pub price: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct ReplyPicture {
    pub url: String,
    #[serde(default)]
    pub width: i32,
    #[serde(default)]
    pub height: i32,
    /// Kilobytes, as reported by the API.
    #[serde(default)]
    pub size_kb: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ReplyItem {
    pub rpid: i64,
    pub uname: String,
    pub avatar: String,
    pub message: String,
    #[serde(default)]
    pub segments: Vec<RichSegment>,
    #[serde(default)]
    pub pictures: Vec<ReplyPicture>,
    pub like: i64,
    pub ctime: i64,
    pub rcount: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ReplyPage {
    pub items: Vec<ReplyItem>,
    pub next_offset: String,
    pub is_end: bool,
    /// Server-reported total comment count (incl. sub-replies); 0 = unknown.
    #[serde(default)]
    pub total_count: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MessageItem {
    pub id: i64,
    pub kind: String,
    pub sender_mid: i64,
    pub sender_name: String,
    pub sender_avatar: String,
    pub content: String,
    pub target_title: String,
    pub bvid: String,
    pub dynamic_id: String,
    pub uri: String,
    pub time_sec: i64,
}

/// One private-message session row (official 消息 page conversation list).
/// Names/faces come from account_info (system), group fields (fans group)
/// or the batch user-cards API (normal users). VIP is never carried here:
/// pink names / 大 badge are not rendered.
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct MessageSession {
    pub talker_id: i64,
    pub session_type: i64,
    pub name: String,
    pub face: String,
    pub summary: String,
    pub time_sec: i64,
    pub unread_count: i64,
    pub is_dnd: bool,
    pub is_follow: bool,
    pub system_msg_type: i64,
    pub official_type: i64,
    pub live_status: i64,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct HistoryPage {
    pub items: Vec<VideoCard>,
    pub next_max: i64,
    pub next_view_at: i64,
    pub has_more: bool,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct MessageFeedPage {
    pub items: Vec<MessageItem>,
    pub cursor_id: i64,
    pub cursor_time: i64,
    pub next_page: i32,
    pub is_end: bool,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct MessageSessionPage {
    pub items: Vec<MessageSession>,
    pub next_end_ts: i64,
    pub has_more: bool,
}

/// One private-message bubble (svr_sync fetch_session_msgs).
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct PrivateMessage {
    pub seqno: i64,
    pub sender_uid: i64,
    pub sender_name: String,
    pub sender_face: String,
    pub msg_type: i64,
    pub text: String,
    pub image_url: String,
    pub bvid: String,
    pub uri: String,
    pub timestamp: i64,
    pub is_self: bool,
    pub recalled: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FavFolder {
    pub id: i64,
    pub fid: i64,
    pub mid: i64,
    pub title: String,
    pub media_count: i64,
}

/// One entry of the followed-users dynamic feed (图文/视频/转发/专栏/直播推荐...).
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct DynamicItem {
    pub id_str: String,
    /// Lower-cased dynamic kind: av | draw | word | forward | article | live_rcmd | ...
    pub kind: String,
    pub author_name: String,
    pub author_mid: i64,
    pub author_face: String,
    pub pub_ts: i64,
    pub pub_time: String,
    /// Post body text (module_dynamic.desc), may be empty for pure video posts.
    pub text: String,
    /// Rich body segments with inline emote images resolved.
    #[serde(default)]
    pub segments: Vec<RichSegment>,
    /// Comment thread target (oid/type) for the detail page.
    #[serde(default)]
    pub comment_oid: i64,
    #[serde(default)]
    pub comment_type: i32,
    /// Article / live / common-card title when present.
    pub title: String,
    pub images: Vec<String>,
    /// Same images with dimensions (long-image cropping / aspect layout).
    #[serde(default)]
    pub image_metas: Vec<DynamicImage>,
    /// text_only | text_image | image_only | article | video | live | forward
    #[serde(default)]
    pub body_kind: String,
    pub video: Option<VideoCard>,
    pub live_room_id: i64,
    /// Live status for live dynamics: 1=live, 0=ended, -1=unknown (kept).
    #[serde(default = "default_live_status")]
    pub live_status: i32,
    /// Manuscript labels mirrored from the embedded archive (see VideoCard).
    #[serde(default)]
    pub labels: Vec<String>,
    pub forward: Option<Box<DynamicItem>>,
    pub forward_count: i64,
    pub comment_count: i64,
    pub like_count: i64,
    /// 专栏 (article) distinction: never render as 图文.
    #[serde(default)]
    pub is_article: bool,
    #[serde(default)]
    pub article_id: i64,
    #[serde(default)]
    pub article_summary: String,
    #[serde(default)]
    pub article_cover: String,
    #[serde(default)]
    pub article_view: i64,
    /// Official action line text (module_author.pub_action, e.g. 投稿了视频);
    /// generated from kind/labels when the API omits it. Empty = hide.
    #[serde(default)]
    pub action_text: String,
    /// Avatar frame image (author.pendant.image_enhance/image); empty = none.
    #[serde(default)]
    pub author_pendant: String,
    /// Official verify type: -1 none, 0 personal, 1 institution.
    #[serde(default = "default_official_type")]
    pub author_official_type: i32,
    #[serde(default)]
    pub author_official_desc: String,
    /// VIP （大会员） type: 0 none, 1 monthly, 2 annual; status 1 = active.
    #[serde(default)]
    pub author_vip_type: i32,
    #[serde(default)]
    pub author_vip_status: i32,
    /// API nickname colour (vip.nickname_color, e.g. #FB7299); empty = default.
    #[serde(default)]
    pub author_name_color: String,
    /// VIP avatar subscript image (vip.avatar_subscript_url); empty = none.
    #[serde(default)]
    pub author_vip_subscript_url: String,
    /// Decoration card image right of the author row
    /// (author.decorate.card_url / author.decoration_card / decorate_card);
    /// empty = no decoration, UI reserves no space.
    #[serde(default)]
    pub decoration_url: String,
    /// Live viewers （人看过） from live_play_info; 0 = unknown, hide.
    #[serde(default)]
    pub live_online: i64,
    /// Goods （商品/Toy) attachment detected in Rust; UI degrades it to
    /// plain text only (no shopping card, no purchase entry).
    #[serde(default)]
    pub goods_title: String,
    #[serde(default)]
    pub goods_cover: String,
    #[serde(default)]
    pub goods_price: String,
    #[serde(default)]
    pub goods_jump_url: String,
    /// Paid / charge-exclusive dynamic (own or forwarded original).
    /// Hidden by default; see VideoCard::is_paid.
    #[serde(default)]
    pub is_paid: bool,
    /// Explicit ad/promotion dynamic (is_ad / ad payload / 广告 badge).
    /// Always hidden in feeds; counted with filtered commerce.
    #[serde(default)]
    pub is_ad: bool,
}

fn default_official_type() -> i32 { -1 }

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct ArticleNode {
    /// paragraph | heading | image | quote
    pub kind: String,
    #[serde(default)]
    pub text: String,
    #[serde(default)]
    pub url: String,
    /// Heading level 1..3, 0 otherwise.
    #[serde(default)]
    pub level: i32,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct ArticleDetail {
    pub id: i64,
    pub title: String,
    pub summary: String,
    pub cover: String,
    pub author_name: String,
    pub author_mid: i64,
    pub author_face: String,
    pub view: i64,
    pub reply: i64,
    pub like: i64,
    /// Parsed body nodes; empty = body unavailable (UI degrades honestly).
    #[serde(default)]
    pub nodes: Vec<ArticleNode>,
}

fn default_live_status() -> i32 { -1 }

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct DynamicImage {
    pub url: String,
    #[serde(default)]
    pub width: i32,
    #[serde(default)]
    pub height: i32,
}

/// One entry of the dynamic page top strip （最常访问/最新未读 UP 主）.
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct DynamicUp {
    pub mid: i64,
    pub name: String,
    pub face: String,
    #[serde(default)]
    pub has_update: bool,
    /// 1=live, 0=not live, -1=unknown.
    #[serde(default = "default_live_status")]
    pub live_status: i32,
    #[serde(default)]
    pub live_room_id: i64,
    /// Avatar frame / verify / VIP, only when up_list carries them.
    #[serde(default)]
    pub pendant: String,
    #[serde(default = "default_official_type")]
    pub official_type: i32,
    #[serde(default)]
    pub vip_type: i32,
    #[serde(default)]
    pub vip_status: i32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DynamicFeedPage {
    /// Video-only projection kept for the TV grid (type=video feed).
    pub items: Vec<VideoCard>,
    /// Full mixed dynamic entries for Phone/Tablet (type=all feed).
    pub dynamics: Vec<DynamicItem>,
    /// Top-strip UPs from data.up_list; empty when the API omits it.
    #[serde(default)]
    pub up_list: Vec<DynamicUp>,
    /// Followed UPs currently live (up_list live count / API live_count);
    /// 0 = hide the "X人直播中" entry.
    #[serde(default)]
    pub live_up_count: i64,
    pub offset: String,
    pub has_more: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LiveRoomCard {
    pub room_id: i64,
    pub uid: i64,
    pub title: String,
    pub uname: String,
    pub face: String,
    pub cover: String,
    pub area_name: String,
    pub online: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LiveStreamInfo {
    pub room_id: i64,
    pub play_url: String,
    pub backup_urls: Vec<String>,
    pub is_hls: bool,
    pub is_portrait: bool,
    pub qn: i32,
    pub accept_qn: Vec<i32>,
    pub referer: String,
    pub user_agent: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LiveRoomInfo {
    pub room_id: i64,
    pub uid: i64,
    pub title: String,
    pub area_name: String,
    pub online: i64,
    pub live_status: i32,
    pub uname: String,
    pub face: String,
    pub fans: i64,
    /// Anchor like count when the API reports it; 0 = hide.
    #[serde(default)]
    pub like_count: i64,
    #[serde(default)]
    pub is_following: bool,
    /// Room cover (room_info cover/user_cover/keyframe); empty = none.
    #[serde(default)]
    pub cover: String,
    #[serde(default)]
    pub parent_area_name: String,
    /// Voice/chat hall （语音厅/交友）: no real video frame, seats + cover UI.
    #[serde(default)]
    pub is_voice: bool,
    /// Mic seats when the payload carries them; empty = unknown (UI pads).
    #[serde(default)]
    pub seats: Vec<LiveSeat>,
    /// Explicit co-stream room-field flag; aspect is the fallback.
    #[serde(default)]
    pub is_co_stream: bool,
    /// Co-stream other participants when reported; empty = unknown.
    #[serde(default)]
    pub participants: Vec<LiveSeat>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct LiveSeat {
    pub uid: i64,
    pub uname: String,
    pub face: String,
    /// 心动值 when reported; 0 = hide (never fabricated).
    #[serde(default)]
    pub heart: i64,
    #[serde(default)]
    pub is_admin: bool,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct RelationInfo {
    pub fid: i64,
    /// 0 none, 1 followed-by, 2 following, 6 mutual.
    pub attribute: i32,
    pub following: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct LiveDanmakuMsg {
    pub uid: i64,
    pub uname: String,
    pub text: String,
    pub timeline: String,
    pub medal_name: String,
    pub medal_level: i32,
    /// danmu | enter | follow | share
    #[serde(default)]
    pub kind: String,
    /// User level (UL) from info[4][0]; 0 = hide badge.
    #[serde(default)]
    pub user_level: i32,
    /// Room admin （房管） from info[2][2].
    #[serde(default)]
    pub is_admin: bool,
    /// Fan medal colour (info[3][4] int); 0 = default.
    #[serde(default)]
    pub medal_color: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LiveDanmuInfo {
    pub room_id: i64,
    pub host: String,
    pub port: i32,
    pub wss_port: i32,
    pub ws_port: i32,
    pub token: String,
    pub uid: i64,
    pub buvid3: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SponsorSegment {
    pub category: String,
    pub start_sec: f64,
    pub end_sec: f64,
    pub uuid: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct QrCodeInfo {
    pub url: String,
    pub qrcode_key: String,
    #[serde(default)]
    pub auth_code: String,
    #[serde(default)]
    pub flavor: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct QrPollResult {
    pub code: i64,
    pub message: String,
    pub logged_in: bool,
    pub session: Option<AccountSession>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct UserCardInfo {
    pub mid: i64,
    pub name: String,
    pub face: String,
    pub sign: String,
    pub level: i32,
    pub fans: i64,
    pub attention: i64,
    pub archive_count: i64,
    pub like_num: i64,
    pub following: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RelationUser {
    pub mid: i64,
    pub uname: String,
    pub face: String,
    pub sign: String,
    pub attribute: i32,
    /// official_verify.type (-1 none, 0 personal, 1 org); -1 when absent.
    pub official_type: i64,
    /// Follow time (sec) for follower lists; 0 when absent.
    #[serde(default)]
    pub mtime: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct HotSearchItem {
    pub keyword: String,
    pub show_name: String,
    pub icon: String,
    /// 热/梗 style tag when the API provides one; empty = hide.
    pub tag: String,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct UnreadCount {
    pub reply: i64,
    pub at: i64,
    pub like: i64,
    pub sys_msg: i64,
    /// Unread private messages (session_svr single_unread follow+unfollow).
    #[serde(default)]
    pub chat: i64,
    pub total: i64,
}

fn is_official_bilibili_endpoint(endpoint: &str) -> bool {
    endpoint.starts_with("https://api.bilibili.com/")
}

fn build_tv_signed_playurl_query(
    params: Vec<(String, String)>,
    appkey: &str,
    appsec: &str,
    area: Option<&str>,
) -> String {
    let mut signed = app_sign(params, appkey, appsec);
    if let Some(a) = area {
        let trimmed = a.trim();
        if !trimmed.is_empty() {
            signed.push(("area".into(), trimmed.into()));
        }
    }
    signed
        .iter()
        .map(|(k, v)| format!("{}={}", form_urlencode(k), form_urlencode(v)))
        .collect::<Vec<_>>()
        .join("&")
}

fn build_tv_playurl_headers(
    id: &ClientIdentity,
    endpoint: &str,
    session: &AccountSession,
    incognito: bool,
    area: Option<&str>,
) -> HeaderMap {
    let is_roaming = area.is_some() || !is_official_bilibili_endpoint(endpoint);
    if is_roaming {
        let mut h = id.headers("", None);
        h.remove("buvid");
        h
    } else {
        id.headers(&session.buvid, if incognito { None } else { Some(session) })
    }
}

pub struct BiliClient {
    http: reqwest::Client,
    session: Arc<RwLock<AccountSession>>,
    session_epoch: Arc<AtomicU64>,
    incognito: Arc<RwLock<bool>>,
    wbi_keys: Arc<RwLock<Option<WbiKeys>>>,
    roaming: Arc<RwLock<RoamingConfig>>,
    sponsor_block_api: Arc<RwLock<String>>,
}

impl BiliClient {
    pub fn new() -> Result<Self, NetError> {
        let http = reqwest::Client::builder()
            .connect_timeout(Duration::from_secs(10))
            .timeout(Duration::from_secs(20))
            .pool_max_idle_per_host(8)
            .pool_idle_timeout(Duration::from_secs(90))
            .tcp_keepalive(Duration::from_secs(45))
            .tcp_nodelay(true)
            .http2_keep_alive_interval(Some(Duration::from_secs(30)))
            .http2_keep_alive_while_idle(false)
            .gzip(true)
            .user_agent(DEFAULT_UA)
            .build()?;

        Ok(Self {
            http,
            session: Arc::new(RwLock::new(AccountSession::default())),
            session_epoch: Arc::new(AtomicU64::new(0)),
            incognito: Arc::new(RwLock::new(false)),
            wbi_keys: Arc::new(RwLock::new(None)),
            roaming: Arc::new(RwLock::new(RoamingConfig::default())),
            sponsor_block_api: Arc::new(RwLock::new(DEFAULT_SPONSOR_BLOCK_API.to_string())),
        })
    }

    pub async fn set_sponsor_block_api(&self, url: &str) {
        let trimmed = url.trim();
        let mut guard = self.sponsor_block_api.write().await;
        if trimmed.is_empty() {
            *guard = DEFAULT_SPONSOR_BLOCK_API.to_string();
        } else {
            *guard = trimmed.to_string();
        }
    }

    pub async fn set_roaming_config(&self, mut cfg: RoamingConfig) {
        cfg.sanitize();
        let sponsor_url = cfg.sponsor_server.clone();
        {
            let mut guard = self.roaming.write().await;
            *guard = cfg;
        }
        if !sponsor_url.is_empty() {
            self.set_sponsor_block_api(&sponsor_url).await;
        }
    }

    pub async fn resolve_effective_qn(
        &self,
        is_wifi: bool,
        is_fullscreen: bool,
        is_live: bool,
        is_mini: bool,
    ) -> i32 {
        let cfg = self.get_roaming_config().await;
        roaming::select_effective_qn(&cfg, is_wifi, is_fullscreen, is_live, is_mini)
    }

    /// Fetch overseas bangumi/movie/korea/thai sections anonymously via configured roaming servers.
    /// Never sends cookies, buvid, or access_key.
    pub async fn get_roaming_bangumi_sections(
        &self,
        area: &str,
        season_type: i32,
        page: i32,
    ) -> Result<Vec<BangumiSection>, NetError> {
        let area_norm = match area.trim().to_ascii_lowercase().as_str() {
            "hk" | "tw" | "th" | "cn" => area.trim().to_ascii_lowercase(),
            _ => "hk".to_string(),
        };
        let st = match season_type {
            1 | 2 | 3 | 4 | 5 | 7 => season_type,
            _ => 1,
        };
        let p = page.max(1);
        let cfg = self.get_roaming_config().await;
        let area_label = match area_norm.as_str() {
            "hk" => "香港",
            "tw" => "台湾",
            "th" => "泰区",
            _ => "大陆",
        };
        let mut servers = parse_roaming_server_list(cfg.servers_for_area(&area_norm));
        if servers.is_empty() && area_norm == "hk" {
            servers = parse_roaming_server_list(&cfg.tw_server);
        }
        // Try configured roaming servers anonymously first
        for srv in servers {
            let base = roaming_base_url(&srv);
            let mut sections = Vec::new();
            for (order, title) in [(4, "高分推荐"), (2, "热播榜单"), (0, "最新更新")] {
                let url = format!(
                    "{}/pgc/season/index/result?st={}&order={}&season_version=-1&spoken_language_type=-1&area=-1&is_finish=-1&copyright=-1&season_status=-1&season_month=-1&year=-1&style_id=-1&sort=0&page={}&season_type={}&pagesize=12&type=1&area_limit=1&roaming_area={}",
                    base, st, order, p, st, form_urlencode(&area_norm)
                );
                if let Ok(resp) = self
                    .http
                    .get(&url)
                    .header(USER_AGENT, DEFAULT_UA)
                    .header(REFERER, DEFAULT_REFERER)
                    .timeout(ROAMING_REQUEST_TIMEOUT)
                    .send()
                    .await
                {
                    if let Ok(json) = resp.json::<Value>().await {
                        let items: Vec<BangumiItem> = json["data"]["list"]
                            .as_array()
                            .map(|a| a.iter().filter_map(parse_bangumi_item).take(12).collect())
                            .unwrap_or_default();
                        if !items.is_empty() {
                            sections.push(BangumiSection {
                                title: format!("{} · {}", area_label, title),
                                items,
                            });
                        }
                    }
                }
            }
            if !sections.is_empty() {
                return Ok(sections);
            }
        }
        // Fallback to official PGC index filtered by region (anonymous)
        let official_area_id = match area_norm.as_str() {
            "hk" | "tw" => "2", // 港澳台/海外常用区筛选
            "th" => "3",
            _ => "1",
        };
        let mut sections = Vec::new();
        for (order, title) in [(4, "高分精选"), (2, "热播推荐"), (0, "近期上线")] {
            let url = format!(
                "https://api.bilibili.com/pgc/season/index/result?st={}&order={}&season_version=-1&spoken_language_type=-1&area={}&is_finish=-1&copyright=-1&season_status=-1&season_month=-1&year=-1&style_id=-1&sort=0&page={}&season_type={}&pagesize=12&type=1",
                st, order, official_area_id, p, st
            );
            if let Some(json) = self.pgc_json(&url).await {
                let items: Vec<BangumiItem> = json["data"]["list"]
                    .as_array()
                    .map(|a| a.iter().filter_map(parse_bangumi_item).take(12).collect())
                    .unwrap_or_default();
                if !items.is_empty() {
                    sections.push(BangumiSection {
                        title: format!("{} · {}", area_label, title),
                        items,
                    });
                }
            }
        }
        if !sections.is_empty() {
            return Ok(sections);
        }
        self.get_bangumi_sections(st, p).await
    }

    /// Concurrently probe all configured CN/HK/TW/TH roaming servers anonymously (no cookie, no access_key).
    pub async fn test_roaming_servers(&self) -> Vec<ServerTestResult> {
        let cfg = self.get_roaming_config().await;
        let mut targets: Vec<(String, String)> = Vec::new();
        for (area, raw) in cfg.normalized_area_order() {
            for srv in parse_roaming_server_list(raw) {
                targets.push((area.to_string(), srv));
            }
        }
        let mut set = tokio::task::JoinSet::new();
        for (area, srv) in targets {
            let http = self.http.clone();
            set.spawn(async move {
                let base = roaming_base_url(&srv);
                let url = format!("{}/pgc/player/web/playurl?ep_id=0&area={}", base, form_urlencode(&area));
                let start = std::time::Instant::now();
                let res = http
                    .get(&url)
                    .header(USER_AGENT, DEFAULT_UA)
                    .header(REFERER, DEFAULT_REFERER)
                    .timeout(ROAMING_REQUEST_TIMEOUT)
                    .send()
                    .await;
                let latency_ms = start.elapsed().as_millis() as u64;
                match res {
                    Ok(resp) => {
                        let code = resp.status().as_u16();
                        let ok = code < 500;
                        ServerTestResult {
                            area,
                            server: srv,
                            ok,
                            status_code: code,
                            latency_ms,
                            error: if ok { String::new() } else { format!("HTTP {}", code) },
                        }
                    }
                    Err(e) => ServerTestResult {
                        area,
                        server: srv,
                        ok: false,
                        status_code: 0,
                        latency_ms,
                        error: e.to_string(),
                    },
                }
            });
        }
        let mut results = Vec::new();
        while let Some(joined) = set.join_next().await {
            if let Ok(r) = joined {
                results.push(r);
            }
        }
        results.sort_by(|a, b| match (a.ok, b.ok) {
            (true, false) => std::cmp::Ordering::Less,
            (false, true) => std::cmp::Ordering::Greater,
            _ => a.latency_ms.cmp(&b.latency_ms),
        });
        results
    }

    /// Concurrently probe preset UPOS CDN nodes anonymously (no cookie, no access_key).
    pub async fn test_upos_servers(&self) -> Vec<UposTestResult> {
        let mut set = tokio::task::JoinSet::new();
        for preset in roaming::upos_presets() {
            let http = self.http.clone();
            let id = preset.id.to_string();
            let label = preset.label.to_string();
            let host = preset.host.to_string();
            set.spawn(async move {
                let url = format!("https://{}/", host);
                let start = std::time::Instant::now();
                let res = http
                    .head(&url)
                    .header(USER_AGENT, DEFAULT_UA)
                    .timeout(roaming::UPOS_TEST_TIMEOUT)
                    .send()
                    .await;
                let latency_ms = start.elapsed().as_millis() as u64;
                match res {
                    Ok(resp) => {
                        let code = resp.status().as_u16();
                        let ok = code < 500;
                        UposTestResult {
                            id,
                            label,
                            host,
                            ok,
                            status_code: code,
                            latency_ms,
                            error: if ok { String::new() } else { format!("HTTP {}", code) },
                        }
                    }
                    Err(e) => UposTestResult {
                        id,
                        label,
                        host,
                        ok: false,
                        status_code: 0,
                        latency_ms,
                        error: e.to_string(),
                    },
                }
            });
        }
        let mut results = Vec::new();
        while let Some(joined) = set.join_next().await {
            if let Ok(r) = joined {
                results.push(r);
            }
        }
        results.sort_by(|a, b| match (a.ok, b.ok) {
            (true, false) => std::cmp::Ordering::Less,
            (false, true) => std::cmp::Ordering::Greater,
            _ => a.latency_ms.cmp(&b.latency_ms),
        });
        results
    }

    /// Download video stream to a local file honoring allow_download, fix_download, and custom_download_thread.
    pub async fn download_video_to_file(
        &self,
        bvid: &str,
        cid: i64,
        ep_id: i64,
        dest_path: &str,
        qn: i32,
    ) -> Result<DownloadResult, NetError> {
        let cfg = self.get_roaming_config().await;
        if ep_id > 0 && !(cfg.enabled && cfg.allow_download) {
            return Err(NetError::Invalid("当前未开启「允许下载版权番剧」，请在漫游设置中启用".into()));
        }
        let target = dest_path.trim();
        if target.is_empty() {
            return Err(NetError::Invalid("下载目标路径为空".into()));
        }
        let stream = if ep_id > 0 || (cfg.enabled && cfg.fix_download) {
            self.get_pgc_play_url(bvid, cid, ep_id, 0, qn).await?
        } else {
            self.get_play_url(bvid, cid, qn).await?
        };
        let (url, referer, ua) = if !stream.durl_fallback.is_empty() {
            (stream.durl_fallback.clone(), stream.referer.clone(), stream.user_agent.clone())
        } else if let Some(v) = stream.dash_videos.first() {
            (v.base_url.clone(), stream.referer.clone(), stream.user_agent.clone())
        } else {
            return Err(NetError::Invalid("未找到可下载的视频流地址".into()));
        };
        let threads = if cfg.enabled {
            roaming::clamp_download_threads(cfg.custom_download_thread)
        } else {
            1
        };

        // Ensure parent dir exists
        let dest = std::path::PathBuf::from(target);
        if let Some(parent) = dest.parent() {
            if !parent.as_os_str().is_empty() {
                std::fs::create_dir_all(parent)
                    .map_err(|e| NetError::Invalid(format!("无法创建下载目录: {}", e)))?;
            }
        }
        let tmp_path = dest.with_extension("part");

        // Probe server range capability & content length
        let probe = self
            .http
            .head(&url)
            .header(REFERER, &referer)
            .header(USER_AGENT, &ua)
            .send()
            .await;
        let (total_len, accept_ranges) = match probe {
            Ok(resp) if resp.status().is_success() => {
                let len = resp
                    .headers()
                    .get(reqwest::header::CONTENT_LENGTH)
                    .and_then(|v| v.to_str().ok())
                    .and_then(|s| s.parse::<u64>().ok())
                    .unwrap_or(0);
                let ranges = resp
                    .headers()
                    .get(reqwest::header::ACCEPT_RANGES)
                    .and_then(|v| v.to_str().ok())
                    .map(|s| s.to_ascii_lowercase().contains("bytes"))
                    .unwrap_or(false);
                (len, ranges)
            }
            _ => (0, false),
        };

        let (bytes_written, threads_used) = if threads > 1 && accept_ranges && total_len > 262_144 {
            let chunk_size = (total_len + threads as u64 - 1) / threads as u64;
            let mut set = tokio::task::JoinSet::new();
            for i in 0..threads {
                let start = i as u64 * chunk_size;
                if start >= total_len {
                    break;
                }
                let end = ((start + chunk_size).min(total_len)) - 1;
                let http = self.http.clone();
                let u = url.clone();
                let rf = referer.clone();
                let uagent = ua.clone();
                set.spawn(async move {
                    let resp = http
                        .get(&u)
                        .header(REFERER, rf)
                        .header(USER_AGENT, uagent)
                        .header(reqwest::header::RANGE, format!("bytes={}-{}", start, end))
                        .send()
                        .await?;
                    if !resp.status().is_success() {
                        return Err(NetError::Invalid(format!("分片下载失败 HTTP {}", resp.status())));
                    }
                    let data = resp.bytes().await?;
                    Ok::<(usize, Vec<u8>), NetError>((i, data.to_vec()))
                });
            }
            let mut chunks: Vec<(usize, Vec<u8>)> = Vec::new();
            while let Some(res) = set.join_next().await {
                match res {
                    Ok(Ok(pair)) => chunks.push(pair),
                    Ok(Err(e)) => return Err(e),
                    Err(e) => return Err(NetError::Invalid(format!("分片任务异常: {}", e))),
                }
            }
            chunks.sort_by_key(|(idx, _)| *idx);
            let actual_threads = chunks.len();
            let mut total = 0u64;
            let mut file = std::fs::File::create(&tmp_path)
                .map_err(|e| NetError::Invalid(format!("创建临时文件失败: {}", e)))?;
            use std::io::Write;
            for (_, buf) in chunks {
                file.write_all(&buf)
                    .map_err(|e| NetError::Invalid(format!("写入文件失败: {}", e)))?;
                total += buf.len() as u64;
            }
            (total, actual_threads.max(1))
        } else {
            let resp = self
                .http
                .get(&url)
                .header(REFERER, &referer)
                .header(USER_AGENT, &ua)
                .send()
                .await?;
            if !resp.status().is_success() {
                return Err(NetError::Invalid(format!("下载失败 HTTP {}", resp.status())));
            }
            let data = resp.bytes().await?;
            std::fs::write(&tmp_path, &data)
                .map_err(|e| NetError::Invalid(format!("保存文件失败: {}", e)))?;
            (data.len() as u64, 1)
        };

        std::fs::rename(&tmp_path, &dest)
            .map_err(|e| NetError::Invalid(format!("提交下载文件失败: {}", e)))?;
        Ok(DownloadResult {
            path: target.to_string(),
            bytes: bytes_written,
            threads_used,
            quality: stream.quality,
        })
    }

    pub async fn get_roaming_config(&self) -> RoamingConfig {
        self.roaming.read().await.clone()
    }

    pub async fn set_session(&self, session: AccountSession) {
        let mut guard = self.session.write().await;
        *guard = session;
        self.session_epoch.fetch_add(1, Ordering::SeqCst);
    }

    pub async fn get_session(&self) -> AccountSession {
        self.session.read().await.clone()
    }

    pub async fn set_incognito(&self, enabled: bool) {
        let mut guard = self.incognito.write().await;
        *guard = enabled;
    }

    pub async fn is_incognito(&self) -> bool {
        *self.incognito.read().await
    }

    async fn ensure_buvid3(&self) {
        {
            let session = self.session.read().await;
            if !session.buvid3.is_empty() {
                return;
            }
        }
        if let Ok(resp) = self
            .http
            .get("https://api.bilibili.com/x/frontend/finger/spi")
            .header(USER_AGENT, DEFAULT_UA)
            .header(REFERER, DEFAULT_REFERER)
            .send()
            .await
        {
            if let Ok(json) = resp.json::<Value>().await {
                if let Some(b3) = json["data"]["b_3"].as_str() {
                    if !b3.is_empty() {
                        let mut session = self.session.write().await;
                        if session.buvid3.is_empty() {
                            session.buvid3 = b3.to_string();
                        }
                    }
                }
            }
        }
    }

    async fn build_headers(&self) -> HeaderMap {
        self.build_headers_internal(false).await
    }

    /// Always attaches the logged-in SESSDATA even in incognito mode (used for read-only
    /// personal library: History, Watch Later, Favorites, Dynamics, and entitled PlayURL streams).
    async fn build_authed_headers(&self) -> HeaderMap {
        self.build_headers_internal(true).await
    }

    async fn build_headers_internal(&self, force_session: bool) -> HeaderMap {
        self.ensure_buvid3().await;
        let mut headers = HeaderMap::new();
        headers.insert(USER_AGENT, HeaderValue::from_static(DEFAULT_UA));
        headers.insert(REFERER, HeaderValue::from_static(DEFAULT_REFERER));
        let session = self.session.read().await;
        let incognito = if force_session { false } else { *self.incognito.read().await };
        let cookie = session.cookie_header(incognito);
        if !cookie.is_empty() {
            if let Ok(val) = HeaderValue::from_str(&cookie) {
                headers.insert(COOKIE, val);
            }
        }
        headers
    }

    async fn ensure_wbi_keys(&self) -> Result<(String, String), NetError> {
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_secs();

        {
            let guard = self.wbi_keys.read().await;
            if let Some(keys) = guard.as_ref() {
                if now.saturating_sub(keys.fetched_at) < 3600 {
                    return Ok((keys.img_key.clone(), keys.sub_key.clone()));
                }
            }
        }

        let headers = self.build_headers().await;
        let resp: Value = self
            .http
            .get("https://api.bilibili.com/x/web-interface/nav")
            .headers(headers)
            .send()
            .await?
            .json()
            .await?;

        let img_url = resp["data"]["wbi_img"]["img_url"]
            .as_str()
            .ok_or_else(|| NetError::Invalid("missing wbi img_url".into()))?;
        let sub_url = resp["data"]["wbi_img"]["sub_url"]
            .as_str()
            .ok_or_else(|| NetError::Invalid("missing wbi sub_url".into()))?;

        let img_key = wbi::extract_key_from_url(img_url);
        let sub_key = wbi::extract_key_from_url(sub_url);

        {
            let mut guard = self.wbi_keys.write().await;
            *guard = Some(WbiKeys {
                img_key: img_key.clone(),
                sub_key: sub_key.clone(),
                fetched_at: now,
            });
        }

        Ok((img_key, sub_key))
    }

    async fn get_wbi_json(
        &self,
        base_url: &str,
        params: BTreeMap<String, String>,
    ) -> Result<Value, NetError> {
        self.get_wbi_json_internal(base_url, params, DEFAULT_REFERER, false)
            .await
    }

    async fn get_wbi_json_authed(
        &self,
        base_url: &str,
        params: BTreeMap<String, String>,
    ) -> Result<Value, NetError> {
        self.get_wbi_json_internal(base_url, params, DEFAULT_REFERER, true)
            .await
    }

    async fn get_wbi_json_with_referer(
        &self,
        base_url: &str,
        params: BTreeMap<String, String>,
        referer: &str,
    ) -> Result<Value, NetError> {
        self.get_wbi_json_internal(base_url, params, referer, false)
            .await
    }

    async fn get_wbi_json_internal(
        &self,
        base_url: &str,
        params: BTreeMap<String, String>,
        referer: &str,
        force_session: bool,
    ) -> Result<Value, NetError> {
        let (img_key, sub_key) = self.ensure_wbi_keys().await?;
        let query = wbi::sign_params(params, &img_key, &sub_key);
        let url = format!("{}?{}", base_url, query);
        let headers = self.build_headers_internal(force_session).await;
        let json: Value = self
            .http
            .get(&url)
            .headers(headers)
            .header(REFERER, referer)
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;
        Ok(json)
    }

    /// Plain (non-WBI) GET request with the same official credential semantics as
    /// `get_wbi_json_authed`. Only used against official `api.bilibili.com` endpoints.
    async fn get_plain_json_authed(
        &self,
        base_url: &str,
        params: BTreeMap<String, String>,
    ) -> Result<Value, NetError> {
        let headers = self.build_headers_internal(true).await;
        let json: Value = self
            .http
            .get(base_url)
            .headers(headers)
            .header(REFERER, DEFAULT_REFERER)
            .query(&params)
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;
        Ok(json)
    }

    /// Fetch home recommendation feed with dynamic session salt so every refresh yields fresh items.
    pub async fn get_home_feed(&self, fresh_idx: i32, page_size: i32) -> Result<Vec<VideoCard>, NetError> {
        let now_sec = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap_or_default()
            .as_secs();
        let idx = fresh_idx.max(1);
        // Cursor must advance monotonically page to page. A time salt
        // here made fresh_idx jump/wrap, re-serving pages the UI then
        // deduped to zero, which read as "waterfall stopped".
        let dynamic_idx = idx;
        let mut params = BTreeMap::new();
        params.insert("y_num".into(), "5".into());
        params.insert("fresh_type".into(), if idx > 1 { "4" } else { "3" }.into());
        params.insert("feed_version".into(), "V8".into());
        params.insert("fresh_idx_1h".into(), dynamic_idx.to_string());
        params.insert("fetch_row".into(), ((dynamic_idx - 1) * 4 + 1).to_string());
        params.insert("fresh_idx".into(), dynamic_idx.to_string());
        params.insert("brush".into(), dynamic_idx.to_string());
        params.insert("homepage_ver".into(), "1".into());
        params.insert("ps".into(), page_size.clamp(6, 30).to_string());
        params.insert("uniq_id".into(), format!("{}{}", now_sec, idx));

        match self
            .get_wbi_json(
                "https://api.bilibili.com/x/web-interface/wbi/index/top/feed/rcmd",
                params,
            )
            .await
        {
            Ok(json) => {
                let items = json["data"]["item"]
                    .as_array()
                    .map(|arr| arr.iter().filter_map(parse_rcmd_card).collect::<Vec<_>>())
                    .unwrap_or_default();
                if !items.is_empty() {
                    let roaming = self.get_roaming_config().await;
                    let filtered: Vec<VideoCard> = items
                        .into_iter()
                        .filter(|c| !roaming::should_filter_video_card(&c.title, &c.owner_name, false, &roaming))
                        .collect();
                    return Ok(filtered);
                }
                let fallback_pn = ((idx - 1) % 15) + 1;
                self.get_popular(fallback_pn, page_size).await
            }
            Err(_) => {
                let fallback_pn = ((idx - 1) % 15) + 1;
                self.get_popular(fallback_pn, page_size).await
            }
        }
    }

    /// Fetch Bilibili popular videos (works seamlessly in guest/incognito mode).
    pub async fn get_popular(&self, pn: i32, ps: i32) -> Result<Vec<VideoCard>, NetError> {
        let url = format!(
            "https://api.bilibili.com/x/web-interface/popular?pn={}&ps={}",
            pn.max(1),
            ps.clamp(6, 50)
        );
        let headers = self.build_headers().await;
        let json: Value = self.http.get(&url).headers(headers).send().await?.json().await?;
        check_api_code(&json)?;
        let roaming = self.get_roaming_config().await;
        let list = json["data"]["list"]
            .as_array()
            .map(|arr| {
                arr.iter()
                    .filter_map(parse_archive_card)
                    .filter(|c| !roaming::should_filter_video_card(&c.title, &c.owner_name, false, &roaming))
                    .collect()
            })
            .unwrap_or_default();
        Ok(list)
    }

    /// Fetch official Bilibili region feed by rid (e.g. 1=动画, 4=游戏, 36=知识, 188=科技, 3=音乐, 160=生活...).
    pub async fn get_region_feed(&self, rid: i32, pn: i32, ps: i32) -> Result<Vec<VideoCard>, NetError> {
        if rid <= 0 {
            return self.get_home_feed(pn, ps).await;
        }
        let url = format!(
            "https://api.bilibili.com/x/web-interface/newlist?rid={}&type=0&pn={}&ps={}",
            rid,
            pn.max(1),
            ps.clamp(6, 30)
        );
        let headers = self.build_headers().await;
        if let Ok(resp) = self.http.get(&url).headers(headers.clone()).send().await {
            if let Ok(json) = resp.json::<Value>().await {
                if check_api_code(&json).is_ok() {
                    let list: Vec<VideoCard> = json["data"]["archives"]
                        .as_array()
                        .map(|arr| arr.iter().filter_map(parse_archive_card).collect())
                        .unwrap_or_default();
                    if !list.is_empty() {
                        return Ok(list);
                    }
                }
            }
        }
        // Fallback to official region ranking endpoint
        let rank_url = format!(
            "https://api.bilibili.com/x/web-interface/ranking/region?rid={}&day=3&original=0",
            rid
        );
        let json: Value = self.http.get(&rank_url).headers(headers).send().await?.json().await?;
        check_api_code(&json)?;
        let list: Vec<VideoCard> = json["data"]
            .as_array()
            .map(|arr| arr.iter().filter_map(parse_archive_card).collect())
            .unwrap_or_default();
        let page_size = ps.clamp(6, 30) as usize;
        let start = (pn.max(1) as usize - 1).saturating_mul(page_size);
        Ok(list.into_iter().skip(start).take(page_size).collect())
    }


    async fn pgc_json(&self, url: &str) -> Option<Value> {
        let headers = self.build_headers().await;
        let json: Value = self.http.get(url).headers(headers).send().await.ok()?.json().await.ok()?;
        if json["code"].as_i64().unwrap_or(-1) != 0 { return None; }
        Some(json)
    }

    /// Official bangumi page sections from real PGC endpoints.
    /// season_type: 1=番剧 2=电影 3=纪录片 4=国创 5=电视剧 7=综艺. Sections degrade independently.
    pub async fn get_bangumi_sections(&self, season_type: i32, page: i32) -> Result<Vec<BangumiSection>, NetError> {
        let st = match season_type {
            1 | 2 | 3 | 4 | 5 | 7 => season_type,
            _ => 1,
        };
        let p = page.max(1);
        let mut sections = Vec::new();
        // 正在热播: PGC rank list (windowed by page on refresh)
        if let Some(json) = self.pgc_json(&format!(
            "https://api.bilibili.com/pgc/web/rank/list?season_type={}&day=3", st)).await {
            let all: Vec<BangumiItem> = json["result"]["list"].as_array()
                .map(|a| a.iter().filter_map(parse_bangumi_item).collect())
                .unwrap_or_default();
            let items = slice_bangumi_window(&all, p, 12);
            if !items.is_empty() { sections.push(BangumiSection { title: "正在热播".into(), items }); }
        }
        // Index sections: order 4=评分 3=追番 2=播放 0=更新 (real server-side pagination)
        for (order, title) in [(4, "大家都说好"), (3, "精选片单"), (2, "热播经典"), (0, "近期上线")] {
            let url = format!("https://api.bilibili.com/pgc/season/index/result?st={}&order={}&season_version=-1&spoken_language_type=-1&area=-1&is_finish=-1&copyright=-1&season_status=-1&season_month=-1&year=-1&style_id=-1&sort=0&page={}&season_type={}&pagesize=12&type=1", st, order, p, st);
            let mut items: Vec<BangumiItem> = match self.pgc_json(&url).await {
                Some(json) => json["data"]["list"].as_array()
                    .map(|a| a.iter().filter_map(parse_bangumi_item).take(12).collect())
                    .unwrap_or_default(),
                None => Vec::new(),
            };
            if items.is_empty() && p > 1 {
                let fallback_url = format!("https://api.bilibili.com/pgc/season/index/result?st={}&order={}&season_version=-1&spoken_language_type=-1&area=-1&is_finish=-1&copyright=-1&season_status=-1&season_month=-1&year=-1&style_id=-1&sort=0&page=1&season_type={}&pagesize=12&type=1", st, order, st);
                items = match self.pgc_json(&fallback_url).await {
                    Some(json) => json["data"]["list"].as_array()
                        .map(|a| a.iter().filter_map(parse_bangumi_item).take(12).collect())
                        .unwrap_or_default(),
                    None => Vec::new(),
                };
            }
            if !items.is_empty() { sections.push(BangumiSection { title: title.into(), items }); }
        }
        // 时间表: timeline latest updates (windowed by page on refresh)
        if let Some(json) = self.pgc_json(&format!(
            "https://api.bilibili.com/pgc/web/timeline/v2?season_type={}&day_before=6&day_after=6", st)).await {
            let all: Vec<BangumiItem> = json["result"]["latest"].as_array()
                .map(|a| a.iter().filter_map(parse_bangumi_item).collect())
                .unwrap_or_default();
            let items = slice_bangumi_window(&all, p, 12);
            if !items.is_empty() { sections.push(BangumiSection { title: "更新时间表".into(), items }); }
        }
        if sections.is_empty() {
            return Err(NetError::Api { code: -1, message: "番剧数据加载失败".into() });
        }
        Ok(sections)
    }

    /// Resolve a PGC episode to a playable bvid via season detail.
    pub async fn resolve_bangumi_ep(&self, ep_id: i64) -> Result<String, NetError> {
        let json = self.pgc_json(&format!(
            "https://api.bilibili.com/pgc/view/web/season?ep_id={}", ep_id)).await
            .ok_or_else(|| NetError::Api { code: -1, message: "剧集解析失败".into() })?;
        let eps = json["result"]["episodes"].as_array().cloned().unwrap_or_default();
        for ep in &eps {
            if value_i64(&ep["id"]) == ep_id || value_i64(&ep["ep_id"]) == ep_id {
                if let Some(bv) = ep["bvid"].as_str().filter(|s| !s.is_empty()) {
                    return Ok(bv.to_string());
                }
            }
        }
        eps.first().and_then(|ep| ep["bvid"].as_str()).map(|s| s.to_string())
            .ok_or_else(|| NetError::Api { code: -1, message: "剧集无可播分集".into() })
    }

    /// Season detail + full episode list (pgc/view/web/season).
    /// Rank/index items often carry only season_id (episode_id null),
    /// so detail must resolve by season_id, falling back to ep_id.
    pub async fn get_bangumi_detail(&self, season_id: i64, ep_id: i64)
        -> Result<BangumiDetail, NetError> {
        let query = if season_id > 0 {
            format!("season_id={}", season_id)
        } else {
            format!("ep_id={}", ep_id)
        };
        let json = self.pgc_json(&format!(
            "https://api.bilibili.com/pgc/view/web/season?{}", query)).await
            .ok_or_else(|| NetError::Api { code: -1, message: "番剧详情加载失败".into() })?;
        let r = &json["result"];
        let episodes = r["episodes"].as_array().map(|a| a.iter().filter_map(|ep| {
            let bvid = ep["bvid"].as_str().filter(|v| !v.is_empty())?.to_string();
            let badge_raw = ep["badge"].as_str().unwrap_or("");
            Some(BangumiEpisode {
                ep_id: value_i64(&ep["id"]),
                bvid,
                cid: value_i64(&ep["cid"]),
                title: ep["title"].as_str().unwrap_or("").to_string(),
                long_title: ep["long_title"].as_str().unwrap_or("").to_string(),
                badge: if badge_raw.contains("独家") { "独家".into() } else { String::new() },
            })
        }).collect()).unwrap_or_default();
        Ok(BangumiDetail {
            season_id: value_i64(&r["season_id"]),
            title: r["title"].as_str().unwrap_or("").to_string(),
            cover: normalize_url(r["cover"].as_str().unwrap_or("")),
            evaluate: r["evaluate"].as_str().unwrap_or("").to_string(),
            index_show: r["new_ep"]["index_show"].as_str().unwrap_or("").to_string(),
            episodes,
        })
    }

    /// Search videos using public WBI search API.
    /// Search suggestions; understands pinyin initials (JMQS -> 假面骑士…).
    pub async fn search_suggest(&self, term: &str) -> Result<Vec<String>, NetError> {
        let url = format!(
            "https://s.search.bilibili.com/main/suggest?term={}",
            urlencoding::encode(term.trim()));
        let headers = self.build_headers().await;
        let json: Value = self.http.get(&url).headers(headers).send().await?.json().await?;
        let mut out = Vec::new();
        if let Some(tags) = json["result"]["tag"].as_array() {
            for t in tags {
                if let Some(v) = t["value"].as_str().filter(|v| !v.is_empty()) {
                    if !out.contains(&v.to_string()) { out.push(v.to_string()); }
                }
            }
        }
        Ok(out)
    }

    pub async fn search_videos(&self, keyword: &str, page: i32) -> Result<Vec<VideoCard>, NetError> {
        self.search_videos_ordered(keyword, page, "totalrank").await
    }

    /// Search videos with sort order: totalrank | click | pubdate | dm | stow.
    pub async fn search_videos_ordered(
        &self,
        keyword: &str,
        page: i32,
        order: &str,
    ) -> Result<Vec<VideoCard>, NetError> {
        let mut params = BTreeMap::new();
        params.insert("search_type".into(), "video".into());
        params.insert("keyword".into(), keyword.trim().to_string());
        params.insert("page".into(), page.max(1).to_string());
        params.insert("page_size".into(), "20".into());
        let ord = match order.trim() {
            "click" | "pubdate" | "dm" | "stow" => order.trim(),
            _ => "totalrank",
        };
        if ord != "totalrank" {
            params.insert("order".into(), ord.to_string());
        }

        let json = self
            .get_wbi_json_with_referer(
                "https://api.bilibili.com/x/web-interface/wbi/search/type",
                params,
                "https://search.bilibili.com/all",
            )
            .await?;

        let roaming = self.get_roaming_config().await;
        let mut list: Vec<VideoCard> = json["data"]["result"]
            .as_array()
            .map(|arr| arr.iter().filter_map(parse_search_card).collect())
            .unwrap_or_default();
        if list.is_empty() {
            // Fallback to classic web search endpoint when WBI returns empty/voucher
            let mut fallback_url = format!(
                "https://api.bilibili.com/x/web-interface/search/type?search_type=video&keyword={}&page={}&page_size=20",
                urlencoding::encode(keyword.trim()),
                page.max(1)
            );
            if ord != "totalrank" {
                fallback_url.push_str("&order=");
                fallback_url.push_str(ord);
            }
            let headers = self.build_headers().await;
            if let Ok(resp) = self
                .http
                .get(&fallback_url)
                .headers(headers)
                .header(REFERER, "https://search.bilibili.com/all")
                .send()
                .await
            {
                if let Ok(fb_json) = resp.json::<Value>().await {
                    if check_api_code(&fb_json).is_ok() {
                        let fb_list: Vec<VideoCard> = fb_json["data"]["result"]
                            .as_array()
                            .map(|arr| arr.iter().filter_map(parse_search_card).collect())
                            .unwrap_or_default();
                        if !fb_list.is_empty() {
                            list = fb_list;
                        }
                    }
                }
            }
        }
        if roaming.enabled
            && page.max(1) == 1
            && (roaming.search_area_bangumi || roaming.search_area_movie)
        {
            let extra = self.search_roaming_media_anon(keyword.trim(), &roaming).await;
            if !extra.is_empty() {
                let mut seen: std::collections::HashSet<String> =
                    list.iter().map(|c| c.bvid.clone()).collect();
                let mut merged = Vec::with_capacity(extra.len() + list.len());
                for card in extra {
                    if seen.insert(card.bvid.clone()) {
                        merged.push(card);
                    }
                }
                merged.extend(list);
                list = merged;
            }
        }
        list.retain(|c| !roaming::should_filter_video_card(&c.title, &c.owner_name, false, &roaming));
        Ok(list)
    }

    async fn search_roaming_media_anon(&self, keyword: &str, cfg: &RoamingConfig) -> Vec<VideoCard> {
        if keyword.is_empty() {
            return Vec::new();
        }
        let mut search_types: Vec<&str> = Vec::new();
        if cfg.search_area_bangumi {
            search_types.push("media_bangumi");
        }
        if cfg.search_area_movie {
            search_types.push("media_ft");
        }
        if search_types.is_empty() {
            return Vec::new();
        }
        let mut out = Vec::new();
        let mut seen = std::collections::HashSet::new();
        for (area, raw_servers) in cfg.normalized_area_order() {
            if area == "cn" {
                continue;
            }
            for srv in parse_roaming_server_list(raw_servers) {
                let base = roaming_base_url(&srv);
                let mut got_any = false;
                for st in &search_types {
                    let url = format!(
                        "{}/x/web-interface/search/type?search_type={}&keyword={}&page=1&area={}",
                        base,
                        st,
                        urlencoding::encode(keyword),
                        form_urlencode(area)
                    );
                    let resp = self
                        .http
                        .get(&url)
                        .header(USER_AGENT, DEFAULT_UA)
                        .header(REFERER, DEFAULT_REFERER)
                        .timeout(ROAMING_REQUEST_TIMEOUT)
                        .send()
                        .await;
                    if let Ok(r) = resp {
                        if let Ok(json) = r.json::<Value>().await {
                            if let Some(arr) = json["data"]["result"].as_array() {
                                for item in arr.iter().take(6) {
                                    if let Some(card) = parse_roaming_media_search_card(item, area) {
                                        if seen.insert(card.bvid.clone()) {
                                            out.push(card);
                                            got_any = true;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if got_any {
                    return out;
                }
            }
        }
        out
    }

    /// Fetch official Bilibili hot search trending keywords.
    pub async fn get_hot_search(&self) -> Result<Vec<HotSearchItem>, NetError> {
        let roaming = self.get_roaming_config().await;
        if roaming.enabled && roaming.purify_search {
            return Ok(Vec::new());
        }
        let headers = self.build_headers().await;
        let url = "https://s.search.bilibili.com/main/hotword";
        if let Ok(resp) = self.http.get(url).headers(headers.clone()).send().await {
            if let Ok(json) = resp.json::<Value>().await {
                let items = parse_hot_search_items(&json);
                if !items.is_empty() {
                    return Ok(items);
                }
            }
        }
        let sq = self
            .get_wbi_json(
                "https://api.bilibili.com/x/web-interface/wbi/search/square",
                BTreeMap::from([("limit".into(), "15".into())]),
            )
            .await?;
        Ok(parse_hot_search_items(&sq))
    }

    /// Fetch related recommended videos for a video detail page (anonymous in incognito mode).
    pub async fn get_related_videos(&self, bvid: &str) -> Result<Vec<VideoCard>, NetError> {
        let url = format!(
            "https://api.bilibili.com/x/web-interface/archive/related?bvid={}",
            urlencoding::encode(bvid.trim())
        );
        let headers = self.build_headers().await;
        let json: Value = self.http.get(&url).headers(headers).send().await?.json().await?;
        check_api_code(&json)?;
        let list = json["data"]
            .as_array()
            .map(|arr| arr.iter().filter_map(parse_archive_card).collect())
            .unwrap_or_default();
        Ok(list)
    }

    /// Fetch video detail metadata and page list.
    pub async fn get_video_detail(&self, bvid: &str) -> Result<VideoDetail, NetError> {
        let url = format!(
            "https://api.bilibili.com/x/web-interface/view?bvid={}",
            urlencoding::encode(bvid.trim())
        );
        let headers = self.build_headers().await;
        let json: Value = self.http.get(&url).headers(headers).send().await?.json().await?;
        check_api_code(&json)?;
        let d = &json["data"];
        let pages: Vec<VideoPage> = d["pages"]
            .as_array()
            .map(|arr| {
                arr.iter()
                    .map(|p| {
                        let (width, height, rotate) = parse_dimension(p);
                        VideoPage {
                            cid: p["cid"].as_i64().unwrap_or(0),
                            page: p["page"].as_i64().unwrap_or(1) as i32,
                            part: p["part"].as_str().unwrap_or("").to_string(),
                            duration: p["duration"].as_i64().unwrap_or(0),
                            width,
                            height,
                            rotate,
                            is_portrait: is_portrait_dimension(width, height, rotate),
                        }
                    })
                    .collect()
            })
            .unwrap_or_default();
        // Top-level dimension wins; otherwise fall back to the first page so
        // portrait layout can be decided before playback starts.
        let (mut width, mut height, mut rotate) = parse_dimension(d);
        if width <= 0 || height <= 0 {
            if let Some(first) = pages.first() {
                width = first.width;
                height = first.height;
                rotate = first.rotate;
            }
        }

        Ok(VideoDetail {
            bvid: d["bvid"].as_str().unwrap_or(bvid).to_string(),
            aid: d["aid"].as_i64().unwrap_or(0),
            cid: d["cid"].as_i64().unwrap_or(0),
            title: d["title"].as_str().unwrap_or("").to_string(),
            desc: d["desc"].as_str().unwrap_or("").to_string(),
            pic: normalize_url(d["pic"].as_str().unwrap_or("")),
            owner_name: d["owner"]["name"].as_str().unwrap_or("").to_string(),
            owner_mid: d["owner"]["mid"].as_i64().unwrap_or(0),
            owner_face: normalize_url(d["owner"]["face"].as_str().unwrap_or("")),
            duration: d["duration"].as_i64().unwrap_or(0),
            view: d["stat"]["view"].as_i64().unwrap_or(0),
            danmaku: d["stat"]["danmaku"].as_i64().unwrap_or(0),
            reply: d["stat"]["reply"].as_i64().unwrap_or(0),
            favorite: d["stat"]["favorite"].as_i64().unwrap_or(0),
            coin: d["stat"]["coin"].as_i64().unwrap_or(0),
            like: d["stat"]["like"].as_i64().unwrap_or(0),
            pages,
            width,
            height,
            is_portrait: is_portrait_dimension(width, height, rotate),
        })
    }

    /// Fetch DASH/MP4 playback streams strictly according to current account entitlements.
    ///
    /// Portrait/vertical videos intermittently came back unparseable (empty
    /// DASH, no durl) on a single attempt, so retry with stepped-down quality
    /// and finally degrade to the progressive MP4 (fnval=1) durl instead of
    /// failing outright. Backup URLs on each track are preserved for the
    /// player's own failover.
    pub async fn get_play_url(&self, bvid: &str, cid: i64, qn: i32) -> Result<PlayStreamInfo, NetError> {
        let requested = qn.max(16);
        let roaming = self.get_roaming_config().await;
        let mut best: Option<PlayStreamInfo> = None;
        let mut last_err: Option<NetError> = None;

        let mut attempts: Vec<i32> = vec![requested];
        for fallback_qn in [64, 32, 16] {
            if fallback_qn < requested && !attempts.contains(&fallback_qn) {
                attempts.push(fallback_qn);
            }
        }
        let mut used_attempt_qn = requested;
        for attempt_qn in &attempts {
            match self.get_play_url_once(bvid, cid, *attempt_qn).await {
                Ok(info) if !info.dash_videos.is_empty() || !info.durl_fallback.is_empty() => {
                    used_attempt_qn = *attempt_qn;
                    best = Some(info);
                    break;
                }
                Ok(_) => {
                    last_err = Some(NetError::Invalid(format!(
                        "播放地址解析为空（qn={} 无可用视频流），正在降级重试",
                        attempt_qn
                    )));
                }
                Err(e) => last_err = Some(e),
            }
        }

        // BiliRoaming-style high-resolution upgrade: when Web API caps resolution below
        // requested (e.g. 1080P instead of 4K/HDR/1080P60/1080P), query official TV UGC
        // DASH playurl (avid+cid, android_tv_yst) and pick the higher real stream.
        let disable_try_watch = roaming.enabled && roaming.disable_try_watch_vip_quality;
        let need_upgrade = best
            .as_ref()
            .map(|b| max_dash_qn(b) < requested)
            .unwrap_or(true);
        let try_tv_ugc = need_upgrade
            && cid > 0
            && bv2av(bvid).is_some()
            && ((roaming.enabled && (roaming.prefer_tv_playurl || roaming.trial_vip_quality))
                || (!disable_try_watch
                    && best.as_ref().map(|b| max_dash_qn(b) < 80).unwrap_or(true)));
        if try_tv_ugc {
            if let Ok(mut tv_info) = self
                .fetch_tv_signed_playurl(
                    "https://api.bilibili.com/x/tv/ugc/playurl",
                    bvid,
                    cid,
                    0,
                    requested,
                    None,
                    !disable_try_watch,
                )
                .await
            {
                if !tv_info.dash_videos.is_empty() || !tv_info.durl_fallback.is_empty() {
                    tv_info.source_endpoint = "ugc_tv_ugc".to_string();
                    tv_info.requested_qn = requested;
                    tv_info.try_look_used = !disable_try_watch;
                    used_attempt_qn = requested;
                    best = Some(match best {
                        Some(cur) => pick_better_stream(cur, tv_info),
                        None => tv_info,
                    });
                }
            }
        }
        if let Some(mut info) = best {
            info.requested_qn = requested;
            info.quality = resolve_effective_stream_quality(requested, info.quality, &info.dash_videos);
            info.fallback_reason = compute_fallback_reason(
                requested,
                used_attempt_qn,
                &info.dash_videos,
                false,
            );
            roaming::apply_vod_stream_policy(&mut info, &roaming, false);
            return Ok(info);
        }

        // Last resort: progressive MP4 durl (also covers vertical videos whose
        // DASH manifest is missing but a durl exists).
        if let Ok(durl) = self.get_play_url_mp4(bvid, cid, requested).await {
            if !durl.is_empty() {
                let expires_at_sec = extract_stream_deadline_sec(&[], &durl);
                return Ok(PlayStreamInfo {
                    quality: requested.min(80),
                    accept_qualities: Vec::new(),
                    dash_videos: Vec::new(),
                    dash_audios: Vec::new(),
                    durl_fallback: durl,
                    referer: DEFAULT_REFERER.to_string(),
                    user_agent: DEFAULT_UA.to_string(),
                    width: 0,
                    height: 0,
                    is_portrait: false,
                    is_preview: false,
                    requested_qn: requested,
                    source_endpoint: "mp4_fallback".to_string(),
                    try_look_used: false,
                    fallback_reason: "mp4_fallback".to_string(),
                    expires_at_sec,
                });
            }
        }
        Err(last_err.unwrap_or_else(|| {
            NetError::Invalid("播放地址解析失败：多次重试与降级后仍无可用视频流".to_string())
        }))
    }

    /// BiliRoaming-compatible PGC (bangumi / movie / documentary) high-res PlayURL resolver.
    /// Stage 1: Official PGC Web PlayURL (fnval=4048, fourk=1, try_look=1).
    /// Stage 2: Custom roaming servers (CN/HK/TW/TH) & TV-signed PGC PlayURL if preview/locked/capped.
    /// Stage 3: Fallback to UGC get_play_url when bvid is known.
    pub async fn get_pgc_play_url(
        &self,
        bvid: &str,
        cid: i64,
        ep_id: i64,
        _season_id: i64,
        qn: i32,
    ) -> Result<PlayStreamInfo, NetError> {
        let requested = qn.max(16);
        let roaming = self.get_roaming_config().await;
        let mut best: Option<PlayStreamInfo> = None;
        let mut is_preview = false;
        let mut last_err: Option<NetError> = None;

        let try_look = if roaming.enabled && roaming.trial_vip_quality {
            1
        } else if roaming.enabled && roaming.disable_try_watch_vip_quality {
            0
        } else {
            1
        };

        // Stage 1: Official PGC Web PlayURL (v1 + v2 fallback/upgrade)
        if ep_id > 0 || cid > 0 {
            let mut qs = format!("qn={}&fnval=4048&fnver=0&fourk=1&try_look={}", requested, try_look);
            if ep_id > 0 {
                qs.push_str(&format!("&ep_id={}", ep_id));
            }
            if cid > 0 {
                qs.push_str(&format!("&cid={}", cid));
            }
            let v1_url = format!("https://api.bilibili.com/pgc/player/web/playurl?{}", qs);
            match self.pgc_json(&v1_url).await {
                Some(json) => {
                    let r = json.get("result").unwrap_or(&json);
                    let vi = r.get("video_info").unwrap_or(r);
                    let v1_preview = r["is_preview"].as_i64().unwrap_or(0) == 1
                        || vi["is_preview"].as_i64().unwrap_or(0) == 1;
                    let mut info = parse_play_stream_from_value(&json, requested);
                    info.source_endpoint = "pgc_v1".to_string();
                    info.try_look_used = try_look == 1;
                    if has_playable_stream(&info) {
                        is_preview = v1_preview;
                        best = Some(info);
                    }
                }
                None => {
                    last_err = Some(NetError::Api {
                        code: -10403,
                        message: "PGC 播放地址解析受限或为空".into(),
                    });
                }
            }

            // Stage 1B: Official PGC Web v2 PlayURL when v1 fails, is empty, previews, or caps qn.
            let need_v2 = best
                .as_ref()
                .map(|b| is_preview || max_dash_qn(b) < requested)
                .unwrap_or(true);
            if need_v2 {
                let v2_url = format!("https://api.bilibili.com/pgc/player/web/v2/playurl?{}", qs);
                if let Some(json) = self.pgc_json(&v2_url).await {
                    let r = json.get("result").unwrap_or(&json);
                    let vi = r.get("video_info").unwrap_or(r);
                    let v2_preview = r["is_preview"].as_i64().unwrap_or(0) == 1
                        || vi["is_preview"].as_i64().unwrap_or(0) == 1;
                    let mut info = parse_play_stream_from_value(&json, requested);
                    info.source_endpoint = "pgc_v2".to_string();
                    info.try_look_used = try_look == 1;
                    if has_playable_stream(&info) {
                        match best.take() {
                            None => {
                                is_preview = v2_preview;
                                best = Some(info);
                            }
                            Some(cur) => {
                                if is_preview && !v2_preview {
                                    is_preview = false;
                                    best = Some(info);
                                } else if !is_preview && v2_preview {
                                    best = Some(cur);
                                } else {
                                    best = Some(pick_better_stream(cur, info));
                                }
                            }
                        }
                    }
                }
            }
        }

        // Stage 1C: Official TV-signed PGC API (/pgc/player/api/playurl) before roaming proxies.
        // Live anonymous probes confirm TV identity yields 1080P (80) where Web v1/v2 cap at 480P (32).
        let disable_try_watch = roaming.enabled && roaming.disable_try_watch_vip_quality;
        let need_tv_stage1c = best
            .as_ref()
            .map(|b| is_preview || max_dash_qn(b) < requested)
            .unwrap_or(true);
        if need_tv_stage1c
            && (ep_id > 0 || cid > 0)
            && (!disable_try_watch || (roaming.enabled && roaming.prefer_tv_playurl))
        {
            if let Ok(mut tv_info) = self
                .fetch_tv_signed_playurl(
                    "https://api.bilibili.com/pgc/player/api/playurl",
                    bvid,
                    cid,
                    ep_id,
                    requested,
                    None,
                    try_look == 1,
                )
                .await
            {
                if has_playable_stream(&tv_info) {
                    let tv_preview = tv_info.is_preview;
                    tv_info.source_endpoint = "pgc_tv".to_string();
                    tv_info.try_look_used = try_look == 1;
                    best = Some(match best.take() {
                        None => {
                            is_preview = tv_preview;
                            tv_info
                        }
                        Some(cur) => {
                            if is_preview && !tv_preview {
                                is_preview = false;
                                tv_info
                            } else if !is_preview && tv_preview {
                                cur
                            } else {
                                pick_better_stream(cur, tv_info)
                            }
                        }
                    });
                }
            }
        }

        // Stage 2: BiliRoaming proxy servers (HK -> TW -> TH -> CN) + TV-signed PGC endpoint
        let need_roaming = best
            .as_ref()
            .map(|b| is_preview || max_dash_qn(b) < requested)
            .unwrap_or(true);
        if roaming.enabled && need_roaming {
            let has_access_key = {
                let incognito = *self.incognito.read().await;
                let session = self.session.read().await;
                select_tv_access_key(&session, incognito).is_some()
            };
            // Follow configured priority area order (default: hk -> tw -> th -> cn).
            let areas = roaming.normalized_area_order();
            'area_loop: for (area, raw_servers) in areas {
                for srv in parse_roaming_server_list(raw_servers) {
                    let base = roaming_base_url(&srv);

                    // Step A: Anonymous web endpoint first (no cookie, no access_key).
                    // Only send credentials when they can plausibly help: the server
                    // asked for login (-101), returned a preview, or anonymous quality
                    // is below requested. A region error (-10403) means this server's
                    // region cannot serve the content; credentials would not change
                    // that, so do not leak access_key to it.
                    let mut credential_may_help = false;
                    match self
                        .fetch_roaming_web_playurl_anon(&base, cid, ep_id, requested, area)
                        .await
                    {
                        Ok((mut info, anon_preview)) => {
                            info.source_endpoint = format!("pgc_roaming_{}", area);
                            info.try_look_used = true;
                            credential_may_help = true;
                            if !anon_preview {
                                best = Some(match best {
                                    Some(cur) if !is_preview => pick_better_stream(cur, info),
                                    _ => info,
                                });
                                is_preview = false;
                                if max_dash_qn(best.as_ref().unwrap()) >= requested || !has_access_key {
                                    break 'area_loop;
                                }
                            } else if best.is_none() {
                                best = Some(info);
                                is_preview = true;
                            }
                        }
                        Err(NetError::Api { code, .. }) if code == -101 => {
                            credential_may_help = true;
                        }
                        Err(_) => {}
                    }

                    // Step B: Credentialed API endpoint only when logged in and not incognito.
                    if has_access_key && credential_may_help {
                        let endpoint = format!("{}/pgc/player/api/playurl", base);
                        if let Ok(mut info) = self
                            .fetch_tv_signed_playurl(
                                &endpoint,
                                bvid,
                                cid,
                                ep_id,
                                requested,
                                Some(area),
                                try_look == 1,
                            )
                            .await
                        {
                            if !info.dash_videos.is_empty() || !info.durl_fallback.is_empty() {
                                info.source_endpoint = format!("pgc_roaming_{}", area);
                                info.try_look_used = try_look == 1;
                                best = Some(match best {
                                    Some(cur) if !is_preview => pick_better_stream(cur, info),
                                    _ => info,
                                });
                                is_preview = false;
                                if max_dash_qn(best.as_ref().unwrap()) >= requested {
                                    break 'area_loop;
                                }
                            }
                        }
                    }
                }
            }
        }

        if let Some(mut info) = best {
            info.requested_qn = requested;
            info.quality = resolve_effective_stream_quality(requested, info.quality, &info.dash_videos);
            info.fallback_reason = compute_fallback_reason(
                requested,
                requested,
                &info.dash_videos,
                false,
            );
            roaming::apply_vod_stream_policy(&mut info, &roaming, true);
            return Ok(info);
        }

        // Stage 3: Final fallback to UGC playurl
        if !bvid.trim().is_empty() && cid > 0 {
            return self.get_play_url(bvid, cid, requested).await;
        }
        Err(last_err.unwrap_or_else(|| {
            NetError::Invalid("番剧播放地址解析失败：无可用视频流".into())
        }))
    }

    async fn fetch_roaming_web_playurl_anon(
        &self,
        base_url: &str,
        cid: i64,
        ep_id: i64,
        qn: i32,
        area: &str,
    ) -> Result<(PlayStreamInfo, bool), NetError> {
        let mut qs = format!(
            "qn={}&fnval=4048&fnver=0&fourk=1&try_look=1&area={}",
            qn.max(16),
            form_urlencode(area)
        );
        if ep_id > 0 {
            qs.push_str(&format!("&ep_id={}", ep_id));
        }
        if cid > 0 {
            qs.push_str(&format!("&cid={}", cid));
        }
        let url = format!("{}/pgc/player/web/playurl?{}", base_url, qs);
        let json: Value = self
            .http
            .get(&url)
            .header(USER_AGENT, DEFAULT_UA)
            .header(REFERER, DEFAULT_REFERER)
            .timeout(ROAMING_REQUEST_TIMEOUT)
            .send()
            .await?
            .json()
            .await?;
        let Some(code) = json["code"].as_i64() else {
            let msg = json["message"]
                .as_str()
                .filter(|s| !s.is_empty())
                .unwrap_or("missing or invalid api code")
                .to_string();
            return Err(NetError::Api { code: -1, message: msg });
        };
        if code != 0 {
            let msg = json["message"]
                .as_str()
                .unwrap_or("roaming web playurl failed")
                .to_string();
            return Err(NetError::Api { code, message: msg });
        }
        let r = json.get("result").unwrap_or(&json);
        let vi = r.get("video_info").unwrap_or(r);
        let is_preview = r["is_preview"].as_i64().unwrap_or(0) == 1
            || vi["is_preview"].as_i64().unwrap_or(0) == 1;
        let info = parse_play_stream_from_value(&json, qn);
        if info.dash_videos.is_empty() && info.durl_fallback.is_empty() {
            return Err(NetError::Invalid("roaming web playurl returned empty streams".into()));
        }
        Ok((info, is_preview))
    }

    async fn fetch_tv_signed_playurl(
        &self,
        endpoint: &str,
        bvid: &str,
        cid: i64,
        ep_id: i64,
        qn: i32,
        area: Option<&str>,
        try_look: bool,
    ) -> Result<PlayStreamInfo, NetError> {
        let session = self.session.read().await.clone();
        let incognito = *self.incognito.read().await;
        let is_roaming = area.is_some() || !is_official_bilibili_endpoint(endpoint);
        let is_tv_ugc = endpoint.ends_with("/x/tv/ugc/playurl");
        let id = &TV_IDENTITY;
        let mut base_params = vec![
            ("fnval".into(), "4048".into()),
            ("fnver".into(), "0".into()),
            ("fourk".into(), "1".into()),
            ("qn".into(), qn.max(16).to_string()),
            ("platform".into(), "android".into()),
            ("mobi_app".into(), id.mobi_app.into()),
            ("device".into(), "android".into()),
            ("build".into(), "2001100".into()),
            ("try_look".into(), if try_look { "1" } else { "0" }.into()),
        ];
        if is_tv_ugc {
            let aid = bv2av(bvid)
                .ok_or_else(|| NetError::Invalid(format!("invalid bvid for tv ugc: {}", bvid)))?;
            base_params.push(("avid".into(), aid.to_string()));
            if cid > 0 {
                base_params.push(("cid".into(), cid.to_string()));
            }
        } else {
            if ep_id > 0 {
                base_params.push(("ep_id".into(), ep_id.to_string()));
            }
            if cid > 0 {
                base_params.push(("cid".into(), cid.to_string()));
            }
            if !bvid.trim().is_empty() {
                base_params.push(("bvid".into(), bvid.trim().to_string()));
            }
        }

        let tv_key = select_tv_access_key(&session, incognito).map(str::to_string);
        let attempt_order: Vec<Option<&str>> = match tv_key.as_deref() {
            Some(key) => vec![Some(key), None],
            None => vec![None],
        };
        let mut last_err: Option<NetError> = None;
        for (idx, maybe_key) in attempt_order.iter().enumerate() {
            let mut params = base_params.clone();
            if let Some(key) = maybe_key {
                params.push(("access_key".into(), (*key).to_string()));
            }
            let query = build_tv_signed_playurl_query(params, id.appkey, id.appsec, area);
            let url = format!("{}?{}", endpoint, query);
            let headers = build_tv_playurl_headers(id, endpoint, &session, incognito, area);
            let mut req = self.http.get(&url).headers(headers);
            if is_roaming {
                req = req.timeout(ROAMING_REQUEST_TIMEOUT);
            }
            let json: Value = req.send().await?.json().await?;
            let Some(code) = json["code"].as_i64() else {
                let msg = json["message"]
                    .as_str()
                    .filter(|s| !s.is_empty())
                    .unwrap_or("missing or invalid api code")
                    .to_string();
                return Err(NetError::Api { code: -1, message: msg });
            };
            if code == 0 {
                return Ok(parse_play_stream_from_value(&json, qn));
            }
            let msg = json["message"].as_str().unwrap_or("tv playurl failed").to_string();
            let err = NetError::Api { code, message: msg };
            if idx == 0 && maybe_key.is_some() && (code == -663 || code == -101) {
                // Legacy or mismatched-flavor access_key: retry once anonymously (TV signed).
                last_err = Some(err);
                continue;
            }
            return Err(err);
        }
        Err(last_err.unwrap_or_else(|| NetError::Invalid("tv playurl failed".into())))
    }

    async fn fetch_ugc_playurl_endpoint(
        &self,
        endpoint: PlayUrlEndpoint,
        bvid: &str,
        cid: i64,
        qn: i32,
        has_session: bool,
        trial_enabled: bool,
        disable_try_watch: bool,
    ) -> Result<PlayStreamInfo, NetError> {
        let (json, endpoint_tag, try_look_used) = match endpoint {
            PlayUrlEndpoint::NonWbi => {
                let params = build_non_wbi_playurl_params(
                    bvid,
                    cid,
                    qn,
                    has_session,
                    trial_enabled,
                    disable_try_watch,
                );
                let used = params.get("try_look").map(|v| v == "1").unwrap_or(false);
                let val = self
                    .get_plain_json_authed("https://api.bilibili.com/x/player/playurl", params)
                    .await?;
                (val, "ugc_non_wbi", used)
            }
            PlayUrlEndpoint::Wbi => {
                let params =
                    build_wbi_playurl_params(bvid, cid, qn, trial_enabled, disable_try_watch);
                let used = params.get("try_look").map(|v| v == "1").unwrap_or(false);
                let val = self
                    .get_wbi_json_authed("https://api.bilibili.com/x/player/wbi/playurl", params)
                    .await?;
                (val, "ugc_wbi", used)
            }
        };
        let mut info = parse_play_stream_from_value(&json, qn);
        info.requested_qn = qn;
        info.source_endpoint = endpoint_tag.to_string();
        info.try_look_used = try_look_used;
        Ok(info)
    }

    async fn get_play_url_once(&self, bvid: &str, cid: i64, qn: i32) -> Result<PlayStreamInfo, NetError> {
        let requested = qn.max(16);
        let roaming = self.get_roaming_config().await;
        let trial_enabled = roaming.enabled && roaming.trial_vip_quality;
        let disable_try_watch = roaming.enabled && roaming.disable_try_watch_vip_quality;
        let has_session = !self.session.read().await.sessdata.is_empty();
        let [first, second] = playurl_endpoint_order(trial_enabled);

        let primary_res = self
            .fetch_ugc_playurl_endpoint(
                first,
                bvid,
                cid,
                requested,
                has_session,
                trial_enabled,
                disable_try_watch,
            )
            .await;

        let need_secondary = match &primary_res {
            Ok(info) => should_try_secondary_playurl(info, requested, trial_enabled, disable_try_watch),
            Err(_) => true,
        };
        let secondary_res = if need_secondary {
            Some(
                self.fetch_ugc_playurl_endpoint(
                    second,
                    bvid,
                    cid,
                    requested,
                    has_session,
                    trial_enabled,
                    disable_try_watch,
                )
                .await,
            )
        } else {
            None
        };

        select_dual_endpoint_stream(primary_res, secondary_res)
    }

    /// Fetch a progressive MP4 direct URL (fnval=1) for DLNA fallback casting.
    pub async fn get_play_url_mp4(&self, bvid: &str, cid: i64, qn: i32) -> Result<String, NetError> {
        let mut params = BTreeMap::new();
        params.insert("bvid".into(), bvid.trim().to_string());
        params.insert("cid".into(), cid.to_string());
        params.insert("qn".into(), qn.clamp(16, 80).to_string());
        params.insert("fnval".into(), "1".into());
        params.insert("fnver".into(), "0".into());
        params.insert("platform".into(), "html5".into());

        let json = self
            .get_wbi_json_authed("https://api.bilibili.com/x/player/wbi/playurl", params)
            .await?;
        let durl = json["data"]["durl"]
            .as_array()
            .and_then(|arr| arr.first())
            .and_then(|first| first["url"].as_str())
            .unwrap_or("")
            .to_string();
        if durl.is_empty() {
            return Err(NetError::Invalid("no progressive mp4 durl returned".into()));
        }
        Ok(durl)
    }

    /// Fetch danmaku segment via official HTTP/2 gRPC DmSegMobile, with web seg.so protobuf fallback.

    /// Smart anti-occlusion danmaku mask (webmask) info from the web player
    /// resource endpoint. Returns None when the video has no mask data;
    /// callers degrade to plain danmaku.
    pub async fn get_dm_mask(&self, bvid: &str, cid: i64) -> Result<Option<DmMaskInfo>, NetError> {
        let mut params = BTreeMap::new();
        params.insert("bvid".to_string(), bvid.to_string());
        params.insert("cid".to_string(), cid.to_string());
        let json = self
            .get_wbi_json_authed("https://api.bilibili.com/x/player/wbi/v2", params)
            .await?;
        Ok(parse_dm_mask(&json))
    }

    /// Download a .webmask file and parse one 10s segment into SVG path
    /// frames for the Java renderer to punch out of the danmaku layer.
    pub async fn get_dm_mask_segment(
        &self,
        mask_url: &str,
        segment_index: i64,
    ) -> Result<Vec<DmMaskFrame>, NetError> {
        let bytes = self.http.get(mask_url).send().await?.bytes().await?;
        parse_webmask_segment(&bytes, segment_index)
            .map_err(|e| NetError::Invalid(e))
    }

    /// Fetch official CC / AI / translation subtitle track list for a video CID.
    pub async fn get_subtitle_list(
        &self,
        bvid: &str,
        cid: i64,
    ) -> Result<SubtitleListResponse, NetError> {
        let mut params = BTreeMap::new();
        params.insert("bvid".to_string(), bvid.trim().to_string());
        params.insert("cid".to_string(), cid.to_string());
        match self
            .get_wbi_json_authed("https://api.bilibili.com/x/player/wbi/v2", params)
            .await
        {
            Ok(json) => Ok(subtitle::parse_subtitle_list(&json, "player/wbi/v2")),
            Err(_) => {
                let url = format!(
                    "https://api.bilibili.com/x/player/v2?bvid={}&cid={}",
                    urlencoding::encode(bvid.trim()),
                    cid
                );
                let headers = self.build_headers_internal(true).await;
                let json: Value = self
                    .http
                    .get(&url)
                    .headers(headers)
                    .header(REFERER, DEFAULT_REFERER)
                    .send()
                    .await?
                    .json()
                    .await?;
                check_api_code(&json)?;
                Ok(subtitle::parse_subtitle_list(&json, "player/v2"))
            }
        }
    }

    /// Download and parse a BCC JSON (or SRT) subtitle file. Never sends account cookies to CDN.
    pub async fn fetch_subtitle_cues(
        &self,
        subtitle_url: &str,
        convert_to_simplified: bool,
    ) -> Result<Vec<SubtitleCue>, NetError> {
        let url = subtitle::normalize_subtitle_url(subtitle_url);
        if url.is_empty() {
            return Err(NetError::Invalid("字幕地址为空".into()));
        }
        let body = self
            .http
            .get(&url)
            .header(REFERER, DEFAULT_REFERER)
            .header(USER_AGENT, DEFAULT_UA)
            .send()
            .await?
            .error_for_status()?
            .text()
            .await?;
        subtitle::parse_bcc_subtitles(&body, convert_to_simplified).map_err(NetError::Invalid)
    }

    /// Parse locally imported BCC JSON or SRT subtitle text.
    pub fn parse_local_subtitle(
        &self,
        raw: &str,
        convert_to_simplified: bool,
    ) -> Result<Vec<SubtitleCue>, NetError> {
        subtitle::parse_bcc_subtitles(raw, convert_to_simplified).map_err(NetError::Invalid)
    }

    pub async fn get_danmaku_segment(
        &self,
        aid: i64,
        cid: i64,
        segment_index: i64,
        filter_cfg: &DanmakuFilterConfig,
    ) -> Result<Vec<FlatDanmaku>, NetError> {
        let reply = match self.fetch_dm_grpc(aid, cid, segment_index).await {
            Ok(r) if !r.elems.is_empty() => r,
            _ => self.fetch_dm_web_seg(cid, segment_index).await?,
        };
        let roaming = self.get_roaming_config().await;
        let effective_filter = roaming::merge_danmaku_filter(filter_cfg, &roaming);
        Ok(process_danmaku(reply.elems, &effective_filter))
    }

    fn resolve_dm_grpc_buvid(incognito: bool, buvid3: &str) -> String {
        if incognito || buvid3.is_empty() {
            "XYBILI000RUST000CORE".to_string()
        } else {
            buvid3.to_string()
        }
    }

    async fn fetch_dm_grpc(
        &self,
        aid: i64,
        cid: i64,
        segment_index: i64,
    ) -> Result<DmSegMobileReply, NetError> {
        let req = DmSegMobileReq {
            pid: aid,
            oid: cid,
            r#type: 1,
            segment_index: segment_index.max(1),
            teenagers_mode: 0,
        };
        let body = encode_grpc_frame(&req, false)?;

        let incognito = *self.incognito.read().await;
        let session = self.session.read().await;
        let buvid = Self::resolve_dm_grpc_buvid(incognito, &session.buvid3);
        drop(session);

        let meta_bin = encode_metadata_header(&BiliMetadata {
            access_key: String::new(),
            mobi_app: "android".into(),
            device: "android".into(),
            build: 8140300,
            channel: "bili".into(),
            buvid: buvid.clone(),
            platform: "android".into(),
        });
        let dev_bin = encode_metadata_header(&BiliDevice {
            app_id: 1,
            build: 8140300,
            buvid,
            mobi_app: "android".into(),
            platform: "android".into(),
            device: "android".into(),
            channel: "bili".into(),
            brand: "Android".into(),
            model: "BiliRust".into(),
            osver: "14".into(),
        });
        let net_bin = encode_metadata_header(&BiliNetwork { r#type: 2 });

        let url = format!("{}{}", grpc_paths::GRPC_HOST, grpc_paths::DM_SEG_MOBILE);
        let resp = self
            .http
            .post(&url)
            .header("content-type", "application/grpc")
            .header("grpc-encoding", "identity")
            .header("grpc-accept-encoding", "gzip,identity")
            .header("te", "trailers")
            .header("x-bili-metadata-bin", meta_bin)
            .header("x-bili-device-bin", dev_bin)
            .header("x-bili-network-bin", net_bin)
            .body(body)
            .send()
            .await?;

        if !resp.status().is_success() {
            return Err(NetError::Invalid(format!("grpc http {}", resp.status())));
        }
        let bytes = resp.bytes().await?;
        Ok(decode_grpc_frame::<DmSegMobileReply>(&bytes)?)
    }

    async fn fetch_dm_web_seg(
        &self,
        cid: i64,
        segment_index: i64,
    ) -> Result<DmSegMobileReply, NetError> {
        let url = format!(
            "https://api.bilibili.com/x/v2/dm/web/seg.so?type=1&oid={}&segment_index={}",
            cid,
            segment_index.max(1)
        );
        let headers = self.build_headers().await;
        let bytes = self.http.get(&url).headers(headers).send().await?.bytes().await?;
        Ok(DmSegMobileReply::decode(bytes.as_ref())?)
    }

    /// Fetch top-level replies for a video (aid) with sort mode (3=hottest, 2=latest).
    /// Uses official WBI main endpoint first, and falls back to official `/x/v2/reply`
    /// when response returns sparse replies (< 6 items) so full 20-item pages always load.
    pub async fn get_replies(&self, aid: i64, next_offset: &str) -> Result<ReplyPage, NetError> {
        self.get_replies_with_mode(aid, next_offset, 3).await
    }

    pub async fn get_replies_with_mode(
        &self,
        aid: i64,
        next_offset: &str,
        mode: i32,
    ) -> Result<ReplyPage, NetError> {
        self.get_replies_typed(aid, 1, next_offset, mode).await
    }

    /// Replies for any comment thread: type 1=video, 12=article, 17=dynamic/opus.
    pub async fn get_replies_typed(
        &self,
        aid: i64,
        reply_type: i32,
        next_offset: &str,
        mode: i32,
    ) -> Result<ReplyPage, NetError> {
        let sort_mode = if mode == 2 { 2 } else { 3 };
        let classic_sort = if sort_mode == 2 { 0 } else { 2 };
        let trimmed = next_offset.trim();
        if let Some(pn_str) = trimmed.strip_prefix("pn:") {
            // Cursor format pn:{sort}:{page} (legacy pn:{page} still accepted).
            let mut parts = pn_str.split(':');
            let first = parts.next().and_then(|v| v.parse::<i32>().ok()).unwrap_or(1);
            let (sort, pn) = match parts.next().and_then(|v| v.parse::<i32>().ok()) {
                Some(page) => (first, page.max(1)),
                None => (classic_sort, first.max(1)),
            };
            return self.get_replies_classic_typed(aid, reply_type, pn, sort).await;
        }

        let mut params = BTreeMap::new();
        params.insert("oid".into(), aid.to_string());
        params.insert("type".into(), reply_type.to_string());
        params.insert("mode".into(), sort_mode.to_string());
        params.insert("plat".into(), "1".into());
        // 30 is the server-side maximum for the WBI main endpoint (larger values are clamped),
        // which cuts the number of round-trips for full comment streaming by a third.
        params.insert("ps".into(), "30".into());
        params.insert("web_location".into(), "1315875".into());
        params.insert(
            "pagination_str".into(),
            serde_json::json!({ "offset": trimmed }).to_string(),
        );

        let wbi_page = self
            .get_wbi_json_authed("https://api.bilibili.com/x/v2/reply/wbi/main", params)
            .await
            .map(|json| parse_reply_page(&json));
        let roaming = self.get_roaming_config().await;

        if let Ok(mut page) = wbi_page {
            // WBI hot mode can return only the top few (e.g. 2 of 16) for
            // dynamic threads and mark is_end. When the first page is sparse
            // relative to the server total, fall back to classic paging and
            // try both hot and chronological sort, keeping the fuller page.
            let sparse = page.items.len() < 6
                || (page.total_count > 0 && (page.items.len() as i64) < page.total_count
                    && page.is_end);
            if !trimmed.is_empty() || !sparse {
                filter_reply_page(&mut page, &roaming);
                return Ok(page);
            }
            let mut best = page;
            for sort in [classic_sort, 0] {
                if let Ok(classic) = self
                    .get_replies_classic_typed(aid, reply_type, 1, sort)
                    .await
                {
                    if classic.items.len() > best.items.len() {
                        best = classic;
                    }
                }
            }
            filter_reply_page(&mut best, &roaming);
            return Ok(best);
        }

        let mut classic = self.get_replies_classic_typed(aid, reply_type, 1, classic_sort).await?;
        filter_reply_page(&mut classic, &roaming);
        Ok(classic)
    }

    async fn get_replies_classic_typed(
        &self,
        aid: i64,
        reply_type: i32,
        pn: i32,
        sort: i32,
    ) -> Result<ReplyPage, NetError> {
        let url = format!(
            "https://api.bilibili.com/x/v2/reply?type={}&oid={}&sort={}&pn={}&ps=20",
            reply_type,
            aid,
            sort,
            pn.max(1)
        );
        let headers = self.build_authed_headers().await;
        let json: Value = self.http.get(&url).headers(headers).send().await?.json().await?;
        check_api_code(&json)?;
        let mut page = parse_reply_page(&json);
        let count = if page.total_count > 0 {
            page.total_count
        } else {
            json["data"]["page"]["count"].as_i64().unwrap_or(0)
        };
        page.total_count = count;
        // Server may return fewer than ps per page (hot sort): page fullness
        // must not decide the end; compare loaded-so-far against the total.
        let loaded = (pn.max(1) as i64 - 1) * 20 + page.items.len() as i64;
        let has_more = !page.items.is_empty()
            && ((count > 0 && loaded < count) || (count == 0 && page.items.len() >= 20));
        page.next_offset = if has_more {
            format!("pn:{}:{}", sort, pn + 1)
        } else {
            String::new()
        };
        page.is_end = !has_more;
        Ok(page)
    }

    /// Fetch logged-in user's watch history (archive videos).
    /// Follows the cursor until `ps` items or the end: the old
    /// single page (ps clamped to 30, often far fewer parseable)
    /// made TV history look like only a handful of items.
    pub async fn get_history(&self, ps: i32) -> Result<Vec<VideoCard>, NetError> {
        // `want` is clamped to 500, which takes at most ~17 full 30-item pages.
        // 50 pages gives ~3x headroom for heavily filtered pages while bounding misbehaving cursors.
        const MAX_HISTORY_PAGES: usize = 50;
        let want = ps.clamp(5, 500) as usize;
        let mut out: Vec<VideoCard> = Vec::new();
        let mut max = 0i64;
        let mut view_at = 0i64;
        let mut pages = 0usize;
        let mut seen_cursors = std::collections::HashSet::<(i64, i64)>::new();
        loop {
            if pages >= MAX_HISTORY_PAGES {
                break;
            }
            pages += 1;
            let page_ps = (want - out.len()).min(30);
            let mut url = format!(
                "https://api.bilibili.com/x/web-interface/history/cursor?ps={}&business=archive",
                page_ps
            );
            if max > 0 {
                url.push_str(&format!("&max={}&view_at={}", max, view_at));
            }
            let headers = self.build_authed_headers().await;
            let json: Value = self.http.get(&url).headers(headers).send().await?.json().await?;
            check_api_code(&json)?;
            let list = json["data"]["list"].as_array().cloned().unwrap_or_default();
            if list.is_empty() {
                break;
            }
            out.extend(list.iter().filter_map(parse_history_card));
            let cursor = &json["data"]["cursor"];
            let next_max = cursor["max"].as_i64().unwrap_or(0);
            let next_view_at = cursor["view_at"].as_i64().unwrap_or(0);
            if out.len() >= want
                || next_max <= 0
                || next_max == max
                || !seen_cursors.insert((next_max, next_view_at))
            {
                break;
            }
            max = next_max;
            view_at = next_view_at;
        }
        out.truncate(want);
        Ok(out)
    }

    /// Single-page cursor-based watch history (archive videos).
    pub async fn get_history_paged(
        &self,
        max: i64,
        view_at: i64,
        ps: i32,
    ) -> Result<HistoryPage, NetError> {
        let page_ps = ps.clamp(5, 30);
        let mut url = format!(
            "https://api.bilibili.com/x/web-interface/history/cursor?ps={}&business=archive",
            page_ps
        );
        if max > 0 {
            url.push_str(&format!("&max={}&view_at={}", max, view_at));
        }
        let headers = self.build_authed_headers().await;
        let json: Value = self.http.get(&url).headers(headers).send().await?.json().await?;
        check_api_code(&json)?;
        let list = json["data"]["list"].as_array().cloned().unwrap_or_default();
        let items: Vec<VideoCard> = list.iter().filter_map(parse_history_card).collect();
        let cursor = &json["data"]["cursor"];
        let next_max = cursor["max"].as_i64().unwrap_or(0);
        let next_view_at = cursor["view_at"].as_i64().unwrap_or(0);
        let has_more = !list.is_empty() && next_max > 0 && !(next_max == max && next_view_at == view_at);
        Ok(HistoryPage {
            items,
            next_max,
            next_view_at,
            has_more,
        })
    }

    /// Fetch logged-in user's watch-later list.
    pub async fn get_watch_later(&self) -> Result<Vec<VideoCard>, NetError> {
        let headers = self.build_authed_headers().await;
        let json: Value = self
            .http
            .get("https://api.bilibili.com/x/v2/history/toview/web")
            .headers(headers)
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;
        let roaming = self.get_roaming_config().await;
        let list = json["data"]["list"]
            .as_array()
            .map(|arr| {
                arr.iter()
                    .filter_map(parse_archive_card)
                    .filter(|c| !roaming::should_filter_video_card(&c.title, &c.owner_name, false, &roaming))
                    .collect()
            })
            .unwrap_or_default();
        Ok(list)
    }

    /// Fetch user's created favorite folders. If `mid == 0`, uses the logged-in session's mid.
    pub async fn get_fav_folders(&self, mid: i64) -> Result<Vec<FavFolder>, NetError> {
        let target_mid = if mid > 0 {
            mid
        } else {
            let s = self.session.read().await;
            s.mid
        };
        if target_mid <= 0 {
            return Err(NetError::Api {
                code: -101,
                message: "请先登录后查看收藏夹".into(),
            });
        }
        let url = format!(
            "https://api.bilibili.com/x/v3/fav/folder/created/list-all?up_mid={}",
            target_mid
        );
        let headers = self.build_authed_headers().await;
        let json: Value = self.http.get(&url).headers(headers).send().await?.json().await?;
        check_api_code(&json)?;
        let folders = json["data"]["list"]
            .as_array()
            .map(|arr| {
                arr.iter()
                    .map(|f| FavFolder {
                        id: f["id"].as_i64().unwrap_or(0),
                        fid: f["fid"].as_i64().unwrap_or(0),
                        mid: f["mid"].as_i64().unwrap_or(target_mid),
                        title: f["title"].as_str().unwrap_or("默认收藏夹").to_string(),
                        media_count: f["media_count"].as_i64().unwrap_or(0),
                    })
                    .collect()
            })
            .unwrap_or_default();
        Ok(folders)
    }

    /// Fetch videos inside a favorite folder (`media_id`).
    pub async fn get_fav_resources(
        &self,
        media_id: i64,
        pn: i32,
        ps: i32,
    ) -> Result<Vec<VideoCard>, NetError> {
        let url = format!(
            "https://api.bilibili.com/x/v3/fav/resource/list?media_id={}&pn={}&ps={}&platform=web",
            media_id,
            pn.max(1),
            ps.clamp(5, 20)
        );
        let headers = self.build_authed_headers().await;
        let json: Value = self.http.get(&url).headers(headers).send().await?.json().await?;
        check_api_code(&json)?;
        let list = json["data"]["medias"]
            .as_array()
            .map(|arr| arr.iter().filter_map(parse_fav_media_card).collect())
            .unwrap_or_default();
        Ok(list)
    }

    /// Fetch the logged-in user's followed-users dynamic feed.
    /// Official feed/all `type`: all=全部（含图文） video=投稿 pgc=番剧
    /// article=专栏. The UP tab has no server type; hosts fetch `all` and
    /// filter PGC items out client-side. Requires the login cookie;
    /// pagination is the opaque `offset` cursor from the previous page.
    pub async fn get_dynamic_feed(
        &self,
        offset: &str,
        feed_type: &str,
    ) -> Result<DynamicFeedPage, NetError> {
        let feed_type = match feed_type {
            "video" | "pgc" | "article" => feed_type,
            _ => "all",
        };
        let mut url = format!(
            "https://api.bilibili.com/x/polymer/web-dynamic/v1/feed/all?type={}&features=itemOpusStyle,opusBigCover,listOnlyfans,onlyfansVote,forwardListHidden,ugcDelete",
            feed_type
        );
        if !offset.trim().is_empty() {
            url.push_str("&offset=");
            url.push_str(&urlencoding::encode(offset.trim()));
        }
        let headers = self.build_authed_headers().await;
        let json: Value = self.http.get(&url).headers(headers).send().await?.json().await?;
        check_api_code(&json)?;
        let mut page = parse_dynamic_feed_page(&json);
        // feed/all carries no up_list; the 最常访问 strip comes from the
        // portal endpoint (up_list_more=1), fetched on first page only.
        if offset.trim().is_empty() && page.up_list.is_empty() {
            let portal = "https://api.bilibili.com/x/polymer/web-dynamic/v1/portal?up_list_more=1&web_location=333.1365";
            if let Ok(resp) = self.http.get(portal).headers(self.build_authed_headers().await).send().await {
                if let Ok(pj) = resp.json::<Value>().await {
                    if pj["code"].as_i64() == Some(0) {
                        let (ups, live) = parse_portal_up_list(&pj);
                        if !ups.is_empty() {
                            page.up_list = ups;
                            if live > 0 { page.live_up_count = live; }
                        }
                    }
                }
            }
        }
        Ok(page)
    }

    /// Fetch one dynamic entry in full for the detail page.
    pub async fn get_dynamic_detail(&self, id_str: &str) -> Result<DynamicItem, NetError> {
        let id = id_str.trim();
        if id.is_empty() {
            return Err(NetError::Invalid("dynamic id is empty".into()));
        }
        let url = format!(
            "https://api.bilibili.com/x/polymer/web-dynamic/v1/detail?id={}",
            urlencoding::encode(id)
        );
        let headers = self.build_authed_headers().await;
        let json: Value = self.http.get(&url).headers(headers).send().await?.json().await?;
        check_api_code(&json)?;
        parse_dynamic_item(&json["data"]["item"], 0)
            .ok_or_else(|| NetError::Invalid("dynamic detail parse failed".into()))
    }

    /// Fetch a 专栏 article body (x/article/view). Body HTML is parsed in
    /// Rust into nodes; Java only renders. Empty nodes = degrade to
    /// summary+cover+comments in the UI, never fake a reader page.
    pub async fn get_article_detail(&self, id: i64) -> Result<ArticleDetail, NetError> {
        if id <= 0 {
            return Err(NetError::Invalid("article id is empty".into()));
        }
        let url = format!("https://api.bilibili.com/x/article/view?id={}", id);
        let headers = self.build_authed_headers().await;
        let json: Value = self.http.get(&url).headers(headers).send().await?.json().await?;
        check_api_code(&json)?;
        Ok(parse_article_detail(&json, id))
    }

    /// Fetch popular live streaming rooms (WBI-signed getListByArea with get_user_recommend fallback).
    pub async fn get_live_rooms(&self, page: i32, page_size: i32) -> Result<Vec<LiveRoomCard>, NetError> {
        let pn = page.max(1);
        let ps = page_size.clamp(6, 30);

        let mut params = BTreeMap::new();
        params.insert("platform".into(), "web".into());
        params.insert("parent_area_id".into(), "0".into());
        params.insert("sort".into(), "online".into());
        params.insert("page".into(), pn.to_string());
        params.insert("page_size".into(), ps.to_string());

        if let Ok(json) = self
            .get_wbi_json_with_referer(
                "https://api.live.bilibili.com/xlive/web-interface/v1/second/getListByArea",
                params,
                "https://live.bilibili.com/",
            )
            .await
        {
            let rooms: Vec<LiveRoomCard> = json["data"]["list"]
                .as_array()
                .map(|arr| arr.iter().filter_map(parse_live_room_card).collect())
                .unwrap_or_default();
            if !rooms.is_empty() {
                return Ok(rooms);
            }
        }

        let fallback_url = format!(
            "https://api.live.bilibili.com/room/v1/room/get_user_recommend?page={}&page_size={}",
            pn, ps
        );
        let headers = self.build_headers().await;
        let json: Value = self
            .http
            .get(&fallback_url)
            .headers(headers)
            .header(REFERER, "https://live.bilibili.com/")
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;
        let rooms = json["data"]
            .as_array()
            .map(|arr| arr.iter().filter_map(parse_live_room_card).collect())
            .unwrap_or_default();
        Ok(rooms)
    }

    /// Fetch live room playback stream (fMP4 HLS > TS HLS > FLV) with portrait detection & authed high-qn.
    pub async fn get_live_play_url(&self, room_id: i64, qn: i32) -> Result<LiveStreamInfo, NetError> {
        let url = format!(
            "https://api.live.bilibili.com/xlive/web-room/v2/index/getRoomPlayInfo?room_id={}&protocol=0,1&format=0,1,2&codec=0,1&qn={}&platform=web&ptype=8&dolby=5&panorama=1",
            room_id,
            qn.max(150)
        );
        let headers = self.build_authed_headers().await;
        let json: Value = self
            .http
            .get(&url)
            .headers(headers)
            .header(REFERER, format!("https://live.bilibili.com/{}", room_id))
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;
        let mut info = parse_live_stream_info(room_id, qn, &json)?;
        let roaming = self.get_roaming_config().await;
        roaming::apply_live_stream_policy(&mut info, &roaming);
        Ok(info)
    }

    /// Fetch live room anchor & status metadata (official getInfoByRoom).
    pub async fn get_live_room_info(&self, room_id: i64) -> Result<LiveRoomInfo, NetError> {
        let url = format!(
            "https://api.live.bilibili.com/xlive/web-room/v1/index/getInfoByRoom?room_id={}",
            room_id
        );
        let headers = self.build_authed_headers().await;
        let json: Value = self
            .http
            .get(&url)
            .headers(headers)
            .header(REFERER, format!("https://live.bilibili.com/{}", room_id))
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;
        Ok(parse_live_room_info(room_id, &json))
    }

    /// Fetch WBI-signed live danmaku WebSocket/TCP server info + auth token (getDanmuInfo).
    pub async fn get_live_danmu_info(&self, room_id: i64) -> Result<LiveDanmuInfo, NetError> {
        let mut params = BTreeMap::new();
        params.insert("id".into(), room_id.to_string());
        params.insert("type".into(), "0".into());
        let referer = format!("https://live.bilibili.com/{}", room_id);
        let json = self
            .get_wbi_json_internal(
                "https://api.live.bilibili.com/xlive/web-room/v1/index/getDanmuInfo",
                params,
                &referer,
                true,
            )
            .await?;
        let d = &json["data"];
        let token = d["token"].as_str().unwrap_or("").to_string();
        let host_obj = d["host_list"]
            .as_array()
            .and_then(|arr| arr.first())
            .cloned()
            .unwrap_or(Value::Null);
        let host = host_obj["host"]
            .as_str()
            .filter(|s| !s.is_empty())
            .unwrap_or("broadcastlv.chat.bilibili.com")
            .to_string();
        let port = host_obj["port"].as_i64().unwrap_or(2243) as i32;
        let wss_port = host_obj["wss_port"].as_i64().unwrap_or(443) as i32;
        let ws_port = host_obj["ws_port"].as_i64().unwrap_or(2244) as i32;

        let sess = self.session.read().await;
        let incognito = *self.incognito.read().await;
        let uid = if incognito { 0 } else { sess.mid };
        let buvid3 = if incognito || sess.buvid3.is_empty() {
            "BILI-ANON-00000000-0000-0000-0000-000000000000infoc".to_string()
        } else {
            sess.buvid3.clone()
        };
        Ok(LiveDanmuInfo {
            room_id,
            host,
            port,
            wss_port,
            ws_port,
            token,
            uid,
            buvid3,
        })
    }

    /// Fetch recent live room chat/danmaku messages (official dM/gethistory).
    pub async fn get_live_danmaku_history(&self, room_id: i64) -> Result<Vec<LiveDanmakuMsg>, NetError> {
        let url = format!(
            "https://api.live.bilibili.com/xlive/web-room/v1/dM/gethistory?roomid={}&room_type=0",
            room_id
        );
        let headers = self.build_authed_headers().await;
        let json: Value = self
            .http
            .get(&url)
            .headers(headers)
            .header(REFERER, format!("https://live.bilibili.com/{}", room_id))
            .header("Origin", "https://live.bilibili.com")
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;
        let mut out = Vec::new();
        if let Some(arr) = json["data"]["room"].as_array() {
            for item in arr {
                let text = item["text"].as_str().unwrap_or("").trim().to_string();
                if text.is_empty() {
                    continue;
                }
                let medal = item["medal"].as_array();
                let medal_level = medal.and_then(|m| m.first()).and_then(|v| v.as_i64()).unwrap_or(0) as i32;
                let medal_name = medal
                    .and_then(|m| m.get(1))
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .to_string();
                out.push(LiveDanmakuMsg {
                    uid: item["uid"].as_i64().unwrap_or(0),
                    uname: item["nickname"].as_str().unwrap_or("观众").to_string(),
                    text,
                    timeline: item["timeline"].as_str().unwrap_or("").to_string(),
                    medal_name,
                    medal_level,
                    kind: "danmu".to_string(),
                    ..Default::default()
                });
            }
        }
        Ok(out)
    }

    /// Send a live room chat danmaku (official live /msg/send).
    pub async fn send_live_danmaku(&self, room_id: i64, msg: &str) -> Result<bool, NetError> {
        let text = msg.trim();
        if text.is_empty() {
            return Err(NetError::Invalid("弹幕内容不能为空".into()));
        }
        let csrf = self.require_csrf().await?;
        let rnd = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_secs();
        let headers = self.build_authed_headers().await;
        let json: Value = self
            .http
            .post("https://api.live.bilibili.com/msg/send")
            .headers(headers)
            .header(REFERER, format!("https://live.bilibili.com/{}", room_id))
            .form(&[
                ("bubble", "0".to_string()),
                ("msg", text.to_string()),
                ("color", "16777215".to_string()),
                ("mode", "1".to_string()),
                ("fontsize", "25".to_string()),
                ("rnd", rnd.to_string()),
                ("roomid", room_id.to_string()),
                ("csrf", csrf.clone()),
                ("csrf_token", csrf),
            ])
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;
        Ok(true)
    }

    async fn require_csrf(&self) -> Result<String, NetError> {
        let s = self.session.read().await;
        if s.sessdata.is_empty() || s.bili_jct.is_empty() {
            return Err(NetError::Api {
                code: -101,
                message: "请先登录后再操作".into(),
            });
        }
        Ok(s.bili_jct.clone())
    }

    async fn post_form_authed(
        &self,
        url: &str,
        form_fields: &[(&str, String)],
    ) -> Result<Value, NetError> {
        let headers = self.build_authed_headers().await;
        let json: Value = self
            .http
            .post(url)
            .headers(headers)
            .form(form_fields)
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;
        Ok(json)
    }

    /// Like or unlike a video (`like = true` -> 1, `false` -> 2).
    pub async fn like_video(&self, bvid: &str, like: bool) -> Result<bool, NetError> {
        let csrf = self.require_csrf().await?;
        self.post_form_authed(
            "https://api.bilibili.com/x/web-interface/archive/like",
            &[
                ("bvid", bvid.trim().to_string()),
                ("like", if like { "1" } else { "2" }.to_string()),
                ("csrf", csrf),
            ],
        )
        .await?;
        Ok(true)
    }

    /// Add 1 or 2 coins to a video, optionally also liking it.
    pub async fn coin_video(
        &self,
        bvid: &str,
        multiply: i32,
        select_like: bool,
    ) -> Result<bool, NetError> {
        let csrf = self.require_csrf().await?;
        self.post_form_authed(
            "https://api.bilibili.com/x/web-interface/coin/add",
            &[
                ("bvid", bvid.trim().to_string()),
                ("multiply", multiply.clamp(1, 2).to_string()),
                ("select_like", if select_like { "1" } else { "0" }.to_string()),
                ("csrf", csrf),
            ],
        )
        .await?;
        Ok(true)
    }

    /// Add or remove a video (`aid`) in favorite folders (comma-separated media IDs).
    pub async fn favorite_video(
        &self,
        aid: i64,
        add_media_ids: &str,
        del_media_ids: &str,
    ) -> Result<bool, NetError> {
        let csrf = self.require_csrf().await?;
        self.post_form_authed(
            "https://api.bilibili.com/x/v3/fav/resource/deal",
            &[
                ("rid", aid.to_string()),
                ("type", "2".to_string()),
                ("add_media_ids", add_media_ids.trim().to_string()),
                ("del_media_ids", del_media_ids.trim().to_string()),
                ("csrf", csrf),
            ],
        )
        .await?;
        Ok(true)
    }

    /// Add a video to the logged-in user's watch-later list.
    pub async fn add_watch_later(&self, bvid: &str) -> Result<bool, NetError> {
        let csrf = self.require_csrf().await?;
        self.post_form_authed(
            "https://api.bilibili.com/x/v2/history/toview/add",
            &[("bvid", bvid.trim().to_string()), ("csrf", csrf)],
        )
        .await?;
        Ok(true)
    }

    /// Official one-click triple (Like + 2 Coins + Favorite) endpoint.
    pub async fn triple_video(&self, bvid: &str) -> Result<bool, NetError> {
        let csrf = self.require_csrf().await?;
        self.post_form_authed(
            "https://api.bilibili.com/x/web-interface/archive/like/triple",
            &[("bvid", bvid.trim().to_string()), ("csrf", csrf)],
        )
        .await?;
        Ok(true)
    }

    /// Official share count reporting endpoint.
    pub async fn share_video(&self, bvid: &str) -> Result<bool, NetError> {
        let csrf = self.require_csrf().await?;
        self.post_form_authed(
            "https://api.bilibili.com/x/web-interface/share/add",
            &[("bvid", bvid.trim().to_string()), ("csrf", csrf)],
        )
        .await?;
        Ok(true)
    }

    /// Official reply like/unlike endpoint (`/x/v2/reply/action`).
    pub async fn like_reply(&self, aid: i64, rpid: i64, like: bool) -> Result<bool, NetError> {
        let csrf = self.require_csrf().await?;
        self.post_form_authed(
            "https://api.bilibili.com/x/v2/reply/action",
            &[
                ("oid", aid.to_string()),
                ("type", "1".to_string()),
                ("rpid", rpid.to_string()),
                ("action", if like { "1" } else { "0" }.to_string()),
                ("csrf", csrf),
            ],
        )
        .await?;
        Ok(true)
    }

    /// Official danmaku send endpoint (`POST /x/v2/dm/post`).
    pub async fn send_danmaku(
        &self,
        bvid: &str,
        cid: i64,
        msg: &str,
        progress_ms: i64,
        mode: i32,
        color: u32,
    ) -> Result<bool, NetError> {
        let text = msg.trim();
        if text.is_empty() {
            return Err(NetError::Invalid("弹幕内容不能为空".into()));
        }
        let csrf = self.require_csrf().await?;
        let rnd = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap_or_default()
            .as_micros();
        self.post_form_authed(
            "https://api.bilibili.com/x/v2/dm/post",
            &[
                ("type", "1".to_string()),
                ("oid", cid.to_string()),
                ("msg", text.to_string()),
                ("bvid", bvid.trim().to_string()),
                ("progress", progress_ms.max(0).to_string()),
                ("color", (if color == 0 { 0xFFFFFF } else { color & 0xFFFFFF }).to_string()),
                ("fontsize", "25".to_string()),
                ("pool", "0".to_string()),
                ("mode", if mode == 4 || mode == 5 { mode } else { 1 }.to_string()),
                ("rnd", rnd.to_string()),
                ("csrf", csrf),
            ],
        )
        .await?;
        Ok(true)
    }

    /// Post a top-level comment (root=0, parent=0) or reply to an existing comment (root>0, parent>0).
    pub async fn post_reply(
        &self,
        aid: i64,
        message: &str,
        root: i64,
        parent: i64,
    ) -> Result<bool, NetError> {
        self.post_reply_typed(aid, 1, message, root, parent, &[]).await
    }

    /// Post a comment, optionally with already-uploaded pictures.
    /// `pictures` uses the same element shape the read side returns.
    pub async fn post_reply_typed(
        &self,
        oid: i64,
        reply_type: i32,
        message: &str,
        root: i64,
        parent: i64,
        pictures: &[ReplyPicture],
    ) -> Result<bool, NetError> {
        let text = message.trim();
        if text.is_empty() && pictures.is_empty() {
            return Err(NetError::Invalid("评论内容不能为空".into()));
        }
        let csrf = self.require_csrf().await?;
        let mut form = vec![
            ("oid", oid.to_string()),
            ("type", reply_type.to_string()),
            ("message", text.to_string()),
            ("plat", "1".to_string()),
            ("csrf", csrf),
        ];
        if root > 0 {
            form.push(("root", root.to_string()));
        }
        if parent > 0 {
            form.push(("parent", parent.to_string()));
        }
        if !pictures.is_empty() {
            let arr: Vec<Value> = pictures
                .iter()
                .map(|pic| {
                    serde_json::json!({
                        "img_src": pic.url,
                        "img_width": pic.width,
                        "img_height": pic.height,
                        "img_size": pic.size_kb,
                    })
                })
                .collect();
            form.push(("pictures", Value::Array(arr).to_string()));
        }
        self.post_form_authed("https://api.bilibili.com/x/v2/reply/add", &form)
            .await?;
        Ok(true)
    }

    /// Upload one image for a picture comment via the official BFS channel
    /// (same channel dynamic pictures use). Returns the hosted picture.
    pub async fn upload_reply_image(
        &self,
        bytes: Vec<u8>,
        filename: &str,
        mime: &str,
    ) -> Result<ReplyPicture, NetError> {
        if bytes.is_empty() {
            return Err(NetError::Invalid("图片为空".into()));
        }
        if bytes.len() > 20 * 1024 * 1024 {
            return Err(NetError::Invalid("图片超过 20MB".into()));
        }
        let csrf = self.require_csrf().await?;
        let part = reqwest::multipart::Part::bytes(bytes)
            .file_name(if filename.is_empty() { "image.jpg" } else { filename }.to_string())
            .mime_str(if mime.is_empty() { "image/jpeg" } else { mime })
            .map_err(|e| NetError::Invalid(e.to_string()))?;
        let form = reqwest::multipart::Form::new()
            .part("file_up", part)
            .text("category", "daily")
            .text("biz", "new_dyn")
            .text("csrf", csrf);
        let headers = self.build_authed_headers().await;
        let json: Value = self
            .http
            .post("https://api.bilibili.com/x/dynamic/feed/draw/upload_bfs")
            .headers(headers)
            .multipart(form)
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;
        let d = &json["data"];
        let url = normalize_url(d["image_url"].as_str().unwrap_or(""));
        if url.is_empty() {
            return Err(NetError::Invalid("图片上传未返回地址".into()));
        }
        Ok(ReplyPicture {
            url,
            width: d["image_width"].as_i64().unwrap_or(0) as i32,
            height: d["image_height"].as_i64().unwrap_or(0) as i32,
            size_kb: d["img_size"].as_i64().unwrap_or(0),
        })
    }

    /// Fetch sub-replies (楼中楼) for a root comment.
    /// Create a text vote for attaching to a dynamic (vote_svr create_vote).
    pub async fn create_vote(
        &self,
        title: &str,
        options: &[String],
    ) -> Result<i64, NetError> {
        let title = title.trim();
        let options: Vec<&str> = options.iter().map(|o| o.trim()).filter(|o| !o.is_empty()).collect();
        if title.is_empty() || options.len() < 2 {
            return Err(NetError::Invalid("投票需要标题和至少两个选项".into()));
        }
        let csrf = self.require_csrf().await?;
        let mut fields: Vec<(&str, String)> = vec![
            ("info[title]", title.to_string()),
            ("info[desc]", String::new()),
            ("info[type]", "0".into()),
            ("info[choice_cnt]", "1".into()),
            ("info[duration]", "604800".into()),
            ("csrf", csrf),
        ];
        let option_keys: Vec<String> = (0..options.len())
            .map(|i| format!("info[options][{}][desc]", i))
            .collect();
        for (key, opt) in option_keys.iter().zip(options.iter()) {
            fields.push((key.as_str(), opt.to_string()));
        }
        let json = self
            .post_form_authed(
                "https://api.vc.bilibili.com/vote_svr/v1/vote_svr/create_vote",
                &fields,
            )
            .await?;
        let vote_id = json["data"]["vote_id"].as_i64().unwrap_or(0);
        if vote_id <= 0 {
            return Err(NetError::Invalid("投票创建未返回 vote_id".into()));
        }
        Ok(vote_id)
    }

    /// Publish a 图文/文字 dynamic via x/dynamic/feed/create/dyn.
    /// `pics_json`: [{url,width,height,size_kb}] already uploaded through
    /// upload_bfs. `at_json`: [{name,uid}] mentions present in `text` as
    /// "@name". `timer_pub_time`: unix sec, 0 = publish now
    /// (option.timer_pub_time). Returns dyn_id_str.
    #[allow(clippy::too_many_arguments)]
    pub async fn publish_dynamic(
        &self,
        title: &str,
        text: &str,
        pics_json: &str,
        close_comment: bool,
        only_fans: bool,
        timer_pub_time: i64,
        vote_id: i64,
        vote_title: &str,
        at_json: &str,
    ) -> Result<String, NetError> {
        let text = text.trim();
        let pics: Vec<Value> = parse_optional_json_param(pics_json, "pics_json")?;
        if text.is_empty() && pics.is_empty() && vote_id <= 0 {
            return Err(NetError::Invalid("写点什么或选张图吧".into()));
        }
        if pics.len() > 9 {
            return Err(NetError::Invalid("最多添加 9 张图片".into()));
        }
        let csrf = self.require_csrf().await?;
        let self_mid = self.session.read().await.mid;
        let ats: Vec<Value> = parse_optional_json_param(at_json, "at_json")?;
        let mut contents = build_dyn_contents(text, &ats);
        if vote_id > 0 {
            contents.push(serde_json::json!({
                "raw_text": if vote_title.trim().is_empty() { "投票" } else { vote_title.trim() },
                "type": 4,
                "biz_id": vote_id.to_string(),
            }));
        }
        let mut content = serde_json::json!({ "contents": contents });
        if !title.trim().is_empty() {
            content["title"] = Value::String(title.trim().chars().take(20).collect());
        }
        let timestamp = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_secs() as i64)
            .unwrap_or(0);
        let mut option = serde_json::json!({});
        if close_comment {
            option["close_comment"] = Value::from(1);
        }
        if only_fans {
            option["only_fans"] = Value::from(1);
        }
        if timer_pub_time > timestamp {
            option["timer_pub_time"] = Value::from(timer_pub_time);
        }
        let dyn_req = serde_json::json!({
            "content": content,
            "scene": if pics.is_empty() { 1 } else { 2 },
            "pics": pics.iter().map(|p| serde_json::json!({
                "img_src": p["url"].as_str().unwrap_or(""),
                "img_width": p["width"].as_i64().unwrap_or(0),
                "img_height": p["height"].as_i64().unwrap_or(0),
                "img_size": p["size_kb"].as_f64().unwrap_or(0.0),
            })).collect::<Vec<_>>(),
            "option": option,
            "meta": { "app_meta": { "from": "create.dynamic.web", "mobi_app": "web" } },
            "upload_id": format!("{}_{}_{}", self_mid, timestamp, timestamp % 10000),
        });
        let headers = self.build_authed_headers().await;
        let json: Value = self
            .http
            .post(format!(
                "https://api.bilibili.com/x/dynamic/feed/create/dyn?csrf={}",
                urlencoding::encode(&csrf)
            ))
            .headers(headers)
            .json(&serde_json::json!({ "dyn_req": dyn_req, "csrf": csrf }))
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;
        let dyn_id = json["data"]["dyn_id_str"]
            .as_str()
            .filter(|s| !s.is_empty())
            .map(|s| s.to_string())
            .unwrap_or_else(|| json["data"]["dyn_id"].as_i64().unwrap_or(0).to_string());
        if dyn_id.is_empty() || dyn_id == "0" {
            return Err(NetError::Invalid("发布未返回动态 id".into()));
        }
        Ok(dyn_id)
    }

    pub async fn get_sub_replies(
        &self,
        aid: i64,
        root: i64,
        pn: i32,
        ps: i32,
    ) -> Result<ReplyPage, NetError> {
        self.get_sub_replies_typed(aid, 1, root, pn, ps).await
    }

    pub async fn get_sub_replies_typed(
        &self,
        aid: i64,
        reply_type: i32,
        root: i64,
        pn: i32,
        ps: i32,
    ) -> Result<ReplyPage, NetError> {
        let page_num = pn.max(1);
        let page_size = ps.clamp(5, 30);
        let url = format!(
            "https://api.bilibili.com/x/v2/reply/reply?type={}&oid={}&root={}&pn={}&ps={}",
            reply_type, aid, root, page_num, page_size
        );
        let headers = self.build_authed_headers().await;
        let json: Value = self.http.get(&url).headers(headers).send().await?.json().await?;
        check_api_code(&json)?;
        Ok(parse_sub_replies_page(&json, page_num, page_size))
    }

    /// Fetch UP space card info (avatar, sign, fans, attention, following state).
    pub async fn get_user_card(&self, mid: i64) -> Result<UserCardInfo, NetError> {
        let url = format!(
            "https://api.bilibili.com/x/web-interface/card?mid={}&photo=false",
            mid
        );
        let headers = self.build_authed_headers().await;
        let json: Value = self.http.get(&url).headers(headers).send().await?.json().await?;
        check_api_code(&json)?;
        Ok(parse_user_card_info(&json, mid))
    }

    /// Fetch UP space uploaded videos via official web space archives endpoint with WBI fallback.
    pub async fn get_user_videos(
        &self,
        mid: i64,
        pn: i32,
        ps: i32,
    ) -> Result<Vec<VideoCard>, NetError> {
        let page_num = pn.max(1);
        let page_size = ps.clamp(6, 30);
        let referer = format!("https://space.bilibili.com/{}/video", mid);

        // Primary: official web space archives endpoint (try authed headers first, then clean guest headers)
        let primary_url = format!(
            "https://api.bilibili.com/x/series/recArchivesByKeywords?mid={}&keywords=&ps={}&pn={}",
            mid, page_size, page_num
        );
        for attempt in 0..2 {
            let mut req = self.http.get(&primary_url);
            if attempt == 0 {
                req = req.headers(self.build_authed_headers().await);
            } else {
                req = req.header(USER_AGENT, DEFAULT_UA);
            }
            req = req.header(REFERER, &referer);
            if let Ok(resp) = req.send().await {
                if let Ok(json) = resp.json::<Value>().await {
                    if check_api_code(&json).is_ok() {
                        let vids = parse_series_space_videos(&json, mid);
                        if !vids.is_empty() || page_num > 1 {
                            return Ok(vids);
                        }
                    }
                }
            }
        }

        // Fallback: WBI space arc/search
        let mut params = BTreeMap::new();
        params.insert("mid".into(), mid.to_string());
        params.insert("pn".into(), page_num.to_string());
        params.insert("ps".into(), page_size.to_string());
        params.insert("order".into(), "pubdate".into());
        params.insert("tid".into(), "0".into());
        params.insert("platform".into(), "web".into());
        params.insert("web_location".into(), "1550101".into());

        let json = self
            .get_wbi_json_internal(
                "https://api.bilibili.com/x/space/wbi/arc/search",
                params,
                &referer,
                true,
            )
            .await?;
        Ok(parse_space_videos(&json))
    }

    /// Authoritative follow state toward `fid` (x/relation attribute:
    /// 2 = following, 6 = mutual; 0/1 = not following). Card/room
    /// relation_info fields are unreliable, so UI sync prefers this.
    pub async fn get_relation(&self, fid: i64) -> Result<RelationInfo, NetError> {
        if fid <= 0 {
            return Err(NetError::Invalid("fid 无效".into()));
        }
        let url = format!("https://api.bilibili.com/x/relation?fid={}", fid);
        let headers = self.build_authed_headers().await;
        let json: Value = self
            .http
            .get(&url)
            .headers(headers)
            .header(REFERER, format!("https://space.bilibili.com/{}", fid))
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;
        Ok(parse_relation(fid, &json))
    }

    /// Follow (act=1), unfollow (act=2), block (act=5), or unblock (act=6) a user.
    pub async fn modify_relation(&self, fid: i64, act: i32) -> Result<bool, NetError> {
        let csrf = self.require_csrf().await?;
        let safe_act = match act {
            1 | 2 | 5 | 6 => act,
            _ => return Err(NetError::Invalid("无效的关系操作类型".into())),
        };
        self.post_form_authed(
            "https://api.bilibili.com/x/relation/modify",
            &[
                ("fid", fid.to_string()),
                ("act", safe_act.to_string()),
                ("re_src", "11".to_string()),
                ("csrf", csrf),
            ],
        )
        .await?;
        Ok(true)
    }

    /// Fetch followings ("followings") or followers ("followers") list for a user.
    pub async fn get_relations(
        &self,
        mid: i64,
        kind: &str,
        pn: i32,
        ps: i32,
    ) -> Result<Vec<RelationUser>, NetError> {
        let target_mid = if mid > 0 {
            mid
        } else {
            self.session.read().await.mid
        };
        if target_mid <= 0 {
            return Err(NetError::Api {
                code: -101,
                message: "请先登录账号查看关注与粉丝列表".into(),
            });
        }
        let endpoint = if kind == "followers" {
            "followers"
        } else {
            "followings"
        };
        let url = format!(
            "https://api.bilibili.com/x/relation/{}?vmid={}&pn={}&ps={}&order=desc",
            endpoint,
            target_mid,
            pn.max(1),
            ps.clamp(10, 50)
        );
        let headers = self.build_authed_headers().await;
        let json: Value = self.http.get(&url).headers(headers).send().await?.json().await?;
        check_api_code(&json)?;
        Ok(parse_relation_users(&json))
    }

    /// Fetch unread message badge counts (reply, at, like, sys_msg).
    pub async fn get_unread_count(&self) -> Result<UnreadCount, NetError> {
        {
            let sess = self.session.read().await;
            if sess.sessdata.is_empty() {
                return Ok(UnreadCount::default());
            }
        }
        let headers = self.build_authed_headers().await;
        // Cache-buster: unread counts must reflect just-marked-read state
        // when returning home from the message center, never a stale copy.
        let ts = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_millis())
            .unwrap_or(0);
        let json: Value = self
            .http
            .get(format!("https://api.bilibili.com/x/msgfeed/unread?_={ts}"))
            .headers(headers.clone())
            .send()
            .await?
            .json()
            .await?;
        if check_api_code(&json).is_err() {
            return Ok(UnreadCount::default());
        }
        let mut count = parse_unread_count(&json);
        // msgfeed/unread has no private-message count; merge single_unread.
        let chat_url = format!("https://api.vc.bilibili.com/session_svr/v1/session_svr/single_unread?unread_type=0&show_unfollow_list=1&build=0&mobi_app=web&_={ts}");
        if let Ok(resp) = self.http.get(&chat_url).headers(headers).send().await {
            if let Ok(chat_json) = resp.json::<Value>().await {
                if check_api_code(&chat_json).is_ok() {
                    let d = &chat_json["data"];
                    count.chat = d["follow_unread"].as_i64().unwrap_or(0).max(0)
                        + d["unfollow_unread"].as_i64().unwrap_or(0).max(0);
                    count.total += count.chat;
                }
            }
        }
        Ok(count)
    }

    /// Delete a single video from watch history.
    pub async fn delete_history(&self, aid: i64) -> Result<bool, NetError> {
        let csrf = self.require_csrf().await?;
        self.post_form_authed(
            "https://api.bilibili.com/x/v2/history/delete",
            &[("kid", format!("archive_{}", aid)), ("csrf", csrf)],
        )
        .await?;
        Ok(true)
    }

    /// Remove a single video from watch-later list.
    pub async fn remove_watch_later(&self, aid: i64) -> Result<bool, NetError> {
        let csrf = self.require_csrf().await?;
        self.post_form_authed(
            "https://api.bilibili.com/x/v2/history/toview/del",
            &[("aid", aid.to_string()), ("csrf", csrf)],
        )
        .await?;
        Ok(true)
    }

    /// Report playback progress heartbeat (skipped automatically in incognito or guest mode).
    pub async fn report_heartbeat(
        &self,
        aid: i64,
        cid: i64,
        played_time_sec: i64,
    ) -> Result<bool, NetError> {
        if *self.incognito.read().await {
            return Ok(false);
        }
        let csrf = {
            let sess = self.session.read().await;
            if sess.sessdata.is_empty() || sess.bili_jct.is_empty() {
                return Ok(false);
            }
            sess.bili_jct.clone()
        };
        if aid <= 0 || cid <= 0 {
            return Ok(false);
        }
        let _ = self
            .post_form_authed(
                "https://api.bilibili.com/x/click-interface/web/heartbeat",
                &[
                    ("aid", aid.to_string()),
                    ("cid", cid.to_string()),
                    ("played_time", played_time_sec.max(0).to_string()),
                    ("type", "3".to_string()),
                    ("play_type", "0".to_string()),
                    ("csrf", csrf),
                ],
            )
            .await;
        Ok(true)
    }

    /// Fetch official Bilibili message center feeds: "reply", "at", "like", "fans", or "sys".
    pub async fn get_message_feed(&self, kind: &str) -> Result<Vec<MessageItem>, NetError> {
        Ok(self.get_message_feed_paged(kind, 0, 0, 1, 20).await?.items)
    }

    /// Cursor/page-based message center feeds: "reply", "at", "like", "fans", or "sys".
    pub async fn get_message_feed_paged(
        &self,
        kind: &str,
        cursor_id: i64,
        cursor_time: i64,
        page: i32,
        ps: i32,
    ) -> Result<MessageFeedPage, NetError> {
        {
            let sess = self.session.read().await;
            if sess.sessdata.is_empty() {
                return Err(NetError::Api {
                    code: -101,
                    message: "请先登录账号查看消息通知".into(),
                });
            }
        }
        let page_num = page.max(1);
        let page_size = ps.clamp(10, 50);
        if kind == "fans" {
            // 新增粉丝: newest followers first (relation list by follow time).
            let fans = self.get_relations(0, "followers", page_num, page_size).await?;
            let count = fans.len();
            let items = fans
                .into_iter()
                .map(|u| MessageItem {
                    id: u.mid,
                    kind: "fans".into(),
                    sender_mid: u.mid,
                    sender_name: u.uname,
                    sender_avatar: u.face,
                    content: "关注了你".into(),
                    target_title: u.sign,
                    bvid: String::new(),
                    dynamic_id: String::new(),
                    uri: String::new(),
                    time_sec: u.mtime,
                })
                .collect();
            return Ok(MessageFeedPage {
                items,
                cursor_id: 0,
                cursor_time: 0,
                next_page: page_num + 1,
                is_end: count < page_size as usize,
            });
        }
        let headers = self.build_authed_headers().await;
        let mut url = match kind {
            "at" => "https://api.bilibili.com/x/msgfeed/at?build=0&mobi_app=web".to_string(),
            "like" => "https://api.bilibili.com/x/msgfeed/like?build=0&mobi_app=web".to_string(),
            "sys" => format!(
                "https://message.bilibili.com/x/sys-msg/query_user_notify?page_size={}&build=0&mobi_app=web",
                page_size
            ),
            _ => "https://api.bilibili.com/x/msgfeed/reply?build=0&mobi_app=web".to_string(),
        };
        if cursor_id > 0 {
            match kind {
                "at" => url.push_str(&format!("&id={}&at_time={}", cursor_id, cursor_time)),
                "like" => url.push_str(&format!("&id={}&like_time={}", cursor_id, cursor_time)),
                "sys" => url.push_str(&format!("&cursor={}", cursor_id)),
                _ => url.push_str(&format!("&id={}&reply_time={}", cursor_id, cursor_time)),
            }
        }
        let json: Value = self
            .http
            .get(&url)
            .headers(headers)
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;

        let mut out = Vec::new();
        if kind == "sys" {
            let list = json["data"]["system_notify_list"]
                .as_array()
                .cloned()
                .unwrap_or_default();
            let mut last_cursor = 0i64;
            for item in &list {
                let id = item["id"].as_i64().unwrap_or(0);
                let cur = item["cursor"].as_i64().unwrap_or(id);
                if cur > 0 {
                    last_cursor = cur;
                }
                let title = item["title"].as_str().unwrap_or("系统通知").to_string();
                let content = item["content"].as_str().unwrap_or("").to_string();
                out.push(MessageItem {
                    id,
                    kind: "sys".into(),
                    sender_mid: 0,
                    sender_name: "哔哩哔哩系统通知".into(),
                    sender_avatar: String::new(),
                    content: if content.is_empty() { title.clone() } else { content },
                    target_title: title,
                    bvid: String::new(),
                    dynamic_id: String::new(),
                    uri: item["link"].as_str().unwrap_or("").to_string(),
                    time_sec: item["time_at"].as_i64().unwrap_or(0),
                });
            }
            let is_end = list.len() < page_size as usize || last_cursor <= 0 || last_cursor == cursor_id;
            return Ok(MessageFeedPage {
                items: out,
                cursor_id: last_cursor,
                cursor_time: 0,
                next_page: page_num + 1,
                is_end,
            });
        }

        let arr = if kind == "like" {
            json["data"]["total"]["items"]
                .as_array()
                .or_else(|| json["data"]["latest"]["items"].as_array())
        } else {
            json["data"]["items"].as_array()
        };

        let mut last_id = 0i64;
        let mut last_time = 0i64;
        if let Some(items) = arr {
            for entry in items {
                let sender_mid = if kind == "like" {
                    entry["users"]
                        .as_array()
                        .and_then(|u| u.first())
                        .and_then(|u| u["mid"].as_i64())
                        .unwrap_or(0)
                } else {
                    entry["user"]["mid"].as_i64().unwrap_or(0)
                };
                let (sender_name, sender_avatar) = if kind == "like" {
                    let users = entry["users"].as_array();
                    let first = users.and_then(|u| u.first());
                    let base_name = first
                        .and_then(|u| u["nickname"].as_str())
                        .unwrap_or("B站用户");
                    let cnt = entry["counts"].as_i64().unwrap_or(1);
                    let display = if cnt > 1 {
                        format!("{} 等 {} 人赞了你", base_name, cnt)
                    } else {
                        format!("{} 赞了你", base_name)
                    };
                    let av = first
                        .and_then(|u| u["avatar"].as_str())
                        .map(normalize_url)
                        .unwrap_or_default();
                    (display, av)
                } else {
                    let name = entry["user"]["nickname"].as_str().unwrap_or("B站用户").to_string();
                    let av = normalize_url(entry["user"]["avatar"].as_str().unwrap_or(""));
                    (name, av)
                };

                let detail = &entry["item"];
                let target_title = detail["title"].as_str().unwrap_or("").to_string();
                let content = detail["source_content"]
                    .as_str()
                    .filter(|s| !s.is_empty())
                    .or_else(|| detail["title"].as_str())
                    .unwrap_or(if kind == "like" { "赞了你的评论或动态" } else { "" })
                    .to_string();
                let uri = detail["uri"].as_str().unwrap_or("");
                let bvid = extract_bvid_from_str(uri).unwrap_or_default();
                let time_sec = entry["reply_time"]
                    .as_i64()
                    .or_else(|| entry["at_time"].as_i64())
                    .or_else(|| entry["like_time"].as_i64())
                    .unwrap_or(0);
                let id = entry["id"].as_i64().unwrap_or(0);
                if id > 0 {
                    last_id = id;
                    last_time = time_sec;
                }

                out.push(MessageItem {
                    id,
                    kind: kind.to_string(),
                    sender_mid,
                    sender_name,
                    sender_avatar,
                    content,
                    target_title,
                    bvid,
                    dynamic_id: extract_dynamic_id_from_str(uri),
                    uri: uri.to_string(),
                    time_sec,
                });
            }
        }
        let cursor_obj = if kind == "like" {
            if json["data"]["total"]["cursor"].is_object() {
                &json["data"]["total"]["cursor"]
            } else {
                &json["data"]["cursor"]
            }
        } else {
            &json["data"]["cursor"]
        };
        let next_cursor_id = cursor_obj["id"].as_i64().unwrap_or(last_id);
        let next_cursor_time = cursor_obj["time"].as_i64().unwrap_or(last_time);
        let is_end = cursor_obj["is_end"].as_bool().unwrap_or(out.is_empty())
            || next_cursor_id <= 0
            || (next_cursor_id == cursor_id && next_cursor_time == cursor_time);
        Ok(MessageFeedPage {
            items: out,
            cursor_id: next_cursor_id,
            cursor_time: next_cursor_time,
            next_page: page_num + 1,
            is_end,
        })
    }

    /// Private-message session list (official 消息 page): system sessions,
    /// fans groups and user conversations, folded like the official client.
    pub async fn get_message_sessions(&self) -> Result<Vec<MessageSession>, NetError> {
        Ok(self.get_message_sessions_paged(0, 50).await?.items)
    }

    /// Cursor-based private-message session list using `end_ts` (microseconds or server session_ts).
    pub async fn get_message_sessions_paged(
        &self,
        end_ts: i64,
        size: i32,
    ) -> Result<MessageSessionPage, NetError> {
        {
            let sess = self.session.read().await;
            if sess.sessdata.is_empty() {
                return Err(NetError::Api {
                    code: -101,
                    message: "请先登录账号查看消息".into(),
                });
            }
        }
        let page_size = size.clamp(10, 50);
        let headers = self.build_authed_headers().await;
        let mut url = format!(
            "https://api.vc.bilibili.com/session_svr/v1/session_svr/get_sessions?session_type=4&group_fold=1&unfollow_fold=1&sort_rule=2&size={}&build=0&mobi_app=web",
            page_size
        );
        if end_ts > 0 {
            url.push_str(&format!("&end_ts={}", end_ts));
        }
        let json: Value = self
            .http
            .get(&url)
            .headers(headers.clone())
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;
        let raw_list = json["data"]["session_list"].as_array();
        let next_end_ts = raw_list
            .and_then(|arr| arr.last())
            .map(|e| {
                e["session_ts"]
                    .as_i64()
                    .filter(|&ts| ts > 0)
                    .or_else(|| e["last_msg"]["timestamp"].as_i64())
                    .unwrap_or(0)
            })
            .unwrap_or(0);
        let has_more = json["data"]["has_more"].as_i64().unwrap_or(0) == 1
            && next_end_ts > 0
            && next_end_ts != end_ts;
        let mut sessions = parse_message_sessions(&json);
        // Normal user sessions carry no name/face; batch-fill via user cards.
        let uids: Vec<String> = sessions
            .iter()
            .filter(|s| s.name.is_empty() && s.talker_id > 0)
            .map(|s| s.talker_id.to_string())
            .collect();
        if !uids.is_empty() {
            let cards_url = format!(
                "https://api.vc.bilibili.com/account/v1/user/cards?uids={}",
                uids.join(",")
            );
            if let Ok(resp) = self.http.get(cards_url).headers(headers).send().await {
                if let Ok(cards) = resp.json::<Value>().await {
                    apply_user_cards(&mut sessions, &cards);
                }
            }
        }
        for s in sessions.iter_mut() {
            if s.name.is_empty() {
                s.name = format!("用户{}", s.talker_id);
            }
        }
        Ok(MessageSessionPage {
            items: sessions,
            next_end_ts,
            has_more,
        })
    }

    /// Private-message history for one session (user or fans group),
    /// oldest-first for bubble rendering. Opening the newest page marks
    /// the session read (update_ack, best-effort like the official client).
    pub async fn get_session_msgs(
        &self,
        talker_id: i64,
        session_type: i64,
        end_seqno: i64,
    ) -> Result<Vec<PrivateMessage>, NetError> {
        let (self_mid, csrf) = {
            let sess = self.session.read().await;
            if sess.sessdata.is_empty() {
                return Err(NetError::Api {
                    code: -101,
                    message: "请先登录账号查看私信".into(),
                });
            }
            (sess.mid, sess.bili_jct.clone())
        };
        let mut url = format!(
            "https://api.vc.bilibili.com/svr_sync/v1/svr_sync/fetch_session_msgs?talker_id={}&session_type={}&size=50&sender_device_id=1&build=0&mobi_app=web",
            talker_id,
            if session_type == 2 { 2 } else { 1 }
        );
        if end_seqno > 0 {
            url.push_str(&format!("&end_seqno={}", end_seqno));
        }
        let headers = self.build_authed_headers().await;
        let json: Value = self
            .http
            .get(&url)
            .headers(headers.clone())
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;
        let mut msgs = parse_session_msgs(&json, self_mid);
        // Fans-group senders carry no name/face; batch-fill via user cards.
        let uids: Vec<String> = msgs
            .iter()
            .filter(|m| m.sender_name.is_empty() && !m.is_self && m.sender_uid > 0)
            .map(|m| m.sender_uid.to_string())
            .collect::<std::collections::HashSet<_>>()
            .into_iter()
            .collect();
        if !uids.is_empty() {
            let cards_url = format!(
                "https://api.vc.bilibili.com/account/v1/user/cards?uids={}",
                uids.join(",")
            );
            if let Ok(resp) = self.http.get(cards_url).headers(headers).send().await {
                if let Ok(cards) = resp.json::<Value>().await {
                    if let Some(arr) = cards["data"].as_array() {
                        for card in arr {
                            let mid = card["mid"].as_i64().unwrap_or(0);
                            for m in msgs.iter_mut().filter(|m| m.sender_uid == mid) {
                                m.sender_name =
                                    card["name"].as_str().unwrap_or("").to_string();
                                m.sender_face =
                                    normalize_url(card["face"].as_str().unwrap_or(""));
                            }
                        }
                    }
                }
            }
        }
        if end_seqno <= 0 && !csrf.is_empty() {
            if let Some(max_seqno) = msgs.iter().map(|m| m.seqno).max() {
                let _ = self
                    .post_form_authed(
                        "https://api.vc.bilibili.com/session_svr/v1/session_svr/update_ack",
                        &[
                            ("talker_id", talker_id.to_string()),
                            ("session_type", if session_type == 2 { "2".into() } else { "1".into() }),
                            ("ack_seqno", max_seqno.to_string()),
                            ("csrf", csrf.clone()),
                            ("csrf_token", csrf),
                            ("build", "0".into()),
                            ("mobi_app", "web".into()),
                        ],
                    )
                    .await;
            }
        }
        Ok(msgs)
    }

    /// Send a text private message (web_im send_msg). receiver_type:
    /// 1 = user, 2 = fans group.
    pub async fn send_private_message(
        &self,
        receiver_id: i64,
        receiver_type: i64,
        text: &str,
    ) -> Result<bool, NetError> {
        let text = text.trim();
        if text.is_empty() || receiver_id <= 0 {
            return Err(NetError::Api {
                code: -400,
                message: "消息内容不能为空".into(),
            });
        }
        let csrf = self.require_csrf().await?;
        let self_mid = self.session.read().await.mid;
        let timestamp = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_secs() as i64)
            .unwrap_or(0);
        let content = serde_json::json!({ "content": text }).to_string();
        self.post_form_authed(
            "https://api.vc.bilibili.com/web_im/v1/web_im/send_msg",
            &[
                ("msg[sender_uid]", self_mid.to_string()),
                ("msg[receiver_id]", receiver_id.to_string()),
                ("msg[receiver_type]", if receiver_type == 2 { "2".into() } else { "1".into() }),
                ("msg[msg_type]", "1".into()),
                ("msg[msg_status]", "0".into()),
                ("msg[dev_id]", dev_uuid()),
                ("msg[timestamp]", timestamp.to_string()),
                ("msg[new_face_version]", "1".into()),
                ("msg[content]", content),
                ("csrf", csrf.clone()),
                ("csrf_token", csrf),
                ("build", "0".into()),
                ("mobi_app", "web".into()),
            ],
        )
        .await?;
        Ok(true)
    }

    /// Fetch BilibiliSponsorBlock segments for auto-skipping sponsor/intro/outro.
    pub async fn get_sponsor_segments(&self, bvid: &str) -> Result<Vec<SponsorSegment>, NetError> {
        let base_api = self.sponsor_block_api.read().await.clone();
        let url = format!(
            "{}?videoID={}",
            base_api,
            urlencoding::encode(bvid.trim())
        );
        let resp = self.http.get(&url).send().await?;
        if resp.status().as_u16() == 404 {
            return Ok(Vec::new());
        }
        if !resp.status().is_success() {
            return Ok(Vec::new());
        }
        let arr: Value = resp.json().await.unwrap_or(Value::Array(Vec::new()));
        let segments = arr
            .as_array()
            .map(|list| {
                list.iter()
                    .filter_map(|item| {
                        let seg = item["segment"].as_array()?;
                        let start = seg.first()?.as_f64()?;
                        let end = seg.get(1)?.as_f64()?;
                        Some(SponsorSegment {
                            category: item["category"].as_str().unwrap_or("sponsor").to_string(),
                            start_sec: start,
                            end_sec: end,
                            uuid: item["UUID"].as_str().unwrap_or("").to_string(),
                        })
                    })
                    .collect()
            })
            .unwrap_or_default();
        Ok(segments)
    }

    /// QR login step 1. HD/TV show an app auth_code QR (signed with
    /// their own client identity, like the original HD/TV clients);
    /// "web" keeps the passport web qrcode_key flow.
    pub async fn qr_generate(&self, flavor: &str) -> Result<QrCodeInfo, NetError> {
        if let Some(id) = ClientIdentity::for_flavor(flavor) {
            let session = self.session.read().await.clone();
            let buvid = self.ensure_device_buvid(&session).await;
            let form = app_sign(vec![
                ("local_id".into(), "0".into()),
                ("mobi_app".into(), id.mobi_app.into()),
            ], id.appkey, id.appsec);
            let json: Value = self.http
                .post("https://passport.bilibili.com/x/passport-tv-login/qrcode/auth_code")
                .headers(id.headers(&buvid, None))
                .form(&form).send().await?.json().await?;
            check_api_code(&json)?;
            let auth_code = json["data"]["auth_code"].as_str().unwrap_or("").to_string();
            let url = json["data"]["url"].as_str().unwrap_or("").to_string();
            if auth_code.is_empty() || url.is_empty() {
                return Err(NetError::Invalid("获取登录二维码失败：未拿到 auth_code".into()));
            }
            return Ok(QrCodeInfo {
                url,
                qrcode_key: auth_code.clone(),
                auth_code,
                flavor: id.name.into(),
            });
        }
        let headers = self.build_headers().await;
        let json: Value = self
            .http
            .get("https://passport.bilibili.com/x/passport-login/web/qrcode/generate")
            .headers(headers)
            .send()
            .await?
            .json()
            .await?;
        check_api_code(&json)?;
        Ok(QrCodeInfo {
            url: json["data"]["url"].as_str().unwrap_or("").to_string(),
            qrcode_key: json["data"]["qrcode_key"].as_str().unwrap_or("").to_string(),
            auth_code: String::new(),
            flavor: "web".into(),
        })
    }

    /// QR login step 2: poll. App flavors poll passport-tv-login with
    /// their own identity signature and receive access_token +
    /// refresh_token + cookie_info; web polls the web endpoint.
    pub async fn qr_poll(&self, key: &str, flavor: &str) -> Result<QrPollResult, NetError> {
        if let Some(id) = ClientIdentity::for_flavor(flavor) {
            let session = self.session.read().await.clone();
            let buvid = self.ensure_device_buvid(&session).await;
            let form = app_sign(vec![
                ("auth_code".into(), key.to_string()),
                ("local_id".into(), "0".into()),
            ], id.appkey, id.appsec);
            let json: Value = self.http
                .post("https://passport.bilibili.com/x/passport-tv-login/qrcode/poll")
                .headers(id.headers(&buvid, None))
                .form(&form).send().await?.json().await?;
            let code = json["code"].as_i64().unwrap_or(-1);
            let message = json["message"].as_str().unwrap_or("").to_string();
            if code != 0 {
                return Ok(QrPollResult { code, message, logged_in: false, session: None });
            }
            let prev = self.session.read().await.clone();
            let mut session = session_from_token_data(&json["data"], &prev);
            session.access_token_flavor = id.name.to_string();
            self.set_session(session.clone()).await;
            if let Ok(full) = self.refresh_profile().await {
                if full.mid > 0 {
                    session = full;
                }
            }
            return Ok(QrPollResult { code, message, logged_in: true, session: Some(session) });
        }
        self.qr_poll_web(key).await
    }

    async fn qr_poll_web(&self, qrcode_key: &str) -> Result<QrPollResult, NetError> {
        let url = format!(
            "https://passport.bilibili.com/x/passport-login/web/qrcode/poll?qrcode_key={}",
            urlencoding::encode(qrcode_key)
        );
        let headers = self.build_headers().await;
        let resp = self.http.get(&url).headers(headers).send().await?;

        let mut sessdata = String::new();
        let mut bili_jct = String::new();
        let mut dede_userid = String::new();
        for val in resp.headers().get_all("set-cookie") {
            if let Ok(s) = val.to_str() {
                if let Some(v) = extract_cookie_val(s, "SESSDATA") {
                    sessdata = v;
                }
                if let Some(v) = extract_cookie_val(s, "bili_jct") {
                    bili_jct = v;
                }
                if let Some(v) = extract_cookie_val(s, "DedeUserID") {
                    dede_userid = v;
                }
            }
        }

        let json: Value = resp.json().await?;
        check_api_code(&json)?;
        let code = json["data"]["code"].as_i64().unwrap_or(-1);
        let message = json["data"]["message"].as_str().unwrap_or("").to_string();

        if code == 0 && sessdata.is_empty() {
            if let Some(cb_url) = json["data"]["url"].as_str() {
                if let Some(v) = extract_query_param(cb_url, "SESSDATA") {
                    sessdata = v;
                }
                if bili_jct.is_empty() {
                    if let Some(v) = extract_query_param(cb_url, "bili_jct") {
                        bili_jct = v;
                    }
                }
                if dede_userid.is_empty() {
                    if let Some(v) = extract_query_param(cb_url, "DedeUserID") {
                        dede_userid = v;
                    }
                }
            }
        }

        if code == 0 && !sessdata.is_empty() {
            let prev = self.session.read().await.clone();
            let mid = dede_userid.parse::<i64>().unwrap_or(0);
            let same = prev.mid == mid && mid > 0;
            let mut session = AccountSession {
                mid,
                uname: format!("UID {}", mid),
                sessdata,
                bili_jct,
                dede_userid,
                buvid3: prev.buvid3.clone(),
                buvid: prev.buvid.clone(),
                access_token: if same { prev.access_token.clone() } else { String::new() },
                access_token_flavor: if same { prev.access_token_flavor.clone() } else { String::new() },
                refresh_token: if same { prev.refresh_token.clone() } else { String::new() },
                app_access_token: if same { prev.app_access_token.clone() } else { String::new() },
                app_refresh_token: if same { prev.app_refresh_token.clone() } else { String::new() },
                ..Default::default()
            };
            self.set_session(session.clone()).await;
            if let Ok(full) = self.refresh_profile().await {
                if full.mid > 0 {
                    session = full;
                }
            }
            return Ok(QrPollResult {
                code,
                message,
                logged_in: true,
                session: Some(session),
            });
        }

        Ok(QrPollResult {
            code,
            message,
            logged_in: false,
            session: None,
        })
    }

    /// Refresh logged-in user's real uname, face, level, coins, exp, and nav/stat (dynamic, following, follower).
    pub async fn refresh_profile(&self) -> Result<AccountSession, NetError> {
        let mut session = self.session.read().await.clone();
        if session.sessdata.is_empty() {
            return Ok(session);
        }
        let mut headers = HeaderMap::new();
        headers.insert(USER_AGENT, HeaderValue::from_static(DEFAULT_UA));
        headers.insert(REFERER, HeaderValue::from_static(DEFAULT_REFERER));
        let ck = session.cookie_header(false);
        if let Ok(hv) = HeaderValue::from_str(&ck) {
            headers.insert(COOKIE, hv);
        }
        let json: Value = self
            .http
            .get("https://api.bilibili.com/x/web-interface/nav")
            .headers(headers.clone())
            .send()
            .await?
            .json()
            .await?;
        if json["code"].as_i64().unwrap_or(-1) == 0 {
            let d = &json["data"];
            if let Some(m) = d["mid"].as_i64() {
                if m > 0 { session.mid = m; }
            }
            if let Some(u) = d["uname"].as_str() {
                if !u.is_empty() { session.uname = u.to_string(); }
            }
            if let Some(f) = d["face"].as_str() {
                if !f.is_empty() { session.face = normalize_url(f); }
            }
            if let Some(money) = d["money"].as_f64() {
                session.coins = money;
            }
            if let Some(bcoin) = d["wallet"]["bcoin_balance"].as_f64() {
                session.bcoin = bcoin;
            }
            session.senior_member = d["is_senior_member"].as_bool().unwrap_or(false);
            let lvl = &d["level_info"];
            if let Some(cl) = lvl["current_level"].as_i64() {
                if cl > 0 {
                    session.level = cl as i32;
                }
            }
            if let Some(ce) = lvl["current_exp"].as_i64() {
                if ce > 0 {
                    session.current_exp = ce;
                }
            }
            session.next_exp = lvl["next_exp"]
                .as_i64()
                .filter(|&v| v > 0)
                .unwrap_or(session.current_exp);
        }

        if let Ok(resp) = self
            .http
            .get("https://api.bilibili.com/x/web-interface/nav/stat")
            .headers(headers.clone())
            .send()
            .await
        {
            if let Ok(st) = resp.json::<Value>().await {
                if st["code"].as_i64().unwrap_or(-1) == 0 {
                    let sd = &st["data"];
                    session.following = sd["following"].as_i64().unwrap_or(session.following);
                    session.follower = sd["follower"].as_i64().unwrap_or(session.follower);
                    session.dynamic_count = sd["dynamic_count"].as_i64().unwrap_or(session.dynamic_count);
                }
            }
        }
        // Best-effort real account birthday for official birthday splash easter eggs.
        if let Ok(resp) = self
            .http
            .get("https://api.bilibili.com/x/member/web/account")
            .headers(headers)
            .send()
            .await
        {
            if let Ok(acc) = resp.json::<Value>().await {
                if acc["code"].as_i64().unwrap_or(-1) == 0 {
                    let bday = acc["data"]["birthday"].as_str().unwrap_or("");
                    let norm = normalize_birthday_mmdd(bday);
                    if !norm.is_empty() {
                        session.birthday = norm;
                    }
                }
            }
        }
        self.set_session(session.clone()).await;
        Ok(session)
    }

    /// Fetch official brand/event/birthday splash screens (anti-ad filtered, expiry-checked).
    pub async fn get_splash_bundle(&self, width: i32, height: i32) -> Result<SplashBundle, NetError> {
        let w = if width > 0 { width } else { 1080 };
        let h = if height > 0 { height } else { 2400 };
        let session = self.session.read().await.clone();
        let user_birthday = {
            let norm = normalize_birthday_mmdd(&session.birthday);
            if norm.is_empty() { None } else { Some(norm) }
        };
        let birth_param = user_birthday.as_deref().unwrap_or("0101").to_string();

        let brand_params = app_sign(
            vec![
                ("mobi_app".into(), "android".into()),
                ("platform".into(), "android".into()),
                ("build".into(), "7800300".into()),
                ("screen_width".into(), w.to_string()),
                ("screen_height".into(), h.to_string()),
            ],
            ANDROID_IDENTITY.appkey,
            ANDROID_IDENTITY.appsec,
        );
        let brand_qs = brand_params
            .iter()
            .map(|(k, v)| format!("{}={}", form_urlencode(k), form_urlencode(v)))
            .collect::<Vec<_>>()
            .join("&");
        let brand_url = format!("https://app.bilibili.com/x/v2/splash/brand/list?{brand_qs}");

        let splash_params = app_sign(
            vec![
                ("mobi_app".into(), "android".into()),
                ("platform".into(), "android".into()),
                ("build".into(), "7800300".into()),
                ("width".into(), w.to_string()),
                ("height".into(), h.to_string()),
                ("birth".into(), birth_param),
            ],
            ANDROID_IDENTITY.appkey,
            ANDROID_IDENTITY.appsec,
        );
        let splash_qs = splash_params
            .iter()
            .map(|(k, v)| format!("{}={}", form_urlencode(k), form_urlencode(v)))
            .collect::<Vec<_>>()
            .join("&");
        let splash_url = format!("https://app.bilibili.com/x/v2/splash/list?{splash_qs}");

        let headers = ANDROID_IDENTITY.headers(&session.buvid, None);
        let timeout = Duration::from_secs(8);

        let brand_fut = async {
            let resp = self
                .http
                .get(&brand_url)
                .headers(headers.clone())
                .timeout(timeout)
                .send()
                .await?;
            let json: Value = resp.json().await?;
            let code = json["code"].as_i64().unwrap_or(-1);
            if code != 0 {
                return Err(NetError::Api {
                    code,
                    message: json["message"].as_str().unwrap_or("brand splash error").to_string(),
                });
            }
            Ok(json)
        };

        let splash_fut = async {
            let resp = self
                .http
                .get(&splash_url)
                .headers(headers.clone())
                .timeout(timeout)
                .send()
                .await?;
            let json: Value = resp.json().await?;
            let code = json["code"].as_i64().unwrap_or(-1);
            if code != 0 {
                return Err(NetError::Api {
                    code,
                    message: json["message"].as_str().unwrap_or("splash list error").to_string(),
                });
            }
            Ok(json)
        };

        let (brand_res, splash_res) = tokio::join!(brand_fut, splash_fut);
        let brand_ok = brand_res.as_ref().ok();
        let splash_ok = splash_res.as_ref().ok();
        if brand_ok.is_none() && splash_ok.is_none() {
            return Err(brand_res
                .err()
                .or_else(|| splash_res.err())
                .unwrap_or_else(|| NetError::Invalid("开屏接口均不可用".into())));
        }

        let now_dur = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default();
        let now_sec = now_dur.as_secs() as i64;
        let today = beijing_mmdd(now_sec);
        let roll = next_splash_roll(now_dur.as_nanos() as u64);

        Ok(parse_splash_bundle(
            brand_ok,
            splash_ok,
            now_sec,
            user_birthday.as_deref(),
            &today,
            roll,
        ))
    }

    /// Authorize another device's QR login using current session.
    ///
    /// Original-client auth model (ported as a whole, not one call):
    /// every client flavor has its own appkey/appsec + mobi_app +
    /// app-key header + BiliDroid UA, and an access_token is bound to
    /// the appkey that issued it. A TV/HD credential therefore cannot
    /// authorize a web QR: signing web/qrcode/confirm with the
    /// android appkey but a TV-issued token returns -663 鉴权失败
    /// (owner device-verified 2026-12-28).
    ///
    /// - auth_code (HD/TV QR): passport-tv-login/h5/qrcode/confirm
    ///   with web cookie + csrf (= bili_jct).
    /// - qrcode_key (web QR): needs the mobile-app credential
    ///   (mobi_app=android). Go holds web cookies, so exchange them
    ///   for an android-bound access_token (auth_code signed with the
    ///   android identity + h5 confirm + poll), validate/refresh it
    ///   via oauth2/info + oauth2/refresh_token, then
    ///   check -> scene -> confirm signed with the android identity.
    pub async fn confirm_qr_login(&self, qr_input: &str) -> Result<String, NetError> {
        self.confirm_qr_login_env(qr_input, false).await
    }

    /// `public_env`: user picked 公共环境 on the confirm page (one-day
    /// validity) vs 安全环境. Only the web qrcode_key path carries an
    /// env_key; the HD/TV auth_code h5 confirm has no environment
    /// parameter (device session lifetime decides), so it is ignored
    /// there and the UI says so.
    pub async fn confirm_qr_login_env(
        &self, qr_input: &str, public_env: bool,
    ) -> Result<String, NetError> {
        let session = self.session.read().await.clone();
        if session.sessdata.is_empty() || session.bili_jct.is_empty() {
            return Err(NetError::Api {
                code: -101,
                message: "请先在本机登录账号后再扫码授权其他设备".to_string(),
            });
        }
        let trimmed = qr_input.trim();
        let auth_code = extract_query_param(trimmed, "auth_code");
        let qrcode_key = extract_query_param(trimmed, "qrcode_key");
        if auth_code.is_none() && qrcode_key.is_none() && trimmed.is_empty() {
            return Err(NetError::Invalid("无效的二维码内容".to_string()));
        }

        if let Some(code) = auth_code {
            let json = self.tv_h5_confirm(&code, &session).await?;
            check_api_code(&json)?;
            return Ok("已成功授权对方设备登录".to_string());
        }

        let qrcode_key = qrcode_key.unwrap_or_else(|| trimmed.to_string());
        let mut last_err: Option<NetError> = None;
        for attempt in 0..2 {
            let token = self.ensure_app_access_token(attempt > 0).await?;
            // Exchange may have rotated cookies; confirm must use the
            // freshest csrf paired with this credential.
            let session = self.session.read().await.clone();
            match self.web_qr_confirm_signed(&qrcode_key, &session, &token, public_env).await {
                Ok(()) => return Ok("已成功授权对方设备登录".to_string()),
                Err(e) => {
                    let auth_failed = should_retry_qr_confirm_with_fresh_app_token(&e);
                    last_err = Some(e);
                    if attempt == 0 && auth_failed {
                        // Stored app credential is stale/revoked or was
                        // issued under another appkey: drop it and
                        // re-exchange a fresh android-bound one.
                        let mut cleared = self.session.read().await.clone();
                        cleared.app_access_token.clear();
                        cleared.app_refresh_token.clear();
                        self.set_session(cleared).await;
                        continue;
                    }
                    break;
                }
            }
        }
        Err(last_err.unwrap_or_else(|| NetError::Invalid("授权失败".to_string())))
    }

    async fn web_qr_confirm_signed(
        &self, qrcode_key: &str, session: &AccountSession, access_token: &str,
        public_env: bool,
    ) -> Result<(), NetError> {
        let id = &ANDROID_IDENTITY;
        let buvid = self.ensure_device_buvid(session).await;
        let headers = id.headers(&buvid, Some(session));
        // 1) check: mark scanned by this account (signed). Errors are
        // propagated: silently ignoring them masked the -663 root.
        let check_params = app_sign(vec![
            ("access_key".into(), access_token.into()),
            ("csrf".into(), session.bili_jct.clone()),
            ("qrcode_key".into(), qrcode_key.into()),
        ], id.appkey, id.appsec);
        let check_json: Value = self.http
            .get("https://passport.bilibili.com/x/passport-login/web/qrcode/check")
            .headers(headers.clone()).query(&check_params)
            .send().await?.json().await?;
        check_api_code(&check_json)?;
        // 2) scene: login environment selection (signed).
        let scene_params = app_sign(vec![
            ("access_key".into(), access_token.into()),
            ("csrf".into(), session.bili_jct.clone()),
            ("qrcode_key".into(), qrcode_key.into()),
        ], id.appkey, id.appsec);
        let mut transient = "false".to_string();
        let mut env_key = String::new();
        if let Ok(resp) = self.http
            .get("https://passport.bilibili.com/x/passport-login/web/qrcode/scene")
            .headers(headers.clone()).query(&scene_params).send().await {
            if let Ok(scene_json) = resp.json::<Value>().await {
                if scene_json["code"].as_i64().unwrap_or(0) == 86038 {
                    return Err(NetError::Api { code: 86038, message: "二维码已失效，请刷新后重试".into() });
                }
                let data = &scene_json["data"];
                if let Some(t) = data["transient"].as_bool() {
                    transient = t.to_string();
                }
                if let Some(list) = data["env_show_list"].as_array() {
                    // 用户在确认页选的环境决定 env_key：公共 vs 安全，
                    // 找不到对应项才回退安全/首项，不假装生效。
                    let pick = list.iter().find(|e| {
                        let n = e["name"].as_str().unwrap_or("");
                        if public_env {
                            n.contains("公共") || n.to_lowercase().contains("public")
                        } else {
                            n.contains("安全") || n.to_lowercase().contains("secure")
                        }
                    }).or_else(|| list.iter().find(|e| {
                        let n = e["name"].as_str().unwrap_or("");
                        n.contains("安全") || n.to_lowercase().contains("secure")
                    })).or_else(|| list.first());
                    if let Some(e) = pick {
                        for k in ["env_key", "key", "id", "value"] {
                            if let Some(v) = e[k].as_str() { env_key = v.to_string(); break; }
                            if let Some(v) = e[k].as_i64() { env_key = v.to_string(); break; }
                        }
                    }
                }
            }
        }
        // 3) confirm (signed; empty env/verify fields stay in the
        // signature as key=, which the server requires).
        let form = app_sign(vec![
            ("access_key".into(), access_token.into()),
            ("csrf".into(), session.bili_jct.clone()),
            ("env_key".into(), env_key),
            ("qrcode_key".into(), qrcode_key.into()),
            ("transient".into(), transient),
            ("verify_code".into(), String::new()),
            ("verify_key".into(), String::new()),
            ("verify_type".into(), String::new()),
        ], id.appkey, id.appsec);
        let json: Value = self.http
            .post("https://passport.bilibili.com/x/passport-login/web/qrcode/confirm")
            .headers(headers).form(&form)
            .send().await?.json().await?;
        check_api_code(&json)
    }

    /// h5 confirm of an auth_code with web cookie + csrf. Authorizes
    /// the HD/TV device that generated the code; with a self-generated
    /// code it is also the cookie -> access_token exchange step.
    async fn tv_h5_confirm(&self, auth_code: &str, session: &AccountSession) -> Result<Value, NetError> {
        let mut headers = HeaderMap::new();
        headers.insert(USER_AGENT, HeaderValue::from_static(
            "Mozilla/5.0 (X11; Linux x86_64; rv:38.0) Gecko/20100101 Firefox/38.0 Iceweasel/38.2.1 BiliApp"));
        headers.insert(REFERER, HeaderValue::from_static(
            "https://passport.bilibili.com/x/passport-tv-login/h5/qrcode/auth"));
        let cookie = session.cookie_header(false);
        if let Ok(hv) = HeaderValue::from_str(&cookie) {
            headers.insert(COOKIE, hv);
        }
        let form = [
            ("auth_code", auth_code),
            ("csrf", session.bili_jct.as_str()),
            ("scanning_type", "3"),
        ];
        let json: Value = self.http
            .post("https://passport.bilibili.com/x/passport-tv-login/h5/qrcode/confirm")
            .headers(headers).form(&form)
            .send().await?.json().await?;
        Ok(json)
    }

    /// Persistent XY device buvid; generated once from the stable
    /// buvid3/mid seed and stored in the session.
    async fn ensure_device_buvid(&self, session: &AccountSession) -> String {
        if !session.buvid.is_empty() {
            return session.buvid.clone();
        }
        let seed = if !session.buvid3.is_empty() {
            session.buvid3.clone()
        } else if session.mid > 0 {
            format!("mid-{}", session.mid)
        } else {
            format!("ts-{}", SystemTime::now().duration_since(UNIX_EPOCH)
                .map(|d| d.as_nanos()).unwrap_or(0))
        };
        let buvid = generate_buvid(&seed);
        let mut guard = self.session.write().await;
        if guard.buvid.is_empty() {
            guard.buvid = buvid.clone();
        }
        buvid
    }

    /// Return a usable mobile-app (android) access_token:
    /// validate stored -> oauth2/refresh_token -> cookie exchange.
    async fn ensure_app_access_token(&self, force_exchange: bool) -> Result<String, NetError> {
        let session = self.session.read().await.clone();
        if !force_exchange && !session.app_access_token.is_empty() {
            if self.oauth2_info_ok(&session).await {
                return Ok(session.app_access_token.clone());
            }
            if !session.app_refresh_token.is_empty() {
                if let Ok(token) = self.oauth2_refresh(&session).await {
                    return Ok(token);
                }
            }
        }
        self.exchange_app_access_token().await
    }

    async fn oauth2_info_ok(&self, session: &AccountSession) -> bool {
        let id = &ANDROID_IDENTITY;
        let buvid = self.ensure_device_buvid(session).await;
        let params = app_sign(vec![
            ("access_key".into(), session.app_access_token.clone()),
        ], id.appkey, id.appsec);
        match self.http
            .get("https://passport.bilibili.com/x/passport-login/oauth2/info")
            .headers(id.headers(&buvid, Some(session))).query(&params)
            .send().await {
            Ok(resp) => match resp.json::<Value>().await {
                Ok(json) => json["code"].as_i64().unwrap_or(-1) == 0,
                Err(_) => false,
            },
            Err(_) => false,
        }
    }

    async fn oauth2_refresh(&self, session: &AccountSession) -> Result<String, NetError> {
        let id = &ANDROID_IDENTITY;
        let buvid = self.ensure_device_buvid(session).await;
        let expected_mid = session.mid;
        let form = app_sign(vec![
            ("access_key".into(), session.app_access_token.clone()),
            ("refresh_token".into(), session.app_refresh_token.clone()),
        ], id.appkey, id.appsec);
        let json: Value = self.http
            .post("https://passport.bilibili.com/x/passport-login/oauth2/refresh_token")
            .headers(id.headers(&buvid, Some(session)))
            .form(&form).send().await?.json().await?;
        check_api_code(&json)?;
        let data = &json["data"];
        let token = data["access_token"].as_str()
            .or_else(|| data["token_info"]["access_token"].as_str())
            .unwrap_or("").to_string();
        if token.is_empty() {
            return Err(NetError::Invalid("刷新授权凭证失败：未返回 access_token".into()));
        }
        let mut guard = self.session.write().await;
        merge_app_token_into_session(
            &mut guard,
            expected_mid,
            &token,
            data,
            "会话已变更，丢弃过期的刷新结果",
        )?;
        Ok(token)
    }

    /// Cookie -> android-bound access_token: auth_code generated and
    /// polled under the android identity (not TV/HD), confirmed with
    /// our own web cookie in between.
    async fn exchange_app_access_token(&self) -> Result<String, NetError> {
        let id = &ANDROID_IDENTITY;
        let session = self.session.read().await.clone();
        let buvid = self.ensure_device_buvid(&session).await;
        let expected_mid = session.mid;
        let headers = id.headers(&buvid, None);
        let form = app_sign(vec![
            ("local_id".into(), "0".into()),
            ("mobi_app".into(), id.mobi_app.into()),
        ], id.appkey, id.appsec);
        let gen: Value = self.http
            .post("https://passport.bilibili.com/x/passport-tv-login/qrcode/auth_code")
            .headers(headers.clone())
            .form(&form).send().await?.json().await?;
        check_api_code(&gen)?;
        let auth_code = gen["data"]["auth_code"].as_str().unwrap_or("").to_string();
        if auth_code.is_empty() {
            return Err(NetError::Invalid("换取授权凭证失败：未拿到 auth_code".into()));
        }
        let confirm = self.tv_h5_confirm(&auth_code, &session).await?;
        check_api_code(&confirm).map_err(|e| match e {
            NetError::Api { code, message } => NetError::Api {
                code, message: format!("换取授权凭证失败（h5 confirm）：{message}"),
            },
            other => other,
        })?;
        for _ in 0..15 {
            tokio::time::sleep(Duration::from_millis(700)).await;
            let form = app_sign(vec![
                ("auth_code".into(), auth_code.clone()),
                ("local_id".into(), "0".into()),
            ], id.appkey, id.appsec);
            let poll: Value = self.http
                .post("https://passport.bilibili.com/x/passport-tv-login/qrcode/poll")
                .headers(headers.clone())
                .form(&form).send().await?.json().await?;
            let code = poll["code"].as_i64().unwrap_or(-1);
            if code == 86039 || code == 86090 {
                continue;
            }
            check_api_code(&poll)?;
            let data = &poll["data"];
            let token = data["access_token"].as_str()
                .or_else(|| data["token_info"]["access_token"].as_str())
                .unwrap_or("").to_string();
            if token.is_empty() {
                return Err(NetError::Invalid("换取授权凭证失败：poll 未返回 access_token".into()));
            }
            let mut guard = self.session.write().await;
            merge_app_token_into_session(
                &mut guard,
                expected_mid,
                &token,
                data,
                "会话已变更，丢弃过期的授权换取结果",
            )?;
            return Ok(token);
        }
        Err(NetError::Invalid("换取授权凭证超时，请重试".into()))
    }

}

fn should_retry_qr_confirm_with_fresh_app_token(err: &NetError) -> bool {
    matches!(
        err,
        NetError::Api { code, .. }
            if *code == -663 || *code == -101 || *code == 61000 || *code == -400
    )
}

fn merge_app_token_into_session(
    guard: &mut AccountSession,
    expected_mid: i64,
    token: &str,
    data: &Value,
    stale_err: &str,
) -> Result<(), NetError> {
    if guard.mid <= 0 || (expected_mid > 0 && guard.mid != expected_mid) {
        return Err(NetError::Invalid(stale_err.into()));
    }
    guard.app_access_token = token.to_string();
    if let Some(rt) = data["refresh_token"]
        .as_str()
        .or_else(|| data["token_info"]["refresh_token"].as_str())
    {
        if !rt.is_empty() {
            guard.app_refresh_token = rt.to_string();
        }
    }
    apply_cookie_info(guard, data);
    Ok(())
}

/// One original-client flavor identity: appkey/appsec, mobi_app,
/// app-key header and BiliDroid UA always travel together, and the
/// access_token issued under it is only valid with the same appkey.
/// Client flavor identities (appkey/appsec + mobi_app + app-key header + UA)
/// used for platform-bound passport signing across Android / HD / TV.
struct ClientIdentity {
    name: &'static str,
    appkey: &'static str,
    appsec: &'static str,
    mobi_app: &'static str,
    app_key_header: &'static str,
    ua: &'static str,
}

const ANDROID_IDENTITY: ClientIdentity = ClientIdentity {
    name: "android",
    appkey: "783bbb7264451d82",
    appsec: "2653583c8873dea268ab9386918b1d65",
    mobi_app: "android",
    app_key_header: "android64",
    ua: "Mozilla/5.0 BiliDroid/8.43.0 (bbcallen@gmail.com) os/android model/android mobi_app/android build/8430300 channel/master innerVer/8430300 osVer/15 network/2",
};
const HD_IDENTITY: ClientIdentity = ClientIdentity {
    name: "android_hd",
    appkey: "dfca71928277209b",
    appsec: "b5475a8825547a4fc26c7d518eaaa02e",
    mobi_app: "android_hd",
    app_key_header: "android_hd",
    ua: "Mozilla/5.0 BiliDroid/2.2.0 (bbcallen@gmail.com) os/android model/android_hd mobi_app/android_hd build/2020100 channel/yingyongbao innerVer/2020100 osVer/15 network/2",
};
const TV_IDENTITY: ClientIdentity = ClientIdentity {
    name: "android_tv",
    appkey: "4409e2ce8ffd12b8",
    appsec: "59b43e04ad6965f34319062b478f83dd",
    mobi_app: "android_tv_yst",
    app_key_header: "android_tv_yst",
    ua: "Mozilla/5.0 BiliDroid/2.0.1 (bbcallen@gmail.com) os/android model/android_tv mobi_app/android_tv_yst build/2001100 channel/master innerVer/2001100 osVer/15 network/2",
};

impl ClientIdentity {
    fn for_flavor(flavor: &str) -> Option<&'static ClientIdentity> {
        match flavor {
            "android_hd" | "hd" | "tablet" => Some(&HD_IDENTITY),
            "android_tv" | "tv" => Some(&TV_IDENTITY),
            _ => None,
        }
    }

    fn headers(&self, buvid: &str, session: Option<&AccountSession>) -> HeaderMap {
        let mut headers = HeaderMap::new();
        headers.insert(USER_AGENT, HeaderValue::from_static(self.ua));
        headers.insert("app-key", HeaderValue::from_static(self.app_key_header));
        headers.insert("env", HeaderValue::from_static("prod"));
        headers.insert(REFERER, HeaderValue::from_static(DEFAULT_REFERER));
        if let Ok(hv) = HeaderValue::from_str(buvid) {
            headers.insert("buvid", hv);
        }
        if let Some(session) = session {
            if let Ok(hv) = HeaderValue::from_str(&session.cookie_header(false)) {
                headers.insert(COOKIE, hv);
            }
        }
        headers
    }
}

/// XY device buvid, same shape as the original clients:
/// "XY" + md5[2] + md5[12] + md5[22] + md5.
fn generate_buvid(seed: &str) -> String {
    let digest = format!("{:x}", md5::compute(seed.as_bytes()));
    let chars: Vec<char> = digest.chars().collect();
    format!("XY{}{}{}{}", chars[2], chars[12], chars[22], digest)
}

fn apply_cookie_info(session: &mut AccountSession, data: &Value) {
    if let Some(cookies) = data["cookie_info"]["cookies"].as_array() {
        for c in cookies {
            let (name, value) = (c["name"].as_str().unwrap_or(""), c["value"].as_str().unwrap_or(""));
            if value.is_empty() { continue; }
            match name {
                "SESSDATA" => session.sessdata = value.to_string(),
                "bili_jct" => session.bili_jct = value.to_string(),
                "DedeUserID" => session.dede_userid = value.to_string(),
                _ => {}
            }
        }
    }
}

/// Build a logged-in session from an auth_code poll / token payload
/// (access_token + refresh_token + cookie_info), preserving device
/// fingerprints and, for the same account, the app credential.
fn session_from_token_data(data: &Value, prev: &AccountSession) -> AccountSession {
    let mid = data["mid"].as_i64()
        .or_else(|| data["token_info"]["mid"].as_i64())
        .unwrap_or(0);
    let same = prev.mid == mid && mid > 0;
    let mut session = AccountSession {
        mid,
        uname: if same && !prev.uname.is_empty() { prev.uname.clone() } else { format!("UID {}", mid) },
        face: if same { prev.face.clone() } else { String::new() },
        buvid3: prev.buvid3.clone(),
        buvid: prev.buvid.clone(),
        access_token: data["access_token"].as_str()
            .or_else(|| data["token_info"]["access_token"].as_str())
            .unwrap_or("").to_string(),
        access_token_flavor: String::new(),
        refresh_token: data["refresh_token"].as_str()
            .or_else(|| data["token_info"]["refresh_token"].as_str())
            .unwrap_or("").to_string(),
        app_access_token: if same { prev.app_access_token.clone() } else { String::new() },
        app_refresh_token: if same { prev.app_refresh_token.clone() } else { String::new() },
        ..Default::default()
    };
    apply_cookie_info(&mut session, data);
    if session.dede_userid.is_empty() && mid > 0 {
        session.dede_userid = mid.to_string();
    }
    session
}

/// App signing: add appkey+ts, sort keys, md5(form-urlencoded +
/// appsec). Empty values stay as key= in the signature string.
/// Encoding matches Java URLEncoder (space -> +, * kept, ~ encoded),
/// which is what the original Android clients sign with.
fn app_sign(mut params: Vec<(String, String)>, appkey: &str, appsec: &str) -> Vec<(String, String)> {
    let ts = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
    params.push(("appkey".into(), appkey.into()));
    params.push(("ts".into(), ts.to_string()));
    params.sort_by(|a, b| a.0.cmp(&b.0));
    let joined = params.iter()
        .map(|(k, v)| format!("{}={}", form_urlencode(k), form_urlencode(v)))
        .collect::<Vec<_>>().join("&");
    let sign = format!("{:x}", md5::compute(format!("{joined}{appsec}")));
    params.push(("sign".into(), sign));
    params
}

fn form_urlencode(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for b in s.bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'.' | b'-' | b'*' | b'_' => out.push(b as char),
            b' ' => out.push('+'),
            _ => out.push_str(&format!("%{:02X}", b)),
        }
    }
    out
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum PlayUrlEndpoint {
    NonWbi,
    Wbi,
}

fn playurl_endpoint_order(trial_vip_quality: bool) -> [PlayUrlEndpoint; 2] {
    if trial_vip_quality {
        [PlayUrlEndpoint::NonWbi, PlayUrlEndpoint::Wbi]
    } else {
        [PlayUrlEndpoint::Wbi, PlayUrlEndpoint::NonWbi]
    }
}

fn has_playable_stream(info: &PlayStreamInfo) -> bool {
    !info.dash_videos.is_empty() || !info.durl_fallback.is_empty()
}

fn bv2av(bvid: &str) -> Option<i64> {
    const XOR_CODE: u64 = 23_442_827_791_579;
    const MASK_CODE: u64 = 2_251_799_813_685_247;
    const MAX_AID: u64 = 1 << 51;
    const ALPHABET: &[u8] = b"FcwAPNKTMug3GV5Lj7EJnHpWsx4tb8haYeviqBz6rkCy12mUSDQX9RdoZf";

    let trimmed = bvid.trim();
    if trimmed.len() != 12 {
        return None;
    }
    let mut chars: Vec<u8> = trimmed.bytes().collect();
    if !(chars[0] == b'B' && chars[1] == b'V') && !(chars[0] == b'b' && chars[1] == b'v') {
        return None;
    }
    chars.swap(3, 9);
    chars.swap(4, 7);
    let mut tmp: u64 = 0;
    for &b in &chars[3..] {
        let idx = ALPHABET.iter().position(|&c| c == b)? as u64;
        tmp = tmp.checked_mul(58)?.checked_add(idx)?;
    }
    let aid = (tmp & MASK_CODE) ^ XOR_CODE;
    if aid == 0 || aid >= MAX_AID {
        return None;
    }
    i64::try_from(aid).ok()
}

fn extract_stream_deadline_sec(dash_videos: &[DashMediaTrack], durl_fallback: &str) -> i64 {
    let url = dash_videos
        .iter()
        .max_by_key(|t| (t.id, t.bandwidth))
        .map(|t| t.base_url.as_str())
        .filter(|s| !s.is_empty())
        .or_else(|| {
            if durl_fallback.is_empty() {
                None
            } else {
                Some(durl_fallback)
            }
        });
    let Some(url) = url else {
        return 0;
    };
    extract_query_param(url, "deadline")
        .and_then(|v| v.trim().parse::<i64>().ok())
        .filter(|&v| v > 0)
        .unwrap_or(0)
}

fn select_tv_access_key(session: &AccountSession, incognito: bool) -> Option<&str> {
    if incognito || session.access_token.is_empty() {
        return None;
    }
    if session.access_token_flavor.is_empty() || session.access_token_flavor == "android_tv" {
        Some(session.access_token.as_str())
    } else {
        None
    }
}

fn should_try_secondary_playurl(
    primary: &PlayStreamInfo,
    requested_qn: i32,
    trial_vip_quality: bool,
    disable_try_watch: bool,
) -> bool {
    if !has_playable_stream(primary) {
        return true;
    }
    if (trial_vip_quality || !disable_try_watch) && max_dash_qn(primary) < requested_qn {
        return true;
    }
    false
}

fn select_dual_endpoint_stream(
    primary: Result<PlayStreamInfo, NetError>,
    secondary: Option<Result<PlayStreamInfo, NetError>>,
) -> Result<PlayStreamInfo, NetError> {
    let Some(secondary) = secondary else {
        return primary;
    };
    match (primary, secondary) {
        (Ok(p), Ok(s)) => match (has_playable_stream(&p), has_playable_stream(&s)) {
            (true, true) => Ok(pick_better_stream(p, s)),
            (true, false) => Ok(p),
            (false, true) => Ok(s),
            (false, false) => Ok(p),
        },
        (Ok(p), Err(se)) => {
            if has_playable_stream(&p) {
                Ok(p)
            } else {
                Err(se)
            }
        }
        (Err(pe), Ok(s)) => {
            if has_playable_stream(&s) {
                Ok(s)
            } else {
                Err(pe)
            }
        }
        (Err(pe), Err(_)) => Err(pe),
    }
}

fn build_non_wbi_playurl_params(
    bvid: &str,
    cid: i64,
    qn: i32,
    has_session: bool,
    trial_enabled: bool,
    disable_try_watch: bool,
) -> BTreeMap<String, String> {
    let mut params = BTreeMap::new();
    params.insert("bvid".into(), bvid.trim().to_string());
    params.insert("cid".into(), cid.to_string());
    params.insert("qn".into(), qn.max(16).to_string());
    params.insert("fnval".into(), "4048".into());
    params.insert("fnver".into(), "0".into());
    params.insert("fourk".into(), "1".into());
    params.insert("platform".into(), "oc".into());

    if !has_session {
        params.insert("web_location".into(), "1315873".into());
        params.insert("gaia_source".into(), "pre-load".into());
        params.insert("isGaiaAvoided".into(), "true".into());
    }
    if trial_enabled || !disable_try_watch {
        params.insert("try_look".into(), "1".into());
    } else {
        params.insert("try_look".into(), "0".into());
    }
    params
}

fn build_wbi_playurl_params(
    bvid: &str,
    cid: i64,
    qn: i32,
    trial_enabled: bool,
    disable_try_watch: bool,
) -> BTreeMap<String, String> {
    let try_look = if trial_enabled {
        "1"
    } else if disable_try_watch {
        "0"
    } else {
        "1"
    };
    let mut params = BTreeMap::new();
    params.insert("bvid".into(), bvid.trim().to_string());
    params.insert("cid".into(), cid.to_string());
    params.insert("qn".into(), qn.max(16).to_string());
    params.insert("fnval".into(), "4048".into());
    params.insert("fnver".into(), "0".into());
    params.insert("fourk".into(), "1".into());
    params.insert("try_look".into(), try_look.into());
    params
}

fn max_dash_qn(info: &PlayStreamInfo) -> i32 {
    info.dash_videos
        .iter()
        .map(|t| t.id)
        .max()
        .unwrap_or(info.quality)
}

fn resolve_effective_stream_quality(
    requested_qn: i32,
    raw_quality: i32,
    dash_videos: &[DashMediaTrack],
) -> i32 {
    if dash_videos.is_empty() {
        return raw_quality;
    }
    if dash_videos.iter().any(|t| t.id == requested_qn) {
        return requested_qn;
    }
    if let Some(best_le) = dash_videos
        .iter()
        .map(|t| t.id)
        .filter(|&id| id > 0 && id <= requested_qn)
        .max()
    {
        return best_le;
    }
    dash_videos
        .iter()
        .map(|t| t.id)
        .filter(|&id| id > 0)
        .max()
        .unwrap_or(raw_quality)
}

fn compute_fallback_reason(
    requested_qn: i32,
    attempt_qn: i32,
    dash_videos: &[DashMediaTrack],
    used_mp4_fallback: bool,
) -> String {
    if used_mp4_fallback {
        return "mp4_fallback".to_string();
    }
    if attempt_qn < requested_qn {
        return "step_down_retry".to_string();
    }
    if !dash_videos.is_empty() && !dash_videos.iter().any(|t| t.id == requested_qn) {
        return "server_no_track".to_string();
    }
    String::new()
}

fn pick_better_stream(a: PlayStreamInfo, b: PlayStreamInfo) -> PlayStreamInfo {
    let qa = max_dash_qn(&a);
    let qb = max_dash_qn(&b);
    let pick_b = if qb > qa {
        true
    } else if qb < qa {
        false
    } else {
        let pa = (a.width as i64) * (a.height as i64);
        let pb = (b.width as i64) * (b.height as i64);
        if pb > pa {
            true
        } else {
            a.dash_videos.is_empty() && !b.dash_videos.is_empty()
        }
    };
    let (mut winner, loser) = if pick_b { (b, a) } else { (a, b) };
    if winner.accept_qualities.is_empty() && !loser.accept_qualities.is_empty() {
        winner.accept_qualities = loser.accept_qualities;
    }
    winner
}

fn parse_play_stream_from_value(json: &Value, qn: i32) -> PlayStreamInfo {
    let d = if json.get("data").map(|v| v.is_object()).unwrap_or(false) {
        &json["data"]
    } else if json["result"]["video_info"].is_object() {
        &json["result"]["video_info"]
    } else if json.get("result").map(|v| v.is_object()).unwrap_or(false) {
        &json["result"]
    } else {
        json
    };

    let accept_qns = d["accept_quality"].as_array().cloned().unwrap_or_default();
    let accept_descs = d["accept_description"]
        .as_array()
        .cloned()
        .unwrap_or_default();
    let mut accept_qualities = Vec::new();
    for (idx, q_val) in accept_qns.iter().enumerate() {
        if let Some(q) = q_val.as_i64() {
            let desc = accept_descs
                .get(idx)
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            accept_qualities.push(QualityOption { qn: q as i32, desc });
        }
    }

    let dash_videos: Vec<DashMediaTrack> = d["dash"]["video"]
        .as_array()
        .map(|arr| arr.iter().filter_map(parse_dash_track).collect())
        .unwrap_or_default();
    let mut dash_audios = Vec::new();
    if let Some(dolby_arr) = d["dash"]["dolby"]["audio"].as_array() {
        for item in dolby_arr {
            if let Some(mut tr) = parse_dash_track(item) {
                if tr.id == 0 { tr.id = 30250; }
                if tr.codecs.is_empty() { tr.codecs = "ec-3".to_string(); }
                dash_audios.push(tr);
            }
        }
    }
    if let Some(flac_obj) = d["dash"]["flac"]["audio"].as_object() {
        if let Some(mut tr) = parse_dash_track(&Value::Object(flac_obj.clone())) {
            if tr.id == 0 { tr.id = 30251; }
            if tr.codecs.is_empty() { tr.codecs = "fLaC".to_string(); }
            dash_audios.push(tr);
        }
    }
    if let Some(arr) = d["dash"]["audio"].as_array() {
        for item in arr {
            if let Some(tr) = parse_dash_track(item) {
                dash_audios.push(tr);
            }
        }
    }

    let durl_fallback = d["durl"]
        .as_array()
        .and_then(|arr| arr.first())
        .and_then(|first| first["url"].as_str())
        .unwrap_or("")
        .to_string();

    let raw_quality = d["quality"].as_i64().unwrap_or(qn as i64) as i32;
    let quality = resolve_effective_stream_quality(qn, raw_quality, &dash_videos);
    let (mut width, mut height, rotate) = parse_dimension(d);
    if width <= 0 || height <= 0 {
        let (tw, th) = stream_dimension(&dash_videos, quality);
        width = tw;
        height = th;
    }
    let is_preview = d["is_preview"].as_i64().unwrap_or(0) == 1
        || json["result"]["is_preview"].as_i64().unwrap_or(0) == 1;
    let expires_at_sec = extract_stream_deadline_sec(&dash_videos, &durl_fallback);
    PlayStreamInfo {
        quality,
        accept_qualities,
        dash_videos,
        dash_audios,
        durl_fallback,
        referer: DEFAULT_REFERER.to_string(),
        user_agent: DEFAULT_UA.to_string(),
        width,
        height,
        is_portrait: is_portrait_dimension(width, height, rotate),
        is_preview,
        requested_qn: qn,
        source_endpoint: String::new(),
        try_look_used: false,
        fallback_reason: String::new(),
        expires_at_sec,
    }
}

fn parse_optional_json_param<T>(raw: &str, param_name: &str) -> Result<T, NetError>
where
    T: serde::de::DeserializeOwned + Default,
{
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Ok(T::default());
    }
    serde_json::from_str(trimmed)
        .map_err(|e| NetError::Invalid(format!("invalid {}: {}", param_name, e)))
}

fn check_api_code(json: &Value) -> Result<(), NetError> {
    let Some(code) = json["code"].as_i64() else {
        let message = json["message"]
            .as_str()
            .filter(|s| !s.is_empty())
            .unwrap_or("missing or invalid api code")
            .to_string();
        return Err(NetError::Api { code: -1, message });
    };
    if code != 0 {
        let message = json["message"].as_str().unwrap_or("unknown api error").to_string();
        return Err(NetError::Api { code, message });
    }
    Ok(())
}

/// Canonical original image URL: strip hdslb CDN size suffix (@1080w_...).
/// UI layers add their own 普清 suffix for lists; the viewer uses this as-is.
fn original_image_url(url: &str) -> String {
    let normalized = normalize_url(url);
    if normalized.contains("hdslb.com") {
        if let Some(at) = normalized.find('@') {
            return normalized[..at].to_string();
        }
    }
    normalized
}

fn normalize_url(url: &str) -> String {
    if url.starts_with("//") {
        format!("https:{}", url)
    } else if url.starts_with("http://") {
        url.replacen("http://", "https://", 1)
    } else {
        url.to_string()
    }
}

fn strip_html_em(text: &str) -> String {
    text.replace("<em class=\"keyword\">", "")
        .replace("</em>", "")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
}

fn extract_query_param(url: &str, key: &str) -> Option<String> {
    let query = url.split_once('?')?.1;
    let prefix = format!("{}=", key);
    for pair in query.split('&') {
        if let Some(val) = pair.strip_prefix(&prefix) {
            if !val.is_empty() {
                return Some(val.to_string());
            }
        }
    }
    None
}

fn extract_cookie_val(header: &str, name: &str) -> Option<String> {
    let prefix = format!("{}=", name);
    header.split(';').next().and_then(|pair| {
        let trimmed = pair.trim();
        trimmed.strip_prefix(&prefix).map(|v| v.to_string())
    })
}

fn extract_bvid_from_str(s: &str) -> Option<String> {
    let bytes = s.as_bytes();
    if bytes.len() < 12 {
        return None;
    }
    for i in 0..=bytes.len() - 12 {
        if bytes[i] == b'B' && bytes[i + 1] == b'V' && bytes[i + 2] == b'1' {
            let slice = &bytes[i..i + 12];
            if slice.iter().all(|b| b.is_ascii_alphanumeric()) {
                if let Ok(cand) = std::str::from_utf8(slice) {
                    return Some(cand.to_string());
                }
            }
        }
    }
    None
}

fn parse_rcmd_card(v: &Value) -> Option<VideoCard> {
    let bvid = v["bvid"].as_str()?.to_string();
    if bvid.is_empty() {
        return None;
    }
    Some(VideoCard {
        bvid,
        aid: v["id"].as_i64().unwrap_or(0),
        cid: v["cid"].as_i64().unwrap_or(0),
        title: v["title"].as_str().unwrap_or("").to_string(),
        pic: normalize_url(v["pic"].as_str().unwrap_or("")),
        owner_name: v["owner"]["name"].as_str().unwrap_or("").to_string(),
        owner_mid: v["owner"]["mid"].as_i64().unwrap_or(0),
        owner_face: normalize_url(v["owner"]["face"].as_str().unwrap_or("")),
        duration: v["duration"].as_i64().unwrap_or(0),
        view: v["stat"]["view"].as_i64().unwrap_or(0),
        danmaku: v["stat"]["danmaku"].as_i64().unwrap_or(0),
        pubdate: v["pubdate"].as_i64().unwrap_or(0),
        labels: extract_video_labels(v),
        is_paid: is_paid_payload(v),
        progress: 0,
    })
}


fn slice_bangumi_window(all: &[BangumiItem], page: i32, page_size: usize) -> Vec<BangumiItem> {
    if all.is_empty() || page_size == 0 {
        return Vec::new();
    }
    if all.len() <= page_size {
        return all.to_vec();
    }
    let p = page.max(1) as usize;
    let start = ((p - 1).saturating_mul(page_size)) % all.len();
    (0..page_size)
        .map(|i| all[(start + i) % all.len()].clone())
        .collect()
}

fn parse_bangumi_item(v: &Value) -> Option<BangumiItem> {
    let title = v["title"].as_str().filter(|s| !s.is_empty())?.to_string();
    let badge_raw = v["badge"].as_str().unwrap_or("");
    // De-commercialised: member badges never render; 独家 is factual.
    let badge = if badge_raw.contains("独家") { "独家".to_string() } else { String::new() };
    let ep_id = {
        let a = value_i64(&v["episode_id"]);
        if a > 0 { a } else {
            let b = value_i64(&v["first_ep"]["ep_id"]);
            if b > 0 { b } else { value_i64(&v["new_ep"]["id"]) }
        }
    };
    Some(BangumiItem {
        season_id: value_i64(&v["season_id"]),
        ep_id,
        title,
        cover: normalize_url(v["cover"].as_str().unwrap_or("")),
        index_show: v["index_show"].as_str()
            .or_else(|| v["new_ep"]["index_show"].as_str())
            .or_else(|| v["pub_index"].as_str()).unwrap_or("").to_string(),
        score: v["score"].as_str().or_else(|| v["rating"].as_str()).unwrap_or("").to_string(),
        stat: v["order"].as_str().or_else(|| v["follows"].as_str())
            .or_else(|| v["plays"].as_str()).unwrap_or("").to_string(),
        badge,
    })
}

fn parse_archive_card(v: &Value) -> Option<VideoCard> {
    let bvid = v["bvid"].as_str()?.to_string();
    if bvid.is_empty() {
        return None;
    }
    // Two upstream shapes reach here:
    // - dynamic/region archives: owner{name,mid,face} + stat{view,danmaku},
    //   numeric aid/duration.
    // - ranking/region fallback (dynamic/region currently answers -404):
    //   author/mid/play/video_review, string aid, "mm:ss" duration string.
    let owner_name = v["owner"]["name"]
        .as_str()
        .filter(|s| !s.is_empty())
        .or_else(|| v["author"].as_str())
        .unwrap_or("")
        .to_string();
    let owner_mid = {
        let m = value_i64(&v["owner"]["mid"]);
        if m > 0 { m } else { value_i64(&v["mid"]) }
    };
    let owner_face = v["owner"]["face"]
        .as_str()
        .filter(|s| !s.is_empty())
        .or_else(|| v["upic"].as_str())
        .or_else(|| v["face"].as_str())
        .unwrap_or("");
    let duration = {
        let d = value_i64(&v["duration"]);
        if d > 0 {
            d
        } else {
            parse_duration_str(v["duration"].as_str().unwrap_or("0:00"))
        }
    };
    let view = {
        let n = value_i64(&v["stat"]["view"]);
        if n > 0 {
            n
        } else if let Some(s) = v["play"].as_str() {
            parse_count_text(s)
        } else {
            value_i64(&v["play"])
        }
    };
    let danmaku = {
        let n = value_i64(&v["stat"]["danmaku"]);
        if n > 0 { n } else { value_i64(&v["video_review"]) }
    };
    Some(VideoCard {
        bvid,
        aid: value_i64(&v["aid"]),
        cid: value_i64(&v["cid"]),
        title: strip_html_em(v["title"].as_str().unwrap_or("")),
        pic: normalize_url(
            v["pic"]
                .as_str()
                .filter(|s| !s.is_empty())
                .or_else(|| v["cover"].as_str())
                .unwrap_or(""),
        ),
        owner_name,
        owner_mid,
        owner_face: normalize_url(owner_face),
        duration,
        view,
        danmaku,
        pubdate: value_i64(&v["pubdate"]),
        labels: extract_video_labels(v),
        is_paid: is_paid_payload(v),
        progress: 0,
    })
}

fn parse_search_card(v: &Value) -> Option<VideoCard> {
    let bvid = v["bvid"].as_str()?.to_string();
    if bvid.is_empty() {
        return None;
    }
    Some(VideoCard {
        bvid,
        aid: v["aid"].as_i64().unwrap_or(0),
        cid: 0,
        title: strip_html_em(v["title"].as_str().unwrap_or("")),
        pic: normalize_url(v["pic"].as_str().unwrap_or("")),
        owner_name: v["author"].as_str().unwrap_or("").to_string(),
        owner_mid: v["mid"].as_i64().unwrap_or(0),
        owner_face: normalize_url(v["upic"].as_str().unwrap_or("")),
        duration: parse_duration_str(v["duration"].as_str().unwrap_or("0:00")),
        view: v["play"].as_i64().unwrap_or(0),
        danmaku: v["danmaku"].as_i64().unwrap_or(0),
        pubdate: v["pubdate"].as_i64().unwrap_or(0),
        labels: extract_video_labels(v),
        is_paid: is_paid_payload(v),
        progress: 0,
    })
}

fn filter_reply_page(page: &mut ReplyPage, cfg: &RoamingConfig) {
    if !cfg.enabled {
        return;
    }
    page.items.retain(|item| {
        let has_goods = item.segments.iter().any(|s| s.kind == "goods");
        !roaming::should_filter_comment(&item.message, has_goods, cfg)
    });
}

fn parse_roaming_media_search_card(v: &Value, area: &str) -> Option<VideoCard> {
    let title = strip_html_em(v["title"].as_str().unwrap_or(""));
    if title.is_empty() {
        return None;
    }
    let season_id = value_i64(&v["season_id"]);
    let bvid = v["eps"]
        .as_array()
        .and_then(|eps| eps.first())
        .and_then(|ep| ep["bvid"].as_str())
        .filter(|s| !s.is_empty())
        .map(|s| s.to_string())
        .or_else(|| {
            if season_id > 0 {
                Some(format!("ss{}", season_id))
            } else {
                None
            }
        })?;
    let area_tag = match area {
        "hk" => "港",
        "tw" => "台",
        "th" => "泰",
        _ => "海外",
    };
    let mut labels = vec![format!("{}区漫游", area_tag)];
    if let Some(style) = v["styles"].as_str().filter(|s| !s.is_empty()) {
        labels.push(style.to_string());
    }
    Some(VideoCard {
        bvid,
        aid: season_id,
        cid: 0,
        title,
        pic: normalize_url(v["cover"].as_str().unwrap_or("")),
        owner_name: format!("{} · {}", area_tag, v["season_type_name"].as_str().unwrap_or("番剧")),
        owner_mid: 0,
        owner_face: String::new(),
        duration: 0,
        view: 0,
        danmaku: 0,
        pubdate: value_i64(&v["pubtime"]),
        labels,
        is_paid: false,
        progress: 0,
    })
}

fn parse_duration_str(s: &str) -> i64 {
    let parts: Vec<i64> = s.split(':').filter_map(|p| p.parse::<i64>().ok()).collect();
    match parts.as_slice() {
        [m, sec] => m * 60 + sec,
        [h, m, sec] => h * 3600 + m * 60 + sec,
        [sec] => *sec,
        _ => 0,
    }
}

fn parse_reply_item(r: &Value) -> ReplyItem {
    let message = r["content"]["message"].as_str().unwrap_or("").to_string();
    let segments = segmentize_reply_message(&message, &r["content"]["emote"]);
    let pictures = r["content"]["pictures"]
        .as_array()
        .map(|arr| {
            arr.iter()
                .filter_map(|pic| {
                    let url = original_image_url(pic["img_src"].as_str().unwrap_or(""));
                    if url.is_empty() {
                        None
                    } else {
                        Some(ReplyPicture {
                            url,
                            width: pic["img_width"].as_i64().unwrap_or(0) as i32,
                            height: pic["img_height"].as_i64().unwrap_or(0) as i32,
                            size_kb: pic["img_size"].as_i64().unwrap_or(0),
                        })
                    }
                })
                .collect()
        })
        .unwrap_or_default();
    ReplyItem {
        rpid: r["rpid"].as_i64().unwrap_or(0),
        uname: r["member"]["uname"].as_str().unwrap_or("").to_string(),
        avatar: normalize_url(r["member"]["avatar"].as_str().unwrap_or("")),
        message,
        segments,
        pictures,
        like: r["like"].as_i64().unwrap_or(0),
        ctime: r["ctime"].as_i64().unwrap_or(0),
        rcount: r["rcount"].as_i64().unwrap_or(0),
    }
}

/// Split a comment message into text/emoji segments using the content.emote
/// map. Unknown bracket tokens stay text, except collectible-pack tokens
/// (…表情包_前部/中部/后部) which become url-less emoji segments so the UI
/// shows a placeholder instead of raw bracket text.
fn segmentize_reply_message(message: &str, emote_map: &Value) -> Vec<RichSegment> {
    let mut out: Vec<RichSegment> = Vec::new();
    let mut rest = message;
    while let Some(open) = rest.find('[') {
        if let Some(close_rel) = rest[open..].find(']') {
            let token = &rest[open..open + close_rel + 1];
            let inner = &token[1..token.len() - 1];
            let emote = &emote_map[token];
            let is_pack = inner.contains("表情包_");
            if emote.is_object() || is_pack {
                if open > 0 {
                    out.push(RichSegment {
                        kind: "text".into(),
                        text: rest[..open].to_string(),
                        ..Default::default()
                    });
                }
                let url = emote["webp_url"]
                    .as_str()
                    .filter(|u| !u.is_empty())
                    .or_else(|| emote["gif_url"].as_str().filter(|u| !u.is_empty()))
                    .or_else(|| emote["url"].as_str().filter(|u| !u.is_empty()))
                    .unwrap_or("");
                out.push(RichSegment {
                    kind: "emoji".into(),
                    text: token.to_string(),
                    url: normalize_url(url),
                    size: emote["meta"]["size"].as_i64().unwrap_or(1) as i32,
                    ..Default::default()
                });
                rest = &rest[open + close_rel + 1..];
                continue;
            }
        }
        // Not an emote token: keep the whole bracket token as plain text.
        let end = rest[open..]
            .find(']')
            .map(|c| open + c + 1)
            .unwrap_or(open + 1);
        out.push(RichSegment {
            kind: "text".into(),
            text: rest[..end].to_string(),
            ..Default::default()
        });
        rest = &rest[end..];
    }
    if !rest.is_empty() {
        out.push(RichSegment {
            kind: "text".into(),
            text: rest.to_string(),
            ..Default::default()
        });
    }
    out
}

fn parse_reply_page(json: &Value) -> ReplyPage {
    let items = json["data"]["replies"]
        .as_array()
        .map(|arr| arr.iter().map(parse_reply_item).collect())
        .unwrap_or_default();

    let next_offset = json["data"]["cursor"]["pagination_reply"]["next_offset"]
        .as_str()
        .unwrap_or("")
        .to_string();
    let is_end = json["data"]["cursor"]["is_end"].as_bool().unwrap_or(false)
        || next_offset.is_empty();
    let total_count = json["data"]["cursor"]["all_count"]
        .as_i64()
        .filter(|v| *v > 0)
        .or_else(|| json["data"]["page"]["count"].as_i64())
        .or_else(|| json["data"]["acount"].as_i64())
        .unwrap_or(0);

    ReplyPage {
        items,
        next_offset,
        is_end,
        total_count,
    }
}

fn parse_history_card(v: &Value) -> Option<VideoCard> {
    let bvid = v["history"]["bvid"].as_str()?.to_string();
    if bvid.is_empty() {
        return None;
    }
    Some(VideoCard {
        bvid,
        aid: v["history"]["oid"].as_i64().unwrap_or(0),
        cid: v["history"]["cid"].as_i64().unwrap_or(0),
        title: v["title"].as_str().unwrap_or("").to_string(),
        pic: normalize_url(v["cover"].as_str().unwrap_or("")),
        owner_name: v["author_name"].as_str().unwrap_or("").to_string(),
        owner_mid: v["author_mid"].as_i64().unwrap_or(0),
        owner_face: normalize_url(v["author_face"].as_str().unwrap_or("")),
        duration: v["duration"].as_i64().unwrap_or(0),
        view: 0,
        danmaku: 0,
        pubdate: v["view_at"].as_i64().unwrap_or(0),
        labels: extract_video_labels(v),
        is_paid: is_paid_payload(v),
        progress: v["progress"].as_i64().unwrap_or(0),
    })
}

fn parse_fav_media_card(v: &Value) -> Option<VideoCard> {
    let bvid = v["bvid"].as_str()?.to_string();
    if bvid.is_empty() {
        return None;
    }
    Some(VideoCard {
        bvid,
        aid: v["id"].as_i64().unwrap_or(0),
        cid: 0,
        title: v["title"].as_str().unwrap_or("").to_string(),
        pic: normalize_url(v["cover"].as_str().unwrap_or("")),
        owner_name: v["upper"]["name"].as_str().unwrap_or("").to_string(),
        owner_mid: v["upper"]["mid"].as_i64().unwrap_or(0),
        owner_face: normalize_url(v["upper"]["face"].as_str().unwrap_or("")),
        duration: v["duration"].as_i64().unwrap_or(0),
        view: v["cnt_info"]["play"].as_i64().unwrap_or(0),
        danmaku: v["cnt_info"]["danmaku"].as_i64().unwrap_or(0),
        pubdate: v["pubtime"].as_i64().unwrap_or(0),
        labels: extract_video_labels(v),
        is_paid: is_paid_payload(v),
        progress: 0,
    })
}

fn parse_count_text(s: &str) -> i64 {
    let cleaned = s.replace(',', "");
    let t = cleaned.trim();
    if t.is_empty() || t == "-" {
        return 0;
    }
    if let Some(num) = t.strip_suffix('万') {
        return (num.parse::<f64>().unwrap_or(0.0) * 10_000.0) as i64;
    }
    if let Some(num) = t.strip_suffix('亿') {
        return (num.parse::<f64>().unwrap_or(0.0) * 100_000_000.0) as i64;
    }
    t.parse::<i64>()
        .or_else(|_| t.parse::<f64>().map(|f| f as i64))
        .unwrap_or(0)
}

fn value_i64(v: &Value) -> i64 {
    v.as_i64()
        .or_else(|| v.as_str().and_then(|s| s.trim().parse::<i64>().ok()))
        .or_else(|| v.as_f64().map(|f| f as i64))
        .unwrap_or(0)
}


/// Extract official manuscript labels from a video/archive JSON object.
/// Only explicit fields are used (no guessing from titles):
/// - badge / label objects or strings ("充电专属", "直播回放", "付费", ...)
/// - labels/tags arrays of strings or {text|name}
/// - rights.ugc_pay / rights.pay / is_ugc_pay => 付费稿件
/// - charge.is_charge / is_charge_exclusive => 充电专属
/// - ugc_season / season presence => 合集
/// - is_live_replay / live_replay => 直播回放
fn extract_video_labels(v: &Value) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    let mut push = |t: &str| {
        let t = t.trim();
        if !t.is_empty() && !out.iter().any(|x| x == t) {
            out.push(t.to_string());
        }
    };
    for key in ["badge", "label"] {
        let b = &v[key];
        if let Some(t) = b.as_str() { push(t); }
        if let Some(t) = b["text"].as_str() { push(t); }
        if let Some(t) = b["name"].as_str() { push(t); }
    }
    for key in ["labels", "tags", "badges"] {
        if let Some(arr) = v[key].as_array() {
            for item in arr {
                if let Some(t) = item.as_str() { push(t); }
                if let Some(t) = item["text"].as_str() { push(t); }
                if let Some(t) = item["name"].as_str() { push(t); }
            }
        }
    }
    let rights = &v["rights"];
    let truthy = |x: &Value| x.as_bool().unwrap_or(false) || value_i64(x) > 0;
    if truthy(&rights["ugc_pay"]) || truthy(&rights["pay"]) || truthy(&v["is_ugc_pay"]) {
        push("付费稿件");
    }
    if truthy(&v["charge"]["is_charge"]) || truthy(&v["is_charge_exclusive"])
        || truthy(&rights["charge_exclusive"]) {
        push("充电专属");
    }
    if truthy(&v["is_live_replay"]) || truthy(&v["live_replay"]) {
        push("直播回放");
    }
    if v["ugc_season"].is_object() || v["season"].is_object()
        || value_i64(&v["ugc_season"]["id"]) > 0 {
        push("合集");
    }
    out
}

/// Paid/charge detection from explicit fields only (never title guessing):
/// rights.ugc_pay/pay, is_ugc_pay, charge.is_charge, is_charge_exclusive,
/// rights.charge_exclusive, or a 付费/充电 badge/label text.
fn is_paid_payload(v: &Value) -> bool {
    let truthy = |x: &Value| x.as_bool().unwrap_or(false) || value_i64(x) > 0;
    let rights = &v["rights"];
    if truthy(&rights["ugc_pay"]) || truthy(&rights["pay"]) || truthy(&v["is_ugc_pay"])
        || truthy(&v["charge"]["is_charge"]) || truthy(&v["is_charge_exclusive"])
        || truthy(&rights["charge_exclusive"]) || truthy(&v["is_charge"])
        || truthy(&v["charge_exclusive"]) || truthy(&v["is_paid"])
    {
        return true;
    }
    extract_video_labels(v)
        .iter()
        .any(|l| l.contains("付费") || l.contains("充电"))
}

/// Ad/promotion detection from explicit fields only.
fn is_ad_payload(item: &Value, modules: &Value, kind: &str) -> bool {
    let truthy = |x: &Value| x.as_bool().unwrap_or(false) || value_i64(x) > 0;
    if kind == "ad" || truthy(&item["is_ad"]) || truthy(&modules["module_dynamic"]["is_ad"]) {
        return true;
    }
    if item["ad_info"].is_object() || modules["module_dynamic"]["major"]["ad"].is_object() {
        return true;
    }
    let badge = modules["module_author"]["badge_text"].as_str().unwrap_or("");
    badge.contains("广告") || badge.contains("推广")
}

/// Game-promo dynamic detection （去商业化）: explicit ADDITIONAL_TYPE_*GAME*,
/// a promo card (additional/major.common) jumping to a game host, or a
/// game-host link paired with promo CTA text （查看详情/立即下载/预约…).
/// A plain user post merely mentioning a game, carrying a topic tag, or
/// linking elsewhere is NOT filtered.
fn is_game_promo_payload(item: &Value, modules: &Value, segments: &[RichSegment],
                         title: &str, text: &str) -> bool {
    fn is_game_url(u: &str) -> bool {
        let low = u.to_ascii_lowercase();
        low.contains("biligame.com")
            || low.contains("game.bilibili.com")
            || low.contains("g.bilibili.com/")
            || low.contains("app.bilibili.com/game")
            || low.contains("bilibili.com/toy")
            || low.contains("/toy/")
    }
    fn collect_strings(v: &Value, depth: usize, out: &mut Vec<String>) {
        if depth > 4 || out.len() > 64 {
            return;
        }
        match v {
            Value::String(t) => out.push(t.clone()),
            Value::Object(map) => {
                for child in map.values() {
                    collect_strings(child, depth + 1, out);
                }
            }
            Value::Array(arr) => {
                for child in arr.iter().take(16) {
                    collect_strings(child, depth + 1, out);
                }
            }
            _ => {}
        }
    }
    let dynamic = &modules["module_dynamic"];
    let additional = &dynamic["additional"];
    let add_type = additional["type"].as_str().unwrap_or("").to_ascii_uppercase();
    if add_type.contains("GAME") {
        return true;
    }
    // Promo-card links (additional / major.common) to a game host.
    let mut card_strings = Vec::new();
    collect_strings(additional, 0, &mut card_strings);
    collect_strings(&dynamic["major"]["common"], 0, &mut card_strings);
    if card_strings.iter().any(|t| is_game_url(t)) {
        return true;
    }
    // A toy/game jump segment is itself a promo card link (official
    // shows a detail CTA), so it filters even without CTA body text.
    if segments.iter().any(|seg| is_game_url(&seg.jump_url)) {
        return true;
    }
    let has_game_link = is_game_url(text);
    if !has_game_link {
        return false;
    }
    let mut hay = String::new();
    hay.push_str(title);
    hay.push_str(text);
    for t in &card_strings {
        hay.push_str(t);
    }
    ["查看详情", "立即下载", "马上下载", "点击下载", "下载游戏", "立即预约",
     "预约有奖", "马上预约", "立即体验", "点击预约"]
        .iter()
        .any(|cta| hay.contains(cta))
        || truthy(&item["is_promotion"])
        || truthy(&dynamic["is_promotion"])
}

fn truthy(x: &Value) -> bool {
    x.as_bool().unwrap_or(false) || value_i64(x) > 0
}

/// Live status from a live_rcmd payload: 1=live, 0=ended, -1=unknown.
fn live_status_of(info: &Value, root: &Value) -> i32 {
    for cand in [&info["live_status"], &info["status"], &root["live_status"], &root["status"]] {
        if cand.is_number() || cand.is_string() {
            return if value_i64(cand) > 0 { 1 } else { 0 };
        }
        if let Some(b) = cand.as_bool() {
            return if b { 1 } else { 0 };
        }
    }
    -1
}

fn parse_dynamic_archive(archive: &Value, author: &Value) -> Option<VideoCard> {
    let bvid = archive["bvid"].as_str()?.to_string();
    if bvid.is_empty() {
        return None;
    }
    Some(VideoCard {
        bvid,
        aid: value_i64(&archive["aid"]),
        cid: 0,
        title: archive["title"].as_str().unwrap_or("").to_string(),
        pic: normalize_url(archive["cover"].as_str().unwrap_or("")),
        owner_name: author["name"].as_str().unwrap_or("").to_string(),
        owner_mid: value_i64(&author["mid"]),
        owner_face: normalize_url(author["face"].as_str().unwrap_or("")),
        duration: parse_duration_str(archive["duration_text"].as_str().unwrap_or("0:00")),
        view: parse_count_text(archive["stat"]["play"].as_str().unwrap_or("0")),
        danmaku: parse_count_text(archive["stat"]["danmaku"].as_str().unwrap_or("0")),
        pubdate: value_i64(&author["pub_ts"]),
        labels: extract_video_labels(archive),
        is_paid: is_paid_payload(archive),
        progress: 0,
    })
}

fn first_str<'a>(v: &'a Value, keys: &[&str]) -> &'a str {
    for k in keys {
        if let Some(t) = v[*k].as_str().filter(|t| !t.is_empty()) {
            return t;
        }
    }
    ""
}

fn rich_segments_from_nodes(nodes: &Value) -> Vec<RichSegment> {
    let Some(arr) = nodes.as_array() else {
        return Vec::new();
    };
    let mut out = Vec::new();
    for n in arr {
        let node_type = n["type"].as_str().unwrap_or("");
        let orig = n["orig_text"].as_str().or_else(|| n["text"].as_str()).unwrap_or("");
        if node_type == "RICH_TEXT_NODE_TYPE_EMOJI" || n["emoji"].is_object() {
            let emoji = &n["emoji"];
            let url = emoji["webp_url"]
                .as_str()
                .filter(|u| !u.is_empty())
                .or_else(|| emoji["gif_url"].as_str().filter(|u| !u.is_empty()))
                .or_else(|| emoji["icon_url"].as_str().filter(|u| !u.is_empty()))
                .unwrap_or("");
            out.push(RichSegment {
                kind: "emoji".into(),
                text: if orig.is_empty() {
                    emoji["text"].as_str().unwrap_or("").to_string()
                } else {
                    orig.to_string()
                },
                url: normalize_url(url),
                size: emoji["size"].as_i64().unwrap_or(1) as i32,
                ..Default::default()
            });
        } else if node_type == "RICH_TEXT_NODE_TYPE_TOPIC" {
            if !orig.is_empty() {
                out.push(RichSegment {
                    kind: "topic".into(),
                    text: orig.to_string(),
                    rid: value_i64(&n["rid"]),
                    ..Default::default()
                });
            }
        } else if node_type == "RICH_TEXT_NODE_TYPE_AT" {
            if !orig.is_empty() {
                out.push(RichSegment {
                    kind: "at".into(),
                    text: orig.to_string(),
                    rid: value_i64(&n["rid"]),
                    ..Default::default()
                });
            }
        } else if node_type == "RICH_TEXT_NODE_TYPE_WEB" {
            let jump = first_str(n, &["jump_url", "url"]);
            // Never render a naked long URL: official shows a short label.
            let orig_is_url = orig.starts_with("http://") || orig.starts_with("https://")
                || orig.starts_with("//") || orig.starts_with("www.");
            let text = if orig.is_empty() || orig_is_url {
                if jump.contains("/toy/") || jump.contains("biligame") { "查看详情" } else { "网页链接" }
            } else { orig };
            if !text.is_empty() {
                out.push(RichSegment {
                    kind: "web".into(),
                    text: text.to_string(),
                    jump_url: normalize_url(jump),
                    ..Default::default()
                });
            }
        } else if node_type == "RICH_TEXT_NODE_TYPE_GOODS" {
            // Goods node payload shape varies (goods object or flat fields);
            // read tolerantly, never invent title/price.
            let g = if n["goods"].is_object() { &n["goods"] } else { n };
            let title = {
                let t = first_str(g, &["title", "name", "goods_name"]);
                if t.is_empty() { orig } else { t }
            };
            if !title.is_empty() {
                out.push(RichSegment {
                    kind: "goods".into(),
                    text: title.to_string(),
                    url: normalize_url(first_str(g, &["cover", "image", "pic", "img"])),
                    jump_url: normalize_url(first_str(g, &["jump_url", "url", "link"])),
                    price: first_str(g, &["price_text", "price", "sale_price"]).to_string(),
                    ..Default::default()
                });
            }
        } else if !orig.is_empty() {
            out.push(RichSegment {
                kind: "text".into(),
                text: orig.to_string(),
                ..Default::default()
            });
        }
    }
    out
}

/// Author decorations from module_author (also reused for up_list entries).
/// Field names verified against the web-dynamic payload: pendant{image,
/// image_enhance}, official/official_verify{type,desc}, vip{type,status,
/// nickname_color,avatar_subscript_url}, decorate/decoration_card/
/// decorate_card{card_url,big_card_url}. Missing = empty/-1, never faked.
struct AuthorDecor {
    pendant: String,
    official_type: i32,
    official_desc: String,
    vip_type: i32,
    vip_status: i32,
    name_color: String,
    vip_subscript_url: String,
    decoration_url: String,
}

fn parse_author_decor(author: &Value) -> AuthorDecor {
    let pendant = first_str(&author["pendant"], &["image_enhance", "image"]);
    let official = if author["official"].is_object() {
        &author["official"]
    } else {
        &author["official_verify"]
    };
    let official_type = if official.is_object() && !official["type"].is_null() {
        value_i64(&official["type"]) as i32
    } else {
        -1
    };
    let vip = &author["vip"];
    let decoration = [
        first_str(&author["decorate"], &["card_url", "big_card_url", "image"]),
        first_str(&author["decoration_card"], &["card_url", "big_card_url", "image"]),
        first_str(&author["decorate_card"], &["card_url", "big_card_url", "image"]),
    ]
    .into_iter()
    .find(|u| !u.is_empty())
    .unwrap_or("");
    AuthorDecor {
        pendant: normalize_url(pendant),
        official_type,
        official_desc: official["desc"].as_str().unwrap_or("").to_string(),
        vip_type: value_i64(&vip["type"]) as i32,
        vip_status: value_i64(&vip["status"]) as i32,
        name_color: vip["nickname_color"].as_str().unwrap_or("").to_string(),
        vip_subscript_url: normalize_url(
            vip["avatar_subscript_url"].as_str().unwrap_or(""),
        ),
        decoration_url: normalize_url(decoration),
    }
}

/// Action line under the author name. Prefer the API pub_action verbatim;
/// otherwise derive from kind/labels (直播回放稿件单独标注).
fn dynamic_action_text(author: &Value, kind: &str, labels: &[String], is_article: bool, live_room_id: i64) -> String {
    let pub_action = author["pub_action"].as_str().unwrap_or("").trim();
    if !pub_action.is_empty() {
        return pub_action.to_string();
    }
    if labels.iter().any(|l| l.contains("直播回放")) {
        return "投稿了直播回放".to_string();
    }
    match kind {
        "av" => "投稿了视频".to_string(),
        "article" => "投稿了文章".to_string(),
        "live_rcmd" | "live" => "直播了".to_string(),
        "forward" => "转发了动态".to_string(),
        "pgc" => "更新了".to_string(),
        "music" => "投稿了音频".to_string(),
        _ if is_article => "投稿了文章".to_string(),
        _ if live_room_id > 0 => "直播了".to_string(),
        _ => String::new(),
    }
}

/// Goods small card from module_dynamic.additional (ADDITIONAL_TYPE_GOODS).
/// Returns (title, cover, price, jump_url); empty title = no card.
fn parse_goods_card(dynamic: &Value) -> (String, String, String, String) {
    let additional = &dynamic["additional"];
    if !additional.is_object() {
        return Default::default();
    }
    let ty = additional["type"].as_str().unwrap_or("");
    if !ty.is_empty() && ty != "ADDITIONAL_TYPE_GOODS" {
        return Default::default();
    }
    let goods = &additional["goods"];
    let item = goods["items"]
        .as_array()
        .and_then(|a| a.first())
        .cloned()
        .unwrap_or_else(|| goods.clone());
    if !item.is_object() {
        return Default::default();
    }
    (
        first_str(&item, &["title", "name", "goods_name"]).to_string(),
        normalize_url(first_str(&item, &["cover", "image", "pic", "img"])),
        first_str(&item, &["price_text", "price", "sale_price"]).to_string(),
        normalize_url(first_str(&item, &["jump_url", "url", "link"])),
    )
}

/// Opus body paragraphs (summary.paragraphs / desc.paragraphs): newer
/// 图文 payloads carry the real body here while rich_text_nodes may be
/// empty. Walk nodes in order collecting word/text/orig_text leaves;
/// pic paragraphs contribute no text (images come from opus.pics).
fn paragraphs_text(paragraphs: &Value) -> String {
    fn walk(v: &Value, out: &mut String) {
        match v {
            Value::Object(map) => {
                for key in ["words", "orig_text", "text"] {
                    if let Some(t) = map.get(key).and_then(|x| x.as_str()) {
                        if !t.is_empty() && (key != "text" || map.contains_key("node_type")
                            || map.contains_key("type")) {
                            out.push_str(t);
                            return;
                        }
                    }
                }
                for (k, child) in map {
                    if k == "pic" || k == "pics" || k == "emoji" { continue; }
                    walk(child, out);
                }
            }
            Value::Array(arr) => for c in arr { walk(c, out); },
            _ => {}
        }
    }
    let mut out = String::new();
    if let Some(arr) = paragraphs.as_array() {
        for para in arr {
            let before = out.len();
            walk(para, &mut out);
            if out.len() > before && !out.ends_with('\n') { out.push('\n'); }
        }
    }
    out.trim().to_string()
}

fn body_segments(desc: &Value) -> Vec<RichSegment> {
    if let Some(t) = desc.as_str().filter(|t| !t.trim().is_empty()) {
        return segmentize_reply_message(t, &Value::Null);
    }
    let segs = dynamic_desc_segments(desc);
    let para = paragraphs_text(&desc["paragraphs"]);
    if para.chars().count() > segments_text(&segs).trim().chars().count() {
        return segmentize_reply_message(&para, &Value::Null);
    }
    segs
}

fn dynamic_desc_segments(desc: &Value) -> Vec<RichSegment> {
    let segs = rich_segments_from_nodes(&desc["rich_text_nodes"]);
    if !segs.is_empty() {
        return segs;
    }
    let text = desc["text"].as_str().unwrap_or("");
    if text.trim().is_empty() {
        Vec::new()
    } else {
        // No node data: still segmentize pack tokens so UI can placeholder them.
        segmentize_reply_message(text, &Value::Null)
    }
}

fn segments_text(segs: &[RichSegment]) -> String {
    segs.iter().map(|s| s.text.as_str()).collect::<Vec<_>>().join("")
}

/// Merge the two body sources of a 图文/opus dynamic: module_dynamic.desc
/// and major.opus.summary. Both carry real body text in the wild and the
/// previous "summary only when desc is empty" rule silently dropped text.
/// Only true duplicates collapse: identical -> one copy; one containing
/// the other -> the fuller copy; otherwise both, desc first.
fn merge_body_segments(desc: Vec<RichSegment>, summary: Vec<RichSegment>) -> Vec<RichSegment> {
    let desc_text = segments_text(&desc);
    let summary_text = segments_text(&summary);
    let (d, s) = (desc_text.trim(), summary_text.trim());
    if d.is_empty() {
        return summary;
    }
    if s.is_empty() || d == s || d.contains(s) {
        return desc;
    }
    if s.contains(d) {
        return summary;
    }
    let mut out = desc;
    out.push(RichSegment {
        kind: "text".into(),
        text: "\n".into(),
        ..Default::default()
    });
    out.extend(summary);
    out
}

/// Quoted video small card under 图文 (module_dynamic.additional
/// ADDITIONAL_TYPE_UGC): official feed shows it below the images.
fn parse_additional_ugc(dynamic: &Value, author: &Value) -> Option<DynamicItem> {
    let add = &dynamic["additional"];
    let ty = add["type"].as_str().unwrap_or("");
    if !ty.contains("UGC") { return None; }
    let ugc = &add["ugc"];
    if !ugc.is_object() { return None; }
    let jump = first_str(ugc, &["jump_url", "url"]);
    let bvid = ugc["bvid"].as_str().map(|s| s.to_string())
        .filter(|s| s.starts_with("BV"))
        .or_else(|| {
            let i = jump.find("BV")?;
            let tail: String = jump[i..].chars().take_while(|c| c.is_ascii_alphanumeric()).collect();
            if tail.len() >= 10 { Some(tail) } else { None }
        })?;
    let mut card = parse_dynamic_archive(&serde_json::json!({
        "bvid": bvid,
        "aid": ugc["aid"],
        "title": ugc["title"],
        "cover": ugc["cover"],
        "duration_text": ugc["duration_text"],
        "stat": {"play": ugc["stat"]["play"], "danmaku": ugc["stat"]["danmaku"]}
    }), author)?;
    if card.view <= 0 { card.view = value_i64(&ugc["stat"]["play"]); }
    if card.danmaku <= 0 { card.danmaku = value_i64(&ugc["stat"]["danmaku"]); }
    if card.duration <= 0 { card.duration = value_i64(&ugc["duration"]); }
    let mut item = DynamicItem::default();
    // Referenced-UGC author lives under ugc.author / ugc.owner in the wild.
    let ugc_author = if ugc["author"].is_object() { &ugc["author"] }
        else if ugc["owner"].is_object() { &ugc["owner"] }
        else { &add["author"] };
    let pick = |a: &str, b: &str| if a.is_empty() { b.to_string() } else { a.to_string() };
    item.author_name = pick(first_str(ugc_author, &["name", "uname"]),
        first_str(ugc, &["author_name", "up_name", "uname"]));
    item.author_face = normalize_url(&pick(first_str(ugc_author, &["face", "avatar"]),
        first_str(ugc, &["author_face", "up_face", "face"])));
    item.author_mid = value_i64(&ugc_author["mid"]);
    if item.author_mid <= 0 { item.author_mid = value_i64(&ugc["author_mid"]); }
    item.kind = "av".into();
    item.title = card.title.clone();
    item.video = Some(card);
    item.body_kind = "video".into();
    Some(item)
}

/// Parse one dynamic entry tolerantly: unknown/missing modules degrade to
/// empty fields instead of dropping the whole entry. `depth` caps forwarding.
fn parse_dynamic_item(item: &Value, depth: usize) -> Option<DynamicItem> {
    if !item.is_object() {
        return None;
    }
    let modules = &item["modules"];
    // Forwarded originals sometimes carry author outside module_author.
    let author_owned;
    let author = if modules["module_author"].is_object()
        && !modules["module_author"]["name"].as_str().unwrap_or("").is_empty() {
        &modules["module_author"]
    } else if item["author"].is_object() {
        &item["author"]
    } else if modules["module_author"].is_object() {
        &modules["module_author"]
    } else {
        author_owned = serde_json::json!({
            "name": first_str(item, &["author_name", "uname", "up_name"]),
            "mid": item["author_mid"].clone(),
            "face": first_str(item, &["author_face", "face", "up_face"]),
        });
        &author_owned
    };
    let dynamic = &modules["module_dynamic"];
    let major = &dynamic["major"];
    let stat = &modules["module_stat"];

    let mut segments = body_segments(&dynamic["desc"]);
    let mut text = segments
        .iter()
        .map(|seg| seg.text.as_str())
        .collect::<Vec<_>>()
        .join("");
    let mut title = String::new();
    let mut images: Vec<String> = Vec::new();
    let mut image_metas: Vec<DynamicImage> = Vec::new();
    let push_image = |url: String, w: i64, h: i64,
                          images: &mut Vec<String>, metas: &mut Vec<DynamicImage>| {
        if url.is_empty() || images.iter().any(|x| x == &url) {
            return;
        }
        images.push(url.clone());
        metas.push(DynamicImage { url, width: w as i32, height: h as i32 });
    };
    let mut video = None;
    let mut live_room_id = 0i64;
    let mut live_status = -1i32;
    let mut live_online = 0i64;

    if major["archive"].is_object() {
        video = parse_dynamic_archive(&major["archive"], author);
    }
    if let Some(draw_items) = major["draw"]["items"].as_array() {
        for img in draw_items {
            if let Some(src) = img["src"].as_str().filter(|s| !s.is_empty()) {
                push_image(original_image_url(src), value_i64(&img["width"]),
                           value_i64(&img["height"]), &mut images, &mut image_metas);
            }
        }
    }
    // Opus (图文) style: summary carries rich nodes, pics carry images.
    let opus = &major["opus"];
    if opus.is_object() {
        if title.is_empty() {
            title = opus["title"].as_str().unwrap_or("").to_string();
        }
        {
            let summary_segments = body_segments(&opus["summary"]);
            segments = merge_body_segments(segments, summary_segments);
            text = segments_text(&segments);
        }
        if let Some(pics) = opus["pics"].as_array() {
            for pic in pics {
                if let Some(src) = pic["url"].as_str().filter(|s| !s.is_empty()) {
                    push_image(original_image_url(src), value_i64(&pic["width"]),
                               value_i64(&pic["height"]), &mut images, &mut image_metas);
                }
            }
        }
    }
    let article = &major["article"];
    let mut article_id = 0i64;
    let mut article_summary = String::new();
    let mut article_cover = String::new();
    let mut article_view = 0i64;
    if article.is_object() {
        title = article["title"].as_str().unwrap_or("").to_string();
        article_id = value_i64(&article["id"]);
        article_summary = article["desc"].as_str().unwrap_or("").to_string();
        article_view = {
            let n = value_i64(&article["stat"]["view"]);
            if n > 0 { n } else if let Some(t) = article["view"].as_str() {
                parse_count_text(t)
            } else { value_i64(&article["view"]) }
        };
        if let Some(c) = article["covers"].as_array().and_then(|a| a.first()).and_then(|c| c.as_str()) {
            article_cover = normalize_url(c);
        }
        // Article summary stays separate, but never clear an existing
        // 图文/opus body: payloads carrying both used to lose all text.
        if !opus.is_object() && segments_text(&segments).trim().is_empty() {
            text = String::new();
            segments = Vec::new();
        }
        if let Some(covers) = article["covers"].as_array() {
            for c in covers {
                if let Some(src) = c.as_str().filter(|s| !s.is_empty()) {
                    push_image(normalize_url(src), 0, 0, &mut images, &mut image_metas);
                }
            }
        }
    }
    // Live recommendation: major.live_rcmd.content is a JSON string.
    if let Some(content) = major["live_rcmd"]["content"].as_str() {
        if let Ok(parsed) = serde_json::from_str::<Value>(content) {
            let info = &parsed["live_play_info"];
            live_room_id = value_i64(&info["room_id"]);
            live_status = live_status_of(info, &parsed);
            live_online = [
                value_i64(&info["online"]),
                value_i64(&info["watched_show"]["num"]),
                value_i64(&info["online_count"]),
                value_i64(&parsed["online"]),
            ]
            .into_iter()
            .find(|n| *n > 0)
            .unwrap_or(0);
            if title.is_empty() {
                title = info["title"].as_str().unwrap_or("").to_string();
            }
            if let Some(cover) = info["cover"].as_str().filter(|s| !s.is_empty()) {
                push_image(normalize_url(cover), 0, 0, &mut images, &mut image_metas);
            }
        }
    }
    for key in ["common", "music", "pgc", "ugc_season", "courses"] {
        let card = &major[key];
        if card.is_object() {
            if title.is_empty() {
                title = card["title"].as_str().unwrap_or("").to_string();
            }
            if text.is_empty() {
                text = card["desc"].as_str().unwrap_or("").to_string();
            }
            if images.is_empty() {
                if let Some(cover) = card["cover"].as_str().filter(|s| !s.is_empty()) {
                    push_image(normalize_url(cover), 0, 0, &mut images, &mut image_metas);
                }
            }
        }
    }

    if live_status < 0 {
        let st = live_status_of(author, item);
        if st >= 0 && live_room_id > 0 { live_status = st; }
    }
    let labels = video.as_ref().map(|v| v.labels.clone()).unwrap_or_default();
    let forward = if depth < 2 && item["orig"].is_object() {
        parse_dynamic_item(&item["orig"], depth + 1).map(Box::new)
    } else if depth < 2 {
        parse_additional_ugc(dynamic, author).map(Box::new)
    } else {
        None
    };

    let raw_kind = item["type"].as_str().unwrap_or("");
    let kind = if !raw_kind.is_empty() {
        raw_kind
            .strip_prefix("DYNAMIC_TYPE_")
            .unwrap_or(raw_kind)
            .to_lowercase()
    } else if forward.is_some() {
        "forward".to_string()
    } else if video.is_some() {
        "av".to_string()
    } else if !images.is_empty() {
        "draw".to_string()
    } else {
        "word".to_string()
    };

    // Official payload carries the exact comment target in basic.*
    let basic_oid: i64 = item["basic"]["comment_id_str"]
        .as_str()
        .and_then(|v| v.parse().ok())
        .unwrap_or_else(|| value_i64(&item["basic"]["comment_id"]));
    let basic_type = value_i64(&item["basic"]["comment_type"]) as i32;
    let (comment_oid, comment_type) = if basic_oid > 0 && basic_type > 0 {
        (basic_oid, basic_type)
    } else {
        dynamic_comment_target(
            &kind,
            item["id_str"].as_str().unwrap_or(""),
            video.as_ref().map(|v| v.aid).unwrap_or(0),
            value_i64(&article["id"]),
        )
    };
    // 图文去重只去真重复: when the title is the body (or its first line),
    // keep the full body and drop the title — never drop the body, which
    // is what hid 图文 text behind a 2-line truncated title before.
    if !title.trim().is_empty() && !text.trim().is_empty() {
        let (tt, bt) = (title.trim(), text.trim());
        if bt == tt || bt.strip_prefix(tt).is_some_and(|rest| rest.starts_with('\n')) {
            title = String::new();
        }
    }
    let body_kind = if article.is_object() && !opus.is_object() {
        "article"
    } else if video.is_some() {
        "video"
    } else if live_room_id > 0 {
        "live"
    } else if forward.is_some() && text.is_empty() && images.is_empty() {
        "forward"
    } else if !text.trim().is_empty() && !images.is_empty() {
        "text_image"
    } else if !images.is_empty() {
        "image_only"
    } else {
        "text_only"
    }
    .to_string();
    let is_article = (article.is_object() && !opus.is_object()) || kind == "article";
    let is_paid = is_paid_payload(&major["archive"])
        || is_paid_payload(item)
        || is_paid_payload(dynamic)
        || is_paid_payload(author)
        || labels.iter().any(|l| l.contains("付费") || l.contains("充电"))
        || forward.as_ref().map(|f| f.is_paid).unwrap_or(false);
    let is_ad = is_ad_payload(item, modules, &kind)
        || is_game_promo_payload(item, modules, &segments, &title, &text)
        || forward.as_ref().map(|f| f.is_ad).unwrap_or(false);
    let decor = parse_author_decor(author);
    let action_text = dynamic_action_text(author, &kind, &labels, is_article, live_room_id);
    let (mut goods_title, mut goods_cover, mut goods_price, mut goods_jump_url) =
        parse_goods_card(dynamic);
    if goods_title.is_empty() {
        // Fall back to a goods rich node in the body segments.
        if let Some(seg) = segments.iter().find(|seg| seg.kind == "goods") {
            goods_title = seg.text.clone();
            goods_cover = seg.url.clone();
            goods_price = seg.price.clone();
            goods_jump_url = seg.jump_url.clone();
        }
    }
    let entry = DynamicItem {
        id_str: item["id_str"].as_str().unwrap_or("").to_string(),
        kind,
        author_name: author["name"].as_str().unwrap_or("").to_string(),
        author_mid: value_i64(&author["mid"]),
        author_face: normalize_url(author["face"].as_str().unwrap_or("")),
        pub_ts: value_i64(&author["pub_ts"]),
        pub_time: author["pub_time"].as_str().unwrap_or("").to_string(),
        text,
        segments,
        comment_oid,
        comment_type,
        title,
        images,
        image_metas,
        body_kind,
        video,
        live_room_id,
        live_status,
        labels,
        forward,
        forward_count: value_i64(&stat["forward"]["count"]),
        comment_count: value_i64(&stat["comment"]["count"]),
        like_count: value_i64(&stat["like"]["count"]),
        is_article,
        article_id,
        article_summary,
        article_cover,
        article_view,
        action_text,
        author_pendant: decor.pendant,
        author_official_type: decor.official_type,
        author_official_desc: decor.official_desc,
        author_vip_type: decor.vip_type,
        author_vip_status: decor.vip_status,
        author_name_color: decor.name_color,
        author_vip_subscript_url: decor.vip_subscript_url,
        decoration_url: decor.decoration_url,
        live_online,
        goods_title,
        goods_cover,
        goods_price,
        goods_jump_url,
        is_paid,
        is_ad,
    };
    let has_content = entry.is_article
        || !entry.text.is_empty()
        || !entry.title.is_empty()
        || !entry.images.is_empty()
        || entry.video.is_some()
        || entry.forward.is_some()
        || entry.live_room_id > 0
        || !entry.goods_title.is_empty();
    if has_content {
        Some(entry)
    } else {
        None
    }
}

/// Comment thread target for a dynamic entry.
fn dynamic_comment_target(kind: &str, id_str: &str, video_aid: i64, article_id: i64) -> (i64, i32) {
    if video_aid > 0 {
        return (video_aid, 1);
    }
    if kind == "article" && article_id > 0 {
        return (article_id, 12);
    }
    let oid = id_str.trim().parse::<i64>().unwrap_or(0);
    (oid, 17)
}


fn html_unescape(s: &str) -> String {
    s.replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
}

fn strip_tags(html: &str) -> String {
    let mut out = String::new();
    let mut in_tag = false;
    for ch in html.chars() {
        match ch {
            '<' => in_tag = true,
            '>' => in_tag = false,
            _ if !in_tag => out.push(ch),
            _ => {}
        }
    }
    html_unescape(&out).trim().to_string()
}

const MAX_ARTICLE_HTML_DEPTH: usize = 64;

/// Parse article body HTML into paragraph/heading/image/quote nodes.
fn parse_article_nodes(html: &str) -> Vec<ArticleNode> {
    parse_article_nodes_depth(html, 0)
}

fn parse_article_nodes_depth(html: &str, depth: usize) -> Vec<ArticleNode> {
    let mut nodes = Vec::new();
    let lower = html.to_ascii_lowercase();
    let mut pos = 0usize;
    while pos < html.len() {
        let Some(rel) = lower[pos..].find('<') else { break };
        let start = pos + rel;
        let Some(end_rel) = html[start..].find('>') else { break };
        let tag = lower[start + 1..start + end_rel].trim().to_string();
        let tag_name: String = tag.chars().take_while(|c| c.is_ascii_alphanumeric()).collect();
        let after = start + end_rel + 1;
        if tag_name == "img" {
            let raw = &html[start..after];
            for attr in ["data-src=\"", "src=\""] {
                if let Some(i) = raw.find(attr) {
                    let rest = &raw[i + attr.len()..];
                    if let Some(j) = rest.find('"') {
                        let url = normalize_url(&rest[..j]);
                        if !url.is_empty() {
                            nodes.push(ArticleNode {
                                kind: "image".into(), url, ..Default::default()
                            });
                        }
                    }
                    break;
                }
            }
            pos = after;
            continue;
        }
        let (kind, level) = match tag_name.as_str() {
            "h1" => ("heading", 1),
            "h2" => ("heading", 2),
            "h3" | "h4" => ("heading", 3),
            "blockquote" => ("quote", 0),
            "p" | "li" => ("paragraph", 0),
            _ => { pos = after; continue; }
        };
        if tag.starts_with('/') {
            pos = after;
            continue;
        }
        let close = format!("</{}>", tag_name);
        let inner_end = lower[after..].find(&close).map(|i| after + i).unwrap_or(html.len());
        let inner = &html[after..inner_end];
        // Images nested inside a paragraph still become image nodes.
        if depth < MAX_ARTICLE_HTML_DEPTH && inner.to_ascii_lowercase().contains("<img") {
            nodes.extend(parse_article_nodes_depth(inner, depth + 1));
        }
        let text = strip_tags(inner);
        if !text.is_empty() {
            nodes.push(ArticleNode {
                kind: kind.into(), text, level, ..Default::default()
            });
        }
        pos = if inner_end < html.len() { inner_end + close.len() } else { html.len() };
    }
    nodes
}

fn parse_article_detail(json: &Value, fallback_id: i64) -> ArticleDetail {
    let d = &json["data"];
    let cover = d["banner_url"].as_str().filter(|s| !s.is_empty())
        .or_else(|| d["image_urls"].as_array()
            .and_then(|a| a.first()).and_then(|c| c.as_str()))
        .unwrap_or("");
    ArticleDetail {
        id: {
            let n = value_i64(&d["id"]);
            if n > 0 { n } else { fallback_id }
        },
        title: d["title"].as_str().unwrap_or("").to_string(),
        summary: d["summary"].as_str().unwrap_or("").to_string(),
        cover: normalize_url(cover),
        author_name: d["author"]["name"].as_str().unwrap_or("").to_string(),
        author_mid: value_i64(&d["author"]["mid"]),
        author_face: normalize_url(d["author"]["face"].as_str().unwrap_or("")),
        view: value_i64(&d["stats"]["view"]),
        reply: value_i64(&d["stats"]["reply"]),
        like: value_i64(&d["stats"]["like"]),
        nodes: parse_article_nodes(d["content"].as_str().unwrap_or("")),
    }
}

fn parse_dynamic_up_list(json: &Value) -> Vec<DynamicUp> {
    let up = &json["data"]["up_list"];
    let arr = up["items"].as_array().or_else(|| up.as_array());
    let Some(arr) = arr else { return Vec::new() };
    arr.iter()
        .filter_map(|u| {
            let mid = value_i64(&u["mid"]);
            if mid <= 0 {
                return None;
            }
            let live_room_id = {
                let r = value_i64(&u["room_id"]);
                if r > 0 { r } else { value_i64(&u["live_room_id"]) }
            };
            let mut live_status = live_status_of(u, u);
            if live_status < 0 && u["is_live"].is_boolean() {
                live_status = if u["is_live"].as_bool().unwrap_or(false) { 1 } else { 0 };
            }
            let decor = parse_author_decor(u);
            Some(DynamicUp {
                mid,
                name: u["uname"].as_str().or_else(|| u["name"].as_str()).unwrap_or("").to_string(),
                face: normalize_url(u["face"].as_str().unwrap_or("")),
                has_update: u["has_update"].as_bool().unwrap_or(false)
                    || value_i64(&u["update_num"]) > 0,
                live_status,
                live_room_id,
                pendant: decor.pendant,
                official_type: decor.official_type,
                vip_type: decor.vip_type,
                vip_status: decor.vip_status,
            })
        })
        .collect()
}

/// Portal response shapes vary: data.up_list{items,live_count},
/// data{live_users,up_list}, or a bare items array. Parse tolerantly;
/// live entries are merged in (marked live) ahead of update entries.
fn parse_portal_up_list(json: &Value) -> (Vec<DynamicUp>, i64) {
    let data = &json["data"];
    let mut out: Vec<DynamicUp> = Vec::new();
    let push = |u: &Value, force_live: bool, out: &mut Vec<DynamicUp>| {
        let mid = value_i64(&u["mid"]).max(value_i64(&u["uid"]));
        if mid <= 0 { return; }
        if let Some(existing) = out.iter_mut().find(|e| e.mid == mid) {
            if force_live { existing.live_status = 1; }
            if existing.live_room_id <= 0 {
                existing.live_room_id = value_i64(&u["room_id"]).max(value_i64(&u["live_room_id"]));
            }
            if u["has_update"].as_bool().unwrap_or(false) { existing.has_update = true; }
            return;
        }
        let decor = parse_author_decor(u);
        let mut live_status = live_status_of(u, u);
        if force_live { live_status = 1; }
        if live_status < 0 && u["is_live"].is_boolean() {
            live_status = if u["is_live"].as_bool().unwrap_or(false) { 1 } else { 0 };
        }
        out.push(DynamicUp {
            mid,
            name: u["uname"].as_str().or_else(|| u["name"].as_str()).unwrap_or("").to_string(),
            face: normalize_url(u["face"].as_str().unwrap_or("")),
            has_update: u["has_update"].as_bool().unwrap_or(false) || value_i64(&u["update_num"]) > 0,
            live_status,
            live_room_id: value_i64(&u["room_id"]).max(value_i64(&u["live_room_id"])),
            pendant: decor.pendant,
            official_type: decor.official_type,
            vip_type: decor.vip_type,
            vip_status: decor.vip_status,
        });
    };
    // Real shape (PiliPlus FollowUpModel): live_users is an OBJECT
    // {count, items:[...]}, not a bare array; tolerate both + list/users.
    let live_obj = if data["live_users"].is_object() || data["live_users"].is_array() {
        &data["live_users"]
    } else { &data["up_list"]["live_users"] };
    let live_arr = live_obj.as_array()
        .or_else(|| live_obj["items"].as_array())
        .or_else(|| live_obj["list"].as_array())
        .or_else(|| live_obj["users"].as_array());
    if let Some(live) = live_arr {
        for u in live { push(u, true, &mut out); }
    } else if live_obj.is_object() {
        let keys: Vec<&str> = live_obj.as_object().map(|m| m.keys().map(|k| k.as_str()).collect()).unwrap_or_default();
        eprintln!("[portal] live_users unparsed keys={keys:?}");
    }
    let items = data["up_list"]["items"].as_array()
        .or_else(|| data["up_list"].as_array())
        .or_else(|| data["items"].as_array());
    if let Some(items) = items {
        for u in items { push(u, false, &mut out); }
    }
    let live_count = [value_i64(&data["live_users"]["count"]),
        value_i64(&data["live_users"]["total"]),
        value_i64(&data["up_list"]["live_users"]["count"]),
        value_i64(&data["up_list"]["live_count"]),
        value_i64(&data["live_count"]), value_i64(&data["up_list"]["live_num"])]
        .into_iter().find(|n| *n > 0)
        .unwrap_or_else(|| out.iter().filter(|u| u.live_status == 1).count() as i64);
    if live_count <= 0 {
        let keys: Vec<&str> = data.as_object().map(|m| m.keys().map(|k| k.as_str()).collect()).unwrap_or_default();
        let up_keys: Vec<&str> = data["up_list"].as_object().map(|m| m.keys().map(|k| k.as_str()).collect()).unwrap_or_default();
        eprintln!("[portal] no live parsed data_keys={keys:?} up_list_keys={up_keys:?} ups={}", out.len());
    }
    (out, live_count)
}

fn parse_dynamic_feed_page(json: &Value) -> DynamicFeedPage {
    let dynamics: Vec<DynamicItem> = json["data"]["items"]
        .as_array()
        .map(|arr| {
            arr.iter()
                .filter_map(|item| parse_dynamic_item(item, 0))
                // Ended live dynamics vanish on refresh, like the official
                // feed. Unknown status (-1) is kept: never hide on a guess.
                .filter(|d| !(d.live_room_id > 0 && d.live_status == 0))
                .collect()
        })
        .unwrap_or_default();
    // TV grid has no paid-content toggle: its projection drops paid/ad
    // outright. Phone/Tablet dynamics keep the flags so the settings
    // toggle can reveal them and the UI can count what was filtered.
    let items: Vec<VideoCard> = dynamics
        .iter()
        .filter(|d| !d.is_paid && !d.is_ad)
        .filter_map(|d| d.video.clone())
        .filter(|v| !v.is_paid)
        .collect();
    let offset = json["data"]["offset"].as_str().unwrap_or("").to_string();
    let has_more = json["data"]["has_more"].as_bool().unwrap_or(false) && !offset.is_empty();
    let up_list = parse_dynamic_up_list(json);
    let live_up_count = {
        let api = [
            value_i64(&json["data"]["up_list"]["live_count"]),
            value_i64(&json["data"]["up_list"]["live_num"]),
            value_i64(&json["data"]["live_count"]),
        ]
        .into_iter()
        .find(|n| *n > 0)
        .unwrap_or(0);
        if api > 0 {
            api
        } else {
            up_list.iter().filter(|u| u.live_status == 1).count() as i64
        }
    };
    DynamicFeedPage {
        items,
        dynamics,
        up_list,
        live_up_count,
        offset,
        has_more,
    }
}

/// Parse one live WS/TCP event JSON in Rust (Java only renders).
/// DANMU_MSG info layout (verified): [1]=text, [2]=[uid,uname,is_admin,...],
/// [3]=[medal_level,medal_name,anchor_uname,room_id,medal_color,...],
/// [4]=[user_level,...]. INTERACT_WORD data: msg_type 1=enter 2=follow
/// 3=share, uid/uname, fans_medal{medal_name,medal_level}.
/// Paid/commerce events (SUPER_CHAT, gifts, guard buys) return None.
pub fn parse_live_danmaku_event(json: &Value) -> Option<LiveDanmakuMsg> {
    let cmd = json["cmd"].as_str().unwrap_or("");
    if cmd.starts_with("DANMU_MSG") {
        let info = json["info"].as_array()?;
        let text = info.get(1)?.as_str()?.trim().to_string();
        if text.is_empty() {
            return None;
        }
        let user = info.get(2).and_then(|v| v.as_array());
        let medal = info.get(3).and_then(|v| v.as_array());
        let level = info.get(4).and_then(|v| v.as_array());
        let ts = info
            .first()
            .and_then(|v| v.as_array())
            .and_then(|a| a.get(4))
            .map(|v| value_i64(v))
            .unwrap_or(0);
        return Some(LiveDanmakuMsg {
            uid: user.and_then(|u| u.first()).map(|v| value_i64(v)).unwrap_or(0),
            uname: user
                .and_then(|u| u.get(1))
                .and_then(|v| v.as_str())
                .filter(|t| !t.is_empty())
                .unwrap_or("观众")
                .to_string(),
            text,
            timeline: if ts > 0 { ts.to_string() } else { String::new() },
            medal_level: medal.and_then(|m| m.first()).map(|v| value_i64(v) as i32).unwrap_or(0),
            medal_name: medal
                .and_then(|m| m.get(1))
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string(),
            medal_color: medal.and_then(|m| m.get(4)).map(|v| value_i64(v)).unwrap_or(0),
            user_level: level.and_then(|l| l.first()).map(|v| value_i64(v) as i32).unwrap_or(0),
            is_admin: user
                .and_then(|u| u.get(2))
                .map(|v| v.as_bool().unwrap_or(false) || value_i64(v) > 0)
                .unwrap_or(false),
            kind: "danmu".to_string(),
        });
    }
    if cmd.starts_with("INTERACT_WORD") {
        let data = &json["data"];
        let kind = match value_i64(&data["msg_type"]) {
            1 => "enter",
            2 => "follow",
            3 => "share",
            _ => return None,
        };
        let uname = data["uname"].as_str().filter(|t| !t.is_empty())?;
        let medal = &data["fans_medal"];
        return Some(LiveDanmakuMsg {
            uid: value_i64(&data["uid"]),
            uname: uname.to_string(),
            text: String::new(),
            timeline: value_i64(&data["timestamp"]).to_string(),
            medal_name: medal["medal_name"].as_str().unwrap_or("").to_string(),
            medal_level: value_i64(&medal["medal_level"]) as i32,
            kind: kind.to_string(),
            ..Default::default()
        });
    }
    None
}

/// Parse x/relation response: data.attribute 2/6 => following.
pub fn parse_relation(fid: i64, json: &Value) -> RelationInfo {
    let attribute = value_i64(&json["data"]["attribute"]) as i32;
    RelationInfo {
        fid,
        attribute,
        following: attribute == 2 || attribute == 6,
    }
}

fn first_nonempty_str(cands: &[&Value]) -> String {
    for v in cands {
        if let Some(t) = v.as_str().filter(|t| !t.trim().is_empty()) {
            return t.trim().to_string();
        }
    }
    String::new()
}

/// Voice/chat hall detection, multi-path tolerant: area names （交友/语音）,
/// explicit voice/chat markers in type fields, a voice/chat room node, or
/// a non-empty mic-seat list. Numeric type codes are not guessed.
fn detect_voice_room(data: &Value, ri: &Value, area: &str, parent: &str, seats: &[LiveSeat]) -> bool {
    // Tightened: the jiaoyou area alone is a normal video area (co-stream
    // rooms live there) and must NOT swallow video into the voice UI.
    for name in [area, parent] {
        if name.contains("语音") { return true; }
    }
    if ri["title"].as_str().unwrap_or("").contains("语音厅") { return true; }
    for key in ["voice_room", "audio_room"] {
        for v in [&data[key], &ri[key]] {
            if v.is_object() && !v.as_object().map(|o| o.is_empty()).unwrap_or(true) {
                return true;
            }
        }
    }
    for key in ["live_type", "room_type", "special_type", "type", "biz_type"] {
        for v in [&ri[key], &data[key]] {
            if let Some(t) = v.as_str() {
                let low = t.to_ascii_lowercase();
                if low.contains("voice") || low.contains("audio") || t.contains("语音") {
                    return true;
                }
            }
            let name = first_nonempty_str(&[&v["name"], &v["type_name"], &v["desc"]]);
            if name.contains("语音") { return true; }
        }
    }
    !seats.is_empty()
}

/// Explicit co-stream markers + participants, tolerant.
/// battle_rank_entry_info (rank entry in normal rooms) is excluded.
fn parse_co_stream(data: &Value, ri: &Value) -> (bool, Vec<LiveSeat>) {
    let mut flag = false;
    let mut parts: Vec<LiveSeat> = Vec::new();
    for key in ["pk_info", "linkmic_info", "link_mic_info", "co_stream_info",
                "mic_link_info", "pk", "linkmic"] {
        for v in [&data[key], &ri[key]] {
            if !v.is_object() { continue; }
            let status = value_i64(&v["status"]);
            let mut found: Vec<LiveSeat> = Vec::new();
            for arr_key in ["users", "members", "participants", "seats", "list", "anchors"] {
                if let Some(arr) = v[arr_key].as_array() {
                    found = arr.iter().filter_map(parse_live_seat).collect();
                    if !found.is_empty() { break; }
                }
            }
            if status > 0 || !found.is_empty() {
                flag = true;
                if parts.is_empty() { parts = found; }
            }
        }
    }
    (flag, parts.into_iter().take(8).collect())
}

fn parse_live_seat(v: &Value) -> Option<LiveSeat> {
    let user = if v["user"].is_object() { &v["user"] } else { v };
    let uid = [
        value_i64(&user["uid"]),
        value_i64(&user["mid"]),
        value_i64(&user["user_id"]),
        value_i64(&v["uid"]),
    ]
    .into_iter()
    .find(|n| *n > 0)
    .unwrap_or(0);
    let uname = first_nonempty_str(&[
        &user["uname"], &user["name"], &user["nickname"], &user["user_name"], &v["uname"],
    ]);
    if uid <= 0 && uname.is_empty() {
        return None;
    }
    let face = normalize_url(&first_nonempty_str(&[
        &user["face"], &user["avatar"], &user["head_url"], &v["face"],
    ]));
    let heart = [
        value_i64(&v["heart"]),
        value_i64(&v["heart_value"]),
        value_i64(&v["like_count"]),
        value_i64(&v["score"]),
    ]
    .into_iter()
    .find(|n| *n > 0)
    .unwrap_or(0);
    let role = first_nonempty_str(&[&v["role"], &v["role_name"], &user["role"]]);
    let is_admin = v["is_admin"].as_bool().unwrap_or(false)
        || value_i64(&v["is_admin"]) > 0
        || value_i64(&v["admin"]) > 0
        || role.contains('管');
    Some(LiveSeat { uid, uname, face, heart, is_admin })
}

/// Find mic seats under any seat/mic/voice/chat keyed array in the payload
/// (depth-limited walk; first plausible list wins). Empty when absent —
/// no verified seat endpoint exists in reference sources, so this stays
/// tolerant parsing of getInfoByRoom rather than a guessed API.
fn parse_live_seats(data: &Value) -> Vec<LiveSeat> {
    fn walk(v: &Value, depth: usize, out: &mut Vec<LiveSeat>) {
        if !out.is_empty() || depth > 4 {
            return;
        }
        if let Some(obj) = v.as_object() {
            for (k, val) in obj {
                let lk = k.to_ascii_lowercase();
                let hint = lk.contains("seat") || lk == "mic_seats" || lk == "mics";
                if hint {
                    if let Some(arr) = val.as_array() {
                        let seats: Vec<LiveSeat> =
                            arr.iter().filter_map(parse_live_seat).collect();
                        if !seats.is_empty() {
                            *out = seats.into_iter().take(16).collect();
                            return;
                        }
                    }
                }
            }
            for val in obj.values() {
                walk(val, depth + 1, out);
                if !out.is_empty() {
                    return;
                }
            }
        } else if let Some(arr) = v.as_array() {
            for val in arr.iter().take(8) {
                walk(val, depth + 1, out);
                if !out.is_empty() {
                    return;
                }
            }
        }
    }
    let mut out = Vec::new();
    walk(data, 0, &mut out);
    out
}

/// Parse getInfoByRoom payload (extracted for unit tests).
pub fn parse_live_room_info(room_id: i64, json: &Value) -> LiveRoomInfo {
    let data = &json["data"];
    let ri = &data["room_info"];
    let base = &data["anchor_info"]["base_info"];
    let rel = &data["anchor_info"]["relation_info"];
    let area_name = first_nonempty_str(&[&ri["area_name"], &ri["parent_area_name"]]);
    let parent_area_name = first_nonempty_str(&[&ri["parent_area_name"]]);
    let seats = parse_live_seats(data);
    let (is_co_stream, participants) = parse_co_stream(data, ri);
    let is_voice = detect_voice_room(
        data,
        ri,
        &area_name,
        &parent_area_name,
        &seats,
    );
    LiveRoomInfo {
        room_id: ri["room_id"].as_i64().unwrap_or(room_id),
        uid: ri["uid"].as_i64().unwrap_or(0),
        title: ri["title"].as_str().unwrap_or("").to_string(),
        area_name: if area_name.is_empty() { "直播".to_string() } else { area_name },
        online: ri["online"].as_i64().unwrap_or(0),
        live_status: ri["live_status"].as_i64().unwrap_or(1) as i32,
        uname: base["uname"].as_str().unwrap_or("").to_string(),
        face: normalize_url(base["face"].as_str().unwrap_or("")),
        fans: rel["attention"].as_i64().unwrap_or(0),
        like_count: [
            value_i64(&ri["like_info"]["total_likes"]),
            value_i64(&ri["like_info"]["like_count"]),
            value_i64(&ri["like_count"]),
            value_i64(&data["like_info"]["total_likes"]),
        ]
        .into_iter()
        .find(|n| *n > 0)
        .unwrap_or(0),
        is_following: rel["is_follow"].as_bool().unwrap_or(false)
            || value_i64(&rel["is_follow"]) > 0
            || value_i64(&rel["following"]) > 0,
        cover: normalize_url(&first_nonempty_str(&[
            &ri["cover"],
            &ri["user_cover"],
            &ri["keyframe"],
            &ri["system_cover"],
            &data["cover"],
        ])),
        parent_area_name,
        is_voice,
        seats,
        is_co_stream,
        participants,
    }
}

fn parse_live_room_card(v: &Value) -> Option<LiveRoomCard> {
    let room_id = v["roomid"].as_i64().or_else(|| v["room_id"].as_i64())?;
    if room_id <= 0 {
        return None;
    }
    let cover_raw = v["cover"]
        .as_str()
        .filter(|s| !s.is_empty())
        .or_else(|| v["user_cover"].as_str())
        .or_else(|| v["system_cover"].as_str())
        .unwrap_or("");
    Some(LiveRoomCard {
        room_id,
        uid: v["uid"].as_i64().unwrap_or(0),
        title: v["title"].as_str().unwrap_or("").to_string(),
        uname: v["uname"].as_str().unwrap_or("").to_string(),
        face: normalize_url(v["face"].as_str().unwrap_or("")),
        cover: normalize_url(cover_raw),
        area_name: v["area_name"].as_str().unwrap_or("直播").to_string(),
        online: v["online"].as_i64().unwrap_or(0),
    })
}

fn parse_live_stream_info(room_id: i64, req_qn: i32, json: &Value) -> Result<LiveStreamInfo, NetError> {
    let streams = json["data"]["playurl_info"]["playurl"]["stream"]
        .as_array()
        .ok_or_else(|| NetError::Invalid("missing live playurl stream".into()))?;

    let is_portrait = json["data"]["is_portrait"].as_bool().unwrap_or(false)
        || json["data"]["is_portrait"].as_i64().unwrap_or(0) == 1;

    // Priority: 1. HLS fMP4 (low-latency + high-quality) -> 2. HLS TS -> 3. HTTP FLV
    let mut hls_fmp4_urls: Vec<String> = Vec::new();
    let mut hls_ts_urls: Vec<String> = Vec::new();
    let mut flv_urls: Vec<String> = Vec::new();
    let mut hls_fmp4_qn: Option<i32> = None;
    let mut hls_ts_qn: Option<i32> = None;
    let mut flv_qn: Option<i32> = None;
    let mut accept_qn: Vec<i32> = Vec::new();

    for stream in streams {
        let protocol_name = stream["protocol_name"].as_str().unwrap_or("");
        let is_hls_proto = protocol_name == "http_hls";
        let Some(formats) = stream["format"].as_array() else {
            continue;
        };
        for fmt in formats {
            let fmt_name = fmt["format_name"].as_str().unwrap_or("");
            let is_fmp4 = fmt_name == "fmp4";
            let Some(codecs) = fmt["codec"].as_array() else {
                continue;
            };
            for codec in codecs {
                let codec_qn = codec["current_qn"].as_i64().map(|q| q as i32);
                if let Some(arr) = codec["accept_qn"].as_array() {
                    for v in arr {
                        if let Some(q) = v.as_i64() {
                            let qi = q as i32;
                            if !accept_qn.contains(&qi) {
                                accept_qn.push(qi);
                            }
                        }
                    }
                }
                let base_url = codec["base_url"].as_str().unwrap_or("");
                if base_url.is_empty() {
                    continue;
                }
                let Some(url_infos) = codec["url_info"].as_array() else {
                    continue;
                };
                for info in url_infos {
                    let host = info["host"].as_str().unwrap_or("");
                    let extra = info["extra"].as_str().unwrap_or("");
                    if host.is_empty() {
                        continue;
                    }
                    let full = format!("{}{}{}", host, base_url, extra);
                    if is_hls_proto || base_url.contains(".m3u8") {
                        if is_fmp4 {
                            if hls_fmp4_qn.is_none() {
                                hls_fmp4_qn = codec_qn;
                            }
                            hls_fmp4_urls.push(full);
                        } else {
                            if hls_ts_qn.is_none() {
                                hls_ts_qn = codec_qn;
                            }
                            hls_ts_urls.push(full);
                        }
                    } else {
                        if flv_qn.is_none() {
                            flv_qn = codec_qn;
                        }
                        flv_urls.push(full);
                    }
                }
            }
        }
    }

    accept_qn.sort_by(|a, b| b.cmp(a));
    if accept_qn.is_empty() {
        accept_qn = vec![10000, 400, 250, 150];
    }

    let chosen_qn = if !hls_fmp4_urls.is_empty() {
        hls_fmp4_qn.unwrap_or(req_qn)
    } else if !hls_ts_urls.is_empty() {
        hls_ts_qn.unwrap_or(req_qn)
    } else {
        flv_qn.unwrap_or(req_qn)
    };

    let mut ordered_hls = hls_fmp4_urls;
    ordered_hls.extend(hls_ts_urls);

    let (is_hls, mut chosen) = if !ordered_hls.is_empty() {
        (true, ordered_hls)
    } else if !flv_urls.is_empty() {
        (false, flv_urls)
    } else {
        return Err(NetError::Invalid("no playable live stream url found".into()));
    };

    let play_url = chosen.remove(0);
    Ok(LiveStreamInfo {
        room_id,
        play_url,
        backup_urls: chosen,
        is_hls,
        is_portrait,
        qn: chosen_qn,
        accept_qn,
        referer: format!("https://live.bilibili.com/{}", room_id),
        user_agent: DEFAULT_UA.to_string(),
    })
}

/// Effective (display) portrait test honoring rotation metadata: a 1920x1080
/// stream with rotate=90 is displayed as 1080x1920 portrait.
pub fn is_portrait_dimension(width: i32, height: i32, rotate: i32) -> bool {
    if width <= 0 || height <= 0 {
        return false;
    }
    let swapped = matches!(rotate.rem_euclid(360), 90 | 270);
    let (w, h) = if swapped { (height, width) } else { (width, height) };
    h > w
}

/// Parse a Bilibili `dimension` object ({width,height,rotate}) or flat
/// width/height fields. Returns (width, height, rotate), zeros when absent.
pub fn parse_dimension(v: &Value) -> (i32, i32, i32) {
    let dim = if v["dimension"].is_object() { &v["dimension"] } else { v };
    let width = dim["width"].as_i64().unwrap_or(0) as i32;
    let height = dim["height"].as_i64().unwrap_or(0) as i32;
    let rotate = dim["rotate"].as_i64().unwrap_or(0) as i32;
    (width, height, rotate)
}

/// Pick the display size for a play stream: prefer the track matching the
/// served quality, else the largest-area video track with known dimensions.
pub fn stream_dimension(videos: &[DashMediaTrack], quality: i32) -> (i32, i32) {
    let sized: Vec<&DashMediaTrack> = videos
        .iter()
        .filter(|t| t.width > 0 && t.height > 0)
        .collect();
    if let Some(t) = sized.iter().find(|t| t.id == quality) {
        return (t.width, t.height);
    }
    sized
        .iter()
        .max_by_key(|t| (t.width as i64) * (t.height as i64))
        .map(|t| (t.width, t.height))
        .unwrap_or((0, 0))
}

fn parse_dash_track(v: &Value) -> Option<DashMediaTrack> {
    let base_url = v["baseUrl"]
        .as_str()
        .or_else(|| v["base_url"].as_str())?
        .to_string();
    let backup_urls = v["backupUrl"]
        .as_array()
        .or_else(|| v["backup_url"].as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|u| u.as_str().map(|s| s.to_string()))
                .collect()
        })
        .unwrap_or_default();

    Some(DashMediaTrack {
        id: v["id"].as_i64().unwrap_or(0) as i32,
        base_url,
        backup_urls,
        bandwidth: v["bandwidth"].as_i64().unwrap_or(0),
        mime_type: v["mimeType"]
            .as_str()
            .or_else(|| v["mime_type"].as_str())
            .unwrap_or("")
            .to_string(),
        codecs: v["codecs"].as_str().unwrap_or("").to_string(),
        width: v["width"].as_i64().unwrap_or(0) as i32,
        height: v["height"].as_i64().unwrap_or(0) as i32,
        frame_rate: v["frameRate"]
            .as_str()
            .or_else(|| v["frame_rate"].as_str())
            .unwrap_or("")
            .to_string(),
    })
}

fn parse_hot_search_items(json: &Value) -> Vec<HotSearchItem> {
    let arr = json["list"]
        .as_array()
        .or_else(|| json["data"]["trending"]["list"].as_array());
    arr.map(|list| {
        list.iter()
            .filter_map(|v| {
                let keyword = v["keyword"].as_str().unwrap_or("").trim().to_string();
                if keyword.is_empty() {
                    return None;
                }
                let show_name = v["show_name"]
                    .as_str()
                    .filter(|s| !s.trim().is_empty())
                    .unwrap_or(&keyword)
                    .to_string();
                let icon = normalize_url(v["icon"].as_str().unwrap_or(""));
                let tag = v["tag"]
                    .as_str()
                    .filter(|t| !t.is_empty())
                    .map(|t| t.to_string())
                    .unwrap_or_else(|| match v["word_type"].as_i64().unwrap_or(0) {
                        1 => "热".to_string(),
                        2 => "梗".to_string(),
                        3 => "新".to_string(),
                        _ => String::new(),
                    });
                Some(HotSearchItem {
                    keyword,
                    show_name,
                    icon,
                    tag,
                })
            })
            .collect()
    })
    .unwrap_or_default()
}

fn parse_sub_replies_page(json: &Value, pn: i32, ps: i32) -> ReplyPage {
    let items: Vec<ReplyItem> = json["data"]["replies"]
        .as_array()
        .map(|arr| {
            arr.iter()
.map(parse_reply_item)
                .collect()
        })
        .unwrap_or_default();
    let count = json["data"]["page"]["count"].as_i64().unwrap_or(0);
    let loaded = (pn.max(1) as i64 - 1) * (ps as i64) + items.len() as i64;
    let is_end = items.is_empty()
        || (count > 0 && loaded >= count)
        || (count == 0 && (items.len() as i32) < ps);
    let next_offset = if is_end {
        String::new()
    } else {
        (pn + 1).to_string()
    };
    ReplyPage {
        items,
        next_offset,
        is_end,
        total_count: count,
    }
}

fn parse_user_card_info(json: &Value, fallback_mid: i64) -> UserCardInfo {
    let d = &json["data"];
    let c = &d["card"];
    let mid = c["mid"]
        .as_str()
        .and_then(|s| s.parse::<i64>().ok())
        .or_else(|| c["mid"].as_i64())
        .unwrap_or(fallback_mid);
    UserCardInfo {
        mid,
        name: c["name"].as_str().unwrap_or("UP主").to_string(),
        face: normalize_url(c["face"].as_str().unwrap_or("")),
        sign: c["sign"].as_str().unwrap_or("").to_string(),
        level: c["level_info"]["current_level"].as_i64().unwrap_or(0) as i32,
        fans: d["follower"]
            .as_i64()
            .or_else(|| c["fans"].as_i64())
            .unwrap_or(0),
        attention: c["attention"]
            .as_i64()
            .or_else(|| c["friend"].as_i64())
            .unwrap_or(0),
        archive_count: d["archive_count"].as_i64().unwrap_or(0),
        like_num: d["like_num"].as_i64().unwrap_or(0),
        following: d["following"].as_bool().unwrap_or(false),
    }
}

fn parse_space_videos(json: &Value) -> Vec<VideoCard> {
    json["data"]["list"]["vlist"]
        .as_array()
        .map(|arr| {
            arr.iter()
                .filter_map(|v| {
                    let bvid = v["bvid"].as_str().unwrap_or("").to_string();
                    if bvid.is_empty() {
                        return None;
                    }
                    Some(VideoCard {
                        bvid,
                        aid: v["aid"].as_i64().unwrap_or(0),
                        cid: 0,
                        title: v["title"].as_str().unwrap_or("").to_string(),
                        pic: normalize_url(v["pic"].as_str().unwrap_or("")),
                        owner_name: v["author"].as_str().unwrap_or("").to_string(),
                        owner_mid: v["mid"].as_i64().unwrap_or(0),
                        owner_face: String::new(),
                        duration: parse_duration_str(v["length"].as_str().unwrap_or("0:00")),
                        view: v["play"]
                            .as_i64()
                            .unwrap_or_else(|| parse_count_text(v["play"].as_str().unwrap_or("0"))),
                        danmaku: v["video_review"].as_i64().unwrap_or(0),
                        pubdate: v["created"].as_i64().unwrap_or(0),
                        labels: extract_video_labels(v),
        is_paid: is_paid_payload(v),
                        progress: 0,
                    })
                })
                .collect()
        })
        .unwrap_or_default()
}

fn parse_series_space_videos(json: &Value, fallback_mid: i64) -> Vec<VideoCard> {
    json["data"]["archives"]
        .as_array()
        .map(|arr| {
            arr.iter()
                .filter_map(|v| {
                    let bvid = v["bvid"].as_str().unwrap_or("").to_string();
                    if bvid.is_empty() {
                        return None;
                    }
                    Some(VideoCard {
                        bvid,
                        aid: v["aid"].as_i64().unwrap_or(0),
                        cid: 0,
                        title: v["title"].as_str().unwrap_or("").to_string(),
                        pic: normalize_url(v["pic"].as_str().unwrap_or("")),
                        owner_name: String::new(),
                        owner_mid: v["upMid"].as_i64().unwrap_or(fallback_mid),
                        owner_face: String::new(),
                        duration: v["duration"].as_i64().unwrap_or(0),
                        view: v["stat"]["view"].as_i64().unwrap_or(0),
                        danmaku: v["stat"]["danmaku"].as_i64().unwrap_or(0),
                        pubdate: v["pubdate"].as_i64().or_else(|| v["ctime"].as_i64()).unwrap_or(0),
                        labels: extract_video_labels(v),
        is_paid: is_paid_payload(v),
                        progress: 0,
                    })
                })
                .collect()
        })
        .unwrap_or_default()
}

fn extract_dynamic_id_from_str(uri: &str) -> String {
    for marker in ["t.bilibili.com/", "opus/", "dynamic/"] {
        if let Some(pos) = uri.find(marker) {
            let rest = &uri[pos + marker.len()..];
            let id: String = rest.chars().take_while(|c| c.is_ascii_digit()).collect();
            if id.len() >= 6 {
                return id;
            }
        }
    }
    String::new()
}

/// Summary text from a session last_msg: content is a JSON string whose
/// shape depends on msg_type (1 text, 2 image, 5 recalled, 10 notify,
/// 11 archive share, ...). Unknown shapes degrade to a type label.
fn session_summary(last: &Value) -> String {
    if last.is_null() {
        return String::new();
    }
    let msg_type = last["msg_type"].as_i64().unwrap_or(0);
    let content = last["content"].as_str().unwrap_or("");
    if let Ok(inner) = serde_json::from_str::<Value>(content) {
        for key in ["content", "text", "title", "desc"] {
            if let Some(t) = inner[key].as_str().filter(|t| !t.is_empty()) {
                return t.to_string();
            }
        }
    } else if !content.is_empty() && msg_type == 1 {
        return content.to_string();
    }
    match msg_type {
        2 => "[图片]".into(),
        3 => "[语音]".into(),
        4 => "[表情]".into(),
        5 => "[消息已撤回]".into(),
        6 => "[表情]".into(),
        7 => "[分享]".into(),
        10 => "[通知]".into(),
        11 => "[分享视频]".into(),
        12 => "[分享专栏]".into(),
        13 => "[分享图片]".into(),
        18 => "[系统提示]".into(),
        _ => "[消息]".into(),
    }
}

/// UUID v4-shaped device id for web_im send_msg (msg[dev_id]).
fn dev_uuid() -> String {
    let nanos = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let mut x = (nanos as u64) ^ ((nanos >> 64) as u64) ^ 0x9e3779b97f4a7c15;
    let mut bytes = [0u8; 16];
    for b in bytes.iter_mut() {
        x ^= x << 13;
        x ^= x >> 7;
        x ^= x << 17;
        *b = (x & 0xff) as u8;
    }
    bytes[6] = (bytes[6] & 0x0f) | 0x40;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    format!(
        "{:02x}{:02x}{:02x}{:02x}-{:02x}{:02x}-{:02x}{:02x}-{:02x}{:02x}-{:02x}{:02x}{:02x}{:02x}{:02x}{:02x}",
        bytes[0], bytes[1], bytes[2], bytes[3], bytes[4], bytes[5], bytes[6], bytes[7],
        bytes[8], bytes[9], bytes[10], bytes[11], bytes[12], bytes[13], bytes[14], bytes[15]
    )
}

/// Split dynamic body text into create/dyn contents, turning "@name"
/// mentions (from the @ picker) into type=2 nodes with biz_id=uid.
pub fn build_dyn_contents(text: &str, ats: &[Value]) -> Vec<Value> {
    let mut mentions: Vec<(String, i64)> = ats
        .iter()
        .filter_map(|a| {
            let name = a["name"].as_str()?.trim().to_string();
            let uid = a["uid"].as_i64()?;
            if name.is_empty() || uid <= 0 {
                None
            } else {
                Some((format!("@{}", name), uid))
            }
        })
        .collect();
    mentions.sort_by_key(|(m, _)| std::cmp::Reverse(m.len()));
    let mut out = Vec::new();
    let mut rest = text;
    while !rest.is_empty() {
        let mut best: Option<(usize, &str, i64)> = None;
        for (needle, uid) in &mentions {
            if let Some(pos) = rest.find(needle.as_str()) {
                if best.map(|(bp, _, _)| pos < bp).unwrap_or(true) {
                    best = Some((pos, needle.as_str(), *uid));
                }
            }
        }
        match best {
            Some((pos, needle, uid)) => {
                if pos > 0 {
                    out.push(serde_json::json!({
                        "raw_text": &rest[..pos], "type": 1, "biz_id": ""
                    }));
                }
                out.push(serde_json::json!({
                    "raw_text": needle, "type": 2, "biz_id": uid.to_string()
                }));
                rest = &rest[pos + needle.len()..];
            }
            None => {
                out.push(serde_json::json!({
                    "raw_text": rest, "type": 1, "biz_id": ""
                }));
                break;
            }
        }
    }
    if out.is_empty() {
        out.push(serde_json::json!({ "raw_text": "", "type": 1, "biz_id": "" }));
    }
    out
}

/// Parse fetch_session_msgs: API returns newest-first; bubbles want
/// oldest-first. Recalled messages never expose their original content.
pub fn parse_session_msgs(json: &Value, self_mid: i64) -> Vec<PrivateMessage> {
    let mut out: Vec<PrivateMessage> = json["data"]["messages"]
        .as_array()
        .map(|arr| {
            arr.iter()
                .map(|m| {
                    let msg_type = m["msg_type"].as_i64().unwrap_or(0);
                    let recalled = m["msg_status"].as_i64().unwrap_or(0) == 1 || msg_type == 5;
                    let content = m["content"].as_str().unwrap_or("");
                    let inner: Value =
                        serde_json::from_str(content).unwrap_or(Value::Null);
                    let mut text = String::new();
                    let mut image_url = String::new();
                    let mut bvid = String::new();
                    let mut uri = String::new();
                    if recalled {
                        text = "消息已撤回".into();
                    } else {
                        match msg_type {
                            1 | 18 => {
                                text = inner["content"]
                                    .as_str()
                                    .unwrap_or(content)
                                    .to_string();
                            }
                            2 => {
                                image_url = normalize_url(
                                    inner["url"].as_str().unwrap_or(""),
                                );
                                if image_url.is_empty() {
                                    text = "[图片]".into();
                                }
                            }
                            10 => {
                                let title = inner["title"].as_str().unwrap_or("");
                                let body = inner["text"].as_str().unwrap_or("");
                                text = if title.is_empty() {
                                    body.to_string()
                                } else if body.is_empty() {
                                    title.to_string()
                                } else {
                                    format!("{}\n{}", title, body)
                                };
                                uri = inner["jump_uri"]
                                    .as_str()
                                    .filter(|s| !s.is_empty())
                                    .or_else(|| inner["jump_uri_config"]["all_uri"].as_str())
                                    .unwrap_or("")
                                    .to_string();
                            }
                            11 | 12 | 7 => {
                                text = inner["title"]
                                    .as_str()
                                    .filter(|s| !s.is_empty())
                                    .or_else(|| inner["desc"].as_str())
                                    .unwrap_or("[分享]")
                                    .to_string();
                                bvid = inner["bvid"].as_str().unwrap_or("").to_string();
                                if bvid.is_empty() {
                                    bvid = extract_bvid_from_str(
                                        inner["jump_uri"].as_str().unwrap_or(""),
                                    )
                                    .unwrap_or_default();
                                }
                            }
                            _ => {
                                text = session_summary(m);
                            }
                        }
                    }
                    let sender_uid = m["sender_uid"].as_i64().unwrap_or(0);
                    PrivateMessage {
                        seqno: m["msg_seqno"].as_i64().unwrap_or(0),
                        sender_uid,
                        sender_name: String::new(),
                        sender_face: String::new(),
                        msg_type,
                        text,
                        image_url,
                        bvid,
                        uri,
                        timestamp: m["timestamp"].as_i64().unwrap_or(0),
                        is_self: self_mid > 0 && sender_uid == self_mid,
                        recalled,
                    }
                })
                .collect()
        })
        .unwrap_or_default();
    out.sort_by_key(|m| (m.timestamp, m.seqno));
    out
}

pub fn parse_message_sessions(json: &Value) -> Vec<MessageSession> {
    json["data"]["session_list"]
        .as_array()
        .map(|arr| {
            arr.iter()
                .filter_map(|e| {
                    let talker_id = e["talker_id"].as_i64()?;
                    let account = &e["account_info"];
                    let group_name = e["group_name"].as_str().unwrap_or("");
                    let name = account["name"]
                        .as_str()
                        .filter(|n| !n.is_empty())
                        .unwrap_or(group_name)
                        .to_string();
                    let face = account["pic_url"]
                        .as_str()
                        .filter(|n| !n.is_empty())
                        .unwrap_or_else(|| e["group_cover"].as_str().unwrap_or(""))
                        .to_string();
                    let session_ts = e["session_ts"].as_i64().unwrap_or(0);
                    Some(MessageSession {
                        talker_id,
                        session_type: e["session_type"].as_i64().unwrap_or(1),
                        name,
                        face: normalize_url(&face),
                        summary: session_summary(&e["last_msg"]),
                        time_sec: if session_ts > 10_000_000_000 {
                            session_ts / 1_000_000
                        } else {
                            session_ts
                        },
                        unread_count: e["unread_count"].as_i64().unwrap_or(0),
                        is_dnd: e["is_dnd"].as_i64().unwrap_or(0) == 1,
                        is_follow: e["is_follow"].as_i64().unwrap_or(0) == 1,
                        system_msg_type: e["system_msg_type"].as_i64().unwrap_or(0),
                        official_type: -1,
                        live_status: e["live_status"].as_i64().unwrap_or(0),
                    })
                })
                .collect()
        })
        .unwrap_or_default()
}

fn apply_user_cards(sessions: &mut [MessageSession], cards: &Value) {
    let Some(arr) = cards["data"].as_array() else { return };
    for card in arr {
        let mid = card["mid"].as_i64().unwrap_or(0);
        if mid <= 0 {
            continue;
        }
        for s in sessions.iter_mut().filter(|s| s.talker_id == mid) {
            if s.name.is_empty() {
                s.name = card["name"].as_str().unwrap_or("").to_string();
            }
            if s.face.is_empty() {
                s.face = normalize_url(card["face"].as_str().unwrap_or(""));
            }
            s.official_type = card["official_verify"]["type"]
                .as_i64()
                .or_else(|| card["official"]["type"].as_i64())
                .unwrap_or(-1);
        }
    }
}

fn parse_relation_users(json: &Value) -> Vec<RelationUser> {
    json["data"]["list"]
        .as_array()
        .map(|arr| {
            arr.iter()
                .filter_map(|u| {
                    let mid = u["mid"].as_i64()?;
                    if mid <= 0 {
                        return None;
                    }
                    Some(RelationUser {
                        mid,
                        uname: u["uname"].as_str().unwrap_or("用户").to_string(),
                        face: normalize_url(u["face"].as_str().unwrap_or("")),
                        sign: u["sign"].as_str().unwrap_or("").to_string(),
                        attribute: u["attribute"].as_i64().unwrap_or(0) as i32,
                        official_type: u["official_verify"]["type"]
                            .as_i64()
                            .or_else(|| u["official"]["type"].as_i64())
                            .unwrap_or(-1),
                        mtime: u["mtime"].as_i64().unwrap_or(0),
                    })
                })
                .collect()
        })
        .unwrap_or_default()
}

fn parse_unread_count(json: &Value) -> UnreadCount {
    let d = &json["data"];
    let reply = d["reply"].as_i64().unwrap_or(0).max(0);
    let at = d["at"].as_i64().unwrap_or(0).max(0);
    let like = d["like"].as_i64().unwrap_or(0).max(0);
    let sys_msg = d["sys_msg"].as_i64().unwrap_or(0).max(0);
    UnreadCount {
        reply,
        at,
        like,
        sys_msg,
        chat: 0,
        total: reply + at + like + sys_msg,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn make_bangumi_items(count: usize) -> Vec<BangumiItem> {
        (1..=count)
            .map(|i| BangumiItem {
                season_id: i as i64,
                ep_id: 0,
                title: format!("S{}", i),
                cover: String::new(),
                index_show: String::new(),
                score: String::new(),
                stat: String::new(),
                badge: String::new(),
            })
            .collect()
    }

    #[test]
    fn slice_bangumi_window_paginates_wraps_and_handles_edge_cases() {
        let all = make_bangumi_items(30);
        let p1 = slice_bangumi_window(&all, 1, 12);
        let p2 = slice_bangumi_window(&all, 2, 12);
        let p3 = slice_bangumi_window(&all, 3, 12);
        let p0 = slice_bangumi_window(&all, 0, 12);
        let p_neg = slice_bangumi_window(&all, -3, 12);

        assert_eq!(p1.iter().map(|it| it.season_id).collect::<Vec<_>>(), (1..=12).collect::<Vec<_>>());
        assert_eq!(p2.iter().map(|it| it.season_id).collect::<Vec<_>>(), (13..=24).collect::<Vec<_>>());
        assert_eq!(
            p3.iter().map(|it| it.season_id).collect::<Vec<_>>(),
            vec![25, 26, 27, 28, 29, 30, 1, 2, 3, 4, 5, 6]
        );
        assert_eq!(p0.iter().map(|it| it.season_id).collect::<Vec<_>>(), (1..=12).collect::<Vec<_>>());
        assert_eq!(p_neg.iter().map(|it| it.season_id).collect::<Vec<_>>(), (1..=12).collect::<Vec<_>>());

        let small = make_bangumi_items(5);
        let small_p1 = slice_bangumi_window(&small, 1, 12);
        let small_p2 = slice_bangumi_window(&small, 2, 12);
        assert_eq!(small_p1.iter().map(|it| it.season_id).collect::<Vec<_>>(), vec![1, 2, 3, 4, 5]);
        assert_eq!(small_p2.iter().map(|it| it.season_id).collect::<Vec<_>>(), vec![1, 2, 3, 4, 5]);

        assert!(slice_bangumi_window(&[], 1, 12).is_empty());
        assert!(slice_bangumi_window(&all, 1, 0).is_empty());
    }

    #[test]
    fn check_api_code_rejects_missing_or_non_integer_code() {
        assert!(check_api_code(&serde_json::json!({ "code": 0 })).is_ok());

        match check_api_code(&serde_json::json!({})) {
            Err(NetError::Api { code, message }) => {
                assert_eq!(code, -1);
                assert_eq!(message, "missing or invalid api code");
            }
            other => panic!("expected Api(-1), got {:?}", other),
        }

        match check_api_code(&serde_json::json!({ "code": "0", "message": "bad type" })) {
            Err(NetError::Api { code, message }) => {
                assert_eq!(code, -1);
                assert_eq!(message, "bad type");
            }
            other => panic!("expected Api(-1), got {:?}", other),
        }

        match check_api_code(&serde_json::json!({ "code": null })) {
            Err(NetError::Api { code, message }) => {
                assert_eq!(code, -1);
                assert_eq!(message, "missing or invalid api code");
            }
            other => panic!("expected Api(-1), got {:?}", other),
        }

        match check_api_code(&serde_json::json!({ "code": -404, "message": "not found" })) {
            Err(NetError::Api { code, message }) => {
                assert_eq!(code, -404);
                assert_eq!(message, "not found");
            }
            other => panic!("expected Api(-404), got {:?}", other),
        }
    }

    #[test]
    fn parse_optional_json_param_handles_empty_valid_and_invalid() {
        let empty: Vec<Value> = parse_optional_json_param("   ", "pics_json").expect("empty ok");
        assert!(empty.is_empty());

        let valid: Vec<Value> =
            parse_optional_json_param(r#"[{"url":"https://a","width":1}]"#, "pics_json")
                .expect("valid ok");
        assert_eq!(valid.len(), 1);

        let err = parse_optional_json_param::<Vec<Value>>("{not json", "pics_json")
            .expect_err("invalid json should fail");
        assert!(err.to_string().contains("pics_json"), "err was: {}", err);

        let err_type = parse_optional_json_param::<Vec<Value>>(r#"{"a":1}"#, "at_json")
            .expect_err("wrong type should fail");
        assert!(
            err_type.to_string().contains("at_json"),
            "err was: {}",
            err_type
        );
    }

    #[test]
    fn account_session_deserializes_from_empty_json_for_logout() {
        let s: AccountSession = serde_json::from_str("{}").expect("empty json should parse");
        assert_eq!(s.mid, 0);
        assert!(s.sessdata.is_empty());
        assert!(s.cookie_header(false).is_empty());
    }

    #[tokio::test]
    async fn set_session_increments_epoch_and_buvid_generation_preserves_it() {
        let client = BiliClient::new().expect("client should initialize");
        assert_eq!(client.session_epoch.load(Ordering::SeqCst), 0);

        let mut s = AccountSession::default();
        s.mid = 12345;
        s.buvid3 = "test-buvid3".into();
        client.set_session(s.clone()).await;
        let epoch_after_login = client.session_epoch.load(Ordering::SeqCst);
        assert_eq!(epoch_after_login, 1);

        let buvid = client.ensure_device_buvid(&s).await;
        assert!(!buvid.is_empty());
        assert_eq!(client.session_epoch.load(Ordering::SeqCst), epoch_after_login);

        // Simulate logout / account switch
        client.set_session(AccountSession::default()).await;
        assert_eq!(client.session_epoch.load(Ordering::SeqCst), epoch_after_login + 1);
    }

    #[tokio::test]
    async fn app_token_merge_allows_same_account_set_session_and_rejects_logout_or_switch() {
        let client = BiliClient::new().expect("client should initialize");
        let mut initial = AccountSession::default();
        initial.mid = 12345;
        initial.uname = "old".into();
        initial.access_token_flavor = "android_hd".into();
        client.set_session(initial).await;

        // Simulate concurrent same-account refresh_profile advancing session_epoch.
        let epoch_before = client.session_epoch.load(Ordering::SeqCst);
        let mut refreshed = AccountSession::default();
        refreshed.mid = 12345;
        refreshed.uname = "updated".into();
        refreshed.level = 6;
        refreshed.access_token_flavor = "android_hd".into();
        client.set_session(refreshed).await;
        assert_eq!(client.session_epoch.load(Ordering::SeqCst), epoch_before + 1);

        let data = serde_json::json!({ "refresh_token": "new_app_rt" });
        {
            let mut guard = client.session.write().await;
            merge_app_token_into_session(
                &mut guard,
                12345,
                "new_app_tok",
                &data,
                "stale",
            )
            .expect("same-account session update must not discard app token");
            assert_eq!(guard.app_access_token, "new_app_tok");
            assert_eq!(guard.app_refresh_token, "new_app_rt");
            assert_eq!(guard.uname, "updated");
            assert_eq!(guard.level, 6);
            assert_eq!(guard.access_token_flavor, "android_hd");
        }

        // Logout (mid == 0) must still discard stale write-back.
        client.set_session(AccountSession::default()).await;
        {
            let mut guard = client.session.write().await;
            assert!(merge_app_token_into_session(&mut guard, 12345, "stale_tok", &data, "stale").is_err());
            assert!(guard.app_access_token.is_empty());
        }

        // Account switch (different mid) must still discard stale write-back.
        let mut other = AccountSession::default();
        other.mid = 67890;
        other.app_access_token = "other_tok".into();
        client.set_session(other).await;
        {
            let mut guard = client.session.write().await;
            assert!(merge_app_token_into_session(&mut guard, 12345, "stale_tok", &data, "stale").is_err());
            assert_eq!(guard.app_access_token, "other_tok");
        }
    }

    #[test]
    fn qr_confirm_retry_error_codes_include_minus_400() {
        for code in [-663, -101, 61000, -400] {
            assert!(
                should_retry_qr_confirm_with_fresh_app_token(&NetError::Api {
                    code,
                    message: "err".into(),
                }),
                "expected code {code} to trigger retry"
            );
        }
        for code in [86038, 0] {
            assert!(
                !should_retry_qr_confirm_with_fresh_app_token(&NetError::Api {
                    code,
                    message: "err".into(),
                }),
                "expected code {code} not to trigger retry"
            );
        }
        assert!(!should_retry_qr_confirm_with_fresh_app_token(&NetError::Invalid("bad".into())));
    }

    #[test]
    fn strip_html_em_unescapes_entities() {
        let raw = "<em class=\"keyword\">Rust</em> &amp; &quot;Java&quot; &lt;3&gt;";
        assert_eq!(strip_html_em(raw), "Rust & \"Java\" <3>");
    }

    #[test]
    fn extract_query_param_parses_qr_callback_url() {
        let url = "https://passport.biligame.com/x/passport-login/web/crossDomain?DedeUserID=12345&SESSDATA=abc%2Cdef&bili_jct=xyz";
        assert_eq!(extract_query_param(url, "DedeUserID").as_deref(), Some("12345"));
        assert_eq!(extract_query_param(url, "SESSDATA").as_deref(), Some("abc%2Cdef"));
        assert_eq!(extract_query_param(url, "bili_jct").as_deref(), Some("xyz"));
    }

    #[test]
    fn parse_play_stream_handles_ugc_and_pgc_4k() {
        let ugc = serde_json::json!({
            "code": 0,
            "data": {
                "quality": 80,
                "accept_quality": [120, 80],
                "accept_description": ["4K 超清", "1080P 高清"],
                "dash": {
                    "video": [{"id": 80, "baseUrl": "https://cdn/1080.m4s", "width": 1920, "height": 1080, "codecs": "avc1"}],
                    "audio": [{"id": 30280, "baseUrl": "https://cdn/a.m4s", "codecs": "mp4a"}]
                }
            }
        });
        let pgc_4k = serde_json::json!({
            "code": 0,
            "result": {
                "video_info": {
                    "quality": 120,
                    "accept_quality": [120, 80],
                    "accept_description": ["4K 超清", "1080P 高清"],
                    "dash": {
                        "video": [{"id": 120, "baseUrl": "https://cdn/4k.m4s", "width": 3840, "height": 2160, "codecs": "hev1"}],
                        "audio": [{"id": 30280, "baseUrl": "https://cdn/a.m4s", "codecs": "mp4a"}]
                    }
                }
            }
        });
        let u = parse_play_stream_from_value(&ugc, 120);
        let p = parse_play_stream_from_value(&pgc_4k, 120);
        assert_eq!(max_dash_qn(&u), 80);
        assert_eq!(max_dash_qn(&p), 120);
        let best = pick_better_stream(u, p);
        assert_eq!(max_dash_qn(&best), 120);
        assert_eq!(best.width, 3840);
        assert_eq!(best.height, 2160);
    }

    fn dummy_stream_with_qn(qn: i32, width: i32, height: i32) -> PlayStreamInfo {
        PlayStreamInfo {
            quality: qn,
            accept_qualities: Vec::new(),
            dash_videos: vec![DashMediaTrack {
                id: qn,
                base_url: format!("https://cdn/{qn}.m4s"),
                backup_urls: Vec::new(),
                codecs: "avc1".into(),
                bandwidth: 0,
                width,
                height,
                frame_rate: "30".into(),
                mime_type: "video/mp4".into(),
            }],
            dash_audios: Vec::new(),
            durl_fallback: String::new(),
            referer: DEFAULT_REFERER.into(),
            user_agent: DEFAULT_UA.into(),
            width,
            height,
            is_portrait: false,
            is_preview: false,
            requested_qn: qn,
            source_endpoint: String::new(),
            try_look_used: false,
            fallback_reason: String::new(),
            expires_at_sec: 0,
        }
    }

    fn empty_stream() -> PlayStreamInfo {
        PlayStreamInfo {
            quality: 32,
            accept_qualities: Vec::new(),
            dash_videos: Vec::new(),
            dash_audios: Vec::new(),
            durl_fallback: String::new(),
            referer: DEFAULT_REFERER.into(),
            user_agent: DEFAULT_UA.into(),
            width: 0,
            height: 0,
            is_portrait: false,
            is_preview: false,
            requested_qn: 32,
            source_endpoint: String::new(),
            try_look_used: false,
            fallback_reason: String::new(),
            expires_at_sec: 0,
        }
    }

    #[test]
    fn resolve_effective_stream_quality_matches_delivered_tracks() {
        let mk = |id: i32| DashMediaTrack {
            id,
            base_url: format!("https://cdn/{id}.m4s"),
            backup_urls: Vec::new(),
            codecs: "hev1".into(),
            bandwidth: 0,
            width: 0,
            height: 0,
            frame_rate: "30".into(),
            mime_type: "video/mp4".into(),
        };
        // Server reported raw_quality=80 even though dash delivered 120
        assert_eq!(resolve_effective_stream_quality(120, 80, &[mk(80), mk(120)]), 120);
        // Server capped at 80/112 when 120 requested -> highest <= requested
        assert_eq!(resolve_effective_stream_quality(120, 120, &[mk(64), mk(80), mk(112)]), 112);
        // All tracks above requested -> highest available
        assert_eq!(resolve_effective_stream_quality(32, 32, &[mk(64), mk(80)]), 80);
        // DURL only (no dash) -> keep raw_quality
        assert_eq!(resolve_effective_stream_quality(120, 64, &[]), 64);
    }

    #[test]
    fn pick_better_stream_preserves_high_qn_and_accept_qualities() {
        let mut web_1080 = dummy_stream_with_qn(80, 1920, 1080);
        web_1080.accept_qualities = vec![
            QualityOption { qn: 120, desc: "4K 超清".into() },
            QualityOption { qn: 80, desc: "1080P 高清".into() },
        ];
        let mut tv_4k = dummy_stream_with_qn(120, 3840, 2160);
        tv_4k.source_endpoint = "ugc_tv".into();
        // TV wins on qn=120 but lacks accept_qualities -> inherit web_1080's list
        let merged = pick_better_stream(web_1080.clone(), tv_4k.clone());
        assert_eq!(max_dash_qn(&merged), 120);
        assert_eq!(merged.source_endpoint, "ugc_tv");
        assert_eq!(merged.accept_qualities.len(), 2);
        assert_eq!(merged.accept_qualities[0].qn, 120);

        // Reverse order: high-qn stream is never overwritten by 1080P
        let merged_rev = pick_better_stream(tv_4k, web_1080);
        assert_eq!(max_dash_qn(&merged_rev), 120);
        assert_eq!(merged_rev.accept_qualities.len(), 2);
    }

    #[test]
    fn fallback_reason_marks_server_no_track_when_capped() {
        let mk = |id: i32| DashMediaTrack {
            id,
            base_url: format!("https://cdn/{id}.m4s"),
            backup_urls: Vec::new(),
            codecs: "avc1".into(),
            bandwidth: 0,
            width: 0,
            height: 0,
            frame_rate: "30".into(),
            mime_type: "video/mp4".into(),
        };
        assert_eq!(compute_fallback_reason(120, 120, &[mk(80), mk(120)], false), "");
        assert_eq!(compute_fallback_reason(120, 120, &[mk(64), mk(80)], false), "server_no_track");
        assert_eq!(compute_fallback_reason(120, 64, &[mk(64)], false), "step_down_retry");
        assert_eq!(compute_fallback_reason(120, 120, &[], true), "mp4_fallback");
    }

    #[test]
    fn playurl_endpoint_order_switches_on_trial_flag() {
        assert_eq!(
            playurl_endpoint_order(true),
            [PlayUrlEndpoint::NonWbi, PlayUrlEndpoint::Wbi]
        );
        assert_eq!(
            playurl_endpoint_order(false),
            [PlayUrlEndpoint::Wbi, PlayUrlEndpoint::NonWbi]
        );
    }

    #[test]
    fn bv2av_decodes_known_test_videos() {
        assert_eq!(bv2av("BV1NGZtBwELa"), Some(116_075_081_571_954));
        assert_eq!(bv2av("BV1HEf2YWEvs"), Some(113_898_824_998_659));
        assert_eq!(bv2av("invalid"), None);
        assert_eq!(bv2av(""), None);
        assert_eq!(bv2av("BV123456789!"), None);
    }

    #[test]
    fn extract_stream_deadline_sec_parses_url_deadline() {
        let mk = |id: i32, bw: i64, url: &str| DashMediaTrack {
            id,
            base_url: url.into(),
            backup_urls: Vec::new(),
            codecs: "hev1".into(),
            bandwidth: bw,
            width: 0,
            height: 0,
            frame_rate: "30".into(),
            mime_type: "video/mp4".into(),
        };
        let tracks = vec![
            mk(80, 2_000_000, "https://cdn/80.m4s?deadline=1700001000&trid=1"),
            mk(120, 9_000_000, "https://cdn/120.m4s?deadline=1700007200&trid=2"),
        ];
        assert_eq!(extract_stream_deadline_sec(&tracks, ""), 1_700_007_200);
        assert_eq!(
            extract_stream_deadline_sec(&[], "https://cdn/durl.mp4?e=1&deadline=1700003600"),
            1_700_003_600
        );
        assert_eq!(extract_stream_deadline_sec(&[], "https://cdn/durl.mp4?e=1"), 0);
    }

    #[test]
    fn select_tv_access_key_rejects_android_and_hd_tokens() {
        let mut s = AccountSession {
            access_token: "tv_tok".into(),
            access_token_flavor: "android_tv".into(),
            app_access_token: "android_tok".into(),
            ..Default::default()
        };
        assert_eq!(select_tv_access_key(&s, false), Some("tv_tok"));
        assert_eq!(select_tv_access_key(&s, true), None);

        s.access_token_flavor = "android_hd".into();
        assert_eq!(select_tv_access_key(&s, false), None);

        s.access_token_flavor = "android".into();
        assert_eq!(select_tv_access_key(&s, false), None);

        // Legacy empty flavor falls back to access_token (never app_access_token)
        s.access_token_flavor.clear();
        assert_eq!(select_tv_access_key(&s, false), Some("tv_tok"));

        s.access_token.clear();
        assert_eq!(select_tv_access_key(&s, false), None);
    }

    #[test]
    fn non_wbi_playurl_params_match_bv_semantics() {
        let anon_trial = build_non_wbi_playurl_params(" BV1TEST ", 123, 120, false, true, false);
        assert_eq!(anon_trial.get("bvid").map(String::as_str), Some("BV1TEST"));
        assert_eq!(anon_trial.get("platform").map(String::as_str), Some("oc"));
        assert_eq!(anon_trial.get("web_location").map(String::as_str), Some("1315873"));
        assert_eq!(anon_trial.get("gaia_source").map(String::as_str), Some("pre-load"));
        assert_eq!(anon_trial.get("isGaiaAvoided").map(String::as_str), Some("true"));
        assert_eq!(anon_trial.get("try_look").map(String::as_str), Some("1"));

        let anon_plain = build_non_wbi_playurl_params("BV1TEST", 123, 120, false, false, false);
        assert_eq!(anon_plain.get("platform").map(String::as_str), Some("oc"));
        assert_eq!(anon_plain.get("gaia_source").map(String::as_str), Some("pre-load"));
        assert_eq!(anon_plain.get("try_look").map(String::as_str), Some("1"));

        let anon_disabled = build_non_wbi_playurl_params("BV1TEST", 123, 120, false, false, true);
        assert_eq!(anon_disabled.get("try_look").map(String::as_str), Some("0"));

        let authed_trial = build_non_wbi_playurl_params("BV1TEST", 123, 120, true, true, false);
        assert_eq!(authed_trial.get("platform").map(String::as_str), Some("oc"));
        assert_eq!(authed_trial.get("try_look").map(String::as_str), Some("1"));
        assert!(!authed_trial.contains_key("gaia_source"));
        assert!(!authed_trial.contains_key("isGaiaAvoided"));
        assert!(!authed_trial.contains_key("web_location"));

        let authed_plain = build_non_wbi_playurl_params("BV1TEST", 123, 120, true, false, false);
        assert_eq!(authed_plain.get("platform").map(String::as_str), Some("oc"));
        assert_eq!(authed_plain.get("try_look").map(String::as_str), Some("1"));
        assert!(!authed_plain.contains_key("gaia_source"));
        assert!(!authed_plain.contains_key("isGaiaAvoided"));
        assert!(!authed_plain.contains_key("web_location"));

        let authed_disabled = build_non_wbi_playurl_params("BV1TEST", 123, 120, true, false, true);
        assert_eq!(authed_disabled.get("try_look").map(String::as_str), Some("0"));

        let wbi_trial = build_wbi_playurl_params("BV1TEST", 123, 120, true, false);
        assert_eq!(wbi_trial.get("try_look").map(String::as_str), Some("1"));
        let wbi_disabled = build_wbi_playurl_params("BV1TEST", 123, 120, false, true);
        assert_eq!(wbi_disabled.get("try_look").map(String::as_str), Some("0"));
        let wbi_default = build_wbi_playurl_params("BV1TEST", 123, 120, false, false);
        assert_eq!(wbi_default.get("try_look").map(String::as_str), Some("1"));
    }

    #[test]
    fn should_try_secondary_playurl_respects_mode_and_quality() {
        let s80 = dummy_stream_with_qn(80, 1920, 1080);
        let s120 = dummy_stream_with_qn(120, 3840, 2160);
        let s32 = dummy_stream_with_qn(32, 852, 480);
        let empty = empty_stream();

        assert!(should_try_secondary_playurl(&s80, 120, true, false));
        assert!(!should_try_secondary_playurl(&s120, 120, true, false));
        assert!(should_try_secondary_playurl(&empty, 120, true, false));

        // Ordinary (non-trial) non-VIP upgrade still tries secondary when capped
        assert!(should_try_secondary_playurl(&s32, 120, false, false));
        assert!(!should_try_secondary_playurl(&s120, 120, false, false));
        assert!(should_try_secondary_playurl(&empty, 120, false, false));

        // Explicit disable_try_watch suppresses secondary upgrade when stream is playable
        assert!(!should_try_secondary_playurl(&s32, 120, false, true));
        assert!(should_try_secondary_playurl(&empty, 120, false, true));
    }

    #[test]
    fn select_dual_endpoint_stream_picks_higher_and_falls_back() {
        // Trial on: NonWbi(80) vs Wbi(32) -> keep 80
        let picked = select_dual_endpoint_stream(
            Ok(dummy_stream_with_qn(80, 1920, 1080)),
            Some(Ok(dummy_stream_with_qn(32, 852, 480))),
        )
        .unwrap();
        assert_eq!(max_dash_qn(&picked), 80);

        // Trial on + logged in: NonWbi(80) vs Wbi(120) -> upgrade to 120
        let upgraded = select_dual_endpoint_stream(
            Ok(dummy_stream_with_qn(80, 1920, 1080)),
            Some(Ok(dummy_stream_with_qn(120, 3840, 2160))),
        )
        .unwrap();
        assert_eq!(max_dash_qn(&upgraded), 120);

        // Primary failed -> fallback to secondary
        let fallback = select_dual_endpoint_stream(
            Err(NetError::Invalid("primary failed".into())),
            Some(Ok(dummy_stream_with_qn(32, 852, 480))),
        )
        .unwrap();
        assert_eq!(max_dash_qn(&fallback), 32);

        // Primary good, secondary failed -> keep primary
        let kept = select_dual_endpoint_stream(
            Ok(dummy_stream_with_qn(80, 1920, 1080)),
            Some(Err(NetError::Invalid("secondary failed".into()))),
        )
        .unwrap();
        assert_eq!(max_dash_qn(&kept), 80);

        // Primary empty stream, secondary playable -> fallback to secondary
        let empty_fb = select_dual_endpoint_stream(
            Ok(empty_stream()),
            Some(Ok(dummy_stream_with_qn(64, 1280, 720))),
        )
        .unwrap();
        assert_eq!(max_dash_qn(&empty_fb), 64);

        // Primary empty stream, secondary failed -> surface error
        let empty_err = select_dual_endpoint_stream(
            Ok(empty_stream()),
            Some(Err(NetError::Invalid("boom".into()))),
        );
        assert!(empty_err.is_err());
    }

    #[test]
    fn app_sign_sorts_and_keeps_empty_values() {
        let signed = app_sign(vec![
            ("qrcode_key".into(), "abc".into()),
            ("env_key".into(), String::new()),
        ], ANDROID_IDENTITY.appkey, ANDROID_IDENTITY.appsec);
        let keys: Vec<&str> = signed.iter().map(|(k, _)| k.as_str()).collect();
        assert_eq!(keys, vec!["appkey", "env_key", "qrcode_key", "ts", "sign"]);
        assert_eq!(signed.last().unwrap().1.len(), 32);
    }

    #[test]
    fn roaming_config_default_has_community_servers() {
        let cfg = RoamingConfig::default();
        assert!(cfg.enabled);
        assert!(cfg.prefer_tv_playurl);
        assert_eq!(cfg.cn_server, "bili.nepnep.moe");
        assert_eq!(cfg.hk_server, "bili.lli.cx, repost.98e.org, bili.nepnep.moe");
        assert_eq!(cfg.tw_server, "bili.nepnep.moe");
        assert_eq!(cfg.th_server, "bili.nepnep.moe");
        assert_eq!(
            parse_roaming_server_list(&cfg.hk_server),
            vec!["bili.lli.cx", "repost.98e.org", "bili.nepnep.moe"]
        );
    }

    #[test]
    fn parse_roaming_server_list_trims_dedups_preserves_order() {
        let parsed = parse_roaming_server_list(
            "  bili.lli.cx/ , , repost.98e.org， BILI.LLI.CX , https://bili.nepnep.moe/// ,  ",
        );
        assert_eq!(
            parsed,
            vec!["bili.lli.cx", "repost.98e.org", "https://bili.nepnep.moe"]
        );
        assert!(parse_roaming_server_list(" , ， ").is_empty());
    }

    #[test]
    fn tv_signed_playurl_excludes_area_from_signature_and_appends_after() {
        let params = vec![
            ("fnval".into(), "4048".into()),
            ("qn".into(), "80".into()),
            ("ep_id".into(), "183799".into()),
            ("cid".into(), "29892777".into()),
        ];
        let query = build_tv_signed_playurl_query(
            params,
            TV_IDENTITY.appkey,
            TV_IDENTITY.appsec,
            Some("hk"),
        );
        assert!(query.ends_with("&area=hk"), "query should append area after sign: {query}");
        let mut pairs: Vec<(String, String)> = query
            .split('&')
            .filter_map(|kv| kv.split_once('='))
            .map(|(k, v)| (k.to_string(), v.to_string()))
            .collect();
        let sign = pairs
            .iter()
            .find(|(k, _)| k == "sign")
            .map(|(_, v)| v.clone())
            .expect("sign param missing");
        pairs.retain(|(k, _)| k != "sign" && k != "area");
        pairs.sort_by(|a, b| a.0.cmp(&b.0));
        let unsigned = pairs
            .iter()
            .map(|(k, v)| format!("{k}={v}"))
            .collect::<Vec<_>>()
            .join("&");
        let expected = format!("{:x}", md5::compute(format!("{unsigned}{}", TV_IDENTITY.appsec)));
        assert_eq!(sign, expected);
    }

    #[test]
    fn roaming_headers_never_include_cookie() {
        let session = AccountSession {
            mid: 12345,
            sessdata: "secret_sess".into(),
            bili_jct: "secret_jct".into(),
            dede_userid: "12345".into(),
            buvid3: "test_buvid3".into(),
            buvid: "XYtestbuvid".into(),
            app_access_token: "app_tok".into(),
            ..Default::default()
        };
        let roaming_by_area = build_tv_playurl_headers(
            &TV_IDENTITY,
            "https://bili.nepnep.moe/pgc/player/api/playurl",
            &session,
            false,
            Some("hk"),
        );
        assert!(roaming_by_area.get(COOKIE).is_none());
        assert!(roaming_by_area.get("buvid").is_none());

        let roaming_by_host = build_tv_playurl_headers(
            &TV_IDENTITY,
            "https://bili.lli.cx/pgc/player/api/playurl",
            &session,
            false,
            None,
        );
        assert!(roaming_by_host.get(COOKIE).is_none());

        let official_authed = build_tv_playurl_headers(
            &TV_IDENTITY,
            "https://api.bilibili.com/pgc/player/api/playurl",
            &session,
            false,
            None,
        );
        assert!(official_authed.get(COOKIE).is_some());

        let official_incognito = build_tv_playurl_headers(
            &TV_IDENTITY,
            "https://api.bilibili.com/pgc/player/api/playurl",
            &session,
            true,
            None,
        );
        assert!(official_incognito.get(COOKIE).is_none());
    }

    #[test]
    fn client_identities_are_distinct_and_flavor_mapped() {
        assert_eq!(ClientIdentity::for_flavor("android_hd").unwrap().appkey, HD_IDENTITY.appkey);
        assert_eq!(ClientIdentity::for_flavor("tv").unwrap().appkey, TV_IDENTITY.appkey);
        assert!(ClientIdentity::for_flavor("web").is_none());
        assert_ne!(ANDROID_IDENTITY.appkey, HD_IDENTITY.appkey);
        assert_ne!(ANDROID_IDENTITY.appkey, TV_IDENTITY.appkey);
        assert_ne!(HD_IDENTITY.appkey, TV_IDENTITY.appkey);
    }

    #[test]
    fn generate_buvid_has_xy_shape_and_is_stable() {
        let a = generate_buvid("seed-1");
        assert_eq!(a, generate_buvid("seed-1"));
        assert!(a.starts_with("XY"));
        assert_eq!(a.len(), 37);
        assert_ne!(a, generate_buvid("seed-2"));
    }

    #[test]
    fn form_urlencode_matches_java_urlencoder() {
        assert_eq!(form_urlencode("a b*c~d/e"), "a+b*c%7Ed%2Fe");
        assert_eq!(form_urlencode(""), "");
    }

    #[test]
    fn session_from_token_data_parses_cookies_and_tokens() {
        let data = serde_json::json!({
            "mid": 42,
            "access_token": "at",
            "refresh_token": "rt",
            "cookie_info": {"cookies": [
                {"name": "SESSDATA", "value": "sd"},
                {"name": "bili_jct", "value": "jct"},
                {"name": "DedeUserID", "value": "42"}
            ]}
        });
        let prev = AccountSession { mid: 42, buvid: "XYx".into(), app_access_token: "app".into(), ..Default::default() };
        let s = session_from_token_data(&data, &prev);
        assert_eq!(s.mid, 42);
        assert_eq!(s.sessdata, "sd");
        assert_eq!(s.bili_jct, "jct");
        assert_eq!(s.access_token, "at");
        assert_eq!(s.app_access_token, "app");
        assert_eq!(s.buvid, "XYx");
    }

    #[test]
    fn original_image_url_strips_cdn_suffix() {
        assert_eq!(
            original_image_url("http://i0.hdslb.com/bfs/new_dyn/x.jpg@1080w_1080h_1c.webp"),
            "https://i0.hdslb.com/bfs/new_dyn/x.jpg"
        );
        assert_eq!(
            original_image_url("//i0.hdslb.com/bfs/archive/y.jpg"),
            "https://i0.hdslb.com/bfs/archive/y.jpg"
        );
    }

    #[test]
    fn parse_reply_page_reads_total_count() {
        let sample = serde_json::json!({
            "code": 0,
            "data": {
                "cursor": {"all_count": 16, "is_end": true,
                           "pagination_reply": {"next_offset": ""}},
                "replies": []
            }
        });
        let page = parse_reply_page(&sample);
        assert_eq!(page.total_count, 16);
    }

    #[test]
    fn parse_reply_page_extracts_opaque_next_offset_and_is_end() {
        let sample = serde_json::json!({
            "code": 0,
            "data": {
                "cursor": {
                    "is_end": false,
                    "pagination_reply": {
                        "next_offset": "{\"type\":1,\"direction\":1,\"session_id\":\"12345\",\"data\":{}}"
                    }
                },
                "replies": [
                    {
                        "rpid": 999,
                        "like": 42,
                        "ctime": 1700000000,
                        "rcount": 3,
                        "member": { "uname": "Alice", "avatar": "//i0.hdslb.com/a.jpg" },
                        "content": { "message": "hello" }
                    }
                ]
            }
        });
        let page = parse_reply_page(&sample);
        assert_eq!(page.items.len(), 1);
        assert_eq!(page.items[0].uname, "Alice");
        assert!(!page.is_end);
        assert!(page.next_offset.contains("session_id"));
    }

    #[test]
    fn parse_dynamic_and_live_stream_parsers_work() {
        let dyn_json = serde_json::json!({
            "data": {
                "has_more": true,
                "offset": "987654321",
                "items": [{
                    "modules": {
                        "module_author": { "name": "UP主", "mid": 77, "face": "//a.jpg", "pub_ts": 1710000000 },
                        "module_dynamic": {
                            "major": {
                                "archive": {
                                    "bvid": "BV1xx411c7mD",
                                    "aid": "123456",
                                    "title": "Rust Demo",
                                    "cover": "//c.jpg",
                                    "duration_text": "12:34",
                                    "stat": { "play": "1.5万", "danmaku": "233" }
                                }
                            }
                        }
                    }
                }]
            }
        });
        let feed = parse_dynamic_feed_page(&dyn_json);
        assert_eq!(feed.items.len(), 1);
        assert_eq!(feed.items[0].duration, 754);
        assert_eq!(feed.items[0].view, 15000);
        assert_eq!(feed.dynamics.len(), 1);
        assert_eq!(feed.dynamics[0].author_name, "UP主");
        assert!(feed.has_more);
        assert_eq!(feed.offset, "987654321");

        let live_json = serde_json::json!({
            "data": {
                "playurl_info": {
                    "playurl": {
                        "stream": [{
                            "protocol_name": "http_hls",
                            "format": [{
                                "codec": [{
                                    "current_qn": 10000,
                                    "base_url": "/live-bvc/123/index.m3u8",
                                    "url_info": [
                                        { "host": "https://d1.bilivideo.com", "extra": "?expires=1" },
                                        { "host": "https://d2.bilivideo.com", "extra": "?expires=2" }
                                    ]
                                }]
                            }]
                        }]
                    }
                }
            }
        });
        let info = parse_live_stream_info(123, 10000, &live_json).expect("live stream");
        assert!(info.is_hls);
        assert_eq!(info.play_url, "https://d1.bilivideo.com/live-bvc/123/index.m3u8?expires=1");
        assert_eq!(info.backup_urls.len(), 1);
    }


    #[test]
    fn ended_live_dynamic_is_filtered_live_and_unknown_kept() {
        let mk = |status: Option<i64>, room: i64| {
            let info = match status {
                Some(st) => serde_json::json!({"room_id": room, "title": "t", "live_status": st}),
                None => serde_json::json!({"room_id": room, "title": "t"}),
            };
            serde_json::json!({
                "id_str": room.to_string(), "type": "DYNAMIC_TYPE_LIVE_RCMD",
                "modules": {
                    "module_author": {"name": "UP", "mid": 1},
                    "module_dynamic": {"major": {"live_rcmd": {
                        "content": serde_json::json!({"live_play_info": info}).to_string()
                    }}}
                }
            })
        };
        let feed = parse_dynamic_feed_page(&serde_json::json!({"data": {
            "has_more": false, "offset": "",
            "items": [mk(Some(0), 11), mk(Some(1), 22), mk(None, 33)]
        }}));
        let rooms: Vec<i64> = feed.dynamics.iter().map(|d| d.live_room_id).collect();
        assert_eq!(rooms, vec![22, 33], "ended live filtered, live+unknown kept");
        assert_eq!(feed.dynamics[0].live_status, 1);
        assert_eq!(feed.dynamics[1].live_status, -1);
    }

    #[test]
    fn video_labels_from_badge_rights_charge_season_replay() {
        let v = serde_json::json!({
            "badge": {"text": "充电专属"},
            "rights": {"ugc_pay": 1},
            "ugc_season": {"id": 9},
            "is_live_replay": true
        });
        let labels = extract_video_labels(&v);
        assert!(labels.contains(&"充电专属".to_string()));
        assert!(labels.contains(&"付费稿件".to_string()));
        assert!(labels.contains(&"合集".to_string()));
        assert!(labels.contains(&"直播回放".to_string()));
        assert!(extract_video_labels(&serde_json::json!({"title": "x"})).is_empty());
        // dynamic archive carries labels through to the item
        let feed = parse_dynamic_feed_page(&serde_json::json!({"data": {
            "has_more": false, "offset": "", "items": [{
                "id_str": "1", "type": "DYNAMIC_TYPE_AV",
                "modules": {
                    "module_author": {"name": "UP", "mid": 1},
                    "module_dynamic": {"major": {"archive": {
                        "bvid": "BV1xx411c7mD", "title": "t",
                        "badge": {"text": "付费稿件"}
                    }}}
                }
            }]
        }}));
        assert_eq!(feed.dynamics[0].labels, vec!["付费稿件".to_string()]);
        // Paid flag set for the UI toggle/count; TV projection drops it.
        assert!(feed.dynamics[0].is_paid);
        assert!(feed.items.is_empty());
    }


    #[test]
    fn dynamic_up_list_parses_live_and_update() {
        let feed = parse_dynamic_feed_page(&serde_json::json!({"data": {
            "has_more": false, "offset": "", "items": [],
            "up_list": {"items": [
                {"mid": 1, "uname": "甲", "face": "//a.jpg", "has_update": true,
                 "live_status": 1, "room_id": 555},
                {"mid": 2, "name": "乙", "face": "//b.jpg"},
                {"mid": 0, "uname": "skip"}
            ]}
        }}));
        assert_eq!(feed.up_list.len(), 2);
        assert_eq!(feed.up_list[0].name, "甲");
        assert!(feed.up_list[0].has_update);
        assert_eq!(feed.up_list[0].live_status, 1);
        assert_eq!(feed.up_list[0].live_room_id, 555);
        assert_eq!(feed.up_list[1].live_status, -1);
    }

    #[test]
    fn portal_up_list_shapes_merge_live_and_update() {
        let (ups, live) = parse_portal_up_list(&serde_json::json!({"code":0,"data":{
            "live_users":[{"mid":1,"uname":"甲","face":"//a.jpg","room_id":555}],
            "up_list":{"live_count":5,"items":[
                {"mid":1,"uname":"甲","has_update":true},
                {"uid":2,"name":"乙","face":"//b.jpg","has_update":true},
                {"mid":0,"uname":"skip"}]}
        }}));
        assert_eq!(ups.len(), 2);
        assert_eq!(live, 5);
        assert_eq!(ups[0].live_status, 1);
        assert_eq!(ups[0].live_room_id, 555);
        assert!(ups[0].has_update && ups[1].has_update);
    }

    #[test]
    fn portal_live_users_object_shape() {
        // Real portal shape: live_users is {count, items}, not an array.
        let (ups, live) = parse_portal_up_list(&serde_json::json!({"code":0,"data":{
            "live_users":{"count":4,"items":[
                {"mid":9,"uname":"直播甲","face":"//a.jpg","room_id":777,"title":"开播"}]},
            "up_list":{"items":[{"mid":2,"uname":"乙","face":"//b.jpg","has_update":true}]}
        }}));
        assert_eq!(live, 4);
        assert!(ups.iter().any(|u| u.mid == 9 && u.live_status == 1 && u.live_room_id == 777));
        assert!(ups.iter().any(|u| u.mid == 2 && u.has_update));
    }

    #[test]
    fn opus_additional_ugc_quote_and_summary_text() {
        let feed = parse_dynamic_feed_page(&serde_json::json!({"code":0,"data":{"items":[{
            "id_str":"1","type":"DYNAMIC_TYPE_DRAW",
            "modules":{"module_author":{"mid":1,"name":"甲","face":"//a.jpg"},
            "module_dynamic":{"desc":null,"major":{"opus":{
                "summary":"正文文字在这里","pics":[{"url":"//i0.hdslb.com/x.jpg","width":1080,"height":1440}]}},
            "additional":{"type":"ADDITIONAL_TYPE_UGC","ugc":{
                "title":"引用视频","cover":"//i0.hdslb.com/c.jpg","duration_text":"42:28",
                "jump_url":"https://www.bilibili.com/video/BV1xx411c7mD",
                "stat":{"play":"5451","danmaku":"11"}}}},
            "module_stat":{"forward":{"count":0},"comment":{"count":6},"like":{"count":87}}}
        }],"offset":"","has_more":false}}));
        let d = &feed.dynamics[0];
        assert!(d.text.contains("正文文字"), "text={}", d.text);
        assert_eq!(d.images.len(), 1);
        let fwd = d.forward.as_ref().expect("additional ugc quote");
        assert_eq!(fwd.video.as_ref().unwrap().bvid, "BV1xx411c7mD");
        assert_eq!(fwd.video.as_ref().unwrap().view, 5451);
    }

    #[test]
    fn opus_paragraphs_only_body_text_kept() {
        // Real shape: desc null, summary rich_text_nodes empty, body in
        // summary.paragraphs word nodes, images in opus.pics.
        let d = parse_dynamic_item(&serde_json::json!({
            "id_str": "42", "type": "DYNAMIC_TYPE_DRAW",
            "modules": {
                "module_author": {"name": "UP", "mid": 1},
                "module_dynamic": {"desc": null, "major": {"opus": {
                    "title": null,
                    "summary": {"text": "", "rich_text_nodes": [], "paragraphs": [
                        {"para_type": 1, "text": {"nodes": [
                            {"node_type": 1, "word": {"words": "第一段文字"}},
                            {"node_type": 1, "word": {"words": "继续"}}]}},
                        {"para_type": 2, "pic": {"pics": [{"url": "//i0.hdslb.com/a.jpg"}]}},
                        {"para_type": 1, "text": {"nodes": [
                            {"node_type": 1, "word": {"words": "第二段"}}]}}
                    ]},
                    "pics": [{"url": "//i0.hdslb.com/a.jpg", "width": 800, "height": 600}]
                }}}
            }
        }), 0).unwrap();
        assert!(d.text.contains("第一段文字继续"), "text={:?}", d.text);
        assert!(d.text.contains("第二段"), "text={:?}", d.text);
        assert_eq!(d.images.len(), 1);
        assert_eq!(d.body_kind, "text_image");
        assert!(!d.is_article);
    }

    #[test]
    fn opus_body_kinds_text_image_dedupe() {
        let mk = |desc: &str, pics: serde_json::Value| serde_json::json!({
            "id_str": "9", "type": "DYNAMIC_TYPE_DRAW",
            "modules": {
                "module_author": {"name": "UP", "mid": 1},
                "module_dynamic": {
                    "desc": {"text": desc},
                    "major": {"opus": {
                        "title": "标题",
                        "summary": {"text": desc},
                        "pics": pics
                    }}
                }
            }
        });
        let one = |items: Vec<serde_json::Value>| {
            parse_dynamic_feed_page(&serde_json::json!({"data": {
                "has_more": false, "offset": "", "items": items}})).dynamics
        };
        // pure text
        let d = one(vec![mk("正文文字", serde_json::json!([]))]);
        assert_eq!(d[0].body_kind, "text_only");
        assert_eq!(d[0].text, "正文文字");
        // text + single (long) image, summary duplicates desc -> shown once
        let d = one(vec![mk("正文文字", serde_json::json!([
            {"url": "//p1.jpg", "width": 800, "height": 2400}]))]);
        assert_eq!(d[0].body_kind, "text_image");
        assert_eq!(d[0].text, "正文文字");
        assert_eq!(d[0].image_metas[0].height, 2400);
        // text + multi image, duplicate pic deduped
        let d = one(vec![mk("正文", serde_json::json!([
            {"url": "//p1.jpg", "width": 100, "height": 100},
            {"url": "//p1.jpg", "width": 100, "height": 100},
            {"url": "//p2.jpg", "width": 100, "height": 100}]))]);
        assert_eq!(d[0].images.len(), 2);
        assert_eq!(d[0].body_kind, "text_image");
        // image only
        let d = one(vec![mk("", serde_json::json!([
            {"url": "//p1.jpg", "width": 100, "height": 100}]))]);
        assert_eq!(d[0].body_kind, "image_only");
        assert!(d[0].text.is_empty());
        // body == title: full body kept, duplicate title dropped
        let d = one(vec![mk("标题", serde_json::json!([
            {"url": "//p1.jpg", "width": 100, "height": 100}]))]);
        assert!(d[0].title.is_empty());
        assert_eq!(d[0].text, "标题");
        assert_eq!(d[0].body_kind, "text_image");
        assert_eq!(d[0].images.len(), 1);
    }


    #[test]
    fn pure_text_word_dynamic_paragraphs_and_stat_kept() {
        // 纯文字动态：no major/opus/images; body only in desc.paragraphs,
        // stat row counts must survive for 转发/评论/点赞.
        let page = parse_dynamic_feed_page(&serde_json::json!({"data": {
            "has_more": false, "offset": "", "items": [{
                "id_str": "77", "type": "DYNAMIC_TYPE_WORD",
                "modules": {
                    "module_author": {"name": "UP", "mid": 1},
                    "module_dynamic": {"desc": {
                        "text": "", "rich_text_nodes": [],
                        "paragraphs": [
                            {"para_type": 1, "text": {"nodes": [
                                {"type": "TEXT_NODE_TYPE_WORD", "word": {"words": "第一段纯文字"}}]}},
                            {"para_type": 1, "text": {"nodes": [
                                {"type": "TEXT_NODE_TYPE_WORD", "word": {"words": "第二段继续"}}]}}
                        ]}},
                    "module_stat": {"forward": {"count": 3}, "comment": {"count": 4},
                                    "like": {"count": 5}}
                }
            }, {
                "id_str": "78", "type": "DYNAMIC_TYPE_WORD",
                "modules": {
                    "module_author": {"name": "UP", "mid": 1},
                    "module_dynamic": {"desc": {"text": "只有 desc.text 的纯文字"}},
                    "module_stat": {"forward": {"count": 0}, "comment": {"count": 0},
                                    "like": {"count": 0}}
                }
            }]
        }}));
        let d = &page.dynamics;
        assert_eq!(d.len(), 2);
        assert_eq!(d[0].kind, "word");
        assert_eq!(d[0].body_kind, "text_only");
        assert_eq!(d[0].text, "第一段纯文字\n第二段继续");
        assert!(d[0].images.is_empty() && d[0].video.is_none());
        assert_eq!((d[0].forward_count, d[0].comment_count, d[0].like_count), (3, 4, 5));
        assert_eq!(d[1].body_kind, "text_only");
        assert_eq!(d[1].text, "只有 desc.text 的纯文字");
    }

    #[test]
    fn game_promo_dynamic_filtered_normal_kept() {
        let one = |v: serde_json::Value| {
            parse_dynamic_feed_page(&serde_json::json!({"data": {
                "has_more": false, "offset": "", "items": [v]}})).dynamics
        };
        // SCP-style game promo: opus title + big image + game additional card.
        let promo = one(serde_json::json!({
            "id_str": "1", "type": "DYNAMIC_TYPE_DRAW",
            "modules": {
                "module_author": {"name": "推广号", "mid": 1},
                "module_dynamic": {
                    "desc": {"text": "SCP 游戏开启预约 查看详情 #Toy#"},
                    "major": {"opus": {"title": "SCP 游戏", "summary": {"text": "查看详情"},
                        "pics": [{"url": "//p1.jpg", "width": 1200, "height": 675}]}},
                    "additional": {"type": "ADDITIONAL_TYPE_COMMON",
                        "common": {"title": "SCP 游戏", "button_text": "查看详情",
                            "jump_url": "https://www.biligame.com/detail/?id=1"}}
                },
                "module_stat": {}
            }
        }));
        assert!(promo[0].is_ad, "game promo card must be filtered");

        // Explicit game additional type.
        let promo2 = one(serde_json::json!({
            "id_str": "2", "type": "DYNAMIC_TYPE_DRAW",
            "modules": {
                "module_author": {"name": "x", "mid": 1},
                "module_dynamic": {
                    "desc": {"text": "新游上线"},
                    "major": {"draw": {"items": [{"src": "//p1.jpg", "width": 1, "height": 1}]}},
                    "additional": {"type": "ADDITIONAL_TYPE_GAME", "game": {"title": "某游戏"}}
                },
                "module_stat": {}
            }
        }));
        assert!(promo2[0].is_ad);

        // Body game link + promo CTA.
        let promo3 = one(serde_json::json!({
            "id_str": "3", "type": "DYNAMIC_TYPE_WORD",
            "modules": {
                "module_author": {"name": "x", "mid": 1},
                "module_dynamic": {"desc": {"text": "立即下载 https://game.bilibili.com/x"}},
                "module_stat": {}
            }
        }));
        assert!(promo3[0].is_ad);

        // Normal 图文 with Toy topic + image: kept.
        let normal = one(serde_json::json!({
            "id_str": "4", "type": "DYNAMIC_TYPE_DRAW",
            "modules": {
                "module_author": {"name": "UP", "mid": 1},
                "module_dynamic": {
                    "desc": {"text": "今天玩了 SCP 游戏，太吓人了 #Toy#"},
                    "major": {"opus": {"title": "", "summary": {"text": "今天玩了 SCP 游戏，太吓人了 #Toy#"},
                        "pics": [{"url": "//p1.jpg", "width": 800, "height": 600}]}}
                },
                "module_stat": {}
            }
        }));
        assert!(!normal[0].is_ad);
        assert_eq!(normal[0].body_kind, "text_image");

        // Pure text with an ordinary link / game mention: kept.
        let text_only = one(serde_json::json!({
            "id_str": "5", "type": "DYNAMIC_TYPE_WORD",
            "modules": {
                "module_author": {"name": "UP", "mid": 1},
                "module_dynamic": {"desc": {"text": "攻略写好了 https://www.bilibili.com/read/cv1 游戏很好玩"}},
                "module_stat": {}
            }
        }));
        assert!(!text_only[0].is_ad);
        assert_eq!(text_only[0].body_kind, "text_only");
    }

    #[test]
    fn toy_promo_filtered_and_web_label_not_naked_url() {
        let one = |v: serde_json::Value| {
            parse_dynamic_feed_page(&serde_json::json!({"data": {
                "has_more": false, "offset": "", "items": [v]}})).dynamics
        };
        // Real SCP shape: body web node jumping to bilibili.com/toy/.
        let promo = one(serde_json::json!({
            "id_str": "6", "type": "DYNAMIC_TYPE_DRAW",
            "modules": {
                "module_author": {"name": "lsword", "mid": 1},
                "module_dynamic": {
                    "desc": {"text": "SCP", "rich_text_nodes": [
                        {"type": "RICH_TEXT_NODE_TYPE_TEXT", "orig_text": "SCP "},
                        {"type": "RICH_TEXT_NODE_TYPE_WEB",
                         "orig_text": "https://www.bilibili.com/toy/abc?x=1",
                         "jump_url": "https://www.bilibili.com/toy/abc?x=1"}]},
                    "major": {"opus": {"title": "SCP", "summary": {"text": "SCP"},
                        "pics": [{"url": "//p1.jpg", "width": 1200, "height": 675}]}}
                },
                "module_stat": {}
            }
        }));
        assert!(promo[0].is_ad, "toy jump segment must filter");

        // Ordinary web node: display label, never the naked URL.
        let normal = one(serde_json::json!({
            "id_str": "7", "type": "DYNAMIC_TYPE_WORD",
            "modules": {
                "module_author": {"name": "UP", "mid": 1},
                "module_dynamic": {"desc": {"text": "看这个", "rich_text_nodes": [
                    {"type": "RICH_TEXT_NODE_TYPE_TEXT", "orig_text": "看这个 "},
                    {"type": "RICH_TEXT_NODE_TYPE_WEB",
                     "orig_text": "https://example.com/very/long/path?q=1",
                     "jump_url": "https://example.com/very/long/path?q=1"}]}},
                "module_stat": {}
            }
        }));
        assert!(!normal[0].is_ad);
        let web = normal[0].segments.iter().find(|x| x.kind == "web").unwrap();
        assert_eq!(web.text, "网页链接");
        assert!(web.jump_url.contains("example.com"));
    }

    #[test]
    fn jiaoyou_video_room_not_voice_and_co_stream_flag() {
        // Normal co-stream video room in the jiaoyou area: NOT voice.
        let room = parse_live_room_info(9, &serde_json::json!({"data": {
            "room_info": {"room_id": 9, "uid": 3, "title": "连线聊天",
                "area_name": "交友", "parent_area_name": "娱乐",
                "cover": "https://i0.hdslb.com/c.jpg"},
            "anchor_info": {"base_info": {"uname": "y", "face": ""}, "relation_info": {}},
            "battle_rank_entry_info": {"status": 1},
            "pk_info": {"status": 1, "users": [
                {"uid": 44, "uname": "对方", "face": "//i0.hdslb.com/o.jpg", "heart": 141}]}
        }}));
        assert!(!room.is_voice, "jiaoyou video room must keep its video");
        assert!(room.is_co_stream);
        assert_eq!(room.participants.len(), 1);
        assert_eq!(room.participants[0].heart, 141);
    }

    #[test]
    fn opus_desc_and_summary_both_kept_unless_true_duplicate() {
        let mk = |desc: &str, summary: &str, title: &str| serde_json::json!({
            "id_str": "10", "type": "DYNAMIC_TYPE_DRAW",
            "modules": {
                "module_author": {"name": "UP", "mid": 1},
                "module_dynamic": {
                    "desc": {"text": desc},
                    "major": {"opus": {
                        "title": title,
                        "summary": {"text": summary},
                        "pics": [{"url": "//p1.jpg", "width": 100, "height": 100}]
                    }}
                }
            }
        });
        let one = |v: serde_json::Value| {
            parse_dynamic_feed_page(&serde_json::json!({"data": {
                "has_more": false, "offset": "", "items": [v]}})).dynamics
        };
        // 图+文: desc and summary differ -> both shown, image kept
        let d = one(mk("第一段", "第二段", "我的标题"));
        assert_eq!(d[0].text, "第一段\n第二段");
        assert_eq!(d[0].title, "我的标题");
        assert_eq!(d[0].body_kind, "text_image");
        assert_eq!(d[0].images.len(), 1);
        // summary is the fuller body containing desc -> summary once
        let d = one(mk("正文", "正文全文在这里", ""));
        assert_eq!(d[0].text, "正文全文在这里");
        // desc fuller than summary -> desc once
        let d = one(mk("正文全文在这里", "正文", ""));
        assert_eq!(d[0].text, "正文全文在这里");
        // summary == desc (true duplicate) -> one copy, image still shown
        let d = one(mk("同一段文字", "同一段文字", ""));
        assert_eq!(d[0].text, "同一段文字");
        assert_eq!(d[0].images.len(), 1);
        // title is body's first line -> body kept whole, title dropped
        let d = one(mk("标题行\n正文继续", "", "标题行"));
        assert!(d[0].title.is_empty());
        assert_eq!(d[0].text, "标题行\n正文继续");
    }

    #[test]
    fn article_dynamic_distinguished_and_detail_nodes_parse() {
        let feed = parse_dynamic_feed_page(&serde_json::json!({"data": {
            "has_more": false, "offset": "", "items": [{
                "id_str": "7", "type": "DYNAMIC_TYPE_ARTICLE",
                "modules": {
                    "module_author": {"name": "专栏君", "mid": 5},
                    "module_dynamic": {"major": {"article": {
                        "id": 12345, "title": "长文", "desc": "摘要文字",
                        "covers": ["//cover.jpg"], "stat": {"view": 6789}
                    }}}
                }
            }]
        }}));
        let d = &feed.dynamics[0];
        assert!(d.is_article);
        assert_eq!(d.article_id, 12345);
        assert_eq!(d.article_summary, "摘要文字");
        assert_eq!(d.article_view, 6789);
        assert_eq!(d.body_kind, "article");
        assert!(d.text.is_empty(), "article summary must not render as 图文 body");

        let detail = parse_article_detail(&serde_json::json!({"data": {
            "id": 12345, "title": "长文", "summary": "摘要",
            "banner_url": "//banner.jpg",
            "author": {"name": "专栏君", "mid": 5, "face": "//f.jpg"},
            "stats": {"view": 100, "reply": 3, "like": 9},
            "content": "<h2>小节</h2><p>第一段&amp;内容</p><p><img data-src=\"//img1.jpg\"></p><blockquote>引用</blockquote><p>第二段</p>"
        }}), 0);
        assert_eq!(detail.view, 100);
        let kinds: Vec<&str> = detail.nodes.iter().map(|n| n.kind.as_str()).collect();
        assert_eq!(kinds, vec!["heading", "paragraph", "image", "quote", "paragraph"]);
        assert_eq!(detail.nodes[1].text, "第一段&内容");
        assert_eq!(detail.nodes[2].url, "https://img1.jpg");
        // No body -> empty nodes (honest degradation, no fake reader)
        let empty = parse_article_detail(&serde_json::json!({"data": {"title": "t"}}), 42);
        assert!(empty.nodes.is_empty());
        assert_eq!(empty.id, 42);
    }

    #[test]
    fn build_dyn_contents_splits_mentions() {
        let ats = vec![serde_json::json!({"name": "小明", "uid": 42})];
        let contents = build_dyn_contents("hi @小明 看看", &ats);
        assert_eq!(contents.len(), 3);
        assert_eq!(contents[0]["raw_text"], "hi ");
        assert_eq!(contents[1]["type"], 2);
        assert_eq!(contents[1]["biz_id"], "42");
        assert_eq!(contents[2]["raw_text"], " 看看");
        let plain = build_dyn_contents("纯文本", &[]);
        assert_eq!(plain.len(), 1);
        assert_eq!(plain[0]["type"], 1);
    }

    #[test]
    fn parse_session_msgs_bubbles_oldest_first() {
        let json = serde_json::json!({"data": {"messages": [
            {"sender_uid": 42, "msg_type": 1, "content": "{\"content\":\"第二条\"}",
             "msg_seqno": 200, "timestamp": 2000, "msg_status": 0},
            {"sender_uid": 7, "msg_type": 1, "content": "{\"content\":\"第一条\"}",
             "msg_seqno": 100, "timestamp": 1000, "msg_status": 0},
            {"sender_uid": 7, "msg_type": 2, "content": "{\"url\":\"//i0.hdslb.com/a.jpg\"}",
             "msg_seqno": 300, "timestamp": 3000, "msg_status": 0},
            {"sender_uid": 7, "msg_type": 1, "content": "{\"content\":\"秘密\"}",
             "msg_seqno": 400, "timestamp": 4000, "msg_status": 1},
            {"sender_uid": 7, "msg_type": 11,
             "content": "{\"title\":\"分享的视频\",\"bvid\":\"BV1xx411c7mD\"}",
             "msg_seqno": 500, "timestamp": 5000, "msg_status": 0}
        ]}});
        let msgs = parse_session_msgs(&json, 42);
        assert_eq!(msgs.len(), 5);
        assert_eq!(msgs[0].text, "第一条");
        assert!(!msgs[0].is_self);
        assert_eq!(msgs[1].text, "第二条");
        assert!(msgs[1].is_self);
        assert_eq!(msgs[2].image_url, "https://i0.hdslb.com/a.jpg");
        assert!(msgs[3].recalled);
        assert_eq!(msgs[3].text, "消息已撤回");
        assert_eq!(msgs[4].bvid, "BV1xx411c7mD");
        assert_eq!(msgs[4].text, "分享的视频");
        assert!(parse_session_msgs(&serde_json::json!({"data": {"messages": null}}), 42).is_empty());
    }

    #[tokio::test]
    async fn require_csrf_rejects_guest_and_allows_authed_incognito() {
        let client = BiliClient::new().expect("client");
        assert!(client.like_video("BV1xx411c7mD", true).await.is_err());

        let sess = AccountSession {
            sessdata: "s".into(),
            bili_jct: "j".into(),
            ..Default::default()
        };
        client.set_session(sess).await;
        client.set_incognito(true).await;
        assert_eq!(client.require_csrf().await.expect("csrf"), "j");
    }

    #[test]
    fn parse_piliplus_parity_models_work() {
        let hot = serde_json::json!({
            "list": [
                { "keyword": "Rust", "show_name": "Rust 2026", "icon": "//i0.hdslb.com/hot.png" },
                { "keyword": "", "show_name": "skip" }
            ]
        });
        let hot_items = parse_hot_search_items(&hot);
        assert_eq!(hot_items.len(), 1);
        assert_eq!(hot_items[0].keyword, "Rust");
        assert_eq!(hot_items[0].show_name, "Rust 2026");

        let card_json = serde_json::json!({
            "data": {
                "following": true,
                "archive_count": 88,
                "follower": 123456,
                "like_num": 999999,
                "card": {
                    "mid": "42",
                    "name": "极客湾",
                    "face": "//a.jpg",
                    "sign": "硬核评测",
                    "attention": 15,
                    "level_info": { "current_level": 6 }
                }
            }
        });
        let card = parse_user_card_info(&card_json, 42);
        assert_eq!(card.mid, 42);
        assert_eq!(card.name, "极客湾");
        assert_eq!(card.level, 6);
        assert_eq!(card.fans, 123456);
        assert!(card.following);

        let space_json = serde_json::json!({
            "data": {
                "list": {
                    "vlist": [{
                        "bvid": "BV1ab411c7mD",
                        "aid": 555,
                        "title": "评测",
                        "pic": "//p.jpg",
                        "author": "极客湾",
                        "mid": 42,
                        "length": "15:20",
                        "play": 88888,
                        "video_review": 321,
                        "created": 1700000000
                    }]
                }
            }
        });
        let vids = parse_space_videos(&space_json);
        assert_eq!(vids.len(), 1);
        assert_eq!(vids[0].duration, 920);
        assert_eq!(vids[0].view, 88888);

        let series_json = serde_json::json!({
            "data": {
                "archives": [{
                    "bvid": "BV1knSMzvEic",
                    "aid": 117845749012376_i64,
                    "title": "徒步三天",
                    "pic": "http://i0.hdslb.com/a.jpg",
                    "duration": 3877,
                    "pubdate": 1798189200,
                    "upMid": 946974,
                    "stat": { "view": 2398731 }
                }]
            }
        });
        let svids = parse_series_space_videos(&series_json, 946974);
        assert_eq!(svids.len(), 1);
        assert_eq!(svids[0].bvid, "BV1knSMzvEic");
        assert_eq!(svids[0].view, 2398731);
        assert_eq!(svids[0].owner_mid, 946974);

        let rel_json = serde_json::json!({
            "data": {
                "list": [{
                    "mid": 77,
                    "uname": "测试粉丝",
                    "face": "//f.jpg",
                    "sign": "你好",
                    "attribute": 6
                }]
            }
        });
        let rels = parse_relation_users(&rel_json);
        assert_eq!(rels.len(), 1);
        assert_eq!(rels[0].attribute, 6);

        let unread_json = serde_json::json!({
            "data": { "reply": 3, "at": 1, "like": 10, "sys_msg": 2 }
        });
        let unread = parse_unread_count(&unread_json);
        assert_eq!(unread.total, 16);

        let sub_json = serde_json::json!({
            "data": {
                "page": { "count": 25 },
                "replies": [{
                    "rpid": 101,
                    "like": 5,
                    "ctime": 1700000001,
                    "rcount": 0,
                    "member": { "uname": "Bob", "avatar": "//b.jpg" },
                    "content": { "message": "回复楼中楼" }
                }]
            }
        });
        let sub = parse_sub_replies_page(&sub_json, 1, 1);
        assert_eq!(sub.items.len(), 1);
        assert!(!sub.is_end);
        assert_eq!(sub.next_offset, "2");
    }

    #[test]
    fn dynamic_emoji_nodes_become_gapless_segments() {
        let desc = serde_json::json!({
            "text": "投票[此局归于她手 动态表情包_前部！][此局归于她手 动态表情包_中部！][此局归于她手 动态表情包_后部！]",
            "rich_text_nodes": [
                {"type":"RICH_TEXT_NODE_TYPE_TEXT","orig_text":"投票"},
                {"type":"RICH_TEXT_NODE_TYPE_EMOJI","orig_text":"[此局归于她手 动态表情包_前部！]","emoji":{"icon_url":"https://i0.hdslb.com/a.png","size":2}},
                {"type":"RICH_TEXT_NODE_TYPE_EMOJI","orig_text":"[此局归于她手 动态表情包_中部！]","emoji":{"icon_url":"https://i0.hdslb.com/b.png","size":2}},
                {"type":"RICH_TEXT_NODE_TYPE_EMOJI","orig_text":"[此局归于她手 动态表情包_后部！]","emoji":{"webp_url":"https://i0.hdslb.com/c.webp","icon_url":"https://i0.hdslb.com/c.png","size":2}}
            ]
        });
        let segs = dynamic_desc_segments(&desc);
        assert_eq!(segs.len(), 4);
        assert_eq!(segs[1].kind, "emoji");
        assert_eq!(segs[1].size, 2);
        assert!(segs[3].url.ends_with("c.webp"));
    }

    #[test]
    fn reply_emote_map_and_pictures_parse() {
        let json = serde_json::json!({"data":{"replies":[{
            "rpid": 7, "like": 3, "ctime": 1, "rcount": 0,
            "member": {"uname":"u","avatar":"//i0.hdslb.com/f.jpg"},
            "content": {
                "message": "好看[doge]真的[普通括号]",
                "emote": {"[doge]": {"url":"http://i0.hdslb.com/d.png","meta":{"size":1}}},
                "pictures": [{"img_src":"http://i0.hdslb.com/bfs/new_dyn/x.jpg","img_width":1080,"img_height":1468,"img_size":244}]
            }
        }],"cursor":{"is_end":true}}});
        let page = parse_reply_page(&json);
        let item = &page.items[0];
        assert_eq!(item.pictures.len(), 1);
        assert_eq!(item.pictures[0].width, 1080);
        assert!(item.segments.iter().any(|s| s.kind=="emoji" && s.url.ends_with("d.png")));
        assert!(item.segments.iter().any(|s| s.text.contains("[普通括号]")));
    }

    #[test]
    fn pack_token_without_data_becomes_placeholder_segment() {
        let segs = segmentize_reply_message("hi[某 动态表情包_中部！]bye", &Value::Null);
        assert_eq!(segs.len(), 3);
        assert_eq!(segs[1].kind, "emoji");
        assert!(segs[1].url.is_empty());
    }

    #[test]
    fn dynamic_comment_targets() {
        assert_eq!(dynamic_comment_target("av", "123", 456, 0), (456, 1));
        assert_eq!(dynamic_comment_target("article", "123", 0, 789), (789, 12));
        assert_eq!(dynamic_comment_target("draw", "987654321", 0, 0), (987654321, 17));
    }

    #[test]
    fn dynamic_author_decor_action_and_goods_parse() {
        let feed = parse_dynamic_feed_page(&serde_json::json!({"data": {
            "has_more": false, "offset": "",
            "up_list": {"items": [
                {"mid": 1, "uname": "直播UP", "face": "https://i0.hdslb.com/a.jpg",
                 "has_update": true, "live_status": 1, "room_id": 42},
                {"mid": 2, "uname": "未读UP", "face": "", "has_update": true, "live_status": 0}
            ]},
            "items": [{
                "id_str": "100", "type": "DYNAMIC_TYPE_AV",
                "modules": {
                    "module_author": {
                        "mid": 7, "name": "粉名UP", "face": "https://i0.hdslb.com/f.jpg",
                        "pub_ts": 1700000000, "pub_time": "1小时前",
                        "pendant": {"image": "https://i0.hdslb.com/p.png",
                                    "image_enhance": "https://i0.hdslb.com/pe.png"},
                        "official": {"type": 0, "desc": "知名UP主"},
                        "vip": {"type": 2, "status": 1, "nickname_color": "#FB7299",
                                "avatar_subscript_url": "https://i0.hdslb.com/vip.png"},
                        "decorate_card": {"card_url": "https://i0.hdslb.com/card.png"}
                    },
                    "module_dynamic": {
                        "desc": {"rich_text_nodes": [
                            {"type": "RICH_TEXT_NODE_TYPE_TEXT", "orig_text": "新视频 "},
                            {"type": "RICH_TEXT_NODE_TYPE_TOPIC", "orig_text": "#日常#", "rid": 55},
                            {"type": "RICH_TEXT_NODE_TYPE_AT", "orig_text": "@好友", "rid": 8},
                            {"type": "RICH_TEXT_NODE_TYPE_WEB", "orig_text": "链接",
                             "jump_url": "https://example.com/x"}
                        ]},
                        "major": {"archive": {
                            "bvid": "BV1xx", "aid": 9, "title": "标题",
                            "cover": "https://i0.hdslb.com/c.jpg",
                            "duration_text": "03:20",
                            "stat": {"play": "1.2万", "danmaku": "345"}
                        }},
                        "additional": {"type": "ADDITIONAL_TYPE_GOODS", "goods": {"items": [{
                            "title": "Toy小卡", "cover": "https://i0.hdslb.com/g.jpg",
                            "price_text": "¥99", "jump_url": "https://mall.bilibili.com/x"
                        }]}}
                    },
                    "module_stat": {"forward": {"count": 1}, "comment": {"count": 2},
                                    "like": {"count": 3}}
                }
            }, {
                "id_str": "101", "type": "DYNAMIC_TYPE_LIVE_RCMD",
                "modules": {
                    "module_author": {"mid": 3, "name": "主播", "face": "",
                                      "pub_action": "直播了"},
                    "module_dynamic": {"major": {"live_rcmd": {"content":
                        "{\"live_play_info\":{\"room_id\":66,\"live_status\":1,\"title\":\"开播\",\"cover\":\"https://i0.hdslb.com/l.jpg\",\"online\":12345}}"}}},
                    "module_stat": {}
                }
            }]
        }}));
        assert_eq!(feed.live_up_count, 1);
        assert_eq!(feed.up_list.len(), 2);
        let d = &feed.dynamics[0];
        assert_eq!(d.action_text, "投稿了视频");
        assert_eq!(d.author_pendant, "https://i0.hdslb.com/pe.png");
        assert_eq!(d.author_official_type, 0);
        assert_eq!(d.author_official_desc, "知名UP主");
        assert_eq!(d.author_vip_type, 2);
        assert_eq!(d.author_vip_status, 1);
        assert_eq!(d.author_name_color, "#FB7299");
        assert_eq!(d.author_vip_subscript_url, "https://i0.hdslb.com/vip.png");
        assert_eq!(d.decoration_url, "https://i0.hdslb.com/card.png");
        assert_eq!(d.goods_title, "Toy小卡");
        assert_eq!(d.goods_price, "¥99");
        assert_eq!(d.goods_jump_url, "https://mall.bilibili.com/x");
        let kinds: Vec<&str> = d.segments.iter().map(|x| x.kind.as_str()).collect();
        assert_eq!(kinds, vec!["text", "topic", "at", "web"]);
        assert_eq!(d.segments[1].rid, 55);
        assert_eq!(d.segments[3].jump_url, "https://example.com/x");
        let live = &feed.dynamics[1];
        assert_eq!(live.action_text, "直播了");
        assert_eq!(live.live_online, 12345);
        assert_eq!(live.author_official_type, -1);
        assert!(live.author_pendant.is_empty());
    }

    #[test]
    fn message_sessions_parse_system_user_and_summary() {
        let json = serde_json::json!({"data":{"session_list":[
            {"talker_id":844424930131966i64,"session_type":1,"is_follow":1,"is_dnd":1,
             "session_ts":1712305278098351i64,"unread_count":4,"system_msg_type":7,
             "account_info":{"name":"UP主小助手","pic_url":"https://message.biliimg.com/x.png"},
             "last_msg":{"msg_type":10,"content":"{\"title\":\"流量奖励到账通知\",\"text\":\"恭喜\"}","timestamp":1712305278}},
            {"talker_id":293793435,"session_type":1,"is_follow":0,"is_dnd":0,
             "session_ts":1709385615744065i64,"unread_count":0,"system_msg_type":0,
             "last_msg":{"msg_type":1,"content":"{\"content\":\"你好呀\"}","timestamp":1709385615}},
            {"talker_id":123,"session_type":2,"group_name":"应援团","group_cover":"//i0.hdslb.com/g.png",
             "session_ts":1709000000000000i64,"unread_count":9,
             "last_msg":{"msg_type":2,"content":"{\"url\":\"x\"}","timestamp":1709000000}}
        ]}});
        let mut sessions = parse_message_sessions(&json);
        assert_eq!(sessions.len(), 3);
        assert_eq!(sessions[0].name, "UP主小助手");
        assert_eq!(sessions[0].summary, "恭喜");
        assert!(sessions[0].is_dnd);
        assert_eq!(sessions[0].time_sec, 1712305278);
        assert_eq!(sessions[1].summary, "你好呀");
        assert_eq!(sessions[2].name, "应援团");
        assert_eq!(sessions[2].summary, "[图片]");
        let cards = serde_json::json!({"data":[{"mid":293793435,"name":"某UP","face":"//i0.hdslb.com/f.jpg","official_verify":{"type":0}}]});
        apply_user_cards(&mut sessions, &cards);
        assert_eq!(sessions[1].name, "某UP");
        assert_eq!(sessions[1].official_type, 0);
        assert_eq!(extract_dynamic_id_from_str("https://t.bilibili.com/123456789"), "123456789");
    }

    #[test]
    fn live_danmaku_event_parse_and_commerce_dropped() {
        let msg = parse_live_danmaku_event(&serde_json::json!({
            "cmd": "DANMU_MSG",
            "info": [[0, 1, 25, 16777215, 1700000000], "主播好", [42, "观众甲", 1, 0],
                     [12, "粉丝牌", "主播", 66, 5816798], [25, 0]]
        })).unwrap();
        assert_eq!(msg.kind, "danmu");
        assert_eq!(msg.uname, "观众甲");
        assert!(msg.is_admin);
        assert_eq!(msg.medal_name, "粉丝牌");
        assert_eq!(msg.medal_level, 12);
        assert_eq!(msg.medal_color, 5816798);
        assert_eq!(msg.user_level, 25);

        let enter = parse_live_danmaku_event(&serde_json::json!({
            "cmd": "INTERACT_WORD",
            "data": {"msg_type": 1, "uid": 7, "uname": "路人", "timestamp": 1700000001,
                     "fans_medal": {"medal_name": "牌", "medal_level": 3}}
        })).unwrap();
        assert_eq!(enter.kind, "enter");
        assert_eq!(enter.uname, "路人");

        // Paid/commerce events never render.
        assert!(parse_live_danmaku_event(&serde_json::json!({
            "cmd": "SUPER_CHAT_MESSAGE", "data": {"message": "付费留言"}
        })).is_none());
        assert!(parse_live_danmaku_event(&serde_json::json!({
            "cmd": "SEND_GIFT", "data": {"giftName": "礼物"}
        })).is_none());
    }

    #[test]
    fn relation_attribute_following_mapping() {
        for (attr, want) in [(2, true), (6, true), (0, false), (1, false), (5, false)] {
            let r = parse_relation(9, &serde_json::json!({"data": {"attribute": attr}}));
            assert_eq!(r.following, want, "attribute={attr}");
            assert_eq!(r.attribute, attr);
        }
        // String attribute + missing data tolerated.
        assert!(parse_relation(9, &serde_json::json!({"data": {"attribute": "2"}})).following);
        assert!(!parse_relation(9, &serde_json::json!({})).following);
    }

    #[test]
    fn live_room_info_voice_cover_seats_tolerant() {
        let voice = parse_live_room_info(207094, &serde_json::json!({"data": {
            "room_info": {"room_id": 207094, "uid": 11, "title": "交友厅",
                "area_name": "交友", "parent_area_name": "娱乐", "online": 19,
                "live_status": 1, "user_cover": "//i0.hdslb.com/cover.jpg"},
            "anchor_info": {"base_info": {"uname": "主播", "face": "//i0.hdslb.com/f.jpg"},
                "relation_info": {"attention": 100, "is_follow": 1}},
            "voice_room": {"mic_seats": [
                {"uid": 21, "uname": "一麦", "face": "//i0.hdslb.com/a.jpg", "heart": 5, "is_admin": 1},
                {"user": {"mid": 22, "name": "二麦", "avatar": "https://i0.hdslb.com/b.jpg"}},
                {"uid": 0, "uname": ""}
            ]}
        }}));
        assert!(voice.is_voice);
        assert_eq!(voice.cover, "https://i0.hdslb.com/cover.jpg");
        assert_eq!(voice.parent_area_name, "娱乐");
        assert!(voice.is_following);
        assert_eq!(voice.seats.len(), 2);
        assert_eq!(voice.seats[0].heart, 5);
        assert!(voice.seats[0].is_admin);
        assert_eq!(voice.seats[1].uid, 22);

        // Parent-area 语音 + keyframe cover fallback, no seats node.
        let by_parent = parse_live_room_info(1, &serde_json::json!({"data": {
            "room_info": {"room_id": 1, "uid": 2, "title": "唱歌",
                "area_name": "唱见", "parent_area_name": "语音直播",
                "keyframe": "https://i0.hdslb.com/k.jpg"},
            "anchor_info": {"base_info": {"uname": "x", "face": ""}, "relation_info": {}}
        }}));
        assert!(by_parent.is_voice);
        assert_eq!(by_parent.cover, "https://i0.hdslb.com/k.jpg");
        assert!(by_parent.seats.is_empty());

        // Ordinary room: not voice, numeric special_type not guessed.
        let normal = parse_live_room_info(2, &serde_json::json!({"data": {
            "room_info": {"room_id": 2, "uid": 3, "title": "游戏直播",
                "area_name": "单机游戏", "parent_area_name": "游戏",
                "special_type": 1, "cover": "https://i0.hdslb.com/c.jpg"},
            "anchor_info": {"base_info": {"uname": "y", "face": ""}, "relation_info": {}}
        }}));
        assert!(!normal.is_voice);
        assert!(!normal.is_following);
    }

    #[test]
    fn paid_charge_and_ad_dynamics_flagged_not_title_guessed() {
        let mk = |id: &str, archive: serde_json::Value, extra: serde_json::Value| {
            let mut item = serde_json::json!({
                "id_str": id, "type": "DYNAMIC_TYPE_AV",
                "modules": {
                    "module_author": {"mid": 1, "name": "UP", "face": ""},
                    "module_dynamic": {"major": {"archive": archive}},
                    "module_stat": {}
                }
            });
            if let (Some(o), Some(e)) = (item.as_object_mut(), extra.as_object()) {
                for (k, v) in e { o.insert(k.clone(), v.clone()); }
            }
            item
        };
        let feed = parse_dynamic_feed_page(&serde_json::json!({"data": {
            "has_more": false, "offset": "", "items": [
                mk("1", serde_json::json!({"bvid": "BVpaid", "title": "付费标题也算",
                    "rights": {"ugc_pay": 1}}), serde_json::json!({})),
                mk("2", serde_json::json!({"bvid": "BVcharge", "title": "t",
                    "charge": {"is_charge": true}}), serde_json::json!({})),
                mk("3", serde_json::json!({"bvid": "BVfree", "title": "聊聊付费与充电"}),
                   serde_json::json!({})),
                mk("4", serde_json::json!({"bvid": "BVad", "title": "t"}),
                   serde_json::json!({"is_ad": true})),
                mk("5", serde_json::json!({"bvid": "BVreplay", "title": "t",
                    "badge": {"text": "直播回放"}}), serde_json::json!({}))
            ]
        }}));
        let flags: Vec<(bool, bool)> =
            feed.dynamics.iter().map(|d| (d.is_paid, d.is_ad)).collect();
        assert_eq!(flags, vec![(true, false), (true, false), (false, false),
                               (false, true), (false, false)]);
        // TV projection keeps only free, non-ad videos （直播回放保留）.
        let bvids: Vec<&str> = feed.items.iter().map(|v| v.bvid.as_str()).collect();
        assert_eq!(bvids, vec!["BVfree", "BVreplay"]);
        assert_eq!(feed.dynamics[4].action_text, "投稿了直播回放");
    }

    #[test]
    fn dynamic_action_text_variants_and_goods_node_fallback() {
        // pub_action wins verbatim; label/kind derivation otherwise.
        let author = serde_json::json!({"pub_action": "投稿了直播回放"});
        assert_eq!(dynamic_action_text(&author, "av", &[], false, 0), "投稿了直播回放");
        assert_eq!(
            dynamic_action_text(&serde_json::json!({}), "av",
                                &["直播回放".to_string()], false, 0),
            "投稿了直播回放");
        assert_eq!(dynamic_action_text(&serde_json::json!({}), "article", &[], true, 0),
                   "投稿了文章");
        assert_eq!(dynamic_action_text(&serde_json::json!({}), "word", &[], false, 0), "");

        let feed = parse_dynamic_feed_page(&serde_json::json!({"data": {
            "has_more": false, "offset": "", "items": [{
                "id_str": "200", "type": "DYNAMIC_TYPE_DRAW",
                "modules": {
                    "module_author": {"mid": 5, "name": "UP", "face": ""},
                    "module_dynamic": {"desc": {"rich_text_nodes": [
                        {"type": "RICH_TEXT_NODE_TYPE_GOODS", "orig_text": "手办",
                         "goods": {"title": "手办", "cover": "https://i0.hdslb.com/h.jpg",
                                   "price": "¥299", "jump_url": "https://mall.bilibili.com/h"}}
                    ]}},
                    "module_stat": {}
                }
            }]
        }}));
        let d = &feed.dynamics[0];
        assert_eq!(d.goods_title, "手办");
        assert_eq!(d.goods_price, "¥299");
        assert_eq!(feed.live_up_count, 0);
    }

    #[test]
    fn extract_bvid_handles_utf8_cjk_and_emoji_without_panic() {
        // Multi-byte UTF-8 boundary right inside a false "BV1" prefix
        assert_eq!(extract_bvid_from_str("BV1中文测试🎉🚀"), None);
        assert_eq!(extract_bvid_from_str("前缀BV1🔥视频BV1xx411c7mD结尾"), Some("BV1xx411c7mD".into()));
        assert_eq!(extract_bvid_from_str("BV1short"), None);
        assert_eq!(extract_bvid_from_str("BV1xx411c7mD"), Some("BV1xx411c7mD".into()));
    }

    #[test]
    fn parse_webmask_segment_rejects_truncated_and_negative_bounds() {
        // Claims 500 segments on a 20-byte buffer -> must return Err, never panic
        let mut malformed = Vec::new();
        malformed.extend_from_slice(b"MASK");
        malformed.extend_from_slice(&[0u8; 8]);
        malformed.extend_from_slice(&500i32.to_be_bytes());
        malformed.extend_from_slice(&[0u8; 4]);
        assert!(parse_webmask_segment(&malformed, 0).is_err());

        // Negative start offset -> must return Err, never wrap to huge usize
        let mut neg = Vec::new();
        neg.extend_from_slice(b"MASK");
        neg.extend_from_slice(&[0u8; 8]);
        neg.extend_from_slice(&1i32.to_be_bytes());
        neg.extend_from_slice(&0i64.to_be_bytes());
        neg.extend_from_slice(&(-10i64).to_be_bytes());
        assert!(parse_webmask_segment(&neg, 0).is_err());
    }

    #[test]
    fn live_stream_parser_uses_chosen_codec_qn() {
        let json = serde_json::json!({
            "data": {
                "is_portrait": false,
                "playurl_info": {
                    "playurl": {
                        "stream": [
                            {
                                "protocol_name": "http_hls",
                                "format": [{
                                    "format_name": "fmp4",
                                    "codec": [{
                                        "current_qn": 10000,
                                        "accept_qn": [10000, 400],
                                        "base_url": "/live/master.m3u8",
                                        "url_info": [{ "host": "https://hls.example.com", "extra": "?k=1" }]
                                    }]
                                }]
                            },
                            {
                                "protocol_name": "http_stream",
                                "format": [{
                                    "format_name": "flv",
                                    "codec": [{
                                        "current_qn": 150,
                                        "accept_qn": [150],
                                        "base_url": "/live/stream.flv",
                                        "url_info": [{ "host": "https://flv.example.com", "extra": "" }]
                                    }]
                                }]
                            }
                        ]
                    }
                }
            }
        });
        let info = parse_live_stream_info(12345, 400, &json).expect("live parse");
        assert!(info.is_hls);
        assert_eq!(info.qn, 10000, "must preserve chosen HLS fMP4 current_qn, not later FLV qn");
    }

    #[tokio::test]
    async fn report_heartbeat_skips_in_incognito() {
        let client = BiliClient::new().expect("client");
        client
            .set_session(AccountSession {
                sessdata: "s".into(),
                bili_jct: "j".into(),
                ..Default::default()
            })
            .await;
        client.set_incognito(true).await;
        assert!(!client.report_heartbeat(123, 456, 30).await.expect("incognito skip"));
    }

    #[test]
    fn resolve_dm_grpc_buvid_masks_in_incognito_and_empty() {
        assert_eq!(
            BiliClient::resolve_dm_grpc_buvid(true, "REAL_BUVID3_ABC"),
            "XYBILI000RUST000CORE"
        );
        assert_eq!(
            BiliClient::resolve_dm_grpc_buvid(true, ""),
            "XYBILI000RUST000CORE"
        );
        assert_eq!(
            BiliClient::resolve_dm_grpc_buvid(false, ""),
            "XYBILI000RUST000CORE"
        );
        assert_eq!(
            BiliClient::resolve_dm_grpc_buvid(false, "REAL_BUVID3_ABC"),
            "REAL_BUVID3_ABC"
        );
    }

    #[test]
    fn parse_dynamic_full_feed_draw_forward_word_article_live() {
        let json = serde_json::json!({
            "data": {
                "has_more": true,
                "offset": "cursor-2",
                "items": [
                    {
                        "id_str": "1001",
                        "type": "DYNAMIC_TYPE_DRAW",
                        "modules": {
                            "module_author": {"name": "画师", "mid": 11, "face": "//f.jpg", "pub_ts": 1710000000, "pub_time": "1小时前"},
                            "module_dynamic": {
                                "desc": {"text": "新图九宫格"},
                                "major": {"type": "MAJOR_TYPE_DRAW", "draw": {"items": [
                                    {"src": "//i1.jpg", "width": 100, "height": 100},
                                    {"src": "http://i2.jpg", "width": 100, "height": 100}
                                ]}}
                            },
                            "module_stat": {"forward": {"count": 3}, "comment": {"count": 45}, "like": {"count": 678}}
                        }
                    },
                    {
                        "id_str": "1002",
                        "type": "DYNAMIC_TYPE_FORWARD",
                        "modules": {
                            "module_author": {"name": "转发者", "mid": 22, "face": "//g.jpg", "pub_ts": 1710001000},
                            "module_dynamic": {"desc": {"text": "转一下"}},
                            "module_stat": {"forward": {"count": 0}, "comment": {"count": 1}, "like": {"count": 2}}
                        },
                        "orig": {
                            "id_str": "900",
                            "type": "DYNAMIC_TYPE_AV",
                            "modules": {
                                "module_author": {"name": "原UP", "mid": 33, "face": "//h.jpg", "pub_ts": 1709990000},
                                "module_dynamic": {"major": {"archive": {
                                    "bvid": "BV1orig", "aid": "42", "title": "原视频",
                                    "cover": "//c.jpg", "duration_text": "3:21",
                                    "stat": {"play": "2万", "danmaku": "-"}
                                }}}
                            }
                        }
                    },
                    {
                        "id_str": "1003",
                        "type": "DYNAMIC_TYPE_WORD",
                        "modules": {
                            "module_author": {"name": "碎碎念", "mid": 44, "face": "", "pub_ts": 1710002000},
                            "module_dynamic": {"desc": {"rich_text_nodes": [
                                {"orig_text": "今天"}, {"orig_text": "#话题#"}
                            ]}}
                        }
                    },
                    {
                        "id_str": "1004",
                        "type": "DYNAMIC_TYPE_ARTICLE",
                        "modules": {
                            "module_author": {"name": "专栏君", "mid": 55, "face": "//a.jpg", "pub_ts": 1710003000},
                            "module_dynamic": {"major": {"article": {
                                "title": "长文标题", "desc": "摘要",
                                "covers": ["//cover.jpg"]
                            }}}
                        }
                    },
                    {
                        "id_str": "1005",
                        "type": "DYNAMIC_TYPE_LIVE_RCMD",
                        "modules": {
                            "module_author": {"name": "主播", "mid": 66, "face": "//l.jpg", "pub_ts": 1710004000},
                            "module_dynamic": {"major": {"live_rcmd": {
                                "content": "{\"live_play_info\":{\"room_id\":777,\"title\":\"开播啦\",\"cover\":\"//live.jpg\"}}"
                            }}}
                        }
                    },
                    {"id_str": "1006", "type": "DYNAMIC_TYPE_UNKNOWN_X", "modules": {}}
                ]
            }
        });
        let feed = parse_dynamic_feed_page(&json);
        // Empty/unknown entry is dropped, the rest survive in order.
        assert_eq!(feed.dynamics.len(), 5);
        assert_eq!(feed.offset, "cursor-2");

        let draw = &feed.dynamics[0];
        assert_eq!(draw.kind, "draw");
        assert_eq!(draw.author_name, "画师");
        assert_eq!(draw.pub_time, "1小时前");
        assert_eq!(draw.text, "新图九宫格");
        assert_eq!(draw.images.len(), 2);
        assert_eq!(draw.images[1], "https://i2.jpg");
        assert_eq!(draw.forward_count, 3);
        assert_eq!(draw.comment_count, 45);
        assert_eq!(draw.like_count, 678);

        let fwd = &feed.dynamics[1];
        assert_eq!(fwd.kind, "forward");
        let orig = fwd.forward.as_ref().expect("forward orig parsed");
        assert_eq!(orig.author_name, "原UP");
        let video = orig.video.as_ref().expect("orig archive parsed");
        assert_eq!(video.bvid, "BV1orig");
        assert_eq!(video.view, 20000);
        assert_eq!(video.danmaku, 0);
        // Forwarded videos do not leak into the TV video-only projection.
        assert!(feed.items.is_empty());

        assert_eq!(feed.dynamics[2].text, "今天#话题#");
        assert_eq!(feed.dynamics[3].title, "长文标题");
        assert_eq!(feed.dynamics[3].images.len(), 1);
        assert_eq!(feed.dynamics[4].live_room_id, 777);
        assert_eq!(feed.dynamics[4].title, "开播啦");
    }

    #[test]
    fn parse_archive_card_ranking_region_shape() {
        // Shape actually returned by x/web-interface/ranking/region today.
        let v = serde_json::json!({
            "aid": "114256632618805",
            "bvid": "BV1B8ZJYTEPg",
            "title": "现代修仙",
            "play": 9417907,
            "video_review": 4556,
            "mid": 654552,
            "author": "圆桌动漫",
            "pic": "http://i2.hdslb.com/bfs/archive/x.jpg",
            "duration": "49:20"
        });
        let card = parse_archive_card(&v).expect("ranking card");
        assert_eq!(card.owner_name, "圆桌动漫");
        assert_eq!(card.owner_mid, 654552);
        assert_eq!(card.view, 9417907);
        assert_eq!(card.danmaku, 4556);
        assert_eq!(card.duration, 49 * 60 + 20);
        assert_eq!(card.aid, 114256632618805);

        // Original dynamic/region shape still parses.
        let v2 = serde_json::json!({
            "aid": 123, "bvid": "BV1region", "title": "分区视频", "pic": "//p.jpg",
            "owner": {"name": "分区UP", "mid": 9, "face": "//face.jpg"},
            "stat": {"view": 888, "danmaku": 7},
            "duration": 61, "pubdate": 1710000000
        });
        let card2 = parse_archive_card(&v2).expect("region card");
        assert_eq!(card2.owner_name, "分区UP");
        assert_eq!(card2.view, 888);
        assert_eq!(card2.duration, 61);
    }

    #[tokio::test]
    #[ignore]
    async fn live_api_piliplus_smoke() {
        let client = BiliClient::new().expect("client");
        let hot = client.get_hot_search().await;
        println!("HOT_SEARCH: {:?}", hot.as_ref().map(|v| v.len()));
        let card = client.get_user_card(946974).await;
        println!("USER_CARD: {:?}", card.as_ref().map(|c| (&c.name, c.fans, c.archive_count)));
        let vids = client.get_user_videos(946974, 1, 10).await;
        println!("USER_VIDEOS_P1: {:?}", vids.as_ref().map(|v| v.len()));
        let vids2 = client.get_user_videos(946974, 2, 10).await;
        println!("USER_VIDEOS_P2: {:?}", vids2.as_ref().map(|v| v.len()));
        if let Err(e) = &vids {
            println!("USER_VIDEOS_ERR: {:?}", e);
        }
        let search = client.search_videos_ordered("Rust", 1, "click").await;
        println!("SEARCH_ORDERED: {:?}", search.as_ref().map(|v| v.len()));
        if let Err(e) = &search {
            println!("SEARCH_ORDERED_ERR: {:?}", e);
        }
        let replies = client.get_replies_with_mode(170001, "", 3).await;
        println!("REPLIES_HOT: {:?}", replies.as_ref().map(|p| p.items.len()));
        if let Ok(p) = &replies {
            if let Some(r) = p.items.iter().find(|r| r.rcount > 0) {
                let sub = client.get_sub_replies(170001, r.rpid, 1, 10).await;
                println!("SUB_REPLIES: {:?}", sub.as_ref().map(|sp| (sp.items.len(), sp.is_end)));
                if let Err(e) = &sub {
                    println!("SUB_REPLIES_ERR: {:?}", e);
                }
            }
        }
        assert!(hot.is_ok() && !hot.unwrap().is_empty());
        assert!(card.is_ok());
        assert!(vids.is_ok() && !vids.unwrap().is_empty());
        assert!(search.is_ok() && !search.unwrap().is_empty());
    }

    #[test]
    fn dimension_parsing_and_portrait_detection() {
        // Vertical (portrait) page dimension as returned for 竖屏 videos.
        let page = serde_json::json!({
            "cid": 1, "page": 1,
            "dimension": { "width": 1080, "height": 1920, "rotate": 0 }
        });
        let (w, h, r) = parse_dimension(&page);
        assert_eq!((w, h, r), (1080, 1920, 0));
        assert!(is_portrait_dimension(w, h, r));

        // Landscape stays landscape; rotate=90 flips it to portrait display.
        assert!(!is_portrait_dimension(1920, 1080, 0));
        assert!(is_portrait_dimension(1920, 1080, 90));
        assert!(is_portrait_dimension(1920, 1080, 270));
        assert!(!is_portrait_dimension(1920, 1080, 180));
        assert!(!is_portrait_dimension(1080, 1080, 0)); // square is not portrait

        // Missing / zero dimensions must not be guessed as portrait.
        let empty = serde_json::json!({ "cid": 2 });
        assert_eq!(parse_dimension(&empty), (0, 0, 0));
        assert!(!is_portrait_dimension(0, 0, 0));

        // Flat width/height fields also parse.
        let flat = serde_json::json!({ "width": 720, "height": 1280 });
        assert_eq!(parse_dimension(&flat), (720, 1280, 0));
    }

    #[test]
    fn stream_dimension_prefers_served_quality_track() {
        let track = |id: i32, width: i32, height: i32| DashMediaTrack {
            id,
            base_url: "https://example.invalid/v.m4s".to_string(),
            backup_urls: vec!["https://example.invalid/backup.m4s".to_string()],
            bandwidth: 1_000_000,
            mime_type: "video/mp4".to_string(),
            codecs: "avc1".to_string(),
            width,
            height,
            frame_rate: "30".to_string(),
        };
        let videos = vec![track(80, 1080, 1920), track(64, 720, 1280), track(32, 0, 0)];
        assert_eq!(stream_dimension(&videos, 64), (720, 1280));
        // Unknown quality falls back to the largest sized track.
        assert_eq!(stream_dimension(&videos, 16), (1080, 1920));
        assert!(is_portrait_dimension(1080, 1920, 0));
        assert_eq!(stream_dimension(&[], 80), (0, 0));
    }

    #[test]
    fn parse_article_nodes_handles_non_ascii_case_length_change() {
        let html = "İK<H2>标题中文</H2><P>前缀İK中文<IMG data-src=\"//i0.hdslb.com/a.jpg\"/></P>";
        let nodes = parse_article_nodes(html);
        assert!(nodes.iter().any(|n| n.kind == "heading" && n.level == 2 && n.text == "标题中文"));
        assert!(nodes.iter().any(|n| n.kind == "image" && n.url == "https://i0.hdslb.com/a.jpg"));
        assert!(nodes.iter().any(|n| n.kind == "paragraph" && n.text == "前缀İK中文"));
    }

    #[test]
    fn parse_article_nodes_deep_nesting_does_not_overflow() {
        let html = format!(
            "{}<img src=\"https://example.com/x.png\"/>深层文本{}",
            "<p>".repeat(300),
            "</p>".repeat(300)
        );
        let nodes = parse_article_nodes(&html);
        assert!(!nodes.is_empty());
        assert!(nodes.iter().any(|n| n.text.contains("深层文本")));
    }

    #[test]
    fn normalize_birthday_mmdd_handles_formats() {
        assert_eq!(normalize_birthday_mmdd("1999-05-07"), "0507");
        assert_eq!(normalize_birthday_mmdd("05-07"), "0507");
        assert_eq!(normalize_birthday_mmdd("1230"), "1230");
        assert_eq!(normalize_birthday_mmdd("1999-5-7"), "0507");
        assert_eq!(normalize_birthday_mmdd("0000-00-00"), "");
        assert_eq!(normalize_birthday_mmdd("2020-13-01"), "");
        assert_eq!(normalize_birthday_mmdd(""), "");
    }

    #[test]
    fn beijing_mmdd_formats_utc_plus_8_correctly() {
        // 2026-12-29T16:30:00Z == 2026-12-30T00:30:00+08:00
        assert_eq!(beijing_mmdd(1798561800), "1230");
        // 2026-12-31T16:00:00Z == 2027-01-01T00:00:00+08:00
        assert_eq!(beijing_mmdd(1798732800), "0101");
    }

    #[test]
    fn parse_splash_bundle_brand_and_show_merge_and_expiry() {
        let now = 1_798_561_800i64;
        let brand = serde_json::json!({
            "code": 0,
            "data": {
                "pull_interval": 1800,
                "list": [
                    {
                        "id": 10,
                        "thumb": "https://i0.hdslb.com/bfs/archive/a.png",
                        "logo_url": "https://i0.hdslb.com/bfs/archive/logo.png",
                        "mode": "half",
                        "thumb_name": "BW 2020",
                        "source": "brand"
                    },
                    {
                        "id": 34,
                        "thumb": "https://i0.hdslb.com/bfs/feed-admin/b.jpg",
                        "logo_url": "",
                        "mode": "full",
                        "thumb_name": "元旦",
                        "source": "brand"
                    },
                    {
                        "id": 99,
                        "thumb": "https://i0.hdslb.com/bfs/feed-admin/expired.jpg",
                        "thumb_name": "过期活动",
                        "source": "brand"
                    }
                ],
                "show": [
                    {
                        "id": 34,
                        "begin_time": now - 60,
                        "end_time": now + 3600,
                        "probability": 0.4,
                        "duration": 4
                    },
                    {
                        "id": 99,
                        "begin_time": now - 7200,
                        "end_time": now - 3600,
                        "probability": 1.0,
                        "duration": 3
                    }
                ]
            }
        });
        let bundle = parse_splash_bundle(Some(&brand), None, now, None, "1230", 0.2);
        assert_eq!(bundle.pull_interval, 1800);
        // Expired item 99 is dropped, 10 and 34 remain.
        assert_eq!(bundle.items.len(), 2);
        let egg = bundle.selected_easter_egg.expect("expected active easter egg");
        assert_eq!(egg.id, 34);
        assert_eq!(egg.duration, 4);
        assert_eq!(egg.probability, Some(0.4));
        assert!(egg.is_easter_egg);

        // Roll above probability skips easter egg.
        let skipped = parse_splash_bundle(Some(&brand), None, now, None, "1230", 0.5);
        assert!(skipped.selected_easter_egg.is_none());
    }

    #[test]
    fn parse_splash_bundle_filters_commercial_items_conservatively() {
        let now = 1_798_561_800i64;
        let splash = serde_json::json!({
            "code": 0,
            "data": {
                "pull_interval": 900,
                "list": [
                    {
                        "id": 1,
                        "thumb": "https://i0.hdslb.com/bfs/ad1.jpg",
                        "is_ad": true,
                        "cm_mark": 0,
                        "uri": "bilibili://video/BV1xx411c7mD"
                    },
                    {
                        "id": 2,
                        "thumb": "https://i0.hdslb.com/bfs/ad2.jpg",
                        "is_ad": false,
                        "cm_mark": 1,
                        "uri": "bilibili://video/BV1xx411c7mD"
                    },
                    {
                        "id": 3,
                        "thumb": "https://i0.hdslb.com/bfs/ad3.jpg",
                        "is_ad": false,
                        "cm_mark": 0,
                        "uri": "taobao://item.taobao.com/item.htm?id=1"
                    },
                    {
                        "id": 4,
                        "thumb": "https://i0.hdslb.com/bfs/ad4.jpg",
                        "uri": "https://mall.bilibili.com/detail.html"
                    },
                    {
                        "id": 5,
                        "thumb": "https://i0.hdslb.com/bfs/ad5.jpg",
                        "uri": "bilibili://mall/home"
                    },
                    {
                        "id": 6,
                        "thumb": "https://i0.hdslb.com/bfs/event_ok.jpg",
                        "title": "新年彩蛋",
                        "begin_time": now - 10,
                        "end_time": now + 600,
                        "duration": 3,
                        "uri": "bilibili://video/BV1xx411c7mD"
                    }
                ]
            }
        });
        let bundle = parse_splash_bundle(None, Some(&splash), now, None, "1230", 0.99);
        assert_eq!(bundle.pull_interval, 900);
        assert_eq!(bundle.items.len(), 1);
        assert_eq!(bundle.items[0].id, 6);
        assert_eq!(bundle.items[0].source, "event");
        assert!(bundle.items[0].probability.is_none());
        // No probability field => deterministically selected inside validity window.
        assert_eq!(bundle.selected_easter_egg.as_ref().map(|i| i.id), Some(6));
    }

    #[test]
    fn parse_splash_bundle_birthday_requires_matching_real_birthday() {
        let now = 1_798_561_800i64;
        let splash = serde_json::json!({
            "code": 0,
            "data": {
                "list": [
                    {
                        "id": 77,
                        "thumb": "https://i0.hdslb.com/bfs/bday.jpg",
                        "title": "生日快乐",
                        "is_birthday": true,
                        "begin_time": now - 10,
                        "end_time": now + 3600,
                        "duration": 3
                    }
                ]
            }
        });
        // Missing birthday => never triggers
        let none_bday = parse_splash_bundle(None, Some(&splash), now, None, "1230", 0.0);
        assert!(none_bday.selected_easter_egg.is_none());
        // Mismatched birthday => never triggers
        let wrong_bday = parse_splash_bundle(None, Some(&splash), now, Some("0507"), "1230", 0.0);
        assert!(wrong_bday.selected_easter_egg.is_none());
        // Matching real birthday => triggers
        let match_bday = parse_splash_bundle(None, Some(&splash), now, Some("1230"), "1230", 0.0);
        assert_eq!(match_bday.selected_easter_egg.as_ref().map(|i| i.id), Some(77));
        assert_eq!(match_bday.selected_easter_egg.as_ref().map(|i| i.source.as_str()), Some("birthday"));
    }
}

static SPLASH_ROLL_SEQ: AtomicU64 = AtomicU64::new(1);

fn next_splash_roll(seed_nanos: u64) -> f64 {
    let seq = SPLASH_ROLL_SEQ.fetch_add(1, Ordering::Relaxed);
    let mut z = seed_nanos ^ seq.wrapping_mul(0x9E37_79B9_7F4A_7C15);
    z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
    z = z ^ (z >> 31);
    ((z >> 11) as f64) * (1.0 / ((1u64 << 53) as f64))
}

fn normalize_birthday_mmdd(raw: &str) -> String {
    let s = raw.trim();
    if s.is_empty() {
        return String::new();
    }
    let parts: Vec<&str> = s.split(|c: char| c == '-' || c == '/' || c == '.').collect();
    let (m, d) = if parts.len() == 3 {
        (parts[1].parse::<u32>().ok(), parts[2].parse::<u32>().ok())
    } else if parts.len() == 2 {
        (parts[0].parse::<u32>().ok(), parts[1].parse::<u32>().ok())
    } else if s.len() == 4 && s.bytes().all(|b| b.is_ascii_digit()) {
        (s[0..2].parse::<u32>().ok(), s[2..4].parse::<u32>().ok())
    } else {
        (None, None)
    };
    match (m, d) {
        (Some(mv), Some(dv)) if (1..=12).contains(&mv) && (1..=31).contains(&dv) => {
            format!("{mv:02}{dv:02}")
        }
        _ => String::new(),
    }
}

/// Pure UTC+8 (CST) calendar date formatted as "MMDD".
fn beijing_mmdd(now_sec: i64) -> String {
    let cst = now_sec.saturating_add(8 * 3600);
    let days = cst.div_euclid(86_400);
    // Howard Hinnant's civil_from_days algorithm.
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = (z - era * 146_097) as u64;
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146_096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    format!("{m:02}{d:02}")
}

fn is_allowed_internal_splash_uri(uri: &str) -> bool {
    let u = uri.trim().to_ascii_lowercase();
    if u.is_empty() {
        return true;
    }
    if u.contains("mall.bilibili.com")
        || u.contains("show.bilibili.com")
        || u.starts_with("bilibili://mall")
        || u.starts_with("bilibili://vip")
    {
        return false;
    }
    const ALLOWED_PREFIXES: &[&str] = &[
        "bilibili://video/",
        "bilibili://live/",
        "bilibili://bangumi/",
        "bilibili://pgc/",
        "bilibili://dynamic/",
        "bilibili://space/",
        "bilibili://opus/",
        "https://www.bilibili.com/",
        "https://m.bilibili.com/",
        "https://live.bilibili.com/",
        "https://space.bilibili.com/",
        "https://t.bilibili.com/",
        "https://b23.tv/",
    ];
    ALLOWED_PREFIXES.iter().any(|p| u.starts_with(p))
}

fn is_commercial_splash_item(v: &Value) -> bool {
    if v["is_ad"].as_bool().unwrap_or(false)
        || v["is_ad"].as_i64().unwrap_or(0) != 0
        || v["is_ad_loc"].as_bool().unwrap_or(false)
    {
        return true;
    }
    match &v["cm_mark"] {
        Value::Bool(true) => return true,
        Value::Number(n) if n.as_i64().unwrap_or(0) > 0 => return true,
        Value::String(s) if !s.trim().is_empty() && s.trim() != "0" => return true,
        _ => {}
    }
    if !v["ad_cb"].as_str().unwrap_or("").trim().is_empty() {
        return true;
    }
    let src = v["source"].as_str().unwrap_or("").to_ascii_lowercase();
    if src == "ad" || src.contains("commercial") || src.starts_with("cm") || src.ends_with("_ad") {
        return true;
    }
    // card_type 1 = ad splash, 2 = ad splash variant in some Bilibili responses.
    let card_type = v["card_type"].as_i64().unwrap_or(0);
    if card_type == 1 || card_type == 2 {
        if src != "brand" && src != "birthday" && !v["is_birthday"].as_bool().unwrap_or(false) {
            return true;
        }
    }
    let uri = v["uri"].as_str().unwrap_or("").trim();
    if !uri.is_empty() && !is_allowed_internal_splash_uri(uri) {
        return true;
    }
    false
}

fn parse_probability(v: &Value) -> Option<f64> {
    let p = match v {
        Value::Number(n) => n.as_f64()?,
        Value::String(s) => s.trim().parse::<f64>().ok()?,
        _ => return None,
    };
    if !p.is_finite() {
        return None;
    }
    let norm = if p > 1.0 { p / 100.0 } else { p };
    Some(norm.clamp(0.0, 1.0))
}

fn is_within_splash_window(item: &SplashItem, now_sec: i64) -> bool {
    if item.begin_time > 0 && now_sec < item.begin_time {
        return false;
    }
    if item.end_time > 0 && now_sec > item.end_time {
        return false;
    }
    true
}

fn select_easter_egg(
    items: &[SplashItem],
    now_sec: i64,
    user_birthday_mmdd: Option<&str>,
    today_mmdd: &str,
    roll: f64,
) -> Option<SplashItem> {
    let user_bday = user_birthday_mmdd
        .map(normalize_birthday_mmdd)
        .filter(|s| !s.is_empty());
    let is_birthday_today = user_bday.as_deref() == Some(today_mmdd) && !today_mmdd.is_empty();

    let mut birthday_candidates = Vec::new();
    let mut other_candidates = Vec::new();
    for item in items {
        if !item.is_easter_egg || !is_within_splash_window(item, now_sec) {
            continue;
        }
        if item.source == "birthday" {
            if is_birthday_today {
                birthday_candidates.push(item);
            }
        } else {
            other_candidates.push(item);
        }
    }

    for candidate in birthday_candidates.into_iter().chain(other_candidates) {
        match candidate.probability {
            Some(p) => {
                if roll < p {
                    return Some(candidate.clone());
                }
            }
            None => return Some(candidate.clone()),
        }
    }
    None
}

pub fn parse_splash_bundle(
    brand_json: Option<&Value>,
    splash_json: Option<&Value>,
    now_sec: i64,
    user_birthday_mmdd: Option<&str>,
    today_mmdd: &str,
    roll: f64,
) -> SplashBundle {
    let mut items: Vec<SplashItem> = Vec::new();
    let mut expired_brand_ids: std::collections::HashSet<i64> = std::collections::HashSet::new();
    let mut pull_interval = 0i64;

    if let Some(bj) = brand_json {
        let data = &bj["data"];
        let pi = data["pull_interval"].as_i64().unwrap_or(0);
        if pi > 0 {
            pull_interval = pi;
        }
        if let Some(list) = data["list"].as_array() {
            for entry in list {
                if is_commercial_splash_item(entry) {
                    continue;
                }
                let id = entry["id"].as_i64().unwrap_or(0);
                let thumb = normalize_url(entry["thumb"].as_str().unwrap_or(""));
                if id <= 0 || thumb.is_empty() {
                    continue;
                }
                let logo_url = normalize_url(entry["logo_url"].as_str().unwrap_or(""));
                let title = entry["thumb_name"]
                    .as_str()
                    .or_else(|| entry["title"].as_str())
                    .unwrap_or("")
                    .trim()
                    .to_string();
                let mode = entry["mode"].as_str().unwrap_or("").trim().to_string();
                let uri_raw = entry["uri"].as_str().unwrap_or("").trim();
                let uri = if is_allowed_internal_splash_uri(uri_raw) {
                    uri_raw.to_string()
                } else {
                    String::new()
                };
                items.push(SplashItem {
                    id,
                    title,
                    thumb,
                    logo_url,
                    mode,
                    source: "brand".into(),
                    begin_time: entry["begin_time"].as_i64().unwrap_or(0),
                    end_time: entry["end_time"].as_i64().unwrap_or(0),
                    duration: entry["duration"].as_i64().unwrap_or(3).clamp(1, 10) as i32,
                    probability: parse_probability(&entry["probability"]),
                    uri,
                    is_easter_egg: false,
                });
            }
        }
        if let Some(shows) = data["show"].as_array() {
            for sh in shows {
                let id = sh["id"].as_i64().unwrap_or(0);
                if id <= 0 {
                    continue;
                }
                let begin = sh["begin_time"].as_i64().unwrap_or(0);
                let end = sh["end_time"].as_i64().unwrap_or(0);
                if end > 0 && now_sec > end {
                    expired_brand_ids.insert(id);
                    continue;
                }
                let duration = sh["duration"].as_i64().unwrap_or(3).clamp(1, 10) as i32;
                let probability = parse_probability(&sh["probability"]);
                if let Some(item) = items.iter_mut().find(|it| it.source == "brand" && it.id == id) {
                    item.begin_time = begin;
                    item.end_time = end;
                    item.duration = duration;
                    item.probability = probability;
                    if begin <= 0 || now_sec >= begin {
                        item.is_easter_egg = true;
                    }
                }
            }
        }
    }

    if !expired_brand_ids.is_empty() {
        items.retain(|it| !(it.source == "brand" && expired_brand_ids.contains(&it.id)));
    }

    if let Some(sj) = splash_json {
        let data = &sj["data"];
        let pi = data["pull_interval"].as_i64().unwrap_or(0);
        if pull_interval <= 0 && pi > 0 {
            pull_interval = pi;
        }
        let mut show_meta: std::collections::HashMap<i64, (i64, i64, i32, Option<f64>)> =
            std::collections::HashMap::new();
        if let Some(shows) = data["show"].as_array() {
            for sh in shows {
                let id = sh["id"].as_i64().unwrap_or(0);
                if id <= 0 {
                    continue;
                }
                let begin = sh["begin_time"].as_i64().unwrap_or(0);
                let end = sh["end_time"].as_i64().unwrap_or(0);
                let dur = sh["duration"].as_i64().unwrap_or(3).clamp(1, 10) as i32;
                let prob = parse_probability(&sh["probability"]);
                show_meta.insert(id, (begin, end, dur, prob));
            }
        }
        if let Some(list) = data["list"].as_array() {
            for entry in list {
                if is_commercial_splash_item(entry) {
                    continue;
                }
                let id = entry["id"].as_i64().unwrap_or(0);
                let thumb = normalize_url(entry["thumb"].as_str().unwrap_or(""));
                if id <= 0 || thumb.is_empty() {
                    continue;
                }
                let (sh_begin, sh_end, sh_dur, sh_prob) =
                    show_meta.get(&id).copied().unwrap_or((0, 0, 0, None));
                let begin_time = entry["begin_time"].as_i64().filter(|&v| v > 0).unwrap_or(sh_begin);
                let end_time = entry["end_time"].as_i64().filter(|&v| v > 0).unwrap_or(sh_end);
                if end_time > 0 && now_sec > end_time {
                    continue;
                }
                let duration_raw = entry["duration"].as_i64().filter(|&v| v > 0).unwrap_or(sh_dur as i64);
                let duration = if duration_raw > 0 { duration_raw } else { 3 }.clamp(1, 10) as i32;
                let probability = parse_probability(&entry["probability"]).or(sh_prob);
                let title = entry["title"]
                    .as_str()
                    .or_else(|| entry["thumb_name"].as_str())
                    .unwrap_or("")
                    .trim()
                    .to_string();
                let src_raw = entry["source"].as_str().unwrap_or("").to_ascii_lowercase();
                let is_bday = entry["is_birthday"].as_bool().unwrap_or(false)
                    || src_raw.contains("birthday")
                    || title.contains("生日");
                let source = if is_bday { "birthday" } else { "event" };
                let uri_raw = entry["uri"].as_str().unwrap_or("").trim();
                let uri = if is_allowed_internal_splash_uri(uri_raw) {
                    uri_raw.to_string()
                } else {
                    String::new()
                };
                let new_item = SplashItem {
                    id,
                    title,
                    thumb,
                    logo_url: normalize_url(entry["logo_url"].as_str().unwrap_or("")),
                    mode: entry["mode"].as_str().unwrap_or("full").trim().to_string(),
                    source: source.into(),
                    begin_time,
                    end_time,
                    duration,
                    probability,
                    uri,
                    is_easter_egg: true,
                };
                if let Some(existing) = items
                    .iter_mut()
                    .find(|it| it.source == new_item.source && it.id == new_item.id)
                {
                    if existing.title.is_empty() && !new_item.title.is_empty() {
                        existing.title = new_item.title;
                    }
                    if existing.logo_url.is_empty() && !new_item.logo_url.is_empty() {
                        existing.logo_url = new_item.logo_url;
                    }
                    if existing.uri.is_empty() && !new_item.uri.is_empty() {
                        existing.uri = new_item.uri;
                    }
                    existing.begin_time = new_item.begin_time;
                    existing.end_time = new_item.end_time;
                    existing.duration = new_item.duration;
                    existing.probability = new_item.probability.or(existing.probability);
                    existing.is_easter_egg = true;
                } else {
                    items.push(new_item);
                }
            }
        }
    }

    let selected_easter_egg = select_easter_egg(&items, now_sec, user_birthday_mmdd, today_mmdd, roll);
    SplashBundle {
        items,
        selected_easter_egg,
        pull_interval,
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct DmMaskInfo {
    pub mask_url: String,
    pub fps: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct DmMaskFrame {
    pub time_ms: i64,
    /// SVG path data in a 320x180 viewBox with transform
    /// translate(0,180) scale(0.1,-0.1), as produced by the mask service.
    pub path: String,
}

pub fn parse_dm_mask(json: &Value) -> Option<DmMaskInfo> {
    let mask = json.get("data")?.get("dm_mask")?;
    let url = mask.get("mask_url")?.as_str()?.trim().to_string();
    if url.is_empty() {
        return None;
    }
    Some(DmMaskInfo {
        mask_url: if url.starts_with("//") { format!("https:{}", url) } else { url },
        fps: mask.get("fps").and_then(|v| v.as_i64()).unwrap_or(30),
    })
}

/// Parse one segment of a .webmask binary: "MASK" header, big-endian
/// segment table (time_ms, offset), gzip blocks of concatenated
/// data:image/svg+xml;base64 frames.
pub fn parse_webmask_segment(buf: &[u8], segment_index: i64) -> Result<Vec<DmMaskFrame>, String> {
    use base64::{engine::general_purpose::STANDARD, Engine};
    use std::io::Read;
    const MAX_WEBMASK_RAW_BYTES: u64 = 16 * 1024 * 1024;
    if buf.len() < 16 || &buf[0..4] != b"MASK" {
        return Err("not a webmask file".into());
    }
    let read_be_i32 = |o: usize| -> Result<i64, String> {
        let slice = buf
            .get(o..o + 4)
            .ok_or_else(|| "webmask truncated header".to_string())?;
        Ok(i32::from_be_bytes([slice[0], slice[1], slice[2], slice[3]]) as i64)
    };
    let read_be_i64 = |o: usize| -> Result<i64, String> {
        let slice = buf
            .get(o..o + 8)
            .ok_or_else(|| "webmask truncated segment table".to_string())?;
        let arr: [u8; 8] = slice
            .try_into()
            .map_err(|_| "webmask invalid i64".to_string())?;
        Ok(i64::from_be_bytes(arr))
    };
    let segments = read_be_i32(12)?;
    if segments <= 0 || segment_index < 0 || segment_index >= segments {
        return Ok(Vec::new());
    }
    let idx = segment_index as usize;
    let table_entry = 16usize
        .checked_add(idx.checked_mul(16).ok_or("webmask index overflow")?)
        .ok_or("webmask index overflow")?;
    let seg_time = read_be_i64(table_entry)?;
    let start_i64 = read_be_i64(table_entry + 8)?;
    let end_i64 = if idx + 1 < segments as usize {
        let next_entry = table_entry
            .checked_add(24)
            .ok_or("webmask index overflow")?;
        read_be_i64(next_entry)?
    } else {
        buf.len() as i64
    };
    if start_i64 < 0 || end_i64 <= start_i64 {
        return Err("webmask segment out of range".into());
    }
    let start = start_i64 as usize;
    let end = end_i64 as usize;
    if start >= buf.len() || end > buf.len() {
        return Err("webmask segment out of range".into());
    }
    let mut raw = Vec::new();
    flate2::read::GzDecoder::new(&buf[start..end])
        .take(MAX_WEBMASK_RAW_BYTES + 1)
        .read_to_end(&mut raw)
        .map_err(|e| e.to_string())?;
    if raw.len() as u64 > MAX_WEBMASK_RAW_BYTES {
        return Err("webmask segment exceeds size limit".into());
    }
    let marker = b"data:image/svg+xml;base64,";
    let mut frames = Vec::new();
    let mut pos = 0usize;
    while let Some(rel) = raw[pos..]
        .windows(marker.len())
        .position(|w| w == marker)
    {
        let b64_start = pos + rel + marker.len();
        let b64_end = raw[b64_start..]
            .iter()
            .position(|b| !(b.is_ascii_alphanumeric() || *b == b'+' || *b == b'/' || *b == b'='))
            .map(|o| b64_start + o)
            .unwrap_or(raw.len());
        pos = b64_end;
        let Ok(svg_bytes) = STANDARD.decode(&raw[b64_start..b64_end]) else { continue };
        let svg = String::from_utf8_lossy(&svg_bytes);
        if let Some(d_start) = svg.find("d=\"") {
            let rest = &svg[d_start + 3..];
            if let Some(d_end) = rest.find('"') {
                frames.push(DmMaskFrame {
                    time_ms: seg_time,
                    path: rest[..d_end].to_string(),
                });
            }
        }
    }
    // Frames inside a segment are evenly spaced across its 10s span.
    if !frames.is_empty() {
        let step = 10_000i64 / frames.len() as i64;
        for (i, f) in frames.iter_mut().enumerate() {
            f.time_ms = seg_time + step * i as i64;
        }
    }
    Ok(frames)
}


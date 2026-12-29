use bili_cast::{
    discover_devices, fetch_bilicast_status, send_bilicast_command, send_dlna_play, CastCommand,
    TvCastReceiver, TvPlaybackStatus,
};
use bili_danmaku::DanmakuFilterConfig;
use bili_net::{parse_live_danmaku_event, AccountSession, BiliClient, RoamingConfig};
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jfloat, jint, jlong, jstring};
use jni::JNIEnv;
use serde::Serialize;
use std::sync::OnceLock;
use tokio::runtime::Runtime;

static RT: OnceLock<Runtime> = OnceLock::new();
static CLIENT: OnceLock<BiliClient> = OnceLock::new();
static TV_RECEIVER: OnceLock<TvCastReceiver> = OnceLock::new();

fn runtime() -> &'static Runtime {
    RT.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .thread_name("bili-rust-io")
            .thread_keep_alive(std::time::Duration::from_secs(30))
            .enable_all()
            .build()
            .expect("failed to build tokio runtime")
    })
}

fn client() -> &'static BiliClient {
    CLIENT.get_or_init(|| BiliClient::new().expect("failed to init BiliClient"))
}

fn tv_receiver() -> &'static TvCastReceiver {
    TV_RECEIVER.get_or_init(TvCastReceiver::new)
}

fn jstr_to_string(env: &mut JNIEnv, s: JString) -> String {
    if s.is_null() {
        return String::new();
    }
    env.get_string(&s)
        .map(|js| js.into())
        .unwrap_or_default()
}

#[derive(Serialize)]
struct OkEnvelope<'a, T: Serialize + ?Sized> {
    ok: bool,
    data: &'a T,
}

#[derive(Serialize)]
struct ErrEnvelope<'a> {
    ok: bool,
    error: &'a str,
}

fn ok_json<T: Serialize>(env: &mut JNIEnv, data: &T) -> jstring {
    let payload = serde_json::to_string(&OkEnvelope { ok: true, data })
        .unwrap_or_else(|e| format!("{{\"ok\":false,\"error\":\"{}\"}}", e));
    env.new_string(payload)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn err_json(env: &mut JNIEnv, msg: impl std::fmt::Display) -> jstring {
    let err_str = msg.to_string();
    let payload = serde_json::to_string(&ErrEnvelope {
        ok: false,
        error: &err_str,
    })
    .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"serialization error\"}".to_string());
    env.new_string(payload)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeVersion(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    ok_json(&mut env, &"bili-core 0.1.0 (Rust + HTTP/2 gRPC + DualCast)")
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeSetSession(
    mut env: JNIEnv,
    _class: JClass,
    session_json: JString,
) -> jstring {
    let raw = jstr_to_string(&mut env, session_json);
    match serde_json::from_str::<AccountSession>(&raw) {
        Ok(session) => {
            runtime().block_on(client().set_session(session));
            ok_json(&mut env, &true)
        }
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeSetIncognito(
    mut env: JNIEnv,
    _class: JClass,
    enabled: jboolean,
) -> jstring {
    runtime()
        .block_on(client().set_incognito(enabled != 0));
    ok_json(&mut env, &(enabled != 0))
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetHomeFeed(
    mut env: JNIEnv,
    _class: JClass,
    fresh_idx: jint,
    page_size: jint,
) -> jstring {
    match runtime()
        .block_on(client().get_home_feed(fresh_idx, page_size))
    {
        Ok(cards) => ok_json(&mut env, &cards),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetPopular(
    mut env: JNIEnv,
    _class: JClass,
    pn: jint,
    ps: jint,
) -> jstring {
    match runtime().block_on(client().get_popular(pn, ps)) {
        Ok(cards) => ok_json(&mut env, &cards),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetRegionFeed(
    mut env: JNIEnv,
    _class: JClass,
    rid: jint,
    pn: jint,
    ps: jint,
) -> jstring {
    match runtime()
        .block_on(client().get_region_feed(rid, pn, ps))
    {
        Ok(cards) => ok_json(&mut env, &cards),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetBangumiSections(
    mut env: JNIEnv, _class: JClass, season_type: jint, page: jint,
) -> jstring {
    match runtime().block_on(client().get_bangumi_sections(season_type, page)) {
        Ok(sections) => ok_json(&mut env, &sections),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetSplashList(
    mut env: JNIEnv, _class: JClass, width: jint, height: jint,
) -> jstring {
    match runtime().block_on(client().get_splash_bundle(width, height)) {
        Ok(bundle) => ok_json(&mut env, &bundle),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeResolveBangumiEp(
    mut env: JNIEnv, _class: JClass, ep_id: jlong,
) -> jstring {
    match runtime().block_on(client().resolve_bangumi_ep(ep_id)) {
        Ok(bvid) => ok_json(&mut env, &bvid),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetBangumiDetail(
    mut env: JNIEnv, _class: JClass, season_id: jlong, ep_id: jlong,
) -> jstring {
    match runtime().block_on(client().get_bangumi_detail(season_id, ep_id)) {
        Ok(v) => ok_json(&mut env, &v),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeSearchSuggest(
    mut env: JNIEnv, _class: JClass, term: JString,
) -> jstring {
    let kw = jstr_to_string(&mut env, term);
    match runtime().block_on(client().search_suggest(&kw)) {
        Ok(v) => ok_json(&mut env, &v),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeSearchVideos(
    mut env: JNIEnv,
    _class: JClass,
    keyword: JString,
    page: jint,
) -> jstring {
    let kw = jstr_to_string(&mut env, keyword);
    match runtime()
        .block_on(client().search_videos(&kw, page))
    {
        Ok(cards) => ok_json(&mut env, &cards),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetVideoDetail(
    mut env: JNIEnv,
    _class: JClass,
    bvid: JString,
) -> jstring {
    let id = jstr_to_string(&mut env, bvid);
    match runtime().block_on(client().get_video_detail(&id)) {
        Ok(detail) => ok_json(&mut env, &detail),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetRelatedVideos(
    mut env: JNIEnv,
    _class: JClass,
    bvid: JString,
) -> jstring {
    let id = jstr_to_string(&mut env, bvid);
    match runtime().block_on(client().get_related_videos(&id)) {
        Ok(cards) => ok_json(&mut env, &cards),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetPlayUrl(
    mut env: JNIEnv,
    _class: JClass,
    bvid: JString,
    cid: jlong,
    qn: jint,
) -> jstring {
    let id = jstr_to_string(&mut env, bvid);
    match runtime()
        .block_on(client().get_play_url(&id, cid, qn))
    {
        Ok(stream) => ok_json(&mut env, &stream),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetPlayUrlMp4(
    mut env: JNIEnv,
    _class: JClass,
    bvid: JString,
    cid: jlong,
    qn: jint,
) -> jstring {
    let id = jstr_to_string(&mut env, bvid);
    match runtime()
        .block_on(client().get_play_url_mp4(&id, cid, qn))
    {
        Ok(url) => ok_json(&mut env, &url),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeSetRoamingConfig(
    mut env: JNIEnv,
    _class: JClass,
    config_json: JString,
) -> jstring {
    let raw = jstr_to_string(&mut env, config_json);
    match serde_json::from_str::<RoamingConfig>(&raw) {
        Ok(cfg) => {
            runtime().block_on(client().set_roaming_config(cfg));
            ok_json(&mut env, &true)
        }
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeSetSponsorBlockApi(
    mut env: JNIEnv,
    _class: JClass,
    api_url: JString,
) -> jstring {
    let url = jstr_to_string(&mut env, api_url);
    runtime().block_on(client().set_sponsor_block_api(&url));
    ok_json(&mut env, &true)
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeTestRoamingServers(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let results = runtime().block_on(client().test_roaming_servers());
    ok_json(&mut env, &results)
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeTestUposServers(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let results = runtime().block_on(client().test_upos_servers());
    ok_json(&mut env, &results)
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeExportRoamingConfig(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let cfg = runtime().block_on(client().get_roaming_config());
    match bili_net::roaming::export_config_json(&cfg) {
        Ok(json) => ok_json(&mut env, &json),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeImportRoamingConfig(
    mut env: JNIEnv,
    _class: JClass,
    raw_json: JString,
) -> jstring {
    let raw = jstr_to_string(&mut env, raw_json);
    match bili_net::roaming::import_config_json(&raw) {
        Ok(cfg) => {
            let normalized = bili_net::roaming::export_config_json(&cfg).unwrap_or_default();
            runtime().block_on(client().set_roaming_config(cfg));
            ok_json(&mut env, &normalized)
        }
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeResolveEffectiveQn(
    mut env: JNIEnv,
    _class: JClass,
    is_wifi: jboolean,
    is_fullscreen: jboolean,
    is_live: jboolean,
    is_mini: jboolean,
) -> jstring {
    let qn = runtime().block_on(client().resolve_effective_qn(
        is_wifi != 0,
        is_fullscreen != 0,
        is_live != 0,
        is_mini != 0,
    ));
    ok_json(&mut env, &qn)
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetRoamingBangumiSections(
    mut env: JNIEnv,
    _class: JClass,
    area: JString,
    season_type: jint,
    page: jint,
) -> jstring {
    let area_str = jstr_to_string(&mut env, area);
    match runtime().block_on(client().get_roaming_bangumi_sections(&area_str, season_type, page)) {
        Ok(sections) => ok_json(&mut env, &sections),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeDownloadVideo(
    mut env: JNIEnv,
    _class: JClass,
    bvid: JString,
    cid: jlong,
    ep_id: jlong,
    dest_path: JString,
    qn: jint,
) -> jstring {
    let id = jstr_to_string(&mut env, bvid);
    let path = jstr_to_string(&mut env, dest_path);
    match runtime().block_on(client().download_video_to_file(&id, cid, ep_id, &path, qn)) {
        Ok(res) => ok_json(&mut env, &res),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetPgcPlayUrl(
    mut env: JNIEnv,
    _class: JClass,
    bvid: JString,
    cid: jlong,
    ep_id: jlong,
    season_id: jlong,
    qn: jint,
) -> jstring {
    let id = jstr_to_string(&mut env, bvid);
    match runtime()
        .block_on(client().get_pgc_play_url(&id, cid, ep_id, season_id, qn))
    {
        Ok(stream) => ok_json(&mut env, &stream),
        Err(e) => err_json(&mut env, e),
    }
}

fn parse_optional_json_param<T>(raw: &str, param_name: &str) -> Result<T, String>
where
    T: serde::de::DeserializeOwned + Default,
{
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Ok(T::default());
    }
    serde_json::from_str(trimmed).map_err(|e| format!("invalid {}: {}", param_name, e))
}

fn validate_cast_port(port: i32) -> Result<u16, String> {
    if !(1..=65535).contains(&port) {
        return Err(format!("invalid cast port: {} (expected 1..=65535)", port));
    }
    Ok(port as u16)
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetDanmaku(
    mut env: JNIEnv,
    _class: JClass,
    aid: jlong,
    cid: jlong,
    segment_index: jlong,
    filter_json: JString,
) -> jstring {
    let raw_filter = jstr_to_string(&mut env, filter_json);
    let cfg: DanmakuFilterConfig = match parse_optional_json_param(&raw_filter, "filter_json") {
        Ok(c) => c,
        Err(e) => return err_json(&mut env, e),
    };
    match runtime()
        .block_on(client().get_danmaku_segment(aid, cid, segment_index, &cfg))
    {
        Ok(list) => ok_json(&mut env, &list),
        Err(e) => err_json(&mut env, e),
    }
}


#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetDmMask(
    mut env: JNIEnv,
    _class: JClass,
    bvid: JString,
    cid: jlong,
) -> jstring {
    let bvid = jstr_to_string(&mut env, bvid);
    match runtime().block_on(client().get_dm_mask(&bvid, cid)) {
        Ok(info) => ok_json(&mut env, &info),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetDmMaskSegment(
    mut env: JNIEnv,
    _class: JClass,
    mask_url: JString,
    segment_index: jlong,
) -> jstring {
    let mask_url = jstr_to_string(&mut env, mask_url);
    match runtime()
        .block_on(client().get_dm_mask_segment(&mask_url, segment_index))
    {
        Ok(frames) => ok_json(&mut env, &frames),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetReplies(
    mut env: JNIEnv,
    _class: JClass,
    aid: jlong,
    next_offset: JString,
) -> jstring {
    let offset = jstr_to_string(&mut env, next_offset);
    match runtime()
        .block_on(client().get_replies(aid, &offset))
    {
        Ok(page) => ok_json(&mut env, &page),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetRepliesSorted(
    mut env: JNIEnv,
    _class: JClass,
    aid: jlong,
    next_offset: JString,
    mode: jint,
) -> jstring {
    let offset = jstr_to_string(&mut env, next_offset);
    match runtime()
        .block_on(client().get_replies_with_mode(aid, &offset, mode))
    {
        Ok(page) => ok_json(&mut env, &page),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetHistory(
    mut env: JNIEnv,
    _class: JClass,
    ps: jint,
) -> jstring {
    match runtime().block_on(client().get_history(ps)) {
        Ok(list) => ok_json(&mut env, &list),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetHistoryPaged(
    mut env: JNIEnv,
    _class: JClass,
    max: jlong,
    view_at: jlong,
    ps: jint,
) -> jstring {
    match runtime().block_on(client().get_history_paged(max, view_at, ps)) {
        Ok(page) => ok_json(&mut env, &page),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetWatchLater(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    match runtime().block_on(client().get_watch_later()) {
        Ok(list) => ok_json(&mut env, &list),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetFavFolders(
    mut env: JNIEnv,
    _class: JClass,
    mid: jlong,
) -> jstring {
    match runtime().block_on(client().get_fav_folders(mid)) {
        Ok(list) => ok_json(&mut env, &list),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetFavResources(
    mut env: JNIEnv,
    _class: JClass,
    media_id: jlong,
    pn: jint,
    ps: jint,
) -> jstring {
    match runtime()
        .block_on(client().get_fav_resources(media_id, pn, ps))
    {
        Ok(list) => ok_json(&mut env, &list),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetDynamicFeed(
    mut env: JNIEnv,
    _class: JClass,
    offset: JString,
    feed_type: JString,
) -> jstring {
    let off = jstr_to_string(&mut env, offset);
    let feed_type = jstr_to_string(&mut env, feed_type);
    match runtime()
        .block_on(client().get_dynamic_feed(&off, &feed_type))
    {
        Ok(page) => ok_json(&mut env, &page),
        Err(e) => err_json(&mut env, e),
    }
}

/// Parse one live WS event JSON in Rust; data=null for dropped
/// (paid/commerce/unknown) events.
#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeParseLiveDanmakuEvent(
    mut env: JNIEnv,
    _class: JClass,
    raw: JString,
) -> jstring {
    let text = jstr_to_string(&mut env, raw);
    let parsed = serde_json::from_str::<serde_json::Value>(&text)
        .ok()
        .and_then(|v| parse_live_danmaku_event(&v));
    ok_json(&mut env, &parsed)
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetLiveRooms(
    mut env: JNIEnv,
    _class: JClass,
    page: jint,
    page_size: jint,
) -> jstring {
    match runtime()
        .block_on(client().get_live_rooms(page, page_size))
    {
        Ok(list) => ok_json(&mut env, &list),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetLivePlayUrl(
    mut env: JNIEnv,
    _class: JClass,
    room_id: jlong,
    qn: jint,
) -> jstring {
    match runtime()
        .block_on(client().get_live_play_url(room_id, qn))
    {
        Ok(info) => ok_json(&mut env, &info),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetLiveRoomInfo(
    mut env: JNIEnv,
    _class: JClass,
    room_id: jlong,
) -> jstring {
    match runtime().block_on(client().get_live_room_info(room_id)) {
        Ok(info) => ok_json(&mut env, &info),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetLiveDanmuInfo(
    mut env: JNIEnv,
    _class: JClass,
    room_id: jlong,
) -> jstring {
    match runtime().block_on(client().get_live_danmu_info(room_id)) {
        Ok(info) => ok_json(&mut env, &info),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetLiveDanmakuHistory(
    mut env: JNIEnv,
    _class: JClass,
    room_id: jlong,
) -> jstring {
    match runtime()
        .block_on(client().get_live_danmaku_history(room_id))
    {
        Ok(list) => ok_json(&mut env, &list),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeSendLiveDanmaku(
    mut env: JNIEnv,
    _class: JClass,
    room_id: jlong,
    msg: JString,
) -> jstring {
    let text = jstr_to_string(&mut env, msg);
    match runtime()
        .block_on(client().send_live_danmaku(room_id, &text))
    {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeLikeVideo(
    mut env: JNIEnv,
    _class: JClass,
    bvid: JString,
    like: jboolean,
) -> jstring {
    let id = jstr_to_string(&mut env, bvid);
    match runtime()
        .block_on(client().like_video(&id, like != 0))
    {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeCoinVideo(
    mut env: JNIEnv,
    _class: JClass,
    bvid: JString,
    multiply: jint,
    select_like: jboolean,
) -> jstring {
    let id = jstr_to_string(&mut env, bvid);
    match runtime()
        .block_on(client().coin_video(&id, multiply, select_like != 0))
    {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeFavoriteVideo(
    mut env: JNIEnv,
    _class: JClass,
    aid: jlong,
    add_media_ids: JString,
    del_media_ids: JString,
) -> jstring {
    let add_ids = jstr_to_string(&mut env, add_media_ids);
    let del_ids = jstr_to_string(&mut env, del_media_ids);
    match runtime()
        .block_on(client().favorite_video(aid, &add_ids, &del_ids))
    {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeAddWatchLater(
    mut env: JNIEnv,
    _class: JClass,
    bvid: JString,
) -> jstring {
    let id = jstr_to_string(&mut env, bvid);
    match runtime().block_on(client().add_watch_later(&id)) {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeTripleVideo(
    mut env: JNIEnv,
    _class: JClass,
    bvid: JString,
) -> jstring {
    let id = jstr_to_string(&mut env, bvid);
    match runtime().block_on(client().triple_video(&id)) {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeShareVideo(
    mut env: JNIEnv,
    _class: JClass,
    bvid: JString,
) -> jstring {
    let id = jstr_to_string(&mut env, bvid);
    match runtime().block_on(client().share_video(&id)) {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeLikeReply(
    mut env: JNIEnv,
    _class: JClass,
    aid: jlong,
    rpid: jlong,
    like: jboolean,
) -> jstring {
    match runtime()
        .block_on(client().like_reply(aid, rpid, like != 0))
    {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeSendDanmaku(
    mut env: JNIEnv,
    _class: JClass,
    bvid: JString,
    cid: jlong,
    msg: JString,
    progress_ms: jlong,
    mode: jint,
    color: jint,
) -> jstring {
    let b = jstr_to_string(&mut env, bvid);
    let m = jstr_to_string(&mut env, msg);
    match runtime().block_on(
        client()
            .send_danmaku(&b, cid, &m, progress_ms, mode, color as u32),
    ) {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativePostReply(
    mut env: JNIEnv,
    _class: JClass,
    aid: jlong,
    message: JString,
    root: jlong,
    parent: jlong,
) -> jstring {
    let msg = jstr_to_string(&mut env, message);
    match runtime()
        .block_on(client().post_reply(aid, &msg, root, parent))
    {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetMessageSessions(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    match runtime().block_on(client().get_message_sessions()) {
        Ok(list) => ok_json(&mut env, &list),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetMessageSessionsPaged(
    mut env: JNIEnv,
    _class: JClass,
    end_ts: jlong,
    size: jint,
) -> jstring {
    match runtime().block_on(client().get_message_sessions_paged(end_ts, size)) {
        Ok(page) => ok_json(&mut env, &page),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetMessageFeed(
    mut env: JNIEnv,
    _class: JClass,
    kind: JString,
) -> jstring {
    let k = jstr_to_string(&mut env, kind);
    match runtime().block_on(client().get_message_feed(&k)) {
        Ok(list) => ok_json(&mut env, &list),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetMessageFeedPaged(
    mut env: JNIEnv,
    _class: JClass,
    kind: JString,
    cursor_id: jlong,
    cursor_time: jlong,
    page: jint,
    ps: jint,
) -> jstring {
    let k = jstr_to_string(&mut env, kind);
    match runtime().block_on(client().get_message_feed_paged(&k, cursor_id, cursor_time, page, ps)) {
        Ok(res) => ok_json(&mut env, &res),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetSessionMsgs(
    mut env: JNIEnv,
    _class: JClass,
    talker_id: jlong,
    session_type: jlong,
    end_seqno: jlong,
) -> jstring {
    match runtime().block_on(
        client()
            .get_session_msgs(talker_id, session_type, end_seqno),
    ) {
        Ok(list) => ok_json(&mut env, &list),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeSendPrivateMessage(
    mut env: JNIEnv,
    _class: JClass,
    receiver_id: jlong,
    receiver_type: jlong,
    text: JString,
) -> jstring {
    let msg = jstr_to_string(&mut env, text);
    match runtime().block_on(
        client()
            .send_private_message(receiver_id, receiver_type, &msg),
    ) {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetSponsorSegments(
    mut env: JNIEnv,
    _class: JClass,
    bvid: JString,
) -> jstring {
    let id = jstr_to_string(&mut env, bvid);
    match runtime()
        .block_on(client().get_sponsor_segments(&id))
    {
        Ok(segs) => ok_json(&mut env, &segs),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeQrGenerate(
    mut env: JNIEnv,
    _class: JClass,
    flavor: JString,
) -> jstring {
    let flavor = jstr_to_string(&mut env, flavor);
    match runtime().block_on(client().qr_generate(&flavor)) {
        Ok(info) => ok_json(&mut env, &info),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeQrPoll(
    mut env: JNIEnv,
    _class: JClass,
    qrcode_key: JString,
    flavor: JString,
) -> jstring {
    let key = jstr_to_string(&mut env, qrcode_key);
    let flavor = jstr_to_string(&mut env, flavor);
    match runtime().block_on(client().qr_poll(&key, &flavor)) {
        Ok(res) => ok_json(&mut env, &res),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeQrRenderMatrix(
    mut env: JNIEnv,
    _class: JClass,
    content: JString,
) -> jstring {
    let text = jstr_to_string(&mut env, content);
    match qrcode::QrCode::new(text.as_bytes()) {
        Ok(code) => {
            let width = code.width();
            let mut bits = String::with_capacity(width * width);
            for c in code.into_colors() {
                bits.push(if matches!(c, qrcode::Color::Dark) { '1' } else { '0' });
            }
            let payload = serde_json::json!({
                "size": width,
                "modules": bits
            });
            ok_json(&mut env, &payload)
        }
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeCastDiscover(
    mut env: JNIEnv,
    _class: JClass,
    timeout_ms: jint,
) -> jstring {
    match runtime()
        .block_on(discover_devices(timeout_ms.max(400) as u64))
    {
        Ok(devices) => ok_json(&mut env, &devices),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeCastSendCommand(
    mut env: JNIEnv,
    _class: JClass,
    host: JString,
    port: jint,
    cmd: JString,
    bvid: JString,
    cid: jlong,
    title: JString,
    pos_ms: jlong,
    qn: jint,
    danmaku: jboolean,
    speed: jfloat,
    volume: jint,
    pin: JString,
) -> jstring {
    let h = jstr_to_string(&mut env, host);
    let command = CastCommand {
        cmd: jstr_to_string(&mut env, cmd),
        bvid: jstr_to_string(&mut env, bvid),
        cid,
        title: jstr_to_string(&mut env, title),
        pos_ms,
        qn,
        danmaku: danmaku != 0,
        speed,
        volume,
        pin: jstr_to_string(&mut env, pin),
    };
    let valid_port = match validate_cast_port(port) {
        Ok(p) => p,
        Err(e) => return err_json(&mut env, e),
    };
    match runtime()
        .block_on(send_bilicast_command(&h, valid_port, &command))
    {
        Ok(resp) => ok_json(&mut env, &resp),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeCastGetStatus(
    mut env: JNIEnv,
    _class: JClass,
    host: JString,
    port: jint,
) -> jstring {
    let h = jstr_to_string(&mut env, host);
    let valid_port = match validate_cast_port(port) {
        Ok(p) => p,
        Err(e) => return err_json(&mut env, e),
    };
    match runtime()
        .block_on(fetch_bilicast_status(&h, valid_port))
    {
        Ok(st) => ok_json(&mut env, &st),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeCastSendDlna(
    mut env: JNIEnv,
    _class: JClass,
    control_url: JString,
    media_url: JString,
    title: JString,
) -> jstring {
    let c_url = jstr_to_string(&mut env, control_url);
    let m_url = jstr_to_string(&mut env, media_url);
    let t = jstr_to_string(&mut env, title);
    match runtime()
        .block_on(send_dlna_play(&c_url, &m_url, &t))
    {
        Ok(()) => ok_json(&mut env, &true),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeTvReceiverStart(
    mut env: JNIEnv,
    _class: JClass,
    device_name: JString,
    pin: JString,
    port: jint,
) -> jstring {
    let name = jstr_to_string(&mut env, device_name);
    let p = jstr_to_string(&mut env, pin);
    match runtime()
        .block_on(tv_receiver().start(name, p, port.max(0) as u16))
    {
        Ok(bound_port) => ok_json(&mut env, &bound_port),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeTvReceiverStop(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    runtime().block_on(tv_receiver().stop());
    ok_json(&mut env, &true)
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeTvReceiverPollCommand(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let cmd = runtime().block_on(tv_receiver().poll_command());
    ok_json(&mut env, &cmd)
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeTvReceiverWaitCommand(
    mut env: JNIEnv,
    _class: JClass,
    timeout_ms: jint,
) -> jstring {
    let cmd = runtime()
        .block_on(tv_receiver().wait_command(timeout_ms.max(0) as u64));
    ok_json(&mut env, &cmd)
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeTvReceiverUpdateStatus(
    mut env: JNIEnv,
    _class: JClass,
    playing: jboolean,
    bvid: JString,
    title: JString,
    pos_ms: jlong,
    duration_ms: jlong,
    danmaku_enabled: jboolean,
    qn: jint,
    speed: jfloat,
    volume: jint,
    live: jboolean,
) -> jstring {
    let st = TvPlaybackStatus {
        playing: playing != 0,
        bvid: jstr_to_string(&mut env, bvid),
        title: jstr_to_string(&mut env, title),
        pos_ms,
        duration_ms,
        danmaku_enabled: danmaku_enabled != 0,
        qn,
        speed,
        volume,
        live: live != 0,
    };
    runtime().block_on(tv_receiver().update_status(st));
    ok_json(&mut env, &true)
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeRefreshProfile(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    match runtime().block_on(client().refresh_profile()) {
        Ok(sess) => ok_json(&mut env, &sess),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeConfirmQrLogin(
    mut env: JNIEnv,
    _class: JClass,
    qr_input: JString,
) -> jstring {
    let q = jstr_to_string(&mut env, qr_input);
    match runtime().block_on(client().confirm_qr_login(&q)) {
        Ok(msg) => ok_json(&mut env, &msg),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeConfirmQrLoginEnv(
    mut env: JNIEnv,
    _class: JClass,
    qr_input: JString,
    public_env: jni::sys::jboolean,
) -> jstring {
    let q = jstr_to_string(&mut env, qr_input);
    match runtime().block_on(
        client().confirm_qr_login_env(&q, public_env != 0)) {
        Ok(msg) => ok_json(&mut env, &msg),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeSearchVideosOrdered(
    mut env: JNIEnv,
    _class: JClass,
    keyword: JString,
    page: jint,
    order: JString,
) -> jstring {
    let kw = jstr_to_string(&mut env, keyword);
    let ord = jstr_to_string(&mut env, order);
    match runtime()
        .block_on(client().search_videos_ordered(&kw, page, &ord))
    {
        Ok(cards) => ok_json(&mut env, &cards),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetHotSearch(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    match runtime().block_on(client().get_hot_search()) {
        Ok(list) => ok_json(&mut env, &list),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetSubReplies(
    mut env: JNIEnv,
    _class: JClass,
    aid: jlong,
    root: jlong,
    pn: jint,
    ps: jint,
) -> jstring {
    match runtime()
        .block_on(client().get_sub_replies(aid, root, pn, ps))
    {
        Ok(page) => ok_json(&mut env, &page),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetUserCard(
    mut env: JNIEnv,
    _class: JClass,
    mid: jlong,
) -> jstring {
    match runtime().block_on(client().get_user_card(mid)) {
        Ok(card) => ok_json(&mut env, &card),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetUserVideos(
    mut env: JNIEnv,
    _class: JClass,
    mid: jlong,
    pn: jint,
    ps: jint,
) -> jstring {
    match runtime()
        .block_on(client().get_user_videos(mid, pn, ps))
    {
        Ok(vids) => ok_json(&mut env, &vids),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetRelation(
    mut env: JNIEnv,
    _class: JClass,
    fid: jlong,
) -> jstring {
    match runtime().block_on(client().get_relation(fid)) {
        Ok(info) => ok_json(&mut env, &info),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeModifyRelation(
    mut env: JNIEnv,
    _class: JClass,
    fid: jlong,
    act: jint,
) -> jstring {
    match runtime()
        .block_on(client().modify_relation(fid, act))
    {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetRelations(
    mut env: JNIEnv,
    _class: JClass,
    mid: jlong,
    kind: JString,
    pn: jint,
    ps: jint,
) -> jstring {
    let k = jstr_to_string(&mut env, kind);
    match runtime()
        .block_on(client().get_relations(mid, &k, pn, ps))
    {
        Ok(list) => ok_json(&mut env, &list),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetUnreadCount(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    match runtime().block_on(client().get_unread_count()) {
        Ok(cnt) => ok_json(&mut env, &cnt),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeDeleteHistory(
    mut env: JNIEnv,
    _class: JClass,
    aid: jlong,
) -> jstring {
    match runtime().block_on(client().delete_history(aid)) {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeRemoveWatchLater(
    mut env: JNIEnv,
    _class: JClass,
    aid: jlong,
) -> jstring {
    match runtime()
        .block_on(client().remove_watch_later(aid))
    {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeReportHeartbeat(
    mut env: JNIEnv,
    _class: JClass,
    aid: jlong,
    cid: jlong,
    played_time_sec: jlong,
) -> jstring {
    match runtime()
        .block_on(client().report_heartbeat(aid, cid, played_time_sec))
    {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetDynamicDetail(
    mut env: JNIEnv,
    _class: JClass,
    id_str: JString,
) -> jstring {
    let id = jstr_to_string(&mut env, id_str);
    match runtime().block_on(client().get_dynamic_detail(&id)) {
        Ok(item) => ok_json(&mut env, &item),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetArticleDetail(
    mut env: JNIEnv,
    _class: JClass,
    id: jlong,
) -> jstring {
    match runtime().block_on(client().get_article_detail(id)) {
        Ok(item) => ok_json(&mut env, &item),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetRepliesTyped(
    mut env: JNIEnv,
    _class: JClass,
    oid: jlong,
    reply_type: jint,
    next_offset: JString,
    mode: jint,
) -> jstring {
    let offset = jstr_to_string(&mut env, next_offset);
    match runtime()
        .block_on(client().get_replies_typed(oid, reply_type, &offset, mode))
    {
        Ok(page) => ok_json(&mut env, &page),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetSubRepliesTyped(
    mut env: JNIEnv,
    _class: JClass,
    oid: jlong,
    reply_type: jint,
    root: jlong,
    pn: jint,
    ps: jint,
) -> jstring {
    match runtime()
        .block_on(client().get_sub_replies_typed(oid, reply_type, root, pn, ps))
    {
        Ok(page) => ok_json(&mut env, &page),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativePostReplyTyped(
    mut env: JNIEnv,
    _class: JClass,
    oid: jlong,
    reply_type: jint,
    message: JString,
    root: jlong,
    parent: jlong,
    pictures_json: JString,
) -> jstring {
    let msg = jstr_to_string(&mut env, message);
    let pics_raw = jstr_to_string(&mut env, pictures_json);
    let pictures: Vec<bili_net::ReplyPicture> =
        match parse_optional_json_param(&pics_raw, "pictures_json") {
            Ok(p) => p,
            Err(e) => return err_json(&mut env, e),
        };
    match runtime().block_on(client().post_reply_typed(
        oid,
        reply_type,
        &msg,
        root,
        parent,
        &pictures,
    )) {
        Ok(ok) => ok_json(&mut env, &ok),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeUploadReplyImage(
    mut env: JNIEnv,
    _class: JClass,
    bytes: jni::objects::JByteArray,
    filename: JString,
    mime: JString,
) -> jstring {
    let data = match env.convert_byte_array(&bytes) {
        Ok(d) => d,
        Err(e) => return err_json(&mut env, e),
    };
    let name = jstr_to_string(&mut env, filename);
    let mime = jstr_to_string(&mut env, mime);
    match runtime()
        .block_on(client().upload_reply_image(data, &name, &mime))
    {
        Ok(pic) => ok_json(&mut env, &pic),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativePublishDynamic(
    mut env: JNIEnv,
    _class: JClass,
    title: JString,
    text: JString,
    pics_json: JString,
    close_comment: jboolean,
    only_fans: jboolean,
    timer_pub_time: i64,
    vote_id: i64,
    vote_title: JString,
    at_json: JString,
) -> jstring {
    let title = jstr_to_string(&mut env, title);
    let text = jstr_to_string(&mut env, text);
    let pics_json = jstr_to_string(&mut env, pics_json);
    let vote_title = jstr_to_string(&mut env, vote_title);
    let at_json = jstr_to_string(&mut env, at_json);
    match runtime().block_on(client().publish_dynamic(
        &title,
        &text,
        &pics_json,
        close_comment != 0,
        only_fans != 0,
        timer_pub_time,
        vote_id,
        &vote_title,
        &at_json,
    )) {
        Ok(dyn_id) => ok_json(&mut env, &dyn_id),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeCreateVote(
    mut env: JNIEnv,
    _class: JClass,
    title: JString,
    options_json: JString,
) -> jstring {
    let title = jstr_to_string(&mut env, title);
    let options_json = jstr_to_string(&mut env, options_json);
    let options: Vec<String> = match parse_optional_json_param(&options_json, "options_json") {
        Ok(o) => o,
        Err(e) => return err_json(&mut env, e),
    };
    match runtime()
        .block_on(client().create_vote(&title, &options))
    {
        Ok(vote_id) => ok_json(&mut env, &vote_id),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeGetSubtitleList(
    mut env: JNIEnv,
    _class: JClass,
    bvid: JString,
    cid: jlong,
) -> jstring {
    let id = jstr_to_string(&mut env, bvid);
    match runtime().block_on(client().get_subtitle_list(&id, cid)) {
        Ok(resp) => ok_json(&mut env, &resp),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeFetchSubtitleCues(
    mut env: JNIEnv,
    _class: JClass,
    subtitle_url: JString,
    convert_to_simplified: jboolean,
) -> jstring {
    let url = jstr_to_string(&mut env, subtitle_url);
    match runtime().block_on(client().fetch_subtitle_cues(&url, convert_to_simplified != 0)) {
        Ok(cues) => ok_json(&mut env, &cues),
        Err(e) => err_json(&mut env, e),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_bili_rust_bridge_BiliNative_nativeParseSubtitleContent(
    mut env: JNIEnv,
    _class: JClass,
    raw_content: JString,
    convert_to_simplified: jboolean,
) -> jstring {
    let raw = jstr_to_string(&mut env, raw_content);
    match client().parse_local_subtitle(&raw, convert_to_simplified != 0) {
        Ok(cues) => ok_json(&mut env, &cues),
        Err(e) => err_json(&mut env, e),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parse_optional_json_param_validates_jni_inputs() {
        let _: DanmakuFilterConfig =
            parse_optional_json_param("", "filter_json").expect("empty filter ok");
        let _: DanmakuFilterConfig =
            parse_optional_json_param("  {} ", "filter_json").expect("object filter ok");
        let err = parse_optional_json_param::<DanmakuFilterConfig>("{bad", "filter_json")
            .expect_err("malformed json should fail for filter object");
        assert!(err.contains("filter_json"), "err was: {}", err);

        let pics: Vec<bili_net::ReplyPicture> =
            parse_optional_json_param(" ", "pictures_json").expect("empty pics ok");
        assert!(pics.is_empty());
        let err_pics =
            parse_optional_json_param::<Vec<bili_net::ReplyPicture>>("{bad", "pictures_json")
                .expect_err("malformed pics should fail");
        assert!(err_pics.contains("pictures_json"), "err was: {}", err_pics);

        let opts: Vec<String> =
            parse_optional_json_param(r#"["a","b"]"#, "options_json").expect("valid opts ok");
        assert_eq!(opts, vec!["a", "b"]);
        let err_opts = parse_optional_json_param::<Vec<String>>("123", "options_json")
            .expect_err("non-array opts should fail");
        assert!(err_opts.contains("options_json"), "err was: {}", err_opts);
    }

    #[test]
    fn validate_cast_port_checks_bounds() {
        assert_eq!(validate_cast_port(1), Ok(1));
        assert_eq!(validate_cast_port(19089), Ok(19089));
        assert_eq!(validate_cast_port(65535), Ok(65535));
        assert!(validate_cast_port(0).is_err());
        assert!(validate_cast_port(-1).is_err());
        assert!(validate_cast_port(65536).is_err());
        assert!(validate_cast_port(70000).is_err());
    }
}

use crate::{DashMediaTrack, LiveStreamInfo, PlayStreamInfo};
use bili_danmaku::DanmakuFilterConfig;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::HashSet;
use std::time::Duration;

pub const DEFAULT_ROAMING_CN_SERVER: &str = "bili.nepnep.moe";
pub const DEFAULT_ROAMING_HK_SERVER: &str = "bili.lli.cx, repost.98e.org, bili.nepnep.moe";
pub const DEFAULT_ROAMING_TW_SERVER: &str = "bili.nepnep.moe";
pub const DEFAULT_ROAMING_TH_SERVER: &str = "bili.nepnep.moe";
pub const DEFAULT_SPONSOR_BLOCK_API: &str = "https://bsb.prts.cc/api/skipSegments";
pub const ROAMING_REQUEST_TIMEOUT: Duration = Duration::from_secs(4);
pub const UPOS_TEST_TIMEOUT: Duration = Duration::from_secs(3);

const DEFAULT_AREA_ORDER: [&str; 4] = ["hk", "tw", "th", "cn"];
const FORBIDDEN_IMPORT_KEYS: [&str; 6] = [
    "access_key",
    "app_access_token",
    "sessdata",
    "cookie",
    "bili_jct",
    "ai_api_key",
];

fn default_true() -> bool {
    true
}

fn default_cn() -> String {
    DEFAULT_ROAMING_CN_SERVER.to_string()
}

fn default_hk() -> String {
    DEFAULT_ROAMING_HK_SERVER.to_string()
}

fn default_tw() -> String {
    DEFAULT_ROAMING_TW_SERVER.to_string()
}

fn default_th() -> String {
    DEFAULT_ROAMING_TH_SERVER.to_string()
}

fn default_area_order() -> Vec<String> {
    DEFAULT_AREA_ORDER.iter().map(|s| s.to_string()).collect()
}

fn default_download_thread() -> u8 {
    2
}

fn default_wifi_qn() -> i32 {
    80
}

fn default_cell_qn() -> i32 {
    64
}

fn default_live_wifi_qn() -> i32 {
    10000
}

fn default_live_cell_qn() -> i32 {
    400
}

fn default_speed() -> f32 {
    1.0
}

fn default_long_press_speed() -> f32 {
    2.0
}

fn default_sponsor_server() -> String {
    DEFAULT_SPONSOR_BLOCK_API.to_string()
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(default)]
pub struct RoamingConfig {
    // --- Network & Region ---
    #[serde(default = "default_true")]
    pub enabled: bool,
    #[serde(default = "default_true")]
    pub prefer_tv_playurl: bool,
    #[serde(default = "default_cn")]
    pub cn_server: String,
    #[serde(default = "default_hk")]
    pub hk_server: String,
    #[serde(default = "default_tw")]
    pub tw_server: String,
    #[serde(default = "default_th")]
    pub th_server: String,
    #[serde(default = "default_area_order")]
    pub area_order: Vec<String>,
    pub custom_link: String,

    // --- Search & Content Unlock ---
    pub search_area_bangumi: bool,
    pub search_area_movie: bool,
    pub add_bangumi: bool,
    pub add_movie: bool,
    pub add_korea: bool,
    pub add_thai_animation: bool,
    pub add_thai_movie: bool,
    pub purify_search: bool,

    // --- Download ---
    pub allow_download: bool,
    pub fix_download: bool,
    #[serde(default = "default_download_thread")]
    pub custom_download_thread: u8,

    // --- UPOS & PCDN ---
    pub upos_host: String,
    pub force_upos: bool,
    pub block_pcdn: bool,
    pub block_pcdn_live: bool,

    // --- Quality & Audio ---
    #[serde(default = "default_wifi_qn")]
    pub full_screen_quality_wifi: i32,
    #[serde(default = "default_cell_qn")]
    pub full_screen_quality_cell: i32,
    #[serde(default = "default_wifi_qn")]
    pub half_screen_quality_wifi: i32,
    #[serde(default = "default_cell_qn")]
    pub half_screen_quality_cell: i32,
    #[serde(default = "default_live_wifi_qn")]
    pub live_quality_wifi: i32,
    #[serde(default = "default_live_cell_qn")]
    pub live_quality_cell: i32,
    pub mini_follow_full: bool,
    pub disable_try_watch_vip_quality: bool,
    pub trial_vip_quality: bool,
    pub prefer_lossless: bool,
    pub clear_audio: bool,
    pub remember_lossless_setting: bool,

    // --- Subtitles ---
    pub custom_subtitle: bool,
    pub auto_select_ai_subtitle: bool,
    pub auto_generate_subtitle: bool,
    pub mini_subtitle: bool,
    pub subtitle_import_save: bool,

    // --- Danmaku ---
    pub danmaku_filter_level: i32,
    pub danmaku_block_keywords: Vec<String>,
    pub disable_vip_dm_colorful: bool,

    // --- Playback ---
    #[serde(default = "default_speed")]
    pub default_speed: f32,
    #[serde(default = "default_long_press_speed")]
    pub long_press_speed: f32,
    #[serde(default = "default_true")]
    pub remember_playback_speed: bool,
    pub disable_auto_next_play: bool,
    pub forbid_player_long_click_accelerate: bool,
    pub scale_to_switch_ratio: bool,
    pub release_audio_focus: bool,
    #[serde(default = "default_true")]
    pub allow_mini_play: bool,
    pub replace_story_video: bool,
    pub auto_like: bool,
    pub enable_av: bool,

    // --- Content / Comment Filter & Extras ---
    pub filter_home_keywords: Vec<String>,
    pub block_popular_live: bool,
    pub filter_comment_keywords: Vec<String>,
    pub block_comment_only_at: bool,
    pub block_comment_goods: bool,
    pub uid_copy_no_prefix: bool,
    pub force_browser: bool,

    // --- SponsorBlock ---
    #[serde(default = "default_true")]
    pub sponsor_block: bool,
    #[serde(default = "default_sponsor_server")]
    pub sponsor_server: String,
}

impl Default for RoamingConfig {
    fn default() -> Self {
        Self {
            enabled: true,
            prefer_tv_playurl: true,
            cn_server: default_cn(),
            hk_server: default_hk(),
            tw_server: default_tw(),
            th_server: default_th(),
            area_order: default_area_order(),
            custom_link: String::new(),

            search_area_bangumi: false,
            search_area_movie: false,
            add_bangumi: false,
            add_movie: false,
            add_korea: false,
            add_thai_animation: false,
            add_thai_movie: false,
            purify_search: false,

            allow_download: false,
            fix_download: false,
            custom_download_thread: default_download_thread(),

            upos_host: String::new(),
            force_upos: false,
            block_pcdn: false,
            block_pcdn_live: false,

            full_screen_quality_wifi: default_wifi_qn(),
            full_screen_quality_cell: default_cell_qn(),
            half_screen_quality_wifi: default_wifi_qn(),
            half_screen_quality_cell: default_cell_qn(),
            live_quality_wifi: default_live_wifi_qn(),
            live_quality_cell: default_live_cell_qn(),
            mini_follow_full: false,
            disable_try_watch_vip_quality: false,
            trial_vip_quality: false,
            prefer_lossless: false,
            clear_audio: false,
            remember_lossless_setting: false,

            custom_subtitle: false,
            auto_select_ai_subtitle: false,
            auto_generate_subtitle: false,
            mini_subtitle: false,
            subtitle_import_save: false,

            danmaku_filter_level: 0,
            danmaku_block_keywords: Vec::new(),
            disable_vip_dm_colorful: false,

            default_speed: default_speed(),
            long_press_speed: default_long_press_speed(),
            remember_playback_speed: true,
            disable_auto_next_play: false,
            forbid_player_long_click_accelerate: false,
            scale_to_switch_ratio: false,
            release_audio_focus: false,
            allow_mini_play: true,
            replace_story_video: false,
            auto_like: false,
            enable_av: false,

            filter_home_keywords: Vec::new(),
            block_popular_live: false,
            filter_comment_keywords: Vec::new(),
            block_comment_only_at: false,
            block_comment_goods: false,
            uid_copy_no_prefix: false,
            force_browser: false,

            sponsor_block: true,
            sponsor_server: default_sponsor_server(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct UposPreset {
    pub id: &'static str,
    pub label: &'static str,
    pub host: &'static str,
    pub overseas: bool,
}

pub const UPOS_PRESETS: [UposPreset; 20] = [
    UposPreset { id: "ali", label: "ali（阿里）", host: "upos-sz-mirrorali.bilivideo.com", overseas: false },
    UposPreset { id: "alib", label: "alib（阿里）", host: "upos-sz-mirroralib.bilivideo.com", overseas: false },
    UposPreset { id: "alio1", label: "alio1（阿里）", host: "upos-sz-mirroralio1.bilivideo.com", overseas: false },
    UposPreset { id: "bos", label: "bos（百度）", host: "upos-sz-mirrorbos.bilivideo.com", overseas: false },
    UposPreset { id: "cos", label: "cos（腾讯）", host: "upos-sz-mirrorcos.bilivideo.com", overseas: false },
    UposPreset { id: "cosb", label: "cosb（腾讯）", host: "upos-sz-mirrorcosb.bilivideo.com", overseas: false },
    UposPreset { id: "coso1", label: "coso1（腾讯）", host: "upos-sz-mirrorcoso1.bilivideo.com", overseas: false },
    UposPreset { id: "hw", label: "hw（华为）", host: "upos-sz-mirrorhw.bilivideo.com", overseas: false },
    UposPreset { id: "hwb", label: "hwb（华为）", host: "upos-sz-mirrorhwb.bilivideo.com", overseas: false },
    UposPreset { id: "hwo1", label: "hwo1（华为）", host: "upos-sz-mirrorhwo1.bilivideo.com", overseas: false },
    UposPreset { id: "08c", label: "08c（华为）", host: "upos-sz-mirror08c.bilivideo.com", overseas: false },
    UposPreset { id: "08h", label: "08h（华为）", host: "upos-sz-mirror08h.bilivideo.com", overseas: false },
    UposPreset { id: "08ct", label: "08ct（华为）", host: "upos-sz-mirror08ct.bilivideo.com", overseas: false },
    UposPreset { id: "tf_hw", label: "tf_hw（华为）", host: "upos-tf-all-hw.bilivideo.com", overseas: false },
    UposPreset { id: "tf_tx", label: "tf_tx（腾讯）", host: "upos-tf-all-tx.bilivideo.com", overseas: false },
    UposPreset { id: "akamai", label: "akamai（Akamai海外）", host: "upos-hz-mirrorakam.akamaized.net", overseas: true },
    UposPreset { id: "aliov", label: "aliov（阿里海外）", host: "upos-sz-mirroraliov.bilivideo.com", overseas: true },
    UposPreset { id: "cosov", label: "cosov（腾讯海外）", host: "upos-sz-mirrorcosov.bilivideo.com", overseas: true },
    UposPreset { id: "hwov", label: "hwov（华为海外）", host: "upos-sz-mirrorhwov.bilivideo.com", overseas: true },
    UposPreset { id: "hk_bcache", label: "hk_bcache（Bilibili海外）", host: "cn-hk-eq-bcache-01.bilivideo.com", overseas: true },
];

pub fn upos_presets() -> &'static [UposPreset] {
    &UPOS_PRESETS
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ServerTestResult {
    pub area: String,
    pub server: String,
    pub ok: bool,
    pub status_code: u16,
    pub latency_ms: u64,
    pub error: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct UposTestResult {
    pub id: String,
    pub label: String,
    pub host: String,
    pub ok: bool,
    pub status_code: u16,
    pub latency_ms: u64,
    pub error: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DownloadResult {
    pub path: String,
    pub bytes: u64,
    pub threads_used: usize,
    pub quality: i32,
}

impl RoamingConfig {
    /// Normalize & clamp all numeric and string fields in-place.
    pub fn sanitize(&mut self) {
        self.cn_server = self.cn_server.trim().to_string();
        self.hk_server = self.hk_server.trim().to_string();
        self.tw_server = self.tw_server.trim().to_string();
        self.th_server = self.th_server.trim().to_string();
        self.upos_host = self.upos_host.trim().to_string();
        if self.upos_host == "$1" {
            self.upos_host.clear();
        }
        self.custom_link = self.custom_link.trim().to_string();
        self.custom_download_thread = clamp_download_threads(self.custom_download_thread) as u8;
        self.danmaku_filter_level = self.danmaku_filter_level.clamp(0, 10);
        self.default_speed = if self.default_speed.is_finite() {
            self.default_speed.clamp(0.25, 4.0)
        } else {
            1.0
        };
        self.long_press_speed = if self.long_press_speed.is_finite() {
            self.long_press_speed.clamp(1.25, 4.0)
        } else {
            2.0
        };
        self.full_screen_quality_wifi = clamp_vod_qn(self.full_screen_quality_wifi);
        self.full_screen_quality_cell = clamp_vod_qn(self.full_screen_quality_cell);
        self.half_screen_quality_wifi = clamp_vod_qn(self.half_screen_quality_wifi);
        self.half_screen_quality_cell = clamp_vod_qn(self.half_screen_quality_cell);
        self.live_quality_wifi = clamp_live_qn(self.live_quality_wifi);
        self.live_quality_cell = clamp_live_qn(self.live_quality_cell);
        self.danmaku_block_keywords = clean_keyword_list(&self.danmaku_block_keywords);
        self.filter_home_keywords = clean_keyword_list(&self.filter_home_keywords);
        self.filter_comment_keywords = clean_keyword_list(&self.filter_comment_keywords);
        self.area_order = self
            .normalized_area_keys()
            .into_iter()
            .map(|s| s.to_string())
            .collect();
        if self.trial_vip_quality {
            self.disable_try_watch_vip_quality = false;
        }
        let sp = self.sponsor_server.trim();
        if sp.is_empty() {
            self.sponsor_server = default_sponsor_server();
        } else {
            self.sponsor_server = sp.trim_end_matches('/').to_string();
        }
    }

    pub fn normalized_area_keys(&self) -> Vec<&'static str> {
        let mut out = Vec::with_capacity(4);
        for item in &self.area_order {
            let key = item.trim().to_ascii_lowercase();
            let canonical = match key.as_str() {
                "hk" => "hk",
                "tw" => "tw",
                "th" => "th",
                "cn" => "cn",
                _ => continue,
            };
            if !out.contains(&canonical) {
                out.push(canonical);
            }
        }
        for def in DEFAULT_AREA_ORDER {
            if !out.contains(&def) {
                out.push(def);
            }
        }
        out
    }

    /// Returns `(area_code, comma_separated_servers)` in priority order.
    pub fn normalized_area_order(&self) -> Vec<(&'static str, &str)> {
        self.normalized_area_keys()
            .into_iter()
            .map(|code| {
                let servers = match code {
                    "hk" => self.hk_server.as_str(),
                    "tw" => self.tw_server.as_str(),
                    "th" => self.th_server.as_str(),
                    _ => self.cn_server.as_str(),
                };
                (code, servers)
            })
            .collect()
    }

    pub fn set_preferred_area(&mut self, area: &str) {
        let lower = area.trim().to_ascii_lowercase();
        let canonical = match lower.as_str() {
            "hk" | "tw" | "th" | "cn" => lower,
            _ => return,
        };
        let mut next = vec![canonical.clone()];
        for a in self.normalized_area_keys() {
            if a != canonical {
                next.push(a.to_string());
            }
        }
        self.area_order = next;
    }

    pub fn reset_servers_to_default(&mut self) {
        self.cn_server = default_cn();
        self.hk_server = default_hk();
        self.tw_server = default_tw();
        self.th_server = default_th();
        self.area_order = default_area_order();
    }

    pub fn servers_for_area(&self, area: &str) -> &str {
        match area.trim().to_ascii_lowercase().as_str() {
            "hk" => &self.hk_server,
            "tw" => &self.tw_server,
            "th" => &self.th_server,
            _ => &self.cn_server,
        }
    }
}

fn clean_keyword_list(list: &[String]) -> Vec<String> {
    let mut out = Vec::new();
    let mut seen = HashSet::new();
    for raw in list {
        let t = raw.trim();
        if t.is_empty() {
            continue;
        }
        let key = t.to_ascii_lowercase();
        if seen.insert(key) {
            out.push(t.to_string());
        }
    }
    out
}

pub fn clamp_download_threads(n: u8) -> usize {
    (n as usize).clamp(1, 8)
}

fn clamp_vod_qn(qn: i32) -> i32 {
    if qn <= 0 {
        return 80;
    }
    match qn {
        16 | 32 | 64 | 80 | 112 | 116 | 120 | 125 | 126 | 127 => qn,
        _ => qn.clamp(16, 127),
    }
}

fn clamp_live_qn(qn: i32) -> i32 {
    if qn <= 0 {
        return 10000;
    }
    match qn {
        150 | 250 | 400 | 10000 => qn,
        _ => qn.clamp(150, 10000),
    }
}

/// Parse a comma-separated list of roaming server hosts/URLs.
/// Supports ASCII `,` and Chinese `，`, trims whitespace and trailing slashes,
/// drops empty items, and deduplicates case-insensitively while preserving order.
pub fn parse_roaming_server_list(raw: &str) -> Vec<String> {
    let mut out = Vec::new();
    let mut seen = HashSet::new();
    for part in raw.split(|c| c == ',' || c == '，') {
        let cleaned = part.trim().trim_end_matches('/');
        if cleaned.is_empty() {
            continue;
        }
        let key = cleaned.to_ascii_lowercase();
        if seen.insert(key) {
            out.push(cleaned.to_string());
        }
    }
    out
}

pub fn roaming_base_url(srv: &str) -> String {
    let base = srv.trim().trim_end_matches('/');
    if base.starts_with("http://") || base.starts_with("https://") {
        base.to_string()
    } else {
        format!("https://{}", base)
    }
}

pub fn validate_custom_link(raw: &str) -> Result<String, String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Ok(String::new());
    }
    if trimmed.chars().any(|c| c.is_control()) {
        return Err("custom_link contains control characters".to_string());
    }
    if !trimmed.starts_with("bilibili://") {
        return Err("custom_link must start with bilibili://".to_string());
    }
    Ok(trimmed.to_string())
}

fn validate_host_or_url_no_ctrl(s: &str, field: &str) -> Result<(), String> {
    if s.chars().any(|c| c.is_control()) {
        return Err(format!("{} contains control characters", field));
    }
    Ok(())
}

fn validate_server_list(raw: &str, field: &str) -> Result<(), String> {
    validate_host_or_url_no_ctrl(raw, field)?;
    for srv in parse_roaming_server_list(raw) {
        if srv.chars().any(|c| c.is_whitespace()) {
            return Err(format!("{} entry '{}' contains whitespace", field, srv));
        }
        let normalized = roaming_base_url(&srv);
        if !(normalized.starts_with("http://") || normalized.starts_with("https://")) {
            return Err(format!("{} entry '{}' has invalid scheme", field, srv));
        }
    }
    Ok(())
}

pub fn is_ip_literal_url(url: &str) -> bool {
    let rest = if let Some(r) = url.strip_prefix("https://") {
        r
    } else if let Some(r) = url.strip_prefix("http://") {
        r
    } else {
        return false;
    };
    let host_port = rest.split('/').next().unwrap_or(rest);
    let host = host_port.split(':').next().unwrap_or(host_port);
    let parts: Vec<&str> = host.split('.').collect();
    if parts.len() != 4 {
        return false;
    }
    parts.iter().all(|p| p.parse::<u8>().is_ok())
}

pub fn is_pcdn_url(url: &str) -> bool {
    let lower = url.to_ascii_lowercase();
    lower.contains("szbdyd.com")
        || lower.contains(".mcdn.bilivideo")
        || lower.contains("pcdn")
        || is_ip_literal_url(&lower)
}

pub fn is_live_pcdn_url(url: &str) -> bool {
    let lower = url.to_ascii_lowercase();
    if is_gotcha_live_url(&lower) {
        return false;
    }
    lower.contains(".mcdn.bilivideo")
        || lower.contains("szbdyd.com")
        || lower.contains("pcdn")
        || is_ip_literal_url(&lower)
}

pub fn is_gotcha_live_url(url: &str) -> bool {
    let lower = url.to_ascii_lowercase();
    lower.contains("-gotcha") && lower.contains(".bilivideo.")
}

pub fn is_oversea_upos(url: &str) -> bool {
    let lower = url.to_ascii_lowercase();
    lower.contains("akamai")
        || lower.contains("aliov")
        || lower.contains("hwov")
        || lower.contains("cosov")
        || lower.contains("hk-eq-bcache")
        || lower.contains("bstar1")
}

/// Replace the host/authority of an `http(s)://` URL while preserving scheme, path, and query.
/// Normalizes `bw=<digits>` to `bw=1280000` when rewritten, matching BiliRoaming behavior.
pub fn rewrite_url_host(url: &str, new_host: &str) -> String {
    let clean_host = new_host
        .trim()
        .trim_start_matches("https://")
        .trim_start_matches("http://")
        .trim_end_matches('/');
    if clean_host.is_empty() {
        return url.to_string();
    }
    let (scheme, rest) = if let Some(r) = url.strip_prefix("https://") {
        ("https://", r)
    } else if let Some(r) = url.strip_prefix("http://") {
        ("http://", r)
    } else {
        return url.to_string();
    };
    let tail_start = rest.find(|c| c == '/' || c == '?' || c == '#');
    let tail = match tail_start {
        Some(idx) => &rest[idx..],
        None => "",
    };
    let rewritten = format!("{}{}{}", scheme, clean_host, tail);
    replace_bw_param(&rewritten)
}

fn replace_bw_param(url: &str) -> String {
    let Some(q_idx) = url.find('?') else {
        return url.to_string();
    };
    let (prefix, query_with_mark) = url.split_at(q_idx);
    let query = &query_with_mark[1..];
    let mut changed = false;
    let parts: Vec<String> = query
        .split('&')
        .map(|kv| {
            if kv.starts_with("bw=") {
                changed = true;
                "bw=1280000".to_string()
            } else {
                kv.to_string()
            }
        })
        .collect();
    if changed {
        format!("{}?{}", prefix, parts.join("&"))
    } else {
        url.to_string()
    }
}

fn should_rewrite_vod_url(url: &str, cfg: &RoamingConfig, is_pgc: bool) -> bool {
    if cfg.upos_host.is_empty() || cfg.upos_host == "$1" {
        return false;
    }
    let lower = url.to_ascii_lowercase();
    if !lower.starts_with("http://") && !lower.starts_with("https://") {
        return false;
    }
    // IP:port and .mcdn.bilivideo PCDN nodes use incompatible path/token signing;
    // swapping their host would break playback.
    if lower.contains(".mcdn.bilivideo") || is_ip_literal_url(&lower) {
        return false;
    }
    cfg.force_upos
        || is_pgc
        || is_oversea_upos(&lower)
        || (cfg.block_pcdn && lower.contains("szbdyd.com"))
}

fn rewrite_track_urls(track: &mut DashMediaTrack, cfg: &RoamingConfig, is_pgc: bool) {
    if cfg.block_pcdn {
        let mut all = Vec::with_capacity(1 + track.backup_urls.len());
        if !track.base_url.is_empty() {
            all.push(track.base_url.clone());
        }
        for b in &track.backup_urls {
            if !b.is_empty() {
                all.push(b.clone());
            }
        }
        let non_pcdn: Vec<String> = all
            .iter()
            .filter(|u| !is_pcdn_url(u))
            .cloned()
            .collect();
        if !non_pcdn.is_empty() {
            track.base_url = non_pcdn[0].clone();
            track.backup_urls = non_pcdn[1..].to_vec();
        }
    }

    if !cfg.upos_host.is_empty() && cfg.upos_host != "$1" {
        if should_rewrite_vod_url(&track.base_url, cfg, is_pgc) {
            track.base_url = rewrite_url_host(&track.base_url, &cfg.upos_host);
        }
        for b in &mut track.backup_urls {
            if should_rewrite_vod_url(b, cfg, is_pgc) {
                *b = rewrite_url_host(b, &cfg.upos_host);
            }
        }
    }
}

fn audio_priority(track: &DashMediaTrack, prefer_lossless: bool) -> (i32, i64) {
    let lower_codec = track.codecs.to_ascii_lowercase();
    let is_flac = track.id == 30251 || lower_codec.contains("flac");
    let is_dolby = track.id == 30250 || lower_codec.contains("ec-3");
    let tier = if prefer_lossless {
        if is_flac {
            3
        } else if is_dolby {
            2
        } else {
            1
        }
    } else if is_dolby {
        3
    } else if is_flac {
        2
    } else {
        1
    };
    (tier, track.bandwidth)
}

/// Apply PCDN filtering, UPOS host rewrite, unavailable audio cleanup, and lossless ordering.
pub fn apply_vod_stream_policy(info: &mut PlayStreamInfo, cfg: &RoamingConfig, is_pgc: bool) {
    if !cfg.enabled {
        return;
    }

    for v in &mut info.dash_videos {
        rewrite_track_urls(v, cfg, is_pgc);
    }

    if cfg.clear_audio {
        info.dash_audios.retain(|a| !a.base_url.trim().is_empty());
    }

    for a in &mut info.dash_audios {
        rewrite_track_urls(a, cfg, is_pgc);
    }

    if cfg.prefer_lossless && info.dash_audios.len() > 1 {
        info.dash_audios
            .sort_by(|a, b| audio_priority(b, true).cmp(&audio_priority(a, true)));
    }

    if !info.durl_fallback.is_empty() && should_rewrite_vod_url(&info.durl_fallback, cfg, is_pgc) {
        info.durl_fallback = rewrite_url_host(&info.durl_fallback, &cfg.upos_host);
    }
}

/// Filter PCDN live stream URLs when `block_pcdn_live` is enabled, preferring official gotcha CDN.
pub fn apply_live_stream_policy(info: &mut LiveStreamInfo, cfg: &RoamingConfig) {
    if !cfg.enabled || !cfg.block_pcdn_live {
        return;
    }
    let mut all = Vec::with_capacity(1 + info.backup_urls.len());
    if !info.play_url.is_empty() {
        all.push(info.play_url.clone());
    }
    for b in &info.backup_urls {
        if !b.is_empty() && !all.contains(b) {
            all.push(b.clone());
        }
    }
    let mut clean: Vec<String> = all
        .into_iter()
        .filter(|u| !is_live_pcdn_url(u))
        .collect();
    if clean.is_empty() {
        // Never leave the live room unplayable if every URL looked like PCDN.
        return;
    }
    // Prefer official gotcha CDN hosts first while preserving relative order.
    clean.sort_by_key(|u| if is_gotcha_live_url(u) { 0u8 } else { 1u8 });
    info.play_url = clean.remove(0);
    info.backup_urls = clean;
}

/// Pick effective requested quality based on network type and player mode.
pub fn select_effective_qn(
    cfg: &RoamingConfig,
    is_wifi: bool,
    is_fullscreen: bool,
    is_live: bool,
    is_mini: bool,
) -> i32 {
    if is_live {
        return if is_wifi {
            cfg.live_quality_wifi
        } else {
            cfg.live_quality_cell
        };
    }
    let use_full = is_fullscreen || (is_mini && cfg.mini_follow_full);
    match (is_wifi, use_full) {
        (true, true) => cfg.full_screen_quality_wifi,
        (false, true) => cfg.full_screen_quality_cell,
        (true, false) => cfg.half_screen_quality_wifi,
        (false, false) => cfg.half_screen_quality_cell,
    }
}

/// Merge roaming danmaku filtering settings into a base `DanmakuFilterConfig`.
pub fn merge_danmaku_filter(base: &DanmakuFilterConfig, cfg: &RoamingConfig) -> DanmakuFilterConfig {
    if !cfg.enabled {
        return base.clone();
    }
    let mut out = base.clone();
    let level = cfg.danmaku_filter_level.clamp(0, 10);
    if level > out.min_weight {
        out.min_weight = level;
    }
    for kw in &cfg.danmaku_block_keywords {
        let t = kw.trim();
        if !t.is_empty() && !out.block_keywords.iter().any(|k| k.eq_ignore_ascii_case(t)) {
            out.block_keywords.push(t.to_string());
        }
    }
    if cfg.disable_vip_dm_colorful {
        out.normalize_colorful_to_white = true;
    }
    out
}

/// Return true if a feed/popular/search video card should be filtered out.
pub fn should_filter_video_card(title: &str, owner: &str, is_live: bool, cfg: &RoamingConfig) -> bool {
    if !cfg.enabled {
        return false;
    }
    if is_live && cfg.block_popular_live {
        return true;
    }
    if !cfg.filter_home_keywords.is_empty() {
        let t_lower = title.to_lowercase();
        let o_lower = owner.to_lowercase();
        for kw in &cfg.filter_home_keywords {
            let k = kw.trim().to_lowercase();
            if !k.is_empty() && (t_lower.contains(&k) || o_lower.contains(&k)) {
                return true;
            }
        }
    }
    false
}

/// Return true if a comment consists purely of `@mention` tokens and punctuation/whitespace.
pub fn is_only_at_comment(content: &str) -> bool {
    let trimmed = content.trim();
    if trimmed.is_empty() || !trimmed.starts_with('@') {
        return false;
    }
    let mut saw_at = false;
    for token in trimmed.split_whitespace() {
        let clean = token.trim_matches(|c: char| matches!(c, ',' | '，' | '.' | '。' | ':' | '：' | ';' | '；'));
        if clean.is_empty() {
            continue;
        }
        if clean.starts_with('@') && clean.len() > 1 {
            saw_at = true;
        } else {
            return false;
        }
    }
    saw_at
}

pub fn should_filter_comment(content: &str, has_goods: bool, cfg: &RoamingConfig) -> bool {
    if !cfg.enabled {
        return false;
    }
    if cfg.block_comment_goods && has_goods {
        return true;
    }
    if cfg.block_comment_only_at && is_only_at_comment(content) {
        return true;
    }
    if !cfg.filter_comment_keywords.is_empty() {
        let lower = content.to_lowercase();
        for kw in &cfg.filter_comment_keywords {
            let k = kw.trim().to_lowercase();
            if !k.is_empty() && lower.contains(&k) {
                return true;
            }
        }
    }
    false
}

/// Export sanitized `RoamingConfig` as pretty JSON (never contains credentials).
pub fn export_config_json(cfg: &RoamingConfig) -> Result<String, String> {
    let mut copy = cfg.clone();
    copy.sanitize();
    serde_json::to_string_pretty(&copy).map_err(|e| format!("export failed: {}", e))
}

/// Strictly validate and parse an imported `RoamingConfig` JSON string.
/// Rejects malformed JSON, non-object roots, credential keys, invalid links/hosts,
/// and invalid URL schemes; clamps numeric fields to safe bounds.
pub fn import_config_json(raw: &str) -> Result<RoamingConfig, String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Err("配置内容为空".to_string());
    }
    let value: Value =
        serde_json::from_str(trimmed).map_err(|e| format!("JSON 解析失败: {}", e))?;
    let Some(obj) = value.as_object() else {
        return Err("配置必须是 JSON 对象".to_string());
    };
    for forbidden in FORBIDDEN_IMPORT_KEYS {
        if obj.contains_key(forbidden) {
            return Err(format!("安全拒绝：导入配置禁止包含凭据字段 '{}'", forbidden));
        }
    }
    if let Some(order_val) = obj.get("area_order") {
        let Some(arr) = order_val.as_array() else {
            return Err("area_order 必须是数组".to_string());
        };
        for item in arr {
            let Some(s) = item.as_str() else {
                return Err("area_order 项必须是字符串".to_string());
            };
            let lower = s.trim().to_ascii_lowercase();
            if !DEFAULT_AREA_ORDER.contains(&lower.as_str()) {
                return Err(format!("非法地区代码: '{}'", s));
            }
        }
    }
    let mut cfg: RoamingConfig =
        serde_json::from_value(value).map_err(|e| format!("配置字段类型错误: {}", e))?;
    validate_server_list(&cfg.cn_server, "cn_server")?;
    validate_server_list(&cfg.hk_server, "hk_server")?;
    validate_server_list(&cfg.tw_server, "tw_server")?;
    validate_server_list(&cfg.th_server, "th_server")?;
    validate_host_or_url_no_ctrl(&cfg.upos_host, "upos_host")?;
    if !cfg.upos_host.trim().is_empty()
        && cfg.upos_host.trim() != "$1"
        && cfg.upos_host.trim().chars().any(|c| c.is_whitespace())
    {
        return Err("upos_host 不能包含空白字符".to_string());
    }
    cfg.custom_link = validate_custom_link(&cfg.custom_link)?;
    let sp = cfg.sponsor_server.trim();
    if !sp.is_empty() {
        validate_host_or_url_no_ctrl(sp, "sponsor_server")?;
        if !(sp.starts_with("http://") || sp.starts_with("https://")) {
            return Err("sponsor_server 必须以 http:// 或 https:// 开头".to_string());
        }
    }
    cfg.sanitize();
    Ok(cfg)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn dash(id: i32, base: &str, backups: Vec<&str>, codecs: &str, bw: i64) -> DashMediaTrack {
        DashMediaTrack {
            id,
            base_url: base.to_string(),
            backup_urls: backups.into_iter().map(|s| s.to_string()).collect(),
            bandwidth: bw,
            mime_type: "video/mp4".to_string(),
            codecs: codecs.to_string(),
            width: 1920,
            height: 1080,
            frame_rate: "30".to_string(),
        }
    }

    fn sample_stream() -> PlayStreamInfo {
        PlayStreamInfo {
            quality: 80,
            accept_qualities: Vec::new(),
            dash_videos: Vec::new(),
            dash_audios: Vec::new(),
            durl_fallback: String::new(),
            referer: String::new(),
            user_agent: String::new(),
            width: 0,
            height: 0,
            is_portrait: false,
            is_preview: false,
            requested_qn: 80,
            source_endpoint: String::new(),
            try_look_used: false,
            fallback_reason: String::new(),
            expires_at_sec: 0,
        }
    }

    #[test]
    fn old_six_field_and_empty_json_deserialize_with_defaults() {
        let old = r#"{
            "enabled": false,
            "prefer_tv_playurl": false,
            "cn_server": "cn.example.com",
            "hk_server": "hk.example.com",
            "tw_server": "tw.example.com",
            "th_server": "th.example.com"
        }"#;
        let cfg: RoamingConfig = serde_json::from_str(old).unwrap();
        assert!(!cfg.enabled);
        assert!(!cfg.prefer_tv_playurl);
        assert_eq!(cfg.cn_server, "cn.example.com");
        assert_eq!(cfg.custom_download_thread, 2);
        assert_eq!(cfg.full_screen_quality_wifi, 80);
        assert_eq!(cfg.live_quality_wifi, 10000);
        assert!(cfg.sponsor_block);
        assert_eq!(cfg.sponsor_server, DEFAULT_SPONSOR_BLOCK_API);
        assert_eq!(cfg.area_order, vec!["hk", "tw", "th", "cn"]);

        let empty: RoamingConfig = serde_json::from_str("{}").unwrap();
        assert!(empty.enabled);
        assert!(empty.prefer_tv_playurl);
        assert_eq!(empty.hk_server, DEFAULT_ROAMING_HK_SERVER);
        assert_eq!(empty.cn_server, DEFAULT_ROAMING_CN_SERVER);
    }

    #[test]
    fn server_list_and_area_order_normalize_and_dedup() {
        assert_eq!(
            parse_roaming_server_list("  bili.lli.cx/ , repost.98e.org，BILI.LLI.CX  ,, "),
            vec!["bili.lli.cx", "repost.98e.org"]
        );
        let mut cfg = RoamingConfig {
            area_order: vec!["TW".into(), "invalid".into(), "tw".into(), "cn".into()],
            ..Default::default()
        };
        assert_eq!(cfg.normalized_area_keys(), vec!["tw", "cn", "hk", "th"]);
        cfg.set_preferred_area("th");
        assert_eq!(cfg.normalized_area_keys(), vec!["th", "tw", "cn", "hk"]);
        cfg.reset_servers_to_default();
        assert_eq!(cfg.hk_server, DEFAULT_ROAMING_HK_SERVER);
        assert_eq!(cfg.normalized_area_keys(), vec!["hk", "tw", "th", "cn"]);
    }

    #[test]
    fn vod_policy_rewrites_upos_filters_pcdn_and_orders_lossless() {
        let mut info = sample_stream();
        info.dash_videos.push(dash(
            80,
            "https://xy123.szbdyd.com/upgcxcode/1.m4s?bw=500000&e=1",
            vec![
                "https://upos-hz-mirrorakam.akamaized.net/upgcxcode/1.m4s?bw=500000",
                "https://1.2.3.4:8080/upgcxcode/1.m4s",
                "https://upos-sz-mirrorali.bilivideo.com/upgcxcode/1.m4s?bw=500000",
            ],
            "avc1",
            2_000_000,
        ));
        info.dash_audios.push(dash(30280, "https://upos-sz-mirrorcos.bilivideo.com/a.m4s", vec![], "mp4a", 192_000));
        info.dash_audios.push(dash(30250, "https://upos-sz-mirrorcos.bilivideo.com/d.m4s", vec![], "ec-3", 256_000));
        info.dash_audios.push(dash(30251, "https://upos-sz-mirrorcos.bilivideo.com/f.m4s", vec![], "fLaC", 900_000));
        info.dash_audios.push(dash(30216, "", vec![], "mp4a", 64_000));

        let cfg = RoamingConfig {
            enabled: true,
            block_pcdn: true,
            upos_host: "upos-sz-mirrorhw.bilivideo.com".into(),
            force_upos: true,
            prefer_lossless: true,
            clear_audio: true,
            ..Default::default()
        };
        apply_vod_stream_policy(&mut info, &cfg, false);

        assert_eq!(
            info.dash_videos[0].base_url,
            "https://upos-sz-mirrorhw.bilivideo.com/upgcxcode/1.m4s?bw=1280000"
        );
        // IP-literal PCDN backup should be removed.
        assert_eq!(info.dash_videos[0].backup_urls.len(), 1);
        assert!(info.dash_videos[0].backup_urls[0].contains("upos-sz-mirrorhw.bilivideo.com"));

        // Empty audio removed, FLAC moved to index 0 ahead of Dolby and AAC.
        assert_eq!(info.dash_audios.len(), 3);
        assert_eq!(info.dash_audios[0].id, 30251);
        assert_eq!(info.dash_audios[1].id, 30250);
        assert_eq!(info.dash_audios[2].id, 30280);
    }

    #[test]
    fn vod_policy_skips_mcdn_ip_rewrite_and_keeps_all_pcdn_if_no_backup() {
        let mut info = sample_stream();
        info.dash_videos.push(dash(
            80,
            "https://abc.mcdn.bilivideo.cn:8080/1.m4s",
            vec![],
            "avc1",
            1_000_000,
        ));
        let cfg = RoamingConfig {
            enabled: true,
            block_pcdn: true,
            upos_host: "upos-sz-mirrorhw.bilivideo.com".into(),
            force_upos: true,
            ..Default::default()
        };
        apply_vod_stream_policy(&mut info, &cfg, true);
        assert_eq!(info.dash_videos[0].base_url, "https://abc.mcdn.bilivideo.cn:8080/1.m4s");

        // "$1" means no UPOS rewrite.
        let cfg_noop = RoamingConfig {
            upos_host: "$1".into(),
            force_upos: true,
            ..Default::default()
        };
        let mut info2 = sample_stream();
        info2.dash_videos.push(dash(80, "https://upos-sz-mirrorali.bilivideo.com/1.m4s", vec![], "avc1", 100));
        apply_vod_stream_policy(&mut info2, &cfg_noop, true);
        assert_eq!(info2.dash_videos[0].base_url, "https://upos-sz-mirrorali.bilivideo.com/1.m4s");
    }

    #[test]
    fn live_policy_filters_pcdn_prefers_gotcha_and_falls_back_safely() {
        let mut live = LiveStreamInfo {
            room_id: 1,
            play_url: "https://1.2.3.4:8000/live.m3u8".into(),
            backup_urls: vec![
                "https://pcdn.example.com/live.m3u8".into(),
                "https://cn-gdgz.bilivideo.com/live.m3u8".into(),
                "https://c1--cn-gotcha01.bilivideo.com/live.m3u8".into(),
            ],
            is_hls: true,
            is_portrait: false,
            qn: 10000,
            accept_qn: vec![10000],
            referer: String::new(),
            user_agent: String::new(),
        };
        let cfg = RoamingConfig {
            enabled: true,
            block_pcdn_live: true,
            ..Default::default()
        };
        apply_live_stream_policy(&mut live, &cfg);
        assert_eq!(live.play_url, "https://c1--cn-gotcha01.bilivideo.com/live.m3u8");
        assert_eq!(live.backup_urls, vec!["https://cn-gdgz.bilivideo.com/live.m3u8"]);

        // Fallback when all URLs are PCDN
        let mut all_pcdn = LiveStreamInfo {
            room_id: 2,
            play_url: "https://10.0.0.1:8080/live.flv".into(),
            backup_urls: vec!["https://x.mcdn.bilivideo.cn/live.flv".into()],
            is_hls: false,
            is_portrait: false,
            qn: 400,
            accept_qn: vec![400],
            referer: String::new(),
            user_agent: String::new(),
        };
        apply_live_stream_policy(&mut all_pcdn, &cfg);
        assert_eq!(all_pcdn.play_url, "https://10.0.0.1:8080/live.flv");
        assert_eq!(all_pcdn.backup_urls.len(), 1);
    }

    #[test]
    fn select_effective_qn_matrix() {
        let cfg = RoamingConfig {
            full_screen_quality_wifi: 120,
            full_screen_quality_cell: 64,
            half_screen_quality_wifi: 80,
            half_screen_quality_cell: 32,
            live_quality_wifi: 10000,
            live_quality_cell: 250,
            mini_follow_full: false,
            ..Default::default()
        };
        assert_eq!(select_effective_qn(&cfg, true, true, false, false), 120);
        assert_eq!(select_effective_qn(&cfg, false, true, false, false), 64);
        assert_eq!(select_effective_qn(&cfg, true, false, false, false), 80);
        assert_eq!(select_effective_qn(&cfg, false, false, false, false), 32);
        assert_eq!(select_effective_qn(&cfg, true, true, true, false), 10000);
        assert_eq!(select_effective_qn(&cfg, false, false, true, false), 250);
        assert_eq!(select_effective_qn(&cfg, true, false, false, true), 80);

        let mut follow = cfg.clone();
        follow.mini_follow_full = true;
        assert_eq!(select_effective_qn(&follow, true, false, false, true), 120);
        assert_eq!(select_effective_qn(&follow, false, false, false, true), 64);
    }

    #[test]
    fn merge_danmaku_and_content_comment_filters() {
        let cfg = RoamingConfig {
            enabled: true,
            danmaku_filter_level: 6,
            danmaku_block_keywords: vec!["剧透".into()],
            disable_vip_dm_colorful: true,
            filter_home_keywords: vec!["抽奖".into()],
            block_popular_live: true,
            filter_comment_keywords: vec!["代练".into()],
            block_comment_only_at: true,
            block_comment_goods: true,
            ..Default::default()
        };
        let merged = merge_danmaku_filter(&DanmakuFilterConfig::default(), &cfg);
        assert_eq!(merged.min_weight, 6);
        assert_eq!(merged.block_keywords, vec!["剧透"]);
        assert!(merged.normalize_colorful_to_white);

        assert!(should_filter_video_card("限时抽奖活动", "UP", false, &cfg));
        assert!(should_filter_video_card("正常视频", "UP", true, &cfg));
        assert!(!should_filter_video_card("技术解析", "UP", false, &cfg));

        assert!(is_only_at_comment("@张三 @李四"));
        assert!(!is_only_at_comment("@张三 快来看"));
        assert!(should_filter_comment("@王五", false, &cfg));
        assert!(should_filter_comment("普通评论", true, &cfg));
        assert!(should_filter_comment("专业代练", false, &cfg));
        assert!(!should_filter_comment("好视频顶一下", false, &cfg));
    }

    #[test]
    fn export_import_roundtrip_and_strict_validation() {
        let mut cfg = RoamingConfig::default();
        cfg.custom_download_thread = 6;
        cfg.danmaku_filter_level = 4;
        cfg.set_preferred_area("tw");
        cfg.custom_link = "bilibili://bangumi/season/123".into();
        let exported = export_config_json(&cfg).unwrap();
        let imported = import_config_json(&exported).unwrap();
        assert_eq!(imported, cfg);

        // Reject invalid JSON & non-object
        assert!(import_config_json("not json").is_err());
        assert!(import_config_json("[1,2,3]").is_err());
        // Reject credential fields
        assert!(import_config_json(r#"{"access_key":"secret"}"#).is_err());
        assert!(import_config_json(r#"{"sessdata":"abc"}"#).is_err());
        assert!(import_config_json(r#"{"cookie":"a=b"}"#).is_err());
        assert!(import_config_json(r#"{"ai_api_key":"sk-123"}"#).is_err());
        // Reject invalid custom_link & sponsor_server
        assert!(import_config_json(r#"{"custom_link":"https://evil.com"}"#).is_err());
        assert!(import_config_json(r#"{"sponsor_server":"ftp://bad"}"#).is_err());
        // Reject invalid area code
        assert!(import_config_json(r#"{"area_order":["us"]}"#).is_err());
        // Clamp out-of-range numeric values
        let clamped = import_config_json(
            r#"{"custom_download_thread":99,"danmaku_filter_level":42,"default_speed":9.0,"long_press_speed":0.5}"#,
        )
        .unwrap();
        assert_eq!(clamped.custom_download_thread, 8);
        assert_eq!(clamped.danmaku_filter_level, 10);
        assert_eq!(clamped.default_speed, 4.0);
        assert_eq!(clamped.long_press_speed, 1.25);
        assert_eq!(clamp_download_threads(0), 1);
        assert_eq!(clamp_download_threads(16), 8);
    }

    #[test]
    fn trial_vip_quality_enforces_mutual_exclusion_and_defaults() {
        let mut cfg = RoamingConfig::default();
        assert!(!cfg.trial_vip_quality);
        assert!(!cfg.disable_try_watch_vip_quality);
        assert!(!cfg.custom_subtitle);
        assert!(!cfg.auto_select_ai_subtitle);
        assert!(!cfg.auto_generate_subtitle);
        assert!(!cfg.mini_subtitle);
        assert!(!cfg.subtitle_import_save);

        cfg.disable_try_watch_vip_quality = true;
        cfg.trial_vip_quality = true;
        cfg.sanitize();
        assert!(cfg.trial_vip_quality);
        assert!(!cfg.disable_try_watch_vip_quality);

        // Existing JSON without new keys still deserializes cleanly
        let legacy: RoamingConfig = serde_json::from_str(r#"{"enabled":true}"#).unwrap();
        assert!(!legacy.trial_vip_quality);
        assert!(!legacy.custom_subtitle);
    }
}

use bili_proto::DanmakuElem;
use regex::Regex;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DanmakuFilterConfig {
    #[serde(default)]
    pub block_keywords: Vec<String>,
    #[serde(default)]
    pub block_regexes: Vec<String>,
    #[serde(default)]
    pub block_top: bool,
    #[serde(default)]
    pub block_bottom: bool,
    #[serde(default)]
    pub block_scroll: bool,
    #[serde(default)]
    pub block_colorful: bool,
    #[serde(default)]
    pub normalize_colorful_to_white: bool,
    #[serde(default = "default_true")]
    pub merge_duplicates: bool,
    #[serde(default = "default_merge_window")]
    pub merge_window_ms: i32,
    #[serde(default)]
    pub min_weight: i32,
    #[serde(default = "default_max_per_sec")]
    pub max_per_second: usize,
}

const DEFAULT_MAX_PER_SECOND: usize = 14;

impl Default for DanmakuFilterConfig {
    fn default() -> Self {
        Self {
            block_keywords: Vec::new(),
            block_regexes: Vec::new(),
            block_top: false,
            block_bottom: false,
            block_scroll: false,
            block_colorful: false,
            normalize_colorful_to_white: false,
            merge_duplicates: true,
            merge_window_ms: 8000,
            min_weight: 0,
            max_per_second: DEFAULT_MAX_PER_SECOND,
        }
    }
}

fn default_true() -> bool {
    true
}

fn default_merge_window() -> i32 {
    8000
}

fn default_max_per_sec() -> usize {
    DEFAULT_MAX_PER_SECOND
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct FlatDanmaku {
    pub id: i64,
    pub progress_ms: i32,
    pub mode: i32,
    pub fontsize: i32,
    pub color: u32,
    pub content: String,
    pub repeat_count: u32,
}

fn normalize_danmaku_key(raw: &str) -> String {
    raw.trim()
        .trim_end_matches(|c: char| matches!(c, '!' | '！' | '?' | '？' | '~' | '～' | '.' | '。'))
        .to_lowercase()
}

/// High-performance off-JVM danmaku pipeline:
/// 1) Mode / color / weight / keyword / regex filtering
/// 2) Punctuation-normalized duplicate merging (preserving viral meme counts like ×18)
/// 3) Per-second density peak shaving prioritized by repeat_count + official weight
pub fn process_danmaku(elems: Vec<DanmakuElem>, cfg: &DanmakuFilterConfig) -> Vec<FlatDanmaku> {
    let compiled_regexes: Vec<Regex> = cfg
        .block_regexes
        .iter()
        .filter_map(|p| Regex::new(p).ok())
        .collect();

    let keywords_lower: Vec<String> = cfg
        .block_keywords
        .iter()
        .filter(|k| !k.trim().is_empty())
        .map(|k| k.to_lowercase())
        .collect();

    let mut filtered: Vec<DanmakuElem> = elems
        .into_iter()
        .filter_map(|mut e| {
            if e.content.trim().is_empty() {
                return None;
            }
            if cfg.min_weight > 0 && e.weight < cfg.min_weight {
                return None;
            }
            if cfg.block_scroll && (e.mode == 1 || e.mode == 2 || e.mode == 3 || e.mode == 6) {
                return None;
            }
            if cfg.block_bottom && e.mode == 4 {
                return None;
            }
            if cfg.block_top && e.mode == 5 {
                return None;
            }
            if cfg.block_colorful && e.color != 0xFFFFFF && e.color != 0 {
                return None;
            }
            if cfg.normalize_colorful_to_white && e.color != 0xFFFFFF && e.color != 0 {
                e.color = 0xFFFFFF;
            }
            let lower = e.content.to_lowercase();
            if keywords_lower.iter().any(|kw| lower.contains(kw)) {
                return None;
            }
            if compiled_regexes.iter().any(|re| re.is_match(&e.content)) {
                return None;
            }
            Some(e)
        })
        .collect();

    filtered.sort_by_key(|e| e.progress);

    let mut merged: Vec<(FlatDanmaku, i32)> = Vec::with_capacity(filtered.len());
    if !cfg.merge_duplicates {
        for e in filtered {
            merged.push((
                FlatDanmaku {
                    id: e.id,
                    progress_ms: e.progress,
                    mode: e.mode,
                    fontsize: e.fontsize,
                    color: e.color,
                    content: e.content,
                    repeat_count: 1,
                },
                e.weight,
            ));
        }
    } else {
        let mut last_seen: HashMap<String, (i32, usize)> = HashMap::new();
        for e in filtered {
            let key = normalize_danmaku_key(&e.content);
            if !key.is_empty() {
                if let Some((prev_time, idx)) = last_seen.get(&key).copied() {
                    if (e.progress as i64 - prev_time as i64).abs() <= cfg.merge_window_ms.max(0) as i64 {
                        merged[idx].0.repeat_count += 1;
                        if e.weight > merged[idx].1 {
                            merged[idx].1 = e.weight;
                        }
                        continue;
                    }
                }
            }
            let idx = merged.len();
            if !key.is_empty() {
                last_seen.insert(key, (e.progress, idx));
            }
            merged.push((
                FlatDanmaku {
                    id: e.id,
                    progress_ms: e.progress,
                    mode: e.mode,
                    fontsize: e.fontsize,
                    color: e.color,
                    content: e.content,
                    repeat_count: 1,
                },
                e.weight,
            ));
        }
    }

    // Per-second smart density cap: keep highest-repeat & highest-weight danmaku during viral bursts
    let cap = cfg.max_per_second;
    if cap == 0 || merged.len() <= cap {
        return merged.into_iter().map(|(d, _)| d).collect();
    }

    let mut buckets: HashMap<i32, Vec<(FlatDanmaku, i32)>> = HashMap::new();
    for item in merged {
        let sec = item.0.progress_ms / 1000;
        buckets.entry(sec).or_default().push(item);
    }

    let mut out: Vec<FlatDanmaku> = Vec::new();
    for (_, mut list) in buckets {
        if list.len() > cap {
            list.sort_by(|a, b| {
                let score_a = (a.0.repeat_count as i64) * 10 + (a.1 as i64);
                let score_b = (b.0.repeat_count as i64) * 10 + (b.1 as i64);
                score_b.cmp(&score_a)
            });
            list.truncate(cap);
        }
        for (d, _) in list {
            out.push(d);
        }
    }
    out.sort_by_key(|d| d.progress_ms);
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn elem(id: i64, progress: i32, mode: i32, color: u32, content: &str) -> DanmakuElem {
        DanmakuElem {
            id,
            progress,
            mode,
            fontsize: 25,
            color,
            mid_hash: String::new(),
            content: content.to_string(),
            ctime: 0,
            weight: 5,
            action: String::new(),
            pool: 0,
            id_str: id.to_string(),
            attr: 0,
        }
    }

    #[test]
    fn filters_keywords_modes_and_merges_normalized_duplicates() {
        let elems = vec![
            elem(1, 5000, 1, 0xFFFFFF, "2333!!!"),
            elem(2, 2000, 1, 0xFFFFFF, "2333"),
            elem(3, 3000, 5, 0xFFFFFF, "top spoiler"),
            elem(4, 4000, 1, 0xFF0000, "ad spam"),
            elem(5, 25000, 1, 0xFFFFFF, "2333"),
        ];
        let cfg = DanmakuFilterConfig {
            block_keywords: vec!["spam".into()],
            block_top: true,
            merge_duplicates: true,
            merge_window_ms: 8000,
            ..Default::default()
        };
        let out = process_danmaku(elems, &cfg);
        assert_eq!(out.len(), 2);
        assert_eq!(out[0].progress_ms, 2000);
        assert_eq!(out[0].repeat_count, 2);
        assert_eq!(out[1].progress_ms, 25000);
        assert_eq!(out[1].repeat_count, 1);
    }

    #[test]
    fn handles_extreme_progress_and_invalid_regex_safely() {
        let elems = vec![
            elem(1, i32::MIN, 1, 0xFFFFFF, "edge"),
            elem(2, i32::MAX, 1, 0xFFFFFF, "edge"),
            elem(3, -100, 1, 0xFFFFFF, "   "),
        ];
        let cfg = DanmakuFilterConfig {
            block_regexes: vec!["[unclosed_regex".into()],
            merge_duplicates: true,
            merge_window_ms: -500,
            ..Default::default()
        };
        let out = process_danmaku(elems, &cfg);
        assert_eq!(out.len(), 2);
    }

    #[test]
    fn default_config_enables_duplicate_merging() {
        let cfg = DanmakuFilterConfig::default();
        assert!(cfg.merge_duplicates);
        assert_eq!(cfg.merge_window_ms, 8000);
        let elems = vec![
            elem(1, 1000, 1, 0xFFFFFF, "lol"),
            elem(2, 3000, 1, 0xFFFFFF, "lol"),
        ];
        let out = process_danmaku(elems, &cfg);
        assert_eq!(out.len(), 1);
        assert_eq!(out[0].repeat_count, 2);
    }

    #[test]
    fn serde_empty_object_matches_default() {
        let def = DanmakuFilterConfig::default();
        let parsed: DanmakuFilterConfig = serde_json::from_str("{}").unwrap();
        assert_eq!(parsed.block_keywords, def.block_keywords);
        assert_eq!(parsed.block_regexes, def.block_regexes);
        assert_eq!(parsed.block_top, def.block_top);
        assert_eq!(parsed.block_bottom, def.block_bottom);
        assert_eq!(parsed.block_scroll, def.block_scroll);
        assert_eq!(parsed.block_colorful, def.block_colorful);
        assert_eq!(parsed.normalize_colorful_to_white, def.normalize_colorful_to_white);
        assert_eq!(parsed.merge_duplicates, def.merge_duplicates);
        assert_eq!(parsed.merge_window_ms, def.merge_window_ms);
        assert_eq!(parsed.min_weight, def.min_weight);
        assert_eq!(parsed.max_per_second, def.max_per_second);
    }

    #[test]
    fn normalize_colorful_rewrites_to_white_and_filters_weight_and_keywords() {
        let mut low = elem(1, 1000, 1, 0xFF00AA, "low weight");
        low.weight = 2;
        let mut hi_color = elem(2, 2000, 1, 0x00FFCC, "rainbow keep");
        hi_color.weight = 7;
        let mut blocked = elem(3, 3000, 1, 0xFFFFFF, "Buy SPAM now");
        blocked.weight = 9;
        let cfg = DanmakuFilterConfig {
            min_weight: 5,
            block_keywords: vec!["spam".into()],
            normalize_colorful_to_white: true,
            ..Default::default()
        };
        let out = process_danmaku(vec![low, hi_color, blocked], &cfg);
        assert_eq!(out.len(), 1);
        assert_eq!(out[0].content, "rainbow keep");
        assert_eq!(out[0].color, 0xFFFFFF);
    }
}

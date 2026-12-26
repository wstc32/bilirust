use std::collections::BTreeMap;
use std::time::{SystemTime, UNIX_EPOCH};

const MIXIN_KEY_ENC_TAB: [usize; 64] = [
    46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35, 27, 43, 5, 49, 33, 9, 42, 19, 29,
    28, 14, 39, 12, 38, 41, 13, 37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4, 22, 25,
    54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52,
];

/// Extract the filename stem from wbi_img img_url / sub_url.
pub fn extract_key_from_url(url: &str) -> String {
    url.rsplit('/')
        .next()
        .unwrap_or("")
        .split('.')
        .next()
        .unwrap_or("")
        .to_string()
}

/// Compute the 32-char WBI mixin key from img_key and sub_key.
pub fn get_mixin_key(img_key: &str, sub_key: &str) -> String {
    let orig: Vec<u8> = format!("{}{}", img_key, sub_key).into_bytes();
    let mut out = String::with_capacity(32);
    for &idx in MIXIN_KEY_ENC_TAB.iter().take(32) {
        if let Some(&b) = orig.get(idx) {
            out.push(b as char);
        }
    }
    out
}

/// Sign query parameters with Bilibili public WBI algorithm (`wts` + `w_rid`).
pub fn sign_params(params: BTreeMap<String, String>, img_key: &str, sub_key: &str) -> String {
    let wts = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_secs()
        .to_string();
    sign_params_with_wts(params, img_key, sub_key, &wts)
}

pub fn sign_params_with_wts(
    mut params: BTreeMap<String, String>,
    img_key: &str,
    sub_key: &str,
    wts: &str,
) -> String {
    let mixin_key = get_mixin_key(img_key, sub_key);
    params.insert("wts".to_string(), wts.to_string());

    let query = params
        .into_iter()
        .map(|(k, v)| {
            let filtered: String = v
                .chars()
                .filter(|c| !matches!(c, '!' | '\'' | '(' | ')' | '*'))
                .collect();
            format!(
                "{}={}",
                urlencoding::encode(&k),
                urlencoding::encode(&filtered)
            )
        })
        .collect::<Vec<_>>()
        .join("&");

    let w_rid = format!("{:x}", md5::compute(format!("{}{}", query, mixin_key)));
    format!("{}&w_rid={}", query, w_rid)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn mixin_key_matches_known_bilibili_vector() {
        let img_key = "7cd084941338484aae1ad9425b84077c";
        let sub_key = "4932caff0ff746eab6f01bf08b70ac45";
        let mixin = get_mixin_key(img_key, sub_key);
        assert_eq!(mixin, "ea1db124af3c7062474693fa704f4ff8");
    }

    #[test]
    fn sign_params_filters_forbidden_chars_and_produces_w_rid() {
        let mut params = BTreeMap::new();
        params.insert("foo".into(), "114!".into());
        params.insert("bar".into(), "514*".into());
        let signed = sign_params_with_wts(
            params,
            "7cd084941338484aae1ad9425b84077c",
            "4932caff0ff746eab6f01bf08b70ac45",
            "1702204169",
        );
        assert!(signed.contains("bar=514"));
        assert!(signed.contains("foo=114"));
        assert!(signed.contains("wts=1702204169"));
        assert!(signed.contains("&w_rid="));
    }

    #[test]
    fn extract_key_from_url_handles_full_path() {
        let key = extract_key_from_url(
            "https://i0.hdslb.com/bfs/wbi/7cd084941338484aae1ad9425b84077c.png",
        );
        assert_eq!(key, "7cd084941338484aae1ad9425b84077c");
    }
}

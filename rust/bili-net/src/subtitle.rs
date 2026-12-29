use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::HashMap;
use std::sync::OnceLock;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct SubtitleTrack {
    pub id: i64,
    pub lan: String,
    pub lan_doc: String,
    pub subtitle_url: String,
    #[serde(default)]
    pub ai_type: i32,
    #[serde(default)]
    pub ai_status: i32,
    #[serde(default)]
    pub is_ai: bool,
    #[serde(default)]
    pub is_translation: bool,
    #[serde(default)]
    pub is_converted_zh_cn: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct SubtitleListResponse {
    pub tracks: Vec<SubtitleTrack>,
    #[serde(default)]
    pub need_login_subtitle: bool,
    #[serde(default)]
    pub source: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct SubtitleCue {
    pub from_ms: i64,
    pub to_ms: i64,
    pub content: String,
    #[serde(default)]
    pub location: i32,
}

pub fn normalize_subtitle_url(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    if trimmed.starts_with("//") {
        format!("https:{}", trimmed)
    } else if let Some(rest) = trimmed.strip_prefix("http://") {
        format!("https://{}", rest)
    } else {
        trimmed.to_string()
    }
}

fn is_traditional_lan(lan: &str, lan_doc: &str) -> bool {
    let l = lan.trim().to_ascii_lowercase();
    let d = lan_doc.trim();
    matches!(
        l.as_str(),
        "zh-hant" | "zh-hk" | "zh-tw" | "ai-zh-hant" | "ai-zh-hk" | "ai-zh-tw"
    ) || l.starts_with("zh-hant")
        || l.starts_with("zh-hk")
        || l.starts_with("zh-tw")
        || d.contains("繁體")
        || d.contains("繁体")
}

fn is_simplified_lan(lan: &str) -> bool {
    let l = lan.trim().to_ascii_lowercase();
    matches!(l.as_str(), "zh-hans" | "zh-cn" | "ai-zh" | "ai-zh-cn" | "ai-zh-hans")
}

pub fn parse_subtitle_list(json: &Value, source: &str) -> SubtitleListResponse {
    let data = json.get("data").unwrap_or(json);
    let need_login_subtitle = data["need_login_subtitle"].as_bool().unwrap_or(false);
    let raw_list = data["subtitle"]["subtitles"]
        .as_array()
        .cloned()
        .unwrap_or_default();

    let mut tracks = Vec::new();
    let mut has_simplified = false;
    let mut first_trad: Option<SubtitleTrack> = None;

    for item in raw_list {
        let raw_url = item["subtitle_url"].as_str().unwrap_or("");
        let subtitle_url = normalize_subtitle_url(raw_url);
        if subtitle_url.is_empty() {
            continue;
        }
        let id = item["id"]
            .as_i64()
            .or_else(|| item["id_str"].as_str().and_then(|s| s.parse::<i64>().ok()))
            .unwrap_or(0);
        let lan = item["lan"].as_str().unwrap_or("").trim().to_string();
        let lan_doc = item["lan_doc"].as_str().unwrap_or("").trim().to_string();
        let ai_type = item["ai_type"].as_i64().unwrap_or(0) as i32;
        let ai_status = item["ai_status"].as_i64().unwrap_or(0) as i32;

        let lan_lower = lan.to_ascii_lowercase();
        let is_ai = lan_lower.starts_with("ai-") || ai_type > 0;
        let is_translation = ai_type == 2
            || lan_lower.contains("translate")
            || lan_doc.contains("翻译")
            || lan_doc.contains("翻譯");

        if is_simplified_lan(&lan) {
            has_simplified = true;
        }

        let track = SubtitleTrack {
            id,
            lan: lan.clone(),
            lan_doc: if lan_doc.is_empty() {
                lan.clone()
            } else {
                lan_doc.clone()
            },
            subtitle_url,
            ai_type,
            ai_status,
            is_ai,
            is_translation,
            is_converted_zh_cn: false,
        };

        if first_trad.is_none() && is_traditional_lan(&track.lan, &track.lan_doc) {
            first_trad = Some(track.clone());
        }

        tracks.push(track);
    }

    // Generate a local Simplified Chinese conversion option when a Traditional track exists
    if let Some(trad) = first_trad {
        if !tracks.iter().any(|t| t.lan == "zh-Hans-conv") {
            let _ = has_simplified;
            tracks.push(SubtitleTrack {
                id: trad.id,
                lan: "zh-Hans-conv".to_string(),
                lan_doc: "中文（简中转换）".to_string(),
                subtitle_url: trad.subtitle_url,
                ai_type: trad.ai_type,
                ai_status: trad.ai_status,
                is_ai: trad.is_ai,
                is_translation: trad.is_translation,
                is_converted_zh_cn: true,
            });
        }
    }

    SubtitleListResponse {
        tracks,
        need_login_subtitle,
        source: source.to_string(),
    }
}

pub fn parse_bcc_subtitles(raw: &str, convert_to_simplified: bool) -> Result<Vec<SubtitleCue>, String> {
    let trimmed = raw.trim().trim_start_matches('\u{feff}');
    if trimmed.is_empty() {
        return Err("字幕内容为空".to_string());
    }

    let mut cues = if trimmed.starts_with('{') || trimmed.starts_with('[') {
        parse_bcc_json(trimmed, convert_to_simplified)?
    } else {
        parse_srt_subtitles(trimmed, convert_to_simplified)?
    };

    cues.sort_by_key(|c| (c.from_ms, c.to_ms));
    Ok(cues)
}

fn parse_bcc_json(trimmed: &str, convert_to_simplified: bool) -> Result<Vec<SubtitleCue>, String> {
    let val: Value = serde_json::from_str(trimmed).map_err(|e| format!("BCC JSON 解析失败: {}", e))?;
    let body = if let Some(arr) = val["body"].as_array() {
        arr
    } else if let Some(arr) = val.as_array() {
        arr
    } else {
        return Err("BCC JSON 缺少 body 数组".to_string());
    };

    let mut cues = Vec::with_capacity(body.len());
    for item in body {
        let from_sec = item["from"].as_f64().unwrap_or(0.0);
        let to_sec = item["to"].as_f64().unwrap_or(from_sec);
        let from_ms = (from_sec * 1000.0).round().max(0.0) as i64;
        let to_ms = (to_sec * 1000.0).round().max(from_ms as f64) as i64;
        let location = item["location"].as_i64().unwrap_or(2) as i32;
        let raw_content = item["content"].as_str().unwrap_or("").trim();
        if raw_content.is_empty() {
            continue;
        }
        let content = if convert_to_simplified {
            trad_to_simp(raw_content)
        } else {
            raw_content.to_string()
        };
        cues.push(SubtitleCue {
            from_ms,
            to_ms,
            content,
            location,
        });
    }
    Ok(cues)
}

fn parse_srt_timestamp_ms(ts: &str) -> Option<i64> {
    let clean = ts.trim().replace(',', ".");
    let parts: Vec<&str> = clean.split(':').collect();
    if parts.len() != 3 {
        return None;
    }
    let hours: i64 = parts[0].trim().parse().ok()?;
    let mins: i64 = parts[1].trim().parse().ok()?;
    let sec_parts: Vec<&str> = parts[2].trim().split('.').collect();
    let secs: i64 = sec_parts.first()?.parse().ok()?;
    let ms: i64 = if let Some(frac) = sec_parts.get(1) {
        let mut s = frac.to_string();
        if s.len() > 3 {
            s.truncate(3);
        }
        while s.len() < 3 {
            s.push('0');
        }
        s.parse().ok()?
    } else {
        0
    };
    Some(((hours * 3600 + mins * 60 + secs) * 1000) + ms)
}

fn parse_srt_subtitles(raw: &str, convert_to_simplified: bool) -> Result<Vec<SubtitleCue>, String> {
    let normalized = raw.replace("\r\n", "\n").replace('\r', "\n");
    let mut cues = Vec::new();
    for block in normalized.split("\n\n") {
        let lines: Vec<&str> = block.lines().map(|l| l.trim()).filter(|l| !l.is_empty()).collect();
        if lines.is_empty() {
            continue;
        }
        let mut time_idx = None;
        for (i, line) in lines.iter().enumerate() {
            if line.contains("-->") {
                time_idx = Some(i);
                break;
            }
        }
        let Some(idx) = time_idx else {
            continue;
        };
        let mut halves = lines[idx].split("-->");
        let (Some(start_s), Some(end_s)) = (halves.next(), halves.next()) else {
            continue;
        };
        let end_clean = end_s.split_whitespace().next().unwrap_or(end_s);
        let (Some(from_ms), Some(to_ms)) = (parse_srt_timestamp_ms(start_s), parse_srt_timestamp_ms(end_clean)) else {
            continue;
        };
        if idx + 1 >= lines.len() {
            continue;
        }
        let text = lines[idx + 1..].join("\n");
        let content = if convert_to_simplified {
            trad_to_simp(&text)
        } else {
            text
        };
        if !content.trim().is_empty() {
            cues.push(SubtitleCue {
                from_ms,
                to_ms: to_ms.max(from_ms),
                content,
                location: 2,
            });
        }
    }
    if cues.is_empty() {
        return Err("未能从字幕文本中解析出有效条目（支持 BCC JSON / SRT）".to_string());
    }
    Ok(cues)
}

/// Pure-Rust high-frequency Traditional -> Simplified Chinese converter (~620 pairs).
pub fn trad_to_simp(input: &str) -> String {
    let map = t2s_map();
    let mut out = String::with_capacity(input.len());
    for ch in input.chars() {
        if let Some(&simp) = map.get(&ch) {
            out.push(simp);
        } else {
            out.push(ch);
        }
    }
    out
}

fn t2s_map() -> &'static HashMap<char, char> {
    static MAP: OnceLock<HashMap<char, char>> = OnceLock::new();
    MAP.get_or_init(|| {
        const PAIRS: &str = "\
萬万與与醜丑專专業业叢丛東东絲丝丟丢兩两嚴严喪丧個个豐丰臨临爲为麗丽舉举麼么義义烏乌樂乐\
喬乔習习鄉乡書书買买亂乱爭争於于虧亏雲云亞亚產产畝亩親亲褻亵億亿僅仅從从侖仑倉仓儀仪們们\
價价眾众優优夥伙會会傴伛傘伞偉伟傳传傷伤倫伦偽伪體体餘余傭佣僉佥俠侠侶侣僥侥偵侦側侧僑侨\
儈侩儕侪儂侬俁俣儔俦儼严倆俩儷俪儉俭債债傾倾偪逼償偿儲储兒儿克克兌兑黨党蘭兰關关興兴養养\
茲兹獸兽冁冁內内岡冈冊册寫写軍军農农馮冯沖冲決决況况凍冻淨净淒凄涼凉準准淩凌減减湊凑凜凛\
凝凝幾几鳳凤鳧凫憑凭凱凯擊击函函鑿凿劉刘則则剛刚創创刪删別别剄刭剎刹劊刽劌刿劑剂剝剥劇剧\
勸劝辦办務务動动勵励勁劲勞劳勢势勳勋勝胜區区醫医華华協协單单賣卖卜卜盧卢衛卫卻却廠厂\
廳厅歷历厲厉壓压厭厌廁厕廂厢廈厦廚厨廄厩縣县參参雙双發发變变敘叙疊叠葉叶號号歎叹吃吃合合\
後后向向嚇吓呂吕嗎吗聽听啟启吳吴囈呓嘔呕嚦呖唄呗員员咼呙嗆呛嗚呜詠咏呵呵呢呢呪咒咈咈咕咕\
咀咀鹹咸咽咽哀哀品品哄哄哇哇哈哈響响啞哑噠哒哓哓嗶哔噦哕嘩哗噲哙嚌哜噥哝喲哟嘜唛嗩唢嚇吓\
嚳喾團团園园圍围國国圖图圓圆聖圣場场塊块堅坚壇坛壩坝塢坞墳坟墜坠壟垄壘垒墾垦壯壮壺壶壽寿\
夠够夢梦夾夹奪夺奮奋獎奖奧奥妝妆婦妇媽妈嫵妩媼媪婁娄嬌娇嬋婵嬈娆嫻娴嬰婴嬸婶嬡嫒嬪嫔學学\
孫孙寧宁寶宝實实寵宠審审憲宪宮宫寬宽賓宾寢寝對对尋寻導导將将專专爾尔塵尘當当嘗尝堯尧屍尸\
盡尽層层屜屉屆届屬属屢屡歲岁豈岂崗岗島岛嶺岭嶽岳嵐岚巋岿嶼屿巔巅巖岩峽峡巒峦鞏巩幣币帥帅\
師师帳帐簾帘幫帮幬帱幟帜幹干幾几廣广莊庄慶庆廬庐庫库應应廟庙廢废開开異异棄弃張张彌弥彎弯\
彈弹強强歸归彙汇徹彻徑径復复徵征德德憶忆憂忧懷怀態态慫怂憒愦憤愤憲宪憑凭憩憩應应懲惩懶懒\
戀恋懇恳惡恶慶庆慮虑戲戏戶户紮扎撲扑執执擴扩捫扪掃扫揚扬換换揮挥損损搖摇搗捣搶抢擊击擠挤\
擬拟揀拣擁拥擇择擋挡操操擔担據据攜携攝摄擺摆搖摇攤摊擾扰撕撕敵敌數数斷断無无舊旧時时顯显\
晉晋書书曉晓暈晕暫暂暢畅曆历書书術术機机殺杀雜杂權权楊杨極极構构棗枣楓枫櫃柜標标樞枢樓楼\
樣样樹树橋桥檢检樂乐欄栏權权歐欧歲岁殘残殞殒殪殪殺杀毀毁畢毕氣气漢汉沒没溝沟滬沪濟济準准\
澤泽潔洁澆浇淺浅測测湯汤準准滿满濾滤濫滥演演漲涨漸渐漁渔灣湾濕湿潰溃滾滚滯滞滿满溫温測测\
潛潜潤润靈灵滅灭燈灯災灾點点煉炼熱热燒烧營营爛烂愛爱爺爷牽牵犧牺狀状猶犹獨独獅狮獎奖\
獸兽獻献獵猎貓猫環环現现球球理理產产畫画異异當当疢疢瘋疯瘡疮瘺瘘癡痴癢痒發发監监盜盗盤盘\
盡尽眾众眼眼睜睁睡睡瞞瞒矚瞩礦矿碼码磚砖確确礙碍禮礼神神禍祸禪禅離离種种積积穩稳窮穷竊窃\
競竞筆笔築筑篩筛籌筹簽签簡简類类緊紧縣县紅红級级約约紀纪紙纸純纯納纳組组經经結结繞绕給给\
絕绝統统絲丝線线編编練练總总績绩續续織织縮缩纖纤網网羅罗罰罚罷罢義义習习聯联聽听聰聪聲声\
職职肅肃腳脚脫脱腦脑臉脸臍脐膿脓臨临舉举與与興兴臺台艦舰艙舱色色節节蘇苏藝艺藥药蘆芦蘊蕴\
蘋苹處处虛虚虧亏蟲虫術术街街衛卫補补裝装裡里複复覺觉覽览觀观視视見见規规觸触計计訂订訊讯\
記记設设許许訴诉診诊評评詞词試试詩诗話话該该詳详認认語语誤误說说誰谁課课調调談谈請请論论\
證证識识譯译議议護护讀读變变讓让讚赞負负貢贡財财責责賢贤貨货質质販贩貪贪貧贫購购貫贯貴贵\
貼贴費费賀贺賞赏賠赔賴赖贊赞贏赢赤赤赫赫趨趋躍跃踐践車车軒轩軟软輕轻載载較较輛辆輸输轉转\
輪轮轄辖辭辞辦办農农邊边遼辽達达遷迁還还這这進进遠远違违連连選选遲迟遺遗遙遥鄰邻鄧邓鄭郑\
醫医釋释里里鍾钟鑑鉴銀银錯错錢钱鎖锁鍋锅鏡镜鐵铁長长門门閃闪閉闭問问閒闲聞闻閩闽閥阀閣阁\
閱阅隊队階阶陽阳陰阴陣阵際际陸陆陳陈險险隨随隱隐難难雲云電电霧雾露露靜静響响頂顶項项順顺\
須须預预領领頭头顆颗題题額额顏颜願愿類类顧顾風风飛飞食食飯饭飲饮飽饱飾饰館馆首首馬马馳驰\
驅驱驗验騙骗驚惊體体高高魚鱼鮮鲜鳥鸟鳳凤鴨鸭鴻鸿雞鸡麥麦黃黄點点齊齐齒齿龍龙龜龟個个價价\
實实對对廣广張张從从戰战擔担敵敌條条樂乐檢检樓楼機机歡欢殺杀沒没澤泽點点為为營营無无產产\
畫画發发眾众確确萬万終终經经總总績绩繼继羅罗義义聽听聯联舊旧藝艺補补規规觀观計计設设語语\
說说請请論论證证變变讓让貝贝貨货貴贵費费購购車车輕轻轉转辦办農农運运連连進进遠远選选還还\
邊边閉闭問问關关陳陈陽阳際际電电頁页順顺須须題题願愿類类顧顾飛飞飾饰駐驻驗验魚鱼鳥鸟龍龙\
於于著着臺台曆历歷历範范簡简衛卫複复製制隻只誌志佈布乾干餘余繫系鬆松麵面穀谷夥伙頻频來来";

        let chars: Vec<char> = PAIRS.chars().collect();
        let mut map = HashMap::with_capacity(chars.len() / 2);
        let mut i = 0;
        while i + 1 < chars.len() {
            let trad = chars[i];
            let simp = chars[i + 1];
            if trad != simp {
                map.entry(trad).or_insert(simp);
            }
            i += 2;
        }
        map
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn normalize_url_handles_protocol_relative_and_http() {
        assert_eq!(
            normalize_subtitle_url("//aisubtitle.hdslb.com/bfs/ai_subtitle/a.json"),
            "https://aisubtitle.hdslb.com/bfs/ai_subtitle/a.json"
        );
        assert_eq!(
            normalize_subtitle_url("http://i0.hdslb.com/s.json"),
            "https://i0.hdslb.com/s.json"
        );
        assert_eq!(normalize_subtitle_url("   "), "");
    }

    #[test]
    fn parse_subtitle_list_recognizes_ai_translation_and_trad_conv() {
        let payload = json!({
            "code": 0,
            "data": {
                "need_login_subtitle": false,
                "subtitle": {
                    "subtitles": [
                        {
                            "id": 1001,
                            "lan": "zh-Hant",
                            "lan_doc": "中文（繁體）",
                            "subtitle_url": "//i0.hdslb.com/bfs/subtitle/hant.json",
                            "ai_type": 0,
                            "ai_status": 0
                        },
                        {
                            "id": 1002,
                            "lan": "ai-zh",
                            "lan_doc": "中文（自动生成）",
                            "subtitle_url": "https://aisubtitle.hdslb.com/bfs/ai/zh.json",
                            "ai_type": 0,
                            "ai_status": 2
                        },
                        {
                            "id": 1003,
                            "lan": "ai-en",
                            "lan_doc": "English (AI翻译)",
                            "subtitle_url": "https://aisubtitle.hdslb.com/bfs/ai/en.json",
                            "ai_type": 2,
                            "ai_status": 2
                        },
                        {
                            "id": 1004,
                            "lan": "zh-CN",
                            "lan_doc": "中文（中国）",
                            "subtitle_url": "",
                            "ai_type": 0,
                            "ai_status": 0
                        }
                    ]
                }
            }
        });
        let resp = parse_subtitle_list(&payload, "player/wbi/v2");
        assert!(!resp.need_login_subtitle);
        assert_eq!(resp.source, "player/wbi/v2");
        // 3 playable official tracks + 1 virtual zh-Hans-conv track from zh-Hant
        assert_eq!(resp.tracks.len(), 4);
        assert_eq!(resp.tracks[0].subtitle_url, "https://i0.hdslb.com/bfs/subtitle/hant.json");
        assert!(!resp.tracks[0].is_ai);
        assert!(resp.tracks[1].is_ai);
        assert!(!resp.tracks[1].is_translation);
        assert!(resp.tracks[2].is_ai);
        assert!(resp.tracks[2].is_translation);
        assert_eq!(resp.tracks[3].lan, "zh-Hans-conv");
        assert!(resp.tracks[3].is_converted_zh_cn);
        assert_eq!(resp.tracks[3].subtitle_url, resp.tracks[0].subtitle_url);
    }

    #[test]
    fn parse_subtitle_list_preserves_need_login_flag() {
        let payload = json!({
            "code": 0,
            "data": {
                "need_login_subtitle": true,
                "subtitle": { "subtitles": [] }
            }
        });
        let resp = parse_subtitle_list(&payload, "player/v2");
        assert!(resp.need_login_subtitle);
        assert!(resp.tracks.is_empty());
    }

    #[test]
    fn parse_bcc_json_and_convert_trad_to_simp() {
        let raw = r#"{"body":[
            {"from":3.2,"to":5.5,"location":2,"content":"歡迎來到這個視頻"},
            {"from":0.5,"to":2.0,"location":2,"content":"測試一下"}
        ]}"#;
        let cues = parse_bcc_subtitles(raw, true).expect("parse ok");
        assert_eq!(cues.len(), 2);
        assert_eq!(cues[0].from_ms, 500);
        assert_eq!(cues[0].to_ms, 2000);
        assert_eq!(cues[0].content, "测试一下");
        assert_eq!(cues[1].from_ms, 3200);
        assert_eq!(cues[1].content, "欢迎来到这个视频");
    }

    #[test]
    fn parse_srt_subtitles_works() {
        let srt = "1\n00:00:01,250 --> 00:00:03,500\n第一行\n第二行\n\n2\n00:00:04,000 --> 00:00:06,100\n繁體字幕\n";
        let cues = parse_bcc_subtitles(srt, true).expect("srt ok");
        assert_eq!(cues.len(), 2);
        assert_eq!(cues[0].from_ms, 1250);
        assert_eq!(cues[0].to_ms, 3500);
        assert_eq!(cues[0].content, "第一行\n第二行");
        assert_eq!(cues[1].content, "繁体字幕");
    }

    #[test]
    fn t2s_map_contains_core_pairs() {
        assert_eq!(trad_to_simp("歡迎來到這個視頻測試"), "欢迎来到这个视频测试");
        assert_eq!(trad_to_simp("繁體中文自動生成字幕"), "繁体中文自动生成字幕");
    }
}

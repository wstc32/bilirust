package org.bili.rust.bridge;

import org.json.JSONArray;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class BiliRepositoryParseTest {

    @Test
    public void parseDashArray_preservesBackupUrlsAndDeduplicates() throws Exception {
        String raw = "["
                + "{\"id\":80,\"base_url\":\"https://cdn1.example/v.m4s\","
                + "\"backup_urls\":[\"https://cdn1.example/v.m4s\",\"https://cdn2.example/v.m4s\",\"https://cdn3.example/v.m4s\",\"https://cdn2.example/v.m4s\"],"
                + "\"bandwidth\":2400000,\"mime_type\":\"video/mp4\",\"codecs\":\"avc1.640028\",\"width\":1920,\"height\":1080,\"frame_rate\":\"60\"}"
                + "]";
        List<BiliModels.DashTrack> out = new ArrayList<>();
        BiliRepository.parseDashArray(new JSONArray(raw), out);

        assertEquals(1, out.size());
        BiliModels.DashTrack track = out.get(0);
        assertEquals(80, track.id);
        assertEquals("https://cdn1.example/v.m4s", track.baseUrl);
        assertEquals(2, track.backupUrls.size());
        assertEquals("https://cdn2.example/v.m4s", track.backupUrls.get(0));
        assertEquals("https://cdn3.example/v.m4s", track.backupUrls.get(1));
    }

    @Test
    public void parseDynamicFeedPage_parsesMixedDynamicsAndForward() throws Exception {
        String raw = "{\"offset\":\"cur2\",\"has_more\":true,"
                + "\"items\":[{\"bvid\":\"BV1x\",\"title\":\"v\",\"owner_name\":\"UP\",\"view\":10}],"
                + "\"dynamics\":["
                + "{\"id_str\":\"1\",\"kind\":\"draw\",\"author_name\":\"画师\",\"author_mid\":11,"
                + "\"pub_time\":\"1小时前\",\"text\":\"新图\",\"images\":[\"https://i1.jpg\",\"https://i2.jpg\"],"
                + "\"forward_count\":3,\"comment_count\":45,\"like_count\":678},"
                + "{\"id_str\":\"2\",\"kind\":\"forward\",\"author_name\":\"转发者\",\"text\":\"转\","
                + "\"forward\":{\"id_str\":\"9\",\"kind\":\"av\",\"author_name\":\"原UP\","
                + "\"video\":{\"bvid\":\"BV1orig\",\"title\":\"原视频\",\"view\":20000}}}"
                + "]}";
        BiliModels.DynamicFeedPage page =
                BiliRepository.parseDynamicFeedPage(new org.json.JSONObject(raw));
        assertEquals("cur2", page.offset);
        assertTrue(page.hasMore);
        assertEquals(1, page.items.size());
        assertEquals(2, page.dynamics.size());
        BiliModels.DynamicItem draw = page.dynamics.get(0);
        assertEquals("画师", draw.authorName);
        assertEquals(2, draw.images.size());
        assertEquals(678, draw.likeCount);
        BiliModels.DynamicItem fwd = page.dynamics.get(1);
        assertEquals("原UP", fwd.forward.authorName);
        assertEquals("BV1orig", fwd.forward.video.bvid);
    }

    @Test
    public void parseDynamicFeedPage_parsesDecorPaidAndLiveCount() throws Exception {
        String raw = "{\"offset\":\"\",\"has_more\":false,\"live_up_count\":2,"
                + "\"up_list\":[{\"mid\":5,\"name\":\"直播UP\",\"has_update\":true,"
                + "\"live_status\":1,\"live_room_id\":66,\"official_type\":0}],"
                + "\"dynamics\":[{\"id_str\":\"1\",\"kind\":\"av\",\"author_name\":\"UP\","
                + "\"action_text\":\"投稿了视频\",\"author_pendant\":\"https://i/p.png\","
                + "\"author_official_type\":1,\"decoration_url\":\"https://i/c.png\","
                + "\"live_online\":123,\"is_paid\":true,"
                + "\"segments\":[{\"kind\":\"topic\",\"text\":\"#日常#\",\"rid\":55},"
                + "{\"kind\":\"web\",\"text\":\"链接\",\"jump_url\":\"https://e.com\"}]}]}";
        BiliModels.DynamicFeedPage page =
                BiliRepository.parseDynamicFeedPage(new org.json.JSONObject(raw));
        assertEquals(2, page.liveUpCount);
        assertEquals(0, page.upList.get(0).officialType);
        BiliModels.DynamicItem d = page.dynamics.get(0);
        assertEquals("投稿了视频", d.actionText);
        assertEquals(1, d.authorOfficialType);
        assertTrue(d.isPaid);
        assertEquals("topic", d.segments.get(0).kind);
        assertEquals(55, d.segments.get(0).rid);
        assertEquals("https://e.com", d.segments.get(1).jumpUrl);
    }

    @Test
    public void parseDashArray_handlesNullSafely() throws Exception {
        List<BiliModels.DashTrack> out = new ArrayList<>();
        BiliRepository.parseDashArray(null, out);
        assertTrue(out.isEmpty());
    }

    @Test
    public void parseLiveRoomInfo_voiceCoverSeats() throws Exception {
        String raw = "{\"room_id\":207094,\"uid\":11,\"title\":\"厅\",\"area_name\":\"交友\","
                + "\"parent_area_name\":\"娱乐\",\"online\":19,\"live_status\":1,"
                + "\"uname\":\"主播\",\"face\":\"https://i0/f.jpg\",\"fans\":100,"
                + "\"like_count\":81,\"is_following\":true,"
                + "\"cover\":\"https://i0/cover.jpg\",\"is_voice\":true,"
                + "\"seats\":[{\"uid\":21,\"uname\":\"一麦\",\"face\":\"https://i0/a.jpg\","
                + "\"heart\":5,\"is_admin\":true}]}";
        BiliModels.LiveRoomInfo info =
                BiliRepository.parseLiveRoomInfo(new org.json.JSONObject(raw));
        assertTrue(info.isVoice);
        assertTrue(info.isFollowing);
        assertEquals("https://i0/cover.jpg", info.cover);
        assertEquals(1, info.seats.size());
        assertEquals(5, info.seats.get(0).heart);
        assertTrue(info.seats.get(0).isAdmin);
    }

    @Test
    public void parseSplashBundle_mapsItemsAndSelectedEasterEgg() throws Exception {
        String raw = "{\"pull_interval\":1800,"
                + "\"items\":["
                + "{\"id\":10,\"title\":\"BW 2020\",\"thumb\":\"https://i0.hdslb.com/a.png\","
                + "\"logo_url\":\"https://i0.hdslb.com/l.png\",\"mode\":\"half\",\"source\":\"brand\","
                + "\"begin_time\":0,\"end_time\":0,\"duration\":3,\"probability\":null,\"uri\":\"\",\"is_easter_egg\":false},"
                + "{\"id\":34,\"title\":\"元旦\",\"thumb\":\"https://i0.hdslb.com/b.jpg\","
                + "\"logo_url\":\"\",\"mode\":\"full\",\"source\":\"event\","
                + "\"begin_time\":100,\"end_time\":999,\"duration\":4,\"probability\":0.35,"
                + "\"uri\":\"bilibili://video/BV1xx411c7mD\",\"is_easter_egg\":true}"
                + "],"
                + "\"selected_easter_egg\":{\"id\":34,\"title\":\"元旦\",\"thumb\":\"https://i0.hdslb.com/b.jpg\","
                + "\"source\":\"event\",\"begin_time\":100,\"end_time\":999,\"duration\":4,"
                + "\"probability\":0.35,\"uri\":\"bilibili://video/BV1xx411c7mD\",\"is_easter_egg\":true}}";
        BiliModels.SplashBundle b = BiliRepository.parseSplashBundle(new org.json.JSONObject(raw));
        assertEquals(1800L, b.pullInterval);
        assertEquals(2, b.items.size());
        assertEquals(null, b.items.get(0).probability);
        assertEquals(0.35, b.items.get(1).probability, 0.0001);
        assertEquals("bilibili://video/BV1xx411c7mD", b.items.get(1).uri);
        assertTrue(b.items.get(1).isEasterEgg);
        assertEquals(34L, b.selectedEasterEgg.id);
        assertEquals(4, b.selectedEasterEgg.duration);
    }

    @Test
    public void parseSubtitleListAndCues_mapsFieldsProperly() throws Exception {
        String listRaw = "{\"need_login_subtitle\":false,\"source\":\"player/wbi/v2\","
                + "\"tracks\":["
                + "{\"id\":101,\"lan\":\"ai-zh\",\"lan_doc\":\"中文（自动生成）\","
                + "\"subtitle_url\":\"https://aisubtitle.hdslb.com/a.json\",\"ai_type\":0,"
                + "\"ai_status\":2,\"is_ai\":true,\"is_translation\":false,\"is_converted_zh_cn\":false},"
                + "{\"id\":102,\"lan\":\"zh-Hans-conv\",\"lan_doc\":\"中文（简中转换）\","
                + "\"subtitle_url\":\"https://i0.hdslb.com/b.json\",\"ai_type\":0,"
                + "\"ai_status\":0,\"is_ai\":false,\"is_translation\":false,\"is_converted_zh_cn\":true},"
                + "{\"id\":103,\"lan\":\"empty\",\"lan_doc\":\"空轨\",\"subtitle_url\":\"\"}"
                + "]}";
        BiliModels.SubtitleListResponse resp =
                BiliRepository.parseSubtitleList(new org.json.JSONObject(listRaw));
        assertEquals("player/wbi/v2", resp.source);
        assertEquals(2, resp.tracks.size());
        assertTrue(resp.tracks.get(0).isAi);
        assertEquals("zh-Hans-conv", resp.tracks.get(1).lan);
        assertTrue(resp.tracks.get(1).isConvertedZhCn);

        String cuesRaw = "[{\"from_ms\":500,\"to_ms\":2000,\"content\":\"你好世界\",\"location\":2},"
                + "{\"from_ms\":2500,\"to_ms\":3000,\"content\":\"\"}]";
        List<BiliModels.SubtitleCue> cues =
                BiliRepository.parseSubtitleCues(new JSONArray(cuesRaw));
        assertEquals(1, cues.size());
        assertEquals(500L, cues.get(0).fromMs);
        assertEquals(2000L, cues.get(0).toMs);
        assertEquals("你好世界", cues.get(0).content);
    }

    @Test
    public void parsePlayStream_parsesDiagnosticFieldsAndDefaults() throws Exception {
        String raw = "{"
                + "\"quality\":80,"
                + "\"requested_qn\":120,"
                + "\"source_endpoint\":\"ugc_non_wbi\","
                + "\"try_look_used\":true,"
                + "\"fallback_reason\":\"server_no_track\","
                + "\"expires_at_sec\":1700007200,"
                + "\"accept_qualities\":[{\"qn\":120,\"desc\":\"4K 超清\"},{\"qn\":80,\"desc\":\"1080P 高清\"}],"
                + "\"dash_videos\":[{\"id\":80,\"base_url\":\"https://cdn/80.m4s\",\"width\":1920,\"height\":1080,\"codecs\":\"avc1.640028\"}],"
                + "\"dash_audios\":[]"
                + "}";
        BiliModels.PlayStreamInfo info = BiliRepository.parsePlayStream(new org.json.JSONObject(raw));
        assertEquals(80, info.quality);
        assertEquals(120, info.requestedQn);
        assertEquals("ugc_non_wbi", info.sourceEndpoint);
        assertTrue(info.tryLookUsed);
        assertEquals("server_no_track", info.fallbackReason);
        assertEquals(1700007200L, info.expiresAtSec);
        assertEquals(2, info.acceptQualities.size());
        assertEquals(1, info.dashVideos.size());

        // Legacy payload without diagnostic fields defaults cleanly
        String legacy = "{\"quality\":80,\"accept_qualities\":[],\"dash_videos\":[],\"dash_audios\":[]}";
        BiliModels.PlayStreamInfo legacyInfo = BiliRepository.parsePlayStream(new org.json.JSONObject(legacy));
        assertEquals(80, legacyInfo.quality);
        assertEquals(0, legacyInfo.requestedQn);
        assertEquals("", legacyInfo.sourceEndpoint);
        assertEquals(false, legacyInfo.tryLookUsed);
        assertEquals("", legacyInfo.fallbackReason);
        assertEquals(0L, legacyInfo.expiresAtSec);
    }

    @Test
    public void parseAndSerializeSession_roundTripsAccessTokenFlavorAndDefaults() throws Exception {
        String hdRaw = "{\"mid\":12345,\"uname\":\"tester\",\"sessdata\":\"s\",\"bili_jct\":\"j\","
                + "\"access_token\":\"tok\",\"access_token_flavor\":\"android_hd\","
                + "\"refresh_token\":\"rt\",\"app_access_token\":\"atok\",\"app_refresh_token\":\"art\"}";
        BiliModels.AccountSession hd = BiliRepository.parseSession(new org.json.JSONObject(hdRaw));
        assertEquals("android_hd", hd.accessTokenFlavor);

        org.json.JSONObject hdJson = BiliRepository.serializeSessionToJson(hd);
        assertEquals("android_hd", hdJson.optString("access_token_flavor"));
        BiliModels.AccountSession hdBack = BiliRepository.parseSession(hdJson);
        assertEquals("android_hd", hdBack.accessTokenFlavor);

        hd.accessTokenFlavor = "android_tv";
        org.json.JSONObject tvJson = BiliRepository.serializeSessionToJson(hd);
        assertEquals("android_tv", BiliRepository.parseSession(tvJson).accessTokenFlavor);

        // Missing flavor defaults to empty string.
        BiliModels.AccountSession legacy = BiliRepository.parseSession(new org.json.JSONObject("{\"mid\":12345}"));
        assertEquals("", legacy.accessTokenFlavor);

        // Preserves saved flavor and tokens when refreshed payload omits them.
        BiliRepository.preserveSessionFlavorAndTokens(legacy, hd);
        assertEquals("android_tv", legacy.accessTokenFlavor);
        assertEquals("tok", legacy.accessToken);
        assertEquals("atok", legacy.appAccessToken);
    }

    @Test
    public void authDiagnostics_extractsErrorCodeAndRedactsCredentials() {
        assertEquals("-663", AuthDiagnostics.extractErrorCode("API error -663: 鉴权失败"));
        assertEquals("-400", AuthDiagnostics.extractErrorCode("code=-400 bad request"));
        assertEquals("86038", AuthDiagnostics.extractErrorCode("二维码已失效 (86038)"));
        assertEquals("none", AuthDiagnostics.extractErrorCode("network timeout"));

        assertEquals("redacted", AuthDiagnostics.safeReason("SESSDATA=secretvalue"));
        assertEquals("redacted", AuthDiagnostics.safeReason("qrcode_key=abcdef"));
        assertEquals("redacted", AuthDiagnostics.safeReason("auth_code=xyz123"));
        assertEquals("redacted", AuthDiagnostics.safeReason("access_key=abc"));
        assertEquals("redacted", AuthDiagnostics.safeReason("https://passport.bilibili.com/foo"));
        assertEquals("redacted", AuthDiagnostics.safeReason("0123456789abcdef0123456789abcdef"));

        String formatted = AuthDiagnostics.formatAuthorizeResult(false, false, true, "API -663 SESSDATA=secret");
        assertTrue(formatted.contains("code=-663"));
        assertTrue(formatted.contains("err=redacted"));
        assertTrue(!formatted.contains("secret"));

        assertEquals("confirm_enter logged_in=true auth_code_path=true",
                AuthDiagnostics.formatConfirmEnter(true, true));
        assertEquals("confirm_enter logged_in=false auth_code_path=false",
                AuthDiagnostics.formatConfirmEnter(false, false));

        assertTrue(AuthDiagnostics.isNotLoggedInError("api error (-101): 账号未登录"));
        assertTrue(AuthDiagnostics.isNotLoggedInError("账号未登录"));
        assertTrue(AuthDiagnostics.isNotLoggedInError("请先在本机登录账号（未登录）"));
        assertTrue(!AuthDiagnostics.isNotLoggedInError("api error (86038): 二维码已失效"));
        assertTrue(!AuthDiagnostics.isNotLoggedInError(null));
    }
}

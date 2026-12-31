package org.bili.rust.bridge;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public final class BiliRepository {
    public interface Callback<T> {
        void onSuccess(T data);
        void onError(String message);
    }

    private static final String PREFS_NAME = "bili_rust_prefs";
    private static final String KEY_SESSION = "session_json";
    private static final String KEY_INCOGNITO = "incognito";
    private static final String KEY_SPONSOR_BLOCK = "sponsor_block";
    private static final String KEY_DANMAKU_ENABLED = "danmaku_enabled";
    private static final String KEY_ROAMING_CONFIG = "roaming_config_json";
    private static final String KEY_ROAMING_DEFAULTS_VER = "roaming_config_defaults_ver";
    private static final int ROAMING_DEFAULTS_VER = 1;
    private static final String DEFAULT_ROAMING_CN_SERVER = "bili.nepnep.moe";
    private static final String DEFAULT_ROAMING_HK_SERVER = "bili.lli.cx, repost.98e.org, bili.nepnep.moe";
    private static final String DEFAULT_ROAMING_TW_SERVER = "bili.nepnep.moe";
    private static final String DEFAULT_ROAMING_TH_SERVER = "bili.nepnep.moe";

    private static volatile BiliRepository instance;
    private final ExecutorService executor = createIdleTimeoutPool();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private static ExecutorService createIdleTimeoutPool() {
        ThreadPoolExecutor exec = new ThreadPoolExecutor(
                4, 4, 30L, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
        exec.allowCoreThreadTimeOut(true);
        return exec;
    }
    private final SharedPreferences prefs;
    private final Object nativeSessionLock = new Object();
    private final Object sessionPrefsLock = new Object();
    private volatile String pendingRoamingConfigJson = null;
    private volatile boolean roamingConfigDirty = false;
    private final AtomicLong sessionEpoch = new AtomicLong(0);
    private final AtomicLong incognitoEpoch = new AtomicLong(0);

    private BiliRepository(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        restoreState();
    }

    public static BiliRepository get(Context context) {
        if (instance == null) {
            synchronized (BiliRepository.class) {
                if (instance == null) {
                    instance = new BiliRepository(context);
                }
            }
        }
        return instance;
    }

    private void restoreState() {
        final String saved = prefs.getString(KEY_SESSION, "");
        final boolean incognito = prefs.getBoolean(KEY_INCOGNITO, false);
        String roamingJson = prefs.getString(KEY_ROAMING_CONFIG, "");
        if (prefs.getInt(KEY_ROAMING_DEFAULTS_VER, 0) < ROAMING_DEFAULTS_VER) {
            SharedPreferences.Editor ed = prefs.edit();
            if (roamingJson != null && !roamingJson.isEmpty()) {
                try {
                    JSONObject obj = new JSONObject(roamingJson);
                    String cn = obj.optString("cn_server", "").trim();
                    String hk = obj.optString("hk_server", "").trim();
                    String tw = obj.optString("tw_server", "").trim();
                    String th = obj.optString("th_server", "").trim();
                    if (cn.isEmpty() && hk.isEmpty() && tw.isEmpty() && th.isEmpty()) {
                        obj.put("cn_server", DEFAULT_ROAMING_CN_SERVER);
                        obj.put("hk_server", DEFAULT_ROAMING_HK_SERVER);
                        obj.put("tw_server", DEFAULT_ROAMING_TW_SERVER);
                        obj.put("th_server", DEFAULT_ROAMING_TH_SERVER);
                        roamingJson = obj.toString();
                        ed.putString(KEY_ROAMING_CONFIG, roamingJson);
                    }
                } catch (Throwable ignored) {}
            }
            ed.putInt(KEY_ROAMING_DEFAULTS_VER, ROAMING_DEFAULTS_VER).apply();
        }
        final String finalRoamingJson = roamingJson;
        final boolean hasSession = saved != null && !saved.isEmpty();
        final boolean hasRoaming = finalRoamingJson != null && !finalRoamingJson.isEmpty();
        if (!hasSession && !incognito && !hasRoaming) {
            return;
        }
        final long capturedSessionEpoch = sessionEpoch.get();
        final long capturedIncognitoEpoch = incognitoEpoch.get();
        executor.execute(() -> {
            try {
                synchronized (nativeSessionLock) {
                    if (hasSession && sessionEpoch.get() == capturedSessionEpoch) {
                        BiliNative.nativeSetSession(saved);
                    }
                    if (incognito && incognitoEpoch.get() == capturedIncognitoEpoch) {
                        BiliNative.nativeSetIncognito(true);
                    }
                    if (hasRoaming) {
                        BiliNative.nativeSetRoamingConfig(finalRoamingJson);
                    }
                }
            } catch (Throwable ignored) {
            }
        });
    }

    public String getRoamingConfigJson() {
        return prefs.getString(KEY_ROAMING_CONFIG, "");
    }

    private void flushPendingRoamingConfig() {
        String toApply;
        synchronized (nativeSessionLock) {
            if (!roamingConfigDirty || pendingRoamingConfigJson == null || pendingRoamingConfigJson.isEmpty()) {
                return;
            }
            toApply = pendingRoamingConfigJson;
            try {
                BiliNative.nativeSetRoamingConfig(toApply);
                if (toApply.equals(pendingRoamingConfigJson)) {
                    roamingConfigDirty = false;
                }
            } catch (Throwable ignored) {}
        }
    }

    public void setRoamingConfig(String configJson) {
        final String safe = configJson != null ? configJson : "";
        prefs.edit()
                .putString(KEY_ROAMING_CONFIG, safe)
                .putInt(KEY_ROAMING_DEFAULTS_VER, ROAMING_DEFAULTS_VER)
                .apply();
        if (safe.isEmpty()) return;
        synchronized (nativeSessionLock) {
            pendingRoamingConfigJson = safe;
            roamingConfigDirty = true;
        }
        executor.execute(this::flushPendingRoamingConfig);
    }

    public void setSponsorBlockApi(String apiUrl) {
        final String safe = apiUrl != null ? apiUrl.trim() : "";
        executor.execute(() -> {
            try {
                BiliNative.nativeSetSponsorBlockApi(safe);
            } catch (Throwable ignored) {}
        });
    }

    public void testRoamingServers(Callback<List<BiliModels.ServerTestResult>> cb) {
        runAsync(() -> {
            List<BiliModels.ServerTestResult> out = new ArrayList<>();
            try {
                JSONArray arr = (JSONArray) unwrapData(BiliNative.nativeTestRoamingServers());
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        BiliModels.ServerTestResult r = new BiliModels.ServerTestResult();
                        r.area = o.optString("area", "");
                        r.server = o.optString("server", "");
                        r.ok = o.optBoolean("ok", false);
                        r.statusCode = o.optInt("status_code", 0);
                        r.latencyMs = o.optLong("latency_ms", 0);
                        r.error = o.optString("error", "");
                        out.add(r);
                    }
                }
            } catch (UnsatisfiedLinkError e) {
                throw new RuntimeException("底层库版本过旧，请重新编译 Rust native 库", e);
            }
            return out;
        }, cb);
    }

    public void testUposServers(Callback<List<BiliModels.UposTestResult>> cb) {
        runAsync(() -> {
            List<BiliModels.UposTestResult> out = new ArrayList<>();
            try {
                JSONArray arr = (JSONArray) unwrapData(BiliNative.nativeTestUposServers());
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        BiliModels.UposTestResult r = new BiliModels.UposTestResult();
                        r.id = o.optString("id", "");
                        r.label = o.optString("label", "");
                        r.host = o.optString("host", "");
                        r.ok = o.optBoolean("ok", false);
                        r.statusCode = o.optInt("status_code", 0);
                        r.latencyMs = o.optLong("latency_ms", 0);
                        r.error = o.optString("error", "");
                        out.add(r);
                    }
                }
            } catch (UnsatisfiedLinkError e) {
                throw new RuntimeException("底层库版本过旧，请重新编译 Rust native 库", e);
            }
            return out;
        }, cb);
    }

    public void exportRoamingConfig(Callback<String> cb) {
        runAsync(() -> {
            try {
                Object data = unwrapData(BiliNative.nativeExportRoamingConfig());
                return data != null ? String.valueOf(data) : "{}";
            } catch (UnsatisfiedLinkError e) {
                String fallback = getRoamingConfigJson();
                return (fallback != null && !fallback.isEmpty()) ? fallback : "{}";
            }
        }, cb);
    }

    public void importRoamingConfig(String rawJson, Callback<String> cb) {
        final String raw = rawJson != null ? rawJson : "";
        runAsync(() -> {
            Object data = unwrapData(BiliNative.nativeImportRoamingConfig(raw));
            String normalized = data != null ? String.valueOf(data) : "";
            if (!normalized.isEmpty()) {
                prefs.edit()
                        .putString(KEY_ROAMING_CONFIG, normalized)
                        .putInt(KEY_ROAMING_DEFAULTS_VER, ROAMING_DEFAULTS_VER)
                        .apply();
            }
            return normalized;
        }, cb);
    }

    public void resolveEffectiveQn(boolean isWifi, boolean isFullscreen, boolean isLive, boolean isMini,
                                   Callback<Integer> cb) {
        runAsync(() -> {
            try {
                Object data = unwrapData(BiliNative.nativeResolveEffectiveQn(isWifi, isFullscreen, isLive, isMini));
                if (data instanceof Number) return ((Number) data).intValue();
                return isLive ? 10000 : 80;
            } catch (UnsatisfiedLinkError e) {
                return isLive ? 10000 : 80;
            }
        }, cb);
    }

    public void getRoamingBangumiSections(String area, int seasonType, int page,
                                          Callback<List<BiliModels.BangumiSection>> cb) {
        final String safeArea = area != null ? area.trim() : "hk";
        final int st = (seasonType == 1 || seasonType == 2 || seasonType == 3
                || seasonType == 4 || seasonType == 5 || seasonType == 7) ? seasonType : 1;
        final int p = Math.max(1, page);
        runAsync(() -> {
            try {
                return parseBangumiSections(
                        (JSONArray) unwrapData(BiliNative.nativeGetRoamingBangumiSections(safeArea, st, p)));
            } catch (UnsatisfiedLinkError e) {
                return parseBangumiSections(
                        (JSONArray) unwrapData(BiliNative.nativeGetBangumiSections(st, p)));
            }
        }, cb);
    }

    public void downloadVideo(String bvid, long cid, long epId, String destPath, int qn,
                              Callback<BiliModels.DownloadResult> cb) {
        final String safeBvid = bvid != null ? bvid.trim() : "";
        final String safePath = destPath != null ? destPath.trim() : "";
        runAsync(() -> {
            JSONObject o = (JSONObject) unwrapData(
                    BiliNative.nativeDownloadVideo(safeBvid, cid, epId, safePath, qn));
            BiliModels.DownloadResult r = new BiliModels.DownloadResult();
            if (o != null) {
                r.path = o.optString("path", safePath);
                r.bytes = o.optLong("bytes", 0);
                r.threadsUsed = o.optInt("threads_used", 1);
                r.quality = o.optInt("quality", qn);
            }
            return r;
        }, cb);
    }

    public boolean isIncognito() {
        return prefs.getBoolean(KEY_INCOGNITO, false);
    }

    public void setIncognito(boolean enabled) {
        prefs.edit().putBoolean(KEY_INCOGNITO, enabled).apply();
        final long myEpoch = incognitoEpoch.incrementAndGet();
        executor.execute(() -> {
            synchronized (nativeSessionLock) {
                if (incognitoEpoch.get() == myEpoch) {
                    BiliNative.nativeSetIncognito(enabled);
                }
            }
        });
    }

    public boolean isSponsorBlockEnabled() {
        return prefs.getBoolean(KEY_SPONSOR_BLOCK, true);
    }

    public void setSponsorBlockEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_SPONSOR_BLOCK, enabled).apply();
    }

    public boolean isDanmakuEnabled() {
        return prefs.getBoolean(KEY_DANMAKU_ENABLED, true);
    }

    public void setDanmakuEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_DANMAKU_ENABLED, enabled).apply();
    }

    public BiliModels.AccountSession getSavedSession() {
        String raw = prefs.getString(KEY_SESSION, "");
        if (raw == null || raw.isEmpty()) return null;
        try {
            return parseSession(new JSONObject(raw));
        } catch (Exception e) {
            return null;
        }
    }

    public void saveSession(BiliModels.AccountSession session) {
        final String json;
        final long myEpoch;
        synchronized (sessionPrefsLock) {
            json = persistSessionToPrefs(session);
            if (json == null) return;
            myEpoch = sessionEpoch.incrementAndGet();
        }
        executor.execute(() -> applyNativeSessionIfLatest(json, myEpoch));
    }

    static JSONObject serializeSessionToJson(BiliModels.AccountSession session) throws Exception {
        JSONObject obj = new JSONObject();
        obj.put("mid", session.mid);
        obj.put("uname", session.uname);
        obj.put("face", session.face);
        obj.put("sessdata", session.sessdata);
        obj.put("bili_jct", session.biliJct);
        obj.put("dede_userid", session.dedeUserid);
        obj.put("buvid3", session.buvid3);
        obj.put("level", session.level);
        obj.put("coins", session.coins);
        obj.put("current_exp", session.currentExp);
        obj.put("next_exp", session.nextExp);
        obj.put("dynamic_count", session.dynamicCount);
        obj.put("following", session.following);
        obj.put("follower", session.follower);
        obj.put("bcoin", session.bcoin);
        obj.put("senior_member", session.seniorMember);
        obj.put("access_token", session.accessToken);
        obj.put("access_token_flavor", session.accessTokenFlavor != null ? session.accessTokenFlavor : "");
        obj.put("refresh_token", session.refreshToken);
        obj.put("app_access_token", session.appAccessToken);
        obj.put("app_refresh_token", session.appRefreshToken);
        obj.put("buvid", session.buvid);
        obj.put("birthday", session.birthday != null ? session.birthday : "");
        return obj;
    }

    private String persistSessionToPrefs(BiliModels.AccountSession session) {
        try {
            String json = serializeSessionToJson(session).toString();
            prefs.edit().putString(KEY_SESSION, json).apply();
            return json;
        } catch (Exception ignored) {
            return null;
        }
    }

    private void applyNativeSessionIfLatest(String json, long myEpoch) {
        synchronized (nativeSessionLock) {
            if (sessionEpoch.get() == myEpoch) {
                BiliNative.nativeSetSession(json);
            }
        }
    }

    public void clearSession() {
        final long myEpoch;
        synchronized (sessionPrefsLock) {
            prefs.edit().remove(KEY_SESSION).apply();
            myEpoch = sessionEpoch.incrementAndGet();
        }
        executor.execute(() -> applyNativeSessionIfLatest("{}", myEpoch));
    }

    public void getVersion(Callback<String> cb) {
        runAsync(() -> unwrapData(BiliNative.nativeVersion()).toString(), cb);
    }

    public void getHomeFeed(int freshIdx, int pageSize, Callback<List<BiliModels.VideoCard>> cb) {
        runAsync(() -> parseVideoCards((JSONArray) unwrapData(BiliNative.nativeGetHomeFeed(freshIdx, pageSize))), cb);
    }

    public void getPopular(int pn, int ps, Callback<List<BiliModels.VideoCard>> cb) {
        runAsync(() -> parseVideoCards((JSONArray) unwrapData(BiliNative.nativeGetPopular(pn, ps))), cb);
    }

    public void getRegionFeed(int rid, int pn, int ps, Callback<List<BiliModels.VideoCard>> cb) {
        runAsync(() -> parseVideoCards((JSONArray) unwrapData(BiliNative.nativeGetRegionFeed(rid, pn, ps))), cb);
    }

    public void getBangumiSections(int seasonType, Callback<List<BiliModels.BangumiSection>> cb) {
        getBangumiSections(seasonType, 1, cb);
    }

    public void getBangumiSections(int seasonType, int page,
                                   Callback<List<BiliModels.BangumiSection>> cb) {
        final int st = (seasonType == 1 || seasonType == 2 || seasonType == 3
                || seasonType == 4 || seasonType == 5 || seasonType == 7) ? seasonType : 1;
        final int p = Math.max(1, page);
        runAsync(() -> parseBangumiSections(
                (JSONArray) unwrapData(BiliNative.nativeGetBangumiSections(st, p))), cb);
    }

    public void getSplashBundle(int width, int height, Callback<BiliModels.SplashBundle> cb) {
        final int w = width > 0 ? width : 1080;
        final int h = height > 0 ? height : 2400;
        runAsync(() -> {
            try {
                Object data = unwrapData(BiliNative.nativeGetSplashList(w, h));
                if (data instanceof JSONObject) {
                    return parseSplashBundle((JSONObject) data);
                }
                return new BiliModels.SplashBundle();
            } catch (UnsatisfiedLinkError e) {
                // Safe degradation when running against an older prebuilt libbili_core.so.
                return new BiliModels.SplashBundle();
            }
        }, cb);
    }

    static BiliModels.SplashItem parseSplashItem(JSONObject o) {
        if (o == null) return null;
        BiliModels.SplashItem it = new BiliModels.SplashItem();
        it.id = o.optLong("id", 0L);
        it.title = o.optString("title", "");
        it.thumb = o.optString("thumb", "");
        it.logoUrl = o.optString("logo_url", "");
        it.mode = o.optString("mode", "");
        it.source = o.optString("source", "brand");
        it.beginTime = o.optLong("begin_time", 0L);
        it.endTime = o.optLong("end_time", 0L);
        it.duration = o.optInt("duration", 3);
        if (!o.isNull("probability") && o.has("probability")) {
            double p = o.optDouble("probability", Double.NaN);
            if (!Double.isNaN(p) && Double.isFinite(p)) {
                it.probability = p;
            }
        }
        it.uri = o.optString("uri", "");
        it.isEasterEgg = o.optBoolean("is_easter_egg", false);
        return it;
    }

    public static BiliModels.SplashBundle parseSplashBundle(JSONObject obj) {
        BiliModels.SplashBundle b = new BiliModels.SplashBundle();
        if (obj == null) return b;
        b.pullInterval = obj.optLong("pull_interval", 0L);
        JSONArray arr = obj.optJSONArray("items");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                BiliModels.SplashItem it = parseSplashItem(arr.optJSONObject(i));
                if (it != null && it.id > 0 && !it.thumb.isEmpty()) {
                    b.items.add(it);
                }
            }
        }
        JSONObject egg = obj.optJSONObject("selected_easter_egg");
        if (egg != null) {
            BiliModels.SplashItem it = parseSplashItem(egg);
            if (it != null && it.id > 0 && !it.thumb.isEmpty()) {
                b.selectedEasterEgg = it;
            }
        }
        return b;
    }

    public void getBangumiDetail(long seasonId, long epId, Callback<BiliModels.BangumiDetail> cb) {
        runAsync(() -> parseBangumiDetail((JSONObject) unwrapData(
                BiliNative.nativeGetBangumiDetail(seasonId, epId))), cb);
    }

    private BiliModels.BangumiDetail parseBangumiDetail(JSONObject obj) {
        BiliModels.BangumiDetail d = new BiliModels.BangumiDetail();
        if (obj == null) return d;
        d.seasonId = obj.optLong("season_id"); d.title = obj.optString("title");
        d.cover = obj.optString("cover"); d.evaluate = obj.optString("evaluate");
        d.indexShow = obj.optString("index_show");
        JSONArray eps = obj.optJSONArray("episodes");
        if (eps != null) for (int i = 0; i < eps.length(); i++) {
            JSONObject e = eps.optJSONObject(i); if (e == null) continue;
            BiliModels.BangumiEpisode ep = new BiliModels.BangumiEpisode();
            ep.epId = e.optLong("ep_id"); ep.bvid = e.optString("bvid");
            ep.cid = e.optLong("cid"); ep.title = e.optString("title");
            ep.longTitle = e.optString("long_title"); ep.badge = e.optString("badge");
            if (!ep.bvid.isEmpty()) d.episodes.add(ep);
        }
        return d;
    }

    public void resolveBangumiEp(long epId, Callback<String> cb) {
        runAsync(() -> unwrapData(BiliNative.nativeResolveBangumiEp(epId)).toString(), cb);
    }

    public void searchSuggest(String term, Callback<List<String>> cb) {
        runAsync(() -> {
            List<String> out = new ArrayList<>();
            JSONArray arr = (JSONArray) unwrapData(BiliNative.nativeSearchSuggest(term));
            if (arr != null) for (int i = 0; i < arr.length(); i++) {
                String v = arr.optString(i);
                if (v != null && !v.isEmpty()) out.add(v);
            }
            return out;
        }, cb);
    }

    public void searchVideos(String keyword, int page, Callback<List<BiliModels.VideoCard>> cb) {
        runAsync(() -> parseVideoCards((JSONArray) unwrapData(BiliNative.nativeSearchVideos(keyword, page))), cb);
    }

    public void getVideoDetail(String bvid, Callback<BiliModels.VideoDetail> cb) {
        runAsync(() -> parseVideoDetail((JSONObject) unwrapData(BiliNative.nativeGetVideoDetail(bvid))), cb);
    }

    public void getRelatedVideos(String bvid, Callback<List<BiliModels.VideoCard>> cb) {
        runAsync(() -> parseVideoCards((JSONArray) unwrapData(BiliNative.nativeGetRelatedVideos(bvid))), cb);
    }

    public void getPlayUrl(String bvid, long cid, int qn, Callback<BiliModels.PlayStreamInfo> cb) {
        runAsync(() -> {
            flushPendingRoamingConfig();
            return parsePlayStream((JSONObject) unwrapData(BiliNative.nativeGetPlayUrl(bvid, cid, qn)));
        }, cb);
    }

    public void getPgcPlayUrl(String bvid, long cid, long epId, long seasonId, int qn, Callback<BiliModels.PlayStreamInfo> cb) {
        runAsync(() -> {
            flushPendingRoamingConfig();
            return parsePlayStream((JSONObject) unwrapData(
                    BiliNative.nativeGetPgcPlayUrl(bvid != null ? bvid : "", cid, epId, seasonId, qn)));
        }, cb);
    }

    public void getPlayUrlMp4(String bvid, long cid, int qn, Callback<String> cb) {
        runAsync(() -> unwrapData(BiliNative.nativeGetPlayUrlMp4(bvid, cid, qn)).toString(), cb);
    }

    public void getDanmaku(long aid, long cid, long segmentIndex, Callback<List<BiliModels.DanmakuItem>> cb) {
        getDanmaku(aid, cid, segmentIndex, "{}", cb);
    }

    public void getDanmaku(long aid, long cid, long segmentIndex, String filterJson,
                           Callback<List<BiliModels.DanmakuItem>> cb) {
        final String safeFilter = (filterJson == null || filterJson.trim().isEmpty()) ? "{}" : filterJson;
        runAsync(() -> parseDanmaku((JSONArray) unwrapData(BiliNative.nativeGetDanmaku(aid, cid, segmentIndex, safeFilter))), cb);
    }
    public void getDmMask(String bvid, long cid, Callback<BiliModels.DmMaskInfo> cb) {
        runAsync(() -> {
            Object data = unwrapData(BiliNative.nativeGetDmMask(bvid, cid));
            if (!(data instanceof JSONObject)) return null;
            JSONObject o = (JSONObject) data;
            BiliModels.DmMaskInfo info = new BiliModels.DmMaskInfo();
            info.maskUrl = o.optString("mask_url", "");
            info.fps = o.optInt("fps", 30);
            return info.maskUrl.isEmpty() ? null : info;
        }, cb);
    }
    public void getDmMaskSegment(String maskUrl, long segmentIndex, Callback<java.util.List<BiliModels.DmMaskFrame>> cb) {
        runAsync(() -> {
            JSONArray arr = (JSONArray) unwrapData(BiliNative.nativeGetDmMaskSegment(maskUrl, segmentIndex));
            java.util.List<BiliModels.DmMaskFrame> out = new java.util.ArrayList<>();
            if (arr != null) for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                BiliModels.DmMaskFrame f = new BiliModels.DmMaskFrame();
                f.timeMs = o.optLong("time_ms", 0);
                f.path = o.optString("path", "");
                out.add(f);
            }
            return out;
        }, cb);
    }

    public void getSubtitleList(String bvid, long cid, Callback<BiliModels.SubtitleListResponse> cb) {
        final String safeBvid = bvid != null ? bvid : "";
        runAsync(() -> parseSubtitleList((JSONObject) unwrapData(BiliNative.nativeGetSubtitleList(safeBvid, cid))), cb);
    }

    public void fetchSubtitleCues(String subtitleUrl, boolean convertToSimplified,
                                  Callback<List<BiliModels.SubtitleCue>> cb) {
        final String safeUrl = subtitleUrl != null ? subtitleUrl : "";
        runAsync(() -> parseSubtitleCues((JSONArray) unwrapData(
                BiliNative.nativeFetchSubtitleCues(safeUrl, convertToSimplified))), cb);
    }

    public void parseSubtitleContent(String rawContent, boolean convertToSimplified,
                                     Callback<List<BiliModels.SubtitleCue>> cb) {
        final String safeRaw = rawContent != null ? rawContent : "";
        runAsync(() -> parseSubtitleCues((JSONArray) unwrapData(
                BiliNative.nativeParseSubtitleContent(safeRaw, convertToSimplified))), cb);
    }

    public void getReplies(long aid, String nextOffset, Callback<BiliModels.ReplyPage> cb) {
        getReplies(aid, nextOffset, 3, cb);
    }

    public void getReplies(long aid, String nextOffset, int mode, Callback<BiliModels.ReplyPage> cb) {
        final String off = nextOffset != null ? nextOffset : "";
        runAsync(() -> parseReplyPage((JSONObject) unwrapData(BiliNative.nativeGetRepliesSorted(aid, off, mode))), cb);
    }

    public void getHistory(int ps, Callback<List<BiliModels.VideoCard>> cb) {
        runAsync(() -> parseVideoCards((JSONArray) unwrapData(BiliNative.nativeGetHistory(ps))), cb);
    }

    public void getHistoryPaged(long max, long viewAt, int ps, Callback<BiliModels.HistoryPage> cb) {
        runAsync(() -> {
            BiliModels.HistoryPage page = new BiliModels.HistoryPage();
            try {
                JSONObject o = (JSONObject) unwrapData(BiliNative.nativeGetHistoryPaged(max, viewAt, ps));
                if (o != null) {
                    JSONArray arr = o.optJSONArray("items");
                    if (arr != null) page.items.addAll(parseVideoCards(arr));
                    page.nextMax = o.optLong("next_max", 0);
                    page.nextViewAt = o.optLong("next_view_at", 0);
                    page.hasMore = o.optBoolean("has_more", false);
                }
            } catch (UnsatisfiedLinkError e) {
                if (max == 0L) {
                    JSONArray arr = (JSONArray) unwrapData(BiliNative.nativeGetHistory(ps));
                    if (arr != null) page.items.addAll(parseVideoCards(arr));
                }
                page.hasMore = false;
            }
            return page;
        }, cb);
    }

    public void getWatchLater(Callback<List<BiliModels.VideoCard>> cb) {
        runAsync(() -> parseVideoCards((JSONArray) unwrapData(BiliNative.nativeGetWatchLater())), cb);
    }

    public void getFavFolders(long mid, Callback<List<BiliModels.FavFolder>> cb) {
        runAsync(() -> parseFavFolders((JSONArray) unwrapData(BiliNative.nativeGetFavFolders(mid))), cb);
    }

    public void getFavResources(long mediaId, int pn, int ps, Callback<List<BiliModels.VideoCard>> cb) {
        runAsync(() -> parseVideoCards((JSONArray) unwrapData(BiliNative.nativeGetFavResources(mediaId, pn, ps))), cb);
    }

    /** Video-only dynamic feed (TV grid keeps its existing behaviour). */
    public void getDynamicFeed(String offset, Callback<BiliModels.DynamicFeedPage> cb) {
        getDynamicFeed(offset, "video", cb);
    }

    /** Dynamic feed by official type: all/video/pgc/article (UP = all + client filter). */
    public void getDynamicFeed(String offset, String feedType, Callback<BiliModels.DynamicFeedPage> cb) {
        final String off = offset != null ? offset : "";
        final String type = feedType != null ? feedType : "all";
        runAsync(() -> parseDynamicFeedPage(
                (JSONObject) unwrapData(BiliNative.nativeGetDynamicFeed(off, type))), cb);
    }

    /** Publish a 图文/文字 dynamic; picsJson=[{url,width,height,size_kb}], atJson=[{name,uid}]. */
    public void publishDynamic(String title, String text, String picsJson,
                               boolean closeComment, boolean onlyFans, long timerPubTime,
                               long voteId, String voteTitle, String atJson,
                               Callback<String> cb) {
        runAsyncNoRetry(() -> String.valueOf(unwrapData(BiliNative.nativePublishDynamic(
                title != null ? title : "", text != null ? text : "",
                picsJson != null ? picsJson : "[]", closeComment, onlyFans, timerPubTime,
                voteId, voteTitle != null ? voteTitle : "",
                atJson != null ? atJson : "[]"))), cb);
    }

    /** Create a text vote to attach to a dynamic; returns vote_id. */
    public void createVote(String title, java.util.List<String> options, Callback<Long> cb) {
        runAsyncNoRetry(() -> {
            org.json.JSONArray arr = new org.json.JSONArray();
            for (String o : options) arr.put(o);
            Object data = unwrapData(BiliNative.nativeCreateVote(title, arr.toString()));
            return data instanceof Number ? ((Number) data).longValue() : 0L;
        }, cb);
    }

    public void getDynamicDetail(String idStr, Callback<BiliModels.DynamicItem> cb) {
        runAsync(() -> parseDynamicItem(
                (JSONObject) unwrapData(BiliNative.nativeGetDynamicDetail(idStr))), cb);
    }

    public void getArticleDetail(long id, Callback<BiliModels.ArticleDetail> cb) {
        runAsync(() -> parseArticleDetail(
                (JSONObject) unwrapData(BiliNative.nativeGetArticleDetail(id))), cb);
    }

    private static BiliModels.ArticleDetail parseArticleDetail(JSONObject o) {
        BiliModels.ArticleDetail a = new BiliModels.ArticleDetail();
        a.id = o.optLong("id");
        a.title = o.optString("title", "");
        a.summary = o.optString("summary", "");
        a.cover = o.optString("cover", "");
        a.authorName = o.optString("author_name", "");
        a.authorMid = o.optLong("author_mid");
        a.authorFace = o.optString("author_face", "");
        a.view = o.optLong("view");
        a.reply = o.optLong("reply");
        a.like = o.optLong("like");
        JSONArray nodes = o.optJSONArray("nodes");
        if (nodes != null) {
            for (int i = 0; i < nodes.length(); i++) {
                JSONObject n = nodes.optJSONObject(i);
                if (n == null) continue;
                BiliModels.ArticleNode node = new BiliModels.ArticleNode();
                node.kind = n.optString("kind", "paragraph");
                node.text = n.optString("text", "");
                node.url = n.optString("url", "");
                node.level = n.optInt("level");
                a.nodes.add(node);
            }
        }
        return a;
    }

    /** Replies for any thread: type 1=video, 12=article, 17=dynamic/opus. */
    public void getRepliesTyped(long oid, int replyType, String nextOffset, int mode,
                                Callback<BiliModels.ReplyPage> cb) {
        final String off = nextOffset != null ? nextOffset : "";
        runAsync(() -> parseReplyPage((JSONObject) unwrapData(
                BiliNative.nativeGetRepliesTyped(oid, replyType, off, mode))), cb);
    }

    public void getSubRepliesTyped(long oid, int replyType, long root, int pn, int ps,
                                   Callback<BiliModels.ReplyPage> cb) {
        runAsync(() -> parseReplyPage((JSONObject) unwrapData(
                BiliNative.nativeGetSubRepliesTyped(oid, replyType, root, pn, ps))), cb);
    }

    public void postReplyTyped(long oid, int replyType, String message, long root, long parent,
                               java.util.List<BiliModels.ReplyPicture> pictures,
                               Callback<Boolean> cb) {
        final String picsJson = picturesToJson(pictures);
        runAsyncNoRetry(() -> Boolean.TRUE.equals(unwrapData(
                BiliNative.nativePostReplyTyped(oid, replyType, message, root, parent, picsJson))), cb);
    }

    /** Upload one picture for a picture comment; returns hosted picture. */
    public void uploadReplyImage(byte[] bytes, String filename, String mime,
                                 Callback<BiliModels.ReplyPicture> cb) {
        runAsyncNoRetry(() -> parseReplyPicture(
                (JSONObject) unwrapData(BiliNative.nativeUploadReplyImage(bytes, filename, mime))), cb);
    }

    private static String picturesToJson(java.util.List<BiliModels.ReplyPicture> pictures) {
        if (pictures == null || pictures.isEmpty()) return "[]";
        JSONArray arr = new JSONArray();
        for (BiliModels.ReplyPicture pic : pictures) {
            JSONObject o = new JSONObject();
            try {
                o.put("url", pic.url);
                o.put("width", pic.width);
                o.put("height", pic.height);
                o.put("size_kb", pic.sizeKb);
            } catch (Exception ignored) {
            }
            arr.put(o);
        }
        return arr.toString();
    }

    private static BiliModels.ReplyPicture parseReplyPicture(JSONObject o) {
        BiliModels.ReplyPicture pic = new BiliModels.ReplyPicture();
        if (o == null) return pic;
        pic.url = o.optString("url", "");
        pic.width = o.optInt("width", 0);
        pic.height = o.optInt("height", 0);
        pic.sizeKb = o.optLong("size_kb", 0);
        return pic;
    }

    private static void parseSegments(JSONArray arr, java.util.List<BiliModels.RichSegment> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            BiliModels.RichSegment seg = new BiliModels.RichSegment();
            seg.kind = o.optString("kind", "text");
            seg.text = o.optString("text", "");
            seg.url = o.optString("url", "");
            seg.size = o.optInt("size", 1);
            seg.rid = o.optLong("rid");
            seg.jumpUrl = o.optString("jump_url", "");
            seg.price = o.optString("price", "");
            out.add(seg);
        }
    }

    public void getLiveRooms(int page, int pageSize, Callback<List<BiliModels.LiveRoomCard>> cb) {
        runAsync(() -> parseLiveRooms((JSONArray) unwrapData(BiliNative.nativeGetLiveRooms(page, pageSize))), cb);
    }

    public void getLivePlayUrl(long roomId, int qn, Callback<BiliModels.LiveStreamInfo> cb) {
        runAsync(() -> parseLiveStream((JSONObject) unwrapData(BiliNative.nativeGetLivePlayUrl(roomId, qn))), cb);
    }

    public void getLiveRoomInfo(long roomId, Callback<BiliModels.LiveRoomInfo> cb) {
        runAsync(() -> parseLiveRoomInfo((JSONObject) unwrapData(BiliNative.nativeGetLiveRoomInfo(roomId))), cb);
    }

    public void getLiveDanmuInfo(long roomId, Callback<BiliModels.LiveDanmuInfo> cb) {
        runAsync(() -> parseLiveDanmuInfo((JSONObject) unwrapData(BiliNative.nativeGetLiveDanmuInfo(roomId))), cb);
    }

    public void getLiveDanmakuHistory(long roomId, Callback<List<BiliModels.LiveDanmakuMsg>> cb) {
        runAsync(() -> parseLiveDanmakuList((JSONArray) unwrapData(BiliNative.nativeGetLiveDanmakuHistory(roomId))), cb);
    }

    /** Rust-parsed live WS event; null = dropped (paid/commerce/unknown). */
    public static BiliModels.LiveDanmakuMsg parseLiveDanmakuEvent(String rawJson) {
        try {
            Object data = unwrapData(BiliNative.nativeParseLiveDanmakuEvent(rawJson));
            if (!(data instanceof JSONObject)) return null;
            JSONArray wrap = new JSONArray();
            wrap.put((JSONObject) data);
            List<BiliModels.LiveDanmakuMsg> list = parseLiveDanmakuList(wrap);
            return list.isEmpty() ? null : list.get(0);
        } catch (Exception e) {
            return null;
        }
    }

    public void sendLiveDanmaku(long roomId, String msg, Callback<Boolean> cb) {
        runAsyncNoRetry(() -> Boolean.TRUE.equals(unwrapData(BiliNative.nativeSendLiveDanmaku(roomId, msg))), cb);
    }

    public void likeVideo(String bvid, boolean like, Callback<Boolean> cb) {
        runAsyncNoRetry(() -> Boolean.TRUE.equals(unwrapData(BiliNative.nativeLikeVideo(bvid, like))), cb);
    }

    public void coinVideo(String bvid, int multiply, boolean selectLike, Callback<Boolean> cb) {
        runAsyncNoRetry(() -> Boolean.TRUE.equals(unwrapData(BiliNative.nativeCoinVideo(bvid, multiply, selectLike))), cb);
    }

    public void favoriteVideo(long aid, String addMediaIds, String delMediaIds, Callback<Boolean> cb) {
        final String add = addMediaIds != null ? addMediaIds : "";
        final String del = delMediaIds != null ? delMediaIds : "";
        runAsyncNoRetry(() -> Boolean.TRUE.equals(unwrapData(BiliNative.nativeFavoriteVideo(aid, add, del))), cb);
    }

    public void addWatchLater(String bvid, Callback<Boolean> cb) {
        runAsyncNoRetry(() -> Boolean.TRUE.equals(unwrapData(BiliNative.nativeAddWatchLater(bvid))), cb);
    }

    public void tripleVideo(String bvid, Callback<Boolean> cb) {
        runAsyncNoRetry(() -> Boolean.TRUE.equals(unwrapData(BiliNative.nativeTripleVideo(bvid))), cb);
    }

    public void shareVideo(String bvid, Callback<Boolean> cb) {
        runAsyncNoRetry(() -> Boolean.TRUE.equals(unwrapData(BiliNative.nativeShareVideo(bvid))), cb);
    }

    public void likeReply(long aid, long rpid, boolean like, Callback<Boolean> cb) {
        runAsyncNoRetry(() -> Boolean.TRUE.equals(unwrapData(BiliNative.nativeLikeReply(aid, rpid, like))), cb);
    }

    public void sendDanmaku(String bvid, long cid, String msg, long progressMs, int mode, int color, Callback<Boolean> cb) {
        runAsyncNoRetry(() -> Boolean.TRUE.equals(unwrapData(BiliNative.nativeSendDanmaku(bvid, cid, msg, progressMs, mode, color))), cb);
    }

    public void postReply(long aid, String message, long root, long parent, Callback<Boolean> cb) {
        runAsyncNoRetry(() -> Boolean.TRUE.equals(unwrapData(BiliNative.nativePostReply(aid, message, root, parent))), cb);
    }

    public void getMessageFeed(String kind, Callback<List<BiliModels.MessageItem>> cb) {
        runAsync(() -> parseMessageItems((JSONArray) unwrapData(BiliNative.nativeGetMessageFeed(kind))), cb);
    }

    public void getMessageFeedPaged(String kind, long cursorId, long cursorTime, int page, int ps,
                                    Callback<BiliModels.MessageFeedPage> cb) {
        runAsync(() -> {
            BiliModels.MessageFeedPage res = new BiliModels.MessageFeedPage();
            try {
                JSONObject o = (JSONObject) unwrapData(BiliNative.nativeGetMessageFeedPaged(kind, cursorId, cursorTime, page, ps));
                if (o != null) {
                    JSONArray arr = o.optJSONArray("items");
                    if (arr != null) res.items.addAll(parseMessageItems(arr));
                    res.cursorId = o.optLong("cursor_id", 0);
                    res.cursorTime = o.optLong("cursor_time", 0);
                    res.nextPage = o.optInt("next_page", page + 1);
                    res.isEnd = o.optBoolean("is_end", true);
                } else {
                    res.isEnd = true;
                }
            } catch (UnsatisfiedLinkError e) {
                if (cursorId == 0L && page <= 1) {
                    JSONArray arr = (JSONArray) unwrapData(BiliNative.nativeGetMessageFeed(kind));
                    if (arr != null) res.items.addAll(parseMessageItems(arr));
                }
                res.isEnd = true;
            }
            return res;
        }, cb);
    }

    public void getMessageSessions(Callback<List<BiliModels.MessageSession>> cb) {
        runAsync(() -> parseMessageSessions((JSONArray) unwrapData(BiliNative.nativeGetMessageSessions())), cb);
    }

    public void getMessageSessionsPaged(long endTs, int size,
                                        Callback<BiliModels.MessageSessionPage> cb) {
        runAsync(() -> {
            BiliModels.MessageSessionPage res = new BiliModels.MessageSessionPage();
            try {
                JSONObject o = (JSONObject) unwrapData(BiliNative.nativeGetMessageSessionsPaged(endTs, size));
                if (o != null) {
                    JSONArray arr = o.optJSONArray("items");
                    if (arr != null) res.items.addAll(parseMessageSessions(arr));
                    res.nextEndTs = o.optLong("next_end_ts", 0);
                    res.hasMore = o.optBoolean("has_more", false);
                }
            } catch (UnsatisfiedLinkError e) {
                if (endTs == 0L) {
                    JSONArray arr = (JSONArray) unwrapData(BiliNative.nativeGetMessageSessions());
                    if (arr != null) res.items.addAll(parseMessageSessions(arr));
                }
                res.hasMore = false;
            }
            return res;
        }, cb);
    }

    public void getSessionMsgs(long talkerId, long sessionType, long endSeqno,
                               Callback<List<BiliModels.PrivateMessage>> cb) {
        runAsync(() -> parsePrivateMessages((JSONArray) unwrapData(
                BiliNative.nativeGetSessionMsgs(talkerId, sessionType, endSeqno))), cb);
    }

    public void sendPrivateMessage(long receiverId, long receiverType, String text,
                                   Callback<Boolean> cb) {
        runAsyncNoRetry(() -> Boolean.TRUE.equals(unwrapData(
                BiliNative.nativeSendPrivateMessage(receiverId, receiverType, text))), cb);
    }

    public void searchVideosOrdered(String keyword, int page, String order, Callback<List<BiliModels.VideoCard>> cb) {
        runAsync(() -> parseVideoCards((JSONArray) unwrapData(BiliNative.nativeSearchVideosOrdered(keyword, page, order))), cb);
    }

    public void getHotSearch(Callback<List<BiliModels.HotSearchItem>> cb) {
        runAsync(() -> parseHotSearch((JSONArray) unwrapData(BiliNative.nativeGetHotSearch())), cb);
    }

    public void getSubReplies(long aid, long root, int pn, int ps, Callback<BiliModels.ReplyPage> cb) {
        runAsync(() -> parseReplyPage((JSONObject) unwrapData(BiliNative.nativeGetSubReplies(aid, root, pn, ps))), cb);
    }

    public void getUserCard(long mid, Callback<BiliModels.UserCardInfo> cb) {
        runAsync(() -> parseUserCard((JSONObject) unwrapData(BiliNative.nativeGetUserCard(mid))), cb);
    }

    public void getUserVideos(long mid, int pn, int ps, Callback<List<BiliModels.VideoCard>> cb) {
        runAsync(() -> parseVideoCards((JSONArray) unwrapData(BiliNative.nativeGetUserVideos(mid, pn, ps))), cb);
    }

    /** Authoritative follow state (x/relation attribute 2/6). */
    public void getRelation(long fid, Callback<Boolean> cb) {
        runAsync(() -> {
            JSONObject o = (JSONObject) unwrapData(BiliNative.nativeGetRelation(fid));
            return o != null && o.optBoolean("following", false);
        }, cb);
    }

    public void modifyRelation(long fid, int act, Callback<Boolean> cb) {
        runAsyncNoRetry(() -> Boolean.TRUE.equals(unwrapData(BiliNative.nativeModifyRelation(fid, act))), cb);
    }

    public void getRelations(long mid, String kind, int pn, int ps, Callback<List<BiliModels.RelationUser>> cb) {
        runAsync(() -> parseRelationUsers((JSONArray) unwrapData(BiliNative.nativeGetRelations(mid, kind, pn, ps))), cb);
    }

    public void getUnreadCount(Callback<BiliModels.UnreadCount> cb) {
        runAsync(() -> parseUnreadCount((JSONObject) unwrapData(BiliNative.nativeGetUnreadCount())), cb);
    }

    public void deleteHistory(long aid, Callback<Boolean> cb) {
        runAsyncNoRetry(() -> Boolean.TRUE.equals(unwrapData(BiliNative.nativeDeleteHistory(aid))), cb);
    }

    public void removeWatchLater(long aid, Callback<Boolean> cb) {
        runAsyncNoRetry(() -> Boolean.TRUE.equals(unwrapData(BiliNative.nativeRemoveWatchLater(aid))), cb);
    }

    public void reportHeartbeat(long aid, long cid, long playedTimeSec) {
        executor.execute(() -> {
            try {
                BiliNative.nativeReportHeartbeat(aid, cid, playedTimeSec);
            } catch (Throwable ignored) {}
        });
    }

    public void getSponsorSegments(String bvid, Callback<List<BiliModels.SponsorSegment>> cb) {
        runAsync(() -> parseSponsors((JSONArray) unwrapData(BiliNative.nativeGetSponsorSegments(bvid))), cb);
    }

    public void qrGenerate(String flavor, Callback<BiliModels.QrCodeInfo> cb) {
        runAsyncNoRetry(() -> {
            try {
                JSONObject obj = (JSONObject) unwrapData(BiliNative.nativeQrGenerate(flavor));
                BiliModels.QrCodeInfo info = new BiliModels.QrCodeInfo();
                info.url = obj.optString("url", "");
                info.qrcodeKey = obj.optString("qrcode_key", "");
                info.authCode = obj.optString("auth_code", "");
                info.flavor = obj.optString("flavor", flavor);
                AuthDiagnostics.logQrGenerate(info.flavor, true, null);
                return info;
            } catch (Exception e) {
                AuthDiagnostics.logQrGenerate(flavor, false, e.getMessage());
                throw e;
            }
        }, cb);
    }

    public void qrPoll(String qrcodeKey, String flavor, Callback<BiliModels.QrPollResult> cb) {
        runAsyncNoRetry(() -> {
            try {
                JSONObject obj = (JSONObject) unwrapData(BiliNative.nativeQrPoll(qrcodeKey, flavor));
                BiliModels.QrPollResult res = new BiliModels.QrPollResult();
                res.code = obj.optLong("code", -1);
                res.message = obj.optString("message", "");
                res.loggedIn = obj.optBoolean("logged_in", false);
                JSONObject sObj = obj.optJSONObject("session");
                if (sObj != null) {
                    res.session = parseSession(sObj);
                    saveSession(res.session);
                }
                AuthDiagnostics.logQrPoll(flavor, res.code, res.loggedIn);
                return res;
            } catch (Exception e) {
                AuthDiagnostics.logQrPollError(flavor, e.getMessage());
                throw e;
            }
        }, cb);
    }

    public void qrRenderMatrix(String content, Callback<BiliModels.QrMatrix> cb) {
        runAsync(() -> {
            JSONObject obj = (JSONObject) unwrapData(BiliNative.nativeQrRenderMatrix(content));
            BiliModels.QrMatrix m = new BiliModels.QrMatrix();
            m.size = obj.optInt("size", 0);
            m.modules = obj.optString("modules", "");
            return m;
        }, cb);
    }

    public void castDiscover(int timeoutMs, Callback<List<BiliModels.CastDevice>> cb) {
        runAsync(() -> {
            JSONArray arr = (JSONArray) unwrapData(BiliNative.nativeCastDiscover(timeoutMs));
            List<BiliModels.CastDevice> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                BiliModels.CastDevice d = new BiliModels.CastDevice();
                d.id = o.optString("id");
                d.name = o.optString("name");
                d.host = o.optString("host");
                d.port = o.optInt("port");
                d.protocol = o.optString("protocol", "bilicast");
                d.controlUrl = o.optString("control_url");
                d.pinRequired = o.optBoolean("pin_required", false);
                out.add(d);
            }
            return out;
        }, cb);
    }

    public void castSendCommand(String host, int port, BiliModels.CastCommand cmd, Callback<String> cb) {
        // Protocol struct is assembled in Rust (bili-jni/bili-cast); Java only
        // forwards the typed fields the UI collected.
        runAsyncNoRetry(() -> unwrapData(BiliNative.nativeCastSendCommand(host, port, cmd.cmd,
                cmd.bvid, cmd.cid, cmd.title, cmd.posMs, cmd.qn, cmd.danmaku,
                cmd.speed, cmd.volume, cmd.pin)).toString(), cb);
    }

    public void castSendDlna(String controlUrl, String mediaUrl, String title, Callback<Boolean> cb) {
        runAsyncNoRetry(() -> {
            unwrapData(BiliNative.nativeCastSendDlna(controlUrl, mediaUrl, title));
            return true;
        }, cb);
    }

    public void castGetStatus(String host, int port, Callback<BiliModels.TvPlaybackStatus> cb) {
        runAsync(() -> {
            JSONObject o = (JSONObject) unwrapData(BiliNative.nativeCastGetStatus(host, port));
            BiliModels.TvPlaybackStatus st = new BiliModels.TvPlaybackStatus();
            st.playing = o.optBoolean("playing", false);
            st.bvid = o.optString("bvid", "");
            st.title = o.optString("title", "");
            st.posMs = o.optLong("pos_ms", 0);
            st.durationMs = o.optLong("duration_ms", 0);
            st.danmakuEnabled = o.optBoolean("danmaku_enabled", true);
            st.qn = o.optInt("qn", 80);
            st.speed = (float) o.optDouble("speed", 1.0);
            st.volume = o.optInt("volume", -1);
            st.live = o.optBoolean("live", false);
            return st;
        }, cb);
    }

    public void tvReceiverStart(String deviceName, String pin, int port, Callback<Integer> cb) {
        runAsyncNoRetry(() -> ((Number) unwrapData(BiliNative.nativeTvReceiverStart(deviceName, pin, port))).intValue(), cb);
    }

    public void tvReceiverStop() {
        executor.execute(BiliNative::nativeTvReceiverStop);
    }

    public void tvReceiverPollCommand(Callback<BiliModels.CastCommand> cb) {
        runAsyncNoRetry(() -> parseCastCommandEnvelope(BiliNative.nativeTvReceiverPollCommand()), cb);
    }

    /**
     * Blocks on the Rust Notify condition until a remote command arrives or timeoutMs elapses.
     * Call from a dedicated daemon thread (never the shared UI/network executor).
     */
    public BiliModels.CastCommand tvReceiverWaitCommandBlocking(int timeoutMs) {
        try {
            return parseCastCommandEnvelope(BiliNative.nativeTvReceiverWaitCommand(timeoutMs));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static BiliModels.CastCommand parseCastCommandEnvelope(String rawJson) throws Exception {
        Object data = unwrapData(rawJson);
        if (data == null || data == JSONObject.NULL) return null;
        JSONObject o = (JSONObject) data;
        BiliModels.CastCommand cmd = new BiliModels.CastCommand();
        cmd.cmd = o.optString("cmd");
        cmd.bvid = o.optString("bvid");
        cmd.cid = o.optLong("cid");
        cmd.title = o.optString("title");
        cmd.posMs = o.optLong("pos_ms");
        cmd.qn = o.optInt("qn", 80);
        cmd.danmaku = o.optBoolean("danmaku", true);
        cmd.speed = (float) o.optDouble("speed", 1.0);
        cmd.volume = o.optInt("volume", -1);
        return cmd;
    }

    public void tvReceiverUpdateStatus(BiliModels.TvPlaybackStatus st) {
        executor.execute(() -> BiliNative.nativeTvReceiverUpdateStatus(st.playing, st.bvid,
                st.title, st.posMs, st.durationMs, st.danmakuEnabled, st.qn,
                st.speed, st.volume, st.live));
    }

    public void refreshProfile(Callback<BiliModels.AccountSession> cb) {
        final long startEpoch = sessionEpoch.get();
        runAsync(() -> {
            JSONObject o = (JSONObject) unwrapData(BiliNative.nativeRefreshProfile());
            BiliModels.AccountSession s = parseSession(o);
            final String jsonToApply;
            final long myEpoch;
            synchronized (sessionPrefsLock) {
                if (sessionEpoch.get() != startEpoch) {
                    return s;
                }
                BiliModels.AccountSession saved = getSavedSession();
                if (saved != null && saved.mid > 0 && (s.mid <= 0 || s.mid == saved.mid)) {
                    // Partial nav/stat failure must never erase known
                    // profile data (LV6 -> LV0, stats vanishing).
                    if (s.mid <= 0) s.mid = saved.mid;
                    if (s.uname == null || s.uname.isEmpty()) s.uname = saved.uname;
                    if (s.face == null || s.face.isEmpty()) s.face = saved.face;
                    if (s.sessdata == null || s.sessdata.isEmpty()) s.sessdata = saved.sessdata;
                    if (s.biliJct == null || s.biliJct.isEmpty()) s.biliJct = saved.biliJct;
                    if (s.dedeUserid == null || s.dedeUserid.isEmpty()) s.dedeUserid = saved.dedeUserid;
                    if (s.buvid3 == null || s.buvid3.isEmpty()) s.buvid3 = saved.buvid3;
                    if (s.level <= 0) s.level = saved.level;
                    if (s.coins <= 0) s.coins = saved.coins;
                    if (s.currentExp <= 0) s.currentExp = saved.currentExp;
                    if (s.nextExp <= 0) s.nextExp = saved.nextExp;
                    if (s.dynamicCount <= 0) s.dynamicCount = saved.dynamicCount;
                    if (s.following <= 0) s.following = saved.following;
                    if (s.follower <= 0) s.follower = saved.follower;
                    if (s.bcoin <= 0) s.bcoin = saved.bcoin;
                    s.seniorMember = s.seniorMember || saved.seniorMember;
                    preserveSessionFlavorAndTokens(s, saved);
                }
                if (s.mid > 0 && !s.sessdata.isEmpty()) {
                    jsonToApply = persistSessionToPrefs(s);
                    myEpoch = jsonToApply != null ? sessionEpoch.incrementAndGet() : -1L;
                } else {
                    jsonToApply = null;
                    myEpoch = -1L;
                }
            }
            if (jsonToApply != null) {
                executor.execute(() -> applyNativeSessionIfLatest(jsonToApply, myEpoch));
            }
            return s;
        }, cb);
    }

    public void loginWithCookies(String sessdata, String biliJct, String dedeUserId, Callback<BiliModels.AccountSession> cb) {
        runAsyncNoRetry(() -> {
            BiliModels.AccountSession s = new BiliModels.AccountSession();
            s.sessdata = sessdata != null ? sessdata : "";
            s.biliJct = biliJct != null ? biliJct : "";
            s.dedeUserid = dedeUserId != null ? dedeUserId : "";
            try { s.mid = Long.parseLong(s.dedeUserid); } catch (Exception ignored) {}
            final String initialJson;
            final long epoch1;
            synchronized (sessionPrefsLock) {
                initialJson = persistSessionToPrefs(s);
                epoch1 = initialJson != null ? sessionEpoch.incrementAndGet() : -1L;
            }
            if (initialJson != null) {
                applyNativeSessionIfLatest(initialJson, epoch1);
            }
            JSONObject o = (JSONObject) unwrapData(BiliNative.nativeRefreshProfile());
            BiliModels.AccountSession full = parseSession(o);
            if (full.mid > 0) {
                final String fullJson;
                final long epoch2;
                synchronized (sessionPrefsLock) {
                    fullJson = persistSessionToPrefs(full);
                    epoch2 = fullJson != null ? sessionEpoch.incrementAndGet() : -1L;
                }
                if (fullJson != null) {
                    applyNativeSessionIfLatest(fullJson, epoch2);
                }
            }
            return full;
        }, cb);
    }

    public void confirmQrLogin(String qrInput, Callback<String> cb) {
        confirmQrLogin(qrInput, false, cb);
    }

    /** publicEnv: 用户在确认页选的登录环境，真实传给 Rust 选 env_key。 */
    public void confirmQrLogin(String qrInput, boolean publicEnv, Callback<String> cb) {
        final long startEpoch = sessionEpoch.get();
        final boolean authCodePath = isAuthCodeInput(qrInput);
        runAsyncNoRetry(() -> {
            AuthDiagnostics.logRepoConfirmStart(publicEnv, authCodePath);
            String msg;
            try {
                msg = String.valueOf(unwrapData(
                        BiliNative.nativeConfirmQrLoginEnv(qrInput, publicEnv)));
                AuthDiagnostics.logRepoConfirmResult(true, publicEnv, null);
            } catch (Exception e) {
                AuthDiagnostics.logRepoConfirmResult(false, publicEnv, e.getMessage());
                throw e;
            }
            // Rust may have exchanged+persisted an app access_token
            // during authorization; pull the full session back and
            // save it so the token survives restart.
            try {
                JSONObject o = (JSONObject) unwrapData(BiliNative.nativeRefreshProfile());
                BiliModels.AccountSession full = parseSession(o);
                synchronized (sessionPrefsLock) {
                    if (sessionEpoch.get() != startEpoch) {
                        return msg;
                    }
                    BiliModels.AccountSession saved = getSavedSession();
                    if (saved != null && saved.mid > 0 && full.mid == saved.mid) {
                        preserveSessionFlavorAndTokens(full, saved);
                        if (full.sessdata == null || full.sessdata.isEmpty()) full.sessdata = saved.sessdata;
                        if (full.biliJct == null || full.biliJct.isEmpty()) full.biliJct = saved.biliJct;
                    }
                    if (full.mid > 0 && full.sessdata != null && !full.sessdata.isEmpty()) {
                        persistSessionToPrefs(full);
                    }
                }
            } catch (Exception ignored) {}
            return msg;
        }, cb);
    }

    static void preserveSessionFlavorAndTokens(
            BiliModels.AccountSession target, BiliModels.AccountSession saved) {
        if (target == null || saved == null) return;
        if (target.accessToken == null || target.accessToken.isEmpty()) target.accessToken = saved.accessToken;
        if (target.accessTokenFlavor == null || target.accessTokenFlavor.isEmpty()) target.accessTokenFlavor = saved.accessTokenFlavor;
        if (target.refreshToken == null || target.refreshToken.isEmpty()) target.refreshToken = saved.refreshToken;
        if (target.appAccessToken == null || target.appAccessToken.isEmpty()) target.appAccessToken = saved.appAccessToken;
        if (target.appRefreshToken == null || target.appRefreshToken.isEmpty()) target.appRefreshToken = saved.appRefreshToken;
        if (target.buvid == null || target.buvid.isEmpty()) target.buvid = saved.buvid;
    }

    private static boolean isAuthCodeInput(String input) {
        if (input == null || input.isEmpty()) return false;
        int q = input.indexOf('?');
        String query = q >= 0 ? input.substring(q + 1) : input;
        for (String pair : query.split("&")) {
            if (pair.startsWith("auth_code=") && pair.length() > "auth_code=".length()) {
                return true;
            }
        }
        return false;
    }

    private interface Task<T> {
        T run() throws Exception;
    }

    private <T> void runAsync(Task<T> task, Callback<T> cb) {
        runAsync(task, true, cb);
    }

    private <T> void runAsyncNoRetry(Task<T> task, Callback<T> cb) {
        runAsync(task, false, cb);
    }

    private <T> void runAsync(Task<T> task, boolean retryable, Callback<T> cb) {
        executor.execute(() -> {
            try {
                T res = null;
                int attempt = 0;
                while (true) {
                    try {
                        res = task.run();
                        break;
                    } catch (Throwable t) {
                        String msg = t.getMessage() != null ? t.getMessage() : t.toString();
                        if (retryable && attempt < 2 && isTransientNetworkError(msg)) {
                            attempt++;
                            try {
                                Thread.sleep(300L * attempt);
                            } catch (InterruptedException ie) {
                                Thread.currentThread().interrupt();
                                throw t;
                            }
                            continue;
                        }
                        throw t;
                    }
                }
                final T finalRes = res;
                mainHandler.post(() -> cb.onSuccess(finalRes));
            } catch (Throwable t) {
                String msg = t.getMessage() != null ? t.getMessage() : t.toString();
                mainHandler.post(() -> cb.onError(msg));
            }
        });
    }

    /** Retries a couple of times on transient transport/body-decode hiccups before surfacing. */
    private static boolean isTransientNetworkError(String message) {
        if (message == null) return false;
        String m = message.toLowerCase(java.util.Locale.ROOT);
        return m.contains("error decoding response body")
                || m.contains("error sending request")
                || m.contains("timed out")
                || m.contains("timeout")
                || m.contains("connection")
                || m.contains("unexpected eof")
                || m.contains("broken pipe")
                || m.contains("reset by peer")
                || m.contains("temporarily")
                || m.contains("empty native response");
    }

    private static Object unwrapData(String rawJson) throws Exception {
        if (rawJson == null || rawJson.isEmpty()) {
            throw new IllegalStateException("empty native response");
        }
        JSONObject root = new JSONObject(rawJson);
        if (!root.optBoolean("ok", false)) {
            throw new IllegalStateException(root.optString("error", "unknown native error"));
        }
        return root.opt("data");
    }

    static BiliModels.AccountSession parseSession(JSONObject o) {
        BiliModels.AccountSession s = new BiliModels.AccountSession();
        s.mid = o.optLong("mid");
        s.uname = o.optString("uname");
        s.face = o.optString("face");
        s.sessdata = o.optString("sessdata");
        s.biliJct = o.optString("bili_jct");
        s.dedeUserid = o.optString("dede_userid");
        s.buvid3 = o.optString("buvid3");
        s.level = o.optInt("level", 0);
        s.coins = o.optDouble("coins", 0.0);
        s.currentExp = o.optLong("current_exp", 0);
        s.nextExp = o.optLong("next_exp", 0);
        s.dynamicCount = o.optLong("dynamic_count", 0);
        s.following = o.optLong("following", 0);
        s.follower = o.optLong("follower", 0);
        s.bcoin = o.optDouble("bcoin", 0.0);
        s.seniorMember = o.optBoolean("senior_member", false);
        s.accessToken = o.optString("access_token");
        s.accessTokenFlavor = o.optString("access_token_flavor");
        s.refreshToken = o.optString("refresh_token");
        s.appAccessToken = o.optString("app_access_token");
        s.appRefreshToken = o.optString("app_refresh_token");
        s.buvid = o.optString("buvid");
        s.birthday = o.optString("birthday", "");
        return s;
    }

    private List<BiliModels.BangumiSection> parseBangumiSections(JSONArray arr) {
        List<BiliModels.BangumiSection> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            BiliModels.BangumiSection s = new BiliModels.BangumiSection();
            s.title = o.optString("title");
            JSONArray items = o.optJSONArray("items");
            if (items != null) for (int j = 0; j < items.length(); j++) {
                JSONObject it = items.optJSONObject(j);
                if (it == null) continue;
                BiliModels.BangumiItem b = new BiliModels.BangumiItem();
                b.seasonId = it.optLong("season_id"); b.epId = it.optLong("ep_id");
                b.title = it.optString("title"); b.cover = it.optString("cover");
                b.indexShow = it.optString("index_show"); b.score = it.optString("score");
                b.stat = it.optString("stat"); b.badge = it.optString("badge");
                s.items.add(b);
            }
            if (!s.items.isEmpty()) out.add(s);
        }
        return out;
    }

    private static List<BiliModels.VideoCard> parseVideoCards(JSONArray arr) throws Exception {
        List<BiliModels.VideoCard> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            BiliModels.VideoCard c = new BiliModels.VideoCard();
            c.bvid = o.optString("bvid");
            c.aid = o.optLong("aid");
            c.cid = o.optLong("cid");
            c.title = o.optString("title");
            c.pic = o.optString("pic");
            c.ownerName = o.optString("owner_name");
            c.ownerMid = o.optLong("owner_mid");
            c.ownerFace = o.optString("owner_face");
            c.duration = o.optLong("duration");
            c.view = o.optLong("view");
            c.danmaku = o.optLong("danmaku");
            c.pubdate = o.optLong("pubdate");
            c.isPaid = o.optBoolean("is_paid", false);
            c.progress = o.optLong("progress", 0);
            JSONArray labels = o.optJSONArray("labels");
            if (labels != null) {
                for (int j = 0; j < labels.length(); j++) {
                    String t = labels.optString(j, "");
                    if (!t.isEmpty()) c.labels.add(t);
                }
            }
            out.add(c);
        }
        return out;
    }

    private static BiliModels.VideoDetail parseVideoDetail(JSONObject o) throws Exception {
        BiliModels.VideoDetail d = new BiliModels.VideoDetail();
        d.bvid = o.optString("bvid");
        d.aid = o.optLong("aid");
        d.cid = o.optLong("cid");
        d.title = o.optString("title");
        d.desc = o.optString("desc");
        d.pic = o.optString("pic");
        d.ownerName = o.optString("owner_name");
        d.ownerMid = o.optLong("owner_mid");
        d.ownerFace = o.optString("owner_face");
        d.duration = o.optLong("duration");
        d.view = o.optLong("view");
        d.danmaku = o.optLong("danmaku");
        d.reply = o.optLong("reply");
        d.favorite = o.optLong("favorite");
        d.coin = o.optLong("coin");
        d.like = o.optLong("like");
        d.width = o.optInt("width");
        d.height = o.optInt("height");
        d.isPortrait = o.optBoolean("is_portrait", d.width > 0 && d.height > d.width);
        JSONArray pages = o.optJSONArray("pages");
        if (pages != null) {
            for (int i = 0; i < pages.length(); i++) {
                JSONObject p = pages.getJSONObject(i);
                BiliModels.VideoPage vp = new BiliModels.VideoPage();
                vp.cid = p.optLong("cid");
                vp.page = p.optInt("page");
                vp.part = p.optString("part");
                vp.duration = p.optLong("duration");
                vp.width = p.optInt("width");
                vp.height = p.optInt("height");
                vp.rotate = p.optInt("rotate");
                vp.isPortrait = p.optBoolean("is_portrait",
                        vp.width > 0 && vp.height > vp.width);
                d.pages.add(vp);
            }
        }
        return d;
    }

    static BiliModels.PlayStreamInfo parsePlayStream(JSONObject o) throws Exception {
        BiliModels.PlayStreamInfo info = new BiliModels.PlayStreamInfo();
        info.quality = o.optInt("quality", 80);
        info.durlFallback = o.optString("durl_fallback", "");
        info.referer = o.optString("referer", "https://www.bilibili.com/");
        info.userAgent = o.optString("user_agent", "Mozilla/5.0");
        info.width = o.optInt("width");
        info.height = o.optInt("height");
        info.isPortrait = o.optBoolean("is_portrait",
                info.width > 0 && info.height > info.width);
        info.isPreview = o.optBoolean("is_preview", false);
        info.requestedQn = o.optInt("requested_qn", 0);
        info.sourceEndpoint = o.optString("source_endpoint", "");
        info.tryLookUsed = o.optBoolean("try_look_used", false);
        info.fallbackReason = o.optString("fallback_reason", "");
        info.expiresAtSec = o.optLong("expires_at_sec", 0L);

        JSONArray qArr = o.optJSONArray("accept_qualities");
        if (qArr != null) {
            for (int i = 0; i < qArr.length(); i++) {
                JSONObject q = qArr.getJSONObject(i);
                BiliModels.QualityOption opt = new BiliModels.QualityOption();
                opt.qn = q.optInt("qn");
                opt.desc = q.optString("desc");
                info.acceptQualities.add(opt);
            }
        }
        parseDashArray(o.optJSONArray("dash_videos"), info.dashVideos);
        parseDashArray(o.optJSONArray("dash_audios"), info.dashAudios);
        return info;
    }

    static BiliModels.SubtitleListResponse parseSubtitleList(JSONObject o) {
        BiliModels.SubtitleListResponse resp = new BiliModels.SubtitleListResponse();
        if (o == null) return resp;
        resp.needLoginSubtitle = o.optBoolean("need_login_subtitle", false);
        resp.source = o.optString("source", "");
        JSONArray arr = o.optJSONArray("tracks");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject t = arr.optJSONObject(i);
                if (t == null) continue;
                BiliModels.SubtitleTrack st = new BiliModels.SubtitleTrack();
                st.id = t.optLong("id", 0L);
                st.lan = t.optString("lan", "");
                st.lanDoc = t.optString("lan_doc", st.lan);
                st.subtitleUrl = t.optString("subtitle_url", "");
                st.aiType = t.optInt("ai_type", 0);
                st.aiStatus = t.optInt("ai_status", 0);
                st.isAi = t.optBoolean("is_ai", false);
                st.isTranslation = t.optBoolean("is_translation", false);
                st.isConvertedZhCn = t.optBoolean("is_converted_zh_cn", false);
                if (!st.subtitleUrl.isEmpty()) {
                    resp.tracks.add(st);
                }
            }
        }
        return resp;
    }

    static List<BiliModels.SubtitleCue> parseSubtitleCues(JSONArray arr) {
        List<BiliModels.SubtitleCue> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject c = arr.optJSONObject(i);
            if (c == null) continue;
            BiliModels.SubtitleCue cue = new BiliModels.SubtitleCue();
            cue.fromMs = c.optLong("from_ms", 0L);
            cue.toMs = c.optLong("to_ms", cue.fromMs);
            cue.content = c.optString("content", "");
            cue.location = c.optInt("location", 2);
            if (!cue.content.isEmpty()) {
                out.add(cue);
            }
        }
        return out;
    }

    static void parseDashArray(JSONArray arr, List<BiliModels.DashTrack> out) throws Exception {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject t = arr.getJSONObject(i);
            BiliModels.DashTrack dt = new BiliModels.DashTrack();
            dt.id = t.optInt("id");
            dt.baseUrl = t.optString("base_url");
            if (dt.baseUrl.isEmpty()) {
                dt.baseUrl = t.optString("baseUrl");
            }
            JSONArray backups = t.optJSONArray("backup_urls");
            if (backups == null) backups = t.optJSONArray("backupUrl");
            if (backups == null) backups = t.optJSONArray("backup_url");
            if (backups != null) {
                for (int j = 0; j < backups.length(); j++) {
                    String u = backups.optString(j, "");
                    if (!u.isEmpty() && !u.equals(dt.baseUrl) && !dt.backupUrls.contains(u)) {
                        dt.backupUrls.add(u);
                    }
                }
            }
            dt.bandwidth = t.optLong("bandwidth");
            dt.mimeType = t.optString("mime_type");
            dt.codecs = t.optString("codecs");
            dt.width = t.optInt("width");
            dt.height = t.optInt("height");
            dt.frameRate = t.optString("frame_rate");
            out.add(dt);
        }
    }

    private static List<BiliModels.DanmakuItem> parseDanmaku(JSONArray arr) throws Exception {
        List<BiliModels.DanmakuItem> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            BiliModels.DanmakuItem item = new BiliModels.DanmakuItem();
            item.id = o.optLong("id");
            item.progressMs = o.optInt("progress_ms");
            item.mode = o.optInt("mode", 1);
            item.fontsize = o.optInt("fontsize", 25);
            item.color = o.optInt("color", 0xFFFFFF);
            item.content = o.optString("content");
            item.repeatCount = o.optInt("repeat_count", 1);
            out.add(item);
        }
        return out;
    }

    private static BiliModels.ReplyPage parseReplyPage(JSONObject o) throws Exception {
        BiliModels.ReplyPage page = new BiliModels.ReplyPage();
        page.nextOffset = o.optString("next_offset", "");
        page.isEnd = o.optBoolean("is_end", true);
        page.totalCount = o.optLong("total_count", 0);
        JSONArray arr = o.optJSONArray("items");
        if (arr != null) {
            page.items.addAll(parseReplies(arr));
        }
        return page;
    }

    private static List<BiliModels.MessageItem> parseMessageItems(JSONArray arr) throws Exception {
        List<BiliModels.MessageItem> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            BiliModels.MessageItem m = new BiliModels.MessageItem();
            m.id = o.optLong("id");
            m.kind = o.optString("kind", "");
            m.senderMid = o.optLong("sender_mid");
            m.senderName = o.optString("sender_name", "");
            m.senderAvatar = o.optString("sender_avatar", "");
            m.content = o.optString("content", "");
            m.targetTitle = o.optString("target_title", "");
            m.bvid = o.optString("bvid", "");
            m.dynamicId = o.optString("dynamic_id", "");
            m.uri = o.optString("uri", "");
            m.timeSec = o.optLong("time_sec", 0);
            out.add(m);
        }
        return out;
    }

    static List<BiliModels.MessageSession> parseMessageSessions(JSONArray arr) throws Exception {
        List<BiliModels.MessageSession> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            BiliModels.MessageSession m = new BiliModels.MessageSession();
            m.talkerId = o.optLong("talker_id");
            m.sessionType = o.optLong("session_type", 1);
            m.name = o.optString("name", "");
            m.face = o.optString("face", "");
            m.summary = o.optString("summary", "");
            m.timeSec = o.optLong("time_sec", 0);
            m.unreadCount = o.optLong("unread_count", 0);
            m.isDnd = o.optBoolean("is_dnd", false);
            m.isFollow = o.optBoolean("is_follow", false);
            m.systemMsgType = o.optLong("system_msg_type", 0);
            m.officialType = o.optLong("official_type", -1);
            m.liveStatus = o.optLong("live_status", 0);
            out.add(m);
        }
        return out;
    }

    static List<BiliModels.PrivateMessage> parsePrivateMessages(JSONArray arr) throws Exception {
        List<BiliModels.PrivateMessage> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            BiliModels.PrivateMessage m = new BiliModels.PrivateMessage();
            m.seqno = o.optLong("seqno");
            m.senderUid = o.optLong("sender_uid");
            m.senderName = o.optString("sender_name", "");
            m.senderFace = o.optString("sender_face", "");
            m.msgType = o.optLong("msg_type");
            m.text = o.optString("text", "");
            m.imageUrl = o.optString("image_url", "");
            m.bvid = o.optString("bvid", "");
            m.uri = o.optString("uri", "");
            m.timestamp = o.optLong("timestamp");
            m.isSelf = o.optBoolean("is_self", false);
            m.recalled = o.optBoolean("recalled", false);
            out.add(m);
        }
        return out;
    }

    private static List<BiliModels.FavFolder> parseFavFolders(JSONArray arr) throws Exception {
        List<BiliModels.FavFolder> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            BiliModels.FavFolder f = new BiliModels.FavFolder();
            f.id = o.optLong("id");
            f.fid = o.optLong("fid");
            f.mid = o.optLong("mid");
            f.title = o.optString("title", "默认收藏夹");
            f.mediaCount = o.optLong("media_count");
            out.add(f);
        }
        return out;
    }

    static BiliModels.DynamicFeedPage parseDynamicFeedPage(JSONObject o) throws Exception {
        BiliModels.DynamicFeedPage page = new BiliModels.DynamicFeedPage();
        page.offset = o.optString("offset", "");
        page.hasMore = o.optBoolean("has_more", false);
        page.liveUpCount = o.optLong("live_up_count");
        JSONArray arr = o.optJSONArray("items");
        if (arr != null) {
            page.items.addAll(parseVideoCards(arr));
        }
        JSONArray ups = o.optJSONArray("up_list");
        if (ups != null) {
            for (int i = 0; i < ups.length(); i++) {
                JSONObject u = ups.optJSONObject(i);
                if (u == null) continue;
                BiliModels.DynamicUp up = new BiliModels.DynamicUp();
                up.mid = u.optLong("mid");
                up.name = u.optString("name", "");
                up.face = u.optString("face", "");
                up.hasUpdate = u.optBoolean("has_update", false);
                up.liveStatus = u.optInt("live_status", -1);
                up.liveRoomId = u.optLong("live_room_id");
                up.pendant = u.optString("pendant", "");
                up.officialType = u.optInt("official_type", -1);
                up.vipType = u.optInt("vip_type");
                up.vipStatus = u.optInt("vip_status");
                if (up.mid > 0) page.upList.add(up);
            }
        }
        JSONArray dyn = o.optJSONArray("dynamics");
        if (dyn != null) {
            for (int i = 0; i < dyn.length(); i++) {
                JSONObject d = dyn.optJSONObject(i);
                if (d != null) page.dynamics.add(parseDynamicItem(d));
            }
        }
        return page;
    }

    private static BiliModels.DynamicItem parseDynamicItem(JSONObject o) throws Exception {
        BiliModels.DynamicItem d = new BiliModels.DynamicItem();
        d.idStr = o.optString("id_str", "");
        d.kind = o.optString("kind", "");
        d.authorName = o.optString("author_name", "");
        d.authorMid = o.optLong("author_mid");
        d.authorFace = o.optString("author_face", "");
        d.pubTs = o.optLong("pub_ts");
        d.pubTime = o.optString("pub_time", "");
        d.text = o.optString("text", "");
        parseSegments(o.optJSONArray("segments"), d.segments);
        d.commentOid = o.optLong("comment_oid", 0);
        d.commentType = o.optInt("comment_type", 17);
        d.title = o.optString("title", "");
        JSONArray images = o.optJSONArray("images");
        if (images != null) {
            for (int i = 0; i < images.length(); i++) {
                String src = images.optString(i, "");
                if (!src.isEmpty()) d.images.add(src);
            }
        }
        d.bodyKind = o.optString("body_kind", "");
        JSONArray metas = o.optJSONArray("image_metas");
        if (metas != null) {
            for (int i = 0; i < metas.length(); i++) {
                JSONObject m = metas.optJSONObject(i);
                if (m == null) continue;
                BiliModels.DynamicImage img = new BiliModels.DynamicImage();
                img.url = m.optString("url", "");
                img.width = m.optInt("width");
                img.height = m.optInt("height");
                if (!img.url.isEmpty()) d.imageMetas.add(img);
            }
        }
        JSONObject video = o.optJSONObject("video");
        if (video != null) {
            JSONArray wrap = new JSONArray();
            wrap.put(video);
            List<BiliModels.VideoCard> cards = parseVideoCards(wrap);
            if (!cards.isEmpty()) d.video = cards.get(0);
        }
        d.liveRoomId = o.optLong("live_room_id");
        d.liveStatus = o.optInt("live_status", -1);
        JSONArray dynLabels = o.optJSONArray("labels");
        if (dynLabels != null) {
            for (int i = 0; i < dynLabels.length(); i++) {
                String t = dynLabels.optString(i, "");
                if (!t.isEmpty()) d.labels.add(t);
            }
        }
        JSONObject forward = o.optJSONObject("forward");
        if (forward != null) d.forward = parseDynamicItem(forward);
        d.isArticle = o.optBoolean("is_article", false);
        d.articleId = o.optLong("article_id");
        d.articleSummary = o.optString("article_summary", "");
        d.articleCover = o.optString("article_cover", "");
        d.articleView = o.optLong("article_view");
        d.forwardCount = o.optLong("forward_count");
        d.commentCount = o.optLong("comment_count");
        d.likeCount = o.optLong("like_count");
        d.actionText = o.optString("action_text", "");
        d.authorPendant = o.optString("author_pendant", "");
        d.authorOfficialType = o.optInt("author_official_type", -1);
        d.authorOfficialDesc = o.optString("author_official_desc", "");
        d.authorVipType = o.optInt("author_vip_type");
        d.authorVipStatus = o.optInt("author_vip_status");
        d.decorationUrl = o.optString("decoration_url", "");
        d.liveOnline = o.optLong("live_online");
        d.goodsTitle = o.optString("goods_title", "");
        d.isPaid = o.optBoolean("is_paid", false);
        d.isAd = o.optBoolean("is_ad", false);
        return d;
    }

    private static List<BiliModels.LiveRoomCard> parseLiveRooms(JSONArray arr) throws Exception {
        List<BiliModels.LiveRoomCard> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            BiliModels.LiveRoomCard r = new BiliModels.LiveRoomCard();
            r.roomId = o.optLong("room_id");
            r.uid = o.optLong("uid");
            r.title = o.optString("title");
            r.uname = o.optString("uname");
            r.face = o.optString("face");
            r.cover = o.optString("cover");
            r.areaName = o.optString("area_name", "直播");
            r.online = o.optLong("online");
            out.add(r);
        }
        return out;
    }

    private static BiliModels.LiveStreamInfo parseLiveStream(JSONObject o) throws Exception {
        BiliModels.LiveStreamInfo info = new BiliModels.LiveStreamInfo();
        info.roomId = o.optLong("room_id");
        info.playUrl = o.optString("play_url", "");
        info.isHls = o.optBoolean("is_hls", false);
        info.isPortrait = o.optBoolean("is_portrait", false);
        info.qn = o.optInt("qn", 10000);
        JSONArray qnArr = o.optJSONArray("accept_qn");
        if (qnArr != null) {
            for (int i = 0; i < qnArr.length(); i++) {
                int q = qnArr.optInt(i, 0);
                if (q > 0) info.acceptQn.add(q);
            }
        }
        info.referer = o.optString("referer", "https://live.bilibili.com/");
        info.userAgent = o.optString("user_agent", "Mozilla/5.0");
        JSONArray backups = o.optJSONArray("backup_urls");
        if (backups != null) {
            for (int i = 0; i < backups.length(); i++) {
                info.backupUrls.add(backups.optString(i, ""));
            }
        }
        return info;
    }

    private static BiliModels.LiveDanmuInfo parseLiveDanmuInfo(JSONObject o) {
        BiliModels.LiveDanmuInfo d = new BiliModels.LiveDanmuInfo();
        if (o == null) return d;
        d.roomId = o.optLong("room_id");
        d.host = o.optString("host", "broadcastlv.chat.bilibili.com");
        d.port = o.optInt("port", 2243);
        d.wssPort = o.optInt("wss_port", 443);
        d.wsPort = o.optInt("ws_port", 2244);
        d.token = o.optString("token", "");
        d.uid = o.optLong("uid", 0);
        d.buvid3 = o.optString("buvid3", "");
        return d;
    }

    static BiliModels.LiveRoomInfo parseLiveRoomInfo(JSONObject o) {
        BiliModels.LiveRoomInfo info = new BiliModels.LiveRoomInfo();
        info.roomId = o.optLong("room_id");
        info.uid = o.optLong("uid");
        info.title = o.optString("title", "");
        info.areaName = o.optString("area_name", "直播");
        info.online = o.optLong("online");
        info.liveStatus = o.optInt("live_status", 1);
        info.uname = o.optString("uname", "");
        info.face = o.optString("face", "");
        info.fans = o.optLong("fans");
        info.likeCount = o.optLong("like_count");
        info.isFollowing = o.optBoolean("is_following", false);
        info.cover = o.optString("cover", "");
        info.parentAreaName = o.optString("parent_area_name", "");
        info.isVoice = o.optBoolean("is_voice", false);
        parseSeats(o.optJSONArray("seats"), info.seats);
        info.isCoStream = o.optBoolean("is_co_stream", false);
        parseSeats(o.optJSONArray("participants"), info.participants);
        return info;
    }

    private static void parseSeats(JSONArray arr, java.util.List<BiliModels.LiveSeat> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject so = arr.optJSONObject(i);
            if (so == null) continue;
            BiliModels.LiveSeat seat = new BiliModels.LiveSeat();
            seat.uid = so.optLong("uid");
            seat.uname = so.optString("uname", "");
            seat.face = so.optString("face", "");
            seat.heart = so.optLong("heart");
            seat.isAdmin = so.optBoolean("is_admin", false);
            out.add(seat);
        }
    }

    private static List<BiliModels.LiveDanmakuMsg> parseLiveDanmakuList(JSONArray arr) throws Exception {
        List<BiliModels.LiveDanmakuMsg> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            BiliModels.LiveDanmakuMsg m = new BiliModels.LiveDanmakuMsg();
            m.uid = o.optLong("uid");
            m.uname = o.optString("uname", "观众");
            m.text = o.optString("text", "");
            m.timeline = o.optString("timeline", "");
            m.medalName = o.optString("medal_name", "");
            m.medalLevel = o.optInt("medal_level", 0);
            m.kind = o.optString("kind", "danmu");
            m.userLevel = o.optInt("user_level", 0);
            m.isAdmin = o.optBoolean("is_admin", false);
            m.medalColor = o.optLong("medal_color", 0);
            out.add(m);
        }
        return out;
    }

    private static List<BiliModels.ReplyItem> parseReplies(JSONArray arr) throws Exception {
        List<BiliModels.ReplyItem> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            BiliModels.ReplyItem r = new BiliModels.ReplyItem();
            r.rpid = o.optLong("rpid");
            r.uname = o.optString("uname");
            r.avatar = o.optString("avatar");
            r.message = o.optString("message");
            parseSegments(o.optJSONArray("segments"), r.segments);
            JSONArray pics = o.optJSONArray("pictures");
            if (pics != null) {
                for (int j = 0; j < pics.length(); j++) {
                    JSONObject po = pics.optJSONObject(j);
                    if (po != null) r.pictures.add(parseReplyPicture(po));
                }
            }
            r.like = o.optLong("like");
            r.ctime = o.optLong("ctime");
            r.rcount = o.optLong("rcount");
            out.add(r);
        }
        return out;
    }

    private static List<BiliModels.SponsorSegment> parseSponsors(JSONArray arr) throws Exception {
        List<BiliModels.SponsorSegment> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            BiliModels.SponsorSegment s = new BiliModels.SponsorSegment();
            s.category = o.optString("category", "sponsor");
            s.startSec = o.optDouble("start_sec", 0);
            s.endSec = o.optDouble("end_sec", 0);
            s.uuid = o.optString("uuid");
            out.add(s);
        }
        return out;
    }

    private static List<BiliModels.HotSearchItem> parseHotSearch(JSONArray arr) throws Exception {
        List<BiliModels.HotSearchItem> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            BiliModels.HotSearchItem h = new BiliModels.HotSearchItem();
            h.keyword = o.optString("keyword", "");
            h.showName = o.optString("show_name", h.keyword);
            h.icon = o.optString("icon", "");
            h.tag = o.optString("tag", "");
            if (!h.keyword.isEmpty()) out.add(h);
        }
        return out;
    }

    private static BiliModels.UserCardInfo parseUserCard(JSONObject o) {
        BiliModels.UserCardInfo u = new BiliModels.UserCardInfo();
        if (o == null) return u;
        u.mid = o.optLong("mid");
        u.name = o.optString("name", "UP主");
        u.face = o.optString("face", "");
        u.sign = o.optString("sign", "");
        u.level = o.optInt("level", 0);
        u.fans = o.optLong("fans", 0);
        u.attention = o.optLong("attention", 0);
        u.archiveCount = o.optLong("archive_count", 0);
        u.likeNum = o.optLong("like_num", 0);
        u.following = o.optBoolean("following", false);
        return u;
    }

    private static List<BiliModels.RelationUser> parseRelationUsers(JSONArray arr) throws Exception {
        List<BiliModels.RelationUser> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            BiliModels.RelationUser r = new BiliModels.RelationUser();
            r.mid = o.optLong("mid");
            r.uname = o.optString("uname", "用户");
            r.face = o.optString("face", "");
            r.sign = o.optString("sign", "");
            r.attribute = o.optInt("attribute", 0);
            r.officialType = o.optLong("official_type", -1);
            r.mtime = o.optLong("mtime", 0);
            out.add(r);
        }
        return out;
    }

    private static BiliModels.UnreadCount parseUnreadCount(JSONObject o) {
        BiliModels.UnreadCount c = new BiliModels.UnreadCount();
        if (o == null) return c;
        c.reply = o.optLong("reply", 0);
        c.at = o.optLong("at", 0);
        c.like = o.optLong("like", 0);
        c.sysMsg = o.optLong("sys_msg", 0);
        c.chat = o.optLong("chat", 0);
        c.total = o.optLong("total", c.reply + c.at + c.like + c.sysMsg + c.chat);
        return c;
    }
}

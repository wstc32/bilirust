package org.bili.rust.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.Log;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.util.LruCache;
import android.view.View;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Official Bilibili emote panel loader (same endpoints as PiliPlus):
 * 1) /x/emote/user/panel/web?business=reply with SESSDATA when logged in
 * 2) /x/emote/package?business=reply&ids=... free public packages fallback
 * Provides inline ImageSpan rendering and lazy emote bitmap caching.
 */
public final class EmoteManager {
    public static final class Emote {
        public final String text;
        public final String url;

        Emote(String text, String url) {
            this.text = text;
            this.url = url;
        }
    }

    public static final class Package {
        public final String name;
        public final List<Emote> emotes;

        Package(String name, List<Emote> emotes) {
            this.name = name;
            this.emotes = emotes;
        }
    }

    private static final EmoteManager INSTANCE = new EmoteManager();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    private static final Pattern TOKEN = Pattern.compile("\\[[^\\[\\]]{1,32}\\]");
    private static final LruCache<String, Bitmap> BITMAPS = new LruCache<String, Bitmap>(24 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };
    private static final String FREE_PACKAGE_IDS = "1,2,3,4,5,53";

    private final AtomicBoolean loading = new AtomicBoolean(false);
    private volatile boolean loaded = false;
    private volatile Map<String, String> tokenToUrl = Collections.emptyMap();
    private volatile List<Package> packages = Collections.emptyList();

    private EmoteManager() {}

    public static EmoteManager getInstance() {
        return INSTANCE;
    }

    public boolean isLoaded() {
        return loaded;
    }

    public List<Package> getPackages() {
        return packages;
    }

    public void load(View host, Consumer<Boolean> callback) {
        if (loaded) {
            if (callback != null) MAIN.post(() -> callback.accept(true));
            return;
        }
        if (!loading.compareAndSet(false, true)) {
            if (callback != null && host != null) {
                waitAndNotify(host, callback, 0);
            }
            return;
        }
        Context ctx = host != null ? host.getContext() : null;
        POOL.execute(() -> {
            boolean ok = false;
            try {
                String cookie = "";
                if (ctx != null) {
                    BiliModels.AccountSession session = BiliRepository.get(ctx).getSavedSession();
                    if (session != null && session.sessdata != null && !session.sessdata.isEmpty()) {
                        cookie = "SESSDATA=" + session.sessdata;
                    }
                }
                JSONArray pkgs = null;
                if (!cookie.isEmpty()) {
                    try {
                        JSONObject panel = new JSONObject(fetch(
                                "https://api.bilibili.com/x/emote/user/panel/web?business=reply", cookie));
                        if (panel.optInt("code", -1) == 0 && panel.optJSONObject("data") != null) {
                            pkgs = panel.getJSONObject("data").optJSONArray("packages");
                        }
                    } catch (Throwable ignored) {}
                }
                if (pkgs == null || pkgs.length() == 0) {
                    JSONObject free = new JSONObject(fetch(
                            "https://api.bilibili.com/x/emote/package?business=reply&ids=" + FREE_PACKAGE_IDS, ""));
                    if (free.optInt("code", -1) == 0 && free.optJSONObject("data") != null) {
                        pkgs = free.getJSONObject("data").optJSONArray("packages");
                    }
                }
                if (pkgs != null && pkgs.length() > 0) {
                    Map<String, String> map = new LinkedHashMap<>();
                    List<Package> parsed = new ArrayList<>();
                    for (int i = 0; i < pkgs.length(); i++) {
                        JSONObject p = pkgs.optJSONObject(i);
                        if (p == null) continue;
                        String pkgName = p.optString("text", "表情");
                        JSONArray emoteArr = p.optJSONArray("emote");
                        List<Emote> emotes = new ArrayList<>();
                        if (emoteArr != null) {
                            for (int j = 0; j < emoteArr.length(); j++) {
                                JSONObject e = emoteArr.optJSONObject(j);
                                if (e == null) continue;
                                String token = e.optString("text", "");
                                String url = e.optString("url", "");
                                if (token.isEmpty()) continue;
                                if (url.startsWith("//")) {
                                    url = "https:" + url;
                                } else if (url.startsWith("http://")) {
                                    url = url.replace("http://", "https://");
                                } else if (!url.startsWith("https://")) {
                                    url = ""; // kaomoji text-only emote
                                }
                                emotes.add(new Emote(token, url));
                                if (!url.isEmpty()) map.put(token, url);
                            }
                        }
                        if (!emotes.isEmpty()) parsed.add(new Package(pkgName, emotes));
                    }
                    if (!map.isEmpty()) {
                        tokenToUrl = map;
                        packages = parsed;
                        loaded = true;
                        ok = true;
                        Log.d("EmoteManager", "loaded " + map.size() + " emotes from " + parsed.size() + " packages");
                    }
                }
            } catch (Throwable e) {
                Log.w("EmoteManager", "load failed", e);
            } finally {
                loading.set(false);
            }
            final boolean result = ok;
            if (callback != null) MAIN.post(() -> callback.accept(result));
        });
    }

    private void waitAndNotify(View host, Consumer<Boolean> callback, int attempt) {
        if (loaded) {
            callback.accept(true);
        } else if (attempt < 40) {
            host.postDelayed(() -> waitAndNotify(host, callback, attempt + 1), 200L);
        } else {
            callback.accept(false);
        }
    }

    /** Replaces known [emote] tokens in comment text with inline image spans. */
    public CharSequence render(View host, CharSequence raw) {
        if (raw == null) return null;
        SpannableString ss = new SpannableString(raw);
        applyEmoteSpans(host, ss);
        return ss;
    }

    /** Adds inline emote spans onto an existing SpannableString without clearing other spans. */
    public void applyEmoteSpans(View host, SpannableString ss) {
        if (ss == null || host == null || !loaded || tokenToUrl.isEmpty()) return;
        String text = ss.toString();
        Matcher m = TOKEN.matcher(text);
        float sizePx = 20f * host.getResources().getDisplayMetrics().density;
        while (m.find()) {
            String token = m.group();
            String url = tokenToUrl.get(token);
            if (url != null) {
                ss.setSpan(new EmoteSpan(url, token, sizePx, host),
                        m.start(), m.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
    }

    static void fetchAsync(String url, Consumer<Bitmap> callback) {
        POOL.execute(() -> callback.accept(fetchBitmap(url)));
    }

    static Bitmap fetchBitmap(String url) {
        if (url == null || url.isEmpty()) return null;
        Bitmap cached = BITMAPS.get(url);
        if (cached != null) return cached;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(7000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            conn.setRequestProperty("Referer", "https://www.bilibili.com/");
            try (InputStream is = conn.getInputStream()) {
                byte[] bytes = readAll(is);
                Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (bmp != null) BITMAPS.put(url, bmp);
                return bmp;
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String fetch(String urlStr, String cookie) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(6000);
        conn.setReadTimeout(9000);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0");
        conn.setRequestProperty("Referer", "https://www.bilibili.com/");
        if (cookie != null && !cookie.isEmpty()) conn.setRequestProperty("Cookie", cookie);
        try (InputStream is = conn.getInputStream()) {
            return new String(readAll(is), StandardCharsets.UTF_8);
        } finally {
            conn.disconnect();
        }
    }

    private static byte[] readAll(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = is.read(buf)) != -1) {
            total += n;
            if (total > 6 * 1024 * 1024) break;
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }
}

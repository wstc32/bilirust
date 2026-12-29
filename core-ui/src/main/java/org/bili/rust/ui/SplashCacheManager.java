package org.bili.rust.ui;

import android.content.Context;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Manages cached metadata and image files for official splash screens.
 * Cold start reads only local cache; network refresh and image downloads run
 * strictly in the background for the next cold start.
 */
public final class SplashCacheManager {
    private static final long DEFAULT_PULL_INTERVAL_SEC = 1800L;
    private static final long MIN_PULL_INTERVAL_SEC = 300L;
    private static final int MAX_IMAGE_BYTES = 6 * 1024 * 1024;
    private static final int MAX_BACKGROUND_PREFETCH = 6;
    private static final AtomicBoolean REFRESH_IN_FLIGHT = new AtomicBoolean(false);

    public interface Callback {
        void onComplete(BiliModels.SplashBundle bundle, boolean fromNetwork);
    }

    private SplashCacheManager() {}

    public static File cacheDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "splash_cache");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File customDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "splash_custom");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File officialCacheFile(Context ctx, long id) {
        return new File(cacheDir(ctx), "official_" + id + ".img");
    }

    public static String pathIfCached(Context ctx, String key) {
        if (key == null || key.isEmpty()) return null;
        File f;
        if (key.startsWith(SplashLogic.FILE_PREFIX)) {
            f = new File(key.substring(SplashLogic.FILE_PREFIX.length()));
        } else if (key.startsWith(SplashLogic.OFFICIAL_PREFIX)) {
            try {
                long id = Long.parseLong(key.substring(SplashLogic.OFFICIAL_PREFIX.length()));
                if (id <= 0) return null;
                f = officialCacheFile(ctx, id);
            } catch (NumberFormatException ignored) {
                return null;
            }
        } else {
            return null;
        }
        return (f.isFile() && f.length() > 100L) ? f.getAbsolutePath() : null;
    }

    public static BiliModels.SplashBundle loadCachedBundle(Context ctx) {
        String raw = UiPrefs.get(ctx).getSplashCacheJson();
        if (raw == null || raw.isEmpty()) return new BiliModels.SplashBundle();
        try {
            return BiliRepository.parseSplashBundle(new JSONObject(raw));
        } catch (Throwable ignored) {
            return new BiliModels.SplashBundle();
        }
    }

    public static void saveCachedBundle(Context ctx, BiliModels.SplashBundle bundle) {
        if (bundle == null) return;
        try {
            UiPrefs.get(ctx).setSplashCacheJson(serializeBundle(bundle));
            UiPrefs.get(ctx).setSplashLastFetchMs(System.currentTimeMillis());
        } catch (Throwable ignored) {}
    }

    private static String serializeBundle(BiliModels.SplashBundle b) throws Exception {
        JSONObject root = new JSONObject();
        root.put("pull_interval", b.pullInterval);
        JSONArray arr = new JSONArray();
        for (BiliModels.SplashItem it : b.items) {
            if (it == null || it.id <= 0 || it.thumb.isEmpty()) continue;
            arr.put(serializeItem(it));
        }
        root.put("items", arr);
        if (b.selectedEasterEgg != null && b.selectedEasterEgg.id > 0) {
            root.put("selected_easter_egg", serializeItem(b.selectedEasterEgg));
        }
        return root.toString();
    }

    private static JSONObject serializeItem(BiliModels.SplashItem it) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", it.id);
        o.put("title", it.title != null ? it.title : "");
        o.put("thumb", it.thumb != null ? it.thumb : "");
        o.put("logo_url", it.logoUrl != null ? it.logoUrl : "");
        o.put("mode", it.mode != null ? it.mode : "");
        o.put("source", it.source != null ? it.source : "brand");
        o.put("begin_time", it.beginTime);
        o.put("end_time", it.endTime);
        o.put("duration", it.duration);
        if (it.probability != null) {
            o.put("probability", it.probability);
        } else {
            o.put("probability", JSONObject.NULL);
        }
        o.put("uri", it.uri != null ? it.uri : "");
        o.put("is_easter_egg", it.isEasterEgg);
        return o;
    }

    public static void refreshInBackground(Context ctx, int width, int height,
                                           boolean force, Callback cb) {
        final Context appCtx = ctx.getApplicationContext();
        final UiPrefs prefs = UiPrefs.get(appCtx);
        final BiliModels.SplashBundle cached = loadCachedBundle(appCtx);

        if (!force && !cached.items.isEmpty()) {
            long intervalSec = cached.pullInterval > 0 ? cached.pullInterval : DEFAULT_PULL_INTERVAL_SEC;
            if (intervalSec < MIN_PULL_INTERVAL_SEC) intervalSec = MIN_PULL_INTERVAL_SEC;
            long lastMs = prefs.getSplashLastFetchMs();
            if (lastMs > 0 && (System.currentTimeMillis() - lastMs) < intervalSec * 1000L) {
                if (cb != null) cb.onComplete(cached, false);
                return;
            }
        }

        if (!REFRESH_IN_FLIGHT.compareAndSet(false, true)) {
            if (cb != null) cb.onComplete(cached, false);
            return;
        }

        BiliRepository.get(appCtx).getSplashBundle(width, height,
                new BiliRepository.Callback<BiliModels.SplashBundle>() {
                    @Override public void onSuccess(BiliModels.SplashBundle data) {
                        REFRESH_IN_FLIGHT.set(false);
                        BiliModels.SplashBundle usable = (data != null) ? data : new BiliModels.SplashBundle();
                        if (!usable.items.isEmpty() || usable.selectedEasterEgg != null) {
                            saveCachedBundle(appCtx, usable);
                            prefetchForNextColdStart(appCtx, usable, prefs.getSelectedSplashIds());
                            if (cb != null) cb.onComplete(usable, true);
                        } else if (cb != null) {
                            cb.onComplete(cached, false);
                        }
                    }

                    @Override public void onError(String message) {
                        REFRESH_IN_FLIGHT.set(false);
                        if (cb != null) cb.onComplete(cached, false);
                    }
                });
    }

    public static void prefetchOfficialItems(Context ctx,
                                             List<BiliModels.SplashItem> items,
                                             Set<String> selectedIds) {
        if (items == null || items.isEmpty()) return;
        final Context appCtx = ctx.getApplicationContext();
        final List<BiliModels.SplashItem> snapshot = new ArrayList<>(items);
        final Set<String> sel = SplashLogic.sanitizeSelectedIds(selectedIds);
        new Thread(() -> {
            for (BiliModels.SplashItem it : snapshot) {
                if (it == null || it.id <= 0 || it.thumb.isEmpty()) continue;
                if (sel.contains(SplashLogic.officialIdKey(it.id))) {
                    downloadToFileIfMissing(it.thumb, officialCacheFile(appCtx, it.id));
                }
            }
        }, "SplashPrefetch").start();
    }

    private static void prefetchForNextColdStart(Context appCtx,
                                                 BiliModels.SplashBundle bundle,
                                                 Set<String> rawSelected) {
        final Set<String> selected = SplashLogic.sanitizeSelectedIds(rawSelected);
        final List<BiliModels.SplashItem> queue = new ArrayList<>();
        final Set<Long> queuedIds = new LinkedHashSet<>();

        if (bundle.selectedEasterEgg != null && bundle.selectedEasterEgg.id > 0) {
            queue.add(bundle.selectedEasterEgg);
            queuedIds.add(bundle.selectedEasterEgg.id);
        }
        for (BiliModels.SplashItem it : bundle.items) {
            if (it == null || it.id <= 0 || queuedIds.contains(it.id)) continue;
            if (selected.contains(SplashLogic.officialIdKey(it.id))) {
                queue.add(it);
                queuedIds.add(it.id);
            }
        }
        for (BiliModels.SplashItem it : bundle.items) {
            if (queue.size() >= MAX_BACKGROUND_PREFETCH) break;
            if (it == null || it.id <= 0 || queuedIds.contains(it.id)) continue;
            queue.add(it);
            queuedIds.add(it.id);
        }

        new Thread(() -> {
            for (BiliModels.SplashItem it : queue) {
                downloadToFileIfMissing(it.thumb, officialCacheFile(appCtx, it.id));
            }
        }, "SplashCacheDl").start();
    }

    private static void downloadToFileIfMissing(String urlStr, File dest) {
        if (urlStr == null || urlStr.trim().isEmpty()) return;
        if (dest.isFile() && dest.length() > 100L) return;
        String safeUrl = urlStr.trim();
        if (safeUrl.startsWith("//")) safeUrl = "https:" + safeUrl;
        if (!safeUrl.startsWith("https://") && !safeUrl.startsWith("http://")) return;

        HttpURLConnection conn = null;
        File tmp = new File(dest.getParentFile(), dest.getName() + ".tmp");
        try {
            conn = (HttpURLConnection) new URL(safeUrl).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 BiliDroid/7.80.0");
            conn.setRequestProperty("Referer", "https://www.bilibili.com/");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return;

            byte[] data;
            try (InputStream is = conn.getInputStream();
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int total = 0;
                int n;
                while ((n = is.read(buf)) != -1) {
                    total += n;
                    if (total > MAX_IMAGE_BYTES) return;
                    bos.write(buf, 0, n);
                }
                data = bos.toByteArray();
            }
            if (data.length <= 100) return;
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(data);
            }
            if (dest.exists()) dest.delete();
            tmp.renameTo(dest);
        } catch (Throwable ignored) {
            if (tmp.exists()) tmp.delete();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}

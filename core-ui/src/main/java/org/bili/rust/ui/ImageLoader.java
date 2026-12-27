package org.bili.rust.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight zero-dependency async image loader with LRU cache, smooth 180ms fade-in,
 * and circular avatar cropping (with hdslb CDN small-avatar optimization).
 */
public final class ImageLoader {
    private static final int MAX_CACHE_KB = 48 * 1024;
    private static final int MAX_IMAGE_BYTES = 8 * 1024 * 1024;
    private static final int CACHE_KB = Math.min(MAX_CACHE_KB, (int) (Runtime.getRuntime().maxMemory() / 1024 / 12));
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(Math.max(4096, CACHE_KB)) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount() / 1024;
        }
    };
    private static final ExecutorService POOL = Executors.newFixedThreadPool(5);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final java.util.Map<String, java.util.List<java.lang.ref.WeakReference<ImageView>>>
            IN_FLIGHT = new java.util.HashMap<>();
    private static volatile boolean scrolling;

    /** While flinging, skip fade-in churn so frames stay for scrolling. */
    public static void setScrolling(boolean value) {
        scrolling = value;
    }

    private ImageLoader() {}

    public static void load(ImageView target, String rawUrl) {
        loadInternal(target, rawUrl, false, false);
    }

    public static void loadCircle(ImageView target, String rawUrl) {
        loadInternal(target, rawUrl, true, false);
    }

    /** Loads official emote PNG/GIF icons without cover-cropping the hdslb CDN suffix. */
    public static void loadEmote(ImageView target, String rawUrl) {
        loadInternal(target, rawUrl, false, true);
    }

    /** Sized load: asks the CDN for roughly the display size, not full HD. */
    public static void loadSized(ImageView target, String rawUrl, int widthPx, int heightPx) {
        loadInternal(target, rawUrl, false, false, widthPx, heightPx);
    }

    /**
     * Full-size load for the image viewer: progressive 普清 (@1080w) placeholder,
     * then the original (no CDN suffix) decoded at full resolution.
     * BUG FIX: this used to reuse the emote path, which samples decode to <=256px,
     * so viewer images (dynamic + comment pictures) were mosaic-blurry.
     */
    public static void loadFull(ImageView target, String rawUrl) {
        loadInternal(target, rawUrl, false, false, 0, 0, true);
    }

    /** Original-image URL: hdslb CDN size suffix (@...w_...h...) stripped. */
    public static String originalUrl(String rawUrl) {
        if (rawUrl == null) return "";
        String url = rawUrl.startsWith("//") ? "https:" + rawUrl
                : rawUrl.replace("http://", "https://");
        if (url.contains("hdslb.com")) {
            int at = url.indexOf('@');
            if (at > 0) url = url.substring(0, at);
        }
        return url;
    }

    /** Download original image bytes (for saving); callback on a worker thread. */
    public static void downloadOriginal(String rawUrl, java.util.function.Consumer<byte[]> cb) {
        String url = originalUrl(rawUrl);
        POOL.execute(() -> {
            byte[] bytes = null;
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(20000);
                conn.setRequestProperty("Referer", "https://www.bilibili.com/");
                conn.setRequestProperty("User-Agent", "Mozilla/5.0");
                try (InputStream is = conn.getInputStream()) {
                    bytes = readBoundedBytes(is, 48 * 1024 * 1024);
                }
            } catch (Throwable ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
            cb.accept(bytes);
        });
    }

    private static void loadInternal(ImageView target, String rawUrl, boolean circle, boolean emote) {
        loadInternal(target, rawUrl, circle, emote, 0, 0);
    }

    private static void loadInternal(ImageView target, String rawUrl, boolean circle, boolean emote,
                                     int wantW, int wantH) {
        loadInternal(target, rawUrl, circle, emote, wantW, wantH, false);
    }

    private static void loadInternal(ImageView target, String rawUrl, boolean circle, boolean emote,
                                     int wantW, int wantH, boolean full) {
        if (target == null) return;
        if (rawUrl == null || rawUrl.isEmpty()) {
            target.setTag(null);
            target.setImageDrawable(null);
            return;
        }
        String url = full ? originalUrl(rawUrl)
                : rawUrl.startsWith("//") ? "https:" + rawUrl : rawUrl.replace("http://", "https://");
        if (!emote && !full && url.contains("hdslb.com") && !url.contains("@")) {
            if (circle) {
                url = url + "@128w_128h_1c.webp";
            } else if (wantW > 0 && wantH > 0) {
                int w = Math.max(96, Math.min(1280, wantW));
                int h = Math.max(96, Math.min(1280, wantH));
                url = url + "@" + w + "w_" + h + "h_1c.webp";
            } else {
                // Default cover: match typical card width instead of always HD.
                int screenW = target.getResources().getDisplayMetrics().widthPixels;
                url = url + (screenW >= 1600 ? "@1024w_576h_1c.webp" : "@720w_405h_1c.webp");
            }
        }
        String cacheKey = (full ? "f:" : emote ? "e:" : circle ? "c:" : "r:") + url;
        target.setTag(cacheKey);

        Bitmap cached = CACHE.get(cacheKey);
        if (cached != null) {
            target.animate().cancel();
            target.setAlpha(1f);
            target.setImageBitmap(cached);
            return;
        }

        target.setImageDrawable(null);
        target.setAlpha(scrolling ? 1f : 0f);
        synchronized (IN_FLIGHT) {
            java.util.List<java.lang.ref.WeakReference<ImageView>> waiters = IN_FLIGHT.get(cacheKey);
            if (waiters != null) {
                waiters.add(new java.lang.ref.WeakReference<>(target));
                return;
            }
            java.util.List<java.lang.ref.WeakReference<ImageView>> first = new java.util.ArrayList<>();
            first.add(new java.lang.ref.WeakReference<>(target));
            IN_FLIGHT.put(cacheKey, first);
        }
        final String fetchUrl = url;
        POOL.execute(() -> {
            if (full && fetchUrl.contains("hdslb.com")) {
                // Progressive: 普清 placeholder first, original replaces it.
                Bitmap preview = fetchBitmap(fetchUrl + "@1080w.webp", 1280, 2_000_000, MAX_IMAGE_BYTES);
                if (preview != null) {
                    MAIN.post(() -> {
                        if (cacheKey.equals(target.getTag())
                                && target.getDrawable() == null) {
                            target.setAlpha(1f);
                            target.setImageBitmap(preview);
                        }
                    });
                }
            }
            Bitmap bmp = full
                    ? fetchBitmap(fetchUrl, 8192, 16_000_000, 48 * 1024 * 1024)
                    : fetchBitmap(fetchUrl, (circle || emote) ? 256 : 1280,
                            2_000_000, MAX_IMAGE_BYTES);
            if (bmp == null) {
                synchronized (IN_FLIGHT) {
                    IN_FLIGHT.remove(cacheKey);
                }
                MAIN.post(() -> {
                    if (cacheKey.equals(target.getTag())) target.setAlpha(1f);
                });
            }
            if (bmp != null) {
                if (circle) {
                    Bitmap circ = cropCircle(bmp);
                    if (circ != bmp) bmp.recycle();
                    bmp = circ;
                }
                CACHE.put(cacheKey, bmp);
                final Bitmap finalBmp = bmp;
                MAIN.post(() -> {
                    java.util.List<java.lang.ref.WeakReference<ImageView>> waiters;
                    synchronized (IN_FLIGHT) {
                        waiters = IN_FLIGHT.remove(cacheKey);
                    }
                    if (waiters == null) return;
                    for (java.lang.ref.WeakReference<ImageView> ref : waiters) {
                        ImageView t = ref.get();
                        if (t != null && cacheKey.equals(t.getTag())) {
                            t.setImageBitmap(finalBmp);
                            if (scrolling) {
                                t.setAlpha(1f);
                            } else {
                                t.animate().alpha(1f).setDuration(180).start();
                            }
                        }
                    }
                });
            }
        });
    }

    private static Bitmap fetchBitmap(String urlStr, int maxDim, long maxPixels, int maxBytes) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("Referer", "https://www.bilibili.com/");
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            try (InputStream is = conn.getInputStream()) {
                byte[] bytes = readBoundedBytes(is, maxBytes);
                if (bytes == null || bytes.length == 0) return null;

                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

                // Sample by both dimension and pixel budget: long/tall originals
                // keep their width readable without OOM (16MP cap for viewer).
                int sample = 1;
                while ((bounds.outWidth / sample) > maxDim
                        || (bounds.outHeight / sample) > maxDim
                        || ((long) (bounds.outWidth / sample) * (bounds.outHeight / sample)) > maxPixels) {
                    sample *= 2;
                }

                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                // Always decode ARGB_8888 to avoid 16-bit RGB_565 color banding on large screens
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static byte[] readBoundedBytes(InputStream is, int maxBytes) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = is.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                return null;
            }
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    private static Bitmap cropCircle(Bitmap src) {
        int size = Math.min(src.getWidth(), src.getHeight());
        if (size <= 0) return src;
        int outSize = Math.min(size, 128);
        Bitmap out = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float r = outSize / 2f;
        canvas.drawCircle(r, r, r, paint);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        int x0 = (src.getWidth() - size) / 2;
        int y0 = (src.getHeight() - size) / 2;
        canvas.drawBitmap(src, new Rect(x0, y0, x0 + size, y0 + size), new Rect(0, 0, outSize, outSize), paint);
        return out;
    }
}

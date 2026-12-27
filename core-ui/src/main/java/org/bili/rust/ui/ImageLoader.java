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

    private static void loadInternal(ImageView target, String rawUrl, boolean circle, boolean emote) {
        if (target == null) return;
        if (rawUrl == null || rawUrl.isEmpty()) {
            target.setTag(null);
            target.setImageDrawable(null);
            return;
        }
        String url = rawUrl.startsWith("//") ? "https:" + rawUrl : rawUrl.replace("http://", "https://");
        if (!emote && url.contains("hdslb.com") && !url.contains("@")) {
            if (circle) {
                url = url + "@128w_128h_1c.webp";
            } else {
                // Request crisp HD covers matching screen density so large tablets & 4K TVs never look blurry
                int screenW = target.getResources().getDisplayMetrics().widthPixels;
                url = url + (screenW >= 1600 ? "@1280w_720h_1c.webp" : "@960w_540h_1c.webp");
            }
        }
        String cacheKey = (emote ? "e:" : circle ? "c:" : "r:") + url;
        target.setTag(cacheKey);

        Bitmap cached = CACHE.get(cacheKey);
        if (cached != null) {
            target.animate().cancel();
            target.setAlpha(1f);
            target.setImageBitmap(cached);
            return;
        }

        target.setImageDrawable(null);
        target.setAlpha(0f);
        final String fetchUrl = url;
        POOL.execute(() -> {
            Bitmap bmp = fetchBitmap(fetchUrl, circle || emote);
            if (bmp != null) {
                if (circle) {
                    Bitmap circ = cropCircle(bmp);
                    if (circ != bmp) bmp.recycle();
                    bmp = circ;
                }
                CACHE.put(cacheKey, bmp);
                final Bitmap finalBmp = bmp;
                MAIN.post(() -> {
                    if (cacheKey.equals(target.getTag())) {
                        target.setImageBitmap(finalBmp);
                        target.animate().alpha(1f).setDuration(180).start();
                    }
                });
            }
        });
    }

    private static Bitmap fetchBitmap(String urlStr, boolean small) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("Referer", "https://www.bilibili.com/");
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            try (InputStream is = conn.getInputStream()) {
                byte[] bytes = readBoundedBytes(is, MAX_IMAGE_BYTES);
                if (bytes == null || bytes.length == 0) return null;

                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

                int maxDim = small ? 256 : 1280;
                int sample = 1;
                while ((bounds.outWidth / sample) > maxDim || (bounds.outHeight / sample) > maxDim) {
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

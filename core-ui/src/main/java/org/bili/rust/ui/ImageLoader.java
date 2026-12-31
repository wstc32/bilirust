package org.bili.rust.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Zero-dependency async image loader, visible-first:
 * - two lanes: a reserved small-image pool (avatars/emotes, never
 *   blocked by covers/originals) and a priority main pool
 *   (settled-visible > fast-fling-bound > off-screen prefetch);
 * - memory LRU + 64MB disk cache of encoded bytes;
 * - CDN size tier matched to display size (see ImageLoadLogic);
 * - queued fetches whose waiters all scrolled away are cancelled
 *   before hitting the network; duplicate requests are merged,
 *   and a visible waiter upgrades a queued prefetch's priority;
 * - progressive placeholder: a cached smaller tier of the same
 *   image shows instantly while the right tier loads;
 * - full-size viewer: 普清 preview and original fetch in parallel
 *   (latency = max, not sum), neighbours preloaded at preview tier.
 */
public final class ImageLoader {
    private static final int MAX_CACHE_KB = 48 * 1024;
    private static final int LOW_RAM_CACHE_KB = 16 * 1024;
    private static final int MAX_IMAGE_BYTES = 8 * 1024 * 1024;
    private static final long DISK_CAP_BYTES = 64L * 1024 * 1024;
    private static volatile boolean lowRamMode = false;
    private static final int CACHE_KB = Math.min(MAX_CACHE_KB,
            (int) (Runtime.getRuntime().maxMemory() / 1024 / 12));
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(
            Math.max(4096, CACHE_KB)) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount() / 1024;
        }
    };

    /** Low-RAM TV mode: cap memory LRU at 16 MB and decode non-circle covers as RGB_565. */
    public static void setLowRamMode(boolean enabled) {
        lowRamMode = enabled;
        int cap = enabled ? LOW_RAM_CACHE_KB : Math.max(4096, CACHE_KB);
        CACHE.resize(cap);
    }
    /** baseUrl -> cacheKey of a cached tier, for instant placeholders. */
    private static final Map<String, String> BASE_INDEX = new HashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<String, Entry> IN_FLIGHT = new HashMap<>();
    private static final AtomicLong SEQ = new AtomicLong();
    private static final AtomicInteger QUEUED_PREFETCH = new AtomicInteger();
    private static volatile boolean scrolling;
    private static volatile boolean fastScrolling;
    private static volatile boolean playbackActive;
    private static volatile File diskDir;
    private static final AtomicLong diskBytes = new AtomicLong(-1);

    // Code-level counters (no fabricated device numbers): read via statsSnapshot().
    private static final AtomicLong memHits = new AtomicLong();
    private static final AtomicLong diskHits = new AtomicLong();
    private static final AtomicLong networkFetches = new AtomicLong();
    private static final AtomicLong networkBytes = new AtomicLong();
    private static final AtomicLong deduped = new AtomicLong();
    private static final AtomicLong cancelledQueued = new AtomicLong();
    private static final AtomicLong prefetchDropped = new AtomicLong();

    /** Low-memory降载：系统 trim 时释放内存图缓存（电视 1.5GB 与桌面共存）。 */
    public static void trimMemory() {
        CACHE.evictAll();
        synchronized (BASE_INDEX) { BASE_INDEX.clear(); }
    }

    public static String statsSnapshot() {
        return "memHit=" + memHits.get() + " diskHit=" + diskHits.get()
                + " netFetch=" + networkFetches.get() + " netKB=" + networkBytes.get() / 1024
                + " dedup=" + deduped.get() + " cancelledQueued=" + cancelledQueued.get()
                + " prefetchDropped=" + prefetchDropped.get()
                + " memCacheKB=" + CACHE.size() + " diskKB=" + Math.max(0, diskBytes.get()) / 1024;
    }

    private static ThreadPoolExecutor pool(int threads) {
        ThreadPoolExecutor exec = new ThreadPoolExecutor(threads, threads, 30, TimeUnit.SECONDS,
                new PriorityBlockingQueue<>());
        exec.allowCoreThreadTimeOut(true);
        return exec;
    }

    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final ThreadLocal<MessageDigest> SHA256_LOCAL = ThreadLocal.withInitial(() -> {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Throwable e) {
            return null;
        }
    });
    /** Covers / originals / prefetch, priority-ordered. */
    private static final ThreadPoolExecutor MAIN_POOL = pool(4);
    /** Reserved for avatars/emotes: big downloads cannot block them. */
    private static final ThreadPoolExecutor SMALL_POOL = pool(2);

    private static final class Task implements Runnable, Comparable<Task> {
        final int priority;
        final long seq = SEQ.incrementAndGet();
        final Runnable body;
        Task(int priority, Runnable body) { this.priority = priority; this.body = body; }
        @Override public void run() { body.run(); }
        @Override public int compareTo(Task o) {
            int c = Integer.compare(priority, o.priority);
            return c != 0 ? c : Long.compare(seq, o.seq);
        }
    }

    private static final class Entry {
        final String cacheKey;
        String deliverTag; // tag waiters must still carry
        final List<java.lang.ref.WeakReference<ImageView>> waiters = new ArrayList<>();
        boolean prefetch;
        boolean prefetchQueued;
        Task task;
        ThreadPoolExecutor pool;
        int priority;
        Entry(String cacheKey, String deliverTag) {
            this.cacheKey = cacheKey;
            this.deliverTag = deliverTag;
        }
        int liveWaiters() {
            int n = 0;
            for (java.lang.ref.WeakReference<ImageView> ref : waiters) {
                ImageView t = ref.get();
                if (t != null && deliverTag.equals(t.getTag())) n++;
            }
            return n;
        }
    }

    /** While flinging, skip fade churn; fast flings also demote
     *  newly bound items below settled-visible ones. */
    public static void setScrolling(boolean value) {
        scrolling = value;
        if (!value) fastScrolling = false;
    }
    public static void setFastScrolling(boolean value) { fastScrolling = value; }
    public static boolean isFastScrolling() { return fastScrolling; }
    public static void setPlaybackActive(boolean active) { playbackActive = active; }
    public static boolean isPlaybackActive() { return playbackActive; }

    private ImageLoader() {}

    public static void load(ImageView target, String rawUrl) {
        loadInternal(target, rawUrl, false, false, 0, 0, -1);
    }

    public static void loadCircle(ImageView target, String rawUrl) {
        loadInternal(target, rawUrl, true, false, 0, 0, -1);
    }

    /** Official emote icons: no CDN suffix, small-image lane. */
    public static void loadEmote(ImageView target, String rawUrl) {
        loadInternal(target, rawUrl, false, true, 0, 0, -1);
    }

    /** Sized load: CDN tier matched to display size, not full HD. */
    public static void loadSized(ImageView target, String rawUrl, int widthPx, int heightPx) {
        loadInternal(target, rawUrl, false, false, widthPx, heightPx, -1);
    }

    /** Sized load with an explicit queue priority (TV first screen). */
    public static void loadSized(ImageView target, String rawUrl, int widthPx,
                                 int heightPx, int priority) {
        loadInternal(target, rawUrl, false, false, widthPx, heightPx, priority);
    }

    /**
     * Full-size viewer load: 普清 (@1080w) preview and the original
     * are fetched in parallel; the preview (often already cached by
     * neighbour preload) paints first and the original replaces it.
     */
    public static void loadFull(ImageView target, String rawUrl) {
        if (target == null) return;
        if (rawUrl == null || rawUrl.isEmpty()) {
            target.setTag(null);
            target.setImageDrawable(null);
            return;
        }
        initDisk(target.getContext());
        String base = originalUrl(rawUrl);
        String fullKey = "f:" + base;
        String previewKey = "p:" + base;
        target.setTag(fullKey);
        target.setAlpha(1f);
        Bitmap full = CACHE.get(fullKey);
        if (full != null) {
            memHits.incrementAndGet();
            target.setTag(fullKey + ":done");
            target.setImageBitmap(full);
            return;
        }
        Bitmap preview = CACHE.get(previewKey);
        if (preview != null) {
            memHits.incrementAndGet();
            target.setImageBitmap(preview);
        } else {
            target.setImageDrawable(new ColorDrawable(0xFF1A1A1E));
            if (base.contains("hdslb.com")) {
                enqueue(previewKey, fullKey, target, false,
                        ImageLoadLogic.PRIORITY_VISIBLE, MAIN_POOL,
                        () -> fetchAndDecode(previewKey, base + "@1080w.webp",
                                1280, 2_000_000, MAX_IMAGE_BYTES, true, true));
            }
        }
        enqueue(fullKey, fullKey, target, false,
                ImageLoadLogic.PRIORITY_VISIBLE, MAIN_POOL,
                () -> fetchAndDecode(fullKey, base, 8192, 16_000_000,
                        48 * 1024 * 1024, false, true),
                bmp -> target.setTag(fullKey + ":done"));
    }

    /** Preload a neighbour's 普清 preview (not the original) so
     *  swiping to it paints instantly. Lowest main-pool priority. */
    public static void prefetchFullPreview(Context ctx, String rawUrl) {
        if (playbackActive) {
            prefetchDropped.incrementAndGet();
            return;
        }
        if (ctx == null || rawUrl == null || rawUrl.isEmpty()) return;
        initDisk(ctx);
        String base = originalUrl(rawUrl);
        if (!base.contains("hdslb.com")) return;
        String previewKey = "p:" + base;
        if (CACHE.get(previewKey) != null) return;
        enqueue(previewKey, previewKey, null, true,
                ImageLoadLogic.PRIORITY_PREFETCH, MAIN_POOL,
                () -> fetchAndDecode(previewKey, base + "@1080w.webp",
                        1280, 2_000_000, MAX_IMAGE_BYTES, true, true));
    }

    /** Off-screen cover prefetch at the same tier it will display. */
    public static void prefetch(Context ctx, String rawUrl, int widthPx, int heightPx) {
        if (playbackActive) {
            prefetchDropped.incrementAndGet();
            return;
        }
        if (ctx == null || rawUrl == null || rawUrl.isEmpty()) return;
        initDisk(ctx);
        String url = ImageLoadLogic.sizedUrl(normalize(rawUrl), widthPx, heightPx);
        String key = "r:" + url;
        if (CACHE.get(key) != null) return;
        int maxDim = Math.max(320, ImageLoadLogic.tierWidth(widthPx) * 5 / 4);
        enqueue(key, key, null, true, ImageLoadLogic.PRIORITY_PREFETCH, MAIN_POOL,
                () -> fetchAndDecode(key, url, maxDim, 2_000_000, MAX_IMAGE_BYTES, true, true));
    }

    /** Off-screen avatar prefetch on the small lane, below visible. */
    public static void prefetchCircle(Context ctx, String rawUrl) {
        if (playbackActive) {
            prefetchDropped.incrementAndGet();
            return;
        }
        if (ctx == null || rawUrl == null || rawUrl.isEmpty()) return;
        initDisk(ctx);
        String url = ImageLoadLogic.avatarUrl(normalize(rawUrl), 96);
        String key = "c:" + url;
        if (CACHE.get(key) != null) return;
        enqueue(key, key, null, true, ImageLoadLogic.PRIORITY_SMALL_PREFETCH, SMALL_POOL,
                () -> {
                    Bitmap b = fetchAndDecode(key, url, 192, 200_000, MAX_IMAGE_BYTES, true, false);
                    return b == null ? null : cropCircle(b);
                });
    }

    /** Original-image URL: hdslb CDN size suffix (@...w_...h...) stripped. */
    public static String originalUrl(String rawUrl) {
        if (rawUrl == null) return "";
        return ImageLoadLogic.baseUrl(normalize(rawUrl));
    }

    private static String normalize(String rawUrl) {
        return rawUrl.startsWith("//") ? "https:" + rawUrl
                : rawUrl.replace("http://", "https://");
    }

    /** Download original image bytes (for saving); callback on a worker thread. */
    public static void downloadOriginal(String rawUrl, java.util.function.Consumer<byte[]> cb) {
        String url = originalUrl(rawUrl);
        MAIN_POOL.execute(new Task(ImageLoadLogic.PRIORITY_FAST_SCROLL, () -> {
            byte[] bytes = null;
            HttpURLConnection conn = null;
            try {
                conn = open(url);
                conn.setReadTimeout(20000);
                try (InputStream is = conn.getInputStream()) {
                    bytes = readBoundedBytes(is, 48 * 1024 * 1024);
                }
            } catch (Throwable ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
            cb.accept(bytes);
        }));
    }

    private static void loadInternal(ImageView target, String rawUrl, boolean circle,
                                     boolean emote, int wantW, int wantH,
                                     int priorityOverride) {
        if (target == null) return;
        if (circle) {
            // Placeholder and loaded avatar share bounds/crop exactly:
            // fixed-size view + CENTER_CROP + full-bleed circle bitmap.
            target.setScaleType(ImageView.ScaleType.CENTER_CROP);
            target.setAdjustViewBounds(false);
        }
        if (rawUrl == null || rawUrl.isEmpty()) {
            target.setTag(null);
            target.setImageDrawable(null);
            return;
        }
        initDisk(target.getContext());
        String url = normalize(rawUrl);
        int maxDim;
        if (circle) {
            int px = target.getWidth();
            if (px <= 0 && target.getLayoutParams() != null) px = target.getLayoutParams().width;
            url = ImageLoadLogic.avatarUrl(url, px);
            maxDim = 192;
        } else if (emote) {
            maxDim = 256;
        } else if (wantW > 0) {
            url = ImageLoadLogic.sizedUrl(url, wantW, wantH);
            maxDim = Math.max(320, ImageLoadLogic.tierWidth(wantW) * 5 / 4);
        } else {
            int px = target.getWidth();
            if (px <= 0 && target.getLayoutParams() != null) px = target.getLayoutParams().width;
            if (px > 0) {
                url = ImageLoadLogic.sizedUrl(url, px, 0);
                maxDim = Math.max(320, ImageLoadLogic.tierWidth(px) * 5 / 4);
            } else {
                int screenW = target.getResources().getDisplayMetrics().widthPixels;
                url = ImageLoadLogic.sizedUrl(url, screenW >= 1600 ? 1024 : 720, 0);
                maxDim = 1280;
            }
        }
        String cacheKey = (emote ? "e:" : circle ? "c:" : "r:") + url;
        target.setTag(cacheKey);
        target.animate().cancel();
        target.setAlpha(1f);

        Bitmap cached = CACHE.get(cacheKey);
        if (cached != null) {
            memHits.incrementAndGet();
            target.setImageBitmap(cached);
            return;
        }
        // Progressive placeholder: another cached tier of this image,
        // else a flat cover colour (avatars stay transparent so the
        // letter avatar behind them shows through).
        Bitmap placeholder = null;
        synchronized (BASE_INDEX) {
            String otherKey = BASE_INDEX.get(ImageLoadLogic.baseUrl(url));
            if (otherKey != null && !otherKey.equals(cacheKey)) {
                placeholder = CACHE.get(otherKey);
            }
        }
        boolean isHardwarePlaceholder = placeholder != null
                && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
                && placeholder.getConfig() == Bitmap.Config.HARDWARE;
        if (placeholder != null && (!circle || !isHardwarePlaceholder)) {
            // A cached rect tier must not show square in a circular avatar
            // and then jump to a circle when the avatar tier lands.
            target.setImageBitmap(circle ? cropCircle(placeholder) : placeholder);
        } else {
            target.setImageDrawable(circle || emote ? null : new ColorDrawable(
                    androidx.core.content.ContextCompat.getColor(
                            target.getContext(), R.color.cinema_surface_3)));
        }

        boolean small = circle || emote;
        int priority = priorityOverride >= 0 ? priorityOverride
                : small ? ImageLoadLogic.PRIORITY_SMALL_VISIBLE
                : ImageLoadLogic.visiblePriority(fastScrolling);
        final String fetchUrl = url;
        final int decodeMax = maxDim;
        enqueue(cacheKey, cacheKey, target, false, priority,
                small ? SMALL_POOL : MAIN_POOL,
                () -> {
                    Bitmap b = fetchAndDecode(cacheKey, fetchUrl, decodeMax,
                            small ? 200_000 : 2_000_000, MAX_IMAGE_BYTES, true, !circle);
                    if (b != null && circle) {
                        Bitmap circ = cropCircle(b);
                        if (circ != b) b.recycle();
                        b = circ;
                    }
                    return b;
                });
    }

    private interface Fetcher { Bitmap fetch(); }

    private static void enqueue(String cacheKey, String deliverTag, ImageView target,
                                boolean prefetch, int priority,
                                ThreadPoolExecutor pool, Fetcher fetcher) {
        enqueue(cacheKey, deliverTag, target, prefetch, priority, pool, fetcher, null);
    }

    /** Merge duplicates; a visible waiter upgrades a queued
     *  prefetch/fast-scroll task to its own priority. */
    private static void enqueue(String cacheKey, String deliverTag, ImageView target,
                                boolean prefetch, int priority,
                                ThreadPoolExecutor pool, Fetcher fetcher,
                                java.util.function.Consumer<ImageView> onDelivered) {
        Entry entry;
        Task taskToRun;
        synchronized (IN_FLIGHT) {
            entry = IN_FLIGHT.get(cacheKey);
            if (entry != null) {
                deduped.incrementAndGet();
                if (target != null) {
                    entry.waiters.add(new java.lang.ref.WeakReference<>(target));
                }
                if (!prefetch && entry.prefetch) entry.prefetch = false;
                if (target != null) entry.deliverTag = deliverTag;
                if (priority < entry.priority && entry.task != null
                        && entry.pool != null && entry.pool.remove(entry.task)) {
                    // Still queued: requeue at the higher priority.
                    if (entry.prefetchQueued) {
                        entry.prefetchQueued = false;
                        QUEUED_PREFETCH.decrementAndGet();
                    }
                    entry.priority = priority;
                    entry.pool = pool;
                    final Entry taskEntry = entry;
                    entry.task = new Task(priority, () -> runEntry(taskEntry, fetcher, onDelivered));
                    pool.execute(entry.task);
                }
                return;
            }
            if (prefetch && QUEUED_PREFETCH.get() > 32) {
                prefetchDropped.incrementAndGet();
                return;
            }
            entry = new Entry(cacheKey, deliverTag);
            entry.prefetch = prefetch;
            entry.priority = priority;
            entry.pool = pool;
            if (target != null) entry.waiters.add(new java.lang.ref.WeakReference<>(target));
            if (prefetch) {
                entry.prefetchQueued = true;
                QUEUED_PREFETCH.incrementAndGet();
            }
            final Entry taskEntry = entry;
            taskToRun = new Task(priority, () -> runEntry(taskEntry, fetcher, onDelivered));
            entry.task = taskToRun;
            IN_FLIGHT.put(cacheKey, entry);
        }
        pool.execute(taskToRun);
    }

    private static void runEntry(Entry entry, Fetcher fetcher,
                                 java.util.function.Consumer<ImageView> onDelivered) {
        boolean shouldFetch;
        synchronized (IN_FLIGHT) {
            if (entry.prefetchQueued) {
                entry.prefetchQueued = false;
                QUEUED_PREFETCH.decrementAndGet();
            }
            // Fast-scroll skip: nobody on screen wants this any more.
            shouldFetch = ImageLoadLogic.shouldFetchQueued(entry.liveWaiters(), entry.prefetch);
            if (!shouldFetch) {
                IN_FLIGHT.remove(entry.cacheKey, entry);
            }
        }
        if (!shouldFetch) {
            cancelledQueued.incrementAndGet();
            return;
        }
        Bitmap bmp = null;
        try {
            bmp = fetcher.fetch();
        } catch (Throwable ignored) {
        }
        if (bmp != null) {
            CACHE.put(entry.cacheKey, bmp);
            synchronized (BASE_INDEX) {
                String key = entry.cacheKey;
                int colon = key.indexOf(':');
                if (colon >= 0) {
                    BASE_INDEX.put(ImageLoadLogic.baseUrl(key.substring(colon + 1)), key);
                }
            }
        }
        final Bitmap finalBmp = bmp;
        MAIN.post(() -> {
            List<java.lang.ref.WeakReference<ImageView>> waitersSnapshot;
            String deliverTagSnapshot;
            synchronized (IN_FLIGHT) {
                IN_FLIGHT.remove(entry.cacheKey, entry);
                waitersSnapshot = new ArrayList<>(entry.waiters);
                deliverTagSnapshot = entry.deliverTag;
            }
            if (finalBmp == null) return;
            for (java.lang.ref.WeakReference<ImageView> ref : waitersSnapshot) {
                ImageView t = ref.get();
                if (t != null && deliverTagSnapshot.equals(t.getTag())) {
                    t.setAlpha(1f);
                    t.setImageBitmap(finalBmp);
                    if (onDelivered != null) onDelivered.accept(t);
                }
            }
        });
    }

    /** Disk cache first, then network; decode capped by display size. */
    private static Bitmap fetchAndDecode(String cacheKey, String urlStr, int maxDim,
                                         long maxPixels, int maxBytes, boolean useDisk,
                                         boolean allowHardware) {
        byte[] bytes = useDisk ? readDisk(cacheKey) : null;
        if (bytes != null) {
            Bitmap bmp = decode(bytes, maxDim, maxPixels, allowHardware);
            if (bmp != null) {
                diskHits.incrementAndGet();
                return bmp;
            }
            File f = diskFile(cacheKey); // corrupt entry: drop, refetch
            if (f != null) f.delete();
        }
        bytes = fetchBytes(urlStr, maxBytes);
        if (bytes == null) bytes = fetchBytes(urlStr, maxBytes);
        if (bytes == null) return null;
        networkFetches.incrementAndGet();
        networkBytes.addAndGet(bytes.length);
        if (useDisk) writeDisk(cacheKey, bytes);
        return decode(bytes, maxDim, maxPixels, allowHardware);
    }

    private static HttpURLConnection open(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(6000);
        conn.setReadTimeout(8000);
        conn.setRequestProperty("Referer", "https://www.bilibili.com/");
        conn.setRequestProperty("User-Agent", "Mozilla/5.0");
        conn.setRequestProperty("Accept", "image/webp,image/*,*/*;q=0.8");
        return conn;
    }

    private static byte[] fetchBytes(String urlStr, int maxBytes) {
        HttpURLConnection conn = null;
        try {
            conn = open(urlStr);
            try (InputStream is = conn.getInputStream()) {
                return readBoundedBytes(is, maxBytes);
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static Bitmap decode(byte[] bytes, int maxDim, long maxPixels, boolean allowHardware) {
        if (bytes == null || bytes.length == 0) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = ImageLoadLogic.sampleSize(
                bounds.outWidth, bounds.outHeight, maxDim, maxPixels);
        if (lowRamMode && allowHardware) {
            // 2 B/px RGB_565 halves cover memory and upload cost on low-RAM ARMv7 TV boxes.
            // (allowHardware is false for circular avatars, which keep ARGB_8888 alpha.)
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
        } else if (allowHardware && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            // Hardware-backed GPU bitmaps on Android P+ keep pixel memory off the Java heap
            // and eliminate CPU->GPU texture upload hitches during fast scrolling.
            opts.inPreferredConfig = Bitmap.Config.HARDWARE;
        } else {
            // ARGB_8888 to avoid RGB_565 colour banding on large screens.
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
    }

    // ---- disk cache (encoded bytes, LRU by last-modified) ----

    private static void initDisk(Context ctx) {
        if (ctx == null || diskDir != null) return;
        synchronized (ImageLoader.class) {
            if (diskDir != null) return;
            try {
                File dir = new File(ctx.getApplicationContext().getCacheDir(), "bili_img_cache");
                if (!dir.exists()) dir.mkdirs();
                diskDir = dir;
                // One background scan to seed the size estimate.
                SMALL_POOL.execute(new Task(ImageLoadLogic.PRIORITY_SMALL_PREFETCH, () -> {
                    long total = 0;
                    File[] files = dir.listFiles();
                    if (files != null) for (File f : files) total += f.length();
                    diskBytes.set(total);
                }));
            } catch (Throwable ignored) {
            }
        }
    }

    private static File diskFile(String cacheKey) {
        File dir = diskDir;
        if (dir == null) return null;
        try {
            MessageDigest md = SHA256_LOCAL.get();
            if (md == null) return null;
            md.reset();
            byte[] digest = md.digest(cacheKey.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            char[] hex = new char[digest.length * 2];
            for (int i = 0; i < digest.length; i++) {
                int v = digest[i] & 0xFF;
                hex[i * 2] = HEX[v >>> 4];
                hex[i * 2 + 1] = HEX[v & 0x0F];
            }
            return new File(dir, new String(hex) + ".img");
        } catch (Throwable e) {
            return null;
        }
    }

    private static byte[] readDisk(String cacheKey) {
        File f = diskFile(cacheKey);
        if (f == null || !f.isFile() || f.length() == 0
                || f.length() > MAX_IMAGE_BYTES) return null;
        try (InputStream is = new FileInputStream(f)) {
            byte[] bytes = readBoundedBytes(is, MAX_IMAGE_BYTES);
            if (bytes != null && System.currentTimeMillis() - f.lastModified() > 86_400_000L) {
                f.setLastModified(System.currentTimeMillis());
            }
            return bytes;
        } catch (Throwable e) {
            return null;
        }
    }

    private static void writeDisk(String cacheKey, byte[] bytes) {
        File f = diskFile(cacheKey);
        if (f == null || bytes.length == 0) return;
        try {
            File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
            try (FileOutputStream os = new FileOutputStream(tmp)) {
                os.write(bytes);
            }
            long oldLen = f.isFile() ? f.length() : 0;
            if (tmp.renameTo(f)) {
                if (diskBytes.get() >= 0) diskBytes.addAndGet(bytes.length - oldLen);
                trimDisk();
            } else {
                tmp.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void trimDisk() {
        File dir = diskDir;
        long total = diskBytes.get();
        if (dir == null || total < 0) return;
        long evict = ImageLoadLogic.diskBytesToEvict(total, DISK_CAP_BYTES);
        if (evict <= 0) return;
        File[] files = dir.listFiles((d, name) -> name.endsWith(".img"));
        if (files == null) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (File f : files) {
            if (evict <= 0) break;
            long len = f.length();
            if (f.delete()) {
                evict -= len;
                diskBytes.addAndGet(-len);
            }
        }
    }

    private static byte[] readBoundedBytes(InputStream is, int maxBytes) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = is.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) return null;
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    private static Bitmap cropCircle(Bitmap src) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
                && src.getConfig() == Bitmap.Config.HARDWARE) {
            return src;
        }
        int size = Math.min(src.getWidth(), src.getHeight());
        if (size <= 0) return src;
        int outSize = Math.min(size, 192);
        Bitmap out = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float r = outSize / 2f;
        canvas.drawCircle(r, r, r, paint);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        int x0 = (src.getWidth() - size) / 2;
        int y0 = (src.getHeight() - size) / 2;
        canvas.drawBitmap(src, new Rect(x0, y0, x0 + size, y0 + size),
                new Rect(0, 0, outSize, outSize), paint);
        return out;
    }
}

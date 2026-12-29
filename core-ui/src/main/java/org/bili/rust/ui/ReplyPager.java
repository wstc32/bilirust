package org.bili.rust.ui;

import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.io.ByteArrayOutputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Streams the remaining pages of one comment sort order into a {@link ReplyAdapter}.
 *
 * The first page is loaded separately by the player (WBI main, up to 30 items, returning a
 * {@code nextOffset} cursor). This pager then keeps walking the WBI cursor chain and appends every
 * page as soon as it arrives (de-duplicated by rpid), so expanding comments keeps loading the full
 * list instead of stopping after a handful of items. The legacy classic {@code pn} endpoint tops
 * out around 5000 items and is deliberately not used here.
 *
 * For the "hot" sort order (mode 3) the WBI cursor is a plain page number encoded as protobuf
 * ({@code 08 01 22 02 08 <page>}), so pages can be fetched 4 at a time and re-ordered in memory,
 * cutting the full 300k-comment crawl from tens of minutes to several. The "latest" sort order
 * (mode 2) uses a stateful cursor that can only be followed sequentially.
 *
 * Extreme videos are protected by a soft memory guard: the stream pauses automatically once the
 * item count or heap usage crosses the guard, and the caller can {@link #resume()} when the user
 * asks to keep loading.
 */
public final class ReplyPager {
    public interface Listener {
        void onStateChanged(int loaded, int totalHint, boolean done, boolean paused, boolean error);
    }

    /** Destination the streamed pages are appended into (a RecyclerView adapter, TV list, ...). */
    public interface Sink {
        int size();
        int append(List<BiliModels.ReplyItem> items);
    }

    private static final String TAG = "ReplyPager";

    /** Initial soft cap; each explicit user resume raises it so a huge thread can still continue. */
    public static final int SOFT_LIMIT = 100000;
    private static final int SOFT_LIMIT_STEP = 30000;

    private static final int MAX_WORKERS = 4;
    private static final int MAX_RETRIES_PER_PAGE = 6;
    private static final long RETRY_BASE_MS = 450L;
    private static final long RETRY_RISK_MS = 1500L;

    private final BiliRepository repo;
    private final Sink sink;
    private final long aid;
    private final int sortMode;
    private final int totalHint;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());

    /** Parallel page-number mode (hot sort) state. */
    private final boolean parallel;
    private final TreeMap<Integer, List<BiliModels.ReplyItem>> buffered = new TreeMap<>();
    private final Map<Integer, Integer> pageRetries = new HashMap<>();
    private final java.util.TreeSet<Integer> pendingRetryPages = new java.util.TreeSet<>();
    private int scheduledRetries = 0;
    private int nextPage;
    private int flushPage;
    private int endPage = Integer.MAX_VALUE;
    private int inFlight = 0;

    /** Sequential cursor mode (latest sort) state. */
    private String cursor;
    private boolean seqInFlight = false;

    private int generation = 0;
    private boolean started = false;
    private boolean running = false;
    private boolean done = false;
    private boolean paused = false;
    private boolean error = false;
    private boolean cancelled = false;
    private int retries = 0;

    private int softLimit = SOFT_LIMIT;
    private float heapLimitRatio = 0.72f;

    public ReplyPager(BiliRepository repo, ReplyAdapter adapter, long aid, int sortMode,
                      int totalHint, String firstNextOffset, Listener listener) {
        this(repo, new Sink() {
            @Override public int size() { return adapter.getRootCount(); }
            @Override public int append(List<BiliModels.ReplyItem> items) { return adapter.appendItems(items); }
        }, aid, sortMode, totalHint, firstNextOffset, listener);
    }

    public ReplyPager(BiliRepository repo, Sink sink, long aid, int sortMode,
                      int totalHint, String firstNextOffset, Listener listener) {
        this.repo = repo;
        this.sink = sink;
        this.aid = aid;
        this.sortMode = sortMode;
        this.totalHint = Math.max(0, totalHint);
        this.listener = listener;
        String first = firstNextOffset == null ? "" : firstNextOffset;
        this.cursor = first;
        int page = sortMode == 3 ? decodePageCursor(first) : -1;
        this.parallel = page > 0;
        if (this.parallel) {
            this.nextPage = page;
            this.flushPage = page;
        } else if (first.isEmpty()) {
            this.done = true;
        }
    }

    public boolean isDone() {
        return done;
    }

    public boolean isPaused() {
        return paused && !done && !error;
    }

    public boolean isError() {
        return error;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    /** Starts (first call) or continues (after pause / error) streaming remaining comment pages. */
    public void resume() {
        if (cancelled || done) return;
        if (!started) {
            started = true;
            generation++;
        } else if (error) {
            error = false;
            retries = 0;
            generation++;
            inFlight = 0;
            seqInFlight = false;
            buffered.clear();
            pageRetries.clear();
            pendingRetryPages.clear();
            scheduledRetries = 0;
            if (parallel) {
                nextPage = flushPage;
                endPage = Integer.MAX_VALUE;
            }
        } else if (paused) {
            // Explicit user request to keep going after a memory/size guard pause: give it a bit
            // more room instead of immediately pausing again on the very next check.
            softLimit += SOFT_LIMIT_STEP;
            heapLimitRatio = Math.min(0.90f, heapLimitRatio + 0.06f);
        }
        paused = false;
        running = true;
        notifyState();
        pump();
    }

    /** Temporarily stops scheduling new page requests (e.g. comments collapsed). Keeps progress. */
    public void pause() {
        if (cancelled || done) return;
        paused = true;
        running = false;
        notifyState();
    }

    /** Abandons this run entirely (sort change, reload, activity destroyed). */
    public void cancel() {
        cancelled = true;
        running = false;
        paused = true;
        done = true;
        generation++;
        buffered.clear();
        pageRetries.clear();
        pendingRetryPages.clear();
        scheduledRetries = 0;
    }

    private void pump() {
        if (!running || paused || done || cancelled || error) return;
        if (memoryGuardHit()) {
            paused = true;
            running = false;
            notifyState();
            return;
        }
        if (parallel) {
            pumpParallel();
        } else {
            pumpSequential();
        }
    }

    // ---- Hot sort: page-number cursors fetched in parallel ----

    private void pumpParallel() {
        int maxPages = totalHint > 0 ? totalHint / 30 + 8 : Integer.MAX_VALUE;
        while (inFlight < MAX_WORKERS && !done && !paused && !cancelled && !error
                && !pendingRetryPages.isEmpty()) {
            Integer retryPage = pendingRetryPages.pollFirst();
            if (retryPage != null && retryPage <= endPage && retryPage >= flushPage
                    && !buffered.containsKey(retryPage)) {
                fetchPage(retryPage);
            }
        }
        while (inFlight < MAX_WORKERS && !done && !paused && !cancelled && !error) {
            if (nextPage > endPage || nextPage > maxPages) break;
            if (buffered.size() + inFlight >= MAX_WORKERS * 2) break;
            fetchPage(nextPage++);
        }
        if ((nextPage > endPage || nextPage > maxPages) && inFlight == 0
                && pendingRetryPages.isEmpty() && scheduledRetries == 0) {
            if (nextPage > maxPages) {
                endPage = Math.min(endPage, nextPage - 1);
            }
            flushReady();
            if (done) {
                notifyState();
            }
        }
    }

    private void fetchPage(final int page) {
        final int gen = generation;
        inFlight++;
        String offset = encodePageCursor(page);
        repo.getReplies(aid, offset, sortMode, new BiliRepository.Callback<BiliModels.ReplyPage>() {
            @Override
            public void onSuccess(BiliModels.ReplyPage result) {
                if (gen != generation || cancelled) return;
                inFlight = Math.max(0, inFlight - 1);
                pageRetries.remove(page);
                List<BiliModels.ReplyItem> items = result != null && result.items != null
                        ? result.items : Collections.<BiliModels.ReplyItem>emptyList();
                if (items.isEmpty()) {
                    endPage = Math.min(endPage, page - 1);
                } else {
                    buffered.put(page, items);
                }
                flushReady();
                if (!done && memoryGuardHit()) {
                    paused = true;
                    running = false;
                }
                notifyState();
                if (done) {
                    running = false;
                    return;
                }
                if (!paused) pump();
            }

            @Override
            public void onError(String message) {
                if (gen != generation || cancelled) return;
                inFlight = Math.max(0, inFlight - 1);
                String msg = message == null ? "" : message;
                int tries = pageRetries.containsKey(page) ? pageRetries.get(page) : 0;
                tries++;
                if (tries <= MAX_RETRIES_PER_PAGE && !done) {
                    pageRetries.put(page, tries);
                    scheduledRetries++;
                    long base = looksRateLimited(msg) ? RETRY_RISK_MS : RETRY_BASE_MS;
                    long delay = Math.min(8000L, base * tries);
                    handler.postDelayed(() -> {
                        if (gen != generation) return;
                        scheduledRetries = Math.max(0, scheduledRetries - 1);
                        if (cancelled || done || error) return;
                        if (!running || paused) {
                            pendingRetryPages.add(page);
                            return;
                        }
                        fetchPage(page);
                    }, delay);
                } else {
                    Log.w(TAG, "page " + page + " failed: " + msg);
                    error = true;
                    running = false;
                    generation++;
                    inFlight = 0;
                    scheduledRetries = 0;
                    pendingRetryPages.clear();
                    notifyState();
                }
            }
        });
    }

    private void flushReady() {
        while (flushPage <= endPage && buffered.containsKey(flushPage)) {
            List<BiliModels.ReplyItem> list = buffered.remove(flushPage);
            sink.append(list);
            flushPage++;
        }
        if (flushPage > endPage) {
            done = true;
            running = false;
            buffered.clear();
        }
    }

    // ---- Latest sort: stateful opaque cursor, followed one page at a time ----

    private void pumpSequential() {
        if (seqInFlight || cursor.isEmpty() || done) return;
        seqInFlight = true;
        fetchCursor(cursor);
    }

    private void fetchCursor(final String offset) {
        final int gen = generation;
        repo.getReplies(aid, offset, sortMode, new BiliRepository.Callback<BiliModels.ReplyPage>() {
            @Override
            public void onSuccess(BiliModels.ReplyPage page) {
                if (gen != generation || cancelled) return;
                seqInFlight = false;
                retries = 0;
                List<BiliModels.ReplyItem> items = page != null && page.items != null
                        ? page.items : Collections.<BiliModels.ReplyItem>emptyList();
                sink.append(items);
                String next = page != null && page.nextOffset != null ? page.nextOffset : "";
                boolean ended = page == null || page.isEnd || next.isEmpty() || items.isEmpty()
                        || next.equals(offset);
                if (ended) {
                    cursor = "";
                    done = true;
                    running = false;
                    notifyState();
                    return;
                }
                cursor = next;
                if (memoryGuardHit()) {
                    paused = true;
                    running = false;
                    notifyState();
                    return;
                }
                notifyState();
                pump();
            }

            @Override
            public void onError(String message) {
                if (gen != generation || cancelled) return;
                seqInFlight = false;
                String msg = message == null ? "" : message;
                retries++;
                if (retries <= MAX_RETRIES_PER_PAGE && !done) {
                    long base = looksRateLimited(msg) ? RETRY_RISK_MS : RETRY_BASE_MS;
                    long delay = Math.min(8000L, base * retries);
                    handler.postDelayed(() -> {
                        if (gen != generation || cancelled || done || error) return;
                        if (!running || paused) return;
                        pumpSequential();
                    }, delay);
                } else {
                    Log.w(TAG, "cursor " + offset + " failed: " + msg);
                    error = true;
                    running = false;
                    notifyState();
                }
            }
        });
    }

    // ---- helpers ----

    private static boolean looksRateLimited(String message) {
        String m = message.toLowerCase(Locale.ROOT);
        return m.contains("412") || m.contains("429") || m.contains("-352") || m.contains("-412")
                || m.contains("风控") || m.contains("频繁") || m.contains("拦截")
                || m.contains("rate") || m.contains("too many") || m.contains("访问权限");
    }

    /** Decodes the hot-sort WBI pagination cursor into its 1-based page number, or -1. */
    private static int decodePageCursor(String cursor) {
        if (cursor == null || cursor.isEmpty()) return -1;
        int page = -1;
        try {
            byte[] data = Base64.decode(cursor, Base64.DEFAULT);
            int i = 0;
            while (i < data.length) {
                int tag = data[i++] & 0xFF;
                int field = tag >>> 3;
                int wire = tag & 7;
                if (wire == 0) {
                    long v = 0;
                    int shift = 0;
                    while (i < data.length) {
                        int b = data[i++] & 0xFF;
                        v |= (long) (b & 0x7F) << shift;
                        if ((b & 0x80) == 0) break;
                        shift += 7;
                    }
                    if (field == 1 && v != 1) return -1;
                } else if (wire == 2) {
                    int len = 0;
                    int shift = 0;
                    while (i < data.length) {
                        int b = data[i++] & 0xFF;
                        len |= (b & 0x7F) << shift;
                        if ((b & 0x80) == 0) break;
                        shift += 7;
                    }
                    if (i + len > data.length) return -1;
                    if (field == 4) {
                        // inner message: 08 <varint page>
                        int j = i;
                        int end = i + len;
                        while (j < end) {
                            int t2 = data[j++] & 0xFF;
                            int f2 = t2 >>> 3;
                            int w2 = t2 & 7;
                            if (w2 == 0) {
                                long v = 0;
                                int sh = 0;
                                while (j < end) {
                                    int b = data[j++] & 0xFF;
                                    v |= (long) (b & 0x7F) << sh;
                                    if ((b & 0x80) == 0) break;
                                    sh += 7;
                                }
                                if (f2 == 1) page = (int) v;
                            } else {
                                break;
                            }
                        }
                        return page > 0 ? page : -1;
                    }
                    i += len;
                } else {
                    return -1;
                }
            }
        } catch (Exception ignored) {
            return -1;
        }
        return page > 0 ? page : -1;
    }

    /** Encodes a 1-based page number as the WBI hot-sort cursor ({@code 08 01 22 <len> 08 <page>}). */
    static String encodePageCursor(int page) {
        ByteArrayOutputStream inner = new ByteArrayOutputStream();
        inner.write(0x08);
        writeVarint(inner, page);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x08);
        out.write(0x01);
        out.write(0x22);
        writeVarint(out, inner.size());
        byte[] in = inner.toByteArray();
        out.write(in, 0, in.length);
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }

    private static void writeVarint(ByteArrayOutputStream out, int value) {
        int v = value;
        while (true) {
            if ((v & ~0x7F) == 0) {
                out.write(v);
                return;
            }
            out.write((v & 0x7F) | 0x80);
            v >>>= 7;
        }
    }

    private boolean memoryGuardHit() {
        int loaded = sink.size();
        if (loaded >= softLimit) return true;
        if (loaded < 4000) return false;
        Runtime rt = Runtime.getRuntime();
        long used = rt.totalMemory() - rt.freeMemory();
        long max = rt.maxMemory();
        return max > 0 && used > (long) (max * heapLimitRatio);
    }

    private void notifyState() {
        if (listener != null) {
            listener.onStateChanged(sink.size(), totalHint, done, paused && !done && !error, error);
        }
    }
}

package org.bili.rust.player;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.LongSparseArray;
import android.view.View;

import androidx.annotation.Nullable;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Next-Gen Cinema Danmaku Renderer (Zero-Flicker Full-Width 60fps Canvas):
 * - Continuous monotonic clock interpolation between ExoPlayer ticks (zero stutter/flicker)
 * - Full-width track scheduling across both portrait and landscape (never leaves right half empty)
 * - Stable track assignment so active danmaku never flicker out mid-flight
 * - Rounded double-layer cinema outline, sakura repeat-count merge pill, local sent sakura border
 * - Bottom fixed danmaku strictly respects subtitle safeZoneRatio
 */
public final class DanmakuOverlayView extends View {
    private static final int BASE_SCROLL_DURATION_MS = 8200;
    private static final int FIXED_DURATION_MS = 4000;
    private static final int MAX_TRACKS = 16;
    // Hard cap on simultaneously drawn items: dense rooms on weak
    // tablet GPUs (Mali-G57) must not turn into a text-raster storm.
    // Paired with uniform hash thinning so dense anime never cuts off the right half.
    private static final int MAX_DRAWN = 108;

    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selfBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF scratchRect = new RectF();

    private List<BiliModels.DanmakuItem> items = Collections.emptyList();
    private final Set<Long> selfSentIds = new HashSet<>();
    private final LongSparseArray<Integer> assignedTracks = new LongSparseArray<>();
    private final LongSparseArray<Float> measureCache = new LongSparseArray<>();
    private float measureCacheSize = -1f;
    private final float[] scrollTrackLastRight = new float[MAX_TRACKS];
    private final boolean[] topTrackUsed = new boolean[MAX_TRACKS];
    private final boolean[] bottomTrackUsed = new boolean[MAX_TRACKS];

    private long anchorPosMs = 0;
    private long anchorUptimeMs = 0;
    private boolean playing = false;
    private float playbackSpeed = 1.0f;

    private boolean enabled = true;
    // Live rooms: danmaku is wall-clock driven, never gated on the video
    // timeline (buffering / audio-only voice rooms froze it before).
    private boolean liveMode = false;
    private long lastLiveScheduledMs = 0L;
    private long liveEpochUptimeMs = 0L;
    private float textScale = 1.0f;
    private float speedFactor = 1.0f;
    private float safeZoneRatio = 0.92f;
    private int danmakuAlpha = 158;
    // Smart anti-occlusion mask (webmask): person silhouette punched out
    // of the danmaku layer. Null info = plain danmaku (graceful degrade).
    private BiliRepository maskRepo;
    private BiliModels.DmMaskInfo maskInfo;
    private boolean maskEnabled = true;
    private List<BiliModels.DmMaskFrame> maskFrames = Collections.emptyList();
    private long maskSegmentLoaded = -1;
    private long maskSegmentLoading = -1;
    private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Matrix maskMatrix = new android.graphics.Matrix();
    private String cachedMaskPathData;
    private android.graphics.Path cachedMaskPath;
    private int cachedMaskW = -1;
    private int cachedMaskH = -1;

    public void setMaskSource(BiliRepository repo, BiliModels.DmMaskInfo info, boolean enabledPref) {
        this.maskRepo = repo;
        this.maskInfo = info;
        this.maskEnabled = enabledPref;
        this.maskFrames = Collections.emptyList();
        this.maskSegmentLoaded = -1;
        this.maskSegmentLoading = -1;
        this.cachedMaskPathData = null;
        postInvalidateOnAnimation();
    }

    private void ensureMaskSegment(long curPosMs) {
        if (maskRepo == null || maskInfo == null || !maskEnabled) return;
        long seg = Math.max(0, curPosMs / 10000L);
        if (seg == maskSegmentLoaded || seg == maskSegmentLoading) return;
        maskSegmentLoading = seg;
        final long requestSeg = seg;
        maskRepo.getDmMaskSegment(maskInfo.maskUrl, seg,
                new BiliRepository.Callback<List<BiliModels.DmMaskFrame>>() {
                    @Override public void onSuccess(List<BiliModels.DmMaskFrame> data) {
                        post(() -> {
                            if (requestSeg == maskSegmentLoading) {
                                maskFrames = data != null ? data : Collections.emptyList();
                                maskSegmentLoaded = requestSeg;
                                maskSegmentLoading = -1;
                                cachedMaskPathData = null;
                                invalidate();
                            }
                        });
                    }
                    @Override public void onError(String message) {
                        post(() -> { if (requestSeg == maskSegmentLoading) maskSegmentLoading = -1; });
                    }
                });
    }

    private android.graphics.Path currentMaskPath(long curPosMs, int width, int height) {
        if (maskInfo == null || !maskEnabled || maskFrames.isEmpty()) return null;
        BiliModels.DmMaskFrame best = null;
        for (BiliModels.DmMaskFrame f : maskFrames) {
            if (f.timeMs <= curPosMs) best = f; else break;
        }
        if (best == null || best.path == null || best.path.isEmpty()) return null;
        if (best.path.equals(cachedMaskPathData) && width == cachedMaskW && height == cachedMaskH) {
            return cachedMaskPath;
        }
        try {
            android.graphics.Path raw = androidx.core.graphics.PathParser.createPathFromPathData(best.path);
            if (raw == null) return null;
            // Mask viewBox 320x180, transform translate(0,180) scale(0.1,-0.1)
            maskMatrix.reset();
            maskMatrix.postScale(0.1f, -0.1f);
            maskMatrix.postTranslate(0f, 180f);
            maskMatrix.postScale(width / 320f, height / 180f);
            android.graphics.Path scaled = new android.graphics.Path();
            raw.transform(maskMatrix, scaled);
            cachedMaskPathData = best.path;
            cachedMaskPath = scaled;
            cachedMaskW = width;
            cachedMaskH = height;
            return scaled;
        } catch (Throwable t) {
            return null;
        }
    }

    public DanmakuOverlayView(Context context) {
        super(context);
        init();
    }

    public DanmakuOverlayView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        float sp = getResources().getDisplayMetrics().scaledDensity;
        float baseSize = 17f * sp;
        textPaint.setTextSize(baseSize);
        textPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));

        strokePaint.setTextSize(baseSize);
        strokePaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeWidth(3.2f);
        strokePaint.setColor(Color.argb(205, 10, 10, 14));

        badgeBgPaint.setStyle(Paint.Style.FILL);
        badgeBgPaint.setColor(Color.argb(215, 216, 27, 96));

        badgeTextPaint.setColor(Color.WHITE);
        badgeTextPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));

        selfBorderPaint.setStyle(Paint.Style.STROKE);
        selfBorderPaint.setStrokeWidth(2.4f);
        selfBorderPaint.setColor(0xFFFB7299);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw || h != oldh) {
            assignedTracks.clear();
            postInvalidateOnAnimation();
        }
    }

    public void setDanmakuList(List<BiliModels.DanmakuItem> list) {
        if (list != null) {
            List<BiliModels.DanmakuItem> copy = new ArrayList<>(list);
            copy.sort(Comparator.comparingInt(a -> a.progressMs));
            this.items = copy;
        } else {
            this.items = Collections.emptyList();
        }
        assignedTracks.clear();
        postInvalidateOnAnimation();
    }

    public void appendDanmakuList(List<BiliModels.DanmakuItem> more) {
        if (more == null || more.isEmpty()) return;
        Set<Long> seenIds = new HashSet<>(items.size() + more.size());
        List<BiliModels.DanmakuItem> merged = new ArrayList<>(items.size() + more.size());
        for (BiliModels.DanmakuItem item : items) {
            seenIds.add(item.id);
            merged.add(item);
        }
        for (BiliModels.DanmakuItem item : more) {
            if (item != null && seenIds.add(item.id)) {
                merged.add(item);
            }
        }
        merged.sort(Comparator.comparingInt(a -> a.progressMs));
        this.items = merged;
        postInvalidateOnAnimation();
    }

    /** Instantly display a newly sent user danmaku with a subtle sakura border. */
    public void addLocalDanmaku(String text, int mode, int color) {
        if (text == null || text.trim().isEmpty()) return;
        long nowPos = getInterpolatedPositionMs();
        BiliModels.DanmakuItem item = new BiliModels.DanmakuItem();
        item.id = -System.nanoTime();
        item.progressMs = (int) Math.max(0, nowPos + 40);
        item.mode = mode;
        item.fontsize = 25;
        item.color = color == 0 ? 0xFFFFFF : color;
        item.content = text.trim();
        item.repeatCount = 1;
        selfSentIds.add(item.id);

        List<BiliModels.DanmakuItem> updated = new ArrayList<>(items.size() + 1);
        // Bound live growth: drop items long past their scroll window.
        int from = liveMode ? Math.max(0, items.size() - 240) : 0;
        updated.addAll(items.subList(from, items.size()));
        updated.add(item);
        updated.sort(Comparator.comparingInt(a -> a.progressMs));
        this.items = updated;
        if (!enabled) setDanmakuEnabled(true);
        postInvalidateOnAnimation();
    }

    /**
     * Incoming live danmaku from other viewers: queued and paced one by
     * one (see LiveDanmakuPacing), never marked as self, so it renders
     * with no border box. Only danmaku the user sent (addLocalDanmaku)
     * gets the sakura border. Bursts stagger instead of landing in the
     * same frame; a queue trailing the room too far drops the item.
     */
    public void addLiveDanmaku(String text) {
        if (text == null || text.trim().isEmpty()) return;
        long nowPos = getInterpolatedPositionMs();
        long at = LiveDanmakuPacing.schedule(nowPos, lastLiveScheduledMs);
        if (at < 0) return;
        lastLiveScheduledMs = at;
        BiliModels.DanmakuItem item = new BiliModels.DanmakuItem();
        item.id = -System.nanoTime();
        item.progressMs = (int) at;
        item.mode = 1;
        item.fontsize = 25;
        item.color = 0xFFFFFF;
        item.content = text.trim();
        item.repeatCount = 1;
        List<BiliModels.DanmakuItem> updated = new ArrayList<>(items.size() + 1);
        int from = Math.max(0, items.size() - 240);
        updated.addAll(items.subList(from, items.size()));
        updated.add(item);
        updated.sort(Comparator.comparingInt(a -> a.progressMs));
        this.items = updated;
        postInvalidateOnAnimation();
    }

    public void setLiveMode(boolean live) {
        if (liveMode == live) return;
        liveMode = live;
        if (live) {
            liveEpochUptimeMs = SystemClock.uptimeMillis();
            lastLiveScheduledMs = 0L;
            items = Collections.emptyList();
            assignedTracks.clear();
            postInvalidateOnAnimation();
        }
    }

    public boolean isLiveMode() {
        return liveMode;
    }

    public void setDanmakuEnabled(boolean enabled) {
        this.enabled = enabled;
        setVisibility(enabled ? VISIBLE : GONE);
        if (enabled) postInvalidateOnAnimation();
    }

    public boolean isDanmakuEnabled() {
        return enabled;
    }

    public void setTextScale(float scale) {
        this.textScale = Math.max(0.75f, Math.min(1.8f, scale));
        assignedTracks.clear();
        postInvalidateOnAnimation();
    }

    public void setSpeedFactor(float factor) {
        this.speedFactor = Math.max(0.65f, Math.min(1.6f, factor));
        assignedTracks.clear();
        postInvalidateOnAnimation();
    }

    public void setSafeZoneRatio(float ratio) {
        this.safeZoneRatio = Math.max(0.4f, Math.min(1.0f, ratio));
        assignedTracks.clear();
        postInvalidateOnAnimation();
    }

    public void setDanmakuAlpha(float alpha) {
        this.danmakuAlpha = Math.max(80, Math.min(255, Math.round(alpha * 255f)));
        strokePaint.setAlpha((int) (this.danmakuAlpha * 0.55f));
        badgeBgPaint.setAlpha((int) (this.danmakuAlpha * 0.92f));
        postInvalidateOnAnimation();
    }

    public void updatePosition(long posMs) {
        syncClock(posMs, playing, playbackSpeed);
    }

    public void syncClock(long posMs, boolean isPlaying, float speed) {
        if (liveMode) {
            if (enabled && !items.isEmpty()) postInvalidateOnAnimation();
            return;
        }
        long now = SystemClock.uptimeMillis();
        long prev = getInterpolatedPositionMs();
        // Avoid tiny clock jitter when playing smoothly; snap immediately on seek or pause
        if (!isPlaying || !this.playing || Math.abs(posMs - prev) > 180 || Math.abs(speed - this.playbackSpeed) > 0.05f) {
            this.anchorPosMs = posMs;
            this.anchorUptimeMs = now;
        }
        boolean prevPlaying = this.playing;
        this.playing = isPlaying;
        this.playbackSpeed = Math.max(0.25f, speed);
        if (enabled && !items.isEmpty()
                && (hasActiveOrUpcoming(posMs, BASE_SCROLL_DURATION_MS * 2) || prevPlaying != isPlaying)) {
            postInvalidateOnAnimation();
        }
    }

    private boolean hasActiveOrUpcoming(long posMs, int scrollDur) {
        int idx = findFirstIndex(items, posMs - scrollDur);
        return idx < items.size() && items.get(idx).progressMs <= posMs + 350L;
    }

    private long getInterpolatedPositionMs() {
        if (liveMode) {
            return Math.max(0L, SystemClock.uptimeMillis() - liveEpochUptimeMs);
        }
        if (!playing || anchorUptimeMs <= 0) return anchorPosMs;
        long delta = Math.max(0L, SystemClock.uptimeMillis() - anchorUptimeMs);
        return anchorPosMs + Math.round(delta * playbackSpeed);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!enabled || items.isEmpty()) return;

        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;

        long curPosMs = getInterpolatedPositionMs();
        float sp = getResources().getDisplayMetrics().scaledDensity;
        // ~3.8% of video height, capped at 20sp: the old 4.6%/26sp
        // made HD danmaku oversized (52px on the 1200p tablet) and
        // every glyph raster cost scales with area.
        float adaptiveBase = Math.min(19f * sp, Math.max(11f * sp, height * 0.034f)) * textScale;
        if (Math.abs(textPaint.getTextSize() - adaptiveBase) > 0.5f) {
            textPaint.setTextSize(adaptiveBase);
            strokePaint.setTextSize(adaptiveBase);
            strokePaint.setStrokeWidth(Math.max(1.5f, adaptiveBase * 0.09f));
            badgeTextPaint.setTextSize(adaptiveBase * 0.68f);
        }

        // Scale scroll duration slightly on wider landscape screens so speed feels natural across the whole width
        float widthScale = Math.max(1.0f, Math.min(1.45f, width / (380f * getResources().getDisplayMetrics().density)));
        int scrollDur = Math.max(1000, Math.round((BASE_SCROLL_DURATION_MS * widthScale) / speedFactor));
        float lineHeight = Math.max(12f, textPaint.getTextSize() * 1.36f);
        float safeBottomY = Math.max(lineHeight * 3f, height * safeZoneRatio);
        int maxRows = Math.max(1, Math.min(MAX_TRACKS, (int) (safeBottomY / lineHeight)));
        if (assignedTracks.size() > 4000) {
            assignedTracks.clear();
        }
        long windowStart = curPosMs - scrollDur;
        long windowEnd = curPosMs + 120;

        for (int t = 0; t < maxRows; t++) {
            scrollTrackLastRight[t] = Float.NEGATIVE_INFINITY;
            topTrackUsed[t] = false;
            bottomTrackUsed[t] = false;
        }
        float minGap = textPaint.getTextSize() * 1.8f;

        int startIdx = findFirstIndex(items, windowStart);
        int endIdx = findFirstIndex(items, windowEnd + 1);
        if (startIdx >= items.size() || startIdx >= endIdx) {
            return;
        }
        int windowCount = endIdx - startIdx;
        boolean needThinning = windowCount > MAX_DRAWN;

        ensureMaskSegment(curPosMs);
        android.graphics.Path maskPath = currentMaskPath(curPosMs, width, height);
        int layerSave = -1;
        if (maskPath != null) {
            layerSave = canvas.saveLayer(0, 0, width, height, null);
        }
        int drawn = 0;
        for (int i = startIdx; i < endIdx; i++) {
            if (drawn >= MAX_DRAWN) break;
            BiliModels.DanmakuItem d = items.get(i);
            if (d.progressMs < windowStart) continue;
            if (d.progressMs > windowEnd) break;

            long elapsed = curPosMs - d.progressMs;
            if (elapsed < 0) continue;

            long key = d.id != 0 ? d.id : (((long) d.progressMs << 20) ^ i);
            if (needThinning && assignedTracks.get(key) == null && !selfSentIds.contains(d.id)) {
                // Spread the MAX_DRAWN budget uniformly across the whole scroll window
                // instead of starving newer items on the right side of the screen.
                long h = ((key ^ (key >>> 30)) * 2654435761L) >>> 32;
                if ((h % windowCount) >= MAX_DRAWN) continue;
            }
            String text = d.content != null ? d.content : "";
            int rgb = d.color & 0xFFFFFF;
            textPaint.setColor((danmakuAlpha << 24) | (rgb == 0 ? 0xFFFFFF : rgb));

            // Per-item fontsize (18/25/36) relative to the 25 base,
            // clamped; paint size only changes when it must.
            float itemSize = adaptiveBase * Math.max(0.72f, Math.min(1.44f,
                    (d.fontsize > 0 ? d.fontsize : 25) / 25f));
            if (Math.abs(textPaint.getTextSize() - itemSize) > 0.5f) {
                textPaint.setTextSize(itemSize);
                strokePaint.setTextSize(itemSize);
                strokePaint.setStrokeWidth(Math.max(1.6f, itemSize * 0.10f));
                badgeTextPaint.setTextSize(itemSize * 0.68f);
            }
            long measureKey = key ^ ((long) Math.round(itemSize * 2f) << 48);
            Float cachedW = measureCache.get(measureKey);
            float mainW;
            if (cachedW != null) {
                mainW = cachedW;
            } else {
                mainW = textPaint.measureText(text);
                if (measureCache.size() > 600) measureCache.clear();
                measureCache.put(measureKey, mainW);
            }
            String badge = (!liveMode && d.repeatCount > 1) ? ("×" + d.repeatCount) : null;
            float badgeW = badge != null ? (badgeTextPaint.measureText(badge) + textPaint.getTextSize() * 0.7f) : 0f;
            float totalW = mainW + (badge != null ? badgeW + 8f : 0f);
            boolean isSelf = selfSentIds.contains(d.id);

            if (d.mode == 5) {
                if (elapsed > FIXED_DURATION_MS) continue;
                int track = pickFixedTrack(key, topTrackUsed, maxRows);
                if (track < 0) continue;
                topTrackUsed[track] = true;
                float x = (width - totalW) * 0.5f;
                float y = lineHeight * (track + 1);
                drawRichDanmaku(canvas, text, badge, x, y, mainW, badgeW, isSelf); drawn++;
            } else if (d.mode == 4) {
                if (elapsed > FIXED_DURATION_MS) continue;
                int track = pickFixedTrack(key, bottomTrackUsed, maxRows);
                if (track < 0) continue;
                bottomTrackUsed[track] = true;
                float x = (width - totalW) * 0.5f;
                float y = safeBottomY - lineHeight * track;
                drawRichDanmaku(canvas, text, badge, x, y, mainW, badgeW, isSelf); drawn++;
            } else if (d.mode == 6) {
                float progress = elapsed / (float) scrollDur;
                if (progress > 1.0f) continue;
                float x = -totalW + progress * (width + totalW);
                int track = pickScrollTrack(key, x, minGap, maxRows);
                if (track < 0) continue;
                float y = lineHeight * (track + 1);
                drawRichDanmaku(canvas, text, badge, x, y, mainW, badgeW, isSelf); drawn++;
            } else {
                float progress = elapsed / (float) scrollDur;
                if (progress > 1.0f) continue;
                float x = width - progress * (width + totalW);
                float rightEdge = x + totalW;
                int track = pickScrollTrack(key, x, minGap, maxRows);
                if (track < 0) {
                    if (liveMode && x > width - totalW) {
                        // No track whose tail has entered yet: hold this
                        // item at the gate and retry shortly, one by one,
                        // instead of overlapping or popping in mid-screen.
                        d.progressMs = (int) (curPosMs + 120L);
                    }
                    continue;
                }
                if (rightEdge > scrollTrackLastRight[track]) {
                    scrollTrackLastRight[track] = rightEdge;
                }
                float y = lineHeight * (track + 1);
                drawRichDanmaku(canvas, text, badge, x, y, mainW, badgeW, isSelf); drawn++;
            }
        }

        if (maskPath != null && layerSave >= 0) {
            maskPaint.setXfermode(new android.graphics.PorterDuffXfermode(
                    android.graphics.PorterDuff.Mode.DST_OUT));
            maskPaint.setColor(Color.BLACK);
            canvas.drawPath(maskPath, maskPaint);
            maskPaint.setXfermode(null);
            canvas.restoreToCount(layerSave);
        }
        // Keep driving smooth 60/120fps animation while playing; in live
        // mode keep going while recent danmaku is still on screen.
        boolean liveActive = liveMode && !items.isEmpty()
                && curPosMs - items.get(items.size() - 1).progressMs < scrollDur + 500L;
        if ((playing && (drawn > 0 || hasActiveOrUpcoming(curPosMs, scrollDur))) || liveActive) {
            postInvalidateOnAnimation();
        }
    }

    private void drawRichDanmaku(Canvas canvas, String text, @Nullable String badge,
                                 float x, float y, float mainW, float badgeW, boolean isSelf) {
        if (isSelf) {
            float ts = textPaint.getTextSize();
            scratchRect.set(x - 10f, y - ts * 0.95f, x + mainW + 10f, y + ts * 0.28f);
            canvas.drawRoundRect(scratchRect, ts * 0.5f, ts * 0.5f, selfBorderPaint);
        }
        canvas.drawText(text, x, y, strokePaint);
        canvas.drawText(text, x, y, textPaint);

        if (badge != null) {
            float ts = textPaint.getTextSize();
            float bx = x + mainW + 6f;
            scratchRect.set(bx, y - ts * 0.80f, bx + badgeW, y + ts * 0.14f);
            float r = (scratchRect.bottom - scratchRect.top) * 0.5f;
            canvas.drawRoundRect(scratchRect, r, r, badgeBgPaint);
            float bw = badgeTextPaint.measureText(badge);
            canvas.drawText(badge, bx + (badgeW - bw) * 0.5f, y - ts * 0.10f, badgeTextPaint);
        }
    }

    private int pickScrollTrack(long key, float x, float minGap, int maxRows) {
        Integer cached = assignedTracks.get(key);
        if (cached != null && cached >= 0 && cached < maxRows) {
            // Keep assigned danmaku stable across frames so it NEVER flickers mid-flight
            return cached;
        }
        for (int t = 0; t < maxRows; t++) {
            if (scrollTrackLastRight[t] + minGap <= x) {
                assignedTracks.put(key, t);
                return t;
            }
        }
        return -1;
    }

    private int pickFixedTrack(long key, boolean[] used, int maxRows) {
        Integer cached = assignedTracks.get(key);
        if (cached != null && cached >= 0 && cached < maxRows) {
            return used[cached] ? -1 : cached;
        }
        for (int t = 0; t < maxRows; t++) {
            if (!used[t]) {
                assignedTracks.put(key, t);
                return t;
            }
        }
        return -1;
    }

    private static int findFirstIndex(List<BiliModels.DanmakuItem> list, long targetMs) {
        int lo = 0;
        int hi = list.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (list.get(mid).progressMs < targetMs) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }
}

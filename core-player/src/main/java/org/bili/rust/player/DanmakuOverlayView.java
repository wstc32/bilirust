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
 * - Rounded double-layer cinema outline, sakura "×N" viral merge pill, local sent sakura border
 * - Bottom fixed danmaku strictly respects subtitle safeZoneRatio
 */
public final class DanmakuOverlayView extends View {
    private static final int BASE_SCROLL_DURATION_MS = 8200;
    private static final int FIXED_DURATION_MS = 4000;
    private static final int MAX_TRACKS = 14;

    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selfBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF scratchRect = new RectF();

    private List<BiliModels.DanmakuItem> items = Collections.emptyList();
    private final Set<Long> selfSentIds = new HashSet<>();
    private final LongSparseArray<Integer> assignedTracks = new LongSparseArray<>();
    private final float[] scrollTrackLastRight = new float[MAX_TRACKS];
    private final boolean[] topTrackUsed = new boolean[MAX_TRACKS];
    private final boolean[] bottomTrackUsed = new boolean[MAX_TRACKS];

    private long anchorPosMs = 0;
    private long anchorUptimeMs = 0;
    private boolean playing = false;
    private float playbackSpeed = 1.0f;

    private boolean enabled = true;
    private float textScale = 1.0f;
    private float speedFactor = 1.0f;
    private float safeZoneRatio = 0.72f;
    private int danmakuAlpha = 225;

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
        updated.addAll(items);
        updated.add(item);
        updated.sort(Comparator.comparingInt(a -> a.progressMs));
        this.items = updated;
        if (!enabled) setDanmakuEnabled(true);
        postInvalidateOnAnimation();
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
        this.safeZoneRatio = Math.max(0.4f, Math.min(0.95f, ratio));
        assignedTracks.clear();
        postInvalidateOnAnimation();
    }

    public void setDanmakuAlpha(float alpha) {
        this.danmakuAlpha = Math.max(80, Math.min(255, Math.round(alpha * 255f)));
        strokePaint.setAlpha((int) (this.danmakuAlpha * 0.85f));
        badgeBgPaint.setAlpha((int) (this.danmakuAlpha * 0.92f));
        postInvalidateOnAnimation();
    }

    public void updatePosition(long posMs) {
        syncClock(posMs, playing, playbackSpeed);
    }

    public void syncClock(long posMs, boolean isPlaying, float speed) {
        long now = SystemClock.uptimeMillis();
        long prev = getInterpolatedPositionMs();
        // Avoid tiny clock jitter when playing smoothly; snap immediately on seek or pause
        if (!isPlaying || !this.playing || Math.abs(posMs - prev) > 180 || Math.abs(speed - this.playbackSpeed) > 0.05f) {
            this.anchorPosMs = posMs;
            this.anchorUptimeMs = now;
        }
        this.playing = isPlaying;
        this.playbackSpeed = Math.max(0.25f, speed);
        if (enabled && !items.isEmpty()) {
            postInvalidateOnAnimation();
        }
    }

    private long getInterpolatedPositionMs() {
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
        float adaptiveBase = Math.min(26f * sp, Math.max(10f * sp, height * 0.046f)) * textScale;
        if (Math.abs(textPaint.getTextSize() - adaptiveBase) > 0.5f) {
            textPaint.setTextSize(adaptiveBase);
            strokePaint.setTextSize(adaptiveBase);
            strokePaint.setStrokeWidth(Math.max(2.0f, adaptiveBase * 0.12f));
            badgeTextPaint.setTextSize(adaptiveBase * 0.68f);
        }

        // Scale scroll duration slightly on wider landscape screens so speed feels natural across the whole width
        float widthScale = Math.max(1.0f, Math.min(1.45f, width / (380f * getResources().getDisplayMetrics().density)));
        int scrollDur = Math.max(1000, Math.round((BASE_SCROLL_DURATION_MS * widthScale) / speedFactor));
        float lineHeight = Math.max(12f, textPaint.getTextSize() * 1.44f);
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
        for (int i = startIdx; i < items.size(); i++) {
            BiliModels.DanmakuItem d = items.get(i);
            if (d.progressMs < windowStart) continue;
            if (d.progressMs > windowEnd) break;

            long elapsed = curPosMs - d.progressMs;
            if (elapsed < 0) continue;

            String text = d.content != null ? d.content : "";
            int rgb = d.color & 0xFFFFFF;
            textPaint.setColor((danmakuAlpha << 24) | (rgb == 0 ? 0xFFFFFF : rgb));

            float mainW = textPaint.measureText(text);
            String badge = d.repeatCount > 1 ? ("×" + d.repeatCount) : null;
            float badgeW = badge != null ? (badgeTextPaint.measureText(badge) + textPaint.getTextSize() * 0.7f) : 0f;
            float totalW = mainW + (badge != null ? badgeW + 8f : 0f);
            long key = d.id != 0 ? d.id : (((long) d.progressMs << 20) ^ i);
            boolean isSelf = selfSentIds.contains(d.id);

            if (d.mode == 5) {
                if (elapsed > FIXED_DURATION_MS) continue;
                int track = pickFixedTrack(key, topTrackUsed, maxRows);
                if (track < 0) continue;
                topTrackUsed[track] = true;
                float x = (width - totalW) * 0.5f;
                float y = lineHeight * (track + 1);
                drawRichDanmaku(canvas, text, badge, x, y, mainW, badgeW, isSelf);
            } else if (d.mode == 4) {
                if (elapsed > FIXED_DURATION_MS) continue;
                int track = pickFixedTrack(key, bottomTrackUsed, maxRows);
                if (track < 0) continue;
                bottomTrackUsed[track] = true;
                float x = (width - totalW) * 0.5f;
                float y = safeBottomY - lineHeight * track;
                drawRichDanmaku(canvas, text, badge, x, y, mainW, badgeW, isSelf);
            } else if (d.mode == 6) {
                float progress = elapsed / (float) scrollDur;
                if (progress > 1.0f) continue;
                float x = -totalW + progress * (width + totalW);
                int track = pickScrollTrack(key, x, minGap, maxRows);
                if (track < 0) continue;
                float y = lineHeight * (track + 1);
                drawRichDanmaku(canvas, text, badge, x, y, mainW, badgeW, isSelf);
            } else {
                float progress = elapsed / (float) scrollDur;
                if (progress > 1.0f) continue;
                float x = width - progress * (width + totalW);
                float rightEdge = x + totalW;
                int track = pickScrollTrack(key, x, minGap, maxRows);
                if (track < 0) continue;
                if (rightEdge > scrollTrackLastRight[track]) {
                    scrollTrackLastRight[track] = rightEdge;
                }
                float y = lineHeight * (track + 1);
                drawRichDanmaku(canvas, text, badge, x, y, mainW, badgeW, isSelf);
            }
        }

        // Keep driving smooth 60/120fps animation while playing
        if (playing) {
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

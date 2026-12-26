package org.bili.rust.player;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import org.bili.rust.bridge.BiliModels;

import java.util.List;

/**
 * High-energy danmaku density heatmap waveform drawn right above the video scrubber.
 */
public final class DanmakuHeatmapView extends View {
    private static final int BUCKETS = 48;
    private final float[] normalized = new float[BUCKETS];
    private final Path fillPath = new Path();
    private final Path strokePath = new Path();
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean hasData = false;

    public DanmakuHeatmapView(Context context) {
        super(context);
        init();
    }

    public DanmakuHeatmapView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(2f);
        strokePaint.setColor(0x88FFFFFF);
        fillPaint.setStyle(Paint.Style.FILL);
    }

    public void setDanmakuData(List<BiliModels.DanmakuItem> list, long durationMs) {
        for (int i = 0; i < BUCKETS; i++) normalized[i] = 0f;
        hasData = false;
        if (list == null || list.isEmpty()) {
            invalidate();
            return;
        }
        long maxMs = durationMs > 0 ? durationMs : 1;
        if (durationMs <= 0) {
            for (BiliModels.DanmakuItem d : list) {
                if (d.progressMs > maxMs) maxMs = d.progressMs;
            }
        }
        int[] counts = new int[BUCKETS];
        int peak = 1;
        for (BiliModels.DanmakuItem d : list) {
            int idx = (int) ((Math.max(0, d.progressMs) * (BUCKETS - 1)) / Math.max(1, maxMs));
            if (idx >= 0 && idx < BUCKETS) {
                counts[idx]++;
                if (counts[idx] > peak) peak = counts[idx];
            }
        }
        for (int i = 0; i < BUCKETS; i++) {
            normalized[i] = counts[i] / (float) peak;
        }
        hasData = true;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (h > 0) {
            fillPaint.setShader(new LinearGradient(
                    0, 0, 0, h,
                    0x55FFFFFF, 0x05FFFFFF,
                    Shader.TileMode.CLAMP
            ));
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!hasData) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        fillPath.reset();
        strokePath.reset();
        float stepX = w / (float) (BUCKETS - 1);
        float baseline = h - 1f;
        fillPath.moveTo(0, baseline);

        for (int i = 0; i < BUCKETS; i++) {
            float x = i * stepX;
            float y = baseline - normalized[i] * (h * 0.82f) - 2f;
            if (i == 0) {
                fillPath.lineTo(x, y);
                strokePath.moveTo(x, y);
            } else {
                float prevX = (i - 1) * stepX;
                float prevY = baseline - normalized[i - 1] * (h * 0.82f) - 2f;
                float midX = (prevX + x) * 0.5f;
                fillPath.quadTo(prevX, prevY, midX, (prevY + y) * 0.5f);
                strokePath.quadTo(prevX, prevY, midX, (prevY + y) * 0.5f);
            }
        }
        fillPath.lineTo(w, baseline);
        fillPath.close();

        canvas.drawPath(fillPath, fillPaint);
        canvas.drawPath(strokePath, strokePaint);
    }
}

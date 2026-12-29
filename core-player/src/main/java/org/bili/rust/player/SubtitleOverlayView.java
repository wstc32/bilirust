package org.bili.rust.player;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.Nullable;

import org.bili.rust.bridge.BiliModels;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Lightweight, non-interactive Canvas/StaticLayout subtitle renderer overlay.
 * Supports customizable font size, color, stroke, background pill, bold, and bottom offset.
 */
public final class SubtitleOverlayView extends View {
    public static final class Style {
        public int fontSizeSp = 18;
        public int textColor = 0xFFFFFFFF;
        public int strokeColor = 0xFF000000;
        public float strokeWidthDp = 2.5f;
        public int bgColor = 0x88000000;
        public boolean removeBg = false;
        public int bottomOffsetPercent = 10;
        public boolean bold = true;

        public Style copy() {
            Style s = new Style();
            s.fontSizeSp = this.fontSizeSp;
            s.textColor = this.textColor;
            s.strokeColor = this.strokeColor;
            s.strokeWidthDp = this.strokeWidthDp;
            s.bgColor = this.bgColor;
            s.removeBg = this.removeBg;
            s.bottomOffsetPercent = this.bottomOffsetPercent;
            s.bold = this.bold;
            return s;
        }
    }

    private final List<BiliModels.SubtitleCue> cues = new ArrayList<>();
    private final TextPaint fillPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint strokePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bgRect = new RectF();

    private Style style = new Style();
    private boolean subtitleEnabled = false;
    private String currentText = "";
    private long lastPosMs = -1L;

    public SubtitleOverlayView(Context context) {
        super(context);
        init();
    }

    public SubtitleOverlayView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        applyStylePaints();
    }

    private void applyStylePaints() {
        float density = getResources().getDisplayMetrics().density;
        float textPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, Math.max(10, Math.min(40, style.fontSizeSp)),
                getResources().getDisplayMetrics());
        Typeface tf = style.bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;

        fillPaint.setTextSize(textPx);
        fillPaint.setColor(style.textColor);
        fillPaint.setTypeface(tf);
        fillPaint.setStyle(Paint.Style.FILL);

        strokePaint.setTextSize(textPx);
        strokePaint.setColor(style.strokeColor);
        strokePaint.setTypeface(tf);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeWidth(Math.max(0f, style.strokeWidthDp) * density);

        bgPaint.setColor(style.bgColor);
        bgPaint.setStyle(Paint.Style.FILL);
    }

    public void setStyle(Style newStyle) {
        this.style = newStyle != null ? newStyle.copy() : new Style();
        applyStylePaints();
        invalidate();
    }

    public Style getStyle() {
        return style.copy();
    }

    public void setSubtitleEnabled(boolean enabled) {
        if (this.subtitleEnabled == enabled) return;
        this.subtitleEnabled = enabled;
        if (!enabled) {
            if (!currentText.isEmpty()) {
                currentText = "";
                invalidate();
            }
        } else if (lastPosMs >= 0) {
            updatePosition(lastPosMs);
        }
    }

    public boolean isSubtitleEnabled() {
        return subtitleEnabled;
    }

    public void setCues(@Nullable List<BiliModels.SubtitleCue> newCues) {
        cues.clear();
        if (newCues != null) {
            cues.addAll(newCues);
            Collections.sort(cues, (a, b) -> Long.compare(a.fromMs, b.fromMs));
        }
        currentText = "";
        if (subtitleEnabled && lastPosMs >= 0) {
            updatePosition(lastPosMs);
        } else {
            invalidate();
        }
    }

    public void clearCues() {
        cues.clear();
        if (!currentText.isEmpty()) {
            currentText = "";
            invalidate();
        }
    }

    public void updatePosition(long posMs) {
        lastPosMs = posMs;
        if (!subtitleEnabled || cues.isEmpty()) {
            if (!currentText.isEmpty()) {
                currentText = "";
                invalidate();
            }
            return;
        }
        StringBuilder sb = null;
        for (int i = 0; i < cues.size(); i++) {
            BiliModels.SubtitleCue cue = cues.get(i);
            if (cue.fromMs > posMs) {
                break;
            }
            if (posMs <= cue.toMs && cue.content != null && !cue.content.isEmpty()) {
                if (sb == null) {
                    sb = new StringBuilder(cue.content);
                } else {
                    sb.append('\n').append(cue.content);
                }
            }
        }
        String next = sb != null ? sb.toString() : "";
        if (!next.equals(currentText)) {
            currentText = next;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!subtitleEnabled || currentText.isEmpty()) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float d = getResources().getDisplayMetrics().density;
        int maxTextWidth = Math.max(1, (int) (w * 0.88f));
        StaticLayout fillLayout = StaticLayout.Builder
                .obtain(currentText, 0, currentText.length(), fillPaint, maxTextWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(true)
                .setLineSpacing(2f * d, 1.0f)
                .build();

        float maxLineW = 0f;
        for (int i = 0; i < fillLayout.getLineCount(); i++) {
            float lw = fillLayout.getLineWidth(i);
            if (lw > maxLineW) maxLineW = lw;
        }
        int totalH = fillLayout.getHeight();
        float bottomMargin = h * (Math.max(2, Math.min(45, style.bottomOffsetPercent)) / 100f);
        float topY = Math.max(8f * d, h - bottomMargin - totalH);
        float layoutX = (w - maxTextWidth) / 2f;

        if (!style.removeBg && Color.alpha(style.bgColor) > 0) {
            float padH = 10f * d;
            float padV = 4f * d;
            float left = (w - maxLineW) / 2f - padH;
            float right = (w + maxLineW) / 2f + padH;
            bgRect.set(
                    Math.max(4f * d, left),
                    Math.max(4f * d, topY - padV),
                    Math.min(w - 4f * d, right),
                    Math.min(h - 4f * d, topY + totalH + padV)
            );
            canvas.drawRoundRect(bgRect, 6f * d, 6f * d, bgPaint);
        }

        canvas.save();
        canvas.translate(layoutX, topY);
        if (style.strokeWidthDp > 0f && Color.alpha(style.strokeColor) > 0) {
            StaticLayout strokeLayout = StaticLayout.Builder
                    .obtain(currentText, 0, currentText.length(), strokePaint, maxTextWidth)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setIncludePad(true)
                    .setLineSpacing(2f * d, 1.0f)
                    .build();
            strokeLayout.draw(canvas);
        }
        fillLayout.draw(canvas);
        canvas.restore();
    }
}

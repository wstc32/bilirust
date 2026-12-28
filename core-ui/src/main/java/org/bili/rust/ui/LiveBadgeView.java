package org.bili.rust.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Animated live badge: three equalizer bars + label, official-style.
 *  Static when motion is off or power-save is on. */
public final class LiveBadgeView extends LinearLayout {
    private final Bars bars;
    private ValueAnimator animator;

    public LiveBadgeView(Context ctx, float textSp) {
        super(ctx);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(ThemeHelper.brandPink(ctx));
        bg.setCornerRadius(IconHelper.dp(ctx, 999));
        setBackground(bg);
        int padH = IconHelper.dp(ctx, Math.max(6f, textSp * 0.6f));
        setPadding(padH, IconHelper.dp(ctx, 4), padH, IconHelper.dp(ctx, 4));
        bars = new Bars(ctx);
        addView(bars, new LayoutParams(IconHelper.dp(ctx, Math.max(10f, textSp * 1.1f)), IconHelper.dp(ctx, 11)));
        TextView label = new TextView(ctx);
        label.setText("直播中");
        label.setTextSize(textSp);
        label.setTextColor(0xFFFFFFFF);
        label.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        label.setSingleLine(true);
        label.setMaxLines(1);
        label.setIncludeFontPadding(false);
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(IconHelper.dp(ctx, 3));
        addView(label, lp);
        setContentDescription("直播中");
    }

    private boolean motionAllowed() {
        if (!MotionHelper.enabled(getContext())) return false;
        PowerManager pm = (PowerManager) getContext().getSystemService(Context.POWER_SERVICE);
        return pm == null || !pm.isPowerSaveMode();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!motionAllowed()) { bars.phase = 0.35f; bars.invalidate(); return; }
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(900);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> { bars.phase = (float) a.getAnimatedValue(); bars.invalidate(); });
        animator.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (animator != null) { animator.cancel(); animator = null; }
        super.onDetachedFromWindow();
    }

    private static final class Bars extends View {
        float phase = 0.35f;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Bars(Context ctx) { super(ctx); paint.setColor(0xFFFFFFFF); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float bw = w * 0.18f;
            for (int i = 0; i < 3; i++) {
                double t = (phase + i * 0.33) % 1.0;
                float frac = 0.35f + 0.65f * (float) Math.abs(Math.sin(t * Math.PI));
                float bh = h * frac;
                float x = i * (w / 3f) + (w / 3f - bw) / 2f;
                c.drawRoundRect(x, h - bh, x + bw, h, bw / 2f, bw / 2f, paint);
            }
        }
    }
}

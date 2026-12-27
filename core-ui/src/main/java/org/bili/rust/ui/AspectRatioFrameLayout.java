package org.bili.rust.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Fluid AspectRatio container (defaults to 16:9, dynamically adapts to portrait/vertical videos
 * with optional maxHeight cap so detail feeds remain ergonomic).
 */
public final class AspectRatioFrameLayout extends FrameLayout {
    private boolean fullBleed = false;
    private float aspectRatio = 16f / 9f;
    private int maxHeightPx = 0;
    private int fixedHeightPx = 0;

    public AspectRatioFrameLayout(@NonNull Context context) {
        super(context);
    }

    public AspectRatioFrameLayout(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public AspectRatioFrameLayout(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void setFullBleed(boolean fullBleed) {
        if (this.fullBleed != fullBleed) {
            this.fullBleed = fullBleed;
            requestLayout();
        }
    }

    public void setAspectRatio(float ratio) {
        float clamped = Math.max(0.4f, Math.min(2.5f, ratio));
        if (Math.abs(this.aspectRatio - clamped) > 0.01f) {
            this.aspectRatio = clamped;
            requestLayout();
        }
    }

    public void setMaxHeightPx(int maxHeightPx) {
        int clamped = Math.max(0, maxHeightPx);
        if (this.maxHeightPx != clamped) {
            this.maxHeightPx = clamped;
            requestLayout();
        }
    }

    /** Sticky mini-player height override; 0 = aspect-ratio height. */
    public void setFixedHeightPx(int fixedHeightPx) {
        int clamped = Math.max(0, fixedHeightPx);
        if (this.fixedHeightPx != clamped) {
            this.fixedHeightPx = clamped;
            requestLayout();
        }
    }

    public int getFixedHeightPx() {
        return fixedHeightPx;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (fullBleed) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            return;
        }
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = fixedHeightPx > 0
                ? fixedHeightPx
                : Math.round(width / Math.max(0.4f, aspectRatio));
        if (maxHeightPx > 0 && height > maxHeightPx) {
            height = maxHeightPx;
        }
        super.onMeasure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
        );
    }
}

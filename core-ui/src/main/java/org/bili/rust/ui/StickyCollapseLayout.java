package org.bili.rust.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.NestedScrollingParent3;
import androidx.core.view.NestedScrollingParentHelper;
import androidx.core.view.ViewCompat;

/**
 * Nested-scroll parent that arbitrates the portrait sticky mini player
 * against the page content below it (see {@link PortraitStickyLogic}):
 * pull-up shrinks the player first, then scrolls content; pull-down
 * scrolls content back to its top first, only then expands the player.
 *
 * It only reports collapse changes — it never touches the player view,
 * its surface, or playback state. The host resizes/clips the container.
 */
public final class StickyCollapseLayout extends FrameLayout
        implements NestedScrollingParent3 {

    public interface OnCollapseChangedListener {
        void onCollapseChanged(int collapsePx);
    }

    private final NestedScrollingParentHelper parentHelper =
            new NestedScrollingParentHelper(this);
    private boolean collapseEnabled;
    private int collapseRangePx;
    private int collapsePx;
    private OnCollapseChangedListener listener;
    private ValueAnimator snapAnimator;
    private int lastDeltaPx;
    private boolean flingSnapStarted;

    public StickyCollapseLayout(@NonNull Context context) {
        super(context);
    }

    public StickyCollapseLayout(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public void setOnCollapseChangedListener(OnCollapseChangedListener l) {
        this.listener = l;
    }

    public void setCollapseEnabled(boolean enabled) {
        this.collapseEnabled = enabled;
        if (!enabled) cancelSnap();
    }

    public boolean isCollapseEnabled() {
        return collapseEnabled;
    }

    public void setCollapseRangePx(int rangePx) {
        this.collapseRangePx = Math.max(0, rangePx);
        if (collapsePx > collapseRangePx) setCollapsePx(collapseRangePx);
    }

    public int getCollapseRangePx() {
        return collapseRangePx;
    }

    public int getCollapsePx() {
        return collapsePx;
    }

    /** Direct set (host-driven drag on the player, state restore).
     *  Cancels any running snap so the animator never fights the finger. */
    public void setCollapsePx(int px) {
        cancelSnap();
        setCollapsePxInternal(px);
    }

    private void setCollapsePxInternal(int px) {
        int clamped = Math.max(0, Math.min(collapseRangePx, px));
        if (clamped == collapsePx) return;
        if (snapAnimator == null) lastDeltaPx = clamped - collapsePx;
        collapsePx = clamped;
        if (listener != null) listener.onCollapseChanged(collapsePx);
    }

    public void animateCollapseTo(int targetPx) {
        cancelSnap();
        int target = Math.max(0, Math.min(collapseRangePx, targetPx));
        if (target == collapsePx) return;
        snapAnimator = ValueAnimator.ofInt(collapsePx, target);
        snapAnimator.setDuration(Math.max(120, Math.min(240, Math.abs(target - collapsePx) / 4)));
        snapAnimator.setInterpolator(new DecelerateInterpolator());
        snapAnimator.addUpdateListener(a -> setCollapsePxInternal((int) a.getAnimatedValue()));
        snapAnimator.start();
    }

    /** Finger lifted mid-collapse: settle to expanded or mini. */
    public void snapIfNeeded(int contentScrollYPx) {
        int target = PortraitStickyLogic.snapTargetPx(
                collapsePx, collapseRangePx, contentScrollYPx, lastDeltaPx);
        if (target >= 0) animateCollapseTo(target);
    }

    private void cancelSnap() {
        if (snapAnimator != null) {
            snapAnimator.cancel();
            snapAnimator = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelSnap();
        super.onDetachedFromWindow();
    }

    // ---- NestedScrollingParent3 ----

    @Override
    public boolean onStartNestedScroll(@NonNull View child, @NonNull View target,
                                       int axes, int type) {
        return collapseEnabled && (axes & ViewCompat.SCROLL_AXIS_VERTICAL) != 0;
    }

    @Override
    public void onNestedScrollAccepted(@NonNull View child, @NonNull View target,
                                       int axes, int type) {
        parentHelper.onNestedScrollAccepted(child, target, axes, type);
        flingSnapStarted = false;
        cancelSnap();
    }

    /** Real page-content scroll offset; inner lists report scrollY=0. */
    private int contentScrollY(View target) {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof androidx.core.widget.NestedScrollView) {
                return child.getScrollY();
            }
        }
        return target != null ? target.getScrollY() : 0;
    }

    @Override
    public void onStopNestedScroll(@NonNull View target, int type) {
        parentHelper.onStopNestedScroll(target, type);
        if (type == ViewCompat.TYPE_TOUCH) {
            boolean skip = flingSnapStarted || (snapAnimator != null && snapAnimator.isRunning());
            flingSnapStarted = false;
            if (!skip) {
                snapIfNeeded(contentScrollY(target));
            }
        }
    }

    @Override
    public void onNestedPreScroll(@NonNull View target, int dx, int dy,
                                  @NonNull int[] consumed, int type) {
        if (!collapseEnabled || dy == 0 || collapseRangePx <= 0) return;
        int[] parts = PortraitStickyLogic.consume(
                dy, collapsePx, collapseRangePx, contentScrollY(target));
        if (parts[0] != 0) {
            lastDeltaPx = parts[0];
            setCollapsePxInternal(collapsePx + parts[0]);
            consumed[1] += parts[0];
        }
    }

    @Override
    public void onNestedScroll(@NonNull View target, int dxConsumed, int dyConsumed,
                               int dxUnconsumed, int dyUnconsumed, int type,
                               @NonNull int[] consumed) {
        // Pre-scroll already arbitrated every delta; nothing left to take.
    }

    @Override
    public void onNestedScroll(@NonNull View target, int dxConsumed, int dyConsumed,
                               int dxUnconsumed, int dyUnconsumed, int type) {
    }

    @Override
    public boolean onNestedPreFling(@NonNull View target, float velocityX,
                                    float velocityY) {
        if (!collapseEnabled || collapseRangePx <= 0) return false;
        // A content fling while the player is still shrinking fights the
        // height change: viewport grows, max-scroll shrinks, and the
        // scroller clamps back down frame after frame (content squeezed
        // downward, jitter). Consume the fling into the collapse instead;
        // once mini (or fully expanded at top) content flings normally.
        if (velocityY > 0 && collapsePx < collapseRangePx) {
            flingSnapStarted = true;
            animateCollapseTo(collapseRangePx);
            return true;
        }
        if (velocityY < 0 && collapsePx > 0 && contentScrollY(target) <= 1) {
            flingSnapStarted = true;
            animateCollapseTo(0);
            return true;
        }
        return false;
    }

    @Override
    public boolean onNestedFling(@NonNull View target, float velocityX,
                                 float velocityY, boolean consumed) {
        return false;
    }

    @Override
    public int getNestedScrollAxes() {
        return parentHelper.getNestedScrollAxes();
    }
}

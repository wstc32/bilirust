package org.bili.rust.ui;

import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Follow-hand right-swipe-to-dismiss container (UP space -> back to the
 * video detail page underneath, whose playback position and scroll state
 * are untouched because it was never destroyed). Vertical drags stay with
 * the inner scroll/list; edge starts stay with the system back gesture.
 */
public final class SwipeDismissLayout extends FrameLayout {
    private Runnable onDismiss;
    private float downX, downY, dragOriginX;
    private int claim = 0; // 0 none, 1 horizontal, 2 released
    private VelocityTracker velocity;

    public SwipeDismissLayout(Context ctx) {
        super(ctx);
    }

    public void setOnSwipeDismiss(Runnable r) {
        this.onDismiss = r;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        float d = getResources().getDisplayMetrics().density;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                (getChildCount() > 0 ? getChildAt(0) : this).animate().cancel();
                downX = ev.getX();
                downY = ev.getY();
                claim = SwipeNavLogic.startsInEdgeZone(ev.getX(), getWidth(), 24f * d)
                        ? 2 : 0;
                if (velocity != null) velocity.recycle();
                velocity = VelocityTracker.obtain();
                velocity.addMovement(ev);
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (velocity != null) {
                    velocity.recycle();
                    velocity = null;
                }
                claim = 0;
                return false;
            case MotionEvent.ACTION_MOVE:
                if (velocity != null) velocity.addMovement(ev);
                if (claim != 0) return claim == 1;
                float dx = ev.getX() - downX;
                float dy = ev.getY() - downY;
                SwipeNavLogic.Claim c = SwipeNavLogic.claim(dx, dy, 18f * d);
                if (c == SwipeNavLogic.Claim.VERTICAL) {
                    claim = 2;
                    return false;
                }
                if (c == SwipeNavLogic.Claim.HORIZONTAL) {
                    claim = dx > 0 ? 1 : 2;
                    if (claim == 1) dragOriginX = ev.getX();
                    return claim == 1;
                }
                return false;
            default:
                return false;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (claim != 1) return super.onTouchEvent(ev);
        if (velocity != null) velocity.addMovement(ev);
        View child = getChildCount() > 0 ? getChildAt(0) : this;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                child.setTranslationX(SwipeNavLogic.oneWayFollowOffset(
                        ev.getX() - dragOriginX, false));
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                float dx = ev.getX() - dragOriginX;
                float vx = 0f;
                if (velocity != null) {
                    velocity.computeCurrentVelocity(1000);
                    vx = velocity.getXVelocity();
                    velocity.recycle();
                    velocity = null;
                }
                boolean commit = ev.getActionMasked() != MotionEvent.ACTION_CANCEL
                        && SwipeNavLogic.oneWayCommit(dx, vx, getWidth(), false);
                claim = 0;
                if (commit) {
                    float remaining = getWidth() - child.getTranslationX();
                    long dur = SwipeNavLogic.settleDurationMs(remaining, getWidth(), vx);
                    child.animate().translationX(getWidth())
                            .setDuration(dur)
                            .setInterpolator(MotionHelper.EMPHASIZED_DECELERATE)
                            .withEndAction(() -> {
                                if (onDismiss != null) onDismiss.run();
                            }).start();
                } else {
                    long dur = SwipeNavLogic.settleDurationMs(child.getTranslationX(), getWidth(), vx);
                    child.animate().translationX(0f)
                            .setDuration(dur)
                            .setInterpolator(MotionHelper.EMPHASIZED_DECELERATE)
                            .start();
                }
                return true;
            }
            default:
                return true;
        }
    }
}

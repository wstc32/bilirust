package org.bili.rust.ui;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.view.Display;
import android.view.View;
import android.view.Window;
import android.widget.EdgeEffect;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

/**
 * Scroll-feel tuning toward the official client's hand feel:
 * - fling velocity slightly amplified with a longer, smoother decay tail
 * - Android 12+ stretch overscroll instead of the old glow
 * - pull-to-refresh trigger/slingshot distances that follow the finger
 * - 120Hz preferred refresh rate so frames are not locked to 60
 * - image loading deprioritised while flinging (no fade churn)
 */
public final class SmoothFeedHelper {
    private SmoothFeedHelper() {}

        /** LayoutManager with gentler smooth-scroll speed (less granular stepping). */
    public static class SmoothLinearLayoutManager extends LinearLayoutManager {
        public SmoothLinearLayoutManager(Context ctx) { super(ctx); }
        public SmoothLinearLayoutManager(Context ctx, int orientation, boolean reverse) {
            super(ctx, orientation, reverse);
        }
        @Override
        public void smoothScrollToPosition(RecyclerView rv, RecyclerView.State state, int position) {
            androidx.recyclerview.widget.LinearSmoothScroller scroller =
                    new androidx.recyclerview.widget.LinearSmoothScroller(rv.getContext()) {
                        @Override
                        protected float calculateSpeedPerPixel(android.util.DisplayMetrics dm) {
                            // Default 25ms/inch; slower reads as smoother inertia.
                            return 32f / dm.densityDpi;
                        }
                    };
            scroller.setTargetPosition(position);
            startSmoothScroll(scroller);
        }
    }

    /** TV horizontal swimlane LayoutManager: crisp smooth scroll without overshoot. */
    public static class TvSmoothLinearLayoutManager extends LinearLayoutManager {
        public TvSmoothLinearLayoutManager(Context ctx, int orientation, boolean reverse) {
            super(ctx, orientation, reverse);
        }
        @Override
        public void smoothScrollToPosition(RecyclerView rv, RecyclerView.State state, int position) {
            androidx.recyclerview.widget.LinearSmoothScroller scroller =
                    new androidx.recyclerview.widget.LinearSmoothScroller(rv.getContext()) {
                        @Override
                        protected float calculateSpeedPerPixel(android.util.DisplayMetrics dm) {
                            return 22f / dm.densityDpi;
                        }
                    };
            scroller.setTargetPosition(position);
            startSmoothScroll(scroller);
        }
    }

    public static void apply(RecyclerView rv) {
        if (rv == null) return;
        if (rv.getItemAnimator() instanceof androidx.recyclerview.widget.SimpleItemAnimator) {
            ((androidx.recyclerview.widget.SimpleItemAnimator) rv.getItemAnimator())
                    .setSupportsChangeAnimations(false);
        }
        // Visible-first: fewer off-screen holders bound/decoded ahead;
        // RecyclerView gap-prefetch still fills idle time.
        rv.setItemViewCacheSize(4);
        rv.setHasFixedSize(false);
        // Stretch overscroll (system EdgeEffect already stretches on API 31+;
        // make sure it is enabled and tinted subtly).
        rv.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            rv.setEdgeEffectFactory(new RecyclerView.EdgeEffectFactory() {
                @NonNull @Override
                protected EdgeEffect createEdgeEffect(@NonNull RecyclerView view, int direction) {
                    EdgeEffect effect = super.createEdgeEffect(view, direction);
                    int accent = ThemeHelper.brandPink(view.getContext());
                    effect.setColor((accent & 0x00FFFFFF) | 0x33000000);
                    return effect;
                }
            });
        }
        // Amplify fling a little and let the spline decay run longer:
        // intercept once, re-issue with scaled velocity.
        final boolean[] reflinging = {false};
        rv.setOnFlingListener(new RecyclerView.OnFlingListener() {
            @Override public boolean onFling(int velocityX, int velocityY) {
                if (reflinging[0]) return false;
                reflinging[0] = true;
                try {
                    return rv.fling(
                            Math.round(velocityX * 1.12f),
                            Math.round(velocityY * 1.18f));
                } finally {
                    reflinging[0] = false;
                }
            }
        });
        rv.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrollStateChanged(@NonNull RecyclerView view, int state) {
                ImageLoader.setScrolling(state != RecyclerView.SCROLL_STATE_IDLE);
            }
            @Override public void onScrolled(@NonNull RecyclerView view, int dx, int dy) {
                // Fast fling: items flashing past demote below the
                // screen the user settles on (see ImageLoadLogic).
                float density = view.getResources().getDisplayMetrics().density;
                if (ImageLoadLogic.isFastScroll(dy, density)) {
                    ImageLoader.setFastScrolling(true);
                } else if (dy != 0) {
                    ImageLoader.setFastScrolling(false);
                }
            }
        });
    }

    public static void applySwipeRefresh(SwipeRefreshLayout srl) {
        if (srl == null) return;
        float d = srl.getResources().getDisplayMetrics().density;
        // Finger-following pull: trigger a bit earlier, longer slingshot travel.
        srl.setDistanceToTriggerSync(Math.round(72 * d));
        srl.setSlingshotDistance(Math.round(110 * d));
        srl.setProgressViewEndTarget(false, Math.round(96 * d));
    }

    /** Ask the panel for its highest refresh rate at the current resolution. */
    public static void requestHighRefreshRate(Activity activity) {
        if (activity == null) return;
        try {
            Window window = activity.getWindow();
            if (window == null) return;
            WindowManagerLayoutParamsCompat.apply(window, activity);
        } catch (Throwable ignored) {
        }
    }

    private static final class WindowManagerLayoutParamsCompat {
        static void apply(Window window, Activity activity) {
            android.view.WindowManager.LayoutParams lp = window.getAttributes();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Display display = activity.getWindowManager().getDefaultDisplay();
                Display.Mode current = display.getMode();
                Display.Mode best = current;
                for (Display.Mode mode : display.getSupportedModes()) {
                    if (mode.getPhysicalWidth() == current.getPhysicalWidth()
                            && mode.getPhysicalHeight() == current.getPhysicalHeight()
                            && mode.getRefreshRate() > best.getRefreshRate()) {
                        best = mode;
                    }
                }
                if (best.getRefreshRate() > current.getRefreshRate() + 1f) {
                    lp.preferredDisplayModeId = best.getModeId();
                }
                lp.preferredRefreshRate = best.getRefreshRate();
                window.setAttributes(lp);
            }
        }
    }
}

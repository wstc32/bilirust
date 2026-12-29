package org.bili.rust.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.view.Window;
import android.view.animation.PathInterpolator;

/** Intuitive motion, 160-240ms, never on the scroll hot path:
 *  forward = slide in from right with gentle fade, back = reverse,
 *  TV = fade only (no slide/zoom), sheets slide up from bottom.
 *  All of it honours the in-app "界面动效" switch and the system
 *  animator-duration scale. */
public final class MotionHelper {
    private MotionHelper() {}

    public static final int DURATION_SHORT_MS = 160;
    public static final int DURATION_MEDIUM_MS = 220;
    public static final int DURATION_MS = 240;

    public static final PathInterpolator EMPHASIZED_DECELERATE =
            new PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f);
    public static final PathInterpolator STANDARD =
            new PathInterpolator(0.2f, 0.0f, 0.0f, 1.0f);

    public static boolean enabled(Context ctx) {
        if (ctx == null) return false;
        if (!UiPrefs.get(ctx).isMotionEnabled()) return false;
        try {
            float scale = Settings.Global.getFloat(ctx.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return scale > 0f;
        } catch (Throwable ignored) {
            return true;
        }
    }

    /** Apply forward/close slide transitions on the target Activity in onCreate().
     *  API 34+ expects overrideActivityTransition on the launched Activity itself;
     *  when motion is disabled (or animator scale is 0), pass 0 to suppress system zoom. */
    public static void applyActivityTransitions(Activity activity) {
        if (activity == null) return;
        boolean on = enabled(activity);
        if (Build.VERSION.SDK_INT >= 34) {
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN,
                    on ? R.anim.slide_in_right : 0, on ? R.anim.slide_out_left : 0);
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE,
                    on ? R.anim.slide_in_left : 0, on ? R.anim.slide_out_right : 0);
        } else if (!on) {
            activity.overridePendingTransition(0, 0);
        }
    }

    /** Start a forward page: new page slides in from the right. */
    public static void startWithSlide(Activity from, Intent intent) {
        startWithSlide((Context) from, intent);
    }

    /** Start a forward page from any Context: adds NEW_TASK if needed.
     *  On API 34+, the target Activity's applyActivityTransitions() drives the transition. */
    public static void startWithSlide(Context ctx, Intent intent) {
        if (ctx == null || intent == null) return;
        if (!(ctx instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            return;
        }
        Activity from = (Activity) ctx;
        from.startActivity(intent);
        if (Build.VERSION.SDK_INT < 34) {
            boolean on = enabled(from);
            from.overridePendingTransition(
                    on ? R.anim.slide_in_right : 0,
                    on ? R.anim.slide_out_left : 0);
        }
    }

    /** Finish a page: reverse of the forward slide. Call after finish(). */
    public static void finishWithSlide(Activity activity) {
        if (activity == null) return;
        boolean on = enabled(activity);
        if (Build.VERSION.SDK_INT >= 34) {
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE,
                    on ? R.anim.slide_in_left : 0, on ? R.anim.slide_out_right : 0);
        } else {
            activity.overridePendingTransition(
                    on ? R.anim.slide_in_left : 0,
                    on ? R.anim.slide_out_right : 0);
        }
    }

    /** Apply bottom slide-in/out window animation for sheets/dialogs, respecting motion prefs.
     *  BottomSheetDialog already owns its BottomSheetBehavior slide animation; never stack
     *  a competing window animation on top of it. */
    public static void applySheetAnimation(Dialog dialog) {
        if (dialog == null) return;
        Window win = dialog.getWindow();
        if (win == null) return;
        boolean on = enabled(dialog.getContext());
        if (dialog instanceof com.google.android.material.bottomsheet.BottomSheetDialog) {
            if (!on) win.setWindowAnimations(0);
            return;
        }
        win.setWindowAnimations(on ? R.style.BiliSheetAnimation : 0);
    }

    /** Apply right-edge slide-in/out window animation for Gravity.END drawers. */
    public static void applyRightDrawerAnimation(Dialog dialog) {
        if (dialog == null) return;
        Window win = dialog.getWindow();
        if (win == null) return;
        win.setWindowAnimations(enabled(dialog.getContext()) ? R.style.BiliRightDrawerAnimation : 0);
    }

    /** Single cancellable vertical scroll animator for NestedScrollView (replaces sticky smoothScrollTo). */
    public static android.animation.ValueAnimator animateVerticalScroll(
            androidx.core.widget.NestedScrollView nsv,
            int targetY,
            long durationMs,
            android.animation.ValueAnimator existing) {
        if (existing != null) existing.cancel();
        if (nsv == null) return null;
        int startY = nsv.getScrollY();
        int clamped = Math.max(0, targetY);
        if (!enabled(nsv.getContext()) || Math.abs(clamped - startY) < 2) {
            nsv.scrollTo(nsv.getScrollX(), clamped);
            return null;
        }
        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofInt(startY, clamped);
        anim.setDuration(Math.max(0L, durationMs));
        anim.setInterpolator(EMPHASIZED_DECELERATE);
        anim.addUpdateListener(va -> nsv.scrollTo(nsv.getScrollX(), (int) va.getAnimatedValue()));
        anim.start();
        return anim;
    }

    /** Single cancellable vertical scroll animator for ScrollView (replaces sticky smoothScrollTo). */
    public static android.animation.ValueAnimator animateVerticalScroll(
            android.widget.ScrollView sv,
            int targetY,
            long durationMs,
            android.animation.ValueAnimator existing) {
        if (existing != null) existing.cancel();
        if (sv == null) return null;
        android.view.View child = sv.getChildCount() > 0 ? sv.getChildAt(0) : null;
        int viewportH = Math.max(0, sv.getHeight() - sv.getPaddingTop() - sv.getPaddingBottom());
        int maxScroll = child != null ? Math.max(0, child.getHeight() - viewportH) : Math.max(0, targetY);
        int startY = sv.getScrollY();
        int clamped = Math.max(0, Math.min(maxScroll, targetY));
        if (!enabled(sv.getContext()) || Math.abs(clamped - startY) < 2) {
            sv.scrollTo(sv.getScrollX(), clamped);
            return null;
        }
        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofInt(startY, clamped);
        anim.setDuration(Math.max(0L, durationMs));
        anim.setInterpolator(EMPHASIZED_DECELERATE);
        anim.addUpdateListener(va -> sv.scrollTo(sv.getScrollX(), (int) va.getAnimatedValue()));
        anim.start();
        return anim;
    }

    /** Cancel any in-flight view property animation and restore neutral transform/alpha. */
    public static void reset(View view) {
        if (view == null) return;
        view.animate().cancel();
        view.setAlpha(1f);
        view.setTranslationX(0f);
        view.setTranslationY(0f);
        view.setScaleX(1f);
        view.setScaleY(1f);
    }

    /** Apply fade-only transitions on a TV Activity in onCreate() (no slide/zoom). */
    public static void applyTvActivityTransitions(Activity activity) {
        if (activity == null) return;
        boolean on = enabled(activity);
        if (Build.VERSION.SDK_INT >= 34) {
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN,
                    on ? R.anim.tv_fade_in : 0, on ? R.anim.tv_fade_out : 0);
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE,
                    on ? R.anim.tv_fade_in : 0, on ? R.anim.tv_fade_out : 0);
        } else if (!on) {
            activity.overridePendingTransition(0, 0);
        }
    }

    /** Start a TV Activity with fade-only transition (no full-page zoom). */
    public static void startTv(Context ctx, Intent intent) {
        if (ctx == null || intent == null) return;
        if (!(ctx instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            return;
        }
        Activity from = (Activity) ctx;
        from.startActivity(intent);
        if (Build.VERSION.SDK_INT < 34) {
            boolean on = enabled(from);
            from.overridePendingTransition(
                    on ? R.anim.tv_fade_in : 0,
                    on ? R.anim.tv_fade_out : 0);
        }
    }

    /** Finish a TV Activity with fade-only transition (no full-page zoom). */
    public static void finishTv(Activity activity) {
        if (activity == null) return;
        boolean on = enabled(activity);
        if (Build.VERSION.SDK_INT >= 34) {
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE,
                    on ? R.anim.tv_fade_in : 0, on ? R.anim.tv_fade_out : 0);
        } else {
            activity.overridePendingTransition(
                    on ? R.anim.tv_fade_in : 0,
                    on ? R.anim.tv_fade_out : 0);
        }
    }

    /** Synchronize a recycled TV focusable view immediately with its focus state. */
    public static void resetTvFocus(View v, boolean hasFocus, float focusedScale) {
        if (v == null) return;
        v.animate().cancel();
        float s = hasFocus ? focusedScale : 1f;
        float d = v.getResources().getDisplayMetrics().density;
        v.setScaleX(s);
        v.setScaleY(s);
        v.setTranslationZ(hasFocus ? 6f * d : 0f);
    }

    /** Smooth TV D-Pad focus transition without overshoot or jump. */
    public static void animateTvFocus(View v, boolean hasFocus, float focusedScale) {
        if (v == null) return;
        v.animate().cancel();
        float s = hasFocus ? focusedScale : 1f;
        float z = hasFocus ? 6f * v.getResources().getDisplayMetrics().density : 0f;
        if (!enabled(v.getContext())) {
            v.setScaleX(s);
            v.setScaleY(s);
            v.setTranslationZ(z);
            return;
        }
        v.animate()
                .scaleX(s)
                .scaleY(s)
                .translationZ(z)
                .setDuration(DURATION_SHORT_MS)
                .setInterpolator(EMPHASIZED_DECELERATE)
                .start();
    }

    /** Tab switch / first list load: gentle fade, no layout motion. */
    public static void fadeIn(View view) {
        if (view == null) return;
        view.animate().cancel();
        if (!enabled(view.getContext())) {
            view.setAlpha(1f);
            return;
        }
        view.setAlpha(0f);
        view.animate()
                .alpha(1f)
                .setDuration(180)
                .setInterpolator(EMPHASIZED_DECELERATE)
                .withEndAction(() -> view.setAlpha(1f))
                .start();
    }

    /** Subtle reveal for list/tab switches without dropping alpha to 0 (no white flash). */
    public static void softReveal(View view) {
        if (view == null) return;
        view.animate().cancel();
        if (!enabled(view.getContext())) {
            view.setAlpha(1f);
            return;
        }
        view.setAlpha(0.86f);
        view.animate()
                .alpha(1f)
                .setDuration(DURATION_SHORT_MS)
                .setInterpolator(EMPHASIZED_DECELERATE)
                .withEndAction(() -> view.setAlpha(1f))
                .start();
    }

    /** Image viewer enter: gentle fade without full-page scaling. */
    public static void zoomIn(View view) {
        fadeIn(view);
    }

    /**
     * Single cancellable horizontal scroll animator with subpixel float precision:
     * pairs integer scrollTo(int, 0) with -frac translationX on child 0 to eliminate
     * +/-1px stepping during scroll.
     */
    public static android.animation.ValueAnimator animateHorizontalScroll(
            android.widget.HorizontalScrollView hsv,
            float targetScrollX,
            long durationMs,
            android.animation.ValueAnimator existing) {
        if (existing != null) existing.cancel();
        if (hsv == null) return null;
        final View child = hsv.getChildCount() > 0 ? hsv.getChildAt(0) : null;
        int contentW = child != null ? child.getWidth() : 0;
        int viewportW = hsv.getWidth() - hsv.getPaddingLeft() - hsv.getPaddingRight();
        float maxScroll = Math.max(0f, contentW - Math.max(0, viewportW));
        final float clampedTarget = Math.max(0f, Math.min(maxScroll, targetScrollX));
        final float startExact = Math.max(0f, Math.min(maxScroll,
                hsv.getScrollX() - (child != null ? child.getTranslationX() : 0f)));
        if (!enabled(hsv.getContext()) || Math.abs(clampedTarget - startExact) < 0.5f) {
            hsv.scrollTo(Math.round(clampedTarget), 0);
            if (child != null) child.setTranslationX(0f);
            return null;
        }
        final android.animation.ValueAnimator anim =
                android.animation.ValueAnimator.ofFloat(startExact, clampedTarget);
        anim.setDuration(Math.max(0L, durationMs));
        anim.setInterpolator(EMPHASIZED_DECELERATE);
        final boolean[] cancelled = {false};
        anim.addUpdateListener(va -> {
            float val = (float) va.getAnimatedValue();
            int intPart = SwipeNavLogic.splitScrollInt(val);
            float fracPart = SwipeNavLogic.splitScrollFrac(val);
            hsv.scrollTo(intPart, 0);
            if (child != null) child.setTranslationX(-fracPart);
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationCancel(android.animation.Animator animation) {
                cancelled[0] = true;
            }
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (cancelled[0]) return;
                hsv.scrollTo(Math.round(clampedTarget), 0);
                if (child != null) child.setTranslationX(0f);
            }
        });
        anim.start();
        return anim;
    }

    /** Bounded ripple foreground for programmatic buttons whose background is a
     *  custom drawable (keeps the shape, adds press feedback without overflowing). */
    public static void addRipple(View view) {
        if (view == null || Build.VERSION.SDK_INT < 23) return;
        android.util.TypedValue tv = new android.util.TypedValue();
        if (view.getContext().getTheme().resolveAttribute(
                android.R.attr.selectableItemBackground, tv, true)) {
            view.setForeground(androidx.core.content.ContextCompat.getDrawable(
                    view.getContext(), tv.resourceId));
        }
    }
}

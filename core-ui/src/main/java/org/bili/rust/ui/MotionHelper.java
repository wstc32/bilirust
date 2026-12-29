package org.bili.rust.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.view.Window;

/** Intuitive motion, 200-300ms, never on the scroll hot path:
 *  forward = slide in from right with gentle fade, back = reverse,
 *  tab/list/viewer = fade (no full-page zoom), sheets slide up from bottom.
 *  All of it honours the in-app "界面动效" switch and the system
 *  animator-duration scale. */
public final class MotionHelper {
    private MotionHelper() {}

    public static final int DURATION_MS = 240;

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

    /** Apply bottom slide-in/out window animation for sheets/dialogs, respecting motion prefs. */
    public static void applySheetAnimation(Dialog dialog) {
        if (dialog == null) return;
        Window win = dialog.getWindow();
        if (win == null) return;
        win.setWindowAnimations(enabled(dialog.getContext()) ? R.style.BiliSheetAnimation : 0);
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

    /** Tab switch / first list load: gentle fade, no layout motion. */
    public static void fadeIn(View view) {
        if (view == null) return;
        view.animate().cancel();
        if (!enabled(view.getContext())) {
            view.setAlpha(1f);
            return;
        }
        view.setAlpha(0f);
        view.animate().alpha(1f).setDuration(220).withEndAction(() -> view.setAlpha(1f)).start();
    }

    /** Image viewer enter: gentle fade without full-page scaling. */
    public static void zoomIn(View view) {
        fadeIn(view);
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

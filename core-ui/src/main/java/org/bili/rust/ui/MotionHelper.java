package org.bili.rust.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.view.View;

/** Intuitive motion, 200-300ms, never on the scroll hot path:
 *  forward = slide in from right, back = reverse, tab/list = fade,
 *  sheets slide up from bottom. All of it honours the in-app
 *  "界面动效" switch and the system animator-duration scale. */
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

    /** Start a forward page: new page slides in from the right. */
    public static void startWithSlide(Activity from, Intent intent) {
        from.startActivity(intent);
        if (!enabled(from)) return;
        if (Build.VERSION.SDK_INT >= 34) {
            from.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN,
                    R.anim.slide_in_right, R.anim.slide_out_left);
        } else {
            from.overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
        }
    }

    /** Finish a page: reverse of the forward slide. Call after finish(). */
    public static void finishWithSlide(Activity activity) {
        if (!enabled(activity)) return;
        if (Build.VERSION.SDK_INT >= 34) {
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE,
                    R.anim.slide_in_left, R.anim.slide_out_right);
        } else {
            activity.overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
        }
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

    /** Image viewer enter: scale+fade from slightly small. */
    public static void zoomIn(View view) {
        if (view == null) return;
        view.animate().cancel();
        if (!enabled(view.getContext())) {
            view.setAlpha(1f);
            view.setScaleX(1f);
            view.setScaleY(1f);
            return;
        }
        view.setAlpha(0f);
        view.setScaleX(0.92f);
        view.setScaleY(0.92f);
        view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(DURATION_MS).start();
    }

    /** Ripple foreground for programmatic buttons whose background is a
     *  custom drawable (keeps the shape, adds press feedback). */
    public static void addRipple(View view) {
        if (view == null || Build.VERSION.SDK_INT < 23) return;
        android.util.TypedValue tv = new android.util.TypedValue();
        if (view.getContext().getTheme().resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, tv, true)) {
            view.setForeground(androidx.core.content.ContextCompat.getDrawable(
                    view.getContext(), tv.resourceId));
        }
    }
}

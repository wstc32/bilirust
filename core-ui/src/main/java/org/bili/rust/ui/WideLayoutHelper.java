package org.bili.rust.ui;

import android.app.Dialog;
import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * Shared width-aware helpers for HD tablet landscape and Go short-landscape layouts.
 * Leaves narrow phone portrait screens (< 600dp) untouched.
 */
public final class WideLayoutHelper {
    private WideLayoutHelper() {}

    public static boolean isTvDevice(Context ctx) {
        if (ctx == null) return false;
        Object svc = ctx.getSystemService(Context.UI_MODE_SERVICE);
        if (svc instanceof UiModeManager) {
            return ((UiModeManager) svc).getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
        }
        return false;
    }

    public static float windowWidthDp(Context ctx) {
        return windowWidthDp(ctx, null);
    }

    public static float windowWidthDp(Context ctx, Configuration config) {
        if (config != null && config.screenWidthDp > 0) return config.screenWidthDp;
        if (ctx == null) return 0f;
        int sw = ctx.getResources().getConfiguration().screenWidthDp;
        if (sw > 0) return sw;
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        return dm.widthPixels / Math.max(1f, dm.density);
    }

    public static float windowHeightDp(Context ctx) {
        return windowHeightDp(ctx, null);
    }

    public static float windowHeightDp(Context ctx, Configuration config) {
        if (config != null && config.screenHeightDp > 0) return config.screenHeightDp;
        if (ctx == null) return 0f;
        int sh = ctx.getResources().getConfiguration().screenHeightDp;
        if (sh > 0) return sh;
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        return dm.heightPixels / Math.max(1f, dm.density);
    }

    public static int dp(Context ctx, float value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    public static void applyCenteredMaxWidth(View target, int maxWidthDp, int minSideDp) {
        applyCenteredMaxWidth(target, maxWidthDp, minSideDp, null);
    }

    public static void applyCenteredMaxWidth(View target, int maxWidthDp, int minSideDp,
                                             Configuration config) {
        if (target == null) return;
        applyCenteredMaxWidthWithInsets(target, maxWidthDp, minSideDp, 0, 0, config);
    }

    public static void applyCenteredMaxWidthWithInsets(View target, int maxWidthDp,
                                                       int minSideDp, int insetLeft, int insetRight) {
        applyCenteredMaxWidthWithInsets(target, maxWidthDp, minSideDp, insetLeft, insetRight, null);
    }

    public static void applyCenteredMaxWidthWithInsets(View target, int maxWidthDp,
                                                       int minSideDp, int insetLeft, int insetRight,
                                                       Configuration config) {
        if (target == null) return;
        Context ctx = target.getContext();
        float widthDp = windowWidthDp(ctx, config);
        float heightDp = windowHeightDp(ctx, config);
        int effectiveMax = LandscapeLayoutLogic.effectiveMaxWidthDp(maxWidthDp, widthDp, heightDp);
        float density = ctx.getResources().getDisplayMetrics().density;
        float availableDp = Math.max(0f, widthDp - (insetLeft + insetRight) / Math.max(1f, density));
        int sidePx = dp(ctx, LandscapeLayoutLogic.centeredSidePaddingDp(availableDp, effectiveMax, minSideDp));
        target.setPadding(
                sidePx + Math.max(0, insetLeft),
                target.getPaddingTop(),
                sidePx + Math.max(0, insetRight),
                target.getPaddingBottom());
    }

    public static void configureDialogWindow(Dialog dialog, Context ctx, int maxWidthDp,
                                             boolean bottomOnPhoneCenterOnTablet) {
        if (dialog == null || ctx == null) return;
        Window w = dialog.getWindow();
        if (w == null) return;
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        float widthDp = windowWidthDp(ctx);
        float heightDp = windowHeightDp(ctx);
        if (LandscapeLayoutLogic.isWideScreen(widthDp)) {
            int widthPx = dp(ctx, LandscapeLayoutLogic.dialogWidthDp(widthDp, maxWidthDp, 0.92f));
            w.setGravity(Gravity.CENTER);
            w.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT);
        } else if (bottomOnPhoneCenterOnTablet) {
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        } else {
            int widthPx = dp(ctx, LandscapeLayoutLogic.dialogWidthDp(widthDp, maxWidthDp, 0.92f));
            w.setGravity(Gravity.CENTER);
            w.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        if (LandscapeLayoutLogic.isShortLandscape(widthDp, heightDp)) {
            constrainDialogHeight(dialog, ctx, 0.92f);
        }
    }

    /** Caps dialog height to {@code maxRatio} of window height on short-landscape screens. */
    public static void constrainDialogHeight(Dialog dialog, Context ctx, float maxRatio) {
        if (dialog == null || ctx == null) return;
        float heightDp = windowHeightDp(ctx);
        int maxHeightPx = dp(ctx, LandscapeLayoutLogic.dialogMaxHeightDp(heightDp, maxRatio));
        Window w = dialog.getWindow();
        if (w == null) return;
        View decor = w.getDecorView();
        if (decor == null) return;
        decor.post(() -> {
            if (!dialog.isShowing()) return;
            if (decor.getHeight() > maxHeightPx) {
                w.setLayout(w.getAttributes().width, maxHeightPx);
            }
        });
    }

    public static void configureBottomSheetForWide(BottomSheetDialog dialog, Context ctx, int maxWidthDp) {
        if (dialog == null || ctx == null) return;
        float widthDp = windowWidthDp(ctx);
        if (!LandscapeLayoutLogic.isWideScreen(widthDp)) return;
        BottomSheetBehavior<FrameLayout> behavior = dialog.getBehavior();
        if (behavior != null) {
            behavior.setMaxWidth(dp(ctx, maxWidthDp));
            if (LandscapeLayoutLogic.isShortLandscape(widthDp, windowHeightDp(ctx))) {
                behavior.setMaxHeight(dp(ctx, LandscapeLayoutLogic.dialogMaxHeightDp(windowHeightDp(ctx), 0.92f)));
            }
            behavior.setSkipCollapsed(true);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        }
    }
}

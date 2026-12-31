package org.bili.rust.ui;

import android.app.Dialog;
import android.content.Context;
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
 * Shared width-aware helpers for HD tablet landscape layouts.
 * Leaves narrow phone screens (< 600dp) untouched.
 */
public final class WideLayoutHelper {
    private WideLayoutHelper() {}

    public static float windowWidthDp(Context ctx) {
        if (ctx == null) return 0f;
        int sw = ctx.getResources().getConfiguration().screenWidthDp;
        if (sw > 0) return sw;
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        return dm.widthPixels / Math.max(1f, dm.density);
    }

    public static float windowHeightDp(Context ctx) {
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
        if (target == null) return;
        applyCenteredMaxWidthWithInsets(target, maxWidthDp, minSideDp, 0, 0);
    }

    public static void applyCenteredMaxWidthWithInsets(View target, int maxWidthDp,
                                                       int minSideDp, int insetLeft, int insetRight) {
        if (target == null) return;
        Context ctx = target.getContext();
        float widthDp = windowWidthDp(ctx);
        float density = ctx.getResources().getDisplayMetrics().density;
        float availableDp = Math.max(0f, widthDp - (insetLeft + insetRight) / Math.max(1f, density));
        int sidePx = dp(ctx, LandscapeLayoutLogic.centeredSidePaddingDp(availableDp, maxWidthDp, minSideDp));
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
    }

    public static void configureBottomSheetForWide(BottomSheetDialog dialog, Context ctx, int maxWidthDp) {
        if (dialog == null || ctx == null) return;
        if (!LandscapeLayoutLogic.isWideScreen(windowWidthDp(ctx))) return;
        BottomSheetBehavior<FrameLayout> behavior = dialog.getBehavior();
        if (behavior != null) {
            behavior.setMaxWidth(dp(ctx, maxWidthDp));
            behavior.setSkipCollapsed(true);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        }
    }
}

package org.bili.rust.ui;

import android.content.Context;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.RoundedCorner;
import android.view.View;
import android.view.WindowInsets;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * Unified Edge-to-Edge Safe Area helper for all screen form factors:
 * - System Bars (Status Bar + Navigation Bar)
 * - Display Cutouts (Notch, Punch-Hole, Dynamic Island / Pill)
 * - Android 12+ Large Rounded Corners & Waterfall / Curved Edges
 * - 1:1 Square / Circular watch-like extreme aspect ratios
 * - Responsive Dialog Width/Height clamping for 320dp compact screens
 */
public final class DisplaySafeAreaHelper {
    private DisplaySafeAreaHelper() {}

    public interface OnSafeInsets {
        void onApply(int left, int top, int right, int bottom);
    }

    public static void applySafePadding(View target) {
        applySafePadding(target, true, true, true, true);
    }

    public static void applySafePadding(
            View target, boolean left, boolean top, boolean right, boolean bottom) {
        final int initL = target.getPaddingLeft();
        final int initT = target.getPaddingTop();
        final int initR = target.getPaddingRight();
        final int initB = target.getPaddingBottom();

        listenSafeInsets(target, (l, t, r, b) -> target.setPadding(
                initL + (left ? l : 0),
                initT + (top ? t : 0),
                initR + (right ? r : 0),
                initB + (bottom ? b : 0)
        ));
    }

    public static void listenSafeInsets(View target, OnSafeInsets callback) {
        ViewCompat.setOnApplyWindowInsetsListener(target, (v, windowInsets) -> {
            Insets sys = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());

            int extraH = 0;
            int extraTop = 0;
            int extraBottom = 0;

            // Android 12+ extreme large rounded corner & curved/waterfall edge protection:
            // Standard screens (<=28dp corner radius) add ZERO extra margin so content stays full-bleed.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                WindowInsets raw = windowInsets.toWindowInsets();
                if (raw != null) {
                    int maxTopR = Math.max(
                            cornerRadius(raw.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)),
                            cornerRadius(raw.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)));
                    int maxBotR = Math.max(
                            cornerRadius(raw.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)),
                            cornerRadius(raw.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)));
                    int maxR = Math.max(maxTopR, maxBotR);
                    float d = v.getResources().getDisplayMetrics().density;
                    float maxRDp = maxR / Math.max(1f, d);
                    if (maxRDp > 28f) {
                        int cap = (int) (8 * d);
                        extraH = Math.min(cap, Math.round((maxRDp - 28f) * 0.20f * d));
                    }
                }
            }

            // 1:1 circular / square watch-like display subtle horizontal edge safety
            DisplayMetrics dm = v.getResources().getDisplayMetrics();
            if (dm.widthPixels > 0 && dm.heightPixels > 0) {
                float ratio = (float) dm.widthPixels / (float) dm.heightPixels;
                if (ratio >= 0.92f && ratio <= 1.08f) {
                    int squareMargin = (int) (4 * dm.density);
                    extraH = Math.max(extraH, squareMargin);
                }
            }

            callback.onApply(
                    Math.max(sys.left, extraH),
                    Math.max(sys.top, extraTop),
                    Math.max(sys.right, extraH),
                    Math.max(sys.bottom, extraBottom)
            );
            return windowInsets;
        });
        if (ViewCompat.isAttachedToWindow(target)) {
            ViewCompat.requestApplyInsets(target);
        } else {
            target.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    v.removeOnAttachStateChangeListener(this);
                    ViewCompat.requestApplyInsets(v);
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                }
            });
        }
    }

    private static int cornerRadius(RoundedCorner rc) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && rc != null) {
            return rc.getRadius();
        }
        return 0;
    }

    public static int clampDialogWidth(Context ctx, int targetDp) {
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        float widthDp = dm.widthPixels / Math.max(1f, dm.density);
        int targetPx = Math.round(targetDp * dm.density);
        float maxRatio = widthDp < 340f ? 0.95f : (widthDp >= 1200f ? 0.56f : 0.92f);
        int maxPx = Math.max((int) (220 * dm.density), Math.round(dm.widthPixels * maxRatio));
        return Math.min(targetPx, maxPx);
    }

    public static int clampDialogHeight(Context ctx, int targetDp) {
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        float heightDp = dm.heightPixels / Math.max(1f, dm.density);
        int targetPx = Math.round(targetDp * dm.density);
        float maxRatio = heightDp < 480f ? 0.92f : 0.85f;
        int maxPx = Math.round(dm.heightPixels * maxRatio);
        return Math.min(targetPx, maxPx);
    }
}

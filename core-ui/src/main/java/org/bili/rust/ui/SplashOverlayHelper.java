package org.bili.rust.ui;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.bili.rust.bridge.BiliModels;

import java.util.Random;
import java.util.Set;

/**
 * Cold-start skippable official Splash overlay for Go, HD & TV.
 * - Default OFF: returns immediately with zero view/memory allocation.
 * - Shows cached official/easter-egg/custom splash immediately (never blocks on network);
 *   if no image is cached yet, displays a clean lightweight brand fallback.
 * - Always refreshes official splash list + images in the background for next cold start.
 * - Click with internal uri dispatches through LinkRouter; without uri skips/dismisses.
 * - TV & landscape aware: avoids awkward portrait cropping, supports D-Pad/Back skip.
 */
public final class SplashOverlayHelper {
    private static boolean shownThisProcess = false;

    private SplashOverlayHelper() {}

    public static void showIfConfigured(Activity activity) {
        showIfConfigured(activity, null);
    }

    public static void showIfConfigured(Activity activity, LinkRouter.Host linkHost) {
        if (activity == null || shownThisProcess) return;
        UiPrefs prefs = UiPrefs.get(activity);
        if (!prefs.isSplashEnabled()) return;

        shownThisProcess = true;
        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        int screenW = Math.max(dm.widthPixels, 1);
        int screenH = Math.max(dm.heightPixels, 1);

        // Background refresh for next cold start (non-blocking, failure-safe).
        SplashCacheManager.refreshInBackground(activity, screenW, screenH, false, null);

        Set<String> cleanedIds = SplashLogic.sanitizeSelectedIds(prefs.getSelectedSplashIds());
        BiliModels.SplashBundle cached = SplashCacheManager.loadCachedBundle(activity);
        long nowSec = System.currentTimeMillis() / 1000L;
        SplashLogic.ColdStartChoice choice = SplashLogic.chooseColdStartItem(
                cached, cleanedIds, nowSec,
                key -> SplashCacheManager.pathIfCached(activity, key),
                new Random());

        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) return;
        ViewGroup root = (ViewGroup) content;

        boolean isTv = isTelevision(activity);
        boolean isLandscape = screenW > screenH;
        float d = dm.density;
        final View prevFocus = activity.getCurrentFocus();

        FrameLayout overlay = new FrameLayout(activity);
        overlay.setClickable(true);
        overlay.setFocusable(isTv);
        overlay.setFocusableInTouchMode(false);
        overlay.setBackgroundColor(0xFF0F1115);

        Bitmap bmp = (choice != null && choice.localPath != null)
                ? decodeBounded(choice.localPath, screenW, screenH) : null;
        if (bmp != null) {
            ImageView iv = new ImageView(activity);
            boolean portraitImgOnWide = (isTv || isLandscape) && bmp.getHeight() > bmp.getWidth();
            iv.setScaleType(portraitImgOnWide
                    ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
            iv.setImageBitmap(bmp);
            overlay.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            overlay.addView(buildBrandFallbackView(activity, d), new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        // Subtle label badge for easter eggs or titled official items
        if (choice != null && choice.item != null && choice.item.isEasterEgg
                && choice.item.title != null && !choice.item.title.isEmpty()) {
            TextView badge = new TextView(activity);
            String prefix = "birthday".equals(choice.item.source) ? "生日彩蛋 · " : "节日彩蛋 · ";
            badge.setText(prefix + choice.item.title);
            badge.setTextColor(0xFFFFFFFF);
            badge.setTextSize(12f);
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setColor(0x70000000);
            badgeBg.setCornerRadius(14 * d);
            badge.setBackground(badgeBg);
            badge.setPadding((int) (12 * d), (int) (5 * d), (int) (12 * d), (int) (5 * d));
            FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.START);
            bLp.setMargins((int) (18 * d), 0, 0, (int) (24 * d));
            overlay.addView(badge, bLp);
        }

        TextView skip = new TextView(activity);
        skip.setText(isTv ? "跳过 (返回/确认)" : "跳过");
        skip.setTextColor(0xFFFFFFFF);
        skip.setTextSize(isTv ? 15f : 13f);
        skip.setFocusable(isTv);
        skip.setFocusableInTouchMode(false);
        GradientDrawable skipBg = new GradientDrawable();
        skipBg.setColor(0x7A000000);
        skipBg.setCornerRadius(18 * d);
        if (isTv) {
            skipBg.setStroke((int) Math.max(1, 1.5f * d), 0xCCFFFFFF);
        }
        skip.setBackground(skipBg);
        skip.setPadding((int) (16 * d), (int) (7 * d), (int) (16 * d), (int) (7 * d));
        FrameLayout.LayoutParams sLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        final int baseTop = (int) (12 * d);
        final int baseEnd = (int) (18 * d);
        sLp.setMargins(0, baseTop, baseEnd, 0);
        overlay.addView(skip, sLp);

        ViewCompat.setOnApplyWindowInsetsListener(overlay, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) skip.getLayoutParams();
            lp.setMargins(0, bars.top + baseTop, bars.right + baseEnd, 0);
            skip.setLayoutParams(lp);
            return insets;
        });

        root.addView(overlay, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        Handler h = new Handler(Looper.getMainLooper());
        boolean[] dismissed = {false};
        Runnable dismiss = () -> {
            if (dismissed[0]) return;
            dismissed[0] = true;
            h.removeCallbacksAndMessages(null);
            overlay.animate().alpha(0f).setDuration(220L)
                    .withEndAction(() -> {
                        root.removeView(overlay);
                        if (isTv && prevFocus != null && prevFocus.isAttachedToWindow()) {
                            prevFocus.requestFocus();
                        }
                    }).start();
        };

        final String targetUri = (choice != null && choice.item != null
                && choice.item.uri != null && !choice.item.uri.isEmpty())
                ? choice.item.uri : "";

        skip.setOnClickListener(v -> dismiss.run());
        overlay.setOnClickListener(v -> {
            dismiss.run();
            if (!targetUri.isEmpty()) {
                LinkRouter.dispatch(activity, targetUri, linkHost);
            }
        });

        if (isTv) {
            View.OnKeyListener keyListener = (v, keyCode, event) -> {
                if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (keyCode == KeyEvent.KEYCODE_BACK
                        || keyCode == KeyEvent.KEYCODE_ESCAPE
                        || keyCode == KeyEvent.KEYCODE_BUTTON_B
                        || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                        || keyCode == KeyEvent.KEYCODE_ENTER) {
                    dismiss.run();
                    return true;
                }
                return false;
            };
            overlay.setOnKeyListener(keyListener);
            skip.setOnKeyListener(keyListener);
            skip.post(skip::requestFocus);
        }

        int durationMs = (bmp != null && choice != null && choice.item != null)
                ? SplashLogic.clampDurationMs(choice.item.duration)
                : (bmp != null ? SplashLogic.DEFAULT_DURATION_MS : SplashLogic.FALLBACK_DURATION_MS);
        h.postDelayed(dismiss, durationMs);
    }

    private static View buildBrandFallbackView(Activity act, float d) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        ThemeHelper.Palette pal = ThemeHelper.currentPalette(act);
        box.setBackgroundColor(pal.isDark ? 0xFF141519 : 0xFFFFFFFF);

        TextView brand = new TextView(act);
        brand.setText("BiliRust");
        brand.setTextColor(pal.accentColor);
        brand.setTextSize(34f);
        brand.setTypeface(null, Typeface.BOLD);
        box.addView(brand);

        TextView sub = new TextView(act);
        sub.setText("正在同步官方开屏画面…");
        sub.setTextColor(pal.isDark ? 0xAAFFFFFF : 0x881F2329);
        sub.setTextSize(13f);
        sub.setPadding(0, (int) (10 * d), 0, 0);
        box.addView(sub);
        return box;
    }

    private static Bitmap decodeBounded(String path, int reqW, int reqH) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            int maxDim = Math.max(reqW, reqH);
            while (Math.max(bounds.outWidth, bounds.outHeight) / sample > maxDim * 2) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeFile(path, opts);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isTelevision(Activity act) {
        int uiMode = act.getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;
        return uiMode == Configuration.UI_MODE_TYPE_TELEVISION
                || act.getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK);
    }
}

package org.bili.rust.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Cold-start skippable Splash overlay for Go & HD.
 * - Default OFF: returns in <0.1ms with zero memory or view allocation.
 * - Runs at most once per process launch (never repeats on Activity.recreate()).
 * - Uses locally cached poster JPEG or custom gallery image, fading out after 1.2s
 *   while the main feed loads underneath.
 */
public final class SplashOverlayHelper {
    private static boolean shownThisProcess = false;

    private SplashOverlayHelper() {}

    public static void showIfConfigured(Activity activity) {
        if (activity == null || shownThisProcess) return;
        UiPrefs prefs = UiPrefs.get(activity);
        if (!prefs.isSplashEnabled()) return;
        Set<String> ids = prefs.getSelectedSplashIds();
        if (ids == null || ids.isEmpty()) return;

        List<String> list = new ArrayList<>(ids);
        String chosen = list.get(new Random().nextInt(list.size()));
        shownThisProcess = true;

        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) return;
        ViewGroup root = (ViewGroup) content;

        float d = activity.getResources().getDisplayMetrics().density;
        FrameLayout overlay = new FrameLayout(activity);
        overlay.setClickable(true);

        ImageView iv = new ImageView(activity);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap bmp = loadBitmapForId(activity, chosen);
        if (bmp != null) {
            iv.setImageBitmap(bmp);
            overlay.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            SplashConfigActivity.SplashPreset p = SplashConfigActivity.findPreset(chosen);
            if (p == null) return;
            overlay.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{p.colorTop, p.colorMid, p.colorBottom}));
            TextView label = new TextView(activity);
            label.setText(p.title);
            label.setTextColor(ThemeHelper.contrastOnColor(p.colorMid));
            label.setTextSize(28f);
            label.setGravity(Gravity.CENTER);
            overlay.addView(label, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        TextView skip = new TextView(activity);
        skip.setText("跳过");
        skip.setTextColor(0xFFFFFFFF);
        skip.setTextSize(13f);
        GradientDrawable skipBg = new GradientDrawable();
        skipBg.setColor(0x66000000);
        skipBg.setCornerRadius(16 * d);
        skip.setBackground(skipBg);
        skip.setPadding((int) (14 * d), (int) (6 * d), (int) (14 * d), (int) (6 * d));
        FrameLayout.LayoutParams sLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        final int baseTop = (int) (12 * d);
        final int baseEnd = (int) (18 * d);
        sLp.setMargins(0, baseTop, baseEnd, 0);
        overlay.addView(skip, sLp);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(overlay, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                    | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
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
            overlay.animate().alpha(0f).setDuration(220L)
                    .withEndAction(() -> root.removeView(overlay)).start();
        };
        skip.setOnClickListener(v -> dismiss.run());
        overlay.setOnClickListener(v -> dismiss.run());
        h.postDelayed(dismiss, 1200L);
    }

    private static Bitmap loadBitmapForId(Activity act, String id) {
        try {
            File f = id.startsWith("file:")
                    ? new File(id.substring(5))
                    : new File(SplashConfigActivity.cacheDir(act), id + ".jpg");
            if (!f.isFile()) return null;
            return BitmapFactory.decodeFile(f.getAbsolutePath());
        } catch (Throwable ignored) {
            return null;
        }
    }
}

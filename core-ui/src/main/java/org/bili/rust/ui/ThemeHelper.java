package org.bili.rust.ui;

import android.content.Context;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;

/**
 * Applies Official Bilibili Daylight (Fresh White + Sakura Pink),
 * Eye-Care Night, or Follow System theme globally.
 */
public final class ThemeHelper {
    public static final int MODE_DAYLIGHT = 0;
    public static final int MODE_NIGHT = 1;
    public static final int MODE_SYSTEM = 2;

    private ThemeHelper() {}

    public static void applySavedTheme(Context ctx) {
        int mode = UiPrefs.get(ctx).getThemeMode();
        applyMode(mode);
    }

    public static void applyMode(int mode) {
        if (mode == MODE_NIGHT) {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        } else if (mode == MODE_SYSTEM) {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        } else {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
        }
    }

    public static String modeLabel(int mode) {
        if (mode == MODE_NIGHT) return "护眼深色";
        if (mode == MODE_SYSTEM) return "跟随系统";
        return "清爽日间（哔哩粉）";
    }

    public static int textPrimary(Context ctx) {
        return ContextCompat.getColor(ctx, R.color.cinema_text_primary);
    }

    public static int textSecondary(Context ctx) {
        return ContextCompat.getColor(ctx, R.color.cinema_text_secondary);
    }

    public static int brandPink(Context ctx) {
        return ContextCompat.getColor(ctx, R.color.bili_pink);
    }

    public static int textTertiary(Context ctx) {
        return ContextCompat.getColor(ctx, R.color.cinema_text_tertiary);
    }

    public static int surface(Context ctx) {
        return ContextCompat.getColor(ctx, R.color.cinema_surface_1);
    }

    public static int brandPinkSoft(Context ctx) {
        return ContextCompat.getColor(ctx, R.color.bili_pink_translucent);
    }

    public static int ctaText(Context ctx) {
        return ContextCompat.getColor(ctx, R.color.bili_cta_text);
    }
}

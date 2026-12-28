package org.bili.rust.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.Window;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.navigationrail.NavigationRailView;

/**
 * Applies Official Bilibili 8 classic themes (简洁白 / 少女粉 / 主题黑 / 高能红 /
 * 咸蛋黄 / 早苗绿 / 宝石蓝 / 罗兰紫) as well as Daylight/Night/Follow-System modes.
 */
public final class ThemeHelper {
    public static final int MODE_DAYLIGHT = 0;
    public static final int MODE_NIGHT = 1;
    public static final int MODE_SYSTEM = 2;

    public static final class Palette {
        public final int id;
        public final String name;
        public final int accentColor;
        public final int headerBg;
        public final int headerFg;
        public final boolean isDark;
        public final String badgeText;

        public Palette(int id, String name, int accentColor, int headerBg, int headerFg,
                       boolean isDark, String badgeText) {
            this.id = id;
            this.name = name;
            this.accentColor = accentColor;
            this.headerBg = headerBg;
            this.headerFg = headerFg;
            this.isDark = isDark;
            this.badgeText = badgeText;
        }
    }

    public static final Palette[] PALETTES = {
            new Palette(0, "简洁白", 0xFFFB7299, 0xFFFFFFFF, 0xFF18191C, false, "永久使用"),
            new Palette(1, "少女粉", 0xFFFB7299, 0xFFFB7299, 0xFFFFFFFF, false, "永久使用"),
            new Palette(2, "主题黑", 0xFFFB7299, 0xFF18181D, 0xFFFFFFFF, true, "永久使用"),
            new Palette(3, "高能红", 0xFFF44336, 0xFFF44336, 0xFFFFFFFF, false, "永久使用"),
            new Palette(4, "咸蛋黄", 0xFFF9A825, 0xFFFBC02D, 0xFF212121, false, "永久使用"),
            new Palette(5, "早苗绿", 0xFF689F38, 0xFF8BC34A, 0xFFFFFFFF, false, "永久使用"),
            new Palette(6, "宝石蓝", 0xFF1976D2, 0xFF2196F3, 0xFFFFFFFF, false, "永久使用"),
            new Palette(7, "罗兰紫", 0xFF8E24AA, 0xFF9C27B0, 0xFFFFFFFF, false, "永久使用"),
    };

    private ThemeHelper() {}

    public static Palette paletteById(int id) {
        if (id < 0 || id >= PALETTES.length) return PALETTES[0];
        return PALETTES[id];
    }

    public static Palette currentPalette(Context ctx) {
        if (ctx == null) return PALETTES[0];
        UiPrefs prefs = UiPrefs.get(ctx);
        Palette p = paletteById(prefs.getThemePalette());
        if (prefs.getThemeMode() == MODE_NIGHT && !p.isDark) {
            return PALETTES[2];
        }
        return p;
    }

    public static int accentColor(Context ctx) {
        return currentPalette(ctx).accentColor;
    }

    public static int headerBg(Context ctx) {
        return currentPalette(ctx).headerBg;
    }

    public static int headerFg(Context ctx) {
        return currentPalette(ctx).headerFg;
    }

    public static String paletteName(Context ctx) {
        return currentPalette(ctx).name;
    }

    public static void applySavedTheme(Context ctx) {
        int mode = UiPrefs.get(ctx).getThemeMode();
        applyMode(mode);
    }

    public static void applyPalette(Context ctx, int paletteId) {
        Palette p = paletteById(paletteId);
        UiPrefs prefs = UiPrefs.get(ctx);
        prefs.setThemePalette(p.id);
        int mode = p.isDark ? MODE_NIGHT : MODE_DAYLIGHT;
        prefs.setThemeMode(mode);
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

    public static void applyActivityChrome(Activity act, View topBar,
                                           SwipeRefreshLayout swipe,
                                           BottomNavigationView bottomNav,
                                           NavigationRailView rail) {
        if (act == null) return;
        Palette p = currentPalette(act);
        int accent = p.accentColor;
        int inactive = p.isDark ? 0xFFA1A1AA : 0xFF757B84;
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{-android.R.attr.state_checked}
        };
        ColorStateList navColors = new ColorStateList(states, new int[]{accent, inactive});
        int pillBg = (accent & 0x00FFFFFF) | (p.isDark ? 0x33000000 : 0x1F000000);
        ColorStateList indicatorColors = ColorStateList.valueOf(pillBg);

        if (swipe != null) {
            swipe.setColorSchemeColors(accent);
        }
        if (bottomNav != null) {
            bottomNav.setItemIconTintList(navColors);
            bottomNav.setItemTextColor(navColors);
            bottomNav.setItemActiveIndicatorColor(indicatorColors);
        }
        if (rail != null) {
            rail.setItemIconTintList(navColors);
            rail.setItemTextColor(navColors);
            rail.setItemActiveIndicatorColor(indicatorColors);
        }
        if (topBar != null && p.id != 0 && !p.isDark) {
            topBar.setBackgroundColor(p.headerBg);
        }
        Window w = act.getWindow();
        if (w != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            boolean lightBar = !p.isDark && isLightColor(p.headerBg);
            WindowInsetsControllerCompat ctrl = new WindowInsetsControllerCompat(w, w.getDecorView());
            ctrl.setAppearanceLightStatusBars(lightBar);
        }
    }

    private static boolean isLightColor(int color) {
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        double luma = 0.299 * r + 0.587 * g + 0.114 * b;
        return luma >= 165.0;
    }

    public static int textPrimary(Context ctx) {
        return ContextCompat.getColor(ctx, R.color.cinema_text_primary);
    }

    public static int textSecondary(Context ctx) {
        return ContextCompat.getColor(ctx, R.color.cinema_text_secondary);
    }

    public static int brandPink(Context ctx) {
        return accentColor(ctx);
    }

    public static int textTertiary(Context ctx) {
        return ContextCompat.getColor(ctx, R.color.cinema_text_tertiary);
    }

    public static int surface(Context ctx) {
        return ContextCompat.getColor(ctx, R.color.cinema_surface_1);
    }

    public static int brandPinkSoft(Context ctx) {
        int accent = accentColor(ctx);
        return (accent & 0x00FFFFFF) | 0x24000000;
    }

    public static int ctaText(Context ctx) {
        return ContextCompat.getColor(ctx, R.color.bili_cta_text);
    }
}

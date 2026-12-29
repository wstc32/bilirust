package org.bili.rust.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.navigationrail.NavigationRailView;
import com.google.android.material.progressindicator.LinearProgressIndicator;

/**
 * Applies Official Bilibili 8 classic themes (简洁白 / 少女粉 / 主题黑 / 高能红 /
 * 咸蛋黄 / 早苗绿 / 宝石蓝 / 罗兰紫), dynamic status/navigation bar contrast,
 * top/bottom chrome & Mine card accent tinting, and Daylight/Night/System modes.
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
            new Palette(1, "少女粉", 0xFFD81B60, 0xFFD4346B, 0xFFFFFFFF, false, "永久使用"),
            new Palette(2, "主题黑", 0xFFFB7299, 0xFF18181D, 0xFFFFFFFF, true, "永久使用"),
            new Palette(3, "高能红", 0xFFD32F2F, 0xFFD32F2F, 0xFFFFFFFF, false, "永久使用"),
            new Palette(4, "咸蛋黄", 0xFFF9A825, 0xFFFBC02D, 0xFF18191C, false, "永久使用"),
            new Palette(5, "早苗绿", 0xFF558B2F, 0xFF8BC34A, 0xFF18191C, false, "永久使用"),
            new Palette(6, "宝石蓝", 0xFF1976D2, 0xFF1976D2, 0xFFFFFFFF, false, "永久使用"),
            new Palette(7, "罗兰紫", 0xFF8E24AA, 0xFF8E24AA, 0xFFFFFFFF, false, "永久使用"),
    };

    private ThemeHelper() {}

    public static Palette paletteById(int id) {
        if (id < 0 || id >= PALETTES.length) return PALETTES[0];
        return PALETTES[id];
    }

    /** True when the effective UI mode is dark (explicit dark mode OR system dark mode). */
    public static boolean isNightActive(Context ctx) {
        if (ctx == null) return false;
        int mode = UiPrefs.get(ctx).getThemeMode();
        if (mode == MODE_NIGHT) return true;
        if (mode == MODE_DAYLIGHT) return false;
        int uiMask = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return uiMask == Configuration.UI_MODE_NIGHT_YES;
    }

    public static Palette currentPalette(Context ctx) {
        if (ctx == null) return PALETTES[0];
        UiPrefs prefs = UiPrefs.get(ctx);
        Palette chosen = paletteById(prefs.getThemePalette());
        if (isNightActive(ctx) && !chosen.isDark) {
            // Preserve the user's chosen accent color on a dark cinema surface.
            return new Palette(chosen.id, chosen.name, chosen.accentColor,
                    0xFF18181D, 0xFFF4F4F5, true, chosen.badgeText);
        }
        return chosen;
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

    public static int mineCardTopColor(Palette p) {
        return p.isDark
                ? blendWithAlpha(p.accentColor, 0x38, 0x1A1C22)
                : (p.id == 0 ? 0xFFFDF2F6 : blendWithAlpha(p.headerBg, 0x36, 0xFFFFFF));
    }

    public static int mineCardTopColor(Context ctx) {
        return mineCardTopColor(currentPalette(ctx));
    }

    public static int effectiveTopBarBg(Context ctx) {
        Palette p = currentPalette(ctx);
        if (p.isDark) return 0xFF141519;
        if (p.id != 0) return p.headerBg;
        return ContextCompat.getColor(ctx, R.color.yt_surface_root);
    }

    public static int effectiveTopBarFg(Context ctx) {
        return contrastOnColor(effectiveTopBarBg(ctx));
    }

    /**
     * Dynamically adapts status bar & navigation bar icon brightness to the actual
     * top bar background luminance and dark mode state — never hardcoded white/black.
     */
    public static void applySystemBars(Activity act, int topBarBgColor) {
        if (act == null) return;
        Window w = act.getWindow();
        if (w == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            w.setStatusBarContrastEnforced(false);
        }
        boolean night = isNightActive(act);
        boolean lightStatusIcons = isLightBackground(topBarBgColor);
        boolean lightNavIcons = !night;
        WindowInsetsControllerCompat ctrl = new WindowInsetsControllerCompat(w, w.getDecorView());
        ctrl.setAppearanceLightStatusBars(lightStatusIcons);
        ctrl.setAppearanceLightNavigationBars(lightNavIcons);
    }

    public static void applyActivityChrome(Activity act, View topBar,
                                           SwipeRefreshLayout swipe,
                                           BottomNavigationView bottomNav,
                                           NavigationRailView rail) {
        if (act == null) return;
        Palette p = currentPalette(act);
        int accent = p.accentColor;
        boolean dark = p.isDark;
        int inactive = dark ? 0xFFA1A1AA : 0xFF757B84;
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{-android.R.attr.state_checked}
        };
        ColorStateList navColors = new ColorStateList(states, new int[]{accent, inactive});
        int pillBg = (accent & 0x00FFFFFF) | (dark ? 0x38000000 : 0x24000000);
        ColorStateList indicatorColors = ColorStateList.valueOf(pillBg);

        if (swipe != null) {
            swipe.setColorSchemeColors(accent);
        }
        if (bottomNav != null) {
            bottomNav.setItemIconTintList(navColors);
            bottomNav.setItemTextColor(navColors);
            bottomNav.setItemActiveIndicatorColor(indicatorColors);
            int navBg = dark ? 0xFF18191E : 0xFFFFFFFF;
            bottomNav.setBackgroundColor(navBg);
        }
        if (rail != null) {
            rail.setItemIconTintList(navColors);
            rail.setItemTextColor(navColors);
            rail.setItemActiveIndicatorColor(indicatorColors);
        }
        int effectiveTopBg = effectiveTopBarBg(act);
        if (topBar != null) {
            topBar.setBackgroundColor(effectiveTopBg);
        }
        applySystemBars(act, effectiveTopBg);
    }

    /** Tints header title & action icons so they stay legible on both colored and dark top bars. */
    public static void applyHeaderTint(Context ctx, TextView title, ImageView... icons) {
        if (ctx == null) return;
        int fg = effectiveTopBarFg(ctx);
        if (title != null) title.setTextColor(fg);
        if (icons != null) {
            for (ImageView iv : icons) {
                if (iv != null) iv.setColorFilter(fg);
            }
        }
    }

    /** Gives the Mine profile banner card and level EXP bar a clear theme accent presence. */
    public static void applyMineCardTheme(Context ctx, View cardAccount, LinearProgressIndicator expBar) {
        if (ctx == null) return;
        Palette p = currentPalette(ctx);
        if (cardAccount != null) {
            int start = mineCardTopColor(p);
            int end = p.isDark ? 0xFF18191F : 0xFFFFFFFF;
            GradientDrawable grad = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM, new int[]{start, end});
            cardAccount.setBackground(grad);
        }
        if (expBar != null) {
            expBar.setIndicatorColor(p.accentColor);
            expBar.setTrackColor((p.accentColor & 0x00FFFFFF) | (p.isDark ? 0x30000000 : 0x24000000));
        }
    }

    /** Adapts Mine header text and icon colors to the Mine banner top background (WCAG AA). */
    public static void applyMineCardTint(Context ctx, TextView[] primaryTexts,
                                         TextView[] secondaryTexts, ImageView... icons) {
        if (ctx == null) return;
        int start = mineCardTopColor(ctx);
        int fg = contrastOnColor(start);
        int fgSub = secondaryOnColor(start);
        if (primaryTexts != null) {
            for (TextView tv : primaryTexts) {
                if (tv != null) tv.setTextColor(fg);
            }
        }
        if (secondaryTexts != null) {
            for (TextView tv : secondaryTexts) {
                if (tv != null) tv.setTextColor(fgSub);
            }
        }
        if (icons != null) {
            for (ImageView iv : icons) {
                if (iv != null) iv.setColorFilter(fg);
            }
        }
    }

    private static int blendWithAlpha(int fg, int alpha, int bg) {
        float a = alpha / 255f;
        int r = Math.round(((fg >> 16) & 0xFF) * a + ((bg >> 16) & 0xFF) * (1f - a));
        int g = Math.round(((fg >> 8) & 0xFF) * a + ((bg >> 8) & 0xFF) * (1f - a));
        int b = Math.round((fg & 0xFF) * a + (bg & 0xFF) * (1f - a));
        return 0xFF000000 | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
    }

    /** Pure-Java WCAG 2.x relative luminance (0.0 = black, 1.0 = white). */
    public static double relativeLuminance(int argb) {
        double r = linearizeChannel(((argb >> 16) & 0xFF) / 255.0);
        double g = linearizeChannel(((argb >> 8) & 0xFF) / 255.0);
        double b = linearizeChannel((argb & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linearizeChannel(double c) {
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** Pure-Java WCAG 2.x contrast ratio between two opaque ARGB colors. */
    public static double contrastRatio(int fgArgb, int bgArgb) {
        double l1 = relativeLuminance(fgArgb);
        double l2 = relativeLuminance(bgArgb);
        double lighter = Math.max(l1, l2);
        double darker = Math.min(l1, l2);
        return (lighter + 0.05) / (darker + 0.05);
    }

    /** Returns high-contrast foreground color (#FFFFFFFF or #FF18191C) for the given background. */
    public static int contrastOnColor(int bgArgb) {
        double whiteRatio = contrastRatio(0xFFFFFFFF, bgArgb);
        double darkRatio = contrastRatio(0xFF18191C, bgArgb);
        return whiteRatio >= darkRatio ? 0xFFFFFFFF : 0xFF18191C;
    }

    /** True when dark foreground icons/text are more legible than white on {@code bgArgb}. */
    public static boolean isLightBackground(int bgArgb) {
        return contrastOnColor(bgArgb) == 0xFF18191C;
    }

    /** Secondary foreground color guaranteed to meet WCAG AA (>= 4.5:1) on {@code bgArgb}. */
    public static int secondaryOnColor(int bgArgb) {
        if (isLightBackground(bgArgb)) {
            return contrastRatio(0xFF4B5058, bgArgb) >= 4.5 ? 0xFF4B5058 : 0xFF18191C;
        }
        return contrastRatio(0xFFD4D7DD, bgArgb) >= 4.5 ? 0xFFD4D7DD : 0xFFFFFFFF;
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

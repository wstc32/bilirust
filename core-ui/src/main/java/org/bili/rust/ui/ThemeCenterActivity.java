package org.bili.rust.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;

/**
 * Fullscreen Bilibili Theme Center ("全部主题") for Go & HD.
 * Features the 8 classic monochrome themes with mini-app preview cards,
 * instant selection ring, night quick toggle, and persistent "立即装扮" action.
 */
public final class ThemeCenterActivity extends AppCompatActivity {
    private static Runnable pendingOnApplied;

    private int selectedId;
    private float d;
    private TextView tvStatus;
    private TextView btnApply;
    private LinearLayout gridHost;

    public static void launch(Context ctx, Runnable onApplied) {
        pendingOnApplied = onApplied;
        Intent i = new Intent(ctx, ThemeCenterActivity.class);
        MotionHelper.startWithSlide(ctx, i);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applySavedTheme(this);
        super.onCreate(savedInstanceState);
        MotionHelper.applyActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        d = getResources().getDisplayMetrics().density;
        ThemeHelper.Palette cur = ThemeHelper.currentPalette(this);
        selectedId = cur.id;
        boolean darkUi = cur.isDark;

        int bgRoot = darkUi ? 0xFF141519 : ContextCompat.getColor(this, R.color.yt_surface_root);
        int bgCard = darkUi ? 0xFF1E2026 : 0xFFFFFFFF;
        int dividerColor = darkUi ? 0xFF2A2C33 : 0xFFEBECEF;
        ThemeHelper.applySystemBars(this, bgCard);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bgRoot);
        DisplaySafeAreaHelper.applySafePadding(root);

        // Top Bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(bgCard);
        topBar.setPadding((int) (8 * d), (int) (10 * d), (int) (16 * d), (int) (10 * d));

        ImageView btnBack = new ImageView(this);
        btnBack.setImageResource(R.drawable.ic_bili_back);
        btnBack.setColorFilter(ThemeHelper.textPrimary(this));
        btnBack.setPadding((int) (10 * d), (int) (10 * d), (int) (10 * d), (int) (10 * d));
        btnBack.setOnClickListener(v -> finish());
        topBar.addView(btnBack, new LinearLayout.LayoutParams((int) (44 * d), (int) (44 * d)));

        TextView title = new TextView(this);
        title.setText("全部主题");
        title.setTextColor(ThemeHelper.textPrimary(this));
        title.setTextSize(18f);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        topBar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View spacer = new View(this);
        topBar.addView(spacer, new LinearLayout.LayoutParams((int) (44 * d), (int) (44 * d)));
        root.addView(topBar);
        wideTopBar = topBar;

        // Tab Strip
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabs.setBackgroundColor(bgCard);
        tabs.setPadding((int) (20 * d), (int) (4 * d), (int) (16 * d), (int) (0));

        LinearLayout tabWrap = new LinearLayout(this);
        tabWrap.setOrientation(LinearLayout.VERTICAL);
        tabWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView tabLabel = new TextView(this);
        tabLabel.setText("单色主题");
        tabLabel.setTextColor(cur.accentColor);
        tabLabel.setTextSize(15f);
        tabLabel.setTypeface(null, Typeface.BOLD);
        tabLabel.setPadding((int) (6 * d), (int) (8 * d), (int) (6 * d), (int) (8 * d));
        tabWrap.addView(tabLabel);
        View indicator = new View(this);
        indicator.setBackgroundColor(cur.accentColor);
        tabWrap.addView(indicator, new LinearLayout.LayoutParams((int) (28 * d), (int) (3 * d)));
        tabs.addView(tabWrap);

        View tabSpacer = new View(this);
        tabs.addView(tabSpacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView nightPill = new TextView(this);
        nightPill.setText(darkUi ? "切回日间" : "夜间深色");
        nightPill.setTextSize(12.5f);
        nightPill.setTextColor(ThemeHelper.textSecondary(this));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(darkUi ? 0xFF2A2C33 : 0xFFF2F3F5);
        pillBg.setCornerRadius(16 * d);
        nightPill.setBackground(pillBg);
        nightPill.setPadding((int) (12 * d), (int) (6 * d), (int) (12 * d), (int) (6 * d));
        nightPill.setOnClickListener(v -> {
            int target = darkUi ? 0 : 2;
            ThemeHelper.applyPalette(this, target);
            notifyAppliedAndFinish("已切换为 " + ThemeHelper.paletteById(target).name);
        });
        tabs.addView(nightPill);
        root.addView(tabs);
        wideTabs = tabs;

        View div = new View(this);
        div.setBackgroundColor(dividerColor);
        root.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) Math.max(1, d)));

        // Scrollable Theme Grid
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        gridHost = new LinearLayout(this);
        gridHost.setOrientation(LinearLayout.VERTICAL);
        gridHost.setPadding((int) (12 * d), (int) (14 * d), (int) (12 * d), (int) (18 * d));
        scroll.addView(gridHost);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom Fixed Apply Bar
        View bDiv = new View(this);
        bDiv.setBackgroundColor(dividerColor);
        root.addView(bDiv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) Math.max(1, d)));

        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER_VERTICAL);
        bottomBar.setBackgroundColor(bgCard);
        bottomBar.setPadding((int) (18 * d), (int) (12 * d), (int) (18 * d), (int) (14 * d));

        tvStatus = new TextView(this);
        tvStatus.setTextSize(13.5f);
        tvStatus.setTextColor(ThemeHelper.textSecondary(this));
        bottomBar.addView(tvStatus, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnApply = new TextView(this);
        btnApply.setText("立即装扮");
        btnApply.setTextSize(15f);
        btnApply.setTypeface(null, Typeface.BOLD);
        btnApply.setTextColor(0xFFFFFFFF);
        btnApply.setGravity(Gravity.CENTER);
        btnApply.setPadding((int) (28 * d), (int) (11 * d), (int) (28 * d), (int) (11 * d));
        btnApply.setOnClickListener(v -> {
            ThemeHelper.Palette chosen = ThemeHelper.paletteById(selectedId);
            ThemeHelper.applyPalette(this, chosen.id);
            notifyAppliedAndFinish("已应用主题：" + chosen.name);
        });
        bottomBar.addView(btnApply);
        root.addView(bottomBar);
        wideBottomBar = bottomBar;

        setContentView(root);
        applyWideLayout();
        renderGrid();
        updateBottomBar();
    }

    private View wideTopBar;
    private View wideTabs;
    private View wideBottomBar;

    private void applyWideLayout() {
        WideLayoutHelper.applyCenteredMaxWidth(wideTopBar, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 12);
        WideLayoutHelper.applyCenteredMaxWidth(wideTabs, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 20);
        WideLayoutHelper.applyCenteredMaxWidth(gridHost, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 12);
        WideLayoutHelper.applyCenteredMaxWidth(wideBottomBar, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 18);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyWideLayout();
        if (gridHost != null) renderGrid();
    }

    private void notifyAppliedAndFinish(String toastMsg) {
        Runnable cb = pendingOnApplied;
        pendingOnApplied = null;
        if (cb != null) cb.run();
        finish();
    }

    private void renderGrid() {
        gridHost.removeAllViews();
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int cols = (screenW / d) >= 600f ? 4 : 3;
        ThemeHelper.Palette[] list = ThemeHelper.PALETTES;
        LinearLayout row = null;
        for (int i = 0; i < list.length; i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rLp.bottomMargin = (int) (12 * d);
                gridHost.addView(row, rLp);
            }
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            int m = (int) (4 * d);
            cLp.setMargins(m, 0, m, 0);
            row.addView(buildThemeCard(list[i]), cLp);
        }
        int rem = list.length % cols;
        if (row != null && rem != 0) {
            for (int i = rem; i < cols; i++) {
                View empty = new View(this);
                LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(0, 1, 1f);
                int m = (int) (4 * d);
                eLp.setMargins(m, 0, m, 0);
                row.addView(empty, eLp);
            }
        }
    }

    private View buildThemeCard(ThemeHelper.Palette p) {
        boolean sel = (p.id == selectedId);
        boolean darkUi = ThemeHelper.currentPalette(this).isDark;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(darkUi ? 0xFF1E2026 : 0xFFFFFFFF);
        cardBg.setCornerRadius(10 * d);
        cardBg.setStroke(sel ? (int) (2 * d) : (int) Math.max(1, d * 0.8f),
                sel ? p.accentColor : (darkUi ? 0xFF2F323B : 0xFFE6E8EC));
        card.setBackground(cardBg);
        card.setClipToOutline(true);

        // Mini-app preview canvas
        LinearLayout preview = new LinearLayout(this);
        preview.setOrientation(LinearLayout.VERTICAL);
        preview.setBackgroundColor(p.isDark ? 0xFF1E2026 : 0xFFF7F8FA);

        // Preview header block
        LinearLayout pHeader = new LinearLayout(this);
        pHeader.setOrientation(LinearLayout.HORIZONTAL);
        pHeader.setGravity(Gravity.CENTER_VERTICAL);
        pHeader.setBackgroundColor(p.headerBg);
        pHeader.setPadding((int) (8 * d), (int) (14 * d), (int) (8 * d), (int) (12 * d));

        View avatar = new View(this);
        GradientDrawable avBg = new GradientDrawable();
        avBg.setShape(GradientDrawable.OVAL);
        avBg.setColor(p.id == 0 ? 0xFFFB7299 : (p.headerFg & 0x00FFFFFF) | 0xDD000000);
        avatar.setBackground(avBg);
        pHeader.addView(avatar, new LinearLayout.LayoutParams((int) (22 * d), (int) (22 * d)));

        LinearLayout pLines = new LinearLayout(this);
        pLines.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lLp.setMarginStart((int) (6 * d));
        View line1 = new View(this);
        line1.setBackgroundColor((p.headerFg & 0x00FFFFFF) | 0xCC000000);
        pLines.addView(line1, new LinearLayout.LayoutParams((int) (34 * d), (int) (5 * d)));
        View line2 = new View(this);
        line2.setBackgroundColor((p.headerFg & 0x00FFFFFF) | 0x66000000);
        LinearLayout.LayoutParams l2Lp = new LinearLayout.LayoutParams((int) (24 * d), (int) (4 * d));
        l2Lp.topMargin = (int) (4 * d);
        pLines.addView(line2, l2Lp);
        pHeader.addView(pLines, lLp);
        preview.addView(pHeader, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (56 * d)));

        // Preview body mockup (stats row + accent banner + 2 mini cards)
        LinearLayout pBody = new LinearLayout(this);
        pBody.setOrientation(LinearLayout.VERTICAL);
        pBody.setPadding((int) (8 * d), (int) (8 * d), (int) (8 * d), (int) (10 * d));

        View bar = new View(this);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor((p.accentColor & 0x00FFFFFF) | 0x26000000);
        barBg.setCornerRadius(4 * d);
        bar.setBackground(barBg);
        pBody.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (12 * d)));

        LinearLayout icons = new LinearLayout(this);
        icons.setOrientation(LinearLayout.HORIZONTAL);
        icons.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        iLp.topMargin = (int) (10 * d);
        for (int k = 0; k < 4; k++) {
            View dot = new View(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(k == 0 ? p.accentColor : (p.isDark ? 0xFF3A3D47 : 0xFFD9DCE2));
            dot.setBackground(dotBg);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams((int) (10 * d), (int) (10 * d));
            dLp.setMargins((int) (4 * d), 0, (int) (4 * d), 0);
            icons.addView(dot, dLp);
        }
        pBody.addView(icons, iLp);

        View cardMock = new View(this);
        GradientDrawable cmBg = new GradientDrawable();
        cmBg.setColor(p.isDark ? 0xFF282B34 : 0xFFECEDF1);
        cmBg.setCornerRadius(4 * d);
        cardMock.setBackground(cmBg);
        LinearLayout.LayoutParams cmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (26 * d));
        cmLp.topMargin = (int) (10 * d);
        pBody.addView(cardMock, cmLp);

        preview.addView(pBody);

        FrameLayout previewWrap = new FrameLayout(this);
        previewWrap.addView(preview, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (sel) {
            TextView check = new TextView(this);
            check.setText("✓");
            check.setTextColor(ThemeHelper.contrastOnColor(p.accentColor));
            check.setTextSize(12f);
            check.setTypeface(null, Typeface.BOLD);
            check.setGravity(Gravity.CENTER);
            GradientDrawable chkBg = new GradientDrawable();
            chkBg.setShape(GradientDrawable.OVAL);
            chkBg.setColor(p.accentColor);
            check.setBackground(chkBg);
            FrameLayout.LayoutParams chkLp = new FrameLayout.LayoutParams((int) (20 * d), (int) (20 * d), Gravity.END | Gravity.TOP);
            chkLp.setMargins(0, (int) (6 * d), (int) (6 * d), 0);
            previewWrap.addView(check, chkLp);
        }
        card.addView(previewWrap);

        // Label footer
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setPadding((int) (8 * d), (int) (7 * d), (int) (8 * d), (int) (8 * d));

        TextView name = new TextView(this);
        name.setText(p.name);
        name.setTextSize(13f);
        name.setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
        name.setTextColor(sel ? p.accentColor : ThemeHelper.textPrimary(this));
        footer.addView(name);

        TextView badge = new TextView(this);
        badge.setText(p.badgeText);
        badge.setTextSize(10.5f);
        badge.setTextColor(ThemeHelper.textTertiary(this));
        footer.addView(badge);

        card.addView(footer);
        card.setOnClickListener(v -> {
            selectedId = p.id;
            renderGrid();
            updateBottomBar();
        });
        return card;
    }

    private void updateBottomBar() {
        ThemeHelper.Palette p = ThemeHelper.paletteById(selectedId);
        tvStatus.setText(p.badgeText + " · 已选：" + p.name);
        btnApply.setTextColor(ThemeHelper.contrastOnColor(p.accentColor));
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(p.accentColor);
        btnBg.setCornerRadius(22 * d);
        btnApply.setBackground(btnBg);
    }

    @Override
    public void finish() {
        super.finish();
        MotionHelper.finishWithSlide(this);
    }

    @Override
    protected void onDestroy() {
        pendingOnApplied = null;
        super.onDestroy();
    }
}

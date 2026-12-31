package org.bili.rust.ui;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;

import org.bili.rust.bridge.BiliModels;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fullscreen Splash Screen Settings ("开屏画面设置") for Go, HD & TV.
 * Fetches real official non-commercial splash screens via Rust bili-net
 * (brand/list + splash/list) and supports user-imported local gallery photos.
 * Legacy preset IDs are safely migrated/ignored on load.
 */
public final class SplashConfigActivity extends AppCompatActivity {
    private static final int REQ_PICK_IMAGE = 7102;
    private static Runnable pendingOnSaved;

    private UiPrefs prefs;
    private float d;
    private int accent;
    private boolean isTv;
    private int activeTab = 0; // 0=official, 1=custom
    private boolean enabled;
    private boolean loadingOfficial = false;
    private String officialStatusHint = "";
    private Set<String> selectedIds = new LinkedHashSet<>();
    private List<String> customPaths = new ArrayList<>();
    private List<BiliModels.SplashItem> officialItems = new ArrayList<>();

    private LinearLayout contentHost;
    private TextView[] tabViews = new TextView[2];
    private View[] tabBars = new View[2];
    private TextView tvSummary;

    public static void launch(Context ctx, Runnable onSaved) {
        pendingOnSaved = onSaved;
        Intent i = new Intent(ctx, SplashConfigActivity.class);
        MotionHelper.startWithSlide(ctx, i);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applySavedTheme(this);
        super.onCreate(savedInstanceState);
        MotionHelper.applyActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        prefs = UiPrefs.get(this);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        d = dm.density;
        isTv = isTelevision();
        ThemeHelper.Palette cur = ThemeHelper.currentPalette(this);
        accent = cur.accentColor;
        boolean darkUi = cur.isDark;

        enabled = prefs.isSplashEnabled();
        Set<String> rawIds = prefs.getSelectedSplashIds();
        Set<String> cleaned = SplashLogic.sanitizeSelectedIds(rawIds);
        if (cleaned.size() != rawIds.size()) {
            prefs.setSelectedSplashIds(cleaned);
        }
        selectedIds.addAll(cleaned);
        customPaths.addAll(prefs.getCustomSplashPaths());

        BiliModels.SplashBundle cached = SplashCacheManager.loadCachedBundle(this);
        if (cached.items != null && !cached.items.isEmpty()) {
            officialItems.addAll(cached.items);
        }

        int bgRoot = darkUi ? 0xFF141519 : ContextCompat.getColor(this, R.color.yt_surface_root);
        int bgCard = darkUi ? 0xFF1E2026 : 0xFFFFFFFF;
        int divColor = darkUi ? 0xFF2A2C33 : 0xFFEBECEF;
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
        topBar.setPadding((int) (8 * d), (int) (10 * d), (int) (14 * d), (int) (10 * d));

        ImageView btnBack = new ImageView(this);
        btnBack.setImageResource(R.drawable.ic_bili_back);
        btnBack.setColorFilter(ThemeHelper.textPrimary(this));
        btnBack.setPadding((int) (10 * d), (int) (10 * d), (int) (10 * d), (int) (10 * d));
        btnBack.setFocusable(isTv);
        btnBack.setOnClickListener(v -> finish());
        topBar.addView(btnBack, new LinearLayout.LayoutParams((int) (44 * d), (int) (44 * d)));

        TextView title = new TextView(this);
        title.setText("开屏画面设置");
        title.setTextColor(ThemeHelper.textPrimary(this));
        title.setTextSize(18f);
        title.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.setMarginStart((int) (6 * d));
        topBar.addView(title, tLp);

        TextView btnRefresh = new TextView(this);
        btnRefresh.setText("刷新");
        btnRefresh.setTextColor(ThemeHelper.textSecondary(this));
        btnRefresh.setTextSize(13.5f);
        btnRefresh.setPadding((int) (10 * d), (int) (7 * d), (int) (10 * d), (int) (7 * d));
        btnRefresh.setFocusable(isTv);
        btnRefresh.setOnClickListener(v -> fetchOfficialSplash(true));
        topBar.addView(btnRefresh);

        if (!isTv) {
            TextView btnAdd = new TextView(this);
            btnAdd.setText("+ 相册");
            btnAdd.setTextColor(accent);
            btnAdd.setTextSize(13.5f);
            btnAdd.setTypeface(null, Typeface.BOLD);
            btnAdd.setPadding((int) (10 * d), (int) (7 * d), (int) (10 * d), (int) (7 * d));
            btnAdd.setOnClickListener(v -> pickGalleryImage());
            topBar.addView(btnAdd);
        }
        root.addView(topBar);
        wideTopBar = topBar;

        // Toggle row (strictly aligned with actual cold-start behavior)
        LinearLayout toggleRow = new LinearLayout(this);
        toggleRow.setOrientation(LinearLayout.HORIZONTAL);
        toggleRow.setGravity(Gravity.CENTER_VERTICAL);
        toggleRow.setBackgroundColor(bgCard);
        toggleRow.setPadding((int) (18 * d), (int) (10 * d), (int) (16 * d), (int) (12 * d));

        LinearLayout toggleText = new LinearLayout(this);
        toggleText.setOrientation(LinearLayout.VERTICAL);
        TextView tt = new TextView(this);
        tt.setText("冷启动开屏画面");
        tt.setTextColor(ThemeHelper.textPrimary(this));
        tt.setTextSize(15f);
        tt.setTypeface(null, Typeface.BOLD);
        TextView ts = new TextView(this);
        ts.setText("开启：冷启动展示已缓存的官方/已选开屏（及节日/生日彩蛋）；关闭：直接进入首页不展示");
        ts.setTextColor(ThemeHelper.textSecondary(this));
        ts.setTextSize(12f);
        toggleText.addView(tt);
        toggleText.addView(ts);
        toggleRow.addView(toggleText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        sw.setChecked(enabled);
        sw.setFocusable(isTv);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
            enabled = isChecked;
            updateSummary();
        });
        toggleRow.addView(sw);
        root.addView(toggleRow);
        wideToggleRow = toggleRow;

        // Tabs: 官方开屏 / 本地自定义
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setBackgroundColor(bgCard);
        tabRow.setPadding((int) (16 * d), 0, (int) (16 * d), 0);
        String[] names = {"官方开屏", "本地自定义"};
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            LinearLayout wrap = new LinearLayout(this);
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setGravity(Gravity.CENTER_HORIZONTAL);
            wrap.setPadding((int) (14 * d), (int) (8 * d), (int) (14 * d), 0);
            wrap.setFocusable(isTv);
            TextView tv = new TextView(this);
            tv.setText(names[i]);
            tv.setTextSize(14.5f);
            wrap.addView(tv);
            View bar = new View(this);
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams((int) (34 * d), (int) (3 * d));
            bLp.topMargin = (int) (7 * d);
            wrap.addView(bar, bLp);
            wrap.setOnClickListener(v -> {
                activeTab = idx;
                renderTabs();
                renderContent();
            });
            tabViews[i] = tv;
            tabBars[i] = bar;
            tabRow.addView(wrap);
        }
        root.addView(tabRow);
        wideTabRow = tabRow;

        View div = new View(this);
        div.setBackgroundColor(divColor);
        root.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) Math.max(1, d)));

        // Content scroll
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        contentHost = new LinearLayout(this);
        contentHost.setOrientation(LinearLayout.VERTICAL);
        contentHost.setPadding((int) (12 * d), (int) (12 * d), (int) (12 * d), (int) (18 * d));
        scroll.addView(contentHost);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom bar
        View bDiv = new View(this);
        bDiv.setBackgroundColor(divColor);
        root.addView(bDiv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) Math.max(1, d)));

        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER_VERTICAL);
        bottomBar.setBackgroundColor(bgCard);
        bottomBar.setPadding((int) (18 * d), (int) (12 * d), (int) (18 * d), (int) (14 * d));

        tvSummary = new TextView(this);
        tvSummary.setTextColor(ThemeHelper.textSecondary(this));
        tvSummary.setTextSize(13f);
        bottomBar.addView(tvSummary, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnSave = new TextView(this);
        btnSave.setText("保存");
        btnSave.setTextColor(ThemeHelper.contrastOnColor(accent));
        btnSave.setTextSize(15f);
        btnSave.setTypeface(null, Typeface.BOLD);
        btnSave.setFocusable(isTv);
        GradientDrawable sBg = new GradientDrawable();
        sBg.setColor(accent);
        sBg.setCornerRadius(22 * d);
        btnSave.setBackground(sBg);
        btnSave.setPadding((int) (30 * d), (int) (10 * d), (int) (30 * d), (int) (10 * d));
        btnSave.setOnClickListener(v -> saveAndExit());
        bottomBar.addView(btnSave);
        root.addView(bottomBar);
        wideBottomBar = bottomBar;

        setContentView(root);
        applyWideLayout();
        renderTabs();
        renderContent();
        updateSummary();
        fetchOfficialSplash(officialItems.isEmpty());
    }

    private View wideTopBar;
    private View wideToggleRow;
    private View wideTabRow;
    private View wideBottomBar;

    private void applyWideLayout() {
        WideLayoutHelper.applyCenteredMaxWidth(wideTopBar, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 12);
        WideLayoutHelper.applyCenteredMaxWidth(wideToggleRow, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 18);
        WideLayoutHelper.applyCenteredMaxWidth(wideTabRow, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 16);
        WideLayoutHelper.applyCenteredMaxWidth(contentHost, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 12);
        WideLayoutHelper.applyCenteredMaxWidth(wideBottomBar, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 18);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyWideLayout();
        if (contentHost != null) renderContent();
    }

    private void fetchOfficialSplash(boolean force) {
        if (loadingOfficial) return;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        loadingOfficial = true;
        if (officialItems.isEmpty()) {
            officialStatusHint = "正在从官方接口拉取开屏画面…";
            renderContent();
        }
        SplashCacheManager.refreshInBackground(this, dm.widthPixels, dm.heightPixels, force,
                (bundle, fromNetwork) -> runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    loadingOfficial = false;
                    if (bundle != null && bundle.items != null && !bundle.items.isEmpty()) {
                        officialItems.clear();
                        officialItems.addAll(bundle.items);
                        officialStatusHint = fromNetwork
                                ? "已同步官方开屏（已自动过滤商业广告）" : "";
                    } else if (officialItems.isEmpty()) {
                        officialStatusHint = "暂未获取到官方开屏数据，请检查网络或稍后重试";
                    }
                    renderContent();
                }));
    }

    private void pickGalleryImage() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(i, REQ_PICK_IMAGE);
        } catch (Throwable t) {
            M3Feedback.snackbar(this, "无法打开相册: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_IMAGE || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final Uri uri = data.getData();
        new Thread(() -> {
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) return;
                byte[] buf = readAll(is, 10 * 1024 * 1024);
                if (buf == null) return;
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(buf, 0, buf.length, bounds);
                int sample = 1;
                while (bounds.outWidth / sample > 1200 || bounds.outHeight / sample > 2400) sample *= 2;
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                Bitmap bmp = BitmapFactory.decodeByteArray(buf, 0, buf.length, opts);
                if (bmp == null) return;
                File out = new File(SplashCacheManager.customDir(this),
                        "custom_" + System.currentTimeMillis() + ".jpg");
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 88, fos);
                }
                bmp.recycle();
                String abs = out.getAbsolutePath();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    customPaths.add(0, abs);
                    selectedIds.add(SplashLogic.FILE_PREFIX + abs);
                    enabled = true;
                    activeTab = 1;
                    renderTabs();
                    renderContent();
                    updateSummary();
                    M3Feedback.snackbar(this, "已导入自定义开屏图", Toast.LENGTH_SHORT).show();
                });
            } catch (Throwable ignored) {}
        }, "SplashImport").start();
    }

    private static byte[] readAll(InputStream is, int maxBytes) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] tmp = new byte[8192];
        int total = 0;
        int n;
        while ((n = is.read(tmp)) != -1) {
            total += n;
            if (total > maxBytes) return null;
            bos.write(tmp, 0, n);
        }
        return bos.toByteArray();
    }

    private void renderTabs() {
        for (int i = 0; i < 2; i++) {
            boolean sel = i == activeTab;
            tabViews[i].setTextColor(sel ? accent : ThemeHelper.textSecondary(this));
            tabViews[i].setTypeface(null, Typeface.BOLD);
            tabBars[i].setBackgroundColor(sel ? accent : 0x00000000);
        }
    }

    private void renderContent() {
        contentHost.removeAllViews();
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int cols = (isTv || (screenW / d) >= 600f) ? 4 : 3;
        if (activeTab == 1) {
            renderCustomTab(cols);
        } else {
            renderOfficialTab(cols);
        }
    }

    private void renderOfficialTab(int cols) {
        if (!officialStatusHint.isEmpty()) {
            TextView hint = new TextView(this);
            hint.setText(officialStatusHint);
            hint.setTextColor(ThemeHelper.textSecondary(this));
            hint.setTextSize(12.5f);
            hint.setPadding((int) (4 * d), (int) (4 * d), (int) (4 * d), (int) (10 * d));
            contentHost.addView(hint);
        }
        if (officialItems.isEmpty()) {
            if (!loadingOfficial) {
                TextView retry = new TextView(this);
                retry.setText("点击重新拉取官方开屏列表");
                retry.setTextColor(accent);
                retry.setTextSize(14f);
                retry.setTypeface(null, Typeface.BOLD);
                retry.setPadding((int) (12 * d), (int) (14 * d), (int) (12 * d), (int) (14 * d));
                retry.setFocusable(isTv);
                retry.setOnClickListener(v -> fetchOfficialSplash(true));
                contentHost.addView(retry);
            }
            return;
        }

        TextView tip = new TextView(this);
        tip.setText("数据来自官方开屏接口（未勾选时开启后自动轮播已缓存官方开屏；节日/生日彩蛋按官方有效期与概率触发）。");
        tip.setTextColor(ThemeHelper.textSecondary(this));
        tip.setTextSize(12f);
        tip.setPadding((int) (4 * d), (int) (2 * d), (int) (4 * d), (int) (10 * d));
        contentHost.addView(tip);

        LinearLayout row = null;
        int inRow = 0;
        for (BiliModels.SplashItem item : officialItems) {
            if (row == null || inRow >= cols) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rLp.bottomMargin = (int) (12 * d);
                contentHost.addView(row, rLp);
                inRow = 0;
            }
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cLp.setMargins((int) (4 * d), 0, (int) (4 * d), 0);
            row.addView(buildOfficialCard(item), cLp);
            inRow++;
        }
        fillRowPlaceholders(row, inRow, cols);
    }

    private void renderCustomTab(int cols) {
        TextView hint = new TextView(this);
        hint.setText("从相册添加本地图片，可与官方开屏图混选随机展示（长按卡片删除）。");
        hint.setTextColor(ThemeHelper.textSecondary(this));
        hint.setTextSize(12.5f);
        hint.setPadding((int) (4 * d), (int) (4 * d), (int) (4 * d), (int) (12 * d));
        contentHost.addView(hint);

        LinearLayout row = null;
        int total = customPaths.size() + 1;
        for (int i = 0; i < total; i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rLp.bottomMargin = (int) (12 * d);
                contentHost.addView(row, rLp);
            }
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cLp.setMargins((int) (4 * d), 0, (int) (4 * d), 0);
            if (i == 0) {
                row.addView(buildAddCard(), cLp);
            } else {
                row.addView(buildCustomCard(customPaths.get(i - 1)), cLp);
            }
        }
        fillRowPlaceholders(row, total % cols, cols);
    }

    private void fillRowPlaceholders(LinearLayout row, int inRow, int cols) {
        if (row == null || inRow == 0 || inRow >= cols) return;
        for (int i = inRow; i < cols; i++) {
            LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(0, 1, 1f);
            eLp.setMargins((int) (4 * d), 0, (int) (4 * d), 0);
            row.addView(new View(this), eLp);
        }
    }

    private View buildAddCard() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setFocusable(isTv);
        FrameLayout box = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ThemeHelper.currentPalette(this).isDark ? 0xFF23252C : 0xFFF2F3F5);
        bg.setCornerRadius(10 * d);
        bg.setStroke((int) Math.max(1, d), accent, 6 * d, 4 * d);
        box.setBackground(bg);

        TextView plus = new TextView(this);
        plus.setText("+\n添加图片");
        plus.setTextColor(accent);
        plus.setTextSize(14f);
        plus.setGravity(Gravity.CENTER);
        box.addView(plus, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        col.addView(box, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (170 * d)));
        col.setOnClickListener(v -> pickGalleryImage());
        return col;
    }

    private View buildCustomCard(String path) {
        String id = SplashLogic.FILE_PREFIX + path;
        boolean sel = selectedIds.contains(id);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setFocusable(isTv);

        FrameLayout poster = new FrameLayout(this);
        GradientDrawable clipBg = new GradientDrawable();
        clipBg.setCornerRadius(10 * d);
        clipBg.setColor(0xFF1F222A);
        if (sel) clipBg.setStroke((int) (2 * d), accent);
        poster.setBackground(clipBg);
        poster.setClipToOutline(true);

        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 4;
        Bitmap thumb = BitmapFactory.decodeFile(path, o);
        if (thumb != null) iv.setImageBitmap(thumb);
        poster.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        poster.addView(buildCheckCircle(sel));
        col.addView(poster, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (170 * d)));

        TextView label = new TextView(this);
        label.setText("本地图片");
        label.setTextColor(sel ? accent : ThemeHelper.textPrimary(this));
        label.setTextSize(12f);
        label.setPadding(0, (int) (6 * d), 0, 0);
        col.addView(label);

        col.setOnClickListener(v -> toggleSelect(id));
        col.setOnLongClickListener(v -> {
            customPaths.remove(path);
            selectedIds.remove(id);
            new File(path).delete();
            renderContent();
            updateSummary();
            return true;
        });
        return col;
    }

    private View buildOfficialCard(BiliModels.SplashItem item) {
        String id = SplashLogic.officialIdKey(item.id);
        boolean sel = selectedIds.contains(id);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setFocusable(isTv);

        FrameLayout poster = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ThemeHelper.currentPalette(this).isDark ? 0xFF23252C : 0xFFEAECEF);
        bg.setCornerRadius(10 * d);
        if (sel) bg.setStroke((int) (2 * d), accent);
        poster.setBackground(bg);
        poster.setClipToOutline(true);

        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ImageLoader.loadSized(iv, item.thumb, (int) (140 * d), (int) (220 * d));
        poster.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (item.isEasterEgg) {
            TextView tag = new TextView(this);
            tag.setText("birthday".equals(item.source) ? "生日彩蛋" : "节日彩蛋");
            tag.setTextColor(0xFFFFFFFF);
            tag.setTextSize(10f);
            GradientDrawable tBg = new GradientDrawable();
            tBg.setColor(0xB3000000);
            tBg.setCornerRadius(8 * d);
            tag.setBackground(tBg);
            tag.setPadding((int) (6 * d), (int) (2 * d), (int) (6 * d), (int) (2 * d));
            FrameLayout.LayoutParams tLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.START);
            tLp.setMargins((int) (6 * d), 0, 0, (int) (6 * d));
            poster.addView(tag, tLp);
        }

        poster.addView(buildCheckCircle(sel));
        col.addView(poster, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (170 * d)));

        TextView label = new TextView(this);
        String name = (item.title != null && !item.title.isEmpty()) ? item.title : ("官方开屏 #" + item.id);
        label.setText(name);
        label.setSingleLine(true);
        label.setTextColor(sel ? accent : ThemeHelper.textPrimary(this));
        label.setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
        label.setTextSize(12f);
        label.setPadding(0, (int) (6 * d), 0, 0);
        col.addView(label);

        col.setOnClickListener(v -> toggleSelect(id));
        if (isTv) {
            col.setOnFocusChangeListener((v, hasFocus) ->
                    MotionHelper.animateTvFocus(v, hasFocus, 1.04f));
        }
        return col;
    }

    private View buildCheckCircle(boolean sel) {
        TextView chk = new TextView(this);
        chk.setText(sel ? "✓" : "");
        chk.setTextColor(ThemeHelper.contrastOnColor(accent));
        chk.setTextSize(12f);
        chk.setTypeface(null, Typeface.BOLD);
        chk.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        if (sel) {
            bg.setColor(accent);
        } else {
            bg.setColor(0x40000000);
            bg.setStroke((int) Math.max(1, d * 1.5f), 0xCCFFFFFF);
        }
        chk.setBackground(bg);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                (int) (20 * d), (int) (20 * d), Gravity.TOP | Gravity.END);
        lp.setMargins(0, (int) (7 * d), (int) (7 * d), 0);
        chk.setLayoutParams(lp);
        return chk;
    }

    private void toggleSelect(String id) {
        if (selectedIds.contains(id)) selectedIds.remove(id);
        else selectedIds.add(id);
        renderContent();
        updateSummary();
    }

    private void updateSummary() {
        tvSummary.setText(SplashLogic.formatSettingsSummary(enabled, selectedIds.size()));
    }

    private void saveAndExit() {
        Set<String> cleaned = SplashLogic.sanitizeSelectedIds(selectedIds);
        prefs.setSplashEnabled(enabled);
        prefs.setSelectedSplashIds(cleaned);
        prefs.setCustomSplashPaths(customPaths);
        SplashCacheManager.prefetchOfficialItems(this, officialItems, cleaned);
        M3Feedback.snackbar(this, enabled ? "开屏画面已保存" : "已关闭开屏画面", Toast.LENGTH_SHORT).show();
        Runnable cb = pendingOnSaved;
        pendingOnSaved = null;
        if (cb != null) cb.run();
        finish();
    }

    private boolean isTelevision() {
        int uiMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;
        return uiMode == Configuration.UI_MODE_TYPE_TELEVISION
                || getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK);
    }

    @Override
    public void finish() {
        super.finish();
        MotionHelper.finishWithSlide(this);
    }

    @Override
    protected void onDestroy() {
        pendingOnSaved = null;
        super.onDestroy();
    }
}

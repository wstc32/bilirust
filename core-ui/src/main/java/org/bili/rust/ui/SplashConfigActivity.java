package org.bili.rust.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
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

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fullscreen Splash Screen Settings ("开屏画面设置") for Go & HD.
 * Supports multi-select random rotation across curated presets (官方福利 / 会员专享)
 * and user-imported local gallery photos (本地自定义), pre-rendered to local cache
 * for instant cold-start playback with zero network stall.
 */
public final class SplashConfigActivity extends AppCompatActivity {
    private static final int REQ_PICK_IMAGE = 7102;
    private static Runnable pendingOnSaved;

    static final class SplashPreset {
        final String id;
        final String group; // "official", "vip"
        final String series;
        final String title;
        final String subtitle;
        final int colorTop;
        final int colorMid;
        final int colorBottom;

        SplashPreset(String id, String group, String series, String title, String subtitle,
                     int colorTop, int colorMid, int colorBottom) {
            this.id = id;
            this.group = group;
            this.series = series;
            this.title = title;
            this.subtitle = subtitle;
            this.colorTop = colorTop;
            this.colorMid = colorMid;
            this.colorBottom = colorBottom;
        }
    }

    static final SplashPreset[] PRESETS = {
            // 官方福利
            new SplashPreset("off_13th", "official", "周年庆典", "Bilibili 13周年", "13th Anniversary", 0xFF39C5BB, 0xFF2196F3, 0xFF0D47A1),
            new SplashPreset("off_12th", "official", "周年庆典", "Bilibili 12周年", "12th Stage", 0xFF5C6BC0, 0xFFAB47BC, 0xFFEC407A),
            new SplashPreset("off_11th", "official", "周年庆典", "Bilibili 11周年", "Forever Young", 0xFF42A5F5, 0xFF90CAF9, 0xFFF48FB1),
            new SplashPreset("off_10th", "official", "周年庆典", "十年·相伴", "10th Together", 0xFFE3F2FD, 0xFFBBDEFB, 0xFF90CAF9),
            new SplashPreset("off_bml", "official", "经典活动", "BML 2021", "Macro Link", 0xFF311B92, 0xFF6A1B9A, 0xFFAD1457),
            new SplashPreset("off_bw", "official", "经典活动", "BW 2021", "Bilibili World", 0xFFEC407A, 0xFFAB47BC, 0xFF26C6DA),
            new SplashPreset("off_xmas", "official", "节日限定", "圣诞节 2.0", "Merry Christmas", 0xFF1B5E20, 0xFF2E7D32, 0xFFC62828),
            new SplashPreset("off_mid", "official", "节日限定", "中秋节", "月圆星夜", 0xFF0D1B2A, 0xFF1B263B, 0xFFFFB703),
            new SplashPreset("off_slogan", "official", "经典 2233", "Slogan 2233", "你感兴趣的视频都在B站", 0xFFFCE4EC, 0xFFE1F5FE, 0xFFF8BBD0),
            // 会员专享
            new SplashPreset("vip_wish1", "vip", "2233 许愿系列", "万物可爱", "Starlight Fireworks", 0xFF1A237E, 0xFF5C6BC0, 0xFFF48FB1),
            new SplashPreset("vip_wish2", "vip", "2233 许愿系列", "顶峰相见", "Cloud Peak", 0xFFFFAB91, 0xFFF48FB1, 0xFFCE93D8),
            new SplashPreset("vip_wish3", "vip", "2233 许愿系列", "天天向上", "Sakura Meadow", 0xFFF8BBD0, 0xFFC5E1A5, 0xFF81C784),
            new SplashPreset("vip_cloud1", "vip", "云中序曲", "跃动星愿", "Sky Island", 0xFFFFCC80, 0xFFF48FB1, 0xFF5C6BC0),
            new SplashPreset("vip_cloud2", "vip", "云中序曲", "堡藏星愿", "Dream Castle", 0xFF4FC3F7, 0xFFB3E5FC, 0xFFF8BBD0),
            new SplashPreset("vip_sea1", "vip", "海洋研究所", "海韵欢歌", "Coral Bay", 0xFF26C6DA, 0xFF00ACC1, 0xFF006064),
            new SplashPreset("vip_sea2", "vip", "海洋研究所", "深海寻珍", "Deep Treasure", 0xFF00838F, 0xFF4DD0E1, 0xFFFFD54F),
            new SplashPreset("vip_val1", "vip", "山谷手帐", "蘑力厨房", "Forest Kitchen", 0xFF2E7D32, 0xFF66BB6A, 0xFF1B5E20),
            new SplashPreset("vip_val2", "vip", "山谷手帐", "焰舞欢歌", "Campfire Night", 0xFF263238, 0xFF4E342E, 0xFFFF7043),
    };

    static SplashPreset findPreset(String id) {
        if (id == null) return null;
        for (SplashPreset p : PRESETS) if (p.id.equals(id)) return p;
        return null;
    }

    static File cacheDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "splash_cache");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    static File customDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "splash_custom");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    static Bitmap renderPresetBitmap(SplashPreset p, int w, int h) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setShader(new LinearGradient(0, 0, w * 0.35f, h,
                new int[]{p.colorTop, p.colorMid, p.colorBottom},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, bg);

        // Soft decorative halo circles
        Paint orb = new Paint(Paint.ANTI_ALIAS_FLAG);
        orb.setColor(0x28FFFFFF);
        c.drawCircle(w * 0.8f, h * 0.22f, w * 0.42f, orb);
        orb.setColor(0x1CFFFFFF);
        c.drawCircle(w * 0.18f, h * 0.68f, w * 0.34f, orb);
        orb.setColor(0x14FFFFFF);
        c.drawCircle(w * 0.5f, h * 0.42f, w * 0.28f, orb);

        // Stylized Bili TV frame emblem in center
        float cx = w * 0.5f;
        float cy = h * 0.43f;
        float bw = w * 0.34f;
        float bh = bw * 0.72f;
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(4f, w * 0.015f));
        stroke.setColor(0xCCFFFFFF);
        c.drawRoundRect(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f, bw * 0.22f, bw * 0.22f, stroke);
        // Antennas
        c.drawLine(cx - bw * 0.18f, cy - bh / 2f, cx - bw * 0.32f, cy - bh * 0.76f, stroke);
        c.drawLine(cx + bw * 0.18f, cy - bh / 2f, cx + bw * 0.32f, cy - bh * 0.76f, stroke);
        // Eyes
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(0xDDFFFFFF);
        float ey = cy - bh * 0.04f;
        c.drawRoundRect(cx - bw * 0.26f, ey - bh * 0.12f, cx - bw * 0.10f, ey + bh * 0.12f, 8f, 8f, fill);
        c.drawRoundRect(cx + bw * 0.10f, ey - bh * 0.12f, cx + bw * 0.26f, ey + bh * 0.12f, 8f, 8f, fill);

        // Crisp title & subtitle
        boolean lightBg = isLight(p.colorMid);
        int textColor = lightBg ? 0xFF1F2329 : 0xFFFFFFFF;
        int subColor = lightBg ? 0xB31F2329 : 0xCCFFFFFF;

        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(textColor);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        tp.setTextSize(w * 0.095f);
        c.drawText(p.title, cx, h * 0.64f, tp);

        Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
        sp.setColor(subColor);
        sp.setTextAlign(Paint.Align.CENTER);
        sp.setTextSize(w * 0.045f);
        c.drawText(p.subtitle, cx, h * 0.695f, sp);

        Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
        bp.setColor(subColor);
        bp.setTextAlign(Paint.Align.CENTER);
        bp.setTextSize(w * 0.036f);
        c.drawText("BiliRust · " + p.series, cx, h * 0.90f, bp);
        return bmp;
    }

    private static boolean isLight(int c) {
        double luma = 0.299 * ((c >> 16) & 0xFF) + 0.587 * ((c >> 8) & 0xFF) + 0.114 * (c & 0xFF);
        return luma >= 185.0;
    }

    private UiPrefs prefs;
    private float d;
    private int accent;
    private int activeTab = 0; // 0=official, 1=vip, 2=custom
    private boolean enabled;
    private Set<String> selectedIds = new LinkedHashSet<>();
    private List<String> customPaths = new ArrayList<>();
    private LinearLayout contentHost;
    private TextView[] tabViews = new TextView[3];
    private View[] tabBars = new View[3];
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
        d = getResources().getDisplayMetrics().density;
        ThemeHelper.Palette cur = ThemeHelper.currentPalette(this);
        accent = cur.accentColor;
        boolean darkUi = cur.isDark;
        enabled = prefs.isSplashEnabled();
        selectedIds.addAll(prefs.getSelectedSplashIds());
        customPaths.addAll(prefs.getCustomSplashPaths());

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

        TextView btnAdd = new TextView(this);
        btnAdd.setText("+ 相册");
        btnAdd.setTextColor(accent);
        btnAdd.setTextSize(13.5f);
        btnAdd.setTypeface(null, Typeface.BOLD);
        btnAdd.setPadding((int) (12 * d), (int) (7 * d), (int) (12 * d), (int) (7 * d));
        btnAdd.setOnClickListener(v -> pickGalleryImage());
        topBar.addView(btnAdd);
        root.addView(topBar);

        // Toggle row
        LinearLayout toggleRow = new LinearLayout(this);
        toggleRow.setOrientation(LinearLayout.HORIZONTAL);
        toggleRow.setGravity(Gravity.CENTER_VERTICAL);
        toggleRow.setBackgroundColor(bgCard);
        toggleRow.setPadding((int) (18 * d), (int) (10 * d), (int) (16 * d), (int) (12 * d));

        LinearLayout toggleText = new LinearLayout(this);
        toggleText.setOrientation(LinearLayout.VERTICAL);
        TextView tt = new TextView(this);
        tt.setText("自选模式");
        tt.setTextColor(ThemeHelper.textPrimary(this));
        tt.setTextSize(15f);
        tt.setTypeface(null, Typeface.BOLD);
        TextView ts = new TextView(this);
        ts.setText("可选择多张开屏画面进行随机展示（默认关闭以保持秒开）");
        ts.setTextColor(ThemeHelper.textSecondary(this));
        ts.setTextSize(12f);
        toggleText.addView(tt);
        toggleText.addView(ts);
        toggleRow.addView(toggleText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        sw.setChecked(enabled);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
            enabled = isChecked;
            updateSummary();
        });
        toggleRow.addView(sw);
        root.addView(toggleRow);

        // Tabs
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setBackgroundColor(bgCard);
        tabRow.setPadding((int) (16 * d), 0, (int) (16 * d), 0);
        String[] names = {"官方福利", "会员专享", "本地自定义"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout wrap = new LinearLayout(this);
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setGravity(Gravity.CENTER_HORIZONTAL);
            wrap.setPadding((int) (12 * d), (int) (8 * d), (int) (12 * d), 0);
            TextView tv = new TextView(this);
            tv.setText(names[i]);
            tv.setTextSize(14.5f);
            wrap.addView(tv);
            View bar = new View(this);
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams((int) (32 * d), (int) (3 * d));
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
        GradientDrawable sBg = new GradientDrawable();
        sBg.setColor(accent);
        sBg.setCornerRadius(22 * d);
        btnSave.setBackground(sBg);
        btnSave.setPadding((int) (30 * d), (int) (10 * d), (int) (30 * d), (int) (10 * d));
        btnSave.setOnClickListener(v -> saveAndExit());
        bottomBar.addView(btnSave);
        root.addView(bottomBar);

        setContentView(root);
        renderTabs();
        renderContent();
        updateSummary();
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
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                byte[] buf = readAll(is, 10 * 1024 * 1024);
                if (buf == null) return;
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(buf, 0, buf.length, bounds);
                int sample = 1;
                while (bounds.outWidth / sample > 1200 || bounds.outHeight / sample > 2400) sample *= 2;
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                Bitmap bmp = BitmapFactory.decodeByteArray(buf, 0, buf.length, opts);
                if (bmp == null) return;
                File out = new File(customDir(this), "custom_" + System.currentTimeMillis() + ".jpg");
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 88, fos);
                }
                bmp.recycle();
                String abs = out.getAbsolutePath();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    customPaths.add(0, abs);
                    selectedIds.add("file:" + abs);
                    enabled = true;
                    activeTab = 2;
                    renderTabs();
                    renderContent();
                    updateSummary();
                    M3Feedback.snackbar(this, "已导入自定义开屏图", Toast.LENGTH_SHORT).show();
                });
            } catch (Throwable ignored) {
            }
        }, "SplashImport").start();
    }

    private static byte[] readAll(InputStream is, int maxBytes) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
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
        for (int i = 0; i < 3; i++) {
            boolean sel = i == activeTab;
            tabViews[i].setTextColor(sel ? accent : ThemeHelper.textSecondary(this));
            tabViews[i].setTypeface(null, Typeface.BOLD);
            tabBars[i].setBackgroundColor(sel ? accent : 0x00000000);
        }
    }

    private void renderContent() {
        contentHost.removeAllViews();
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int cols = (screenW / d) >= 600f ? 4 : 3;

        if (activeTab == 2) {
            renderCustomTab(cols);
            return;
        }
        String group = activeTab == 0 ? "official" : "vip";
        String lastSeries = "";
        LinearLayout row = null;
        int inRow = 0;
        for (SplashPreset p : PRESETS) {
            if (!group.equals(p.group)) continue;
            if (!p.series.equals(lastSeries)) {
                fillRowPlaceholders(row, inRow, cols);
                lastSeries = p.series;
                TextView header = new TextView(this);
                header.setText(p.series);
                header.setTextColor(ThemeHelper.textPrimary(this));
                header.setTextSize(15f);
                header.setTypeface(null, Typeface.BOLD);
                header.setPadding((int) (4 * d), (int) (10 * d), 0, (int) (8 * d));
                contentHost.addView(header);
                row = null;
                inRow = 0;
            }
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
            row.addView(buildPresetCard(p), cLp);
            inRow++;
        }
        fillRowPlaceholders(row, inRow, cols);
    }

    private void renderCustomTab(int cols) {
        TextView hint = new TextView(this);
        hint.setText("点击下方卡片从相册添加本地图片，可与官方开屏图混选随机展示。");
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
        String id = "file:" + path;
        boolean sel = selectedIds.contains(id);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        FrameLayout poster = new FrameLayout(this);
        GradientDrawable clipBg = new GradientDrawable();
        clipBg.setCornerRadius(10 * d);
        clipBg.setColor(0xFF1F222A);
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
        label.setTextColor(ThemeHelper.textPrimary(this));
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

    private View buildPresetCard(SplashPreset p) {
        boolean sel = selectedIds.contains(p.id);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        FrameLayout poster = new FrameLayout(this);
        GradientDrawable grad = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{p.colorTop, p.colorMid, p.colorBottom});
        grad.setCornerRadius(10 * d);
        if (sel) grad.setStroke((int) (2 * d), accent);
        poster.setBackground(grad);
        poster.setClipToOutline(true);

        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.setPadding((int) (6 * d), (int) (12 * d), (int) (6 * d), (int) (10 * d));

        boolean light = isLight(p.colorMid);
        TextView tvEmblem = new TextView(this);
        tvEmblem.setText("2233");
        tvEmblem.setTextSize(20f);
        tvEmblem.setTypeface(null, Typeface.BOLD);
        tvEmblem.setTextColor(light ? 0xCC1F2329 : 0xDDFFFFFF);
        center.addView(tvEmblem);

        TextView tvSub = new TextView(this);
        tvSub.setText(p.subtitle);
        tvSub.setTextSize(9.5f);
        tvSub.setGravity(Gravity.CENTER);
        tvSub.setTextColor(light ? 0x991F2329 : 0xBBFFFFFF);
        tvSub.setPadding(0, (int) (6 * d), 0, 0);
        center.addView(tvSub);

        poster.addView(center, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        poster.addView(buildCheckCircle(sel));
        col.addView(poster, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (170 * d)));

        TextView label = new TextView(this);
        label.setText(p.title);
        label.setTextColor(sel ? accent : ThemeHelper.textPrimary(this));
        label.setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
        label.setTextSize(12f);
        label.setPadding(0, (int) (6 * d), 0, 0);
        col.addView(label);

        col.setOnClickListener(v -> toggleSelect(p.id));
        return col;
    }

    private View buildCheckCircle(boolean sel) {
        TextView chk = new TextView(this);
        chk.setText(sel ? "✓" : "");
        chk.setTextColor(ThemeHelper.contrastOnColor(ThemeHelper.accentColor(this)));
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
        if (!enabled) {
            tvSummary.setText("已关闭自选开屏（冷启动零等待）");
        } else if (selectedIds.isEmpty()) {
            tvSummary.setText("请选择至少 1 张开屏画面");
        } else {
            tvSummary.setText("随机展示已配置开屏（共 " + selectedIds.size() + " 张）");
        }
    }

    private void saveAndExit() {
        prefs.setSplashEnabled(enabled);
        prefs.setSelectedSplashIds(selectedIds);
        prefs.setCustomSplashPaths(customPaths);
        final Set<String> toRender = new LinkedHashSet<>(selectedIds);
        final Context appCtx = getApplicationContext();
        if (!toRender.isEmpty()) {
            new Thread(() -> {
                File dir = cacheDir(appCtx);
                for (String id : toRender) {
                    if (id.startsWith("file:")) continue;
                    File out = new File(dir, id + ".jpg");
                    if (out.isFile() && out.length() > 1000) continue;
                    SplashPreset p = findPreset(id);
                    if (p == null) continue;
                    try {
                        Bitmap b = renderPresetBitmap(p, 720, 1280);
                        try (FileOutputStream fos = new FileOutputStream(out)) {
                            b.compress(Bitmap.CompressFormat.JPEG, 86, fos);
                        }
                        b.recycle();
                    } catch (Throwable ignored) {}
                }
            }, "SplashCacheGen").start();
        }
        M3Feedback.snackbar(this, enabled ? "开屏画面已保存" : "已关闭开屏画面", Toast.LENGTH_SHORT).show();
        Runnable cb = pendingOnSaved;
        pendingOnSaved = null;
        if (cb != null) cb.run();
        finish();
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

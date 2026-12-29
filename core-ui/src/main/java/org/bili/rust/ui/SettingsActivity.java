package org.bili.rust.ui;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.io.File;
import java.util.Locale;

/**
 * Fullscreen standalone Settings Page.
 * - TV (isTv=true): keeps the D-Pad List-Detail layout intact.
 * - Go & HD (!isTv): Official Bilibili-inspired grouped white cards on #F1F2F3 canvas
 *   with hairline dividers, right-aligned muted values + chevrons, dedicated sub-pages
 *   (Phone single-pane with back stack / Tablet >=600dp Master-Detail), real storage
 *   cache calculator & cleaner, Theme Center, Splash Config, Sleep Timer, and Dark Mode.
 */
public final class SettingsActivity extends AppCompatActivity {
    public static final String EXTRA_IS_TV = "is_tv";
    private static Runnable pendingOnChanged;

    private enum SubPage {
        ROOT, PRIVACY, DARK_MODE, HOME_FEED, PLAYBACK, SLEEP_TIMER, STORAGE, OTHER
    }

    private boolean isTv;
    private boolean wide;
    private float d;
    private UiPrefs prefs;
    private BiliRepository repo;
    private boolean dirtyChanged = false;

    // Non-TV official-style UI fields
    private SubPage activeSubPage = SubPage.ROOT;
    private TextView tvTopTitle;
    private LinearLayout rootListHost;
    private LinearLayout detailHost;
    private ScrollView detailScroll;
    private int accent;
    private int bgCanvas;
    private int bgCard;
    private int dividerColor;
    private int textPrimary;
    private int textSecondary;
    private int textMuted;

    public static void launch(Context ctx, Runnable onChanged, boolean isTv) {
        pendingOnChanged = onChanged;
        Intent i = new Intent(ctx, SettingsActivity.class);
        i.putExtra(EXTRA_IS_TV, isTv);
        MotionHelper.startWithSlide(ctx, i);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        isTv = getIntent().getBooleanExtra(EXTRA_IS_TV, false);
        if (!isTv) {
            ThemeHelper.applySavedTheme(this);
        }
        super.onCreate(savedInstanceState);
        MotionHelper.applyActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        d = getResources().getDisplayMetrics().density;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        wide = (screenW / d) >= 600f;
        prefs = UiPrefs.get(this);
        repo = BiliRepository.get(this);

        if (isTv) {
            buildTvSettingsUi(screenW);
        } else {
            buildOfficialSettingsUi();
        }
    }

    private void markChanged() {
        dirtyChanged = true;
        if (pendingOnChanged != null) pendingOnChanged.run();
    }

    // =========================================================================
    // Go & HD Official Bilibili-style Grouped Settings
    // =========================================================================

    private void buildOfficialSettingsUi() {
        ThemeHelper.Palette pal = ThemeHelper.currentPalette(this);
        boolean dark = pal.isDark;
        accent = pal.accentColor;
        bgCanvas = dark ? 0xFF0F1014 : 0xFFF1F2F3;
        bgCard = dark ? 0xFF1C1D22 : 0xFFFFFFFF;
        dividerColor = dark ? 0xFF282A30 : 0xFFEFEFF2;
        textPrimary = dark ? 0xFFF4F4F5 : 0xFF18191C;
        textSecondary = dark ? 0xFFA1A1AA : 0xFF61666D;
        textMuted = dark ? 0xFF71717A : 0xFF9499A0;
        ThemeHelper.applySystemBars(this, bgCard);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bgCanvas);
        DisplaySafeAreaHelper.applySafePadding(root);

        // Top Bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(bgCard);
        topBar.setPadding(dp(6), dp(8), dp(16), dp(8));

        ImageView btnBack = new ImageView(this);
        btnBack.setImageResource(R.drawable.ic_bili_back);
        btnBack.setColorFilter(textPrimary);
        btnBack.setPadding(dp(10), dp(10), dp(10), dp(10));
        btnBack.setOnClickListener(v -> handleBackNavigation());
        topBar.addView(btnBack, new LinearLayout.LayoutParams(dp(44), dp(44)));

        tvTopTitle = new TextView(this);
        tvTopTitle.setText("设置");
        tvTopTitle.setTextColor(textPrimary);
        tvTopTitle.setTextSize(18f);
        tvTopTitle.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.setMarginStart(dp(4));
        topBar.addView(tvTopTitle, tLp);

        TextView badge = new TextView(this);
        badge.setText(wide ? "HD 版" : "Go 版");
        badge.setTextColor(accent);
        badge.setTextSize(11.5f);
        badge.setTypeface(null, Typeface.BOLD);
        GradientDrawable bBg = new GradientDrawable();
        bBg.setColor((accent & 0x00FFFFFF) | 0x1F000000);
        bBg.setCornerRadius(dp(12));
        badge.setBackground(bBg);
        badge.setPadding(dp(10), dp(4), dp(10), dp(4));
        topBar.addView(badge);
        root.addView(topBar);

        View topDiv = new View(this);
        topDiv.setBackgroundColor(dividerColor);
        root.addView(topDiv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.6f))));

        rootListHost = new LinearLayout(this);
        rootListHost.setOrientation(LinearLayout.VERTICAL);
        ScrollView rootScroll = new ScrollView(this);
        rootScroll.setVerticalScrollBarEnabled(false);
        rootScroll.addView(rootListHost);

        detailHost = new LinearLayout(this);
        detailHost.setOrientation(LinearLayout.VERTICAL);
        detailHost.setPadding(0, 0, 0, dp(28));
        detailScroll = new ScrollView(this);
        detailScroll.setVerticalScrollBarEnabled(false);
        detailScroll.addView(detailHost);

        if (wide) {
            LinearLayout split = new LinearLayout(this);
            split.setOrientation(LinearLayout.HORIZONTAL);
            int leftW = Math.min(dp(296), (int) (getResources().getDisplayMetrics().widthPixels * 0.36f));
            split.addView(rootScroll, new LinearLayout.LayoutParams(leftW, ViewGroup.LayoutParams.MATCH_PARENT));

            View vDiv = new View(this);
            vDiv.setBackgroundColor(dividerColor);
            split.addView(vDiv, new LinearLayout.LayoutParams(Math.max(1, dp(0.8f)), ViewGroup.LayoutParams.MATCH_PARENT));

            split.addView(detailScroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            root.addView(split, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            activeSubPage = SubPage.PLAYBACK;
        } else {
            root.addView(detailScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            activeSubPage = SubPage.ROOT;
        }

        setContentView(root);
        renderCurrent();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!isTv && detailHost != null) {
            ThemeHelper.Palette p = ThemeHelper.currentPalette(this);
            if (p.accentColor != accent || p.isDark != (bgCanvas == 0xFF0F1014)) {
                recreate();
                return;
            }
            renderCurrent();
        }
    }

    private void handleBackNavigation() {
        if (!isTv && !wide && activeSubPage != SubPage.ROOT) {
            activeSubPage = SubPage.ROOT;
            renderCurrent();
            return;
        }
        finish();
    }

    @Override
    public void onBackPressed() {
        if (!isTv && !wide && activeSubPage != SubPage.ROOT) {
            activeSubPage = SubPage.ROOT;
            renderCurrent();
            return;
        }
        super.onBackPressed();
    }

    private void openSubPage(SubPage page) {
        activeSubPage = page;
        renderCurrent();
        if (detailScroll != null) detailScroll.scrollTo(0, 0);
    }

    private void renderCurrent() {
        if (wide) {
            tvTopTitle.setText("设置");
            renderRootList(rootListHost);
            renderSubPage(detailHost, activeSubPage == SubPage.ROOT ? SubPage.PLAYBACK : activeSubPage);
        } else {
            if (activeSubPage == SubPage.ROOT) {
                tvTopTitle.setText("设置");
                renderRootList(detailHost);
            } else {
                tvTopTitle.setText(subPageTitle(activeSubPage));
                renderSubPage(detailHost, activeSubPage);
            }
        }
    }

    private String subPageTitle(SubPage page) {
        switch (page) {
            case PRIVACY: return "安全与隐私";
            case DARK_MODE: return "深色设置";
            case HOME_FEED: return "首页推荐设置";
            case PLAYBACK: return "播放设置";
            case SLEEP_TIMER: return "定时关闭";
            case STORAGE: return "清理存储空间";
            case OTHER: return "其他设置";
            default: return "设置";
        }
    }

    private void renderRootList(LinearLayout host) {
        host.removeAllViews();
        BiliModels.AccountSession sess = repo.getSavedSession();
        boolean loggedIn = sess != null && sess.mid > 0;

        // Group 1: Account & Privacy
        LinearLayout g1 = createGroup(host, false);
        String accVal = loggedIn ? ((sess.uname != null ? sess.uname : "已登录") + " · UID " + sess.mid) : "未登录";
        addArrowRow(g1, "账号资料", null, accVal, false, v -> {
            if (loggedIn) {
                UpSpaceDialog.show(this, sess.mid, sess.uname, sess.face, card -> {});
            } else {
                AuthHubDialog.showPhoneTabletAuth(this, s -> {
                    markChanged();
                    renderCurrent();
                });
            }
        });
        addDivider(g1);
        addArrowRow(g1, "安全与隐私", null, repo.isIncognito() ? "无痕中" : "",
                wide && activeSubPage == SubPage.PRIVACY, v -> openSubPage(SubPage.PRIVACY));

        // Group 2: Appearance, Theme, Splash & Home Feed
        LinearLayout g2 = createGroup(host, true);
        addArrowRow(g2, "主题装扮", null, ThemeHelper.paletteName(this), false, v ->
                ThemeCenterActivity.launch(this, () -> {
                    markChanged();
                    recreate();
                }));
        addDivider(g2);
        String splashVal = SplashLogic.formatSettingsSummary(
                prefs.isSplashEnabled(),
                SplashLogic.sanitizeSelectedIds(prefs.getSelectedSplashIds()).size());
        addArrowRow(g2, "开屏画面设置", null, splashVal, false, v ->
                SplashConfigActivity.launch(this, this::renderCurrent));
        addDivider(g2);
        addArrowRow(g2, "深色设置", null, darkModeShortLabel(prefs.getThemeMode()),
                wide && activeSubPage == SubPage.DARK_MODE, v -> openSubPage(SubPage.DARK_MODE));
        addDivider(g2);
        addArrowRow(g2, "首页推荐设置", null,
                prefs.isAutoplayEnabled() ? "自动播放开" : "关闭自动播放",
                wide && activeSubPage == SubPage.HOME_FEED, v -> openSubPage(SubPage.HOME_FEED));

        // Group 3: Playback
        LinearLayout g3 = createGroup(host, true);
        addArrowRow(g3, "播放设置", null, qnShortLabel(prefs.getDefaultWifiQn()),
                wide && activeSubPage == SubPage.PLAYBACK, v -> openSubPage(SubPage.PLAYBACK));

        // Group 4: Utility (Sleep Timer, Storage, Other)
        LinearLayout g4 = createGroup(host, true);
        int sleepMins = prefs.getSleepTimerMinutes();
        addArrowRow(g4, "定时关闭", null, sleepMins > 0 ? (sleepMins + "分钟") : "不开启",
                wide && activeSubPage == SubPage.SLEEP_TIMER, v -> openSubPage(SubPage.SLEEP_TIMER));
        addDivider(g4);
        long totalCache = dirSizeBytes(getCacheDir())
                + dirSizeBytes(new File(getFilesDir(), "splash_cache"));
        addArrowRow(g4, "清理存储空间", null, formatBytes(Math.max(0L, totalCache)),
                wide && activeSubPage == SubPage.STORAGE, v -> openSubPage(SubPage.STORAGE));
        addDivider(g4);
        addArrowRow(g4, "其他设置", null, "",
                wide && activeSubPage == SubPage.OTHER, v -> openSubPage(SubPage.OTHER));

        // Group 5: Centered Account Switch / Logout
        LinearLayout g5 = createGroup(host, true);
        addCenteredActionRow(g5, loggedIn ? "账号切换" : "登录账号", textPrimary, v ->
                AuthHubDialog.showPhoneTabletAuth(this, s -> {
                    markChanged();
                    renderCurrent();
                }));
        if (loggedIn) {
            LinearLayout g6 = createGroup(host, true);
            addCenteredActionRow(g6, "退出登录", 0xFFE53935, v ->
                    new MaterialAlertDialogBuilder(this)
                            .setTitle("退出登录")
                            .setMessage("确定要退出当前账号吗？")
                            .setNegativeButton("取消", null)
                            .setPositiveButton("确定退出", (di, w) -> {
                                repo.clearSession();
                                markChanged();
                                renderCurrent();
                                M3Feedback.snackbar(this, "已退出登录", Toast.LENGTH_SHORT).show();
                            }).show());
        }
        View bottomGap = new View(this);
        host.addView(bottomGap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(24)));
    }

    private void renderSubPage(LinearLayout host, SubPage page) {
        host.removeAllViews();
        switch (page) {
            case PRIVACY:
                renderPrivacyPage(host);
                break;
            case DARK_MODE:
                renderDarkModePage(host);
                break;
            case HOME_FEED:
                renderHomeFeedPage(host);
                break;
            case PLAYBACK:
                renderPlaybackPage(host);
                break;
            case SLEEP_TIMER:
                renderSleepTimerPage(host);
                break;
            case STORAGE:
                renderStoragePage(host);
                break;
            case OTHER:
                renderOtherPage(host);
                break;
            default:
                renderRootList(host);
                break;
        }
    }

    private void renderPrivacyPage(LinearLayout host) {
        LinearLayout g = createGroup(host, false);
        addSwitchRow(g, "无痕浏览", "不记录观看历史，不影响首页个性推荐",
                repo.isIncognito(), v -> { repo.setIncognito(v); markChanged(); });
        addDivider(g);
        addSwitchRow(g, "长辈 / 防误触关怀模式", "关闭双指缩放与易误触滑动，增大防抖阈值",
                prefs.isCareModeEnabled(), prefs::setCareModeEnabled);

        LinearLayout g2 = createGroup(host, true);
        int blockedCnt = prefs.getBlockedMids().size();
        addArrowRow(g2, "黑名单管理（已屏蔽 UP 主）", "长按视频卡片或在 UP 空间可屏蔽",
                blockedCnt > 0 ? ("共 " + blockedCnt + " 人 · 点此清空") : "空", false, v -> {
                    if (prefs.getBlockedMids().isEmpty()) {
                        M3Feedback.snackbar(this, "当前没有已屏蔽的 UP 主", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    new MaterialAlertDialogBuilder(this)
                            .setTitle("清空屏蔽名单")
                            .setMessage("确定清空全部 " + blockedCnt + " 位已屏蔽的 UP 主吗？")
                            .setNegativeButton("取消", null)
                            .setPositiveButton("清空", (di, w) -> {
                                prefs.clearBlockedMids();
                                markChanged();
                                renderSubPage(host, SubPage.PRIVACY);
                                M3Feedback.snackbar(this, "已清空本地屏蔽 UP 主名单", Toast.LENGTH_SHORT).show();
                            }).show();
                });
    }

    private void renderDarkModePage(LinearLayout host) {
        int curMode = prefs.getThemeMode();
        LinearLayout g = createGroup(host, false);
        addRadioRow(g, "浅色模式", "清爽日间界面", curMode == ThemeHelper.MODE_DAYLIGHT, v -> {
            prefs.setThemeMode(ThemeHelper.MODE_DAYLIGHT);
            ThemeHelper.applyMode(ThemeHelper.MODE_DAYLIGHT);
            markChanged();
            recreate();
        });
        addDivider(g);
        addRadioRow(g, "深色模式", "护眼暗黑界面", curMode == ThemeHelper.MODE_NIGHT, v -> {
            prefs.setThemeMode(ThemeHelper.MODE_NIGHT);
            ThemeHelper.applyMode(ThemeHelper.MODE_NIGHT);
            markChanged();
            recreate();
        });
        addDivider(g);
        addRadioRow(g, "跟随系统设置", "随手机/平板系统外观自动切换", curMode == ThemeHelper.MODE_SYSTEM, v -> {
            prefs.setThemeMode(ThemeHelper.MODE_SYSTEM);
            ThemeHelper.applyMode(ThemeHelper.MODE_SYSTEM);
            markChanged();
            recreate();
        });
    }

    private void renderHomeFeedPage(LinearLayout host) {
        LinearLayout g = createGroup(host, false);
        addArrowRow(g, "发现页显示分区", "自定义顶部显示分区，推荐固定第一位",
                BiliRegions.getEnabledSummary(this), false, v ->
                        BiliRegions.showPickerDialog(this, () -> {
                            markChanged();
                            renderSubPage(host, SubPage.HOME_FEED);
                        }));
        addDivider(g);
        addSwitchRow(g, "首页自动播放", "在信息流中自动静音预览播放视频",
                prefs.isAutoplayEnabled(), v -> { prefs.setAutoplayEnabled(v); markChanged(); });
        addDivider(g);
        addSwitchRow(g, "显示付费/充电专属内容", "默认过滤，开启后才在信息流展示",
                prefs.isShowPaidContent(), v -> { prefs.setShowPaidContent(v); markChanged(); });
        addDivider(g);
        addSwitchRow(g, "屏蔽带货卡片与推广内容", "自动过滤商业推广卡片",
                prefs.isFilterCommerceEnabled(), prefs::setFilterCommerceEnabled);

        LinearLayout g2 = createGroup(host, true);
        addArrowRow(g2, "重置「长按改列数」提示", "回到首页后再次显示列数自定义引导",
                "重置", false, v -> {
                    prefs.setHasSeenColumnTip(false);
                    M3Feedback.snackbar(this, "已重置列数提示", Toast.LENGTH_SHORT).show();
                });
    }

    private void renderPlaybackPage(LinearLayout host) {
        addSectionHeader(host, "清晰度与画质增强");
        LinearLayout g1 = createGroup(host, false);
        addArrowRow(g1, "默认 Wi-Fi 画质", null, qnShortLabel(prefs.getDefaultWifiQn()), false, v -> {
            int[] qns = {127, 126, 125, 120, 116, 112, 80, 64, 32};
            String[] labels = new String[qns.length];
            int checked = 6;
            for (int i = 0; i < qns.length; i++) {
                labels[i] = qnShortLabel(qns[i]);
                if (qns[i] == prefs.getDefaultWifiQn()) checked = i;
            }
            new MaterialAlertDialogBuilder(this)
                    .setTitle("默认 Wi-Fi 画质")
                    .setSingleChoiceItems(labels, checked, (di, which) -> {
                        prefs.setDefaultWifiQn(qns[which]);
                        di.dismiss();
                        renderSubPage(host, SubPage.PLAYBACK);
                    }).show();
        });
        addDivider(g1);
        addArrowRow(g1, "默认直播画质", null, liveQnLabel(prefs.getLiveQn()), false, v -> {
            int[] qns = {10000, 400, 250, 150};
            String[] labels = {"原画 (最高码率)", "蓝光 (高码率)", "超清", "高清"};
            int checked = 0;
            for (int i = 0; i < qns.length; i++) if (qns[i] == prefs.getLiveQn()) checked = i;
            new MaterialAlertDialogBuilder(this)
                    .setTitle("默认直播画质")
                    .setSingleChoiceItems(labels, checked, (di, which) -> {
                        prefs.setLiveQn(qns[which]);
                        di.dismiss();
                        renderSubPage(host, SubPage.PLAYBACK);
                    }).show();
        });
        addDivider(g1);
        addSwitchRow(g1, "优先激活 HDR / 杜比视界", "支持设备自动启用广色域与高动态范围渲染",
                prefs.isHdrActivationEnabled(), prefs::setHdrActivationEnabled);
        addDivider(g1);
        addArrowRow(g1, "画质增强滤镜", "自动按 GPU 实测升档（CAS / FSR1 / NIS / SGSR1）",
                filterLabel(prefs.getQualityFilterMode()), false, v -> {
                    int[] modes = {-1, 0, 1, 2, 3, 4};
                    String[] labels = {"自动（实测校准）", "关", "CAS 锐化", "FSR1 超分", "NIS 锐利", "SGSR1 超分"};
                    int cur = prefs.getQualityFilterMode();
                    int checked = 0;
                    for (int i = 0; i < modes.length; i++) if (modes[i] == cur) checked = i;
                    new MaterialAlertDialogBuilder(this)
                            .setTitle("画质增强滤镜")
                            .setSingleChoiceItems(labels, checked, (di, which) -> {
                                prefs.setQualityFilterMode(modes[which]);
                                di.dismiss();
                                renderSubPage(host, SubPage.PLAYBACK);
                            }).show();
                });

        addSectionHeader(host, "漫游与真 4K 解析");
        LinearLayout gRoam = createGroup(host, false);
        addSwitchRow(gRoam, "BiliRoaming 高画质与番剧解析", "Web 端限流或区域受限时自动切换漫游/TV 通道",
                prefs.isRoamingEnabled(), v -> {
                    prefs.setRoamingEnabled(v);
                    repo.setRoamingConfig(prefs.buildRoamingConfigJson());
                });
        addDivider(gRoam);
        addSwitchRow(gRoam, "优先 TV/App 端真 4K 流", "对比并选用更高分辨率的真实 DASH 视频轨",
                prefs.isPreferTvPlayUrlEnabled(), v -> {
                    prefs.setPreferTvPlayUrlEnabled(v);
                    repo.setRoamingConfig(prefs.buildRoamingConfigJson());
                });
        addDivider(gRoam);
        String roamCn = prefs.getRoamingCnServer();
        String roamHk = prefs.getRoamingHkServer();
        String roamTw = prefs.getRoamingTwServer();
        String roamTh = prefs.getRoamingThServer();
        addArrowRow(gRoam, "自定义漫游解析服务器",
                RoamingConfigLogic.formatRowSubtitle(roamCn, roamHk, roamTw, roamTh),
                RoamingConfigLogic.formatRowValue(roamCn, roamHk, roamTw, roamTh),
                false, v -> showRoamingServerDialog(host));

        addSectionHeader(host, "小窗播放 / 后台听视频");
        LinearLayout g2 = createGroup(host, false);
        addSwitchRow(g2, "切出应用自动小窗播放", "返回桌面时自动进入画中画小窗继续播放",
                prefs.isAutoPiPOnLeaveEnabled(), prefs::setAutoPiPOnLeaveEnabled);
        addDivider(g2);
        addSwitchRow(g2, "后台听视频", "锁屏或切到后台时仅解码音频流以省电省流",
                prefs.isBackgroundAudioEnabled(), prefs::setBackgroundAudioEnabled);

        addSectionHeader(host, "弹幕与防挡设置");
        LinearLayout g3 = createGroup(host, false);
        addSwitchRow(g3, "默认开启弹幕", "进入播放器时自动展示弹幕",
                repo.isDanmakuEnabled(), repo::setDanmakuEnabled);
        addDivider(g3);
        addSwitchRow(g3, "防挡人像弹幕", "自动避开画面人物主体区域",
                prefs.isDmMaskEnabled(), prefs::setDmMaskEnabled);
        addDivider(g3);
        addSwitchRow(g3, "高能弹幕波形进度条", "进度条上方实时绘制高能密度曲线",
                prefs.isHeatmapEnabled(), prefs::setHeatmapEnabled);
        addDivider(g3);
        addArrowRow(g3, "弹幕不透明度", null, Math.round(prefs.getDanmakuAlpha() * 100) + "%", false, v -> {
            float[] vals = {0.45f, 0.62f, 0.8f, 1.0f};
            prefs.setDanmakuAlpha(nextFloat(vals, prefs.getDanmakuAlpha()));
            renderSubPage(host, SubPage.PLAYBACK);
        });
        addDivider(g3);
        addArrowRow(g3, "弹幕字号比例", null, Math.round(prefs.getDanmakuScale() * 100) + "%", false, v -> {
            float[] vals = {0.8f, 1.0f, 1.2f, 1.4f};
            prefs.setDanmakuScale(nextFloat(vals, prefs.getDanmakuScale()));
            renderSubPage(host, SubPage.PLAYBACK);
        });
        addDivider(g3);
        addArrowRow(g3, "弹幕速度", null, prefs.getDanmakuSpeed() + "x", false, v -> {
            float[] vals = {0.75f, 1.0f, 1.25f, 1.5f};
            prefs.setDanmakuSpeed(nextFloat(vals, prefs.getDanmakuSpeed()));
            renderSubPage(host, SubPage.PLAYBACK);
        });
        addDivider(g3);
        addArrowRow(g3, "弹幕显示区域", null, Math.round(prefs.getDanmakuSafeZone() * 100) + "%", false, v -> {
            float[] vals = {0.35f, 0.5f, 0.75f, 0.92f};
            prefs.setDanmakuSafeZone(nextFloat(vals, prefs.getDanmakuSafeZone()));
            renderSubPage(host, SubPage.PLAYBACK);
        });

        addSectionHeader(host, "手势与倍速");
        LinearLayout g4 = createGroup(host, false);
        addArrowRow(g4, "左侧长按倍速", "播放器左半屏长按", prefs.getLeftLongPressSpeed() + "x", false, v -> {
            float[] vals = {0.25f, 0.5f, 0.75f, 1.0f};
            prefs.setLeftLongPressSpeed(nextFloat(vals, prefs.getLeftLongPressSpeed()));
            renderSubPage(host, SubPage.PLAYBACK);
        });
        addDivider(g4);
        addArrowRow(g4, "右侧长按倍速", "播放器右半屏长按", prefs.getRightLongPressSpeed() + "x", false, v -> {
            float[] vals = {1.5f, 2.0f, 3.0f, 4.0f};
            prefs.setRightLongPressSpeed(nextFloat(vals, prefs.getRightLongPressSpeed()));
            renderSubPage(host, SubPage.PLAYBACK);
        });
        addDivider(g4);
        addSwitchRow(g4, "双指缩放与旋转", "双指捏合缩放画面及旋转角度",
                prefs.isPinchRotateEnabled(), prefs::setPinchRotateEnabled);
        addDivider(g4);
        addSwitchRow(g4, "左右滑动快进/快退", "横向拖动精确预览跳转进度",
                prefs.isHorizontalSeekEnabled(), prefs::setHorizontalSeekEnabled);
        addDivider(g4);
        addSwitchRow(g4, "上下滑动亮度/音量", "左侧调亮度，右侧调音量",
                prefs.isBrightnessVolumeGestureEnabled(), prefs::setBrightnessVolumeGestureEnabled);

        addSectionHeader(host, "其他播放设置");
        LinearLayout g5 = createGroup(host, false);
        addSwitchRow(g5, "竖屏视频全屏竖屏播放", "竖屏内容全屏时保持竖向铺满",
                prefs.isPortraitFullscreenModeEnabled(), prefs::setPortraitFullscreenModeEnabled);
        addDivider(g5);
        addSwitchRow(g5, "重力感应旋屏", "旋转设备自动切换半屏/全屏",
                prefs.isAutoGravityRotateEnabled(), prefs::setAutoGravityRotateEnabled);
        addDivider(g5);
        addSwitchRow(g5, "自动跳过片头与推广片段", "跳过恰饭推广与片头片尾",
                repo.isSponsorBlockEnabled(), repo::setSponsorBlockEnabled);
        addDivider(g5);
        addSwitchRow(g5, "界面动效", "页面转场与弹窗柔和过渡，关闭后直切",
                prefs.isMotionEnabled(), prefs::setMotionEnabled);
    }

    private void showRoamingServerDialog(LinearLayout host) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(12), dp(20), dp(4));

        TextView notice = new TextView(this);
        notice.setText("默认公益解析服务器（社区公共源），仅在地区受限/高画质解析时请求，匿名优先，登录解析时服务器会收到 access_key，请勿填不信任服务器。");
        notice.setTextColor(textSecondary);
        notice.setTextSize(12f);
        notice.setLineSpacing(dp(2), 1.0f);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nLp.bottomMargin = dp(12);
        form.addView(notice, nLp);

        android.widget.EditText etCn = addRoamingField(form, "大陆 (CN)",
                "大陆 (CN)，逗号分隔多台，如 bili.nepnep.moe", prefs.getRoamingCnServer());
        android.widget.EditText etHk = addRoamingField(form, "香港 (HK)",
                "香港 (HK)，逗号分隔多台，如 bili.lli.cx, repost.98e.org", prefs.getRoamingHkServer());
        android.widget.EditText etTw = addRoamingField(form, "台湾 (TW)",
                "台湾 (TW)，逗号分隔多台，如 bili.nepnep.moe", prefs.getRoamingTwServer());
        android.widget.EditText etTh = addRoamingField(form, "东南亚 (TH)",
                "东南亚 (TH)，逗号分隔多台，如 bili.nepnep.moe", prefs.getRoamingThServer());

        new MaterialAlertDialogBuilder(this)
                .setTitle("自定义漫游解析服务器")
                .setView(form)
                .setNegativeButton("取消", null)
                .setNeutralButton("恢复默认", (d, w) -> {
                    prefs.resetRoamingServersToDefault();
                    repo.setRoamingConfig(prefs.buildRoamingConfigJson());
                    renderSubPage(host, SubPage.PLAYBACK);
                    M3Feedback.snackbar(this, "已恢复默认公益解析服务器", Toast.LENGTH_SHORT).show();
                })
                .setPositiveButton("保存", (d, w) -> {
                    prefs.setRoamingCnServer(etCn.getText().toString());
                    prefs.setRoamingHkServer(etHk.getText().toString());
                    prefs.setRoamingTwServer(etTw.getText().toString());
                    prefs.setRoamingThServer(etTh.getText().toString());
                    repo.setRoamingConfig(prefs.buildRoamingConfigJson());
                    renderSubPage(host, SubPage.PLAYBACK);
                    M3Feedback.snackbar(this, "漫游解析服务器已保存", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private android.widget.EditText addRoamingField(LinearLayout form, String label, String hint, String val) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(textSecondary);
        tv.setTextSize(12f);
        form.addView(tv);
        android.widget.EditText et = makeRoamingInput(hint, val);
        form.addView(et);
        return et;
    }

    private android.widget.EditText makeRoamingInput(String hint, String val) {
        android.widget.EditText et = new android.widget.EditText(this);
        et.setHint(hint);
        et.setText(val);
        et.setSingleLine(true);
        et.setTextSize(13.5f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        et.setLayoutParams(lp);
        return et;
    }

    private void renderSleepTimerPage(LinearLayout host) {
        TextView hint = new TextView(this);
        hint.setText("计时结束后，将提示并自动暂停播放");
        hint.setTextColor(textSecondary);
        hint.setTextSize(12.5f);
        hint.setPadding(dp(16), dp(12), dp(16), dp(8));
        host.addView(hint);

        int[] opts = {0, 15, 30, 60};
        String[] labels = {"不开启", "15分钟", "30分钟", "60分钟"};
        int cur = prefs.getSleepTimerMinutes();
        LinearLayout g = createGroup(host, false);
        for (int i = 0; i < opts.length; i++) {
            final int mins = opts[i];
            if (i > 0) addDivider(g);
            addRadioRow(g, labels[i], null, cur == mins, v -> {
                prefs.setSleepTimerMinutes(mins);
                renderSubPage(host, SubPage.SLEEP_TIMER);
                M3Feedback.snackbar(this, mins == 0 ? "已关闭定时提醒" : ("已设定 " + mins + " 分钟后提醒"),
                        Toast.LENGTH_SHORT).show();
            });
        }
    }

    private void renderStoragePage(LinearLayout host) {
        File imgDir = new File(getCacheDir(), "bili_img_cache");
        File splashDir = new File(getFilesDir(), "splash_cache");
        long imgBytes = dirSizeBytes(imgDir);
        long splashBytes = dirSizeBytes(splashDir);
        long otherBytes = Math.max(0L, dirSizeBytes(getCacheDir()) - imgBytes);

        final boolean[] sel = {true, false, true};
        LinearLayout g = createGroup(host, false);
        addCheckRow(g, "图片缓存", formatBytes(imgBytes), sel[0], c -> sel[0] = c);
        addDivider(g);
        addCheckRow(g, "开屏图缓存", formatBytes(splashBytes), sel[1], c -> sel[1] = c);
        addDivider(g);
        addCheckRow(g, "其他应用缓存", formatBytes(otherBytes), sel[2], c -> sel[2] = c);

        TextView btnClean = new TextView(this);
        btnClean.setText("清理选中项目");
        btnClean.setTextColor(ThemeHelper.contrastOnColor(accent));
        btnClean.setTextSize(15f);
        btnClean.setTypeface(null, Typeface.BOLD);
        btnClean.setGravity(Gravity.CENTER);
        GradientDrawable cBg = new GradientDrawable();
        cBg.setColor(accent);
        cBg.setCornerRadius(dp(24));
        btnClean.setBackground(cBg);
        btnClean.setPadding(0, dp(13), 0, dp(13));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.setMargins(dp(18), dp(22), dp(18), dp(12));
        btnClean.setOnClickListener(v -> {
            if (sel[0]) {
                deleteDirContents(imgDir);
                ImageLoader.trimMemory();
            }
            if (sel[1]) {
                deleteDirContents(splashDir);
            }
            if (sel[2]) {
                File[] children = getCacheDir().listFiles();
                if (children != null) {
                    for (File f : children) {
                        if (!f.getName().equals("bili_img_cache")) deleteRecursively(f);
                    }
                }
            }
            renderSubPage(host, SubPage.STORAGE);
            M3Feedback.snackbar(this, "缓存清理完成", Toast.LENGTH_SHORT).show();
        });
        host.addView(btnClean, bLp);
    }

    private void renderOtherPage(LinearLayout host) {
        String verLabel = "v1.0.0";
        try {
            String vn = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            if (vn != null && !vn.trim().isEmpty()) {
                verLabel = vn.startsWith("v") ? vn : "v" + vn;
            }
        } catch (Throwable ignored) {}
        LinearLayout g = createGroup(host, false);
        addSwitchRow(g, "剪贴板自动跳转", "复制 B 站视频链接或 BV 号后快捷打开",
                prefs.isClipboardAutoJumpEnabled(), prefs::setClipboardAutoJumpEnabled);
        addDivider(g);
        addArrowRow(g, "关于 BiliRust", "支持手机 / 平板 / 客厅电视端投屏联动",
                verLabel, false, v ->
                        M3Feedback.snackbar(this, "BiliRust · Rust Core + Media3", Toast.LENGTH_SHORT).show());
    }

    // --------------------------------------------------------- row builders

    private LinearLayout createGroup(LinearLayout parent, boolean topGap) {
        if (topGap) {
            View gap = new View(this);
            parent.addView(gap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10)));
        }
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackgroundColor(bgCard);
        parent.addView(group, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return group;
    }

    private void addSectionHeader(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(textSecondary);
        tv.setTextSize(12.5f);
        tv.setPadding(dp(16), dp(14), dp(16), dp(6));
        parent.addView(tv);
    }

    private void addDivider(LinearLayout group) {
        View div = new View(this);
        div.setBackgroundColor(dividerColor);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.6f)));
        lp.setMarginStart(dp(16));
        group.addView(div, lp);
    }

    private void addArrowRow(LinearLayout group, String title, String sub, String value,
                             boolean selected, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(54));
        row.setPadding(dp(16), dp(10), dp(12), dp(10));
        if (selected) row.setBackgroundColor((accent & 0x00FFFFFF) | 0x14000000);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(selected ? accent : textPrimary);
        t.setTextSize(15f);
        t.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        textCol.addView(t);
        if (sub != null && !sub.isEmpty()) {
            TextView s = new TextView(this);
            s.setText(sub);
            s.setTextColor(textMuted);
            s.setTextSize(12f);
            s.setPadding(0, dp(2), 0, 0);
            textCol.addView(s);
        }
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (value != null && !value.isEmpty()) {
            TextView v = new TextView(this);
            v.setText(value);
            v.setTextColor(textMuted);
            v.setTextSize(13f);
            v.setPadding(dp(8), 0, dp(2), 0);
            row.addView(v);
        }
        ImageView chev = new ImageView(this);
        chev.setImageResource(R.drawable.ic_line_chevron_right);
        chev.setColorFilter(textMuted);
        row.addView(chev, new LinearLayout.LayoutParams(dp(18), dp(18)));

        row.setOnClickListener(onClick);
        group.addView(row);
    }

    private void addSwitchRow(LinearLayout group, String title, String sub, boolean checked,
                              java.util.function.Consumer<Boolean> onToggle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(16), dp(10), dp(14), dp(10));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(textPrimary);
        t.setTextSize(15f);
        textCol.addView(t);
        if (sub != null && !sub.isEmpty()) {
            TextView s = new TextView(this);
            s.setText(sub);
            s.setTextColor(textMuted);
            s.setTextSize(12f);
            s.setPadding(0, dp(2), 0, 0);
            textCol.addView(s);
        }
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        SwitchCompat sw = new SwitchCompat(this);
        sw.setChecked(checked);
        int[][] states = {new int[]{android.R.attr.state_checked}, new int[]{-android.R.attr.state_checked}};
        sw.setThumbTintList(new ColorStateList(states, new int[]{0xFFFFFFFF, 0xFFFFFFFF}));
        sw.setTrackTintList(new ColorStateList(states, new int[]{accent, (textMuted & 0x00FFFFFF) | 0x55000000}));
        sw.setOnCheckedChangeListener((b, isChecked) -> onToggle.accept(isChecked));
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        row.addView(sw);
        group.addView(row);
    }

    private void addRadioRow(LinearLayout group, String title, String sub, boolean selected,
                             View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(54));
        row.setPadding(dp(16), dp(10), dp(18), dp(10));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(selected ? accent : textPrimary);
        t.setTextSize(15f);
        t.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        textCol.addView(t);
        if (sub != null && !sub.isEmpty()) {
            TextView s = new TextView(this);
            s.setText(sub);
            s.setTextColor(textMuted);
            s.setTextSize(12f);
            s.setPadding(0, dp(2), 0, 0);
            textCol.addView(s);
        }
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (selected) {
            TextView chk = new TextView(this);
            chk.setText("✓");
            chk.setTextColor(accent);
            chk.setTextSize(17f);
            chk.setTypeface(null, Typeface.BOLD);
            row.addView(chk);
        }
        row.setOnClickListener(onClick);
        group.addView(row);
    }

    private void addCheckRow(LinearLayout group, String title, String sizeText, boolean checked,
                             java.util.function.Consumer<Boolean> onToggle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(54));
        row.setPadding(dp(12), dp(8), dp(16), dp(8));

        CheckBox cb = new CheckBox(this);
        cb.setChecked(checked);
        cb.setButtonTintList(ColorStateList.valueOf(accent));
        cb.setOnCheckedChangeListener((b, c) -> onToggle.accept(c));
        row.addView(cb);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(textPrimary);
        t.setTextSize(15f);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.setMarginStart(dp(6));
        row.addView(t, tLp);

        TextView s = new TextView(this);
        s.setText(sizeText);
        s.setTextColor(textMuted);
        s.setTextSize(13.5f);
        row.addView(s);

        row.setOnClickListener(v -> cb.setChecked(!cb.isChecked()));
        group.addView(row);
    }

    private void addCenteredActionRow(LinearLayout group, String text, int color, View.OnClickListener onClick) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(15.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setMinimumHeight(dp(52));
        tv.setOnClickListener(onClick);
        group.addView(tv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    // --------------------------------------------------------- utils

    private int dp(float v) {
        return Math.round(v * d);
    }

    private static float nextFloat(float[] vals, float cur) {
        for (int i = 0; i < vals.length; i++) {
            if (Math.abs(vals[i] - cur) < 0.05f) return vals[(i + 1) % vals.length];
        }
        return vals[0];
    }

    private static String darkModeShortLabel(int mode) {
        if (mode == ThemeHelper.MODE_NIGHT) return "深色模式";
        if (mode == ThemeHelper.MODE_SYSTEM) return "跟随系统";
        return "浅色模式";
    }

    private static String qnShortLabel(int qn) {
        if (qn >= 127) return "8K 超高清";
        if (qn >= 126) return "杜比视界";
        if (qn >= 125) return "HDR 真彩";
        if (qn >= 120) return "4K 超清";
        if (qn >= 116) return "1080P 60帧";
        if (qn >= 112) return "1080P 高码率";
        if (qn >= 80) return "1080P 高清";
        if (qn >= 64) return "720P 高清";
        return "流畅 480P";
    }

    private static String liveQnLabel(int qn) {
        if (qn >= 10000) return "原画";
        if (qn >= 400) return "蓝光";
        if (qn >= 250) return "超清";
        return "高清";
    }

    private static String filterLabel(int mode) {
        switch (mode) {
            case 0: return "关";
            case 1: return "CAS 锐化";
            case 2: return "FSR1 超分";
            case 3: return "NIS 锐利";
            case 4: return "SGSR1 超分";
            default: return "自动";
        }
    }

    private static long dirSizeBytes(File dir) {
        if (dir == null || !dir.exists()) return 0L;
        if (dir.isFile()) return dir.length();
        long sum = 0L;
        File[] list = dir.listFiles();
        if (list != null) {
            for (File f : list) sum += dirSizeBytes(f);
        }
        return sum;
    }

    private static void deleteDirContents(File dir) {
        if (dir == null || !dir.exists()) return;
        File[] list = dir.listFiles();
        if (list != null) {
            for (File f : list) deleteRecursively(f);
        }
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] list = f.listFiles();
            if (list != null) for (File c : list) deleteRecursively(c);
        }
        f.delete();
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024L) return bytes + "B";
        if (bytes < 1024L * 1024L) return String.format(Locale.US, "%.1fKB", bytes / 1024f);
        if (bytes < 1024L * 1024L * 1024L) return String.format(Locale.US, "%.1fMB", bytes / (1024f * 1024f));
        return String.format(Locale.US, "%.2fGB", bytes / (1024f * 1024f * 1024f));
    }

    // =========================================================================
    // TV D-Pad List-Detail Settings (Preserved untouched)
    // =========================================================================

    private void buildTvSettingsUi(int screenW) {
        ThemeHelper.applySystemBars(this, 0xFF141519);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF141519);
        DisplaySafeAreaHelper.applySafePadding(root);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding((int) (10 * d), (int) (10 * d), (int) (16 * d), (int) (10 * d));

        ImageView btnBack = new ImageView(this);
        btnBack.setImageResource(R.drawable.ic_bili_back);
        btnBack.setColorFilter(0xFFFFFFFF);
        btnBack.setPadding((int) (10 * d), (int) (10 * d), (int) (10 * d), (int) (10 * d));
        btnBack.setFocusable(true);
        btnBack.setOnClickListener(v -> finish());
        topBar.addView(btnBack, new LinearLayout.LayoutParams((int) (44 * d), (int) (44 * d)));

        TextView title = new TextView(this);
        title.setText("设置");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(20f);
        title.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.setMarginStart((int) (6 * d));
        topBar.addView(title, tLp);

        TextView badge = new TextView(this);
        badge.setText("TV 版");
        badge.setTextColor(ThemeHelper.paletteById(prefs.getThemePalette()).accentColor);
        badge.setTextSize(11.5f);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setBackgroundResource(R.drawable.bg_ghost_pill_active);
        badge.setPadding((int) (10 * d), (int) (5 * d), (int) (10 * d), (int) (5 * d));
        topBar.addView(badge);
        root.addView(topBar);

        View div = new View(this);
        div.setBackgroundColor(0xFF2A2C33);
        root.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) Math.max(1, d)));

        String[] groups = SettingsCenterDialog.GROUPS;
        final int[] activeGroup = {1};

        LinearLayout detailCard = new LinearLayout(this);
        detailCard.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(0xFF1E2026);
        cardBg.setCornerRadius(16 * d);
        detailCard.setBackground(cardBg);
        detailCard.setPadding((int) (16 * d), (int) (8 * d), (int) (16 * d), (int) (12 * d));

        LinearLayout detailOuter = new LinearLayout(this);
        detailOuter.setOrientation(LinearLayout.VERTICAL);
        detailOuter.setPadding((int) (14 * d), (int) (12 * d), (int) (14 * d), (int) (24 * d));
        detailOuter.addView(detailCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView detailScrollTv = new ScrollView(this);
        detailScrollTv.addView(detailOuter);

        LinearLayout navContainer = new LinearLayout(this);
        Runnable notifyChanged = this::markChanged;
        final java.util.List<TextView> navItems = new java.util.ArrayList<>();
        Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            for (int i = 0; i < navItems.size(); i++) {
                TextView item = navItems.get(i);
                int idx = (Integer) item.getTag();
                boolean sel = idx == activeGroup[0];
                item.setSelected(sel);
                item.setTextColor(sel
                        ? ThemeHelper.paletteById(prefs.getThemePalette()).accentColor : 0xFFE7E9EB);
                item.setTypeface(null, Typeface.BOLD);
            }
            SettingsCenterDialog.populateGroupInto(this, detailCard, activeGroup[0], prefs, repo, d, notifyChanged, true);
        };
        for (int i = 0; i < groups.length; i++) {
            if (i == 0) continue;
            final int idx = i;
            TextView tab = new TextView(this);
            tab.setText(groups[i]);
            tab.setTag(idx);
            tab.setTextSize(16f);
            tab.setGravity(Gravity.CENTER_VERTICAL);
            tab.setMinHeight((int) (56 * d));
            tab.setPadding((int) (18 * d), (int) (10 * d), (int) (18 * d), (int) (10 * d));
            tab.setFocusable(true);
            tab.setClickable(true);
            tab.setBackgroundResource(R.drawable.bg_tv_pill_focus);
            LinearLayout.LayoutParams lp = wide
                    ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (wide) lp.bottomMargin = (int) (8 * d);
            else lp.setMarginEnd((int) (8 * d));
            tab.setOnClickListener(v -> {
                activeGroup[0] = idx;
                renderRef[0].run();
            });
            navItems.add(tab);
            navContainer.addView(tab, lp);
        }

        if (wide) {
            LinearLayout split = new LinearLayout(this);
            split.setOrientation(LinearLayout.HORIZONTAL);
            navContainer.setOrientation(LinearLayout.VERTICAL);
            navContainer.setPadding((int) (14 * d), (int) (14 * d), (int) (14 * d), (int) (14 * d));
            ScrollView leftScroll = new ScrollView(this);
            leftScroll.addView(navContainer);
            int navW = Math.min((int) (220 * d), (int) (screenW * 0.28f));
            split.addView(leftScroll, new LinearLayout.LayoutParams(navW, ViewGroup.LayoutParams.MATCH_PARENT));

            View vDiv = new View(this);
            vDiv.setBackgroundColor(0xFF2A2C33);
            split.addView(vDiv, new LinearLayout.LayoutParams((int) Math.max(1, d), ViewGroup.LayoutParams.MATCH_PARENT));
            split.addView(detailScrollTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            root.addView(split, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        } else {
            navContainer.setOrientation(LinearLayout.HORIZONTAL);
            navContainer.setPadding((int) (14 * d), (int) (12 * d), (int) (14 * d), (int) (6 * d));
            HorizontalScrollView hScroll = new HorizontalScrollView(this);
            hScroll.setHorizontalScrollBarEnabled(false);
            hScroll.addView(navContainer);
            root.addView(hScroll);
            root.addView(detailScrollTv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        renderRef[0].run();
        setContentView(root);
        for (TextView item : navItems) {
            if ((Integer) item.getTag() == activeGroup[0]) {
                item.post(item::requestFocus);
                break;
            }
        }
    }

    @Override
    public void finish() {
        super.finish();
        MotionHelper.finishWithSlide(this);
    }

    @Override
    protected void onDestroy() {
        if (isFinishing() && pendingOnChanged != null) {
            Runnable cb = pendingOnChanged;
            pendingOnChanged = null;
            if (dirtyChanged) cb.run();
        }
        super.onDestroy();
    }
}

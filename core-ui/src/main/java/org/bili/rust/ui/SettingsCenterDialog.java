package org.bili.rust.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.materialswitch.MaterialSwitch;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

/**
 * PiliPlus-parity 7-Category Settings Center.
 * Automatically adapts between Phone (top category chips + grouped cards)
 * and Tablet/TV >= 600dp (Google List-Detail two-column layout).
 */
public final class SettingsCenterDialog {
    static final String[] GROUPS = {
            "播放与手势", "画质与解码", "弹幕设置", "外观与样式", "推荐与过滤", "隐私与账号", "智能跳过与关于"
    };

    private SettingsCenterDialog() {}

    public static void show(Context ctx, Runnable onAccountChanged) {
        SettingsActivity.launch(ctx, onAccountChanged, false);
    }

    public static void showForTv(Context ctx, Runnable onAccountChanged) {
        SettingsActivity.launch(ctx, onAccountChanged, true);
    }

    /** Set while populating for TV so rows become remote-focusable. */
    static volatile boolean tvRows;

    static void populateGroupInto(
            Context ctx, LinearLayout host, int group,
            UiPrefs prefs, BiliRepository repo, float d, Runnable onAccountChanged, boolean isTv) {
        tvRows = isTv;
        populateGroup(ctx, host, group, prefs, repo, d, onAccountChanged, isTv);
    }

    private static void show(Context ctx, Runnable onAccountChanged, boolean isTv) {
        UiPrefs prefs = UiPrefs.get(ctx);
        BiliRepository repo = BiliRepository.get(ctx);
        float d = ctx.getResources().getDisplayMetrics().density;
        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
        boolean wide = (screenW / d) >= 600f;

        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        if (isTv) {
            android.graphics.drawable.GradientDrawable darkCard = new android.graphics.drawable.GradientDrawable();
            darkCard.setColor(0xFF202124);
            darkCard.setCornerRadius(20 * d);
            darkCard.setStroke((int) Math.max(1, d), 0xFF33363C);
            root.setBackground(darkCard);
        } else {
            root.setBackgroundResource(R.drawable.bg_dialog_card);
        }

        // Header
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding((int) (18 * d), (int) (14 * d), (int) (14 * d), (int) (12 * d));
        TextView title = new TextView(ctx);
        title.setText("设置");
        title.setTextColor(isTv ? 0xFFFFFFFF : ThemeHelper.textPrimary(ctx));
        title.setTextSize(17f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = new TextView(ctx);
        closeBtn.setText("完成");
        closeBtn.setTextColor(ThemeHelper.ctaText(ctx));
        closeBtn.setTextSize(12.5f);
        closeBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        closeBtn.setBackgroundResource(R.drawable.bg_white_cta);
        closeBtn.setPadding((int) (16 * d), (int) (7 * d), (int) (16 * d), (int) (7 * d));
        closeBtn.setFocusable(true);
        closeBtn.setOnClickListener(v -> dialog.dismiss());
        header.addView(closeBtn);
        root.addView(header);

        View div = new View(ctx);
        div.setBackgroundColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.cinema_divider));
        root.addView(div, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (int) Math.max(1, d)));

        final int[] activeGroup = {isTv ? 1 : 0};
        LinearLayout detailHost = new LinearLayout(ctx);
        detailHost.setOrientation(LinearLayout.VERTICAL);
        detailHost.setPadding((int) (16 * d), (int) (12 * d), (int) (16 * d), (int) (18 * d));

        ScrollView detailScroll = new ScrollView(ctx);
        detailScroll.addView(detailHost);

        LinearLayout navContainer = new LinearLayout(ctx);
        Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            navContainer.removeAllViews();
            for (int i = 0; i < GROUPS.length; i++) {
                if (isTv && i == 0) continue; // TV does not use touchscreen gesture settings
                final int idx = i;
                boolean sel = idx == activeGroup[0];
                com.google.android.material.chip.Chip tab =
                        M3Chips.chip(ctx, GROUPS[i], sel);
                tab.setFocusable(true);
                LinearLayout.LayoutParams lp = wide
                        ? new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                if (wide) lp.bottomMargin = (int) (6 * d);
                else lp.setMarginEnd((int) (8 * d));
                tab.setOnClickListener(v -> {
                    activeGroup[0] = idx;
                    renderRef[0].run();
                });
                navContainer.addView(tab, lp);
            }
            populateGroup(ctx, detailHost, activeGroup[0], prefs, repo, d, onAccountChanged, isTv);
        };

        if (wide) {
            LinearLayout split = new LinearLayout(ctx);
            split.setOrientation(LinearLayout.HORIZONTAL);
            navContainer.setOrientation(LinearLayout.VERTICAL);
            navContainer.setPadding((int) (12 * d), (int) (12 * d), (int) (12 * d), (int) (12 * d));
            ScrollView leftScroll = new ScrollView(ctx);
            leftScroll.addView(navContainer);
            int navW = Math.min((int) (190 * d), (int) (screenW * 0.28f));
            split.addView(leftScroll, new LinearLayout.LayoutParams(navW, LinearLayout.LayoutParams.MATCH_PARENT));

            View vDiv = new View(ctx);
            vDiv.setBackgroundColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.cinema_divider));
            split.addView(vDiv, new LinearLayout.LayoutParams((int) Math.max(1, d), LinearLayout.LayoutParams.MATCH_PARENT));
            split.addView(detailScroll, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
            root.addView(split, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        } else {
            navContainer.setOrientation(LinearLayout.HORIZONTAL);
            navContainer.setPadding((int) (14 * d), (int) (10 * d), (int) (14 * d), (int) (10 * d));
            HorizontalScrollView hScroll = new HorizontalScrollView(ctx);
            hScroll.setHorizontalScrollBarEnabled(false);
            hScroll.addView(navContainer);
            root.addView(hScroll);
            root.addView(detailScroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        renderRef[0].run();

        dialog.setContentView(root);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int w = wide ? Math.min((int) (740 * d), (int) (screenW * 0.86f)) : (int) (screenW * 0.94f);
            int h = Math.min((int) (540 * d), (int) (screenH * 0.82f));
            dialog.getWindow().setLayout(w, h);
        }
        MotionHelper.applySheetAnimation(dialog);
        dialog.show();
    }

    private static void populateGroup(
            Context ctx, LinearLayout host, int group,
            UiPrefs prefs, BiliRepository repo, float d, Runnable onAccountChanged, boolean isTv) {
        host.removeAllViews();
        switch (group) {
            case 0: // 播放与手势
                addSwitchRow(ctx, host, "信息流/详情自动播放", "默认关；开启后动态与详情中的视频自动播放",
                        prefs.isAutoplayEnabled(), prefs::setAutoplayEnabled, d);
                addChoiceRow(ctx, host, "左半屏长按慢倍速", prefs.getLeftLongPressSpeed() + "x",
                        "长按左半屏临时慢放，松手自动恢复", d, tv -> {
                            float cur = prefs.getLeftLongPressSpeed();
                            float next = cur < 0.4f ? 0.5f : (cur < 0.7f ? 0.75f : 0.25f);
                            prefs.setLeftLongPressSpeed(next);
                            tv.setText(next + "x");
                        });
                addChoiceRow(ctx, host, "右半屏长按快倍速", prefs.getRightLongPressSpeed() + "x",
                        "长按右半屏临时快放，松手自动恢复", d, tv -> {
                            float cur = prefs.getRightLongPressSpeed();
                            float next = cur < 2.2f ? 2.5f : (cur < 2.8f ? 3.0f : 2.0f);
                            prefs.setRightLongPressSpeed(next);
                            tv.setText(next + "x");
                        });
                addSwitchRow(ctx, host, "双指缩放与旋转画面", "支持 0.5x–3.0x 无级缩放及 90° 磁吸旋转",
                        prefs.isPinchRotateEnabled(), prefs::setPinchRotateEnabled, d);
                addSwitchRow(ctx, host, "水平滑动快进 / 快退", "向右滑向前快进，向左滑向后快退",
                        prefs.isHorizontalSeekEnabled(), prefs::setHorizontalSeekEnabled, d);
                addSwitchRow(ctx, host, "左滑亮度 / 右滑音量", "分屏垂直手势调节与磨砂胶囊 HUD",
                        prefs.isBrightnessVolumeGestureEnabled(), prefs::setBrightnessVolumeGestureEnabled, d);
                addChoiceRow(ctx, host, "重新显示播放器首次手势引导", "重置",
                        "下次进入播放器时再次弹出防呆分区图解", d, tv -> {
                            prefs.setHasSeenGestureGuide(false);
                            M3Feedback.snackbar(ctx, "已重置：下次进入播放器将展示手势引导", Toast.LENGTH_SHORT).show();
                        });
                break;
            case 1: // 画质与解码
                addSwitchRow(ctx, host, "漫游高画质与番剧解析",
                        "Web 限流或番剧受限时自动尝试 TV 端真实 4K / PGC 通道",
                        prefs.isRoamingEnabled(), v -> {
                            prefs.setRoamingEnabled(v);
                            repo.setRoamingConfig(prefs.buildRoamingConfigJson());
                        }, d);
                addSwitchRow(ctx, host, "优先 TV/App 端真 4K 解析",
                        "自动对比并选用真实分辨率更高的 DASH 视频轨",
                        prefs.isPreferTvPlayUrlEnabled(), v -> {
                            prefs.setPreferTvPlayUrlEnabled(v);
                            repo.setRoamingConfig(prefs.buildRoamingConfigJson());
                        }, d);
                addChoiceRow(ctx, host, "Wi-Fi 默认清晰度", qnLabel(prefs.getDefaultWifiQn()),
                        "按账号权限自动匹配最高可用画质（含 4K / HDR / 杜比视界）", d, tv -> {
                            int[] qns = {126, 125, 120, 116, 112, 80, 64, 32};
                            int cur = prefs.getDefaultWifiQn();
                            int next = 80;
                            for (int i = 0; i < qns.length; i++) {
                                if (qns[i] == cur) { next = qns[(i + 1) % qns.length]; break; }
                            }
                            prefs.setDefaultWifiQn(next);
                            tv.setText(qnLabel(next));
                        });
                addSwitchRow(ctx, host, "激活 HDR / 杜比视界 / 10-bit 硬件直通",
                        "点亮屏幕 HDR 高亮与广色域，自动旁路 SDR 滤镜并优先杜比全景声",
                        prefs.isHdrActivationEnabled(), prefs::setHdrActivationEnabled, d);
                addChoiceRow(ctx, host, "画质增强档位", qualityFilterLabel(prefs.getQualityFilterMode()),
                        "自动：识别 GPU 后从 CAS 起步实测升档（FSR1 到 NIS/SGSR1）并记住；"
                                + "手动选档后不再覆盖。HDR/杜比自动旁路直通",
                        d, tv -> {
                            int[] modes = {-1, 0, 1, 2, 3, 4};
                            int cur = prefs.getQualityFilterMode();
                            int next = -1;
                            for (int i = 0; i < modes.length; i++) {
                                if (modes[i] == cur) { next = modes[(i + 1) % modes.length]; break; }
                            }
                            prefs.setQualityFilterMode(next);
                            tv.setText(qualityFilterLabel(next));
                        });
                addInfoRow(ctx, host, "自动匹配结果", autoTierSummary(prefs), d);
                addInfoRow(ctx, host, "本机影音硬件激活状态", probeDeviceAvSummary(ctx), d);
                addInfoRow(ctx, host, "解码优化", "已自动适配高通 / 联发科 / 展锐 / 麒麟 / 猎户座及电视盒子芯片", d);
                if (!isTv) {
                    addSwitchRow(ctx, host, "默认后台听视频", "切回桌面时只播声音不耗画面电量",
                            prefs.isBackgroundAudioEnabled(), prefs::setBackgroundAudioEnabled, d);
                }
                break;
            case 2: // 弹幕设置
                addSwitchRow(ctx, host, "智能防挡弹幕", "有人像遮罩的视频弹幕自动绕开人物，无遮罩自动降级普通弹幕", prefs.isDmMaskEnabled(), prefs::setDmMaskEnabled, d);
                addSwitchRow(ctx, host, "默认开启弹幕", "Rust 离岸去重合并 + 峰值削峰 + 无重叠轨道",
                        repo.isDanmakuEnabled(), repo::setDanmakuEnabled, d);
                addChoiceRow(ctx, host, "弹幕字号", String.format(java.util.Locale.US, "%.2fx", prefs.getDanmakuScale()),
                        "调整弹幕显示大小（0.85x 紧凑 ～ 1.30x 醒目）", d, tv -> {
                            float[] vals = {0.85f, 1.0f, 1.15f, 1.3f};
                            float cur = prefs.getDanmakuScale();
                            float next = 1.0f;
                            for (int i = 0; i < vals.length; i++) {
                                if (Math.abs(vals[i] - cur) < 0.05f) { next = vals[(i + 1) % vals.length]; break; }
                            }
                            prefs.setDanmakuScale(next);
                            tv.setText(String.format(java.util.Locale.US, "%.2fx", next));
                        });
                addChoiceRow(ctx, host, "弹幕滚动速度", String.format(java.util.Locale.US, "%.2fx", prefs.getDanmakuSpeed()),
                        "控制滚动弹幕飘过画面的节奏（0.75x 慢速 ～ 1.50x 极速）", d, tv -> {
                            float[] vals = {0.75f, 1.0f, 1.25f, 1.5f};
                            float cur = prefs.getDanmakuSpeed();
                            float next = 1.0f;
                            for (int i = 0; i < vals.length; i++) {
                                if (Math.abs(vals[i] - cur) < 0.05f) { next = vals[(i + 1) % vals.length]; break; }
                            }
                            prefs.setDanmakuSpeed(next);
                            tv.setText(String.format(java.util.Locale.US, "%.2fx", next));
                        });
                addChoiceRow(ctx, host, "弹幕安全区占比", Math.round(prefs.getDanmakuSafeZone() * 100) + "%",
                        "底部区域永久避让双语字幕与进度条", d, tv -> {
                            float[] vals = {0.72f, 0.85f, 0.92f, 1.0f};
                            float cur = prefs.getDanmakuSafeZone();
                            float next = 0.92f;
                            for (int i = 0; i < vals.length; i++) {
                                if (Math.abs(vals[i] - cur) < 0.05f) {
                                    next = vals[(i + 1) % vals.length];
                                    break;
                                }
                            }
                            prefs.setDanmakuSafeZone(next);
                            tv.setText(Math.round(next * 100) + "%");
                        });
                addChoiceRow(ctx, host, "弹幕不透明度", Math.round(prefs.getDanmakuAlpha() * 100) + "%",
                        "兼顾弹幕可读性与视频画面通透感", d, tv -> {
                            float[] vals = {0.45f, 0.62f, 0.8f, 1.0f};
                            float cur = prefs.getDanmakuAlpha();
                            float next = 0.62f;
                            for (int i = 0; i < vals.length; i++) {
                                if (Math.abs(vals[i] - cur) < 0.05f) {
                                    next = vals[(i + 1) % vals.length];
                                    break;
                                }
                            }
                            prefs.setDanmakuAlpha(next);
                            tv.setText(Math.round(next * 100) + "%");
                        });
                break;
            case 3: // 外观与样式
                if (!isTv) {
                    addChoiceRow(ctx, host, "主题配色", ThemeHelper.paletteName(ctx),
                            "8 款经典配色（简洁白 / 少女粉 / 主题黑 / 高能红 / 咸蛋黄 / 早苗绿 / 宝石蓝 / 罗兰紫）", d, tv -> {
                                ThemeCenterActivity.launch(ctx, () -> {
                                    tv.setText(ThemeHelper.paletteName(ctx));
                                    if (onAccountChanged != null) onAccountChanged.run();
                                });
                            });
                    String splashSummary = prefs.isSplashEnabled()
                            ? ("已开启 · " + prefs.getSelectedSplashIds().size() + " 张")
                            : "已关闭（冷启动秒开）";
                    addChoiceRow(ctx, host, "开屏画面设置", splashSummary,
                            "支持官方福利 / 会员专享 / 本地相册多选随机展示", d, tv -> {
                                SplashConfigActivity.launch(ctx, () -> {
                                    String next = prefs.isSplashEnabled()
                                            ? ("已开启 · " + prefs.getSelectedSplashIds().size() + " 张")
                                            : "已关闭（冷启动秒开）";
                                    tv.setText(next);
                                });
                            });
                } else {
                    addInfoRow(ctx, host, "客厅影院主题", "电视端默认护眼深色模式，避免夜间白屏刺眼", d);
                    int[] tvPalIds = {1, 3, 4, 5, 6, 7};
                    addChoiceRow(ctx, host, "客厅主题强调色", ThemeHelper.paletteById(prefs.getThemePalette()).name,
                            "同步应用于顶栏高亮、精选标签与投屏角标", d, tv -> {
                                int curId = prefs.getThemePalette();
                                int nextId = tvPalIds[0];
                                for (int i = 0; i < tvPalIds.length; i++) {
                                    if (tvPalIds[i] == curId) {
                                        nextId = tvPalIds[(i + 1) % tvPalIds.length];
                                        break;
                                    }
                                }
                                prefs.setThemePalette(nextId);
                                tv.setText(ThemeHelper.paletteById(nextId).name);
                                if (onAccountChanged != null) onAccountChanged.run();
                            });
                }
                addSwitchRow(ctx, host, "界面动效", "页面转场/弹窗滑入/淡入，200-300ms；关闭后全部直切",
                        prefs.isMotionEnabled(), prefs::setMotionEnabled, d);
                addSwitchRow(ctx, host, "高能弹幕波形进度条", "进度条上方实时绘制高能密度曲线",
                        prefs.isHeatmapEnabled(), prefs::setHeatmapEnabled, d);
                break;
            case 4: // 推荐与过滤
                addChoiceRow(ctx, host, "发现页显示分区", BiliRegions.getEnabledSummary(ctx),
                        "自定义顶部显示的 B 站分区，推荐始终固定在第一位", d, tv -> {
                            BiliRegions.showPickerDialog(ctx, () -> {
                                tv.setText(BiliRegions.getEnabledSummary(ctx));
                                if (onAccountChanged != null) onAccountChanged.run();
                            });
                        });
                addSwitchRow(ctx, host, "显示付费内容", "默认过滤付费/充电专属视频与动态，开启后才在信息流展示",
                        prefs.isShowPaidContent(), v -> {
                            prefs.setShowPaidContent(v);
                            if (onAccountChanged != null) onAccountChanged.run();
                        }, d);
                addSwitchRow(ctx, host, "屏蔽带货卡片与推广内容", "自动过滤商业推广卡片",
                        prefs.isFilterCommerceEnabled(), v -> {
                            prefs.setFilterCommerceEnabled(v);
                            if (onAccountChanged != null) onAccountChanged.run();
                        }, d);
                int blockedCnt = prefs.getBlockedMids().size();
                addChoiceRow(ctx, host, "已屏蔽 UP 主名单", blockedCnt > 0 ? ("共 " + blockedCnt + " 人 · 清空") : "空",
                        "长按视频卡片或在 UP 主空间可屏蔽不想看到的创作者", d, tv -> {
                            if (prefs.getBlockedMids().isEmpty()) {
                                M3Feedback.snackbar(ctx, "当前没有已屏蔽的 UP 主", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            prefs.clearBlockedMids();
                            tv.setText("空");
                            M3Feedback.snackbar(ctx, "已清空本地屏蔽 UP 主名单", Toast.LENGTH_SHORT).show();
                            if (onAccountChanged != null) onAccountChanged.run();
                        });
                addChoiceRow(ctx, host, "重新显示「长按改列数」提示", "重置",
                        "回到发现页时再次提示长按底部导航或标题可自定义列数", d, tv -> {
                            prefs.setHasSeenColumnTip(false);
                            M3Feedback.snackbar(ctx, "已重置列数提示", Toast.LENGTH_SHORT).show();
                            if (onAccountChanged != null) onAccountChanged.run();
                        });
                break;
            case 5: // 隐私与账号
                addSwitchRow(ctx, host, "无痕浏览", "不记录观看历史，不影响首页推荐",
                        repo.isIncognito(), v -> {
                            repo.setIncognito(v);
                            if (onAccountChanged != null) onAccountChanged.run();
                        }, d);
                addSwitchRow(ctx, host, "长辈 / 防误触关怀模式", "关闭双指缩放与易误触滑动，增大防抖阈值",
                        prefs.isCareModeEnabled(), prefs::setCareModeEnabled, d);
                BiliModels.AccountSession initSess = repo.getSavedSession();
                String accLabel = (initSess != null && initSess.mid > 0) ? initSess.uname : "当前未登录";
                addChoiceRow(ctx, host, "账号状态", (initSess != null && initSess.mid > 0) ? "退出登录" : "去登录", accLabel, d, tv -> {
                    BiliModels.AccountSession latestSess = repo.getSavedSession();
                    if (latestSess != null && latestSess.mid > 0) {
                        new com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
                                .setTitle("退出登录")
                                .setMessage("确定要退出当前账号吗？")
                                .setNegativeButton("取消", null)
                                .setPositiveButton("确定退出", (di, w) -> {
                                    repo.clearSession();
                                    tv.setText("去登录");
                                    if (onAccountChanged != null) onAccountChanged.run();
                                    M3Feedback.snackbar(ctx, "已退出登录", Toast.LENGTH_SHORT).show();
                                }).show();
                    } else {
                        QrLoginDialog.show(ctx, s -> {
                            tv.setText("退出登录");
                            if (onAccountChanged != null) onAccountChanged.run();
                        });
                    }
                });
                break;
            case 6: // 智能跳过与关于
                addSwitchRow(ctx, host, "自动跳过片头与推广片段", "自动跳过视频中的恰饭推广与片头片尾",
                        repo.isSponsorBlockEnabled(), repo::setSponsorBlockEnabled, d);
                addInfoRow(ctx, host, "电视投屏", "支持手机与平板一键投屏到客厅电视端", d);
                break;
        }
    }

    private static String qualityFilterLabel(int mode) {
        switch (mode) {
            case 0: return "关";
            case 1: return "CAS 锐化";
            case 2: return "FSR1 超分";
            case 3: return "NIS 锐利";
            case 4: return "SGSR1 超分";
            default: return "自动";
        }
    }

    private static String autoTierSummary(UiPrefs prefs) {
        int tier = prefs.getAutoCalibratedTier();
        String renderer = prefs.getGlRendererCached();
        if (tier <= 0) {
            return "尚未校准：首次播放将从 CAS 起步实测升档"
                    + (renderer.isEmpty() ? "" : "（" + renderer + "）");
        }
        String reason = prefs.getAutoTierReason();
        return "当前自动档：" + qualityFilterLabel(tier)
                + (reason.isEmpty() ? "" : " · " + reason)
                + (renderer.isEmpty() ? "" : " · " + renderer);
    }

    private static String qnLabel(int qn) {
        if (qn >= 127) return "8K 超高清";
        if (qn >= 126) return "杜比视界";
        if (qn >= 125) return "HDR 真彩";
        if (qn >= 120) return "4K 超清";
        if (qn >= 116) return "1080P 60帧";
        if (qn >= 112) return "1080P 高码率";
        if (qn >= 80) return "1080P 高清";
        if (qn >= 64) return "720P 清晰";
        return "480P 流畅";
    }

    private static String probeDeviceAvSummary(Context ctx) {
        java.util.List<String> tags = new java.util.ArrayList<>();
        try {
            android.view.WindowManager wm = (android.view.WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            android.view.Display disp = wm != null ? wm.getDefaultDisplay() : null;
            if (disp != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                android.view.Display.HdrCapabilities hdr = disp.getHdrCapabilities();
                if (hdr != null && hdr.getSupportedHdrTypes() != null) {
                    for (int t : hdr.getSupportedHdrTypes()) {
                        if (t == android.view.Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION && !tags.contains("杜比视界")) tags.add("杜比视界");
                        else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q
                                && t == android.view.Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS && !tags.contains("HDR10+")) tags.add("HDR10+");
                        else if (t == android.view.Display.HdrCapabilities.HDR_TYPE_HDR10 && !tags.contains("HDR10")) tags.add("HDR10");
                        else if (t == android.view.Display.HdrCapabilities.HDR_TYPE_HLG && !tags.contains("HLG")) tags.add("HLG");
                    }
                }
            }
            android.media.MediaCodecList list = new android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS);
            boolean has10Bit = false, hasAtmos = false, hasFlac = false;
            for (android.media.MediaCodecInfo info : list.getCodecInfos()) {
                if (info.isEncoder()) continue;
                for (String t : info.getSupportedTypes()) {
                    if ("video/hevc".equalsIgnoreCase(t)) has10Bit = true;
                    if ("audio/eac3-joc".equalsIgnoreCase(t) || "audio/eac3".equalsIgnoreCase(t)) hasAtmos = true;
                    if ("audio/flac".equalsIgnoreCase(t)) hasFlac = true;
                }
            }
            if (has10Bit) tags.add("10-bit 硬解");
            if (hasAtmos) tags.add("杜比全景声 / 杜比音效");
            if (hasFlac) tags.add("Hi-Res 无损");
        } catch (Throwable ignored) {}
        if (tags.isEmpty()) return "SDR 标准色域 · 立体声";
        StringBuilder sb = new StringBuilder("已激活：");
        for (int i = 0; i < tags.size(); i++) {
            if (i > 0) sb.append(" · ");
            sb.append(tags.get(i));
        }
        return sb.toString();
    }

    interface BoolConsumer { void accept(boolean v); }
    interface TextClick { void onClick(TextView badge); }

    private static void addSwitchRow(
            Context ctx, LinearLayout host, String title, String sub,
            boolean initial, BoolConsumer onChange, float d) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight((int) ((tvRows ? 68 : 56) * d));
        row.setPadding((int) ((tvRows ? 18 : 0) * d), (int) (10 * d),
                (int) ((tvRows ? 18 : 0) * d), (int) (10 * d));
        if (tvRows) {
            row.setFocusable(true);
            row.setClickable(true);
            row.setBackgroundResource(R.drawable.bg_tv_pill_focus);
        }

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextColor(tvRows ? 0xFFFFFFFF : ThemeHelper.textPrimary(ctx));
        t.setTextSize(tvRows ? 16f : 14f);
        TextView s = new TextView(ctx);
        s.setText(sub);
        s.setTextColor(tvRows ? 0xFFB8BDC4 : ThemeHelper.textSecondary(ctx));
        s.setTextSize(tvRows ? 13f : 12f);
        textCol.addView(t);
        textCol.addView(s);
        row.addView(textCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        MaterialSwitch sw = new MaterialSwitch(ctx);
        if (tvRows) {
            sw.setFocusable(false);
            int[][] swStates = {{android.R.attr.state_checked}, {}};
            sw.setTrackTintList(new android.content.res.ColorStateList(swStates,
                    new int[]{0xFFFB7299, 0xFF3C3F46}));
            sw.setThumbTintList(new android.content.res.ColorStateList(swStates,
                    new int[]{0xFFFFFFFF, 0xFFB8BDC4}));
        }
        sw.setChecked(initial);
        sw.setContentDescription(title);
        sw.setOnCheckedChangeListener((b, checked) -> onChange.accept(checked));
        row.setOnClickListener(v -> sw.toggle());
        row.addView(sw);
        host.addView(row);
    }

    private static void addChoiceRow(
            Context ctx, LinearLayout host, String title, String value,
            String sub, float d, TextClick click) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight((int) ((tvRows ? 68 : 56) * d));
        row.setPadding((int) ((tvRows ? 18 : 0) * d), (int) (10 * d),
                (int) ((tvRows ? 18 : 0) * d), (int) (10 * d));
        if (tvRows) {
            row.setFocusable(true);
            row.setClickable(true);
            row.setBackgroundResource(R.drawable.bg_tv_pill_focus);
        }

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextColor(tvRows ? 0xFFFFFFFF : ThemeHelper.textPrimary(ctx));
        t.setTextSize(tvRows ? 16f : 14f);
        TextView s = new TextView(ctx);
        s.setText(sub);
        s.setTextColor(tvRows ? 0xFFB8BDC4 : ThemeHelper.textSecondary(ctx));
        s.setTextSize(tvRows ? 13f : 12f);
        textCol.addView(t);
        textCol.addView(s);
        row.addView(textCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView badge = new TextView(ctx);
        badge.setText(value);
        badge.setTextColor(tvRows ? 0xFFFFFFFF : ThemeHelper.textPrimary(ctx));
        badge.setTextSize(12.5f);
        if (tvRows) {
            android.graphics.drawable.GradientDrawable pill =
                    new android.graphics.drawable.GradientDrawable();
            pill.setColor(0xFF2B2D31);
            pill.setStroke(Math.max(1, (int) d), 0xFF3C3F46);
            pill.setCornerRadius(999f);
            badge.setBackground(pill);
        } else {
            badge.setBackgroundResource(R.drawable.bg_ghost_pill);
        }
        badge.setPadding((int) (14 * d), (int) (8 * d), (int) (10 * d), (int) (8 * d));
        IconHelper.compoundEnd(badge, R.drawable.ic_line_chevron_right,
                tvRows ? 0xFFD4D4D8 : ThemeHelper.textSecondary(ctx), 14);
        badge.setFocusable(!tvRows);
        View.OnClickListener trigger = v -> click.onClick(badge);
        badge.setOnClickListener(trigger);
        row.setOnClickListener(trigger);
        row.addView(badge);
        host.addView(row);
    }

    private static void addInfoRow(Context ctx, LinearLayout host, String title, String val, float d) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight((int) (52 * d));
        row.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextColor(tvRows ? 0xFFFFFFFF : ThemeHelper.textPrimary(ctx));
        t.setTextSize(13.5f);
        TextView v = new TextView(ctx);
        v.setText(val);
        v.setTextColor(tvRows ? 0xFFB8BDC4 : ThemeHelper.textSecondary(ctx));
        v.setTextSize(11.5f);
        row.addView(t);
        row.addView(v);
        host.addView(row);
    }
}

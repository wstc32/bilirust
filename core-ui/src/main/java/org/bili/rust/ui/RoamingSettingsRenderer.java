package org.bili.rust.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputLayout;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.util.List;
import java.util.Locale;

/**
 * Shared M3 Roaming Settings renderer for Go (phone), HD (tablet wide), and TV (D-Pad).
 * - Java is strictly UI + glue: every policy, rewrite, filter, latency test, and import
 *   validation runs in Rust (`rust/bili-net/src/roaming.rs`).
 * - Every row on this page is genuinely wired (zero fake switches).
 * - TV mode (`isTv = true`) makes every row and action D-Pad focusable with visible highlight.
 */
public final class RoamingSettingsRenderer {
    private static final String[] UPOS_LABELS = {
            "不替换（默认）",
            "ali（阿里）", "alib（阿里）", "alio1（阿里）",
            "bos（百度）",
            "cos（腾讯）", "cosb（腾讯）", "coso1（腾讯）",
            "hw（华为）", "hwb（华为）", "hwo1（华为）",
            "08c（华为）", "08h（华为）", "08ct（华为）",
            "tf_hw（华为）", "tf_tx（腾讯）",
            "akamai（Akamai海外）", "aliov（阿里海外）",
            "cosov（腾讯海外）", "hwov（华为海外）",
            "hk_bcache（Bilibili海外）"
    };
    private static final String[] UPOS_HOSTS = {
            "",
            "upos-sz-mirrorali.bilivideo.com",
            "upos-sz-mirroralib.bilivideo.com",
            "upos-sz-mirroralio1.bilivideo.com",
            "upos-sz-mirrorbos.bilivideo.com",
            "upos-sz-mirrorcos.bilivideo.com",
            "upos-sz-mirrorcosb.bilivideo.com",
            "upos-sz-mirrorcoso1.bilivideo.com",
            "upos-sz-mirrorhw.bilivideo.com",
            "upos-sz-mirrorhwb.bilivideo.com",
            "upos-sz-mirrorhwo1.bilivideo.com",
            "upos-sz-mirror08c.bilivideo.com",
            "upos-sz-mirror08h.bilivideo.com",
            "upos-sz-mirror08ct.bilivideo.com",
            "upos-tf-all-hw.bilivideo.com",
            "upos-tf-all-tx.bilivideo.com",
            "upos-hz-mirrorakam.akamaized.net",
            "upos-sz-mirroraliov.bilivideo.com",
            "upos-sz-mirrorcosov.bilivideo.com",
            "upos-sz-mirrorhwov.bilivideo.com",
            "cn-hk-eq-bcache-01.bilivideo.com"
    };

    private static final int[] VOD_QNS = {127, 126, 125, 120, 116, 112, 80, 64, 32};
    private static final int[] LIVE_QNS = {10000, 400, 250, 150};

    private RoamingSettingsRenderer() {}

    private static final class Palette {
        final int accent;
        final int bgCard;
        final int divider;
        final int textPrimary;
        final int textSecondary;
        final int textMuted;
        final boolean isTv;
        final float d;

        Palette(Context ctx, boolean isTv) {
            this.isTv = isTv;
            this.d = ctx.getResources().getDisplayMetrics().density;
            if (isTv) {
                this.accent = ThemeHelper.paletteById(UiPrefs.get(ctx).getThemePalette()).accentColor;
                this.bgCard = 0xFF1E2026;
                this.divider = 0xFF2A2C33;
                this.textPrimary = 0xFFFFFFFF;
                this.textSecondary = 0xFFD4D4D8;
                this.textMuted = 0xFFA1A1AA;
            } else {
                ThemeHelper.Palette p = ThemeHelper.currentPalette(ctx);
                this.accent = p.accentColor;
                this.bgCard = p.isDark ? 0xFF1C1D22 : 0xFFFFFFFF;
                this.divider = p.isDark ? 0xFF282A30 : 0xFFEFEFF2;
                this.textPrimary = p.isDark ? 0xFFF4F4F5 : 0xFF18191C;
                this.textSecondary = p.isDark ? 0xFFA1A1AA : 0xFF61666D;
                this.textMuted = p.isDark ? 0xFF71717A : 0xFF9499A0;
            }
        }

        int dp(float v) {
            return Math.round(v * d);
        }
    }

    public static void render(Context ctx, LinearLayout host, UiPrefs prefs, BiliRepository repo,
                              boolean isTv, Runnable onChanged) {
        host.removeAllViews();
        Palette pal = new Palette(ctx, isTv);
        Runnable syncAndRefresh = () -> {
            repo.setRoamingConfig(prefs.buildRoamingConfigJson());
            if (onChanged != null) onChanged.run();
            render(ctx, host, prefs, repo, isTv, onChanged);
        };
        Runnable syncOnly = () -> {
            repo.setRoamingConfig(prefs.buildRoamingConfigJson());
            if (onChanged != null) onChanged.run();
        };

        // Risk / security notice banner
        TextView banner = new TextView(ctx);
        banner.setText("匿名优先解析，绝不向漫游服务器发送 Cookie / buvid。登录解析仅在必要时发送 access_key，请勿使用不信任的第三方服务器。本页不含明文密钥导出或复制。");
        banner.setTextColor(pal.textSecondary);
        banner.setTextSize(isTv ? 13f : 12f);
        banner.setLineSpacing(pal.dp(2), 1.0f);
        GradientDrawable bannerBg = new GradientDrawable();
        bannerBg.setColor((pal.accent & 0x00FFFFFF) | 0x14000000);
        bannerBg.setCornerRadius(pal.dp(12));
        banner.setBackground(bannerBg);
        banner.setPadding(pal.dp(14), pal.dp(10), pal.dp(14), pal.dp(10));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.setMargins(pal.dp(isTv ? 4 : 14), pal.dp(10), pal.dp(isTv ? 4 : 14), pal.dp(4));
        host.addView(banner, bLp);

        // ============================================================
        // 1. 网络与地区解析
        // ============================================================
        addHeader(ctx, host, pal, "网络与地区解析");
        LinearLayout gNet = createGroup(ctx, host, pal);
        addSwitch(ctx, gNet, pal, "启用哔哩哔哩漫游", "总开关：控制番剧解锁、UPOS/PCDN、搜索解锁与过滤",
                prefs.isRoamingEnabled(), v -> {
                    prefs.setRoamingEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gNet, pal);
        addSwitch(ctx, gNet, pal, "优先 TV/App 端真 4K 解析", "对比并选用更高真实分辨率的 DASH 视频轨",
                prefs.isPreferTvPlayUrlEnabled(), v -> {
                    prefs.setPreferTvPlayUrlEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gNet, pal);
        addAreaChipRow(ctx, gNet, pal, prefs, syncOnly);
        addDivider(ctx, gNet, pal);
        String cn = prefs.getRoamingCnServer();
        String hk = prefs.getRoamingHkServer();
        String tw = prefs.getRoamingTwServer();
        String th = prefs.getRoamingThServer();
        addArrow(ctx, gNet, pal, "自定义解析服务器 (CN/HK/TW/TH)",
                RoamingConfigLogic.formatRowSubtitle(cn, hk, tw, th),
                RoamingConfigLogic.formatRowValue(cn, hk, tw, th),
                v -> showServersDialog(ctx, pal, prefs, repo, syncAndRefresh));
        addDivider(ctx, gNet, pal);
        addArrow(ctx, gNet, pal, "解析服务器连通性测速",
                "并发匿名探测 CN/HK/TW/TH 全部已配置节点", "测速",
                v -> runServerSpeedTest(ctx, pal, repo));
        addDivider(ctx, gNet, pal);
        String customLink = prefs.getRoamingCustomLink();
        addArrow(ctx, gNet, pal, "自定义打开链接 (custom_link)",
                customLink.isEmpty() ? "仅支持 bilibili:// 开头（留空不启用）" : customLink,
                customLink.isEmpty() ? "未设置" : "已设置",
                v -> showSingleInputDialog(ctx, pal, "自定义链接", "bilibili:// 开头的链接，留空清除",
                        customLink, val -> {
                            String trimmed = val.trim();
                            if (!trimmed.isEmpty() && !trimmed.startsWith("bilibili://")) {
                                M3Feedback.snackbar(ctx, "仅支持 bilibili:// 开头", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            prefs.setRoamingCustomLink(trimmed);
                            syncAndRefresh.run();
                        }));

        // ============================================================
        // 2. 搜索与内容解锁
        // ============================================================
        addHeader(ctx, host, pal, "搜索与内容解锁");
        LinearLayout gSearch = createGroup(ctx, host, pal);
        addSwitch(ctx, gSearch, pal, "搜索其它地区番剧", "搜索第 1 页匿名合并港/台/泰漫游番剧结果",
                prefs.isSearchAreaBangumiEnabled(), v -> {
                    prefs.setSearchAreaBangumiEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gSearch, pal);
        addSwitch(ctx, gSearch, pal, "搜索其它地区影视", "搜索第 1 页匿名合并海外影视结果",
                prefs.isSearchAreaMovieEnabled(), v -> {
                    prefs.setSearchAreaMovieEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gSearch, pal);
        addSwitch(ctx, gSearch, pal, "添加港澳台番剧入口", "番剧页新增「港澳台番剧」标签",
                prefs.isAddBangumiEnabled(), v -> {
                    prefs.setAddBangumiEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gSearch, pal);
        addSwitch(ctx, gSearch, pal, "添加其他地区影视入口", "番剧页新增「海外影视」标签",
                prefs.isAddMovieEnabled(), v -> {
                    prefs.setAddMovieEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gSearch, pal);
        addSwitch(ctx, gSearch, pal, "添加港澳台韩综入口", "番剧页新增「港澳台韩综」标签",
                prefs.isAddKoreaEnabled(), v -> {
                    prefs.setAddKoreaEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gSearch, pal);
        addSwitch(ctx, gSearch, pal, "添加泰区动画入口", "番剧页新增「泰区动画」标签",
                prefs.isAddThaiAnimationEnabled(), v -> {
                    prefs.setAddThaiAnimationEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gSearch, pal);
        addSwitch(ctx, gSearch, pal, "添加泰区影视入口", "番剧页新增「泰区影视」标签",
                prefs.isAddThaiMovieEnabled(), v -> {
                    prefs.setAddThaiMovieEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gSearch, pal);
        addSwitch(ctx, gSearch, pal, "净化搜索页面（隐藏热搜）", "隐藏搜索页热搜榜推荐词",
                prefs.isPurifySearchEnabled(), v -> {
                    prefs.setPurifySearchEnabled(v);
                    syncOnly.run();
                });

        // ============================================================
        // 3. 下载与缓存
        // ============================================================
        addHeader(ctx, host, pal, "下载与缓存");
        LinearLayout gDl = createGroup(ctx, host, pal);
        addSwitch(ctx, gDl, pal, "允许下载版权番剧", "视频长按菜单「缓存到本地」允许下载受限番剧",
                prefs.isAllowDownloadEnabled(), v -> {
                    prefs.setAllowDownloadEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gDl, pal);
        addSwitch(ctx, gDl, pal, "解除下载限速 / 漫游取流", "缓存时优先走漫游解析取流（支持分片并发）",
                prefs.isFixDownloadEnabled(), v -> {
                    prefs.setFixDownloadEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gDl, pal);
        addArrow(ctx, gDl, pal, "自定义下载线程数", "Rust 并发 Range 分片数（1–8）",
                prefs.getCustomDownloadThread() + " 线程",
                v -> showSliderDialog(ctx, pal, "自定义下载线程数", 1, 8, 1,
                        prefs.getCustomDownloadThread(), val -> val + " 线程", val -> {
                            prefs.setCustomDownloadThread(val);
                            syncAndRefresh.run();
                        }));
        addDivider(ctx, gDl, pal);
        addArrow(ctx, gDl, pal, "已缓存视频管理 / 导出到相册",
                "将应用私有缓存视频导出至 Movies/BiliRust（MediaStore）",
                "管理", v -> MediaExportHelper.showCachedVideosExportDialog(ctx, pal.isTv));

        // ============================================================
        // 4. UPOS 与 PCDN
        // ============================================================
        addHeader(ctx, host, pal, "UPOS 与 PCDN");
        LinearLayout gUpos = createGroup(ctx, host, pal);
        addArrow(ctx, gUpos, pal, "UPOS 服务器设置", "替换番剧与海外流 CDN 节点主机",
                RoamingConfigLogic.uposDisplayName(prefs.getUposHost()),
                v -> showUposPickerDialog(ctx, pal, prefs, syncAndRefresh));
        addDivider(ctx, gUpos, pal);
        addArrow(ctx, gUpos, pal, "UPOS 服务器测速", "并发测试 20 个官方镜像节点延迟，点选即应用",
                "测速", v -> runUposSpeedTest(ctx, pal, prefs, repo, syncAndRefresh));
        addDivider(ctx, gUpos, pal);
        addSwitch(ctx, gUpos, pal, "应用 UPOS 服务器到所有视频", "含普通投稿视频（跳过不兼容的 mcdn / IP PCDN）",
                prefs.isForceUposEnabled(), v -> {
                    prefs.setForceUposEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gUpos, pal);
        addSwitch(ctx, gUpos, pal, "阻止视频通过 PCDN 加载", "Rust 选流时过滤 szbdyd/mcdn/IP 节点并提权非 PCDN 备用源",
                prefs.isBlockPcdnEnabled(), v -> {
                    prefs.setBlockPcdnEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gUpos, pal);
        addSwitch(ctx, gUpos, pal, "阻止直播通过 PCDN 加载", "直播选流过滤 PCDN 节点，优先官方 gotcha CDN",
                prefs.isBlockPcdnLiveEnabled(), v -> {
                    prefs.setBlockPcdnLiveEnabled(v);
                    syncOnly.run();
                });

        // ============================================================
        // 5. 画质与音质
        // ============================================================
        addHeader(ctx, host, pal, "画质与音质");
        LinearLayout gQual = createGroup(ctx, host, pal);
        addArrow(ctx, gQual, pal, "全屏清晰度（Wi-Fi）", "与默认 Wi-Fi 清晰度共用同一设置源",
                vodQnLabel(prefs.getDefaultWifiQn()),
                v -> showVodQnPicker(ctx, pal, "全屏清晰度（Wi-Fi）", prefs.getDefaultWifiQn(), qn -> {
                    prefs.setDefaultWifiQn(qn);
                    syncAndRefresh.run();
                }));
        addDivider(ctx, gQual, pal);
        addArrow(ctx, gQual, pal, "全屏清晰度（流量）", "移动网络下全屏默认清晰度",
                vodQnLabel(prefs.getFullScreenQualityCell()),
                v -> showVodQnPicker(ctx, pal, "全屏清晰度（流量）", prefs.getFullScreenQualityCell(), qn -> {
                    prefs.setFullScreenQualityCell(qn);
                    syncAndRefresh.run();
                }));
        addDivider(ctx, gQual, pal);
        addArrow(ctx, gQual, pal, "半屏清晰度（Wi-Fi）", "Wi-Fi 下半屏默认清晰度",
                vodQnLabel(prefs.getHalfScreenQualityWifi()),
                v -> showVodQnPicker(ctx, pal, "半屏清晰度（Wi-Fi）", prefs.getHalfScreenQualityWifi(), qn -> {
                    prefs.setHalfScreenQualityWifi(qn);
                    syncAndRefresh.run();
                }));
        addDivider(ctx, gQual, pal);
        addArrow(ctx, gQual, pal, "半屏清晰度（流量）", "移动网络下半屏默认清晰度",
                vodQnLabel(prefs.getHalfScreenQualityCell()),
                v -> showVodQnPicker(ctx, pal, "半屏清晰度（流量）", prefs.getHalfScreenQualityCell(), qn -> {
                    prefs.setHalfScreenQualityCell(qn);
                    syncAndRefresh.run();
                }));
        addDivider(ctx, gQual, pal);
        addArrow(ctx, gQual, pal, "直播清晰度（Wi-Fi）", "与默认直播画质共用同一设置源",
                liveQnLabel(prefs.getLiveQn()),
                v -> showLiveQnPicker(ctx, pal, "直播清晰度（Wi-Fi）", prefs.getLiveQn(), qn -> {
                    prefs.setLiveQn(qn);
                    syncAndRefresh.run();
                }));
        addDivider(ctx, gQual, pal);
        addArrow(ctx, gQual, pal, "直播清晰度（流量）", "移动网络下直播进房画质",
                liveQnLabel(prefs.getLiveQualityCell()),
                v -> showLiveQnPicker(ctx, pal, "直播清晰度（流量）", prefs.getLiveQualityCell(), qn -> {
                    prefs.setLiveQualityCell(qn);
                    syncAndRefresh.run();
                }));
        addDivider(ctx, gQual, pal);
        addSwitch(ctx, gQual, pal, "小窗清晰度跟随全屏清晰度", "悬浮小窗按当前网络使用全屏档位",
                prefs.isMiniFollowFullEnabled(), v -> {
                    prefs.setMiniFollowFullEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gQual, pal);
        addSwitch(ctx, gQual, pal, "禁用免费试看大会员清晰度", "playurl 请求不发送 try_look=1（与无限试用互斥）",
                prefs.isDisableTryWatchVipQualityEnabled(), v -> {
                    prefs.setDisableTryWatchVipQualityEnabled(v);
                    syncAndRefresh.run();
                });
        addDivider(ctx, gQual, pal);
        addSwitch(ctx, gQual, pal, "无限试用会员画质（实验性）",
                "默认关。强制 try_look=1 并在试看中断时尝试续拉；会员档位资格由官方服务端决定，存在账号风控风险",
                prefs.isTrialVipQualityEnabled(), v -> {
                    prefs.setTrialVipQualityEnabled(v);
                    syncAndRefresh.run();
                });
        addDivider(ctx, gQual, pal);
        addSwitch(ctx, gQual, pal, "首选 Hi-Res 无损音轨", "同时存在杜比与 Hi-Res 时优先 Hi-Res FLAC",
                prefs.isPreferLosslessEnabled(), v -> {
                    prefs.setPreferLosslessEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gQual, pal);
        addSwitch(ctx, gQual, pal, "清除不可用音轨", "Rust 过滤空地址或不可播音轨",
                prefs.isClearAudioEnabled(), v -> {
                    prefs.setClearAudioEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gQual, pal);
        addSwitch(ctx, gQual, pal, "记住无损/音轨开关状态", "在本机记住手动切换的音频轨偏好",
                prefs.isRememberLosslessSettingEnabled(), v -> {
                    prefs.setRememberLosslessSettingEnabled(v);
                    syncOnly.run();
                });

        // ============================================================
        // 6. 字幕设置（官方 CC / AI 字幕）
        // ============================================================
        addHeader(ctx, host, pal, "字幕设置");
        LinearLayout gSub = createGroup(ctx, host, pal);
        addSwitch(ctx, gSub, pal, "启用自定义字幕渲染", "使用原生覆盖层渲染官方 CC/AI 字幕（支持繁简转换）",
                prefs.isCustomSubtitleEnabled(), v -> {
                    prefs.setCustomSubtitleEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gSub, pal);
        addSwitch(ctx, gSub, pal, "自动选择中文 / AI 字幕", "打开有字幕视频时优先自动挂载中文或 AI 轨",
                prefs.isAutoSelectAiSubtitleEnabled(), v -> {
                    prefs.setAutoSelectAiSubtitleEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gSub, pal);
        addSwitch(ctx, gSub, pal, "自动生成简中转换轨", "存在繁体字幕时自动生成本地简中转换轨选项",
                prefs.isAutoGenerateSubtitleEnabled(), v -> {
                    prefs.setAutoGenerateSubtitleEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gSub, pal);
        addSwitch(ctx, gSub, pal, "悬浮小窗显示字幕", "应用外悬浮小窗播放时同步渲染当前字幕",
                prefs.isMiniSubtitleEnabled(), v -> {
                    prefs.setMiniSubtitleEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gSub, pal);
        addSwitch(ctx, gSub, pal, "字幕导入与保存", "在字幕菜单启用粘贴导入 BCC/SRT 与导出 .srt",
                prefs.isSubtitleImportSaveEnabled(), v -> {
                    prefs.setSubtitleImportSaveEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gSub, pal);
        addArrow(ctx, gSub, pal, "字幕样式设置",
                "字号 " + prefs.getSubtitleFontSizeSp() + "sp · 描边 " + prefs.getSubtitleStrokeWidthDp()
                        + "dp · 底部偏移 " + prefs.getSubtitleBottomOffsetPercent() + "%（翻译由官方 AI 翻译轨覆盖）",
                "设置", v -> SubtitleSheetHelper.showStyleDialog(ctx, prefs, pal.isTv, syncAndRefresh));

        // ============================================================
        // 7. 弹幕过滤
        // ============================================================
        addHeader(ctx, host, pal, "弹幕过滤");
        LinearLayout gDm = createGroup(ctx, host, pal);
        addArrow(ctx, gDm, pal, "弹幕屏蔽等级", "Rust 弹幕管线按权重过滤低质量弹幕（0 = 关闭）",
                prefs.getDanmakuFilterLevel() + " 级",
                v -> showSliderDialog(ctx, pal, "弹幕屏蔽等级", 0, 10, 1,
                        prefs.getDanmakuFilterLevel(), val -> val == 0 ? "关闭 (0)" : (val + " 级"), val -> {
                            prefs.setDanmakuFilterLevel(val);
                            syncAndRefresh.run();
                        }));
        addDivider(ctx, gDm, pal);
        String dmKw = prefs.getDanmakuBlockKeywordsRaw();
        addArrow(ctx, gDm, pal, "弹幕关键词过滤", "逗号分隔多个屏蔽词，Rust 管线实时过滤",
                dmKw.isEmpty() ? "未设置" : (prefs.getDanmakuBlockKeywords().size() + " 个词"),
                v -> showSingleInputDialog(ctx, pal, "弹幕关键词过滤", "逗号分隔屏蔽词（例如：剧透, 刷屏）",
                        dmKw, val -> {
                            prefs.setDanmakuBlockKeywordsRaw(val);
                            syncAndRefresh.run();
                        }));
        addDivider(ctx, gDm, pal);
        addSwitch(ctx, gDm, pal, "过滤渐变色/彩色弹幕", "将非白色彩色弹幕统一改为白色显示",
                prefs.isDisableVipDmColorfulEnabled(), v -> {
                    prefs.setDisableVipDmColorfulEnabled(v);
                    syncOnly.run();
                });

        // ============================================================
        // 7. 播放增强
        // ============================================================
        addHeader(ctx, host, pal, "播放增强");
        LinearLayout gPlay = createGroup(ctx, host, pal);
        addArrow(ctx, gPlay, pal, "视频默认播放速度", "与播放器倍速设置共用同一真源",
                formatSpeed(prefs.getDefaultSpeed()),
                v -> showSpeedPicker(ctx, pal, "视频默认播放速度",
                        new float[]{0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f},
                        prefs.getDefaultSpeed(), spd -> {
                            prefs.setDefaultSpeed(spd);
                            syncAndRefresh.run();
                        }));
        addDivider(ctx, gPlay, pal);
        addArrow(ctx, gPlay, pal, "长按播放速度", "与右侧长按倍速共用同一真源",
                formatSpeed(prefs.getRightLongPressSpeed()),
                v -> showSpeedPicker(ctx, pal, "长按播放速度",
                        new float[]{1.5f, 2.0f, 2.5f, 3.0f, 4.0f},
                        prefs.getRightLongPressSpeed(), spd -> {
                            prefs.setRightLongPressSpeed(spd);
                            syncAndRefresh.run();
                        }));
        addDivider(ctx, gPlay, pal);
        addSwitch(ctx, gPlay, pal, "记住播放速度变化", "记住手动选择的倍速；关闭则每次使用默认倍速",
                prefs.isRememberPlaybackSpeedEnabled(), v -> {
                    prefs.setRememberPlaybackSpeedEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gPlay, pal);
        addSwitch(ctx, gPlay, pal, "禁用自动连播下一集", "播放结束时不自动切换下一分集",
                prefs.isDisableAutoNextPlayEnabled(), v -> {
                    prefs.setDisableAutoNextPlayEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gPlay, pal);
        addSwitch(ctx, gPlay, pal, "禁用播放器长按加速", "关闭左右半屏长按临时倍速手势",
                prefs.isForbidPlayerLongClickAccelerateEnabled(), v -> {
                    prefs.setForbidPlayerLongClickAccelerateEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gPlay, pal);
        addSwitch(ctx, gPlay, pal, "重定义双指缩放手势", "双指张开切换填充裁切，捏合恢复适应窗口",
                prefs.isScaleToSwitchRatioEnabled(), v -> {
                    prefs.setScaleToSwitchRatioEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gPlay, pal);
        addSwitch(ctx, gPlay, pal, "暂停/结束时释放音频焦点", "暂停后自动让出音频焦点给其他应用",
                prefs.isReleaseAudioFocusEnabled(), v -> {
                    prefs.setReleaseAudioFocusEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gPlay, pal);
        addSwitch(ctx, gPlay, pal, "允许版权番剧小窗播放", "切出时允许番剧进入画中画/悬浮小窗",
                prefs.isAllowMiniPlayEnabled(), v -> {
                    prefs.setAllowMiniPlayEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gPlay, pal);
        addSwitch(ctx, gPlay, pal, "替换竖版视频为常规布局", "竖版视频使用标准横屏容器比例播放",
                prefs.isReplaceStoryVideoEnabled(), v -> {
                    prefs.setReplaceStoryVideoEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gPlay, pal);
        addSwitch(ctx, gPlay, pal, "进入详情自动点赞", "登录且非无痕模式下自动点赞打开的视频",
                prefs.isAutoLikeEnabled(), v -> {
                    prefs.setAutoLikeEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gPlay, pal);
        addSwitch(ctx, gPlay, pal, "显示 AV 号", "视频信息中展示 av 号（av{aid}）",
                prefs.isEnableAvEnabled(), v -> {
                    prefs.setEnableAvEnabled(v);
                    syncOnly.run();
                });

        // ============================================================
        // 8. 内容与评论过滤
        // ============================================================
        addHeader(ctx, host, pal, "内容与评论过滤");
        LinearLayout gFilter = createGroup(ctx, host, pal);
        String homeKw = prefs.getFilterHomeKeywordsRaw();
        addArrow(ctx, gFilter, pal, "首页/热门/搜索关键词过滤", "Rust 过滤含指定词的视频标题或 UP 名",
                homeKw.isEmpty() ? "未设置" : (prefs.getFilterHomeKeywords().size() + " 个词"),
                v -> showSingleInputDialog(ctx, pal, "首页关键词过滤", "逗号分隔关键词",
                        homeKw, val -> {
                            prefs.setFilterHomeKeywordsRaw(val);
                            syncAndRefresh.run();
                        }));
        addDivider(ctx, gFilter, pal);
        addSwitch(ctx, gFilter, pal, "过滤推荐流中的直播卡片", "在推荐/热门/搜索结果过滤直播项",
                prefs.isBlockPopularLiveEnabled(), v -> {
                    prefs.setBlockPopularLiveEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gFilter, pal);
        String cmKw = prefs.getFilterCommentKeywordsRaw();
        addArrow(ctx, gFilter, pal, "评论关键词过滤", "Rust 评论管线过滤含屏蔽词的评论",
                cmKw.isEmpty() ? "未设置" : (prefs.getFilterCommentKeywords().size() + " 个词"),
                v -> showSingleInputDialog(ctx, pal, "评论关键词过滤", "逗号分隔屏蔽词",
                        cmKw, val -> {
                            prefs.setFilterCommentKeywordsRaw(val);
                            syncAndRefresh.run();
                        }));
        addDivider(ctx, gFilter, pal);
        addSwitch(ctx, gFilter, pal, "屏蔽仅「@xxx」评论", "自动隐藏只有 @ 提醒无正文的水评论",
                prefs.isBlockCommentOnlyAtEnabled(), v -> {
                    prefs.setBlockCommentOnlyAtEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gFilter, pal);
        addSwitch(ctx, gFilter, pal, "屏蔽带货商品评论", "隐藏含商品卡片节点的评论",
                prefs.isBlockCommentGoodsEnabled(), v -> {
                    prefs.setBlockCommentGoodsEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gFilter, pal);
        addSwitch(ctx, gFilter, pal, "复制 UID 去掉「UID:」前缀", "UP 主空间复制 UID 时仅复制纯数字",
                prefs.isUidCopyNoPrefixEnabled(), v -> {
                    prefs.setUidCopyNoPrefixEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gFilter, pal);
        addSwitch(ctx, gFilter, pal, "外部链接强制使用系统浏览器", "非 B 站内链交由外部浏览器打开",
                prefs.isForceBrowserEnabled(), v -> {
                    prefs.setForceBrowserEnabled(v);
                    syncOnly.run();
                });

        // ============================================================
        // 9. 空降助手
        // ============================================================
        addHeader(ctx, host, pal, "空降助手");
        LinearLayout gSb = createGroup(ctx, host, pal);
        addSwitch(ctx, gSb, pal, "自动跳过赞助片段", "仅查询当前视频的 skipSegments",
                prefs.isSponsorBlockEnabled() && repo.isSponsorBlockEnabled(), v -> {
                    prefs.setSponsorBlockEnabled(v);
                    repo.setSponsorBlockEnabled(v);
                    syncOnly.run();
                });
        addDivider(ctx, gSb, pal);
        addArrow(ctx, gSb, pal, "空降服务器地址", prefs.getSponsorServer(), "修改",
                v -> showSingleInputDialog(ctx, pal, "空降服务器地址", "必须以 http:// 或 https:// 开头",
                        prefs.getSponsorServer(), val -> {
                            String trimmed = val.trim();
                            if (!trimmed.isEmpty() && !(trimmed.startsWith("http://") || trimmed.startsWith("https://"))) {
                                M3Feedback.snackbar(ctx, "地址必须以 http:// 或 https:// 开头", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            prefs.setSponsorServer(trimmed);
                            repo.setSponsorBlockApi(prefs.getSponsorServer());
                            syncAndRefresh.run();
                        }));

        // ============================================================
        // 10. 配置管理
        // ============================================================
        addHeader(ctx, host, pal, "配置管理");
        LinearLayout gCfg = createGroup(ctx, host, pal);
        addArrow(ctx, gCfg, pal, "导出配置 (JSON)", "不含任何密钥/Cookie/access_key", "导出",
                v -> showExportDialog(ctx, pal, repo));
        addDivider(ctx, gCfg, pal);
        addArrow(ctx, gCfg, pal, "导入配置 (JSON)", "Rust 严格校验并拒绝包含凭据字段的配置", "导入",
                v -> showImportDialog(ctx, pal, prefs, repo, syncAndRefresh));
        addDivider(ctx, gCfg, pal);
        addArrow(ctx, gCfg, pal, "恢复公益默认服务器", "恢复 CN/HK/TW/TH 默认公益源与优先顺序", "恢复",
                v -> new MaterialAlertDialogBuilder(ctx)
                        .setTitle("恢复公益默认")
                        .setMessage("确定将 CN/HK/TW/TH 服务器与地区顺序恢复为公益默认吗？")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("恢复", (di, w) -> {
                            prefs.resetRoamingServersToDefault();
                            prefs.setRoamingPreferredArea("hk");
                            syncAndRefresh.run();
                            M3Feedback.snackbar(ctx, "已恢复默认公益解析服务器", Toast.LENGTH_SHORT).show();
                        }).show());

        View bottomSpacer = new View(ctx);
        host.addView(bottomSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, pal.dp(24)));
    }

    // --------------------------------------------------------- M3 Row Builders

    private static void addHeader(Context ctx, LinearLayout parent, Palette pal, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(pal.accent);
        tv.setTextSize(pal.isTv ? 14f : 12.5f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(pal.dp(pal.isTv ? 6 : 16), pal.dp(16), pal.dp(16), pal.dp(6));
        parent.addView(tv);
    }

    private static LinearLayout createGroup(Context ctx, LinearLayout parent, Palette pal) {
        LinearLayout group = new LinearLayout(ctx);
        group.setOrientation(LinearLayout.VERTICAL);
        if (pal.isTv) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF181A20);
            bg.setCornerRadius(pal.dp(14));
            group.setBackground(bg);
            group.setPadding(pal.dp(6), pal.dp(4), pal.dp(6), pal.dp(4));
        } else {
            group.setBackgroundColor(pal.bgCard);
        }
        parent.addView(group, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return group;
    }

    private static void addDivider(Context ctx, LinearLayout group, Palette pal) {
        View div = new View(ctx);
        div.setBackgroundColor(pal.divider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, pal.dp(0.6f)));
        lp.setMarginStart(pal.dp(16));
        group.addView(div, lp);
    }

    interface BoolCb { void accept(boolean v); }

    private static void addSwitch(Context ctx, LinearLayout group, Palette pal,
                                  String title, String sub, boolean initial, BoolCb onToggle) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(pal.dp(pal.isTv ? 64 : 56));
        row.setPadding(pal.dp(16), pal.dp(10), pal.dp(14), pal.dp(10));
        if (pal.isTv) {
            row.setFocusable(true);
            row.setClickable(true);
            row.setBackgroundResource(R.drawable.bg_tv_pill_focus);
        }

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextColor(pal.textPrimary);
        t.setTextSize(pal.isTv ? 15.5f : 14.5f);
        textCol.addView(t);
        if (sub != null && !sub.isEmpty()) {
            TextView s = new TextView(ctx);
            s.setText(sub);
            s.setTextColor(pal.textMuted);
            s.setTextSize(pal.isTv ? 12.5f : 12f);
            s.setPadding(0, pal.dp(2), 0, 0);
            textCol.addView(s);
        }
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        MaterialSwitch sw = new MaterialSwitch(ctx);
        int[][] states = {{android.R.attr.state_checked}, {}};
        sw.setTrackTintList(new ColorStateList(states,
                new int[]{pal.accent, (pal.textMuted & 0x00FFFFFF) | 0x55000000}));
        sw.setThumbTintList(new ColorStateList(states,
                new int[]{0xFFFFFFFF, pal.isTv ? 0xFFB8BDC4 : 0xFFFFFFFF}));
        if (pal.isTv) {
            sw.setFocusable(false);
            sw.setClickable(false);
        }
        sw.setChecked(initial);
        sw.setContentDescription(title);
        sw.setOnCheckedChangeListener((b, checked) -> onToggle.accept(checked));
        row.setOnClickListener(v -> sw.toggle());
        row.addView(sw);
        group.addView(row);
    }

    private static void addArrow(Context ctx, LinearLayout group, Palette pal,
                                 String title, String sub, String value, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(pal.dp(pal.isTv ? 62 : 54));
        row.setPadding(pal.dp(16), pal.dp(10), pal.dp(12), pal.dp(10));
        if (pal.isTv) {
            row.setFocusable(true);
            row.setClickable(true);
            row.setBackgroundResource(R.drawable.bg_tv_pill_focus);
        }

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextColor(pal.textPrimary);
        t.setTextSize(pal.isTv ? 15.5f : 14.5f);
        textCol.addView(t);
        if (sub != null && !sub.isEmpty()) {
            TextView s = new TextView(ctx);
            s.setText(sub);
            s.setTextColor(pal.textMuted);
            s.setTextSize(pal.isTv ? 12.5f : 12f);
            s.setPadding(0, pal.dp(2), 0, 0);
            textCol.addView(s);
        }
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (value != null && !value.isEmpty()) {
            TextView v = new TextView(ctx);
            v.setText(value);
            v.setTextColor(pal.isTv ? pal.textSecondary : pal.textMuted);
            v.setTextSize(12.5f);
            v.setPadding(pal.dp(8), 0, pal.dp(4), 0);
            row.addView(v);
        }
        ImageView chev = new ImageView(ctx);
        chev.setImageResource(R.drawable.ic_line_chevron_right);
        chev.setColorFilter(pal.textMuted);
        row.addView(chev, new LinearLayout.LayoutParams(pal.dp(18), pal.dp(18)));
        row.setOnClickListener(onClick);
        group.addView(row);
    }

    private static void addAreaChipRow(Context ctx, LinearLayout group, Palette pal,
                                       UiPrefs prefs, Runnable syncOnly) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(pal.dp(16), pal.dp(10), pal.dp(16), pal.dp(10));

        TextView label = new TextView(ctx);
        label.setText("优先解析地区顺序");
        label.setTextColor(pal.textPrimary);
        label.setTextSize(pal.isTv ? 15.5f : 14.5f);
        wrap.addView(label);

        TextView sub = new TextView(ctx);
        sub.setText("点击选中首要尝试地区，其余地区按默认顺序兜底");
        sub.setTextColor(pal.textMuted);
        sub.setTextSize(12f);
        sub.setPadding(0, pal.dp(2), 0, pal.dp(6));
        wrap.addView(sub);

        String[] codes = {"hk", "tw", "th", "cn"};
        String[] labels = {"香港 HK", "台湾 TW", "泰区 TH", "大陆 CN"};
        String pref = prefs.getRoamingPreferredArea();
        int checked = 0;
        for (int i = 0; i < codes.length; i++) {
            if (codes[i].equals(pref)) checked = i;
        }
        ChipGroup cg = M3Chips.choiceGroup(ctx, labels, checked, idx -> {
            prefs.setRoamingPreferredArea(codes[idx]);
            syncOnly.run();
        });
        HorizontalScrollView hsv = new HorizontalScrollView(ctx);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.addView(cg);
        wrap.addView(hsv);
        group.addView(wrap);
    }

    // --------------------------------------------------------- Dialogs

    private static void showServersDialog(Context ctx, Palette pal, UiPrefs prefs,
                                          BiliRepository repo, Runnable onSaved) {
        ScrollView sv = new ScrollView(ctx);
        LinearLayout form = new LinearLayout(ctx);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(pal.dp(20), pal.dp(12), pal.dp(20), pal.dp(4));
        sv.addView(form);

        TextView note = new TextView(ctx);
        note.setText("支持逗号分隔多台服务器，按顺序故障切换。匿名优先，不发 Cookie / buvid。");
        note.setTextColor(pal.textSecondary);
        note.setTextSize(12f);
        note.setPadding(0, 0, 0, pal.dp(8));
        form.addView(note);

        EditText etCn = addLabeledInput(ctx, form, pal, "大陆 (CN)", prefs.getRoamingCnServer());
        EditText etHk = addLabeledInput(ctx, form, pal, "香港 (HK)", prefs.getRoamingHkServer());
        EditText etTw = addLabeledInput(ctx, form, pal, "台湾 (TW)", prefs.getRoamingTwServer());
        EditText etTh = addLabeledInput(ctx, form, pal, "东南亚 (TH)", prefs.getRoamingThServer());

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("自定义解析服务器")
                .setView(sv)
                .setNegativeButton("取消", null)
                .setNeutralButton("恢复公益默认", (d, w) -> {
                    prefs.resetRoamingServersToDefault();
                    onSaved.run();
                    M3Feedback.snackbar(ctx, "已恢复默认公益解析服务器", Toast.LENGTH_SHORT).show();
                })
                .setPositiveButton("保存", (d, w) -> {
                    prefs.setRoamingCnServer(etCn.getText().toString());
                    prefs.setRoamingHkServer(etHk.getText().toString());
                    prefs.setRoamingTwServer(etTw.getText().toString());
                    prefs.setRoamingThServer(etTh.getText().toString());
                    onSaved.run();
                    M3Feedback.snackbar(ctx, "解析服务器已保存", Toast.LENGTH_SHORT).show();
                }).show();
    }

    private static EditText addLabeledInput(Context ctx, LinearLayout form, Palette pal,
                                            String label, String val) {
        EditText et = M3Inputs.editText(ctx);
        et.setText(val);
        et.setSingleLine(true);
        TextInputLayout til = M3Inputs.wrap(ctx, et, label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = pal.dp(8);
        form.addView(til, lp);
        return et;
    }

    interface StrCb { void accept(String val); }

    private static void showSingleInputDialog(Context ctx, Palette pal, String title,
                                              String label, String initial, StrCb cb) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pal.dp(20), pal.dp(12), pal.dp(20), pal.dp(4));
        EditText et = addLabeledInput(ctx, box, pal, label, initial != null ? initial : "");
        new MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setView(box)
                .setNegativeButton("取消", null)
                .setNeutralButton("清空", (d, w) -> cb.accept(""))
                .setPositiveButton("确定", (d, w) -> cb.accept(et.getText().toString()))
                .show();
    }

    interface IntCb { void accept(int val); }
    interface IntLabel { String format(int val); }

    private static void showSliderDialog(Context ctx, Palette pal, String title,
                                         int min, int max, int step, int current,
                                         IntLabel labelFn, IntCb cb) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pal.dp(20), pal.dp(14), pal.dp(20), pal.dp(8));

        final int[] picked = {Math.max(min, Math.min(max, current))};
        TextView valueTv = new TextView(ctx);
        valueTv.setText(labelFn.format(picked[0]));
        valueTv.setTextColor(pal.accent);
        valueTv.setTextSize(16f);
        valueTv.setTypeface(null, Typeface.BOLD);
        valueTv.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(valueTv);

        Slider slider = new Slider(ctx);
        slider.setValueFrom(min);
        slider.setValueTo(max);
        slider.setStepSize(step);
        slider.setValue(picked[0]);
        slider.setFocusable(true);
        slider.addOnChangeListener((s, val, fromUser) -> {
            picked[0] = Math.round(val);
            valueTv.setText(labelFn.format(picked[0]));
        });
        box.addView(slider);

        new MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> cb.accept(picked[0]))
                .show();
    }

    private static void showUposPickerDialog(Context ctx, Palette pal, UiPrefs prefs, Runnable onSaved) {
        String cur = prefs.getUposHost();
        int checked = 0;
        for (int i = 0; i < UPOS_HOSTS.length; i++) {
            if (UPOS_HOSTS[i].equalsIgnoreCase(cur)) {
                checked = i;
                break;
            }
        }
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("选择 UPOS 服务器")
                .setSingleChoiceItems(UPOS_LABELS, checked, (di, which) -> {
                    prefs.setUposHost(UPOS_HOSTS[which]);
                    di.dismiss();
                    onSaved.run();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void showVodQnPicker(Context ctx, Palette pal, String title, int current, IntCb cb) {
        String[] labels = new String[VOD_QNS.length];
        int checked = 6;
        for (int i = 0; i < VOD_QNS.length; i++) {
            labels[i] = vodQnLabel(VOD_QNS[i]);
            if (VOD_QNS[i] == current) checked = i;
        }
        new MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setSingleChoiceItems(labels, checked, (di, which) -> {
                    di.dismiss();
                    cb.accept(VOD_QNS[which]);
                }).show();
    }

    private static void showLiveQnPicker(Context ctx, Palette pal, String title, int current, IntCb cb) {
        String[] labels = new String[LIVE_QNS.length];
        int checked = 0;
        for (int i = 0; i < LIVE_QNS.length; i++) {
            labels[i] = liveQnLabel(LIVE_QNS[i]);
            if (LIVE_QNS[i] == current) checked = i;
        }
        new MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setSingleChoiceItems(labels, checked, (di, which) -> {
                    di.dismiss();
                    cb.accept(LIVE_QNS[which]);
                }).show();
    }

    interface FloatCb { void accept(float v); }

    private static void showSpeedPicker(Context ctx, Palette pal, String title,
                                        float[] vals, float cur, FloatCb cb) {
        String[] labels = new String[vals.length];
        int checked = 0;
        for (int i = 0; i < vals.length; i++) {
            labels[i] = formatSpeed(vals[i]);
            if (Math.abs(vals[i] - cur) < 0.05f) checked = i;
        }
        new MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setSingleChoiceItems(labels, checked, (di, which) -> {
                    di.dismiss();
                    cb.accept(vals[which]);
                }).show();
    }

    private static void runServerSpeedTest(Context ctx, Palette pal, BiliRepository repo) {
        M3Feedback.snackbar(ctx, "正在并发匿名测速…", Toast.LENGTH_SHORT).show();
        repo.testRoamingServers(new BiliRepository.Callback<List<BiliModels.ServerTestResult>>() {
            @Override
            public void onSuccess(List<BiliModels.ServerTestResult> data) {
                StringBuilder sb = new StringBuilder();
                if (data == null || data.isEmpty()) {
                    sb.append("未配置可测速服务器");
                } else {
                    for (BiliModels.ServerTestResult r : data) {
                        sb.append(r.area.toUpperCase(Locale.ROOT))
                                .append(" · ").append(r.server).append(" : ");
                        if (r.ok) {
                            sb.append(r.latencyMs).append(" ms (HTTP ").append(r.statusCode).append(")\n");
                        } else {
                            sb.append("失败 (").append(r.error.isEmpty() ? ("HTTP " + r.statusCode) : r.error).append(")\n");
                        }
                    }
                }
                new MaterialAlertDialogBuilder(ctx)
                        .setTitle("解析服务器测速结果")
                        .setMessage(sb.toString().trim())
                        .setPositiveButton("确定", null)
                        .show();
            }

            @Override
            public void onError(String message) {
                M3Feedback.snackbar(ctx, "测速失败：" + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static void runUposSpeedTest(Context ctx, Palette pal, UiPrefs prefs,
                                         BiliRepository repo, Runnable onSaved) {
        M3Feedback.snackbar(ctx, "正在并发测速 20 个 UPOS 节点…", Toast.LENGTH_SHORT).show();
        repo.testUposServers(new BiliRepository.Callback<List<BiliModels.UposTestResult>>() {
            @Override
            public void onSuccess(List<BiliModels.UposTestResult> data) {
                if (data == null || data.isEmpty()) {
                    M3Feedback.snackbar(ctx, "未返回测速结果", Toast.LENGTH_SHORT).show();
                    return;
                }
                String[] items = new String[data.size()];
                for (int i = 0; i < data.size(); i++) {
                    BiliModels.UposTestResult r = data.get(i);
                    items[i] = r.label + " — " + (r.ok ? (r.latencyMs + " ms") : "不可达");
                }
                new MaterialAlertDialogBuilder(ctx)
                        .setTitle("UPOS 测速结果（点选立即应用）")
                        .setItems(items, (di, which) -> {
                            BiliModels.UposTestResult picked = data.get(which);
                            prefs.setUposHost(picked.host);
                            onSaved.run();
                            M3Feedback.snackbar(ctx, "已切换 UPOS：" + picked.label, Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton("关闭", null)
                        .show();
            }

            @Override
            public void onError(String message) {
                M3Feedback.snackbar(ctx, "UPOS 测速失败：" + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static void showExportDialog(Context ctx, Palette pal, BiliRepository repo) {
        repo.exportRoamingConfig(new BiliRepository.Callback<String>() {
            @Override
            public void onSuccess(String json) {
                ScrollView sv = new ScrollView(ctx);
                LinearLayout box = new LinearLayout(ctx);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding(pal.dp(18), pal.dp(12), pal.dp(18), pal.dp(8));
                sv.addView(box);

                TextView tv = new TextView(ctx);
                tv.setText(json);
                tv.setTextSize(11.5f);
                tv.setTextIsSelectable(true);
                box.addView(tv);

                MaterialButton btnCopy = new MaterialButton(ctx);
                btnCopy.setText("复制到剪贴板");
                btnCopy.setOnClickListener(v -> {
                    ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("bili_roaming_config", json));
                        M3Feedback.snackbar(ctx, "已复制漫游配置 JSON（不含凭据）", Toast.LENGTH_SHORT).show();
                    }
                });
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                bLp.topMargin = pal.dp(12);
                box.addView(btnCopy, bLp);

                new MaterialAlertDialogBuilder(ctx)
                        .setTitle("导出漫游配置")
                        .setView(sv)
                        .setPositiveButton("关闭", null)
                        .show();
            }

            @Override
            public void onError(String message) {
                M3Feedback.snackbar(ctx, "导出失败：" + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static void showImportDialog(Context ctx, Palette pal, UiPrefs prefs,
                                         BiliRepository repo, Runnable onSaved) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pal.dp(20), pal.dp(12), pal.dp(20), pal.dp(4));

        EditText et = M3Inputs.editText(ctx);
        et.setMinLines(4);
        et.setMaxLines(10);
        TextInputLayout til = M3Inputs.wrap(ctx, et, "粘贴漫游配置 JSON（含凭据字段将被拒绝）");
        box.addView(til, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        MaterialButton btnPaste = new MaterialButton(ctx);
        btnPaste.setText("从剪贴板粘贴");
        btnPaste.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence t = cm.getPrimaryClip().getItemAt(0).getText();
                if (t != null) et.setText(t.toString());
            }
        });
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = pal.dp(8);
        box.addView(btnPaste, bLp);

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("导入漫游配置")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("校验并导入", (d, w) -> {
                    String raw = et.getText().toString();
                    repo.importRoamingConfig(raw, new BiliRepository.Callback<String>() {
                        @Override
                        public void onSuccess(String normalized) {
                            prefs.applyRoamingConfigJson(normalized);
                            repo.setSponsorBlockEnabled(prefs.isSponsorBlockEnabled());
                            repo.setSponsorBlockApi(prefs.getSponsorServer());
                            onSaved.run();
                            M3Feedback.snackbar(ctx, "配置已通过校验并导入", Toast.LENGTH_SHORT).show();
                        }

                        @Override
                        public void onError(String message) {
                            M3Feedback.snackbar(ctx, "导入被拒绝：" + message, Toast.LENGTH_LONG).show();
                        }
                    });
                }).show();
    }

    private static String vodQnLabel(int qn) {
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

    private static String liveQnLabel(int qn) {
        if (qn >= 10000) return "原画 (最高)";
        if (qn >= 400) return "蓝光";
        if (qn >= 250) return "超清";
        return "高清";
    }

    private static String formatSpeed(float s) {
        return String.format(Locale.US, "%.2fx", s).replaceAll("\\.?0+x$", "x");
    }
}

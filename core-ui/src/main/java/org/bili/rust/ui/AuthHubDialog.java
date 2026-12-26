package org.bili.rust.ui;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

/**
 * Official Bilibili-inspired Auth Hub & Login Page:
 * - Sakura-pink header with mascot emblem / real circular user avatar
 * - Segmented tabs (Account & SMS Login | Inline Live QR Login) when logged out
 * - Clean account card with Incognito toggle, TV QR authorization, switch account, logout
 * - Fully responsive from 280dp ultra-compact screens up to 4K/8K large displays
 */
public final class AuthHubDialog {
    private AuthHubDialog() {}

    public static void showPhoneTabletAuth(Context ctx, QrLoginDialog.OnLoginSuccess onSuccess) {
        float d = ctx.getResources().getDisplayMetrics().density;
        float widthDp = ctx.getResources().getDisplayMetrics().widthPixels / d;
        boolean ultraCompact = widthDp < 330f;

        BiliRepository repo = BiliRepository.get(ctx);
        BiliModels.AccountSession cur = repo.getSavedSession();
        boolean loggedIn = cur != null && cur.mid > 0 && cur.sessdata != null && !cur.sessdata.isEmpty();
        boolean anon = repo.isIncognito();

        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_dialog_card);
        card.setClipToOutline(true);

        // 1. Official-style Sakura Header Banner
        FrameLayout banner = new FrameLayout(ctx);
        GradientDrawable bannerBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0x26FB7299, 0x0DFB7299});
        bannerBg.setCornerRadii(new float[]{20 * d, 20 * d, 20 * d, 20 * d, 0, 0, 0, 0});
        banner.setBackground(bannerBg);
        int bPad = (int) ((ultraCompact ? 14 : 20) * d);
        banner.setPadding(bPad, (int) ((ultraCompact ? 14 : 18) * d), bPad, (int) ((ultraCompact ? 12 : 16) * d));

        // Top-right close pill
        TextView btnCloseX = new TextView(ctx);
        btnCloseX.setText("×");
        btnCloseX.setTextColor(ThemeHelper.textSecondary(ctx));
        btnCloseX.setTextSize(18f);
        btnCloseX.setGravity(Gravity.CENTER);
        btnCloseX.setBackgroundResource(R.drawable.bg_ghost_pill);
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams((int) (32 * d), (int) (32 * d));
        closeLp.gravity = Gravity.TOP | Gravity.END;
        btnCloseX.setOnClickListener(v -> dialog.dismiss());
        banner.addView(btnCloseX, closeLp);

        LinearLayout headerContent = new LinearLayout(ctx);
        headerContent.setOrientation(LinearLayout.VERTICAL);
        headerContent.setGravity(Gravity.CENTER_HORIZONTAL);

        // Emblem or real user avatar
        int avatarSize = (int) ((ultraCompact ? 46 : 56) * d);
        FrameLayout avatarWrap = new FrameLayout(ctx);
        GradientDrawable emblemBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFFFB7299, 0xFFD81B60});
        emblemBg.setShape(GradientDrawable.OVAL);
        TextView tvEmblem = new TextView(ctx);
        tvEmblem.setBackground(emblemBg);
        tvEmblem.setText(loggedIn && cur.uname != null && !cur.uname.isEmpty() ? cur.uname.substring(0, 1) : "B");
        tvEmblem.setTextColor(Color.WHITE);
        tvEmblem.setTextSize(ultraCompact ? 19f : 23f);
        tvEmblem.setTypeface(null, android.graphics.Typeface.BOLD);
        tvEmblem.setGravity(Gravity.CENTER);
        avatarWrap.addView(tvEmblem, new FrameLayout.LayoutParams(avatarSize, avatarSize));

        if (loggedIn && cur.face != null && !cur.face.isEmpty()) {
            ImageView ivFace = new ImageView(ctx);
            ivFace.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatarWrap.addView(ivFace, new FrameLayout.LayoutParams(avatarSize, avatarSize));
            ImageLoader.loadCircle(ivFace, cur.face);
        }
        headerContent.addView(avatarWrap, new LinearLayout.LayoutParams(avatarSize, avatarSize));

        TextView title = new TextView(ctx);
        title.setText(loggedIn ? cur.uname : "登录哔哩哔哩");
        title.setTextColor(ThemeHelper.textPrimary(ctx));
        title.setTextSize(ultraCompact ? 16f : 18.5f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = (int) (10 * d);
        headerContent.addView(title, tLp);

        TextView sub = new TextView(ctx);
        sub.setText(anon
                ? "无痕浏览中 · 不记录历史，不污染首页推荐"
                : (loggedIn
                        ? "UID " + cur.mid + " · 已同步收藏、动态与高清画质"
                        : "解锁高清画质、实时弹幕互动与关注动态"));
        sub.setTextColor(anon ? 0xFFD81B60 : ThemeHelper.textSecondary(ctx));
        sub.setTextSize(ultraCompact ? 11.5f : 12.5f);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, (int) (4 * d), 0, 0);
        headerContent.addView(sub);

        banner.addView(headerContent, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(banner);

        // Body container inside ScrollView (guarantees 280dp screens never clip)
        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) ((ultraCompact ? 14 : 20) * d);
        body.setPadding(pad, (int) (14 * d), pad, (int) (18 * d));
        scroll.addView(body);
        card.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final boolean[] qrActive = {true};
        final int[] qrPollToken = {0};
        final Handler qrHandler = new Handler(Looper.getMainLooper());
        dialog.setOnDismissListener(di -> {
            qrActive[0] = false;
            qrPollToken[0]++;
            qrHandler.removeCallbacksAndMessages(null);
        });

        if (!loggedIn) {
            buildGuestSegmentedLogin(ctx, body, repo, anon, d, ultraCompact, dialog, onSuccess, qrActive, qrPollToken, qrHandler);
        } else {
            buildLoggedInAccountCard(ctx, body, repo, cur, anon, d, ultraCompact, dialog, onSuccess);
        }

        dialog.setContentView(card);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(
                    DisplaySafeAreaHelper.clampDialogWidth(ctx, 390),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }

    private static void buildGuestSegmentedLogin(
            Context ctx, LinearLayout body, BiliRepository repo, boolean anon,
            float d, boolean ultraCompact, Dialog dialog,
            QrLoginDialog.OnLoginSuccess onSuccess, boolean[] qrActive,
            int[] qrPollToken, Handler handler) {
        // Segmented Tabs: 密码/短信 | 扫码 | Cookie
        LinearLayout tabRow = new LinearLayout(ctx);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable tabTrack = new GradientDrawable();
        tabTrack.setColor(isDark(ctx) ? 0xFF262932 : 0xFFF2F3F7);
        tabTrack.setCornerRadius(12 * d);
        tabRow.setBackground(tabTrack);
        tabRow.setPadding((int) (4 * d), (int) (4 * d), (int) (4 * d), (int) (4 * d));

        TextView tabPass = new TextView(ctx);
        tabPass.setText(ultraCompact ? "密码/短信" : "密码 / 短信");
        tabPass.setGravity(Gravity.CENTER);
        tabPass.setTextSize(ultraCompact ? 12f : 13f);
        tabPass.setPadding(0, (int) (9 * d), 0, (int) (9 * d));

        TextView tabQr = new TextView(ctx);
        tabQr.setText("扫码登录");
        tabQr.setGravity(Gravity.CENTER);
        tabQr.setTextSize(ultraCompact ? 12f : 13f);
        tabQr.setPadding(0, (int) (9 * d), 0, (int) (9 * d));

        TextView tabCookie = new TextView(ctx);
        tabCookie.setText("Cookie");
        tabCookie.setGravity(Gravity.CENTER);
        tabCookie.setTextSize(ultraCompact ? 12f : 13f);
        tabCookie.setPadding(0, (int) (9 * d), 0, (int) (9 * d));

        tabRow.addView(tabPass, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabRow.addView(tabQr, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabRow.addView(tabCookie, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.bottomMargin = (int) (14 * d);
        body.addView(tabRow, trLp);

        // Panel 1: Password / SMS Official WebView Entry
        LinearLayout passPanel = new LinearLayout(ctx);
        passPanel.setOrientation(LinearLayout.VERTICAL);

        TextView passDesc = new TextView(ctx);
        passDesc.setText("直连哔哩哔哩官方安全登录通道，支持手机号短信验证码与账号密码登录，本地绝不保存明文密码。");
        passDesc.setTextColor(ThemeHelper.textSecondary(ctx));
        passDesc.setTextSize(ultraCompact ? 12f : 13f);
        passDesc.setLineSpacing(0f, 1.25f);
        passDesc.setPadding((int) (4 * d), (int) (2 * d), (int) (4 * d), (int) (14 * d));
        passPanel.addView(passDesc);

        addPrimaryPinkBtn(ctx, passPanel, "使用密码 / 手机验证码登录", d, () -> {
            dialog.dismiss();
            showPassportWebLogin(ctx, onSuccess);
        });
        body.addView(passPanel);

        // Panel 2: Inline Live QR Code Panel
        LinearLayout qrPanel = new LinearLayout(ctx);
        qrPanel.setOrientation(LinearLayout.VERTICAL);
        qrPanel.setGravity(Gravity.CENTER_HORIZONTAL);
        qrPanel.setVisibility(View.GONE);

        TextView qrStatus = new TextView(ctx);
        qrStatus.setText("正在获取官方二维码...");
        qrStatus.setTextColor(0xFFD81B60);
        qrStatus.setTextSize(12.5f);
        qrStatus.setTypeface(null, android.graphics.Typeface.BOLD);
        qrPanel.addView(qrStatus);

        int minDim = Math.min(
                ctx.getResources().getDisplayMetrics().widthPixels,
                ctx.getResources().getDisplayMetrics().heightPixels);
        int qrPx = Math.max((int) (136 * d), Math.min((int) (196 * d), (int) (minDim * 0.44f)));
        ImageView qrImg = new ImageView(ctx);
        GradientDrawable qrBox = new GradientDrawable();
        qrBox.setColor(Color.WHITE);
        qrBox.setCornerRadius(14 * d);
        qrBox.setStroke((int) Math.max(1, d), 0x22000000);
        qrImg.setBackground(qrBox);
        qrImg.setPadding((int) (10 * d), (int) (10 * d), (int) (10 * d), (int) (10 * d));
        qrImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(qrPx, qrPx);
        qLp.topMargin = (int) (10 * d);
        qLp.bottomMargin = (int) (10 * d);
        qrPanel.addView(qrImg, qLp);

        LinearLayout qrBtns = new LinearLayout(ctx);
        qrBtns.setOrientation(LinearLayout.HORIZONTAL);
        final String[] currentUrl = {""};
        final boolean[] qrLoaded = {false};
        Runnable[] loadQrRef = new Runnable[1];
        loadQrRef[0] = () -> {
            if (!dialog.isShowing()) return;
            qrActive[0] = true;
            final int myToken = ++qrPollToken[0];
            handler.removeCallbacksAndMessages(null);
            qrStatus.setText("正在获取官方二维码...");
            repo.qrGenerate(new BiliRepository.Callback<BiliModels.QrCodeInfo>() {
                @Override
                public void onSuccess(BiliModels.QrCodeInfo qr) {
                    if (!qrActive[0] || !dialog.isShowing() || qrPollToken[0] != myToken) return;
                    currentUrl[0] = qr.url;
                    qrStatus.setText("请使用哔哩哔哩手机端扫码");
                    repo.qrRenderMatrix(qr.url, new BiliRepository.Callback<BiliModels.QrMatrix>() {
                        @Override
                        public void onSuccess(BiliModels.QrMatrix m) {
                            if (!qrActive[0] || !dialog.isShowing() || qrPollToken[0] != myToken || m == null || m.size <= 0) return;
                            Bitmap bmp = QrLoginDialog.renderQrBitmap(m);
                            if (bmp != null) qrImg.setImageBitmap(bmp);
                        }
                        @Override public void onError(String message) {}
                    });
                    QrLoginDialog.pollLoop(repo, handler, qr.qrcodeKey, qrStatus, qrActive, qrPollToken, myToken, dialog, onSuccess);
                }
                @Override
                public void onError(String message) {
                    if (qrActive[0] && dialog.isShowing() && qrPollToken[0] == myToken) {
                        qrStatus.setText("获取失败，点击刷新重试");
                    }
                }
            });
        };

        TextView btnCopy = makeOutlineChip(ctx, "复制链接", d);
        btnCopy.setOnClickListener(v -> {
            if (!currentUrl[0].isEmpty()) {
                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("BiliLogin", currentUrl[0]));
                    Toast.makeText(ctx, "已复制登录链接", Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cLp.setMarginEnd((int) (8 * d));
        qrBtns.addView(btnCopy, cLp);

        TextView btnRefresh = makeOutlineChip(ctx, "刷新二维码", d);
        btnRefresh.setOnClickListener(v -> loadQrRef[0].run());
        qrBtns.addView(btnRefresh, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        qrPanel.addView(qrBtns, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        body.addView(qrPanel);

        // Panel 3: Direct Cookie Login Panel
        LinearLayout cookiePanel = new LinearLayout(ctx);
        cookiePanel.setOrientation(LinearLayout.VERTICAL);
        cookiePanel.setVisibility(View.GONE);

        TextView ckHint = new TextView(ctx);
        ckHint.setText("粘贴浏览器或抓包获取的 Cookie（需包含 SESSDATA、bili_jct、DedeUserID）：");
        ckHint.setTextColor(ThemeHelper.textSecondary(ctx));
        ckHint.setTextSize(ultraCompact ? 11.5f : 12.5f);
        ckHint.setPadding(0, 0, 0, (int) (8 * d));
        cookiePanel.addView(ckHint);

        EditText etCookie = new EditText(ctx);
        etCookie.setHint("SESSDATA=...; bili_jct=...; DedeUserID=...");
        etCookie.setMinLines(3);
        etCookie.setMaxLines(5);
        etCookie.setTextSize(12.5f);
        etCookie.setTextColor(ThemeHelper.textPrimary(ctx));
        etCookie.setHintTextColor(ThemeHelper.textSecondary(ctx));
        etCookie.setBackgroundResource(R.drawable.bg_search_pill);
        etCookie.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
        LinearLayout.LayoutParams ckLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ckLp.bottomMargin = (int) (12 * d);
        cookiePanel.addView(etCookie, ckLp);

        addPrimaryPinkBtn(ctx, cookiePanel, "验证并登录 Cookie", d, () -> {
            String raw = etCookie.getText().toString().trim();
            String sess = extractCookie(raw, "SESSDATA");
            String jct = extractCookie(raw, "bili_jct");
            String uid = extractCookie(raw, "DedeUserID");
            if (sess.isEmpty()) {
                Toast.makeText(ctx, "未识别到 SESSDATA，请检查粘贴内容", Toast.LENGTH_SHORT).show();
                return;
            }
            repo.loginWithCookies(sess, jct, uid, new BiliRepository.Callback<BiliModels.AccountSession>() {
                @Override
                public void onSuccess(BiliModels.AccountSession data) {
                    Toast.makeText(ctx, "登录成功：" + (data.uname != null && !data.uname.isEmpty() ? data.uname : "已同步"), Toast.LENGTH_SHORT).show();
                    if (onSuccess != null) onSuccess.onSuccess(data);
                    if (dialog.isShowing()) dialog.dismiss();
                }
                @Override
                public void onError(String message) {
                    Toast.makeText(ctx, "Cookie 校验失败：" + message, Toast.LENGTH_SHORT).show();
                }
            });
        });
        body.addView(cookiePanel);

        // Divider + Incognito Mode Switch Row
        View div = new View(ctx);
        div.setBackgroundColor(isDark(ctx) ? 0xFF2B2E36 : 0xFFEBEDF2);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) Math.max(1, d));
        dLp.topMargin = (int) (14 * d);
        dLp.bottomMargin = (int) (12 * d);
        body.addView(div, dLp);

        addSecondaryBtn(ctx, body, anon ? "退出无痕浏览（恢复个性化推荐）" : "先开启无痕浏览（不登录不污染推荐）", anon, d, () -> {
            boolean next = !anon;
            repo.setIncognito(next);
            Toast.makeText(ctx, next ? "已开启无痕浏览" : "已退出无痕浏览", Toast.LENGTH_SHORT).show();
            if (onSuccess != null) onSuccess.onSuccess(new BiliModels.AccountSession());
            dialog.dismiss();
        });

        TextView foot = new TextView(ctx);
        foot.setText("遵循官方登录鉴权协议 · 开源透明 · 不收集任何隐私");
        foot.setTextColor(ThemeHelper.textSecondary(ctx));
        foot.setTextSize(11f);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, (int) (6 * d), 0, 0);
        body.addView(foot);

        Runnable styleTabs = () -> {
            int active = passPanel.getVisibility() == View.VISIBLE ? 0
                    : (qrPanel.getVisibility() == View.VISIBLE ? 1 : 2);
            TextView[] tabs = {tabPass, tabQr, tabCookie};
            for (int i = 0; i < tabs.length; i++) {
                boolean isAct = (i == active);
                if (isAct) {
                    GradientDrawable activeBg = new GradientDrawable();
                    activeBg.setColor(isDark(ctx) ? 0xFF343844 : Color.WHITE);
                    activeBg.setCornerRadius(9 * d);
                    tabs[i].setBackground(activeBg);
                } else {
                    tabs[i].setBackground(null);
                }
                tabs[i].setTextColor(isAct ? 0xFFD81B60 : ThemeHelper.textSecondary(ctx));
                tabs[i].setTypeface(null, isAct ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            }
        };

        tabPass.setOnClickListener(v -> {
            passPanel.setVisibility(View.VISIBLE);
            qrPanel.setVisibility(View.GONE);
            cookiePanel.setVisibility(View.GONE);
            styleTabs.run();
        });
        tabQr.setOnClickListener(v -> {
            passPanel.setVisibility(View.GONE);
            qrPanel.setVisibility(View.VISIBLE);
            cookiePanel.setVisibility(View.GONE);
            styleTabs.run();
            if (!qrLoaded[0]) {
                qrLoaded[0] = true;
                loadQrRef[0].run();
            }
        });
        tabCookie.setOnClickListener(v -> {
            passPanel.setVisibility(View.GONE);
            qrPanel.setVisibility(View.GONE);
            cookiePanel.setVisibility(View.VISIBLE);
            styleTabs.run();
        });
        styleTabs.run();
    }

    private static void buildLoggedInAccountCard(
            Context ctx, LinearLayout body, BiliRepository repo, BiliModels.AccountSession cur,
            boolean anon, float d, boolean ultraCompact, Dialog dialog, QrLoginDialog.OnLoginSuccess onSuccess) {
        addSecondaryBtn(ctx, body, anon ? "退出无痕浏览（恢复账号推荐）" : "开启无痕浏览（mid=0 不污染推荐）", anon, d, () -> {
            boolean next = !anon;
            repo.setIncognito(next);
            Toast.makeText(ctx, next ? "已开启无痕浏览" : "已退出无痕浏览", Toast.LENGTH_SHORT).show();
            if (onSuccess != null) onSuccess.onSuccess(cur);
            dialog.dismiss();
        });

        addPrimaryPinkBtn(ctx, body, "授权客厅电视端（BiliRust TV）登录", d, () -> {
            dialog.dismiss();
            showConfirmOtherQrDialog(ctx);
        });

        addSecondaryBtn(ctx, body, "切换其他账号（密码 / 短信）", false, d, () -> {
            dialog.dismiss();
            showPassportWebLogin(ctx, onSuccess);
        });

        addSecondaryBtn(ctx, body, "扫码切换账号", false, d, () -> {
            dialog.dismiss();
            QrLoginDialog.show(ctx, onSuccess);
        });

        addSecondaryBtn(ctx, body, "退出当前账号", false, d, () -> {
            new android.app.AlertDialog.Builder(ctx)
                    .setTitle("退出登录")
                    .setMessage("确定要退出当前账号吗？退出后需重新登录。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("确定退出", (di, w) -> {
                        repo.clearSession();
                        Toast.makeText(ctx, "已退出登录", Toast.LENGTH_SHORT).show();
                        if (onSuccess != null) onSuccess.onSuccess(new BiliModels.AccountSession());
                        dialog.dismiss();
                    }).show();
        });
    }

    @SuppressLint("SetJavaScriptEnabled")
    public static void showPassportWebLogin(Context ctx, QrLoginDialog.OnLoginSuccess onSuccess) {
        float d = ctx.getResources().getDisplayMetrics().density;
        BiliRepository repo = BiliRepository.get(ctx);

        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_dialog_card);

        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding((int) (16 * d), (int) (12 * d), (int) (12 * d), (int) (10 * d));
        TextView tv = new TextView(ctx);
        tv.setText("哔哩哔哩官方安全登录");
        tv.setTextColor(ThemeHelper.textPrimary(ctx));
        tv.setTextSize(14.5f);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        bar.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView close = new TextView(ctx);
        close.setText("关闭");
        close.setTextColor(ThemeHelper.textPrimary(ctx));
        close.setBackgroundResource(R.drawable.bg_ghost_pill);
        close.setPadding((int) (12 * d), (int) (6 * d), (int) (12 * d), (int) (6 * d));
        close.setOnClickListener(v -> dialog.dismiss());
        bar.addView(close);
        root.addView(bar);

        WebView wv = new WebView(ctx);
        WebSettings ws = wv.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setUserAgentString("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36");

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(wv, true);

        final boolean[] synced = {false};
        wv.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                trySyncCookies(cm, repo, synced, dialog, ctx, onSuccess);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                trySyncCookies(cm, repo, synced, dialog, ctx, onSuccess);
                return false;
            }
        });
        wv.loadUrl("https://passport.bilibili.com/h5-app/passport/login");
        root.addView(wv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        dialog.setOnDismissListener(di -> {
            try {
                wv.stopLoading();
                wv.setWebViewClient(new WebViewClient());
                root.removeView(wv);
                wv.removeAllViews();
                wv.destroy();
            } catch (Throwable ignored) {}
        });
        dialog.setContentView(root);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(
                    DisplaySafeAreaHelper.clampDialogWidth(ctx, 540),
                    DisplaySafeAreaHelper.clampDialogHeight(ctx, 720));
        }
        dialog.show();
    }

    private static void trySyncCookies(
            CookieManager cm, BiliRepository repo, boolean[] synced,
            Dialog dialog, Context ctx, QrLoginDialog.OnLoginSuccess onSuccess) {
        if (synced[0]) return;
        String raw = cm.getCookie("https://www.bilibili.com");
        if (raw == null || !raw.contains("SESSDATA=")) {
            raw = cm.getCookie("https://passport.bilibili.com");
        }
        if (raw == null || !raw.contains("SESSDATA=")) return;

        String sessdata = extractCookie(raw, "SESSDATA");
        String jct = extractCookie(raw, "bili_jct");
        String uid = extractCookie(raw, "DedeUserID");
        if (sessdata.isEmpty()) return;

        synced[0] = true;
        repo.loginWithCookies(sessdata, jct, uid, new BiliRepository.Callback<BiliModels.AccountSession>() {
            @Override
            public void onSuccess(BiliModels.AccountSession data) {
                Toast.makeText(ctx, "登录成功：" + data.uname, Toast.LENGTH_SHORT).show();
                if (onSuccess != null) onSuccess.onSuccess(data);
                if (dialog.isShowing()) dialog.dismiss();
            }
            @Override
            public void onError(String message) {
                synced[0] = false;
                if (dialog.isShowing()) {
                    Toast.makeText(ctx, "同步登录态失败: " + message, Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    public static void showConfirmOtherQrDialog(Context ctx) {
        float d = ctx.getResources().getDisplayMetrics().density;
        BiliRepository repo = BiliRepository.get(ctx);
        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_dialog_card);
        int pad = (int) (20 * d);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(ctx);
        title.setText("授权电视端登录");
        title.setTextColor(ThemeHelper.textPrimary(ctx));
        title.setTextSize(16f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(title);

        TextView hint = new TextView(ctx);
        hint.setText("在电视端点击「复制链接」后粘贴到此处，即可一键确认登录：");
        hint.setTextColor(ThemeHelper.textSecondary(ctx));
        hint.setTextSize(12.5f);
        hint.setPadding(0, (int) (6 * d), 0, (int) (12 * d));
        root.addView(hint);

        EditText et = new EditText(ctx);
        et.setHint("粘贴登录链接");
        et.setBackgroundResource(R.drawable.bg_search_pill);
        et.setTextColor(ThemeHelper.textPrimary(ctx));
        et.setHintTextColor(0xFF71717A);
        et.setTextSize(12.5f);
        et.setPadding((int) (14 * d), (int) (10 * d), (int) (14 * d), (int) (10 * d));
        root.addView(et);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = (int) (14 * d);
        root.addView(row, rp);

        TextView cancel = makeOutlineChip(ctx, "取消", d);
        cancel.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p1.setMarginEnd((int) (8 * d));
        row.addView(cancel, p1);

        TextView ok = new TextView(ctx);
        ok.setText("确认授权登录");
        ok.setTextColor(Color.WHITE);
        ok.setTypeface(null, android.graphics.Typeface.BOLD);
        ok.setGravity(Gravity.CENTER);
        GradientDrawable pinkBtn = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFFFB7299, 0xFFD81B60});
        pinkBtn.setCornerRadius(999 * d);
        ok.setBackground(pinkBtn);
        ok.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
        ok.setOnClickListener(v -> {
            String input = et.getText().toString().trim();
            if (input.isEmpty()) return;
            repo.confirmQrLogin(input, new BiliRepository.Callback<String>() {
                @Override
                public void onSuccess(String data) {
                    Toast.makeText(ctx, data, Toast.LENGTH_LONG).show();
                    if (dialog.isShowing()) dialog.dismiss();
                }
                @Override public void onError(String message) { Toast.makeText(ctx, "授权失败: " + message, Toast.LENGTH_LONG).show(); }
            });
        });
        row.addView(ok, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        dialog.setContentView(root);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(
                    DisplaySafeAreaHelper.clampDialogWidth(ctx, 360),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }

    private static void addPrimaryPinkBtn(Context ctx, LinearLayout root, String label, float d, Runnable onClick) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(14f);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight((int) (46 * d));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFFFB7299, 0xFFD81B60});
        bg.setCornerRadius(999 * d);
        tv.setBackground(bg);
        tv.setPadding((int) (16 * d), (int) (11 * d), (int) (16 * d), (int) (11 * d));
        tv.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = (int) (10 * d);
        root.addView(tv, lp);
    }

    private static void addSecondaryBtn(Context ctx, LinearLayout root, String label, boolean accent, float d, Runnable onClick) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(accent ? 0xFFD81B60 : ThemeHelper.textPrimary(ctx));
        tv.setTextSize(13f);
        tv.setTypeface(null, accent ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight((int) (44 * d));
        tv.setBackgroundResource(accent ? R.drawable.bg_ghost_pill_active : R.drawable.bg_ghost_pill);
        tv.setPadding((int) (14 * d), (int) (10 * d), (int) (14 * d), (int) (10 * d));
        tv.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = (int) (8 * d);
        root.addView(tv, lp);
    }

    private static TextView makeOutlineChip(Context ctx, String label, float d) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(ThemeHelper.textPrimary(ctx));
        tv.setTextSize(12.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setBackgroundResource(R.drawable.bg_ghost_pill);
        tv.setPadding((int) (10 * d), (int) (10 * d), (int) (10 * d), (int) (10 * d));
        return tv;
    }

    private static boolean isDark(Context ctx) {
        return (ctx.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    private static String extractCookie(String cookieStr, String key) {
        String prefix = key + "=";
        for (String part : cookieStr.split(";")) {
            String p = part.trim();
            if (p.startsWith(prefix)) {
                return p.substring(prefix.length()).trim();
            }
        }
        return "";
    }
}

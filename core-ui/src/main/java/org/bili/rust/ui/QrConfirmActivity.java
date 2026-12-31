package org.bili.rust.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;

import org.bili.rust.bridge.AuthDiagnostics;
import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

/**
 * 扫码授权确认页（独立全屏页，基于 d475601 布局 + 6e81c9d 成功自动关闭）：
 * 顶栏返回+标题、中部品牌 logo、真实账号卡（头像/昵称/UID/切换账号）、
 * 全宽粉色胶囊确认按钮。直连成功版单入口 confirmQrLogin（无环境选择弹窗）。
 * 成功后自动关闭并通知扫一扫页一并关闭；失败留在页内展示原因并支持重试或重新登录。
 */
public final class QrConfirmActivity extends AppCompatActivity {
    private static final String EXTRA_QR = "qr_input";
    public static final int RESULT_AUTHORIZED = 1;
    private static final long AUTO_CLOSE_DELAY_MS = 700L;
    static final String MSG_NEED_LOCAL_LOGIN =
            "本机账号未登录或登录已失效，请先登录本机再扫码授权";
    static final String MSG_QR_EXPIRED =
            "二维码已失效，请刷新对方二维码后重新扫码";

    public static void launch(Context ctx, String qrInput) {
        Intent i = intent(ctx, qrInput);
        if (!(ctx instanceof android.app.Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(i);
    }

    public static Intent intent(Context ctx, String qrInput) {
        Intent i = new Intent(ctx, QrConfirmActivity.class);
        i.putExtra(EXTRA_QR, qrInput);
        return i;
    }

    static boolean isSessionReady(BiliModels.AccountSession s) {
        return s != null
                && s.mid > 0
                && s.sessdata != null && !s.sessdata.isEmpty()
                && s.biliJct != null && !s.biliJct.isEmpty();
    }

    static boolean isAuthCodeInput(String input) {
        if (input == null || input.isEmpty()) return false;
        int q = input.indexOf('?');
        String query = q >= 0 ? input.substring(q + 1) : input;
        for (String pair : query.split("&")) {
            if (pair.startsWith("auth_code=") && pair.length() > "auth_code=".length()) {
                return true;
            }
        }
        return false;
    }

    static boolean isNotLoggedInError(String message) {
        return AuthDiagnostics.isNotLoggedInError(message);
    }

    static String formatConfirmError(String message) {
        if (isNotLoggedInError(message)) {
            return MSG_NEED_LOCAL_LOGIN;
        }
        if ("86038".equals(AuthDiagnostics.extractErrorCode(message))
                || (message != null && message.contains("二维码已失效"))) {
            return MSG_QR_EXPIRED;
        }
        if (message == null || message.trim().isEmpty()) {
            return "未知错误，请稍后重试";
        }
        String trimmed = message.trim();
        if ("redacted".equals(AuthDiagnostics.safeReason(trimmed))) {
            String code = AuthDiagnostics.extractErrorCode(trimmed);
            return "none".equals(code) ? "授权请求失败，请稍后重试" : "授权请求失败（错误码 " + code + "）";
        }
        return trimmed;
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private String qrInput = "";
    private boolean authCodePath;
    private boolean busy;
    private boolean done;
    private boolean needsRelogin;

    private ImageView avatar;
    private TextView nameTv;
    private TextView uidTv;
    private TextView switchTv;
    private TextView confirmBtn;
    private TextView statusTv;
    private ProgressBar spinner;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applySavedTheme(this);
        super.onCreate(savedInstanceState);
        MotionHelper.applyActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        qrInput = getIntent().getStringExtra(EXTRA_QR);
        if (qrInput == null) qrInput = "";
        authCodePath = isAuthCodeInput(qrInput);

        int textPrimary = ThemeHelper.textPrimary(this);
        int textSecondary = ThemeHelper.textSecondary(this);
        int pink = ContextCompat.getColor(this, R.color.bili_pink_brand);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ContextCompat.getColor(this, R.color.yt_surface_root));

        // 顶栏：返回 + 居中标题 + 分隔线
        FrameLayout top = new FrameLayout(this);
        top.setPadding(dp(4), dp(8), dp(4), dp(6));
        DisplaySafeAreaHelper.applySafePadding(top, true, true, true, false);
        ImageView back = IconHelper.iconButton(this, R.drawable.ic_line_chevron_left,
                textPrimary, 26, 10, "返回");
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        top.addView(back, new FrameLayout.LayoutParams(
                dp(48), dp(48), Gravity.START | Gravity.CENTER_VERTICAL));
        TextView title = tv("哔哩哔哩扫码登录", 17f, textPrimary, false);
        title.setGravity(Gravity.CENTER);
        top.addView(title, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48), Gravity.CENTER));
        root.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(divider());

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        wideContent = content;
        DisplaySafeAreaHelper.applySafePadding(content, true, false, true, true);

        // 中部 logo：粉色圆角块 + 白字，下方「哔哩哔哩」
        FrameLayout logo = new FrameLayout(this);
        GradientDrawable logoBg = new GradientDrawable();
        logoBg.setColor(pink);
        logoBg.setCornerRadius(dp(20));
        logo.setBackground(logoBg);
        TextView logoText = tv("bilibili", 21f, Color.WHITE, true);
        logoText.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC));
        logoText.setGravity(Gravity.CENTER);
        logo.addView(logoText, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(88), dp(88));
        logoLp.gravity = Gravity.CENTER_HORIZONTAL;
        logoLp.topMargin = dp(56);
        content.addView(logo, logoLp);
        TextView brand = tv("哔哩哔哩", 15f, textSecondary, false);
        brand.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams brandLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brandLp.topMargin = dp(14);
        content.addView(brand, brandLp);

        // 账号卡：真实登录态头像/昵称/UID + 切换账号/去登录
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(ContextCompat.getColor(this, R.color.cinema_surface_2));
        cardBg.setCornerRadius(dp(12));
        card.setBackground(cardBg);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        avatar = new ImageView(this);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        card.addView(avatar, new LinearLayout.LayoutParams(dp(50), dp(50)));
        LinearLayout who = new LinearLayout(this);
        who.setOrientation(LinearLayout.VERTICAL);
        who.setPadding(dp(14), 0, dp(8), 0);
        nameTv = tv("", 16f, textPrimary, false);
        uidTv = tv("", 13.5f, ThemeHelper.textTertiary(this), false);
        uidTv.setPadding(0, dp(3), 0, 0);
        who.addView(nameTv);
        who.addView(uidTv);
        card.addView(who, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        switchTv = tv("切换账号", 15f, pink, false);
        switchTv.setPadding(dp(10), dp(12), dp(2), dp(12));
        switchTv.setClickable(true);
        switchTv.setOnClickListener(v -> openLogin());
        card.addView(switchTv);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.setMargins(dp(24), dp(44), dp(24), 0);
        content.addView(card, cardLp);

        // 全宽粉色胶囊确认按钮
        confirmBtn = tv("确认登录", 16.5f, Color.WHITE, false);
        confirmBtn.setGravity(Gravity.CENTER);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(pink);
        btnBg.setCornerRadius(dp(999));
        confirmBtn.setBackground(btnBg);
        confirmBtn.setClickable(true);
        confirmBtn.setOnClickListener(v -> onConfirmTap());
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
        btnLp.setMargins(dp(24), dp(28), dp(24), 0);
        content.addView(confirmBtn, btnLp);

        statusTv = tv("", 14f, textSecondary, false);
        statusTv.setGravity(Gravity.CENTER);
        statusTv.setLineSpacing(0f, 1.25f);
        statusTv.setPadding(dp(24), dp(18), dp(24), dp(24));
        content.addView(statusTv);

        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        FrameLayout wrap = new FrameLayout(this);
        wrap.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        spinner = new ProgressBar(this);
        spinner.setVisibility(View.GONE);
        wrap.addView(spinner, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER));
        setContentView(wrap);
        applyWideLayout();

        boolean ready = loggedIn();
        AuthDiagnostics.logConfirmEnter(ready, authCodePath);
        refreshAccountCard();
        if (!ready) {
            statusTv.setTextColor(ThemeHelper.textSecondary(this));
            statusTv.setText("请先登录本机账号后再扫码授权其他设备");
        }
    }

    private void applyWideLayout() {
        WideLayoutHelper.applyCenteredMaxWidth(wideContent, LandscapeLayoutLogic.QR_CARD_MAX_DP, 0);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyWideLayout();
    }

    private View wideContent;

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private BiliModels.AccountSession session() {
        return BiliRepository.get(this).getSavedSession();
    }

    private boolean loggedIn() {
        return isSessionReady(session());
    }

    private void refreshAccountCard() {
        BiliModels.AccountSession s = session();
        boolean ready = isSessionReady(s);
        if (ready && !needsRelogin) {
            nameTv.setText(s.uname == null || s.uname.isEmpty() ? "已登录账号" : s.uname);
            uidTv.setText("UID: " + s.mid);
            if (s.face != null && !s.face.isEmpty()) {
                ImageLoader.loadCircle(avatar, s.face);
            } else {
                avatar.setImageDrawable(null);
            }
            switchTv.setText("切换账号");
            confirmBtn.setText(done ? "授权成功" : "确认登录");
        } else if (ready) {
            nameTv.setText(s.uname == null || s.uname.isEmpty() ? "当前账号" : s.uname);
            uidTv.setText("登录已失效，请重新登录");
            if (s.face != null && !s.face.isEmpty()) {
                ImageLoader.loadCircle(avatar, s.face);
            } else {
                avatar.setImageDrawable(null);
            }
            switchTv.setText("重新登录");
            confirmBtn.setText("先登录本机账号");
        } else {
            avatar.setImageDrawable(null);
            nameTv.setText("未登录");
            uidTv.setText("请先在本机登录账号");
            switchTv.setText("去登录");
            confirmBtn.setText("先登录本机账号");
        }
    }

    private void openLogin() {
        if (busy || done) return;
        AuthHubDialog.showPhoneAuth(this, ns -> {
            if (isFinishing() || isDestroyed()) return;
            if (loggedIn()) {
                needsRelogin = false;
                statusTv.setTextColor(ThemeHelper.textSecondary(this));
                statusTv.setText("本机账号已登录，点击「确认登录」授权对方设备");
            }
            refreshAccountCard();
        });
    }

    private void onConfirmTap() {
        if (busy) return;
        if (done) {
            finish();
            return;
        }
        if (!loggedIn() || needsRelogin) {
            AuthDiagnostics.logConfirmTap(false, authCodePath);
            statusTv.setTextColor(ThemeHelper.textSecondary(this));
            statusTv.setText("请先登录本机账号后再扫码授权其他设备");
            openLogin();
            return;
        }
        AuthDiagnostics.logConfirmTap(true, authCodePath);
        authorize();
    }

    private void authorize() {
        if (qrInput == null || qrInput.trim().isEmpty()) {
            statusTv.setTextColor(0xFFE5484D);
            statusTv.setText("无效的二维码内容，请返回重新扫码");
            return;
        }
        busy = true;
        spinner.setVisibility(View.VISIBLE);
        confirmBtn.setEnabled(false);
        confirmBtn.setText("正在确认…");
        confirmBtn.setAlpha(0.65f);
        statusTv.setTextColor(ThemeHelper.textSecondary(this));
        statusTv.setText("正在授权对方设备登录…");
        BiliRepository.get(this).confirmQrLogin(qrInput,
                new BiliRepository.Callback<String>() {
                    @Override
                    public void onSuccess(String data) {
                        AuthDiagnostics.logAuthorizeResult(true, authCodePath, false, null);
                        if (isFinishing() || isDestroyed()) return;
                        busy = false;
                        done = true;
                        needsRelogin = false;
                        spinner.setVisibility(View.GONE);
                        confirmBtn.setAlpha(1f);
                        confirmBtn.setText("授权成功");
                        confirmBtn.setEnabled(false);
                        statusTv.setTextColor(ThemeHelper.textSecondary(QrConfirmActivity.this));
                        statusTv.setText(data == null || data.isEmpty()
                                ? "已成功授权对方设备登录" : data);
                        setResult(RESULT_AUTHORIZED);
                        mainHandler.postDelayed(() -> {
                            if (!isFinishing() && !isDestroyed()) {
                                finish();
                            }
                        }, AUTO_CLOSE_DELAY_MS);
                    }

                    @Override
                    public void onError(String message) {
                        AuthDiagnostics.logAuthorizeResult(false, authCodePath, false, message);
                        if (isFinishing() || isDestroyed()) return;
                        busy = false;
                        spinner.setVisibility(View.GONE);
                        confirmBtn.setAlpha(1f);
                        confirmBtn.setEnabled(true);
                        statusTv.setTextColor(0xFFE5484D);
                        if (isNotLoggedInError(message)) {
                            needsRelogin = true;
                            statusTv.setText(formatConfirmError(message));
                            refreshAccountCard();
                        } else {
                            statusTv.setText("授权失败：" + formatConfirmError(message)
                                    + "\n可点「确认登录」重试，或返回重新扫码");
                            confirmBtn.setText("确认登录");
                        }
                    }
                });
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(ContextCompat.getColor(this, R.color.cinema_divider));
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.6f))));
        return v;
    }

    private TextView tv(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void finish() {
        super.finish();
        MotionHelper.finishWithSlide(this);
    }
}

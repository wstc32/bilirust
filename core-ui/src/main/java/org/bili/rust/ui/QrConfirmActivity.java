package org.bili.rust.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;

import org.bili.rust.bridge.AuthDiagnostics;
import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

/**
 * 扫码授权确认页（官方「哔哩哔哩扫码登录」布局）：
 * 独立全屏页而非弹窗——顶栏返回+标题、中部品牌 logo、真实账号卡
 * （头像/昵称/UID）、全宽粉色胶囊确认；点确认后弹登录环境选择
 * （公共/安全/放弃），环境选择真实传给 Rust confirm（web qrcode_key
 * 路径选 env_key；HD/TV auth_code 路径无环境参数，界面明示）。
 * 鉴权协议逻辑不动，只做前端与传参。
 */
public final class QrConfirmActivity extends AppCompatActivity {
    private static final String EXTRA_QR = "qr_input";
    public static final int RESULT_AUTHORIZED = 1;

    public static void launch(Context ctx, String qrInput) {
        Intent i = new Intent(ctx, QrConfirmActivity.class);
        i.putExtra(EXTRA_QR, qrInput);
        MotionHelper.startWithSlide(ctx, i);
    }

    public static Intent intent(Context ctx, String qrInput) {
        Intent i = new Intent(ctx, QrConfirmActivity.class);
        i.putExtra(EXTRA_QR, qrInput);
        return i;
    }

    private String qrInput = "";
    private boolean authCodePath;
    private boolean busy;
    private boolean done;
    private Dialog envDialog;

    private ImageView avatar;
    private TextView nameTv;
    private TextView uidTv;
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

        // 顶栏：返回 + 居中标题 + 分隔线（动态适配状态栏安全区）
        FrameLayout top = new FrameLayout(this);
        top.setPadding(dp(4), dp(6), dp(4), dp(6));
        DisplaySafeAreaHelper.applySafePadding(top, true, true, true, false);
        ImageView back = IconHelper.iconButton(this, R.drawable.ic_line_chevron_left,
                textPrimary, 26, 10, "返回");
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        top.addView(back, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START | Gravity.CENTER_VERTICAL));
        TextView title = tv("哔哩哔哩扫码登录", 17f, textPrimary, false);
        title.setGravity(Gravity.CENTER);
        top.addView(title, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48), Gravity.CENTER));
        root.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(divider());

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
        root.addView(logo, logoLp);
        TextView brand = tv("哔哩哔哩", 15f, textSecondary, false);
        brand.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams brandLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brandLp.topMargin = dp(14);
        root.addView(brand, brandLp);

        // 账号卡：真实登录态头像/昵称/UID + 切换账号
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
        TextView switchTv = tv("切换账号", 15f, pink, false);
        switchTv.setPadding(dp(10), dp(12), dp(2), dp(12));
        switchTv.setClickable(true);
        switchTv.setOnClickListener(v -> openLogin());
        card.addView(switchTv);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.setMargins(dp(24), dp(44), dp(24), 0);
        root.addView(card, cardLp);

        // 全宽粉色胶囊确认
        confirmBtn = tv("确认", 16.5f, Color.WHITE, false);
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
        root.addView(confirmBtn, btnLp);

        statusTv = tv("", 14f, textSecondary, false);
        statusTv.setGravity(Gravity.CENTER);
        statusTv.setPadding(dp(24), dp(18), dp(24), 0);
        root.addView(statusTv);

        FrameLayout wrap = new FrameLayout(this);
        wrap.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        spinner = new ProgressBar(this);
        spinner.setVisibility(View.GONE);
        wrap.addView(spinner, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER));
        setContentView(wrap);

        refreshAccountCard();
    }

    private BiliModels.AccountSession session() {
        return BiliRepository.get(this).getSavedSession();
    }

    private boolean loggedIn() {
        BiliModels.AccountSession s = session();
        return s != null && s.mid > 0 && s.sessdata != null && !s.sessdata.isEmpty();
    }

    private void refreshAccountCard() {
        BiliModels.AccountSession s = session();
        if (loggedIn()) {
            nameTv.setText(s.uname == null || s.uname.isEmpty() ? "已登录账号" : s.uname);
            uidTv.setText("UID: " + s.mid);
            if (s.face != null && !s.face.isEmpty()) {
                ImageLoader.loadCircle(avatar, s.face);
            } else {
                avatar.setImageDrawable(null);
            }
            confirmBtn.setText(done ? "完成" : "确认");
        } else {
            nameTv.setText("未登录");
            uidTv.setText("请先在本机登录账号");
            avatar.setImageDrawable(null);
            confirmBtn.setText("先登录");
        }
    }

    private static boolean isAuthCodeInput(String input) {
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

    /** 无多账号体系：切换账号如实降级为重新登录，成功后刷新账号卡。 */
    private void openLogin() {
        if (busy) return;
        AuthHubDialog.showPhoneAuth(this, session -> {
            refreshAccountCard();
            statusTv.setTextColor(ThemeHelper.textSecondary(this));
            statusTv.setText(loggedIn() ? "已切换账号，点「确认」授权对方设备" : "");
        });
    }

    private void onConfirmTap() {
        if (busy) return;
        if (done) { finish(); return; }
        boolean isLoggedIn = loggedIn();
        AuthDiagnostics.logConfirmTap(isLoggedIn, authCodePath);
        if (!isLoggedIn) { openLogin(); return; }
        showEnvDialog();
    }

    /** 官方环境选择弹窗：公共/安全真实传参，放弃回上一页。 */
    private void showEnvDialog() {
        if (isFinishing() || isDestroyed()) return;
        if (envDialog != null && envDialog.isShowing()) {
            envDialog.dismiss();
        }
        Dialog dialog = new Dialog(this);
        envDialog = dialog;
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ContextCompat.getColor(this, R.color.cinema_surface_1));
        bg.setCornerRadius(dp(16));
        box.setBackground(bg);

        TextView t = tv("请选择适合的登录选项", 17f, ThemeHelper.textPrimary(this), true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(24), dp(24), dp(24), dp(10));
        box.addView(t);
        TextView desc = tv("如您选择在公共网络中登录，本次登录有效期仅为一天，次日则需要重新登录",
                14f, ThemeHelper.textSecondary(this), false);
        desc.setGravity(Gravity.CENTER);
        desc.setLineSpacing(0, 1.25f);
        desc.setPadding(dp(28), 0, dp(28), dp(20));
        box.addView(desc);
        if (authCodePath) {
            TextView note = tv("HD / TV 设备登录的有效期由设备端会话决定，环境选择不影响本次授权",
                    12f, ThemeHelper.textTertiary(this), false);
            note.setGravity(Gravity.CENTER);
            note.setPadding(dp(28), 0, dp(28), dp(16));
            box.addView(note);
        }
        box.addView(divider());
        box.addView(envOption("在公共环境登录，如网吧等", ThemeHelper.textPrimary(this), () -> {
            AuthDiagnostics.logEnvChoice("public", authCodePath);
            dialog.dismiss();
            authorize(true);
        }));
        box.addView(divider());
        box.addView(envOption("在安全的环境登录，如办公室，家里", ThemeHelper.textPrimary(this), () -> {
            AuthDiagnostics.logEnvChoice("secure", authCodePath);
            dialog.dismiss();
            authorize(false);
        }));
        box.addView(divider());
        box.addView(envOption("放弃本次登录", ThemeHelper.textTertiary(this), () -> {
            AuthDiagnostics.logEnvChoice("abandon", authCodePath);
            dialog.dismiss();
            finish();
        }));

        dialog.setContentView(box);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int w = DisplaySafeAreaHelper.clampDialogWidth(this, 360);
            dialog.getWindow().setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        MotionHelper.applySheetAnimation(dialog);
        dialog.show();
    }

    private TextView envOption(String label, int color, Runnable onTap) {
        TextView o = tv(label, 16f, color, false);
        o.setGravity(Gravity.CENTER);
        o.setPadding(dp(20), dp(18), dp(20), dp(18));
        o.setClickable(true);
        o.setOnClickListener(v -> onTap.run());
        return o;
    }

    private void authorize(boolean publicEnv) {
        busy = true;
        spinner.setVisibility(View.VISIBLE);
        confirmBtn.setText("正在确认…");
        confirmBtn.setAlpha(0.65f);
        statusTv.setTextColor(ThemeHelper.textSecondary(this));
        statusTv.setText(authCodePath ? "正在授权对方设备登录…" : "正在确认登录环境并授权…");
        BiliRepository.get(this).confirmQrLogin(qrInput, publicEnv,
                new BiliRepository.Callback<String>() {
                    @Override public void onSuccess(String data) {
                        AuthDiagnostics.logAuthorizeResult(true, authCodePath, publicEnv, null);
                        if (isFinishing() || isDestroyed()) return;
                        busy = false;
                        done = true;
                        spinner.setVisibility(View.GONE);
                        confirmBtn.setAlpha(1f);
                        confirmBtn.setText("授权成功");
                        confirmBtn.setEnabled(false);
                        statusTv.setTextColor(ThemeHelper.textSecondary(QrConfirmActivity.this));
                        statusTv.setText(data == null || data.isEmpty()
                                ? "已成功授权对方设备登录" : data);
                        setResult(RESULT_AUTHORIZED);
                        // Login done: close the page automatically instead
                        // of leaving it waiting for a manual tap.
                        new android.os.Handler(android.os.Looper.getMainLooper())
                                .postDelayed(() -> {
                                    if (!isFinishing() && !isDestroyed()) finish();
                                }, 900);
                    }
                    @Override public void onError(String message) {
                        AuthDiagnostics.logAuthorizeResult(false, authCodePath, publicEnv, message);
                        if (isFinishing() || isDestroyed()) return;
                        busy = false;
                        spinner.setVisibility(View.GONE);
                        confirmBtn.setAlpha(1f);
                        confirmBtn.setText("确认");
                        statusTv.setTextColor(androidx.core.content.ContextCompat.getColor(
                                QrConfirmActivity.this, R.color.bili_danger));
                        statusTv.setText("授权失败：" + message + "\n可点「确认」重试，或返回重新扫码");
                    }
                });
    }

    @Override
    protected void onDestroy() {
        if (envDialog != null && envDialog.isShowing()) {
            envDialog.dismiss();
        }
        envDialog = null;
        super.onDestroy();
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

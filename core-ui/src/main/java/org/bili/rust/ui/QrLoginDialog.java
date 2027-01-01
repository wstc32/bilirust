package org.bili.rust.ui;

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
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

/**
 * Cinema-dark rounded QR Login dialog with native Rust QR matrix renderer.
 */
public final class QrLoginDialog {
    public interface OnLoginSuccess {
        void onSuccess(BiliModels.AccountSession session);
    }

    private QrLoginDialog() {}

    public static void show(Context ctx, OnLoginSuccess listener) {
        show(ctx, "android_tv", listener);
    }

    public static void show(Context ctx, String flavor, OnLoginSuccess listener) {
        BiliRepository repo = BiliRepository.get(ctx);
        Handler handler = new Handler(Looper.getMainLooper());
        float d = ctx.getResources().getDisplayMetrics().density;

        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundResource(R.drawable.bg_dialog_card);
        int pad = (int) (22 * d);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(ctx);
        title.setText("Bilibili 官方扫码登录");
        title.setTextColor(ThemeHelper.textPrimary(ctx));
        title.setTextSize(16f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(title);

        TextView status = new TextView(ctx);
        status.setText("正在获取登录二维码...");
        status.setTextColor(ThemeHelper.brandPink(ctx));
        status.setTextSize(12.5f);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sp.topMargin = (int) (6 * d);
        root.addView(status, sp);

        ImageView qrImage = new ImageView(ctx);
        int minDim = Math.min(
                ctx.getResources().getDisplayMetrics().widthPixels,
                ctx.getResources().getDisplayMetrics().heightPixels);
        int qrPx = Math.max((int) (130 * d), Math.min((int) (260 * d), (int) (minDim * 0.44f)));
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(qrPx, qrPx);
        qp.topMargin = (int) (16 * d);
        qp.bottomMargin = (int) (12 * d);
        GradientDrawable qrBox = new GradientDrawable();
        qrBox.setColor(Color.WHITE);
        qrBox.setCornerRadius(14 * d);
        qrImage.setBackground(qrBox);
        qrImage.setPadding((int) (10 * d), (int) (10 * d), (int) (10 * d), (int) (10 * d));
        qrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrImage.setVisibility(View.INVISIBLE);
        root.addView(qrImage, qp);

        TextView hint = new TextView(ctx);
        hint.setText("请使用哔哩哔哩手机端扫码授权，不保存本地密码");
        hint.setTextColor(ThemeHelper.textSecondary(ctx));
        hint.setTextSize(11.5f);
        hint.setGravity(Gravity.CENTER);
        root.addView(hint);

        LinearLayout btnRow = new LinearLayout(ctx);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rp.topMargin = (int) (16 * d);
        root.addView(btnRow, rp);

        final String[] currentUrl = {""};
        final boolean[] active = {true};
        final int[] pollToken = {0};

        TextView btnCopy = new TextView(ctx);
        btnCopy.setText("复制链接");
        btnCopy.setTextColor(ThemeHelper.textPrimary(ctx));
        btnCopy.setTextSize(13f);
        btnCopy.setGravity(Gravity.CENTER);
        btnCopy.setBackgroundResource(R.drawable.bg_ghost_pill);
        btnCopy.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
        btnCopy.setFocusable(true);
        btnCopy.setOnClickListener(v -> {
            if (!currentUrl[0].isEmpty()) {
                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("BiliLogin", currentUrl[0]));
                    M3Feedback.snackbar(ctx, "已复制登录链接", Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams bp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        bp1.setMarginEnd((int) (8 * d));
        btnRow.addView(btnCopy, bp1);

        TextView btnClose = new TextView(ctx);
        btnClose.setText("关闭");
        btnClose.setTextColor(ThemeHelper.ctaText(ctx));
        btnClose.setTextSize(13f);
        btnClose.setTypeface(null, android.graphics.Typeface.BOLD);
        btnClose.setGravity(Gravity.CENTER);
        btnClose.setBackgroundResource(R.drawable.bg_white_cta);
        btnClose.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
        btnClose.setFocusable(true);
        btnClose.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams bp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        btnRow.addView(btnClose, bp2);

        android.widget.ScrollView scroller = new android.widget.ScrollView(ctx);
        scroller.setVerticalScrollBarEnabled(false);
        scroller.addView(root);
        dialog.setContentView(scroller);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(
                    DisplaySafeAreaHelper.clampDialogWidth(ctx, 360),
                    LinearLayout.LayoutParams.WRAP_CONTENT);
        }
        boolean tvMode = WideLayoutHelper.isTvDevice(ctx);
        if (tvMode) {
            btnCopy.setBackgroundResource(R.drawable.bg_tv_pill_focus);
            btnClose.setBackgroundResource(R.drawable.bg_tv_pill_focus);
        }
        dialog.setOnDismissListener(di -> {
            active[0] = false;
            pollToken[0]++;
            handler.removeCallbacksAndMessages(null);
        });
        MotionHelper.applySheetAnimation(dialog);
        dialog.show();
        if (LandscapeLayoutLogic.isShortLandscape(
                WideLayoutHelper.windowWidthDp(ctx), WideLayoutHelper.windowHeightDp(ctx))) {
            WideLayoutHelper.constrainDialogHeight(dialog, ctx, 0.92f);
        }
        if (tvMode) btnClose.post(btnClose::requestFocus);

        final int myToken = ++pollToken[0];
        String safeFlavor = (flavor == null || flavor.trim().isEmpty()) ? "android_tv" : flavor.trim();
        repo.qrGenerate(safeFlavor, new BiliRepository.Callback<BiliModels.QrCodeInfo>() {
            @Override
            public void onSuccess(BiliModels.QrCodeInfo qr) {
                if (!active[0] || !dialog.isShowing() || pollToken[0] != myToken) return;
                currentUrl[0] = qr.url;
                status.setText("等待手机扫码...");
                repo.qrRenderMatrix(qr.url, new BiliRepository.Callback<BiliModels.QrMatrix>() {
                    @Override
                    public void onSuccess(BiliModels.QrMatrix m) {
                        if (!active[0] || !dialog.isShowing() || pollToken[0] != myToken || m == null || m.size <= 0) return;
                        Bitmap bmp = renderQrBitmap(m);
                        if (bmp != null) {
                            qrImage.setImageBitmap(bmp);
                            qrImage.setVisibility(View.VISIBLE);
                        }
                    }

                    @Override
                    public void onError(String message) {}
                });
                pollLoop(repo, handler, qr.qrcodeKey, qr.flavor, status, active, pollToken, myToken, dialog, listener);
            }

            @Override
            public void onError(String message) {
                if (!active[0] || !dialog.isShowing() || pollToken[0] != myToken) return;
                status.setText("二维码获取失败: " + message);
            }
        });
    }

    static Bitmap renderQrBitmap(BiliModels.QrMatrix m) {
        int n = m.size;
        if (m.modules == null || m.modules.length() < n * n) return null;
        int quiet = 3;
        int total = n + quiet * 2;
        int scale = Math.max(4, 360 / total);
        int dim = total * scale;
        int[] pixels = new int[dim * dim];
        java.util.Arrays.fill(pixels, Color.WHITE);
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (m.modules.charAt(y * n + x) == '1') {
                    int py0 = (y + quiet) * scale;
                    int px0 = (x + quiet) * scale;
                    for (int dy = 0; dy < scale; dy++) {
                        int row = (py0 + dy) * dim + px0;
                        for (int dx = 0; dx < scale; dx++) {
                            pixels[row + dx] = 0xFF0F0F0F;
                        }
                    }
                }
            }
        }
        return Bitmap.createBitmap(pixels, dim, dim, Bitmap.Config.ARGB_8888);
    }

    static void pollLoop(
            BiliRepository repo, Handler handler, String key, String flavor,
            TextView status, boolean[] active, int[] pollToken, int myToken,
            Dialog dialog, OnLoginSuccess listener) {
        handler.postDelayed(() -> {
            if (!active[0] || !dialog.isShowing() || pollToken[0] != myToken) return;
            repo.qrPoll(key, flavor, new BiliRepository.Callback<BiliModels.QrPollResult>() {
                @Override
                public void onSuccess(BiliModels.QrPollResult res) {
                    if (!active[0] || !dialog.isShowing() || pollToken[0] != myToken) return;
                    if (res.code == 0) {
                        // Logged in: close automatically even if the
                        // session payload is sparse (already saved by repo).
                        status.setText(res.session != null && res.session.uname != null
                                && !res.session.uname.isEmpty()
                                ? "登录成功：" + res.session.uname : "登录成功");
                        active[0] = false;
                        if (listener != null) listener.onSuccess(res.session);
                        handler.postDelayed(() -> {
                            try {
                                if (dialog.isShowing()) dialog.dismiss();
                            } catch (Throwable ignored) {}
                        }, 500);
                    } else if (res.code == 86038) {
                        status.setText("二维码已过期，请点击刷新或关闭重试");
                        active[0] = false;
                    } else {
                        status.setText(res.code == 86090 ? "已扫码，请在手机端确认" : "等待手机扫码...");
                        pollLoop(repo, handler, key, flavor, status, active, pollToken, myToken, dialog, listener);
                    }
                }

                @Override
                public void onError(String message) {
                    if (!active[0] || !dialog.isShowing() || pollToken[0] != myToken) return;
                    pollLoop(repo, handler, key, flavor, status, active, pollToken, myToken, dialog, listener);
                }
            });
        }, 2500);
    }
}

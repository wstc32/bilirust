package org.bili.rust.ui;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.hardware.Camera;
import android.os.Bundle;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import org.bili.rust.bridge.AuthDiagnostics;
import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.util.List;

/**
 * Go 扫一扫： scan the HD/TV login QR code with the camera, then confirm
 * authorization with the already logged-in account
 * (passport web qrcode/confirm via Rust). Manual paste stays as fallback.
 * Never auto-confirms: the user taps 确认授权 first.
 */
public final class ScanQrActivity extends AppCompatActivity
        implements SurfaceHolder.Callback, Camera.PreviewCallback {
    private static final int REQ_CAMERA = 42;

    public static void launch(Context ctx) {
        Intent i = new Intent(ctx, ScanQrActivity.class);
        MotionHelper.startWithSlide(ctx, i);
    }

    private Camera camera;
    private SurfaceView preview;
    private TextView status;
    private volatile boolean decoding;
    private boolean handled;
    private int previewW = 0;
    private int previewH = 0;
    private byte[] rotateBuf;
    private final java.util.concurrent.ExecutorService decodeExec =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private final QRCodeReader reader = new QRCodeReader();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applySavedTheme(this);
        super.onCreate(savedInstanceState);
        MotionHelper.applyActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        preview = new SurfaceView(this);
        preview.getHolder().addCallback(this);
        root.addView(preview, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(10), dp(16), dp(10));
        DisplaySafeAreaHelper.applySafePadding(top, true, true, true, false);
        ImageView back = IconHelper.iconButton(this, R.drawable.ic_line_chevron_left, 0xFFFFFFFF, 24, 10, "返回");
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        top.addView(back);
        top.addView(tv("扫一扫", 19f, 0xFFFFFFFF, true));
        root.addView(top, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 居中扫码框（识别区域与预览中心对齐，解码仍全帧不裁剪）
        View scanFrame = new View(this);
        android.graphics.drawable.GradientDrawable frameBg =
                new android.graphics.drawable.GradientDrawable();
        frameBg.setColor(0x00000000);
        frameBg.setStroke(dp(2.5f), ThemeHelper.brandPink(this));
        frameBg.setCornerRadius(dp(18));
        scanFrame.setBackground(frameBg);
        int frameSize = Math.min(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels) * 68 / 100;
        FrameLayout.LayoutParams frameLp = new FrameLayout.LayoutParams(frameSize, frameSize);
        frameLp.gravity = Gravity.CENTER;
        root.addView(scanFrame, frameLp);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        bottom.setPadding(dp(24), dp(16), dp(24), dp(16));
        DisplaySafeAreaHelper.applySafePadding(bottom, true, false, true, true);
        status = tv("将 HD / TV 上的登录二维码放入框内", 14f, 0xFFFFFFFF, false);
        status.setGravity(Gravity.CENTER);
        bottom.addView(status);
        TextView manual = tv("手动粘贴登录链接", 13.5f, ThemeHelper.brandPink(this), true);
        manual.setPadding(dp(16), dp(14), dp(16), dp(10));
        manual.setClickable(true);
        manual.setOnClickListener(v -> showManualInput());
        bottom.addView(manual);
        FrameLayout.LayoutParams bottomLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bottomLp.gravity = Gravity.BOTTOM;
        root.addView(bottom, bottomLp);
        setContentView(root);

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA
                && (grantResults.length == 0
                || grantResults[0] != PackageManager.PERMISSION_GRANTED)) {
            status.setText("未获得相机权限，可手动粘贴登录链接授权");
        } else if (preview.getHolder().getSurface() != null
                && preview.getHolder().getSurface().isValid()) {
            startCamera(preview.getHolder());
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            startCamera(holder);
        }
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (camera != null) {
            try {
                camera.setPreviewDisplay(holder);
                camera.startPreview();
            } catch (Exception ignored) {}
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        stopCamera();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!handled && camera == null && preview != null
                && preview.getHolder().getSurface() != null
                && preview.getHolder().getSurface().isValid()
                && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            startCamera(preview.getHolder());
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopCamera();
    }

    @Override
    protected void onDestroy() {
        stopCamera();
        decodeExec.shutdownNow();
        super.onDestroy();
    }

    private void startCamera(SurfaceHolder holder) {
        if (camera != null || handled) return;
        try {
            camera = Camera.open();
            Camera.Parameters params = camera.getParameters();
            params.setPreviewFormat(ImageFormat.NV21);
            List<Camera.Size> sizes = params.getSupportedPreviewSizes();
            Camera.Size best = pickPreviewSize(sizes);
            if (best != null) {
                params.setPreviewSize(best.width, best.height);
                previewW = best.width;
                previewH = best.height;
                applyPreviewAspect(best.width, best.height);
            } else {
                Camera.Size cur = params.getPreviewSize();
                if (cur != null) {
                    previewW = cur.width;
                    previewH = cur.height;
                }
            }
            List<String> focusModes = params.getSupportedFocusModes();
            if (focusModes != null && focusModes.contains(
                    Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            }
            camera.setParameters(params);
            camera.setDisplayOrientation(90);
            camera.setPreviewDisplay(holder);
            camera.setPreviewCallback(this);
            camera.startPreview();
        } catch (Exception e) {
            status.setText("相机打开失败，可手动粘贴登录链接授权");
            stopCamera();
        }
    }

    /**
     * 选与屏幕比例最接近的预览分辨率（传感器横向、竖屏显示旋转 90°，
     * 显示比例 = 预览高/宽），分辨率够扫码即可，不盲目最大。
     */
    private Camera.Size pickPreviewSize(List<Camera.Size> sizes) {
        if (sizes == null || sizes.isEmpty()) return null;
        float screenAspect = (float) getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().heightPixels;
        Camera.Size best = null;
        float bestScore = Float.MAX_VALUE;
        for (Camera.Size size : sizes) {
            if (size.width < 640 || size.width > 1920) continue;
            float displayAspect = (float) size.height / size.width;
            float score = Math.abs(displayAspect - screenAspect)
                    + Math.abs(size.width - 1280) / 4000f;
            if (score < bestScore) { bestScore = score; best = size; }
        }
        return best != null ? best : sizes.get(0);
    }

    /**
     * 预览等比裁切铺满（centerCrop）：SurfaceView 按预览显示比例放大到
     * 盖满屏幕并居中，超出部分裁掉，绝不拉伸压缩变形。
     */
    private void applyPreviewAspect(int previewW, int previewH) {
        if (previewW <= 0 || previewH <= 0) return;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        if (screenW <= 0 || screenH <= 0) return;
        // 竖屏显示：传感器画面旋转 90°，显示宽高比 = previewH/previewW
        float displayAspect = (float) previewH / previewW;
        int viewW = screenW;
        int viewH = Math.round(screenW / displayAspect);
        if (viewH < screenH) {
            viewH = screenH;
            viewW = Math.round(screenH * displayAspect);
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(viewW, viewH);
        lp.gravity = Gravity.CENTER;
        preview.setLayoutParams(lp);
    }

    private void stopCamera() {
        if (camera != null) {
            try {
                camera.setPreviewCallback(null);
                camera.stopPreview();
                camera.release();
            } catch (Exception ignored) {}
            camera = null;
        }
    }

    @Override
    public void onPreviewFrame(byte[] data, Camera cam) {
        if (handled || decoding || data == null || previewW <= 0 || previewH <= 0) return;
        final int w = previewW;
        final int h = previewH;
        if (data.length < w * h) return;
        decoding = true;
        try {
            decodeExec.execute(() -> {
                String text = null;
                try {
                    if (rotateBuf == null || rotateBuf.length < w * h) {
                        rotateBuf = new byte[w * h];
                    }
                    byte[] rotated = rotateBuf;
                    for (int y = 0; y < h; y++) {
                        int row = y * w;
                        int col = h - y - 1;
                        for (int x = 0; x < w; x++) {
                            rotated[x * h + col] = data[row + x];
                        }
                    }
                    PlanarYUVLuminanceSource source = new PlanarYUVLuminanceSource(
                            rotated, h, w, 0, 0, h, w, false);
                    BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(source));
                    text = reader.decode(bitmap).getText();
                } catch (Exception ignored) {
                } finally {
                    reader.reset();
                }
                final String result = text;
                runOnUiThread(() -> {
                    decoding = false;
                    if (isFinishing() || isDestroyed()) return;
                    if (result != null && !result.isEmpty() && !handled) {
                        confirmAuthorize(result);
                    }
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            decoding = false;
        }
    }

    private void showManualInput() {
        EditText et = M3Inputs.editText(this);
        et.setHint("粘贴 HD / TV 登录链接");
        et.setPadding(dp(16), dp(12), dp(16), dp(12));
        new MaterialAlertDialogBuilder(this)
                .setTitle("手动粘贴登录链接")
                .setView(M3Inputs.wrap(this, et, "粘贴 HD / TV 登录链接"))
                .setNegativeButton("取消", null)
                .setPositiveButton("下一步", (d, w) -> {
                    String input = et.getText().toString().trim();
                    if (!input.isEmpty()) confirmAuthorize(input);
                })
                .show();
    }

    private void confirmAuthorize(String qrInput) {
        if (handled || qrInput == null || qrInput.isEmpty()) return;
        handled = true;
        stopCamera();
        final boolean authCodePath = isAuthCodeInput(qrInput);
        new MaterialAlertDialogBuilder(this)
                .setTitle("确认授权登录")
                .setMessage("将使用本机已登录账号授权另一台设备（HD / TV）登录，确认继续？")
                .setNegativeButton("取消", (d, w) -> {
                    handled = false;
                    if (preview.getHolder().getSurface() != null
                            && preview.getHolder().getSurface().isValid()) {
                        startCamera(preview.getHolder());
                    }
                })
                .setPositiveButton("确认授权", (d, w) -> {
                    BiliModels.AccountSession saved = BiliRepository.get(this).getSavedSession();
                    boolean loggedIn = saved != null && saved.mid > 0
                            && saved.sessdata != null && !saved.sessdata.isEmpty();
                    AuthDiagnostics.logConfirmTap(loggedIn, authCodePath);
                    status.setText("正在授权…");
                    BiliRepository.get(this).confirmQrLogin(qrInput,
                            new BiliRepository.Callback<String>() {
                                @Override public void onSuccess(String data) {
                                    AuthDiagnostics.logAuthorizeResult(true, authCodePath, false, null);
                                    M3Feedback.snackbar(ScanQrActivity.this, data,
                                            Toast.LENGTH_LONG).show();
                                    finish();
                                }
                                @Override public void onError(String message) {
                                    AuthDiagnostics.logAuthorizeResult(false, authCodePath, false, message);
                                    status.setText("授权失败：" + message);
                                    handled = false;
                                    if (preview.getHolder().getSurface() != null
                                            && preview.getHolder().getSurface().isValid()) {
                                        startCamera(preview.getHolder());
                                    }
                                }
                            });
                })
                .setCancelable(false)
                .show();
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

    private TextView tv(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD);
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

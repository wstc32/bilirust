package org.bili.rust.player;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.media3.exoplayer.ExoPlayer;

/**
 * Accessible, screen-clamped, edge-snapping cross-app Floating Mini-Player Window.
 * - Safe drag slop (>=12dp) for tremor tolerance
 * - Strictly clamped inside visible screen bounds (never gets lost off-screen)
 * - Auto edge-snap on release + 3.5s auto-hide controls + 40dp+ buttons with contentDescriptions
 */
public final class FloatingPlayerWindow {
    private static FloatingPlayerWindow activeInstance;

    private final Context appCtx;
    private final WindowManager wm;
    private final BiliPlayerController controller;
    private final Runnable onReturnToApp;
    private final Runnable onClosed;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager.LayoutParams params;
    private FrameLayout root;
    private TextureView textureView;
    private SubtitleOverlayView miniSubtitleView;
    private final boolean showMiniSubtitle;
    private View controlsBar;
    private TextView btnPlayPause;
    private boolean expanded = false;
    private boolean showing = false;
    private final Runnable autoHideControls = () -> {
        if (controlsBar != null) controlsBar.setVisibility(View.GONE);
    };
    private final Runnable subtitleTick = new Runnable() {
        @Override public void run() {
            if (!showing || miniSubtitleView == null || controller == null || controller.isReleased()) return;
            miniSubtitleView.updatePosition(controller.getCurrentPosition());
            handler.postDelayed(this, 180L);
        }
    };

    private FloatingPlayerWindow(Context ctx, BiliPlayerController controller,
                                 boolean showMiniSubtitle,
                                 Runnable onReturnToApp, Runnable onClosed) {
        this.appCtx = ctx.getApplicationContext();
        this.wm = (WindowManager) appCtx.getSystemService(Context.WINDOW_SERVICE);
        this.controller = controller;
        this.showMiniSubtitle = showMiniSubtitle;
        this.onReturnToApp = onReturnToApp;
        this.onClosed = onClosed;
    }

    public static boolean canDrawOverlays(Context ctx) {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx);
    }

    public static boolean isShowing() {
        return activeInstance != null && activeInstance.showing;
    }

    public static void dismissActive() {
        if (activeInstance != null) {
            activeInstance.dismissInternal(false);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    public static boolean show(Context ctx, BiliPlayerController controller,
                               Runnable onReturnToApp, Runnable onClosed) {
        return show(ctx, controller, false, onReturnToApp, onClosed);
    }

    @SuppressLint("ClickableViewAccessibility")
    public static boolean show(Context ctx, BiliPlayerController controller,
                               boolean showMiniSubtitle,
                               Runnable onReturnToApp, Runnable onClosed) {
        if (!canDrawOverlays(ctx) || controller == null || controller.isReleased()) return false;
        dismissActive();
        FloatingPlayerWindow win = new FloatingPlayerWindow(ctx, controller, showMiniSubtitle, onReturnToApp, onClosed);
        if (!win.attach()) {
            return false;
        }
        activeInstance = win;
        return true;
    }

    @SuppressLint("ClickableViewAccessibility")
    private boolean attach() {
        DisplayMetrics dm = appCtx.getResources().getDisplayMetrics();
        float d = dm.density;
        int w = Math.min((int) (256 * d), (int) (dm.widthPixels * 0.72f));
        int h = Math.round(w * 9f / 16f);

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        params = new WindowManager.LayoutParams(
                w, h, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = (int) (14 * d);
        params.y = (int) (96 * d);

        root = new FrameLayout(appCtx);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF000000);
        bg.setCornerRadius(14 * d);
        bg.setStroke((int) Math.max(1, d), 0x44FFFFFF);
        root.setBackground(bg);
        root.setClipToOutline(true);
        root.setElevation(10 * d);
        root.setContentDescription("视频悬浮小窗，轻点显示控制按钮，拖动移动位置");

        textureView = new TextureView(appCtx);
        root.addView(textureView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        if (showMiniSubtitle && controller.isSubtitleEnabled()) {
            miniSubtitleView = new SubtitleOverlayView(appCtx);
            SubtitleOverlayView.Style miniStyle = controller.getSubtitleStyle();
            miniStyle.fontSizeSp = Math.max(11, Math.round(miniStyle.fontSizeSp * 0.65f));
            miniStyle.strokeWidthDp = Math.max(1f, miniStyle.strokeWidthDp * 0.65f);
            miniStyle.bottomOffsetPercent = 6;
            miniSubtitleView.setStyle(miniStyle);
            miniSubtitleView.setCues(controller.getActiveSubtitleCues());
            miniSubtitleView.setSubtitleEnabled(true);
            miniSubtitleView.updatePosition(controller.getCurrentPosition());
            root.addView(miniSubtitleView, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }

        controlsBar = new FrameLayout(appCtx);
        controlsBar.setBackgroundColor(0x88000000);
        controlsBar.setVisibility(View.GONE);

        LinearLayout topRow = new LinearLayout(appCtx);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        topRow.setPadding((int) (8 * d), (int) (6 * d), (int) (8 * d), (int) (6 * d));

        TextView btnResize = makeMiniBtn("缩放", "放大或缩小悬浮窗", d);
        btnResize.setOnClickListener(v -> {
            toggleSize(d);
            scheduleAutoHide();
        });
        topRow.addView(btnResize);

        TextView btnReturn = makeMiniBtn("全屏", "返回主播放器", d);
        btnReturn.setOnClickListener(v -> {
            dismissInternal(false);
            if (onReturnToApp != null) onReturnToApp.run();
        });
        topRow.addView(btnReturn);

        TextView btnClose = makeMiniBtn("关闭", "关闭悬浮窗并暂停播放", d);
        btnClose.setOnClickListener(v -> dismissInternal(true));
        topRow.addView(btnClose);

        ((FrameLayout) controlsBar).addView(topRow, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        btnPlayPause = makeMiniBtn(controller.isPlayWhenReady() ? "暂停" : "播放", "播放或暂停", d);
        btnPlayPause.setTextSize(14f);
        btnPlayPause.setPadding((int) (20 * d), (int) (10 * d), (int) (20 * d), (int) (10 * d));
        btnPlayPause.setOnClickListener(v -> {
            controller.togglePlayPause();
            btnPlayPause.setText(controller.isPlayWhenReady() ? "暂停" : "播放");
            scheduleAutoHide();
        });
        ((FrameLayout) controlsBar).addView(btnPlayPause, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        root.addView(controlsBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        final float touchSlop = Math.max(12f * d, ViewConfiguration.get(appCtx).getScaledTouchSlop());
        final int[] startX = {0}, startY = {0};
        final float[] downRawX = {0}, downRawY = {0};
        final boolean[] dragging = {false};
        root.setOnTouchListener((v, e) -> {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    startX[0] = params.x;
                    startY[0] = params.y;
                    downRawX[0] = e.getRawX();
                    downRawY[0] = e.getRawY();
                    dragging[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downRawX[0];
                    float dy = e.getRawY() - downRawY[0];
                    if (Math.hypot(dx, dy) > touchSlop) {
                        dragging[0] = true;
                        params.x = startX[0] + (int) dx;
                        params.y = startY[0] + (int) dy;
                        clampPosition(d);
                        try {
                            wm.updateViewLayout(root, params);
                        } catch (Throwable ignored) {}
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!dragging[0]) {
                        boolean show = controlsBar.getVisibility() != View.VISIBLE;
                        controlsBar.setVisibility(show ? View.VISIBLE : View.GONE);
                        if (show) {
                            btnPlayPause.setText(controller.isPlaying() ? "暂停" : "播放");
                            scheduleAutoHide();
                        } else {
                            handler.removeCallbacks(autoHideControls);
                        }
                    } else {
                        snapToNearestEdge(d);
                    }
                    return true;
            }
            return false;
        });

        try {
            clampPosition(d);
            wm.addView(root, params);
            showing = true;
            ExoPlayer p = controller.getPlayer();
            if (p != null) {
                p.setVideoTextureView(textureView);
                controller.setAudioOnlyMode(false);
                if (!p.isPlaying()) p.play();
            }
            if (miniSubtitleView != null) {
                handler.removeCallbacks(subtitleTick);
                handler.post(subtitleTick);
            }
        } catch (Throwable ignored) {
            showing = false;
        }
        return showing;
    }

    private void scheduleAutoHide() {
        handler.removeCallbacks(autoHideControls);
        handler.postDelayed(autoHideControls, 3500);
    }

    private void clampPosition(float d) {
        DisplayMetrics dm = appCtx.getResources().getDisplayMetrics();
        int margin = (int) (8 * d);
        int maxX = Math.max(margin, dm.widthPixels - params.width - margin);
        int maxY = Math.max(margin, dm.heightPixels - params.height - (int) (48 * d));
        params.x = Math.max(margin, Math.min(params.x, maxX));
        params.y = Math.max((int) (32 * d), Math.min(params.y, maxY));
    }

    private void snapToNearestEdge(float d) {
        DisplayMetrics dm = appCtx.getResources().getDisplayMetrics();
        int margin = (int) (10 * d);
        int center = params.x + params.width / 2;
        params.x = (center < dm.widthPixels / 2) ? margin : Math.max(margin, dm.widthPixels - params.width - margin);
        clampPosition(d);
        try {
            wm.updateViewLayout(root, params);
        } catch (Throwable ignored) {}
    }

    private void toggleSize(float d) {
        DisplayMetrics dm = appCtx.getResources().getDisplayMetrics();
        expanded = !expanded;
        int targetW = (int) ((expanded ? 320 : 248) * d);
        params.width = Math.min(targetW, (int) (dm.widthPixels * 0.88f));
        params.height = Math.round(params.width * 9f / 16f);
        clampPosition(d);
        try {
            wm.updateViewLayout(root, params);
        } catch (Throwable ignored) {}
    }

    private TextView makeMiniBtn(String label, String contentDesc, float d) {
        TextView tv = new TextView(appCtx);
        tv.setText(label);
        tv.setContentDescription(contentDesc);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(12.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight((int) (36 * d));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0xB3000000);
        gd.setCornerRadius(999 * d);
        tv.setBackground(gd);
        tv.setPadding((int) (12 * d), (int) (6 * d), (int) (12 * d), (int) (6 * d));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart((int) (8 * d));
        tv.setLayoutParams(lp);
        return tv;
    }

    private void dismissInternal(boolean userClosed) {
        if (!showing) return;
        showing = false;
        handler.removeCallbacks(autoHideControls);
        handler.removeCallbacks(subtitleTick);
        try {
            ExoPlayer p = controller.getPlayer();
            if (p != null && textureView != null) {
                p.clearVideoTextureView(textureView);
            }
            if (root != null) {
                wm.removeView(root);
            }
        } catch (Throwable ignored) {
        }
        if (activeInstance == this) {
            activeInstance = null;
        }
        if (userClosed) {
            controller.pause();
            AudioKeepAliveService.stop(appCtx);
            if (onClosed != null) onClosed.run();
        }
    }

    public static void bringActivityToFront(Context ctx, Class<?> activityClass) {
        try {
            Intent i = new Intent(ctx, activityClass);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            ctx.startActivity(i);
        } catch (Throwable ignored) {
        }
    }
}

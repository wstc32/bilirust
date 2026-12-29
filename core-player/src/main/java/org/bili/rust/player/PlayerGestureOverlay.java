package org.bili.rust.player;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Full flagship multi-touch & zoned player gesture overlay:
 * - Two-finger pinch zoom (0.5x ~ 3.0x) & two-finger rotation (with 90-degree magnetic snap)
 * - Horizontal swipe: seek forward / backward with live delta HUD
 * - Left half long-press: slow-motion speed (default 0.5x), release restores
 * - Right half long-press: fast-forward speed (default 2.0x), release restores
 * - Left half vertical swipe: screen brightness HUD
 * - Right half vertical swipe: media volume HUD
 * - Double-tap left/right: seek -10s / +10s; center: play/pause
 * - Built-in First-Time Anti-Confusion Gesture Onboarding Overlay
 */
public final class PlayerGestureOverlay extends FrameLayout {
    public interface Callbacks {
        void onSingleTap();
        void onDoubleTapCenter();
        void onSeekDeltaPreview(long targetMs, long deltaMs);
        void onSeekCommit(long targetMs);
        long getCurrentPositionMs();
        long getDurationMs();
        void onTempSpeedStart(float speed, boolean isFast);
        void onTempSpeedEnd();
        default void onLockedTap() {}
        default void onRatioSwitchRequested(boolean fill) {}
        /**
         * Vertical page-scroll drag (portrait sticky mini player): dyPx > 0
         * means scroll the page up (finger moving up). Only fired when
         * page-scroll mode is enabled; horizontal seek is unaffected.
         */
        default void onPageScrollDrag(float dyPx) {}
        /** Finger lifted after a page-scroll drag (host may snap). */
        default void onPageScrollEnd() {}
    }

    private enum DragMode { NONE, HORIZONTAL_SEEK, LEFT_BRIGHTNESS, RIGHT_VOLUME, MULTI_TOUCH, PAGE_SCROLL }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Callbacks callbacks;
    private View transformTarget;

    private float leftLongSpeed = 0.5f;
    private float rightLongSpeed = 2.0f;
    private boolean pinchRotateEnabled = true;
    private boolean horizontalSeekEnabled = true;
    private boolean brightnessVolumeEnabled = true;
    private boolean longPressAccelerateEnabled = true;
    private boolean scaleToSwitchRatio = false;
    private boolean locked = false;

    public void setLongPressAccelerateEnabled(boolean enabled) {
        this.longPressAccelerateEnabled = enabled;
    }

    public void setScaleToSwitchRatio(boolean enabled) {
        this.scaleToSwitchRatio = enabled;
    }
    private boolean pageScrollEnabled = false;
    private float lastTouchY = 0f;
    private long lastPageScrollEndMs = 0L;

    /**
     * Portrait sticky mode: vertical drags belong to the page scroll
     * (shrink to mini player) instead of brightness/volume; horizontal
     * seek, taps and pinch keep their existing behaviour.
     */
    public void setPageScrollEnabled(boolean enabled) {
        this.pageScrollEnabled = enabled;
    }
    private boolean careMode = false;
    private View controllerHostView;

    public void setLocked(boolean locked) {
        this.locked = locked;
    }

    public boolean isLocked() {
        return locked;
    }

    public void setCareMode(boolean careMode) {
        this.careMode = careMode;
        if (careMode) {
            this.pinchRotateEnabled = false;
            this.brightnessVolumeEnabled = false;
        }
    }

    public void setControllerHostView(View view) {
        this.controllerHostView = view;
    }

    private DragMode dragMode = DragMode.NONE;
    private boolean isLongPressSpeedActive = false;
    private float downX, downY;
    private long seekStartPosMs = 0;
    private long seekPendingTargetMs = 0;
    private float startBrightness = 0.5f;
    private int startVolume = 0;
    private int maxVolume = 15;

    // Pinch & Rotate state
    private float currentScale = 1.0f;
    private float currentRotation = 0f;
    private float prevTwoFingerAngle = 0f;
    private boolean trackingRotation = false;

    // Built-in HUD views
    private TextView tvTopSpeedPill;
    private TextView tvCenterHud;
    private TextView tvResetTransform;
    private View onboardingLayer;

    private GestureDetector gestureDetector;
    private ScaleGestureDetector scaleDetector;

    private final Runnable hideHudRunnable = () -> {
        if (tvCenterHud != null) {
            tvCenterHud.animate().alpha(0f).setDuration(220).withEndAction(() -> tvCenterHud.setVisibility(GONE)).start();
        }
    };

    public PlayerGestureOverlay(@NonNull Context context) {
        super(context);
        init(context);
    }

    public PlayerGestureOverlay(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context ctx) {
        float d = ctx.getResources().getDisplayMetrics().density;

        tvTopSpeedPill = makePill(ctx, d, 0xCC000000);
        tvTopSpeedPill.setVisibility(GONE);
        LayoutParams topLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        topLp.topMargin = (int) (14 * d);
        addView(tvTopSpeedPill, topLp);

        tvCenterHud = makePill(ctx, d, 0xD8141418);
        tvCenterHud.setTextSize(14f);
        tvCenterHud.setVisibility(GONE);
        addView(tvCenterHud, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        tvResetTransform = makePill(ctx, d, 0xCC18181D);
        tvResetTransform.setText("还原画面");
        tvResetTransform.setVisibility(GONE);
        tvResetTransform.setOnClickListener(v -> resetTransform());
        LayoutParams rstLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        rstLp.bottomMargin = (int) (46 * d);
        rstLp.rightMargin = (int) (14 * d);
        addView(tvResetTransform, rstLp);

        scaleDetector = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                if (!pinchRotateEnabled || transformTarget == null) return false;
                if (scaleToSwitchRatio) {
                    float factor = detector.getScaleFactor();
                    if (factor > 1.06f && callbacks != null) {
                        callbacks.onRatioSwitchRequested(true);
                        showCenterHud("画面比例：填充");
                        return true;
                    } else if (factor < 0.94f && callbacks != null) {
                        callbacks.onRatioSwitchRequested(false);
                        showCenterHud("画面比例：适应");
                        return true;
                    }
                    return false;
                }
                currentScale = Math.max(0.5f, Math.min(3.0f, currentScale * detector.getScaleFactor()));
                applyTransform();
                showCenterHud(String.format("画面缩放 %.2fx · %d°", currentScale, Math.round(currentRotation)));
                return true;
            }
        });

        gestureDetector = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (callbacks != null) callbacks.onSingleTap();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (callbacks == null) return false;
                // Repeated pull/push gestures start near each other and were
                // misread as a centre double-tap, pausing playback right
                // after shrinking. A real double-tap does not immediately
                // follow a page-scroll drag.
                if (pageScrollEnabled
                        && System.currentTimeMillis() - lastPageScrollEndMs < 500L) {
                    return true;
                }
                float x = e.getX();
                int w = Math.max(1, getWidth());
                if (x < w * 0.33f) {
                    long target = Math.max(0, callbacks.getCurrentPositionMs() - 10_000L);
                    callbacks.onSeekCommit(target);
                    showCenterHud("快退 10 秒");
                } else if (x > w * 0.67f) {
                    long dur = callbacks.getDurationMs();
                    long target = callbacks.getCurrentPositionMs() + 10_000L;
                    if (dur > 0) target = Math.min(dur, target);
                    callbacks.onSeekCommit(target);
                    showCenterHud("快进 10 秒");
                } else {
                    callbacks.onDoubleTapCenter();
                }
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                if (callbacks == null || dragMode != DragMode.NONE || !longPressAccelerateEnabled) return;
                boolean isRight = e.getX() >= getWidth() * 0.5f;
                float speed = isRight ? rightLongSpeed : leftLongSpeed;
                isLongPressSpeedActive = true;
                callbacks.onTempSpeedStart(speed, isRight);
                tvTopSpeedPill.setText(isRight
                        ? (speed + "x 快倍速播放中")
                        : (speed + "x 慢倍速播放中"));
                tvTopSpeedPill.setVisibility(VISIBLE);
            }
        });
    }

    public void attach(View videoTarget, Callbacks cb) {
        this.transformTarget = videoTarget;
        this.callbacks = cb;
    }

    public void configure(float leftSlow, float rightFast, boolean pinchRotate, boolean hSeek, boolean bv) {
        this.leftLongSpeed = leftSlow;
        this.rightLongSpeed = rightFast;
        this.pinchRotateEnabled = pinchRotate;
        this.horizontalSeekEnabled = hSeek;
        this.brightnessVolumeEnabled = bv;
    }

    public void resetTransform() {
        currentScale = 1.0f;
        currentRotation = 0f;
        if (transformTarget != null) {
            transformTarget.animate().scaleX(1f).scaleY(1f).rotation(0f).setDuration(200).start();
        }
        tvResetTransform.setVisibility(GONE);
        showCenterHud("画面已还原 1.0x · 0°");
    }

    public void showOnboardingGuide(Runnable onDismissed) {
        if (onboardingLayer != null) {
            onboardingLayer.setVisibility(VISIBLE);
            return;
        }
        Context ctx = getContext();
        float d = ctx.getResources().getDisplayMetrics().density;

        LinearLayout overlay = new LinearLayout(ctx);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundColor(0xD80A0A0E);
        boolean compact = getHeight() > 0 && getHeight() < (int) (220 * d);
        overlay.setPadding((int) (10 * d), (int) ((compact ? 6 : 10) * d), (int) (10 * d), (int) ((compact ? 6 : 10) * d));
        overlay.setClickable(true);

        TextView header = new TextView(ctx);
        header.setText("播放器手势指南（首次提示）");
        header.setTextColor(0xFFFB7299);
        header.setTextSize(compact ? 11.5f : 13f);
        header.setTypeface(null, android.graphics.Typeface.BOLD);
        header.setGravity(Gravity.CENTER);
        overlay.addView(header);

        LinearLayout zones = new LinearLayout(ctx);
        zones.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams zp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        zp.topMargin = (int) ((compact ? 4 : 8) * d);
        zp.bottomMargin = (int) ((compact ? 6 : 10) * d);
        zones.addView(makeZoneBox(ctx, d, "左半屏", "上下滑动调亮度\n长按 " + leftLongSpeed + "x"));
        zones.addView(makeZoneBox(ctx, d, "全屏手势", "左右滑动快退/快进\n双指缩放与旋转"));
        zones.addView(makeZoneBox(ctx, d, "右半屏", "上下滑动调音量\n长按 " + rightLongSpeed + "x"));
        overlay.addView(zones, zp);

        TextView okBtn = new TextView(ctx);
        okBtn.setText("我知道了");
        okBtn.setTextColor(0xFF0F0F0F);
        okBtn.setTextSize(12.5f);
        okBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(0xFFF1F1F1);
        btnBg.setCornerRadius(999 * d);
        okBtn.setBackground(btnBg);
        okBtn.setPadding((int) (22 * d), (int) (6 * d), (int) (22 * d), (int) (6 * d));
        okBtn.setOnClickListener(v -> {
            overlay.setVisibility(GONE);
            if (onDismissed != null) onDismissed.run();
        });
        LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        overlay.addView(okBtn, okLp);

        this.onboardingLayer = overlay;
        addView(overlay, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    private LinearLayout makeZoneBox(Context ctx, float d, String title, String desc) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x14FFFFFF);
        bg.setStroke((int) Math.max(1, d), 0x33FFFFFF);
        bg.setCornerRadius(10 * d);
        box.setBackground(bg);
        box.setPadding((int) (6 * d), (int) (8 * d), (int) (6 * d), (int) (8 * d));

        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(12f);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        box.addView(t);

        TextView s = new TextView(ctx);
        s.setText(desc);
        s.setTextColor(0xFFD4D4D8);
        s.setTextSize(10.5f);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, (int) (3 * d), 0, 0);
        box.addView(s);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginStart((int) (4 * d));
        lp.setMarginEnd((int) (4 * d));
        box.setLayoutParams(lp);
        return box;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (onboardingLayer != null && onboardingLayer.getVisibility() == VISIBLE) {
            return true;
        }
        if (locked) {
            if (event.getActionMasked() == MotionEvent.ACTION_UP && callbacks != null) {
                callbacks.onLockedTap();
            }
            return true;
        }
        // Let taps in bottom 72dp control bar pass through to Media3 PlayerView when controller is visible
        float d = getResources().getDisplayMetrics().density;
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                && controllerHostView instanceof androidx.media3.ui.PlayerView
                && ((androidx.media3.ui.PlayerView) controllerHostView).isControllerFullyVisible()
                && event.getY() > getHeight() - (76f * d)) {
            return false;
        }
        int pointerCount = event.getPointerCount();
        if (pointerCount >= 2 && pinchRotateEnabled && !careMode) {
            dragMode = DragMode.MULTI_TOUCH;
            scaleDetector.onTouchEvent(event);
            handleTwoFingerRotation(event);
            return true;
        }

        gestureDetector.onTouchEvent(event);
        int action = event.getActionMasked();

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                lastTouchY = event.getY();
                dragMode = DragMode.NONE;
                trackingRotation = false;
                if (callbacks != null) {
                    seekStartPosMs = callbacks.getCurrentPositionMs();
                    seekPendingTargetMs = seekStartPosMs;
                }
                if (getContext() instanceof Activity) {
                    WindowManager.LayoutParams wlp = ((Activity) getContext()).getWindow().getAttributes();
                    startBrightness = wlp.screenBrightness < 0 ? 0.5f : wlp.screenBrightness;
                }
                AudioManager am = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    maxVolume = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                    startVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                if (isLongPressSpeedActive || dragMode == DragMode.MULTI_TOUCH) return true;
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                float slop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop() * (careMode ? 2f : 1f);

                if (dragMode == DragMode.NONE) {
                    if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.25f && horizontalSeekEnabled) {
                        dragMode = DragMode.HORIZONTAL_SEEK;
                    } else if (Math.abs(dy) > slop && Math.abs(dy) >= Math.abs(dx) && pageScrollEnabled) {
                        dragMode = DragMode.PAGE_SCROLL;
                        // Replay the full distance from DOWN so the slop
                        // dead-zone is not swallowed: 1:1 from first move.
                        lastTouchY = downY;
                    } else if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx) * 1.25f && brightnessVolumeEnabled) {
                        dragMode = (downX < getWidth() * 0.5f) ? DragMode.LEFT_BRIGHTNESS : DragMode.RIGHT_VOLUME;
                    }
                }

                if (dragMode == DragMode.PAGE_SCROLL && callbacks != null) {
                    float step = lastTouchY - event.getY();
                    lastTouchY = event.getY();
                    if (step != 0f) callbacks.onPageScrollDrag(step);
                } else if (dragMode == DragMode.HORIZONTAL_SEEK && callbacks != null) {
                    float ratio = dx / Math.max(1f, getWidth());
                    long deltaMs = (long) (ratio * 90_000L);
                    long dur = callbacks.getDurationMs();
                    long target = Math.max(0, seekStartPosMs + deltaMs);
                    if (dur > 0) target = Math.min(dur, target);
                    seekPendingTargetMs = target;
                    callbacks.onSeekDeltaPreview(target, target - seekStartPosMs);
                    String sign = deltaMs >= 0 ? "+" : "-";
                    showCenterHud(formatMs(target) + " (" + sign + formatMs(Math.abs(deltaMs)) + ")");
                } else if (dragMode == DragMode.LEFT_BRIGHTNESS && getContext() instanceof Activity) {
                    float delta = -dy / Math.max(1f, getHeight() * 0.85f);
                    float nextB = Math.max(0.02f, Math.min(1.0f, startBrightness + delta));
                    WindowManager.LayoutParams wlp = ((Activity) getContext()).getWindow().getAttributes();
                    wlp.screenBrightness = nextB;
                    ((Activity) getContext()).getWindow().setAttributes(wlp);
                    showCenterHud("亮度 " + Math.round(nextB * 100) + "%");
                } else if (dragMode == DragMode.RIGHT_VOLUME) {
                    AudioManager am2 = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
                    if (am2 != null) {
                        float delta = -dy / Math.max(1f, getHeight() * 0.85f);
                        int nextVol = Math.max(0, Math.min(maxVolume, Math.round(startVolume + delta * maxVolume)));
                        am2.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0);
                        showCenterHud("音量 " + Math.round((nextVol * 100f) / maxVolume) + "%");
                    }
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                trackingRotation = false;
                if (isLongPressSpeedActive) {
                    isLongPressSpeedActive = false;
                    tvTopSpeedPill.setVisibility(GONE);
                    if (callbacks != null) callbacks.onTempSpeedEnd();
                } else if (dragMode == DragMode.HORIZONTAL_SEEK && callbacks != null) {
                    callbacks.onSeekCommit(seekPendingTargetMs);
                } else if (dragMode == DragMode.PAGE_SCROLL && callbacks != null) {
                    lastPageScrollEndMs = System.currentTimeMillis();
                    callbacks.onPageScrollEnd();
                }
                dragMode = DragMode.NONE;
                return true;
        }
        return super.onTouchEvent(event);
    }

    private void handleTwoFingerRotation(MotionEvent event) {
        if (event.getPointerCount() < 2 || transformTarget == null) return;
        float angle = (float) Math.toDegrees(Math.atan2(
                event.getY(1) - event.getY(0),
                event.getX(1) - event.getX(0)));
        if (!trackingRotation) {
            prevTwoFingerAngle = angle;
            trackingRotation = true;
            return;
        }
        float delta = angle - prevTwoFingerAngle;
        if (delta > 180f) delta -= 360f;
        if (delta < -180f) delta += 360f;
        prevTwoFingerAngle = angle;

        currentRotation = (currentRotation + delta) % 360f;
        if (currentRotation < 0) currentRotation += 360f;
        // Soft magnetic snap near 0 / 90 / 180 / 270 degrees
        float snapped = currentRotation;
        for (float anchor : new float[]{0f, 90f, 180f, 270f, 360f}) {
            if (Math.abs(currentRotation - anchor) < 6f) {
                snapped = anchor % 360f;
                break;
            }
        }
        transformTarget.animate().cancel();
        transformTarget.setRotation(snapped);
        applyTransform();
        showCenterHud(String.format("画面缩放 %.2fx · %d°", currentScale, Math.round(snapped)));
    }

    private void applyTransform() {
        if (transformTarget != null) {
            transformTarget.animate().cancel();
            transformTarget.setScaleX(currentScale);
            transformTarget.setScaleY(currentScale);
        }
        boolean modified = Math.abs(currentScale - 1.0f) > 0.04f || Math.abs(currentRotation % 360f) > 3f;
        tvResetTransform.setVisibility(modified ? VISIBLE : GONE);
    }

    private void showCenterHud(String text) {
        handler.removeCallbacks(hideHudRunnable);
        tvCenterHud.animate().cancel();
        tvCenterHud.setText(text);
        tvCenterHud.setAlpha(1f);
        tvCenterHud.setVisibility(VISIBLE);
        handler.postDelayed(hideHudRunnable, 700);
    }

    private static TextView makePill(Context ctx, float d, int bgColor) {
        TextView tv = new TextView(ctx);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(12.5f);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setStroke((int) Math.max(1, d), 0x26FFFFFF);
        bg.setCornerRadius(999 * d);
        tv.setBackground(bg);
        tv.setPadding((int) (14 * d), (int) (7 * d), (int) (14 * d), (int) (7 * d));
        return tv;
    }

    private static String formatMs(long ms) {
        long totalSec = Math.max(0, ms / 1000);
        long m = totalSec / 60;
        long s = totalSec % 60;
        return String.format("%02d:%02d", m, s);
    }
}

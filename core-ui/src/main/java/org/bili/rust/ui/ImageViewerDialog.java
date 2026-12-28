package org.bili.rust.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Full-screen image viewer: swipe between images, pinch/double-tap zoom, vertical dismiss, save. */
public final class ImageViewerDialog {
    private ImageViewerDialog() {}

    // Gesture tuning constants (kept package-visible so pure logic can be unit tested).
    static final float DOUBLE_TAP_ZOOM = 2.5f;
    static final long DOUBLE_TAP_ANIM_MS = 220L;
    static final float ZOOM_MIN = 1f;
    static final float ZOOM_MAX = 4f;
    static final float ZOOMED_THRESHOLD = 1.001f;
    static final float VERTICAL_DISMISS_THRESHOLD_DP = 120f;
    static final float VERTICAL_FLING_THRESHOLD_DP_PER_SEC = 800f;
    static final float VERTICAL_DOMINANCE_RATIO = 1.2f;
    static final long BOUNCE_ANIM_MS = 180L;
    static final long TOOLBAR_FADE_MS = 180L;
    static final int DIR_UNDECIDED = 0;
    static final int DIR_HORIZONTAL = 1;
    static final int DIR_VERTICAL = 2;

    interface GestureHost {
        void setBackgroundDim(float progress);
        void animateBackgroundOpaque(long durationMs);
        void dismissViewer();
        void toggleToolbar();
    }

    public static void show(Context ctx, List<String> urls, int startIndex) {
        if (ctx == null || urls == null || urls.isEmpty()) return;
        List<String> clean = new ArrayList<>();
        for (String u : urls) if (u != null && !u.isEmpty()) clean.add(u);
        if (clean.isEmpty()) return;
        int start = Math.max(0, Math.min(startIndex, clean.size() - 1));

        Dialog dialog = new Dialog(ctx, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        FrameLayout root = new FrameLayout(ctx);
        root.setBackgroundColor(Color.BLACK);

        RecyclerView pager = new RecyclerView(ctx);
        LinearLayoutManager lm = new LinearLayoutManager(ctx, LinearLayoutManager.HORIZONTAL, false);
        pager.setLayoutManager(lm);
        pager.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        new PagerSnapHelper().attachToRecyclerView(pager);
        root.addView(pager, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout toolbar = new FrameLayout(ctx);
        toolbar.setClickable(false);
        toolbar.setFocusable(false);
        root.addView(toolbar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView counter = new TextView(ctx);
        counter.setTextColor(Color.WHITE);
        counter.setTextSize(13f);
        counter.setText((start + 1) + " / " + clean.size());
        FrameLayout.LayoutParams counterLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        counterLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        counterLp.bottomMargin = dp(ctx, 28);
        toolbar.addView(counter, counterLp);
        pager.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrollStateChanged(@NonNull RecyclerView rv, int state) {
                if (state == RecyclerView.SCROLL_STATE_IDLE) {
                    int pos = lm.findFirstCompletelyVisibleItemPosition();
                    if (pos < 0) pos = lm.findFirstVisibleItemPosition();
                    if (pos >= 0) counter.setText((pos + 1) + " / " + clean.size());
                }
            }
        });

        ImageView close = IconHelper.iconButton(ctx, R.drawable.ic_line_close,
                Color.WHITE, 24, 12, "关闭");
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48));
        closeLp.gravity = Gravity.TOP | Gravity.START;
        closeLp.topMargin = dp(ctx, 24);
        closeLp.setMarginStart(dp(ctx, 12));
        close.setOnClickListener(v -> dialog.dismiss());
        toolbar.addView(close, closeLp);

        TextView save = button(ctx, "保存");
        FrameLayout.LayoutParams saveLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 48));
        saveLp.gravity = Gravity.TOP | Gravity.END;
        saveLp.topMargin = dp(ctx, 24);
        saveLp.setMarginEnd(dp(ctx, 12));
        save.setOnClickListener(v -> {
            int pos = lm.findFirstCompletelyVisibleItemPosition();
            if (pos < 0) pos = lm.findFirstVisibleItemPosition();
            if (pos < 0) pos = start;
            saveImage(ctx, clean.get(pos));
        });
        toolbar.addView(save, saveLp);

        ViewerUi ui = new ViewerUi(root, dialog, toolbar);
        pager.setAdapter(new Adapter(clean, ui));
        pager.scrollToPosition(start);

        DisplaySafeAreaHelper.applySafePadding(root);
        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            // Let the root background alpha genuinely fade to reveal what is behind the dialog.
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        dialog.show();
        MotionHelper.zoomIn(root);
    }

    private static TextView button(Context ctx, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(15f);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0);
        tv.setBackgroundResource(android.R.drawable.list_selector_background);
        return tv;
    }

    // ---- Pure gesture logic (unit-testable) ----

    static float clamp01(float v) {
        if (v < 0f) return 0f;
        if (v > 1f) return 1f;
        return v;
    }

    /** Vertical drag dismiss decision: distance reaches threshold OR fling speed is fast enough. */
    static boolean shouldDismissVertical(float dy, float vy, float thresholdPx, float flingVelocityPx) {
        return Math.abs(dy) >= thresholdPx || Math.abs(vy) >= flingVelocityPx;
    }

    /** 0 at rest, 1 at dismiss threshold (clamped). */
    static float verticalDismissProgress(float dy, float thresholdPx) {
        if (thresholdPx <= 0f) return 0f;
        return clamp01(Math.abs(dy) / thresholdPx);
    }

    /** Background alpha (0..255) for a given fade progress (0 opaque, 1 transparent). */
    static int backgroundAlphaForProgress(float progress) {
        return Math.round(255f * (1f - clamp01(progress)));
    }

    /**
     * Single-finger direction arbitration: vertical must clearly dominate (ratio > 1.2)
     * before locking into vertical dismiss; otherwise horizontal paging owns the gesture.
     */
    static int decideDragDirection(float totalDx, float totalDy, float touchSlop) {
        float ax = Math.abs(totalDx);
        float ay = Math.abs(totalDy);
        if (Math.max(ax, ay) <= touchSlop) return DIR_UNDECIDED;
        if (ay > ax * VERTICAL_DOMINANCE_RATIO) return DIR_VERTICAL;
        return DIR_HORIZONTAL;
    }

    /**
     * Computes translation needed to keep the displayed image inside the view bounds.
     * If the image is smaller than the view on an axis, it is centered on that axis.
     * Returns {dx, dy}.
     */
    static float[] clampOffsets(float left, float top, float right, float bottom,
                                float viewLeft, float viewTop, float viewRight, float viewBottom) {
        float dx;
        float dy;
        float dispW = right - left;
        float dispH = bottom - top;
        float viewW = viewRight - viewLeft;
        float viewH = viewBottom - viewTop;
        if (dispW <= viewW) {
            dx = (viewLeft + viewRight) / 2f - (left + right) / 2f;
        } else if (left > viewLeft) {
            dx = viewLeft - left;
        } else if (right < viewRight) {
            dx = viewRight - right;
        } else {
            dx = 0f;
        }
        if (dispH <= viewH) {
            dy = (viewTop + viewBottom) / 2f - (top + bottom) / 2f;
        } else if (top > viewTop) {
            dy = viewTop - top;
        } else if (bottom < viewBottom) {
            dy = viewBottom - bottom;
        } else {
            dy = 0f;
        }
        return new float[]{dx, dy};
    }

    private static void saveImage(Context ctx, String url) {
        M3Feedback.snackbar(ctx, "正在保存原图…", Toast.LENGTH_SHORT).show();
        // Save the original file bytes, not a recompressed sampled bitmap.
        ImageLoader.downloadOriginal(url, bytes -> {
            boolean ok = bytes != null && bytes.length > 0 && writeBytesToGallery(ctx, bytes);
            toastMain(ctx, ok ? "原图已保存到相册" : "保存失败");
        });
    }

    private static boolean writeBytesToGallery(Context ctx, byte[] bytes) {
        try {
            String mime = "image/jpeg";
            String ext = ".jpg";
            if (bytes.length > 8 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P') {
                mime = "image/png"; ext = ".png";
            } else if (bytes.length > 12 && bytes[8] == 'W' && bytes[9] == 'E') {
                mime = "image/webp"; ext = ".webp";
            } else if (bytes.length > 6 && bytes[0] == 'G' && bytes[1] == 'I') {
                mime = "image/gif"; ext = ".gif";
            }
            String name = "bilirust_" + System.currentTimeMillis() + ext;
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            values.put(MediaStore.Images.Media.MIME_TYPE, mime);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/BiliRust");
            }
            Uri uri = ctx.getContentResolver()
                    .insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) return false;
            try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
                if (os == null) return false;
                os.write(bytes);
                return true;
            }
        } catch (Throwable t) {
            return false;
        }
    }

    private static void toastMain(Context ctx, String msg) {
        new android.os.Handler(android.os.Looper.getMainLooper())
                .post(() -> M3Feedback.snackbar(ctx, msg, Toast.LENGTH_SHORT).show());
    }

    private static boolean writeToGallery(Context ctx, Bitmap bmp) {
        try {
            String name = "bilirust_" + System.currentTimeMillis() + ".jpg";
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/BiliRust");
            }
            Uri uri = ctx.getContentResolver()
                    .insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) return false;
            try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
                return os != null && bmp.compress(Bitmap.CompressFormat.JPEG, 92, os);
            }
        } catch (Throwable t) {
            return false;
        }
    }

    private static int dp(Context ctx, float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    /** Root background fade + toolbar show/hide coordination for one dialog. */
    private static final class ViewerUi implements GestureHost {
        private final View root;
        private final Dialog dialog;
        private final View toolbar;
        private float bgDim;
        private ValueAnimator bgAnimator;
        private boolean toolbarVisible = true;

        ViewerUi(View root, Dialog dialog, View toolbar) {
            this.root = root;
            this.dialog = dialog;
            this.toolbar = toolbar;
        }

        @Override public void setBackgroundDim(float progress) {
            cancelBgAnim();
            bgDim = clamp01(progress);
            applyBackground();
        }

        @Override public void animateBackgroundOpaque(long durationMs) {
            cancelBgAnim();
            if (bgDim <= 0f) {
                applyBackground();
                return;
            }
            bgAnimator = ValueAnimator.ofFloat(bgDim, 0f);
            bgAnimator.setDuration(durationMs);
            bgAnimator.setInterpolator(new DecelerateInterpolator());
            bgAnimator.addUpdateListener(a -> {
                bgDim = (Float) a.getAnimatedValue();
                applyBackground();
            });
            bgAnimator.start();
        }

        private void cancelBgAnim() {
            if (bgAnimator != null) {
                bgAnimator.removeAllUpdateListeners();
                bgAnimator.cancel();
                bgAnimator = null;
            }
        }

        private void applyBackground() {
            int alpha = backgroundAlphaForProgress(bgDim);
            root.setBackgroundColor(Color.argb(alpha, 0, 0, 0));
        }

        @Override public void dismissViewer() {
            dialog.dismiss();
        }

        @Override public void toggleToolbar() {
            toolbar.animate().cancel();
            if (toolbarVisible) {
                toolbarVisible = false;
                toolbar.animate()
                        .alpha(0f)
                        .setDuration(TOOLBAR_FADE_MS)
                        .withEndAction(() -> {
                            if (!toolbarVisible) toolbar.setVisibility(View.GONE);
                        })
                        .start();
            } else {
                toolbarVisible = true;
                toolbar.setVisibility(View.VISIBLE);
                toolbar.animate()
                        .alpha(1f)
                        .setDuration(TOOLBAR_FADE_MS)
                        .start();
            }
        }
    }

    private static final class Adapter extends RecyclerView.Adapter<Adapter.Holder> {
        private final List<String> urls;
        private final GestureHost host;
        Adapter(List<String> urls, GestureHost host) { this.urls = urls; this.host = host; }

        @NonNull @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ZoomImageView iv = new ZoomImageView(parent.getContext(), host);
            iv.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return new Holder(iv);
        }

        @Override public void onBindViewHolder(@NonNull Holder h, int position) {
            h.iv.resetZoom();
            ImageLoader.loadFull(h.iv, urls.get(position));
            // Neighbours preload at 普清 tier only (low priority), so
            // swiping paints instantly without stealing bandwidth
            // from the current original.
            if (position > 0) {
                ImageLoader.prefetchFullPreview(h.iv.getContext(), urls.get(position - 1));
            }
            if (position + 1 < urls.size()) {
                ImageLoader.prefetchFullPreview(h.iv.getContext(), urls.get(position + 1));
            }
        }

        @Override public int getItemCount() { return urls.size(); }

        static final class Holder extends RecyclerView.ViewHolder {
            final ZoomImageView iv;
            Holder(ZoomImageView iv) { super(iv); this.iv = iv; }
        }
    }

    /** ImageView with pinch zoom, animated double-tap zoom, bounded pan, vertical dismiss. */
    static final class ZoomImageView extends ImageView {
        private static final int LOCKED = 3;
        private static final int PINCH = 4;

        private final Matrix matrix = new Matrix();
        private final ScaleGestureDetector scaleDetector;
        private final GestureDetector gestureDetector;
        private final GestureHost host;
        private final int touchSlop;
        private final float dismissThresholdPx;
        private final float flingThresholdPx;
        private float scale = 1f;
        private boolean panning;
        private boolean panAnchorPending;
        private int dragDir = DIR_UNDECIDED;
        private boolean suppressTouchDrag;
        private boolean hadMultiTouch;
        private float downX;
        private float downY;
        private float lastX;
        private float lastY;
        private VelocityTracker velocityTracker;
        private ValueAnimator zoomAnimator;

        ZoomImageView(Context ctx, GestureHost host) {
            super(ctx);
            this.host = host;
            setScaleType(ScaleType.FIT_CENTER);
            touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
            float density = ctx.getResources().getDisplayMetrics().density;
            dismissThresholdPx = VERTICAL_DISMISS_THRESHOLD_DP * density;
            flingThresholdPx = VERTICAL_FLING_THRESHOLD_DP_PER_SEC * density;
            scaleDetector = new ScaleGestureDetector(ctx,
                    new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override public boolean onScaleBegin(ScaleGestureDetector d) {
                            hadMultiTouch = true;
                            cancelVerticalDrag();
                            dragDir = PINCH;
                            panning = false;
                            disallowParentIntercept(true);
                            return true;
                        }

                        @Override public boolean onScale(ScaleGestureDetector d) {
                            float next = Math.max(ZOOM_MIN,
                                    Math.min(ZOOM_MAX, scale * d.getScaleFactor()));
                            if (next <= ZOOMED_THRESHOLD) {
                                // Pinched back to 1x: snap back to centered FIT_CENTER.
                                if (scale > ZOOMED_THRESHOLD || getScaleType() != ScaleType.FIT_CENTER) {
                                    applyResetMatrix();
                                }
                                return true;
                            }
                            cancelZoomAnimator();
                            if (getScaleType() != ScaleType.MATRIX) {
                                matrix.set(fitCenterMatrix());
                                setScaleType(ScaleType.MATRIX);
                            }
                            float factor = next / scale;
                            scale = next;
                            matrix.postScale(factor, factor, d.getFocusX(), d.getFocusY());
                            clampMatrix();
                            setImageMatrix(matrix);
                            return true;
                        }
                    });
            gestureDetector = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent e) { return true; }

                @Override public boolean onDoubleTap(MotionEvent e) {
                    suppressTouchDrag = true;
                    cancelVerticalDrag();
                    dragDir = LOCKED;
                    panning = false;
                    disallowParentIntercept(true);
                    if (scale > ZOOMED_THRESHOLD) {
                        animateZoomTo(1f, 0f, 0f);
                    } else {
                        animateZoomTo(DOUBLE_TAP_ZOOM, e.getX(), e.getY());
                    }
                    return true;
                }

                @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                    if (!hadMultiTouch && dragDir == DIR_UNDECIDED) {
                        host.toggleToolbar();
                    }
                    return true;
                }
            });
            gestureDetector.setIsLongpressEnabled(false);
        }

        void resetZoom() {
            cancelZoomAnimator();
            applyResetMatrix();
            animate().cancel();
            setTranslationY(0f);
            dragDir = DIR_UNDECIDED;
            panning = false;
            panAnchorPending = false;
            suppressTouchDrag = false;
            hadMultiTouch = false;
            recycleVelocityTracker();
            host.setBackgroundDim(0f);
        }

        /** Resets matrix/scale to centered 1x without touching touch state. */
        private void applyResetMatrix() {
            cancelZoomAnimator();
            scale = ZOOM_MIN;
            matrix.reset();
            setScaleType(ScaleType.FIT_CENTER);
            setImageMatrix(matrix);
        }

        private Matrix fitCenterMatrix() {
            Matrix m = new Matrix();
            Drawable d = getDrawable();
            if (d == null || getWidth() <= 0 || getHeight() <= 0) return m;
            int dw = d.getIntrinsicWidth();
            int dh = d.getIntrinsicHeight();
            if (dw <= 0 || dh <= 0) return m;
            int vw = getWidth() - getPaddingLeft() - getPaddingRight();
            int vh = getHeight() - getPaddingTop() - getPaddingBottom();
            if (vw <= 0 || vh <= 0) return m;
            float s = Math.min((float) vw / dw, (float) vh / dh);
            float dx = getPaddingLeft() + (vw - dw * s) / 2f;
            float dy = getPaddingTop() + (vh - dh * s) / 2f;
            m.setScale(s, s);
            m.postTranslate(dx, dy);
            return m;
        }

        private Matrix currentDisplayMatrix() {
            if (getScaleType() == ScaleType.MATRIX) return new Matrix(matrix);
            return fitCenterMatrix();
        }

        private void clampMatrix() {
            clampMatrixInPlace(matrix);
        }

        private void clampMatrixInPlace(Matrix m) {
            Drawable d = getDrawable();
            if (d == null || getWidth() <= 0 || getHeight() <= 0) return;
            int dw = d.getIntrinsicWidth();
            int dh = d.getIntrinsicHeight();
            if (dw <= 0 || dh <= 0) return;
            RectF r = new RectF(0f, 0f, dw, dh);
            m.mapRect(r);
            float[] off = clampOffsets(
                    r.left, r.top, r.right, r.bottom,
                    getPaddingLeft(), getPaddingTop(),
                    getWidth() - getPaddingRight(), getHeight() - getPaddingBottom());
            if (off[0] != 0f || off[1] != 0f) {
                m.postTranslate(off[0], off[1]);
            }
        }

        private void cancelZoomAnimator() {
            if (zoomAnimator != null) {
                zoomAnimator.removeAllUpdateListeners();
                zoomAnimator.removeAllListeners();
                zoomAnimator.cancel();
                zoomAnimator = null;
            }
        }

        private void animateZoomTo(final float targetScale, float focusX, float focusY) {
            cancelZoomAnimator();
            final Matrix start = currentDisplayMatrix();
            final Matrix end = fitCenterMatrix();
            if (targetScale > ZOOMED_THRESHOLD) {
                end.postScale(targetScale, targetScale, focusX, focusY);
                clampMatrixInPlace(end);
            }
            final float startScale = scale;
            final float[] a = new float[9];
            final float[] b = new float[9];
            final float[] cur = new float[9];
            start.getValues(a);
            end.getValues(b);
            ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(DOUBLE_TAP_ANIM_MS);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(animation -> {
                float f = (Float) animation.getAnimatedValue();
                for (int i = 0; i < 9; i++) cur[i] = a[i] + (b[i] - a[i]) * f;
                matrix.setValues(cur);
                scale = startScale + (targetScale - startScale) * f;
                setScaleType(ScaleType.MATRIX);
                setImageMatrix(matrix);
            });
            anim.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                    if (zoomAnimator != animation) return;
                    zoomAnimator = null;
                    if (targetScale <= ZOOMED_THRESHOLD) {
                        applyResetMatrix();
                    } else {
                        scale = targetScale;
                        matrix.set(end);
                        clampMatrix();
                        setScaleType(ScaleType.MATRIX);
                        setImageMatrix(matrix);
                    }
                }
            });
            zoomAnimator = anim;
            anim.start();
        }

        @Override public void setImageDrawable(Drawable drawable) {
            super.setImageDrawable(drawable);
            // Keep progressive placeholder -> original replacement working: at 1x FIT_CENTER
            // handles new drawable bounds automatically; if zoomed, rebuild around new size.
            if (matrix == null || scale <= ZOOMED_THRESHOLD) return;
            if (drawable == null || getWidth() <= 0 || getHeight() <= 0) return;
            matrix.set(fitCenterMatrix());
            matrix.postScale(scale, scale, getWidth() / 2f, getHeight() / 2f);
            clampMatrix();
            setScaleType(ScaleType.MATRIX);
            setImageMatrix(matrix);
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (scale > ZOOMED_THRESHOLD && getDrawable() != null && w > 0 && h > 0) {
                matrix.set(fitCenterMatrix());
                matrix.postScale(scale, scale, w / 2f, h / 2f);
                clampMatrix();
                setScaleType(ScaleType.MATRIX);
                setImageMatrix(matrix);
            }
        }

        private void disallowParentIntercept(boolean disallow) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(disallow);
        }

        private void recycleVelocityTracker() {
            if (velocityTracker != null) {
                velocityTracker.recycle();
                velocityTracker = null;
            }
        }

        private void cancelVerticalDrag() {
            if (getTranslationY() != 0f) {
                animate().cancel();
                setTranslationY(0f);
            }
            host.setBackgroundDim(0f);
        }

        private void panBy(float dx, float dy) {
            if (dx == 0f && dy == 0f) return;
            matrix.postTranslate(dx, dy);
            clampMatrix();
            setScaleType(ScaleType.MATRIX);
            setImageMatrix(matrix);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            scaleDetector.onTouchEvent(e);
            gestureDetector.onTouchEvent(e);
            final int action = e.getActionMasked();

            switch (action) {
                case MotionEvent.ACTION_DOWN: {
                    if (suppressTouchDrag) {
                        // The second tap of a double-tap: keep the zoom animation and ignore drag.
                        disallowParentIntercept(true);
                        dragDir = LOCKED;
                        panning = false;
                        return true;
                    }
                    cancelZoomAnimator();
                    animate().cancel();
                    setTranslationY(0f);
                    hadMultiTouch = false;
                    panAnchorPending = false;
                    recycleVelocityTracker();
                    velocityTracker = VelocityTracker.obtain();
                    velocityTracker.addMovement(e);
                    downX = lastX = e.getX();
                    downY = lastY = e.getY();
                    host.setBackgroundDim(0f);
                    if (scale > ZOOMED_THRESHOLD) {
                        dragDir = LOCKED;
                        panning = true;
                        disallowParentIntercept(true);
                    } else {
                        dragDir = DIR_UNDECIDED;
                        panning = false;
                        disallowParentIntercept(false);
                    }
                    return true;
                }

                case MotionEvent.ACTION_POINTER_DOWN: {
                    hadMultiTouch = true;
                    cancelVerticalDrag();
                    dragDir = PINCH;
                    panning = false;
                    disallowParentIntercept(true);
                    lastX = e.getX();
                    lastY = e.getY();
                    return true;
                }

                case MotionEvent.ACTION_POINTER_UP: {
                    if (e.getPointerCount() == 2) {
                        // One finger left: zoomed -> pan, otherwise stay locked for this sequence.
                        dragDir = LOCKED;
                        panning = scale > ZOOMED_THRESHOLD;
                        panAnchorPending = true;
                        disallowParentIntercept(true);
                    }
                    return true;
                }

                case MotionEvent.ACTION_MOVE: {
                    if (velocityTracker != null) velocityTracker.addMovement(e);
                    if (e.getPointerCount() > 1 || scaleDetector.isInProgress() || dragDir == PINCH) {
                        cancelVerticalDrag();
                        if (dragDir != PINCH) dragDir = PINCH;
                        panning = false;
                        disallowParentIntercept(true);
                        return true;
                    }
                    if (dragDir == LOCKED) {
                        if (panning && scale > ZOOMED_THRESHOLD) {
                            if (panAnchorPending) {
                                lastX = e.getX();
                                lastY = e.getY();
                                panAnchorPending = false;
                                return true;
                            }
                            float dx = e.getX() - lastX;
                            float dy = e.getY() - lastY;
                            lastX = e.getX();
                            lastY = e.getY();
                            panBy(dx, dy);
                        }
                        return true;
                    }
                    if (dragDir == DIR_HORIZONTAL) {
                        // Let RecyclerView intercept and handle paging.
                        return true;
                    }
                    if (dragDir == DIR_VERTICAL) {
                        float dy = e.getY() - downY;
                        setTranslationY(dy);
                        host.setBackgroundDim(verticalDismissProgress(dy, dismissThresholdPx));
                        return true;
                    }
                    // DIR_UNDECIDED: arbitrate initial direction once, then lock.
                    float totalDx = e.getX() - downX;
                    float totalDy = e.getY() - downY;
                    int decided = decideDragDirection(totalDx, totalDy, touchSlop);
                    if (decided == DIR_HORIZONTAL) {
                        dragDir = DIR_HORIZONTAL;
                        disallowParentIntercept(false);
                    } else if (decided == DIR_VERTICAL) {
                        dragDir = DIR_VERTICAL;
                        disallowParentIntercept(true);
                        setTranslationY(totalDy);
                        host.setBackgroundDim(verticalDismissProgress(totalDy, dismissThresholdPx));
                    }
                    return true;
                }

                case MotionEvent.ACTION_UP: {
                    float vy = 0f;
                    if (velocityTracker != null) {
                        velocityTracker.addMovement(e);
                        velocityTracker.computeCurrentVelocity(1000);
                        vy = velocityTracker.getYVelocity();
                    }
                    recycleVelocityTracker();
                    if (dragDir == DIR_VERTICAL) {
                        float dy = getTranslationY();
                        if (shouldDismissVertical(dy, vy, dismissThresholdPx, flingThresholdPx)) {
                            dragDir = DIR_UNDECIDED;
                            panning = false;
                            suppressTouchDrag = false;
                            host.dismissViewer();
                            return true;
                        }
                        animate().translationY(0f)
                                .setDuration(BOUNCE_ANIM_MS)
                                .setInterpolator(new DecelerateInterpolator())
                                .start();
                        host.animateBackgroundOpaque(BOUNCE_ANIM_MS);
                    }
                    dragDir = DIR_UNDECIDED;
                    panning = false;
                    panAnchorPending = false;
                    suppressTouchDrag = false;
                    disallowParentIntercept(false);
                    return true;
                }

                case MotionEvent.ACTION_CANCEL: {
                    recycleVelocityTracker();
                    if (getTranslationY() != 0f) {
                        animate().cancel();
                        setTranslationY(0f);
                    }
                    host.setBackgroundDim(0f);
                    dragDir = DIR_UNDECIDED;
                    panning = false;
                    panAnchorPending = false;
                    suppressTouchDrag = false;
                    disallowParentIntercept(false);
                    return true;
                }

                default:
                    return true;
            }
        }

        @Override protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            cancelZoomAnimator();
            recycleVelocityTracker();
            animate().cancel();
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        }
    }
}

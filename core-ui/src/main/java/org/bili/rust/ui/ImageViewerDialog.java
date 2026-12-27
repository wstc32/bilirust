package org.bili.rust.ui;

import android.app.Dialog;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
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

/** Full-screen image viewer: swipe between images, pinch/double-tap zoom, save. */
public final class ImageViewerDialog {
    private ImageViewerDialog() {}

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
        pager.setAdapter(new Adapter(clean));
        new PagerSnapHelper().attachToRecyclerView(pager);
        root.addView(pager, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pager.scrollToPosition(start);

        TextView counter = new TextView(ctx);
        counter.setTextColor(Color.WHITE);
        counter.setTextSize(13f);
        counter.setText((start + 1) + " / " + clean.size());
        FrameLayout.LayoutParams counterLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        counterLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        counterLp.bottomMargin = dp(ctx, 28);
        root.addView(counter, counterLp);
        pager.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrollStateChanged(@NonNull RecyclerView rv, int state) {
                if (state == RecyclerView.SCROLL_STATE_IDLE) {
                    int pos = lm.findFirstCompletelyVisibleItemPosition();
                    if (pos >= 0) counter.setText((pos + 1) + " / " + clean.size());
                }
            }
        });

        TextView close = button(ctx, "✕");
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48));
        closeLp.gravity = Gravity.TOP | Gravity.START;
        closeLp.topMargin = dp(ctx, 24);
        closeLp.setMarginStart(dp(ctx, 12));
        close.setOnClickListener(v -> dialog.dismiss());
        root.addView(close, closeLp);

        TextView save = button(ctx, "保存");
        FrameLayout.LayoutParams saveLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 48));
        saveLp.gravity = Gravity.TOP | Gravity.END;
        saveLp.topMargin = dp(ctx, 24);
        saveLp.setMarginEnd(dp(ctx, 12));
        save.setOnClickListener(v -> {
            int pos = lm.findFirstCompletelyVisibleItemPosition();
            if (pos < 0) pos = start;
            saveImage(ctx, clean.get(pos));
        });
        root.addView(save, saveLp);

        DisplaySafeAreaHelper.applySafePadding(root);
        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        }
        dialog.show();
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

    private static void saveImage(Context ctx, String url) {
        Toast.makeText(ctx, "正在保存原图…", Toast.LENGTH_SHORT).show();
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
                .post(() -> Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show());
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

    private static final class Adapter extends RecyclerView.Adapter<Adapter.Holder> {
        private final List<String> urls;
        Adapter(List<String> urls) { this.urls = urls; }

        @NonNull @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ZoomImageView iv = new ZoomImageView(parent.getContext());
            iv.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return new Holder(iv);
        }

        @Override public void onBindViewHolder(@NonNull Holder h, int position) {
            h.iv.resetZoom();
            ImageLoader.loadFull(h.iv, urls.get(position));
        }

        @Override public int getItemCount() { return urls.size(); }

        static final class Holder extends RecyclerView.ViewHolder {
            final ZoomImageView iv;
            Holder(ZoomImageView iv) { super(iv); this.iv = iv; }
        }
    }

    /** ImageView with pinch zoom, double-tap zoom and drag while zoomed. */
    static final class ZoomImageView extends ImageView {
        private final Matrix matrix = new Matrix();
        private final ScaleGestureDetector scaleDetector;
        private float scale = 1f;
        private final PointF last = new PointF();
        private boolean dragging;
        private long lastTapMs;

        ZoomImageView(Context ctx) {
            super(ctx);
            setScaleType(ScaleType.FIT_CENTER);
            scaleDetector = new ScaleGestureDetector(ctx,
                    new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override public boolean onScale(ScaleGestureDetector d) {
                            float next = Math.max(1f, Math.min(4f, scale * d.getScaleFactor()));
                            float factor = next / scale;
                            scale = next;
                            matrix.postScale(factor, factor, d.getFocusX(), d.getFocusY());
                            setScaleType(ScaleType.MATRIX);
                            setImageMatrix(matrix);
                            return true;
                        }
                    });
        }

        void resetZoom() {
            scale = 1f;
            matrix.reset();
            setScaleType(ScaleType.FIT_CENTER);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            scaleDetector.onTouchEvent(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    long now = System.currentTimeMillis();
                    if (now - lastTapMs < 300) {
                        if (scale > 1.05f) {
                            resetZoom();
                        } else {
                            scale = 2.2f;
                            matrix.postScale(2.2f, 2.2f, e.getX(), e.getY());
                            setScaleType(ScaleType.MATRIX);
                            setImageMatrix(matrix);
                        }
                        lastTapMs = 0;
                    } else {
                        lastTapMs = now;
                    }
                    last.set(e.getX(), e.getY());
                    dragging = scale > 1.05f;
                    if (dragging && getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    return true;
                }
                case MotionEvent.ACTION_MOVE:
                    if (dragging && e.getPointerCount() == 1) {
                        matrix.postTranslate(e.getX() - last.x, e.getY() - last.y);
                        setImageMatrix(matrix);
                        last.set(e.getX(), e.getY());
                        return true;
                    }
                    return scale > 1.05f;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                    return true;
                default:
                    return true;
            }
        }
    }
}

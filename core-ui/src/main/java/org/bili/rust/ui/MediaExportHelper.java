package org.bili.rust.ui;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.bili.rust.bridge.BiliModels;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shared MediaStore exporter for original video covers, cached videos, and subtitle files.
 * Works across Go, HD, and TV (D-Pad friendly dialogs).
 */
public final class MediaExportHelper {
    private static final ExecutorService IO_EXEC = Executors.newSingleThreadExecutor();
    private static Handler mainHandler;
    private static final String DEFAULT_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private static synchronized void postMain(Runnable r) {
        if (mainHandler == null) {
            mainHandler = new Handler(Looper.getMainLooper());
        }
        mainHandler.post(r);
    }

    public static final class CachedVideoItem {
        public final File file;
        public final String bvid;
        public final String title;
        public final String pic;
        public final int qn;
        public final long sizeBytes;
        public final long lastModifiedMs;

        public CachedVideoItem(File file, String bvid, String title, String pic, int qn,
                               long sizeBytes, long lastModifiedMs) {
            this.file = file;
            this.bvid = bvid;
            this.title = title;
            this.pic = pic;
            this.qn = qn;
            this.sizeBytes = sizeBytes;
            this.lastModifiedMs = lastModifiedMs;
        }
    }

    public interface ExportCallback {
        void onProgress(int percent);
        void onComplete(String displayName);
        void onError(String message);
    }

    private MediaExportHelper() {}

    /**
     * Normalizes protocol-relative / http URLs to https and strips Bilibili CDN resize/format
     * suffixes (everything starting at '@' before any query string) to get the original image.
     */
    public static String stripCoverCdnSuffix(String rawUrl) {
        if (rawUrl == null) return "";
        String url = rawUrl.trim();
        if (url.isEmpty()) return "";
        if (url.startsWith("//")) {
            url = "https:" + url;
        } else if (url.startsWith("http://")) {
            url = "https://" + url.substring(7);
        }
        int qIdx = url.indexOf('?');
        String pathPart = qIdx >= 0 ? url.substring(0, qIdx) : url;
        String queryPart = qIdx >= 0 ? url.substring(qIdx) : "";
        int atIdx = pathPart.lastIndexOf('@');
        if (atIdx > 0 && atIdx > pathPart.lastIndexOf('/')) {
            pathPart = pathPart.substring(0, atIdx);
        }
        return pathPart + queryPart;
    }

    /**
     * Strips illegal filesystem characters, collapses whitespace, trims dots/spaces,
     * and caps length at 80 chars.
     */
    public static String sanitizeFileName(String rawTitle, String fallback) {
        String base = rawTitle != null ? rawTitle : "";
        StringBuilder sb = new StringBuilder(base.length());
        for (int i = 0; i < base.length(); i++) {
            char c = base.charAt(i);
            if (c < 0x20 || c == '\\' || c == '/' || c == ':' || c == '*'
                    || c == '?' || c == '"' || c == '<' || c == '>' || c == '|') {
                sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        String collapsed = sb.toString().replaceAll("\\s+", " ").trim();
        while (collapsed.startsWith(".")) {
            collapsed = collapsed.substring(1).trim();
        }
        while (collapsed.endsWith(".") || collapsed.endsWith(" ")) {
            collapsed = collapsed.substring(0, collapsed.length() - 1).trim();
        }
        if (collapsed.length() > 80) {
            collapsed = collapsed.substring(0, 80).trim();
        }
        if (collapsed.isEmpty()) {
            String fb = fallback != null ? fallback.trim() : "";
            return fb.isEmpty() ? "bilirust_media" : sanitizeFileName(fb, "bilirust_media");
        }
        return collapsed;
    }

    public static String formatSrtFromCues(List<BiliModels.SubtitleCue> cues) {
        if (cues == null || cues.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        int idx = 1;
        for (BiliModels.SubtitleCue cue : cues) {
            if (cue == null || cue.content == null || cue.content.trim().isEmpty()) continue;
            sb.append(idx++).append('\n');
            sb.append(formatSrtTime(Math.max(0L, cue.fromMs)))
                    .append(" --> ")
                    .append(formatSrtTime(Math.max(cue.fromMs, cue.toMs)))
                    .append('\n');
            sb.append(cue.content.trim()).append("\n\n");
        }
        return sb.toString();
    }

    private static String formatSrtTime(long ms) {
        long hours = ms / 3_600_000L;
        long mins = (ms % 3_600_000L) / 60_000L;
        long secs = (ms % 60_000L) / 1000L;
        long millis = ms % 1000L;
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, mins, secs, millis);
    }

    public static void saveCoverToGallery(Context ctx, String rawCoverUrl, String title, String bvid) {
        String originalUrl = stripCoverCdnSuffix(rawCoverUrl);
        if (originalUrl.isEmpty()) {
            M3Feedback.snackbar(ctx, "保存封面失败：封面地址为空", Toast.LENGTH_SHORT).show();
            return;
        }
        Context appCtx = ctx.getApplicationContext();
        M3Feedback.snackbar(ctx, "正在保存原图封面...", Toast.LENGTH_SHORT).show();
        IO_EXEC.execute(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(originalUrl).openConnection();
                conn.setConnectTimeout(10_000);
                conn.setReadTimeout(20_000);
                conn.setRequestProperty("Referer", "https://www.bilibili.com/");
                conn.setRequestProperty("User-Agent", DEFAULT_UA);
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    throw new IllegalStateException("HTTP " + code);
                }
                String contentType = conn.getContentType();
                byte[] bytes;
                try (InputStream in = new BufferedInputStream(conn.getInputStream());
                     ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[16 * 1024];
                    int n;
                    while ((n = in.read(buf)) >= 0) {
                        bos.write(buf, 0, n);
                    }
                    bytes = bos.toByteArray();
                }
                if (bytes.length == 0) {
                    throw new IllegalStateException("封面内容为空");
                }
                String ext = detectImageExt(originalUrl, contentType);
                String mime = extToImageMime(ext);
                String safeName = sanitizeFileName(title, bvid);
                String displayName = safeName + "_cover." + ext;
                writeImageToMediaStore(appCtx, displayName, mime, bytes);
                postMain(() -> M3Feedback.snackbar(ctx, "封面已保存到相册：" + displayName, Toast.LENGTH_LONG).show());
            } catch (Throwable t) {
                String msg = t.getMessage() != null ? t.getMessage() : "网络或存储错误";
                postMain(() -> M3Feedback.snackbar(ctx, "保存封面失败：" + msg, Toast.LENGTH_LONG).show());
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private static String detectImageExt(String url, String contentType) {
        String ct = contentType != null ? contentType.toLowerCase(Locale.ROOT) : "";
        if (ct.contains("png")) return "png";
        if (ct.contains("webp")) return "webp";
        if (ct.contains("gif")) return "gif";
        if (ct.contains("jpeg") || ct.contains("jpg")) return "jpg";
        String lower = url.toLowerCase(Locale.ROOT);
        int q = lower.indexOf('?');
        if (q >= 0) lower = lower.substring(0, q);
        if (lower.endsWith(".png")) return "png";
        if (lower.endsWith(".webp")) return "webp";
        if (lower.endsWith(".gif")) return "gif";
        return "jpg";
    }

    private static String extToImageMime(String ext) {
        switch (ext) {
            case "png": return "image/png";
            case "webp": return "image/webp";
            case "gif": return "image/gif";
            default: return "image/jpeg";
        }
    }

    private static void writeImageToMediaStore(Context appCtx, String displayName, String mime, byte[] bytes) throws Exception {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver cr = appCtx.getContentResolver();
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Images.Media.DISPLAY_NAME, displayName);
            cv.put(MediaStore.Images.Media.MIME_TYPE, mime);
            cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/BiliRust");
            cv.put(MediaStore.Images.Media.IS_PENDING, 1);
            Uri uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) throw new IllegalStateException("无法创建相册条目");
            try (OutputStream out = cr.openOutputStream(uri)) {
                if (out == null) throw new IllegalStateException("无法写入相册文件");
                out.write(bytes);
                out.flush();
            } catch (Exception e) {
                cr.delete(uri, null, null);
                throw e;
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.Images.Media.IS_PENDING, 0);
            cr.update(uri, done, null, null);
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "BiliRust");
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IllegalStateException("无法创建 Pictures/BiliRust 目录");
            }
            File outFile = new File(dir, displayName);
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(outFile))) {
                out.write(bytes);
                out.flush();
            }
            MediaScannerConnection.scanFile(appCtx, new String[]{outFile.getAbsolutePath()}, new String[]{mime}, null);
        }
    }

    public static void writeCacheMeta(File videoFile, String bvid, String title, String pic, int qn) {
        if (videoFile == null) return;
        try {
            File metaFile = metaFileFor(videoFile);
            JSONObject obj = new JSONObject();
            obj.put("bvid", bvid != null ? bvid : "");
            obj.put("title", title != null ? title : "");
            obj.put("pic", pic != null ? pic : "");
            obj.put("qn", qn);
            obj.put("saved_at", System.currentTimeMillis());
            try (FileOutputStream fos = new FileOutputStream(metaFile)) {
                fos.write(obj.toString().getBytes(StandardCharsets.UTF_8));
                fos.flush();
            }
        } catch (Throwable ignored) {}
    }

    private static File metaFileFor(File videoFile) {
        String name = videoFile.getName();
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        return new File(videoFile.getParentFile(), stem + ".meta.json");
    }

    public static List<CachedVideoItem> listCachedVideos(Context ctx) {
        List<CachedVideoItem> out = new ArrayList<>();
        List<File> dirs = new ArrayList<>();
        File extMovies = ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (extMovies != null) dirs.add(extMovies);
        dirs.add(new File(ctx.getFilesDir(), "downloads"));

        for (File dir : dirs) {
            if (dir == null || !dir.exists() || !dir.isDirectory()) continue;
            File[] files = dir.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (!f.isFile()) continue;
                String lower = f.getName().toLowerCase(Locale.ROOT);
                if (!lower.endsWith(".mp4") && !lower.endsWith(".mkv")) continue;
                String stem = f.getName().substring(0, f.getName().lastIndexOf('.'));
                String bvid = stem;
                String title = stem;
                String pic = "";
                int qn = 0;
                File meta = metaFileFor(f);
                if (meta.exists() && meta.isFile()) {
                    try (InputStream in = new FileInputStream(meta);
                         ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = in.read(buf)) >= 0) bos.write(buf, 0, n);
                        JSONObject obj = new JSONObject(new String(bos.toByteArray(), StandardCharsets.UTF_8));
                        String mb = obj.optString("bvid", "");
                        String mt = obj.optString("title", "");
                        if (!mb.isEmpty()) bvid = mb;
                        if (!mt.isEmpty()) title = mt;
                        pic = obj.optString("pic", "");
                        qn = obj.optInt("qn", 0);
                    } catch (Throwable ignored) {}
                }
                out.add(new CachedVideoItem(f, bvid, title, pic, qn, f.length(), f.lastModified()));
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(b.lastModifiedMs, a.lastModifiedMs));
        return out;
    }

    public static void exportCachedVideoToGallery(Context ctx, CachedVideoItem item, ExportCallback cb) {
        if (item == null || item.file == null || !item.file.exists()) {
            if (cb != null) cb.onError("缓存文件不存在");
            return;
        }
        Context appCtx = ctx.getApplicationContext();
        IO_EXEC.execute(() -> {
            try {
                String safeBase = sanitizeFileName(item.title, item.bvid);
                String lowerName = item.file.getName().toLowerCase(Locale.ROOT);
                String ext = lowerName.endsWith(".mkv") ? "mkv" : "mp4";
                String mime = "mkv".equals(ext) ? "video/x-matroska" : "video/mp4";
                String displayName = safeBase + "." + ext;
                long total = Math.max(1L, item.file.length());

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentResolver cr = appCtx.getContentResolver();
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Video.Media.DISPLAY_NAME, displayName);
                    cv.put(MediaStore.Video.Media.MIME_TYPE, mime);
                    cv.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/BiliRust");
                    cv.put(MediaStore.Video.Media.IS_PENDING, 1);
                    Uri uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
                    if (uri == null) throw new IllegalStateException("无法创建相册视频条目");
                    try (InputStream in = new BufferedInputStream(new FileInputStream(item.file));
                         OutputStream out = cr.openOutputStream(uri)) {
                        if (out == null) throw new IllegalStateException("无法打开相册视频写入流");
                        copyWithProgress(in, out, total, cb);
                    } catch (Exception e) {
                        cr.delete(uri, null, null);
                        throw e;
                    }
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.Video.Media.IS_PENDING, 0);
                    cr.update(uri, done, null, null);
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "BiliRust");
                    if (!dir.exists() && !dir.mkdirs()) {
                        throw new IllegalStateException("无法创建 Movies/BiliRust 目录");
                    }
                    File outFile = new File(dir, displayName);
                    try (InputStream in = new BufferedInputStream(new FileInputStream(item.file));
                         OutputStream out = new BufferedOutputStream(new FileOutputStream(outFile))) {
                        copyWithProgress(in, out, total, cb);
                    }
                    MediaScannerConnection.scanFile(appCtx, new String[]{outFile.getAbsolutePath()}, new String[]{mime}, null);
                }
                postMain(() -> {
                    if (cb != null) cb.onComplete(displayName);
                });
            } catch (Throwable t) {
                String msg = t.getMessage() != null ? t.getMessage() : "导出失败";
                postMain(() -> {
                    if (cb != null) cb.onError(msg);
                });
            }
        });
    }

    private static void copyWithProgress(InputStream in, OutputStream out, long totalBytes,
                                         ExportCallback cb) throws Exception {
        byte[] buf = new byte[64 * 1024];
        long copied = 0L;
        int lastPct = -1;
        int n;
        while ((n = in.read(buf)) >= 0) {
            out.write(buf, 0, n);
            copied += n;
            int pct = (int) Math.min(100L, (copied * 100L) / totalBytes);
            if (pct != lastPct) {
                lastPct = pct;
                if (cb != null) {
                    final int report = pct;
                    postMain(() -> cb.onProgress(report));
                }
            }
        }
        out.flush();
    }

    public static void saveSubtitleTextToDownloads(Context ctx, String filenameBase, String srtContent) {
        if (srtContent == null || srtContent.trim().isEmpty()) {
            M3Feedback.snackbar(ctx, "当前没有可保存的字幕内容", Toast.LENGTH_SHORT).show();
            return;
        }
        Context appCtx = ctx.getApplicationContext();
        String displayName = sanitizeFileName(filenameBase, "subtitle") + ".srt";
        byte[] bytes = srtContent.getBytes(StandardCharsets.UTF_8);
        IO_EXEC.execute(() -> {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentResolver cr = appCtx.getContentResolver();
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Downloads.DISPLAY_NAME, displayName);
                    cv.put(MediaStore.Downloads.MIME_TYPE, "application/x-subrip");
                    cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/BiliRust");
                    Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    if (uri == null) throw new IllegalStateException("无法创建下载条目");
                    try (OutputStream out = cr.openOutputStream(uri)) {
                        if (out == null) throw new IllegalStateException("无法写入字幕文件");
                        out.write(bytes);
                        out.flush();
                    }
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "BiliRust");
                    if (!dir.exists() && !dir.mkdirs()) {
                        throw new IllegalStateException("无法创建 Download/BiliRust 目录");
                    }
                    File outFile = new File(dir, displayName);
                    try (OutputStream out = new BufferedOutputStream(new FileOutputStream(outFile))) {
                        out.write(bytes);
                        out.flush();
                    }
                }
                postMain(() -> M3Feedback.snackbar(ctx, "字幕已保存至下载目录：" + displayName, Toast.LENGTH_LONG).show());
            } catch (Throwable t) {
                String msg = t.getMessage() != null ? t.getMessage() : "写入失败";
                postMain(() -> M3Feedback.snackbar(ctx, "保存字幕失败：" + msg, Toast.LENGTH_LONG).show());
            }
        });
    }

    public static void showCachedVideosExportDialog(Context ctx, boolean isTv) {
        List<CachedVideoItem> items = listCachedVideos(ctx);
        if (items.isEmpty()) {
            new MaterialAlertDialogBuilder(ctx)
                    .setTitle("已缓存视频")
                    .setMessage("当前暂无已缓存视频。\n可在视频卡片长按菜单中点击「缓存到本地」。")
                    .setPositiveButton("确定", null)
                    .show();
            return;
        }
        SimpleDateFormat sdf = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
        String[] labels = new String[items.size()];
        for (int i = 0; i < items.size(); i++) {
            CachedVideoItem it = items.get(i);
            double mb = it.sizeBytes / (1024.0 * 1024.0);
            labels[i] = it.title + "\n" + String.format(Locale.US, "%.1f MB · %s", mb, sdf.format(new Date(it.lastModifiedMs)));
        }

        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(ctx)
                .setTitle("已缓存视频（" + items.size() + "）")
                .setItems(labels, (dlg, which) -> {
                    if (which >= 0 && which < items.size()) {
                        showSingleCacheActionDialog(ctx, items.get(which), isTv);
                    }
                })
                .setNegativeButton("关闭", null);
        if (items.size() > 1) {
            b.setPositiveButton("全部导出", (dlg, w) -> exportBatchWithProgress(ctx, items, 0, 0));
        }
        b.show();
    }

    private static void showSingleCacheActionDialog(Context ctx, CachedVideoItem item, boolean isTv) {
        double mb = item.sizeBytes / (1024.0 * 1024.0);
        String msg = String.format(Locale.US, "文件：%s\n大小：%.1f MB\n导出位置：Movies/BiliRust（相册可见）",
                item.bvid, mb);
        new MaterialAlertDialogBuilder(ctx)
                .setTitle(item.title)
                .setMessage(msg)
                .setPositiveButton("导出到相册", (d, w) -> exportSingleWithProgress(ctx, item))
                .setNeutralButton("删除缓存", (d, w) -> {
                    boolean deleted = item.file.delete();
                    File meta = metaFileFor(item.file);
                    if (meta.exists()) meta.delete();
                    M3Feedback.snackbar(ctx, deleted ? "已删除缓存文件" : "删除失败", Toast.LENGTH_SHORT).show();
                    showCachedVideosExportDialog(ctx, isTv);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void exportSingleWithProgress(Context ctx, CachedVideoItem item) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (24 * d), (int) (18 * d), (int) (24 * d), (int) (12 * d));
        TextView tv = new TextView(ctx);
        tv.setText("正在导出：" + item.title + "（0%）");
        box.addView(tv);
        ProgressBar pb = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(0);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.topMargin = (int) (12 * d);
        box.addView(pb, pLp);

        AlertDialog progDlg = new MaterialAlertDialogBuilder(ctx)
                .setTitle("导出到相册")
                .setView(box)
                .setCancelable(false)
                .create();
        progDlg.show();

        exportCachedVideoToGallery(ctx, item, new ExportCallback() {
            @Override
            public void onProgress(int percent) {
                pb.setProgress(percent);
                tv.setText("正在导出：" + item.title + "（" + percent + "%）");
            }

            @Override
            public void onComplete(String displayName) {
                try { progDlg.dismiss(); } catch (Throwable ignored) {}
                M3Feedback.snackbar(ctx, "已导出到相册 Movies/BiliRust/" + displayName, Toast.LENGTH_LONG).show();
            }

            @Override
            public void onError(String message) {
                try { progDlg.dismiss(); } catch (Throwable ignored) {}
                M3Feedback.snackbar(ctx, "导出失败：" + message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private static void exportBatchWithProgress(Context ctx, List<CachedVideoItem> items, int idx, int okCount) {
        if (idx >= items.size()) {
            M3Feedback.snackbar(ctx, "批量导出完成：" + okCount + "/" + items.size() + " 成功", Toast.LENGTH_LONG).show();
            return;
        }
        CachedVideoItem cur = items.get(idx);
        exportCachedVideoToGallery(ctx, cur, new ExportCallback() {
            @Override public void onProgress(int percent) {}
            @Override public void onComplete(String displayName) {
                exportBatchWithProgress(ctx, items, idx + 1, okCount + 1);
            }
            @Override public void onError(String message) {
                exportBatchWithProgress(ctx, items, idx + 1, okCount);
            }
        });
    }
}

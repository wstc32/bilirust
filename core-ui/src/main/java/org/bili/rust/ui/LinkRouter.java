package org.bili.rust.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * In-app link dispatch: share-link variants that can be resolved inside
 * the app stay inside (live room / video / dynamic / UP space / b23.tv
 * short link resolved then re-dispatched); only truly external links
 * fall through to the browser. Used by dynamic body, comments and
 * intro rich text alike.
 */
public final class LinkRouter {
    private LinkRouter() {}

    public interface Host {
        void onVideo(BiliModels.VideoCard card);
        void onLive(long roomId);
        void onDynamic(String idStr);
        void onSpace(long mid);
    }

    public enum Kind { VIDEO, LIVE, DYNAMIC, SPACE, SHORT, EXTERNAL }

    public static final class Target {
        public Kind kind = Kind.EXTERNAL;
        public String bvid = "";
        public long startMs;
        public long roomId;
        public long mid;
        public String dynamicId = "";
        public String url = "";
    }

    private static final Pattern LIVE = Pattern.compile(
            "(?:live\\.bilibili\\.com/|bilibili://live/)(\\d+)");
    private static final Pattern VIDEO_BV = Pattern.compile(
            "(?:bilibili\\.com/video/|bilibili://video/)(BV[0-9A-Za-z]{10})");
    private static final Pattern VIDEO_AV = Pattern.compile(
            "(?:bilibili\\.com/video/av|bilibili://video/)(\\d{1,12})");
    private static final Pattern DYNAMIC = Pattern.compile(
            "(?:t\\.bilibili\\.com/|bilibili\\.com/opus/|bilibili://dynamic/)(\\d+)");
    private static final Pattern SPACE = Pattern.compile(
            "(?:space\\.bilibili\\.com/|bilibili://space/)(\\d+)");
    private static final Pattern SHORT = Pattern.compile(
            "(?:https?://)?(?:b23\\.tv|bili2233\\.cn)/[0-9A-Za-z]+");
    private static final Pattern QUERY_T = Pattern.compile("[?&]t=([0-9]+(?:\\.[0-9]+)?)");

    public static Target parse(String raw) {
        Target t = new Target();
        if (raw == null) return t;
        String url = raw.trim();
        t.url = url;
        if (url.isEmpty()) return t;
        Matcher m = LIVE.matcher(url);
        if (m.find()) {
            t.kind = Kind.LIVE;
            t.roomId = parseLong(m.group(1));
            return t;
        }
        m = VIDEO_BV.matcher(url);
        if (m.find()) {
            t.kind = Kind.VIDEO;
            t.bvid = m.group(1);
            t.startMs = queryStartMs(url);
            return t;
        }
        m = VIDEO_AV.matcher(url);
        if (m.find()) {
            String bvid = DeepLinkHelper.aidToBvid(parseLong(m.group(1)));
            if (!bvid.isEmpty()) {
                t.kind = Kind.VIDEO;
                t.bvid = bvid;
                t.startMs = queryStartMs(url);
                return t;
            }
        }
        m = DYNAMIC.matcher(url);
        if (m.find()) {
            t.kind = Kind.DYNAMIC;
            t.dynamicId = m.group(1);
            return t;
        }
        m = SPACE.matcher(url);
        if (m.find()) {
            t.kind = Kind.SPACE;
            t.mid = parseLong(m.group(1));
            return t;
        }
        if (SHORT.matcher(url).find()) {
            t.kind = Kind.SHORT;
            return t;
        }
        // Bare BV id in text.
        DeepLinkHelper.ParsedTarget deep = DeepLinkHelper.parseText(url);
        if (deep != null && deep.isValid()) {
            if (deep.liveRoomId > 0) {
                t.kind = Kind.LIVE;
                t.roomId = deep.liveRoomId;
            } else {
                t.kind = Kind.VIDEO;
                t.bvid = deep.bvid;
                t.startMs = deep.startMs;
            }
        }
        return t;
    }

    private static long parseLong(String s) {
        try { return Long.parseLong(s); } catch (Throwable e) { return 0L; }
    }

    private static long queryStartMs(String url) {
        Matcher m = QUERY_T.matcher(url);
        if (m.find()) {
            try {
                double sec = Double.parseDouble(m.group(1));
                if (Double.isFinite(sec) && sec >= 0 && sec <= 7L * 24 * 3600) {
                    return Math.round(sec * 1000.0);
                }
            } catch (Throwable ignored) {}
        }
        return 0L;
    }

    public static void dispatch(Context ctx, String rawUrl, Host host) {
        dispatch(ctx, rawUrl, host, 0);
    }

    private static void dispatch(Context ctx, String rawUrl, Host host, int depth) {
        if (ctx == null || rawUrl == null || rawUrl.trim().isEmpty()) return;
        String url = rawUrl.trim();
        if (url.startsWith("//")) url = "https:" + url;
        Target t = parse(url);
        switch (t.kind) {
            case VIDEO:
                if (host != null) {
                    BiliModels.VideoCard card = new BiliModels.VideoCard();
                    card.bvid = t.bvid;
                    card.startMs = t.startMs;
                    host.onVideo(card);
                    return;
                }
                break;
            case LIVE:
                if (host != null && t.roomId > 0) { host.onLive(t.roomId); return; }
                break;
            case DYNAMIC:
                if (host != null && !t.dynamicId.isEmpty()) { host.onDynamic(t.dynamicId); return; }
                break;
            case SPACE:
                if (host != null && t.mid > 0) { host.onSpace(t.mid); return; }
                break;
            case SHORT:
                if (depth < 3) { resolveShort(ctx, url, host, depth); return; }
                break;
            default:
                break;
        }
        openExternal(ctx, url);
    }

    /** Fetch dynamic detail by id and open it in-app. */
    public static void openDynamic(Context ctx, String idStr,
                                   DynamicDetailActivity.OnVideoClick video,
                                   DynamicDetailActivity.OnLiveClick live) {
        openDynamic(ctx, idStr, video, live, false);
    }

    /** Fetch dynamic detail by id and open it in-app, optionally focusing comments. */
    public static void openDynamic(Context ctx, String idStr,
                                   DynamicDetailActivity.OnVideoClick video,
                                   DynamicDetailActivity.OnLiveClick live,
                                   boolean focusComment) {
        if (ctx == null || idStr == null || idStr.isEmpty()) return;
        M3Feedback.snackbar(ctx, "正在打开动态…", Toast.LENGTH_SHORT).show();
        BiliRepository.get(ctx).getDynamicDetail(idStr,
                new BiliRepository.Callback<BiliModels.DynamicItem>() {
                    @Override public void onSuccess(BiliModels.DynamicItem item) {
                        if (item != null) {
                            DynamicDetailActivity.launch(ctx, item, video, live, focusComment);
                        } else {
                            M3Feedback.snackbar(ctx, "动态打开失败", Toast.LENGTH_SHORT).show();
                        }
                    }
                    @Override public void onError(String message) {
                        M3Feedback.snackbar(ctx, "动态打开失败", Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private static void resolveShort(Context ctx, String url, Host host, int depth) {
        String start = url.startsWith("http") ? url : "https://" + url;
        M3Feedback.snackbar(ctx, "正在解析链接…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String resolved = followRedirects(start);
            new Handler(Looper.getMainLooper()).post(() -> {
                if (resolved != null && !resolved.equals(start)) {
                    dispatch(ctx, resolved, host, depth + 1);
                } else {
                    openExternal(ctx, start);
                }
            });
        }, "link-resolve").start();
    }

    static String followRedirects(String start) {
        String current = start;
        for (int i = 0; i < 5; i++) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(current).openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) BiliRust");
                int code = conn.getResponseCode();
                String loc = conn.getHeaderField("Location");
                if (code >= 300 && code < 400 && loc != null && !loc.isEmpty()) {
                    current = new URL(new URL(current), loc).toString();
                    continue;
                }
                return current;
            } catch (Throwable e) {
                return current;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return current;
    }

    public static void openExternal(Context ctx, String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            if (UiPrefs.get(ctx).isForceBrowserEnabled()) {
                intent.addCategory(Intent.CATEGORY_BROWSABLE);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                Intent chooser = Intent.createChooser(intent, "使用浏览器打开");
                ctx.startActivity(chooser);
            } else {
                ctx.startActivity(intent);
            }
        } catch (Exception e) {
            M3Feedback.snackbar(ctx, "无法打开链接", Toast.LENGTH_SHORT).show();
        }
    }
}

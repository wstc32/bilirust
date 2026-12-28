package org.bili.rust.ui;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PiliPlus-inspired One-Tap Jump & Deep Link helper:
 * - Parses BV IDs, video URLs, live room URLs, and deep links (bilibili:// / bilibili.com)
 * - Supports clipboard quick-jump and exact timestamp air-drop (MM:SS / HH:MM:SS / seconds)
 */
public final class DeepLinkHelper {
    private static final Pattern BV_PATTERN = Pattern.compile("(BV[0-9A-Za-z]{10})");
    private static final Pattern AV_PATTERN = Pattern.compile("(?i)(?:^|[^A-Za-z0-9])av(\\d{1,12})(?:$|[^0-9])");
    private static final Pattern BILI_VIDEO_AID_PATTERN = Pattern.compile("(?i)bilibili://video/(\\d{1,12})(?:$|[^0-9])");
    private static final Pattern LIVE_PATTERN = Pattern.compile("live\\.bilibili\\.com/(\\d+)");
    private static final Pattern QUERY_T_PATTERN = Pattern.compile("[?&]t=([0-9]+(?:\\.[0-9]+)?)");
    private static final long MAX_TIMESTAMP_SECONDS = 7L * 24L * 3600L;

    // Standard Bilibili AV <-> BV conversion constants (2024+ 58-base algorithm)
    private static final long BV_XOR_CODE = 23442827791579L;
    private static final long BV_MAX_AID = 1L << 51;
    private static final char[] BV_TABLE = "FcwAPNKTMug3GV5Lj7EJnHpWsx4tb8haYeviqBz6rkCy12mUSDQX9RdoZf".toCharArray();

    private DeepLinkHelper() {}

    public static final class ParsedTarget {
        public String bvid = "";
        public long aid = 0;
        public long liveRoomId = 0;
        public long startMs = 0;

        public boolean isValid() {
            return (bvid != null && !bvid.isEmpty()) || liveRoomId > 0;
        }
    }

    public static String aidToBvid(long aid) {
        if (aid <= 0 || aid >= BV_MAX_AID) return "";
        char[] bytes = new char[]{'B', 'V', '1', '0', '0', '0', '0', '0', '0', '0', '0', '0'};
        long tmp = (BV_MAX_AID | aid) ^ BV_XOR_CODE;
        int idx = 11;
        while (tmp > 0 && idx >= 3) {
            bytes[idx] = BV_TABLE[(int) (tmp % 58L)];
            tmp /= 58L;
            idx--;
        }
        char t = bytes[3]; bytes[3] = bytes[9]; bytes[9] = t;
        t = bytes[4]; bytes[4] = bytes[7]; bytes[7] = t;
        return new String(bytes);
    }

    private static long parseQueryStartMs(String raw) {
        Matcher m = QUERY_T_PATTERN.matcher(raw);
        if (m.find()) {
            try {
                double sec = Double.parseDouble(m.group(1));
                if (Double.isFinite(sec) && sec >= 0 && sec <= MAX_TIMESTAMP_SECONDS) {
                    return Math.round(sec * 1000.0);
                }
            } catch (Throwable ignored) {}
        }
        return 0L;
    }

    public static ParsedTarget parseIntent(Intent intent) {
        if (intent == null) return null;
        String text = intent.getDataString();
        if (text == null || text.isEmpty()) {
            text = intent.getStringExtra(Intent.EXTRA_TEXT);
        }
        return parseText(text);
    }

    public static ParsedTarget parseText(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        ParsedTarget t = new ParsedTarget();
        Matcher bv = BV_PATTERN.matcher(raw);
        if (bv.find()) {
            t.bvid = bv.group(1);
            t.startMs = parseQueryStartMs(raw);
            return t;
        }
        Matcher biliVid = BILI_VIDEO_AID_PATTERN.matcher(raw);
        if (biliVid.find()) {
            try {
                long aid = Long.parseLong(biliVid.group(1));
                String converted = aidToBvid(aid);
                if (!converted.isEmpty()) {
                    t.aid = aid;
                    t.bvid = converted;
                    t.startMs = parseQueryStartMs(raw);
                    return t;
                }
            } catch (Throwable ignored) {}
        }
        Matcher av = AV_PATTERN.matcher(raw);
        if (av.find()) {
            try {
                long aid = Long.parseLong(av.group(1));
                String converted = aidToBvid(aid);
                if (!converted.isEmpty()) {
                    t.aid = aid;
                    t.bvid = converted;
                    t.startMs = parseQueryStartMs(raw);
                    return t;
                }
            } catch (Throwable ignored) {}
        }
        Matcher lv = LIVE_PATTERN.matcher(raw);
        if (lv.find()) {
            try {
                t.liveRoomId = Long.parseLong(lv.group(1));
                return t;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    public static String readClipboardText(Context ctx) {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData clip = cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0 && clip.getItemAt(0).getText() != null) {
                    return clip.getItemAt(0).getText().toString();
                }
            }
        } catch (Throwable ignored) {}
        return "";
    }

    public interface OnTimeJump {
        void onJump(long targetMs);
    }

    public interface OnTargetJump {
        void onJumpTarget(ParsedTarget target);
    }

    /** Show PiliPlus-style One-Tap Air-Drop / Quick Jump dialog inside player. */
    public static void showQuickJumpDialog(Context ctx, long durationMs, OnTimeJump onTimeJump, OnTargetJump onTargetJump) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * d), (int) (14 * d), (int) (20 * d), (int) (6 * d));

        EditText et = M3Inputs.editText(ctx);
        et.setHint("输入空降时间（如 01:23 或 90）或粘贴 BV 号 / 链接");
        et.setSingleLine(true);
        String clip = readClipboardText(ctx);
        ParsedTarget clipTarget = parseText(clip);
        if (clipTarget != null && clipTarget.isValid()) {
            et.setText(clipTarget.bvid.isEmpty() ? ("https://live.bilibili.com/" + clipTarget.liveRoomId) : clipTarget.bvid);
        }
        box.addView(M3Inputs.wrap(ctx, et, "空降时间 / BV 号 / 链接"));

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("一键跳转 / 空降")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("立即跳转", (di, w) -> {
                    String s = et.getText().toString().trim();
                    if (s.isEmpty()) return;
                    ParsedTarget target = parseText(s);
                    if (target != null && target.isValid() && onTargetJump != null) {
                        onTargetJump.onJumpTarget(target);
                        return;
                    }
                    long ms = parseTimestampMs(s);
                    if (ms >= 0 && onTimeJump != null) {
                        if (durationMs > 0 && ms > durationMs) ms = Math.max(0, durationMs - 1000);
                        onTimeJump.onJump(ms);
                    } else {
                        M3Feedback.snackbar(ctx, "格式支持：01:23、1:05:10、纯秒数或 BV 号/链接", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    public static long parseTimestampMs(String raw) {
        if (raw == null) return -1;
        String s = raw.trim().replace('：', ':');
        if (s.isEmpty()) return -1;
        try {
            if (s.matches("^\\d{1,7}$")) {
                long sec = Long.parseLong(s);
                return (sec >= 0 && sec <= MAX_TIMESTAMP_SECONDS) ? sec * 1000L : -1;
            }
            String[] parts = s.split(":", -1);
            if (parts.length == 2) {
                long m = Long.parseLong(parts[0]);
                long sec = Long.parseLong(parts[1]);
                if (m < 0 || sec < 0 || sec >= 60) return -1;
                long total = m * 60L + sec;
                return total <= MAX_TIMESTAMP_SECONDS ? total * 1000L : -1;
            } else if (parts.length == 3) {
                long h = Long.parseLong(parts[0]);
                long m = Long.parseLong(parts[1]);
                long sec = Long.parseLong(parts[2]);
                if (h < 0 || m < 0 || m >= 60 || sec < 0 || sec >= 60) return -1;
                long total = h * 3600L + m * 60L + sec;
                return total <= MAX_TIMESTAMP_SECONDS ? total * 1000L : -1;
            }
        } catch (Throwable ignored) {}
        return -1;
    }
}

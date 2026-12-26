package org.bili.rust.ui;

import android.app.AlertDialog;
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
    private static final Pattern LIVE_PATTERN = Pattern.compile("live\\.bilibili\\.com/(\\d+)");

    private DeepLinkHelper() {}

    public static final class ParsedTarget {
        public String bvid = "";
        public long liveRoomId = 0;
        public long startMs = 0;

        public boolean isValid() {
            return (bvid != null && !bvid.isEmpty()) || liveRoomId > 0;
        }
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
            try {
                Uri uri = Uri.parse(raw.trim());
                String ts = uri.getQueryParameter("t");
                if (ts != null && !ts.isEmpty()) {
                    t.startMs = Math.round(Double.parseDouble(ts) * 1000.0);
                }
            } catch (Throwable ignored) {}
            return t;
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

        EditText et = new EditText(ctx);
        et.setHint("输入空降时间（如 01:23 或 90）或粘贴 BV 号 / 链接");
        et.setSingleLine(true);
        String clip = readClipboardText(ctx);
        ParsedTarget clipTarget = parseText(clip);
        if (clipTarget != null && clipTarget.isValid()) {
            et.setText(clipTarget.bvid.isEmpty() ? ("https://live.bilibili.com/" + clipTarget.liveRoomId) : clipTarget.bvid);
        }
        box.addView(et);

        new AlertDialog.Builder(ctx)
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
                        Toast.makeText(ctx, "格式支持：01:23、1:05:10、纯秒数或 BV 号/链接", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    public static long parseTimestampMs(String raw) {
        if (raw == null) return -1;
        String s = raw.trim().replace('：', ':');
        if (s.matches("^\\d+$")) {
            return Long.parseLong(s) * 1000L;
        }
        String[] parts = s.split(":");
        try {
            if (parts.length == 2) {
                return (Long.parseLong(parts[0]) * 60L + Long.parseLong(parts[1])) * 1000L;
            } else if (parts.length == 3) {
                return (Long.parseLong(parts[0]) * 3600L + Long.parseLong(parts[1]) * 60L + Long.parseLong(parts[2])) * 1000L;
            }
        } catch (Throwable ignored) {}
        return -1;
    }
}

package org.bili.rust.cast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.app.Activity;
import androidx.appcompat.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import com.google.android.material.slider.Slider;
import android.widget.TextView;
import android.widget.Toast;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Dual-mode cast dialog for Phone & Tablet editions:
 * 1. Direct BiliCast to BiliRust TV edition (PIN-aware, persistent dark remote
 *    with live TV status: play/pause, seek, speed, volume, quality, danmaku)
 * 2. Fallback standard DLNA AVTransport (auto-fetches progressive MP4 durl when DASH is active).
 */
public final class CastSenderDialog {
    private CastSenderDialog() {}

    // Dark remote palette (matches the TV cinema theme, readable in any app theme).
    private static final int BG = 0xFF17181C;
    private static final int CARD = 0xFF23242B;
    private static final int CARD_PRESSED = 0xFF2E2F38;
    private static final int PINK = 0xFFFB7299;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int TEXT_DIM = 0xFF9AA0A6;
    private static final int DANGER = 0xFFFF6B6B;

    // ic_line_* artwork is white; always tint (same family as core-ui icons,
    // duplicated here because core-cast does not depend on core-ui).
    private static android.graphics.drawable.Drawable lineIcon(
            Context ctx, int resId, int tint, float sizeDp) {
        android.graphics.drawable.Drawable d =
                androidx.core.content.ContextCompat.getDrawable(ctx, resId);
        if (d == null) return null;
        d = androidx.core.graphics.drawable.DrawableCompat.wrap(d.mutate());
        androidx.core.graphics.drawable.DrawableCompat.setTint(d, tint);
        int s = dp(ctx, sizeDp);
        d.setBounds(0, 0, s, s);
        return d;
    }

    private static void compoundStart(TextView tv, int resId, int tint, float sizeDp) {
        tv.setCompoundDrawablesRelative(
                lineIcon(tv.getContext(), resId, tint, sizeDp), null, null, null);
        tv.setCompoundDrawablePadding(dp(tv.getContext(), 6));
    }

    private static void compoundEnd(TextView tv, int resId, int tint, float sizeDp) {
        tv.setCompoundDrawablesRelative(
                null, null, lineIcon(tv.getContext(), resId, tint, sizeDp), null);
        tv.setCompoundDrawablePadding(dp(tv.getContext(), 6));
    }

    private static int dp(Context ctx, float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    private static GradientDrawable rounded(int color, float radiusDp, Context ctx) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(color);
        g.setCornerRadius(dp(ctx, radiusDp));
        return g;
    }

    private static GradientDrawable circle(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    /** AlertDialog whose window is transparent so the dark rounded content is the card. */
    private static AlertDialog darkDialog(Context ctx, View content) {
        AlertDialog dialog = new MaterialAlertDialogBuilder(ctx).setView(content).create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        return dialog;
    }

    private static LinearLayout darkRoot(Context ctx) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(rounded(BG, 24, ctx));
        int pad = dp(ctx, 20);
        root.setPadding(pad, pad, pad, dp(ctx, 14));
        return root;
    }

    private static TextView text(Context ctx, String s, float sizeSp, int color, boolean bold) {
        TextView tv = new TextView(ctx);
        tv.setText(s);
        tv.setTextSize(sizeSp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(null, android.graphics.Typeface.BOLD);
        return tv;
    }

    private static boolean isContextAlive(Context ctx) {
        if (ctx instanceof Activity) {
            Activity act = (Activity) ctx;
            return !act.isFinishing() && !act.isDestroyed();
        }
        return ctx != null;
    }

    public static void show(
            Context ctx,
            String bvid,
            long cid,
            String title,
            long posMs,
            int qn,
            boolean danmaku,
            String fallbackMediaUrl
    ) {
        show(ctx, bvid, cid, title, posMs, qn, danmaku, fallbackMediaUrl, null);
    }

    public static void show(
            Context ctx,
            String bvid,
            long cid,
            String title,
            long posMs,
            int qn,
            boolean danmaku,
            String fallbackMediaUrl,
            Runnable onCastStarted
    ) {
        BiliRepository repo = BiliRepository.get(ctx);
        LinearLayout layout = darkRoot(ctx);
        layout.addView(text(ctx, "投屏到电视", 18, TEXT, true));

        TextView status = text(ctx, "正在扫描局域网电视版 (BiliCast) 与 DLNA 设备...", 13, TEXT_DIM, false);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(ctx, 8);
        status.setLayoutParams(statusLp);
        layout.addView(status);

        ListView listView = new ListView(ctx);
        listView.setDivider(new ColorDrawable(0xFF2A2B33));
        listView.setDividerHeight(1);
        List<BiliModels.CastDevice> devices = new ArrayList<>();
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(ctx, android.R.layout.simple_list_item_1) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTextColor(TEXT);
                tv.setTextSize(15);
                tv.setPadding(dp(ctx, 4), dp(ctx, 14), dp(ctx, 4), dp(ctx, 14));
                return tv;
            }
        };
        listView.setAdapter(adapter);
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        listLp.topMargin = dp(ctx, 6);
        listView.setLayoutParams(listLp);
        layout.addView(listView);

        TextView cancel = text(ctx, "取消", 15, TEXT_DIM, false);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dp(ctx, 14), 0, dp(ctx, 4));
        layout.addView(cancel);

        WifiManager.MulticastLock lock = acquireMulticastLock(ctx);
        AlertDialog dialog = darkDialog(ctx, layout);
        cancel.setOnClickListener(v -> dialog.dismiss());
        dialog.setOnDismissListener(d -> releaseMulticastLock(lock));

        listView.setOnItemClickListener((parent, view, position, id) -> {
            BiliModels.CastDevice dev = devices.get(position);
            if ("bilicast".equals(dev.protocol)) {
                if (dev.pinRequired) {
                    promptPinAndCast(ctx, repo, dialog, dev, bvid, cid, title, posMs, qn, danmaku, onCastStarted);
                } else {
                    sendBiliCastPlay(ctx, repo, dialog, dev, bvid, cid, title, posMs, qn, danmaku, "", onCastStarted);
                }
            } else {
                castViaDlna(ctx, repo, dialog, dev, bvid, cid, qn, title, fallbackMediaUrl, onCastStarted);
            }
        });

        dialog.show();

        repo.castDiscover(3500, new BiliRepository.Callback<List<BiliModels.CastDevice>>() {
            @Override
            public void onSuccess(List<BiliModels.CastDevice> found) {
                releaseMulticastLock(lock);
                if (!dialog.isShowing() || !isContextAlive(ctx)) return;
                devices.clear();
                adapter.clear();
                if (found.isEmpty()) {
                    status.setText("未发现设备。请确认手机与电视版处于同一 Wi-Fi 局域网，且电视版已打开。");
                } else {
                    status.setText("发现 " + found.size() + " 台设备，点击立即投屏：");
                    for (BiliModels.CastDevice d : found) {
                        devices.add(d);
                        String tag = "bilicast".equals(d.protocol) ? "[直连+弹幕] " : "[DLNA] ";
                        String pinTag = d.pinRequired ? " [PIN]" : "";
                        adapter.add(tag + d.name + pinTag + " (" + d.host + ")");
                    }
                    adapter.notifyDataSetChanged();
                }
            }

            @Override
            public void onError(String message) {
                releaseMulticastLock(lock);
                if (!dialog.isShowing() || !isContextAlive(ctx)) return;
                status.setText("扫描出错: " + message);
            }
        });
    }

    private static void promptPinAndCast(
            Context ctx,
            BiliRepository repo,
            AlertDialog parentDialog,
            BiliModels.CastDevice dev,
            String bvid,
            long cid,
            String title,
            long posMs,
            int qn,
            boolean danmaku,
            Runnable onCastStarted
    ) {
        LinearLayout layout = darkRoot(ctx);
        layout.addView(text(ctx, "需要配对 PIN · " + dev.name, 17, TEXT, true));
        EditText input = new com.google.android.material.textfield.TextInputEditText(ctx);
        input.setHint("请输入电视端显示的配对 PIN");
        input.setHintTextColor(TEXT_DIM);
        input.setTextColor(TEXT);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setBackground(null);
        com.google.android.material.textfield.TextInputLayout inputLayout =
                new com.google.android.material.textfield.TextInputLayout(ctx, null,
                        com.google.android.material.R.attr.textInputOutlinedStyle);
        inputLayout.setHint("配对 PIN");
        inputLayout.setBoxCornerRadii(dp(ctx, 12), dp(ctx, 12), dp(ctx, 12), dp(ctx, 12));
        inputLayout.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inputLp.topMargin = dp(ctx, 14);
        inputLayout.setLayoutParams(inputLp);
        layout.addView(inputLayout);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        TextView cancel = text(ctx, "取消", 15, TEXT_DIM, false);
        cancel.setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 8), dp(ctx, 4));
        TextView ok = text(ctx, "确定投屏", 15, PINK, true);
        ok.setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 4), dp(ctx, 4));
        row.addView(cancel);
        row.addView(ok);
        layout.addView(row);

        AlertDialog dialog = darkDialog(ctx, layout);
        cancel.setOnClickListener(v -> dialog.dismiss());
        ok.setOnClickListener(v -> {
            String pin = input.getText().toString().trim();
            dialog.dismiss();
            sendBiliCastPlay(ctx, repo, parentDialog, dev, bvid, cid, title, posMs, qn, danmaku, pin, onCastStarted);
        });
        dialog.show();
    }

    private static void sendBiliCastPlay(
            Context ctx,
            BiliRepository repo,
            AlertDialog parentDialog,
            BiliModels.CastDevice dev,
            String bvid,
            long cid,
            String title,
            long posMs,
            int qn,
            boolean danmaku,
            String pin,
            Runnable onCastStarted
    ) {
        BiliModels.CastCommand cmd = new BiliModels.CastCommand();
        cmd.cmd = "play";
        cmd.bvid = bvid;
        cmd.cid = cid;
        cmd.title = title;
        cmd.posMs = posMs;
        cmd.qn = qn;
        cmd.danmaku = danmaku;
        cmd.speed = 1.0f;
        cmd.pin = pin;
        repo.castSendCommand(dev.host, dev.port, cmd, new BiliRepository.Callback<String>() {
            @Override
            public void onSuccess(String data) {
                if (!isContextAlive(ctx)) return;
                if (parentDialog.isShowing()) parentDialog.dismiss();
                if (onCastStarted != null) onCastStarted.run();
                CastFeedback.snackbar(ctx, "已投屏至 " + dev.name, Toast.LENGTH_SHORT).show();
                showRemoteController(ctx, dev, pin);
            }

            @Override
            public void onError(String message) {
                if (!isContextAlive(ctx)) return;
                CastFeedback.snackbar(ctx, "投屏失败: " + message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private static void castViaDlna(
            Context ctx,
            BiliRepository repo,
            AlertDialog parentDialog,
            BiliModels.CastDevice dev,
            String bvid,
            long cid,
            int qn,
            String title,
            String fallbackMediaUrl,
            Runnable onCastStarted
    ) {
        if (fallbackMediaUrl != null && !fallbackMediaUrl.isEmpty()) {
            pushDlnaUrl(ctx, repo, parentDialog, dev, fallbackMediaUrl, title, onCastStarted);
            return;
        }
        CastFeedback.snackbar(ctx, "正在获取投屏视频地址...", Toast.LENGTH_SHORT).show();
        repo.getPlayUrlMp4(bvid, cid, qn, new BiliRepository.Callback<String>() {
            @Override
            public void onSuccess(String mp4Url) {
                if (!isContextAlive(ctx)) return;
                pushDlnaUrl(ctx, repo, parentDialog, dev, mp4Url, title, onCastStarted);
            }

            @Override
            public void onError(String message) {
                if (!isContextAlive(ctx)) return;
                CastFeedback.snackbar(ctx, "获取投屏地址失败: " + message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private static void pushDlnaUrl(
            Context ctx,
            BiliRepository repo,
            AlertDialog parentDialog,
            BiliModels.CastDevice dev,
            String mediaUrl,
            String title,
            Runnable onCastStarted
    ) {
        repo.castSendDlna(dev.controlUrl, mediaUrl, title, new BiliRepository.Callback<Boolean>() {
            @Override
            public void onSuccess(Boolean data) {
                if (!isContextAlive(ctx)) return;
                if (parentDialog.isShowing()) parentDialog.dismiss();
                if (onCastStarted != null) onCastStarted.run();
                CastFeedback.snackbar(ctx, "已推送至 " + dev.name, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(String message) {
                if (!isContextAlive(ctx)) return;
                CastFeedback.snackbar(ctx, "DLNA 推送失败: " + message, Toast.LENGTH_LONG).show();
            }
        });
    }

    // ------------------------------------------------------------------ remote

    private static TextView chip(Context ctx, String label, int textColor) {
        TextView tv = text(ctx, label, 14, textColor, true);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(rounded(CARD, 999, ctx));
        tv.setPadding(dp(ctx, 10), dp(ctx, 11), dp(ctx, 10), dp(ctx, 11));
        tv.setClickable(true);
        return tv;
    }

    private static LinearLayout.LayoutParams chipLp(Context ctx, float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.setMarginStart(dp(ctx, 4));
        lp.setMarginEnd(dp(ctx, 4));
        return lp;
    }

    private static void showRemoteController(Context ctx, BiliModels.CastDevice dev, String pin) {
        BiliRepository repo = BiliRepository.get(ctx);
        LinearLayout root = darkRoot(ctx);

        TextView header = text(ctx, "电视遥控器 · " + dev.name, 13, PINK, true);
        compoundStart(header, R.drawable.ic_line_tv, PINK, 18);
        root.addView(header);
        TextView tvTitle = text(ctx, "正在同步电视播放状态...", 17, TEXT, true);
        tvTitle.setMaxLines(2);
        tvTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(ctx, 8);
        tvTitle.setLayoutParams(titleLp);
        root.addView(tvTitle);
        TextView tvStatus = text(ctx, "", 12.5f, TEXT_DIM, false);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(ctx, 4);
        tvStatus.setLayoutParams(statusLp);
        root.addView(tvStatus);

        // Seek bar + times
        Slider seekBar = new Slider(ctx);
        seekBar.setValueFrom(0f);
        seekBar.setValueTo(1000f);
        seekBar.setStepSize(1f);
        seekBar.setTrackActiveTintList(android.content.res.ColorStateList.valueOf(PINK));
        seekBar.setThumbTintList(android.content.res.ColorStateList.valueOf(PINK));
        seekBar.setTrackInactiveTintList(android.content.res.ColorStateList.valueOf(0xFF3A3B44));
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        seekLp.topMargin = dp(ctx, 14);
        seekBar.setLayoutParams(seekLp);
        root.addView(seekBar);

        LinearLayout timeRow = new LinearLayout(ctx);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView tvPos = text(ctx, "00:00", 12, TEXT_DIM, false);
        TextView tvDur = text(ctx, "00:00", 12, TEXT_DIM, false);
        tvPos.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        timeRow.addView(tvPos);
        timeRow.addView(tvDur);
        root.addView(timeRow);

        // Transport: -15s / big play-pause / +15s
        LinearLayout transport = new LinearLayout(ctx);
        transport.setOrientation(LinearLayout.HORIZONTAL);
        transport.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams transportLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        transportLp.topMargin = dp(ctx, 10);
        transport.setLayoutParams(transportLp);

        TextView btnBack = chip(ctx, "15s", TEXT);
        compoundStart(btnBack, R.drawable.ic_line_rewind, TEXT, 20);
        ImageView btnPlay = new ImageView(ctx);
        btnPlay.setImageDrawable(lineIcon(ctx, R.drawable.ic_line_pause, TEXT, 34));
        btnPlay.setPadding(dp(ctx, 21), dp(ctx, 21), dp(ctx, 21), dp(ctx, 21));
        btnPlay.setContentDescription("播放或暂停");
        btnPlay.setBackground(circle(PINK));
        btnPlay.setClickable(true);
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(dp(ctx, 76), dp(ctx, 76));
        playLp.setMarginStart(dp(ctx, 14));
        playLp.setMarginEnd(dp(ctx, 14));
        btnPlay.setLayoutParams(playLp);
        TextView btnFwd = chip(ctx, "15s", TEXT);
        compoundEnd(btnFwd, R.drawable.ic_line_fast_forward, TEXT, 20);
        transport.addView(btnBack, chipLp(ctx, 1f));
        transport.addView(btnPlay);
        transport.addView(btnFwd, chipLp(ctx, 1f));
        root.addView(transport);

        // Secondary chips: danmaku / speed / quality / stop
        LinearLayout chips = new LinearLayout(ctx);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams chipsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipsLp.topMargin = dp(ctx, 14);
        chips.setLayoutParams(chipsLp);
        TextView btnDanmaku = chip(ctx, "弹幕", TEXT_DIM);
        TextView btnSpeed = chip(ctx, "倍速 1.0x", TEXT);
        TextView btnQuality = chip(ctx, "清晰度", TEXT);
        TextView btnStop = chip(ctx, "停止", DANGER);
        chips.addView(btnDanmaku, chipLp(ctx, 1f));
        chips.addView(btnSpeed, chipLp(ctx, 1.2f));
        chips.addView(btnQuality, chipLp(ctx, 1.2f));
        chips.addView(btnStop, chipLp(ctx, 1f));
        root.addView(chips);

        // Volume
        LinearLayout volumeRow = new LinearLayout(ctx);
        volumeRow.setOrientation(LinearLayout.HORIZONTAL);
        volumeRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams volLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        volLp.topMargin = dp(ctx, 14);
        volumeRow.setLayoutParams(volLp);
        TextView tvVolume = text(ctx, "音量 --", 13, TEXT_DIM, false);
        compoundStart(tvVolume, R.drawable.ic_line_volume, TEXT_DIM, 18);
        tvVolume.setMinWidth(dp(ctx, 92));
        tvVolume.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Slider volumeBar = new Slider(ctx);
        volumeBar.setValueFrom(0f);
        volumeBar.setValueTo(100f);
        volumeBar.setStepSize(1f);
        volumeBar.setEnabled(false);
        volumeBar.setTrackActiveTintList(android.content.res.ColorStateList.valueOf(PINK));
        volumeBar.setThumbTintList(android.content.res.ColorStateList.valueOf(PINK));
        volumeBar.setTrackInactiveTintList(android.content.res.ColorStateList.valueOf(0xFF3A3B44));
        volumeBar.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        volumeRow.addView(tvVolume);
        volumeRow.addView(volumeBar);
        root.addView(volumeRow);

        TextView btnClose = text(ctx, "关闭遥控", 15, TEXT_DIM, false);
        btnClose.setGravity(Gravity.CENTER);
        btnClose.setPadding(0, dp(ctx, 16), 0, dp(ctx, 2));
        btnClose.setClickable(true);
        root.addView(btnClose);

        Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] active = {true};
        final boolean[] playing = {true};
        final boolean[] live = {false};
        final boolean[] seeking = {false};
        final boolean[] volumeDragging = {false};
        final long[] seekCommitUntilMs = {0};
        final long[] volumeCommitUntilMs = {0};
        final int[] lastDanmakuState = {-1};
        final long[] durationMs = {0};
        final float[] speed = {1.0f};
        final int[] qn = {80};

        AlertDialog remoteDialog = darkDialog(ctx, root);
        btnClose.setOnClickListener(v -> remoteDialog.dismiss());
        remoteDialog.setOnDismissListener(d -> {
            active[0] = false;
            handler.removeCallbacksAndMessages(null);
        });

        java.util.function.Consumer<BiliModels.CastCommand> send = c -> {
            c.pin = pin;
            repo.castSendCommand(dev.host, dev.port, c, new BiliRepository.Callback<String>() {
                @Override
                public void onSuccess(String data) {}

                @Override
                public void onError(String message) {
                    if (isContextAlive(ctx)) {
                        CastFeedback.snackbar(ctx, "遥控失败: " + message, Toast.LENGTH_SHORT).show();
                    }
                }
            });
        };

        btnPlay.setOnClickListener(v -> {
            BiliModels.CastCommand c = new BiliModels.CastCommand();
            c.cmd = playing[0] ? "pause" : "resume";
            playing[0] = !playing[0];
            btnPlay.setImageDrawable(lineIcon(ctx, playing[0] ? R.drawable.ic_line_pause : R.drawable.ic_line_play, TEXT, 34));
            send.accept(c);
        });
        btnBack.setOnClickListener(v -> {
            if (live[0]) { CastFeedback.snackbar(ctx, "直播不支持快退", Toast.LENGTH_SHORT).show(); return; }
            BiliModels.CastCommand c = new BiliModels.CastCommand();
            c.cmd = "seek_delta";
            c.posMs = -15000;
            send.accept(c);
        });
        btnFwd.setOnClickListener(v -> {
            if (live[0]) { CastFeedback.snackbar(ctx, "直播不支持快进", Toast.LENGTH_SHORT).show(); return; }
            BiliModels.CastCommand c = new BiliModels.CastCommand();
            c.cmd = "seek_delta";
            c.posMs = 15000;
            send.accept(c);
        });
        btnDanmaku.setOnClickListener(v -> {
            BiliModels.CastCommand c = new BiliModels.CastCommand();
            c.cmd = "toggle_danmaku";
            send.accept(c);
        });
        btnSpeed.setOnClickListener(v -> {
            if (live[0]) { CastFeedback.snackbar(ctx, "直播不支持倍速", Toast.LENGTH_SHORT).show(); return; }
            float[] speeds = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
            String[] labels = {"0.5x", "0.75x", "1.0x", "1.25x", "1.5x", "2.0x"};
            int checked = 2;
            for (int i = 0; i < speeds.length; i++) {
                if (Math.abs(speeds[i] - speed[0]) < 0.05f) { checked = i; break; }
            }
            new MaterialAlertDialogBuilder(ctx)
                    .setTitle("播放倍速")
                    .setSingleChoiceItems(labels, checked, (d, which) -> {
                        BiliModels.CastCommand c = new BiliModels.CastCommand();
                        c.cmd = "speed";
                        c.speed = speeds[which];
                        speed[0] = speeds[which];
                        btnSpeed.setText("倍速 " + labels[which]);
                        send.accept(c);
                        d.dismiss();
                    })
                    .setNegativeButton("取消", null)
                    .show();
        });
        btnQuality.setOnClickListener(v -> {
            final int[] qns = live[0]
                    ? new int[]{10000, 400, 250, 150}
                    : new int[]{120, 116, 112, 80, 64, 32, 16};
            final String[] labels = live[0]
                    ? new String[]{"原画", "蓝光", "超清", "高清"}
                    : new String[]{"4K 超清", "1080P 60帧", "1080P 高码率", "1080P 高清", "720P 清晰", "480P 流畅", "360P"};
            int checked = -1;
            for (int i = 0; i < qns.length; i++) if (qns[i] == qn[0]) { checked = i; break; }
            new MaterialAlertDialogBuilder(ctx)
                    .setTitle(live[0] ? "直播清晰度" : "清晰度（以电视实际返回为准）")
                    .setSingleChoiceItems(labels, checked, (d, which) -> {
                        BiliModels.CastCommand c = new BiliModels.CastCommand();
                        c.cmd = "switch_qn";
                        c.qn = qns[which];
                        send.accept(c);
                        CastFeedback.snackbar(ctx, "已请求切换: " + labels[which], Toast.LENGTH_SHORT).show();
                        d.dismiss();
                    })
                    .setNegativeButton("取消", null)
                    .show();
        });
        btnStop.setOnClickListener(v -> new MaterialAlertDialogBuilder(ctx)
                .setTitle("停止电视播放")
                .setMessage("确定要结束电视上的当前播放吗？")
                .setNegativeButton("取消", null)
                .setPositiveButton("停止", (d, w) -> {
                    BiliModels.CastCommand c = new BiliModels.CastCommand();
                    c.cmd = "stop";
                    send.accept(c);
                    remoteDialog.dismiss();
                })
                .show());

        seekBar.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser && durationMs[0] > 0) {
                tvPos.setText(formatMs(durationMs[0] * (long) value / 1000L));
            }
        });
        seekBar.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override public void onStartTrackingTouch(Slider slider) { seeking[0] = true; }
            @Override public void onStopTrackingTouch(Slider slider) {
                seeking[0] = false;
                seekCommitUntilMs[0] = android.os.SystemClock.uptimeMillis() + 1500L;
                if (live[0] || durationMs[0] <= 0) return;
                BiliModels.CastCommand c = new BiliModels.CastCommand();
                c.cmd = "seek";
                c.posMs = durationMs[0] * (long) slider.getValue() / 1000L;
                send.accept(c);
            }
        });
        volumeBar.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) tvVolume.setText("音量 " + (int) value + "%");
        });
        volumeBar.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override public void onStartTrackingTouch(Slider slider) { volumeDragging[0] = true; }
            @Override public void onStopTrackingTouch(Slider slider) {
                volumeDragging[0] = false;
                volumeCommitUntilMs[0] = android.os.SystemClock.uptimeMillis() + 1500L;
                BiliModels.CastCommand c = new BiliModels.CastCommand();
                c.cmd = "volume";
                c.volume = (int) slider.getValue();
                send.accept(c);
            }
        });

        remoteDialog.show();

        final Runnable[] statusPoller = new Runnable[1];
        statusPoller[0] = new Runnable() {
            @Override
            public void run() {
                if (!active[0] || !remoteDialog.isShowing() || !isContextAlive(ctx)) return;
                repo.castGetStatus(dev.host, dev.port, new BiliRepository.Callback<BiliModels.TvPlaybackStatus>() {
                    @Override
                    public void onSuccess(BiliModels.TvPlaybackStatus st) {
                        if (!active[0] || !remoteDialog.isShowing() || !isContextAlive(ctx)) return;
                        playing[0] = st.playing;
                        live[0] = st.live;
                        durationMs[0] = st.durationMs;
                        speed[0] = st.speed > 0 ? st.speed : 1.0f;
                        qn[0] = st.qn;
                        btnPlay.setImageDrawable(lineIcon(ctx, st.playing ? R.drawable.ic_line_pause : R.drawable.ic_line_play, TEXT, 34));
                        tvTitle.setText(st.title != null && !st.title.isEmpty() ? st.title : st.bvid);
                        String state = st.live ? "直播中" : (st.playing ? "播放中" : "已暂停");
                        String dm = st.danmakuEnabled ? "弹幕开" : "弹幕关";
                        tvStatus.setText(String.format(Locale.CHINA, "%s · %s · %s%s",
                                state, dm, qualityLabel(st.qn, st.live),
                                st.live ? "" : " · " + formatSpeed(speed[0])));
                        int dmFlag = st.danmakuEnabled ? 1 : 0;
                        if (lastDanmakuState[0] != dmFlag) {
                            lastDanmakuState[0] = dmFlag;
                            btnDanmaku.setTextColor(st.danmakuEnabled ? PINK : TEXT_DIM);
                            btnDanmaku.setBackground(rounded(st.danmakuEnabled ? 0xFF3A2530 : CARD, 999, ctx));
                        }
                        btnSpeed.setText("倍速 " + formatSpeed(speed[0]));
                        btnQuality.setText(qualityLabel(st.qn, st.live));
                        long nowUptime = android.os.SystemClock.uptimeMillis();
                        seekBar.setEnabled(!st.live && st.durationMs > 0);
                        if (!seeking[0] && nowUptime >= seekCommitUntilMs[0] && st.durationMs > 0) {
                            seekBar.setValue((float) Math.max(0, Math.min(1000,
                                    st.posMs * 1000L / st.durationMs)));
                            tvPos.setText(formatMs(st.posMs));
                        }
                        tvDur.setText(st.live ? "直播" : formatMs(st.durationMs));
                        if (st.volume >= 0) {
                            volumeBar.setEnabled(true);
                            if (!volumeDragging[0] && nowUptime >= volumeCommitUntilMs[0]) {
                                volumeBar.setValue(Math.min(100, st.volume));
                                tvVolume.setText("音量 " + st.volume + "%");
                            }
                        } else {
                            volumeBar.setEnabled(false);
                            tvVolume.setText("音量 --");
                        }
                        handler.postDelayed(statusPoller[0], 1000);
                    }

                    @Override
                    public void onError(String message) {
                        if (active[0] && remoteDialog.isShowing() && isContextAlive(ctx)) {
                            tvStatus.setText("状态同步中断，重连中...");
                            handler.postDelayed(statusPoller[0], 2500);
                        }
                    }
                });
            }
        };
        handler.post(statusPoller[0]);
    }

    private static String formatSpeed(float speed) {
        String s = String.format(Locale.US, "%.2f", speed);
        if (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        return s + "x";
    }

    private static String qualityLabel(int qn, boolean live) {
        if (live) {
            if (qn >= 10000) return "原画";
            if (qn >= 400) return "蓝光";
            if (qn >= 250) return "超清";
            return "高清";
        }
        switch (qn) {
            case 127: return "8K";
            case 126: return "杜比视界";
            case 125: return "HDR";
            case 120: return "4K";
            case 116: return "1080P60";
            case 112: return "1080P+";
            case 80: return "1080P";
            case 64: return "720P";
            case 32: return "480P";
            case 16: return "360P";
            default: return "清晰度";
        }
    }

    private static String formatMs(long ms) {
        long totalSec = Math.max(0, ms / 1000);
        long h = totalSec / 3600;
        long m = (totalSec % 3600) / 60;
        long s = totalSec % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    private static WifiManager.MulticastLock acquireMulticastLock(Context ctx) {
        try {
            WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                WifiManager.MulticastLock lock = wm.createMulticastLock("BiliRustCastDiscover");
                lock.setReferenceCounted(false);
                lock.acquire();
                return lock;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void releaseMulticastLock(WifiManager.MulticastLock lock) {
        try {
            if (lock != null && lock.isHeld()) {
                lock.release();
            }
        } catch (Throwable ignored) {
        }
    }
}

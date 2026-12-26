package org.bili.rust.cast;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Dual-mode cast dialog for Phone & Tablet editions:
 * 1. Direct BiliCast to BiliRust TV edition (PIN-aware, persistent remote with live TV status)
 * 2. Fallback standard DLNA AVTransport (auto-fetches progressive MP4 durl when DASH is active).
 */
public final class CastSenderDialog {
    private CastSenderDialog() {}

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
        LinearLayout layout = new LinearLayout(ctx);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (ctx.getResources().getDisplayMetrics().density * 16);
        layout.setPadding(pad, pad, pad, pad);

        TextView status = new TextView(ctx);
        status.setText("正在扫描局域网电视版 (BiliCast) 与 DLNA 设备...");
        layout.addView(status);

        ListView listView = new ListView(ctx);
        List<BiliModels.CastDevice> devices = new ArrayList<>();
        ArrayAdapter<String> adapter = new ArrayAdapter<>(ctx, android.R.layout.simple_list_item_1);
        listView.setAdapter(adapter);
        layout.addView(listView);

        WifiManager.MulticastLock lock = acquireMulticastLock(ctx);

        AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setTitle("投屏到电视")
                .setView(layout)
                .setNegativeButton("取消", null)
                .create();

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

        repo.castDiscover(1800, new BiliRepository.Callback<List<BiliModels.CastDevice>>() {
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
        EditText input = new EditText(ctx);
        input.setHint("请输入电视端显示的配对 PIN");
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        new AlertDialog.Builder(ctx)
                .setTitle("需要配对 PIN · " + dev.name)
                .setView(input)
                .setPositiveButton("确定投屏", (d, w) -> {
                    String pin = input.getText().toString().trim();
                    sendBiliCastPlay(ctx, repo, parentDialog, dev, bvid, cid, title, posMs, qn, danmaku, pin, onCastStarted);
                })
                .setNegativeButton("取消", null)
                .show();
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
                Toast.makeText(ctx, "已投屏至 " + dev.name, Toast.LENGTH_SHORT).show();
                showRemoteController(ctx, dev, pin);
            }

            @Override
            public void onError(String message) {
                if (!isContextAlive(ctx)) return;
                Toast.makeText(ctx, "投屏失败: " + message, Toast.LENGTH_LONG).show();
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
        Toast.makeText(ctx, "正在获取投屏视频地址...", Toast.LENGTH_SHORT).show();
        repo.getPlayUrlMp4(bvid, cid, qn, new BiliRepository.Callback<String>() {
            @Override
            public void onSuccess(String mp4Url) {
                if (!isContextAlive(ctx)) return;
                pushDlnaUrl(ctx, repo, parentDialog, dev, mp4Url, title, onCastStarted);
            }

            @Override
            public void onError(String message) {
                if (!isContextAlive(ctx)) return;
                Toast.makeText(ctx, "获取投屏地址失败: " + message, Toast.LENGTH_LONG).show();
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
                Toast.makeText(ctx, "已推送至 " + dev.name, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(String message) {
                if (!isContextAlive(ctx)) return;
                Toast.makeText(ctx, "DLNA 推送失败: " + message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private static void showRemoteController(Context ctx, BiliModels.CastDevice dev, String pin) {
        BiliRepository repo = BiliRepository.get(ctx);
        float density = ctx.getResources().getDisplayMetrics().density;
        int pad = (int) (density * 14);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView tvStatus = new TextView(ctx);
        tvStatus.setText("正在同步电视播放状态...");
        tvStatus.setTextSize(13);
        tvStatus.setPadding(0, 0, 0, pad);
        root.addView(tvStatus);

        String[][] rows = {
                {"暂停", "pause", "继续", "resume"},
                {"后退 15s", "seek_back", "快进 15s", "seek_fwd"},
                {"切换弹幕", "toggle_danmaku", "停止播放", "stop"}
        };

        for (String[] rowDef : rows) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < 4; i += 2) {
                final String label = rowDef[i];
                final String action = rowDef[i + 1];
                Button btn = new Button(ctx);
                btn.setText(label);
                btn.setMinHeight((int) (52 * density));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                int m = (int) (6 * density);
                lp.setMargins(m, m, m, m);
                btn.setLayoutParams(lp);
                btn.setOnClickListener(v -> {
                    Runnable send = () -> {
                        BiliModels.CastCommand c = new BiliModels.CastCommand();
                        c.pin = pin;
                        if ("seek_fwd".equals(action)) {
                            c.cmd = "seek_delta";
                            c.posMs = 15000;
                        } else if ("seek_back".equals(action)) {
                            c.cmd = "seek_delta";
                            c.posMs = -15000;
                        } else {
                            c.cmd = action;
                        }
                        repo.castSendCommand(dev.host, dev.port, c, new BiliRepository.Callback<String>() {
                            @Override
                            public void onSuccess(String data) {
                                Toast.makeText(ctx, "已发送: " + label, Toast.LENGTH_SHORT).show();
                            }

                            @Override
                            public void onError(String message) {
                                Toast.makeText(ctx, "遥控失败: " + message, Toast.LENGTH_SHORT).show();
                            }
                        });
                    };
                    if ("stop".equals(action)) {
                        new AlertDialog.Builder(ctx)
                                .setTitle("停止电视播放")
                                .setMessage("确定要结束电视上的当前视频播放吗？")
                                .setNegativeButton("取消", null)
                                .setPositiveButton("停止", (d, w) -> send.run())
                                .show();
                    } else {
                        send.run();
                    }
                });
                row.addView(btn);
            }
            root.addView(row);
        }

        Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] active = {true};

        AlertDialog remoteDialog = new AlertDialog.Builder(ctx)
                .setTitle("电视遥控器 · " + dev.name)
                .setView(root)
                .setNegativeButton("关闭遥控", (d, w) -> active[0] = false)
                .create();

        remoteDialog.setOnDismissListener(d -> {
            active[0] = false;
            handler.removeCallbacksAndMessages(null);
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
                        String state = st.playing ? "播放中" : "已暂停";
                        String dm = st.danmakuEnabled ? "弹幕开" : "弹幕关";
                        tvStatus.setText(String.format(Locale.CHINA,
                                "%s\n状态: %s · %s · %s / %s",
                                st.title.isEmpty() ? st.bvid : st.title,
                                state, dm, formatMs(st.posMs), formatMs(st.durationMs)));
                        handler.postDelayed(statusPoller[0], 1500);
                    }

                    @Override
                    public void onError(String message) {
                        if (active[0] && remoteDialog.isShowing() && isContextAlive(ctx)) {
                            handler.postDelayed(statusPoller[0], 2500);
                        }
                    }
                });
            }
        };
        handler.post(statusPoller[0]);
    }

    private static String formatMs(long ms) {
        long totalSec = Math.max(0, ms / 1000);
        long m = totalSec / 60;
        long s = totalSec % 60;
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

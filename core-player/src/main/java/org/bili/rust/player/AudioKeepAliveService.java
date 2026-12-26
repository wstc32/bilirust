package org.bili.rust.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;

/**
 * Foreground media playback keep-alive service with actionable notification controls
 * (Play/Pause, Close, and Tap-to-Return to active PlayerActivity).
 */
public final class AudioKeepAliveService extends Service {
    private static final String CHANNEL_ID = "bili_bg_audio_channel";
    private static final int NOTIFY_ID = 10086;
    private static final String EXTRA_TITLE = "title";
    private static final String EXTRA_SUB = "sub";
    private static final String ACTION_TOGGLE = "org.bili.rust.player.ACTION_BG_TOGGLE";
    private static final String ACTION_STOP = "org.bili.rust.player.ACTION_BG_STOP";

    private static WeakReference<BiliPlayerController> activeControllerRef = new WeakReference<>(null);
    private static Class<?> returnActivityClass = null;
    private static String lastTitle = "正在后台播放";
    private static String lastSub = "听视频模式 · 省电纯音频";

    public static void start(Context ctx, String title, String subtitle) {
        start(ctx, title, subtitle, null, null);
    }

    public static void start(Context ctx, String title, String subtitle,
                             @Nullable BiliPlayerController controller,
                             @Nullable Class<?> returnActivity) {
        if (controller != null) activeControllerRef = new WeakReference<>(controller);
        if (returnActivity != null) returnActivityClass = returnActivity;
        lastTitle = (title != null && !title.isEmpty()) ? title : "正在后台播放";
        lastSub = (subtitle != null && !subtitle.isEmpty()) ? subtitle : "听视频模式 · 省电纯音频";
        try {
            Intent i = new Intent(ctx, AudioKeepAliveService.class);
            i.putExtra(EXTRA_TITLE, lastTitle);
            i.putExtra(EXTRA_SUB, lastSub);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(i);
            } else {
                ctx.startService(i);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void stop(Context ctx) {
        try {
            ctx.stopService(new Intent(ctx, AudioKeepAliveService.class));
        } catch (Throwable ignored) {
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        BiliPlayerController ctrl = activeControllerRef.get();
        if (ACTION_STOP.equals(action)) {
            FloatingPlayerWindow.dismissActive();
            if (ctrl != null) ctrl.pause();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_TOGGLE.equals(action) && ctrl != null) {
            ctrl.togglePlayPause();
        }
        if (intent != null && intent.hasExtra(EXTRA_TITLE)) {
            lastTitle = intent.getStringExtra(EXTRA_TITLE);
            lastSub = intent.getStringExtra(EXTRA_SUB);
        }
        boolean playing = ctrl == null || ctrl.isPlayWhenReady();
        ensureChannel();

        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);

        Intent toggleIntent = new Intent(this, AudioKeepAliveService.class).setAction(ACTION_TOGGLE);
        PendingIntent togglePi = PendingIntent.getService(this, 1, toggleIntent, piFlags);

        Intent stopIntent = new Intent(this, AudioKeepAliveService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 2, stopIntent, piFlags);

        PendingIntent contentPi = null;
        if (returnActivityClass != null) {
            Intent backIntent = new Intent(this, returnActivityClass);
            backIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            contentPi = PendingIntent.getActivity(this, 3, backIntent, piFlags);
        }

        Notification.Builder nb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        nb.setContentTitle(lastTitle)
                .setContentText(playing ? lastSub : "已暂停 · 点击继续或返回播放页")
                .setSmallIcon(playing ? android.R.drawable.ic_media_play : android.R.drawable.ic_media_pause)
                .setOngoing(playing)
                .addAction(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        playing ? "暂停" : "继续", togglePi)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "关闭", stopPi);
        if (contentPi != null) {
            nb.setContentIntent(contentPi);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nb.setStyle(new Notification.MediaStyle().setShowActionsInCompactView(0, 1));
        }

        Notification notification = nb.build();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFY_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIFY_ID, notification);
            }
        } catch (Throwable ignored) {
        }
        return START_NOT_STICKY;
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID, "后台听视频与小窗播放", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("控制后台听视频与小窗播放");
                nm.createNotificationChannel(ch);
            }
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

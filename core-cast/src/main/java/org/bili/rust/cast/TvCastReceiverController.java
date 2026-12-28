package org.bili.rust.cast;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

/**
 * TV-side BiliCast receiver controller.
 * Starts the Rust UDP/HTTP receiver, holds a Wi-Fi MulticastLock only while actively
 * listening in the foreground, and waits on Rust Notify (zero idle polling).
 */
public final class TvCastReceiverController {
    public interface CommandListener {
        void onStarted(int port);
        void onCommand(BiliModels.CastCommand cmd);
    }

    private final Context appContext;
    private final BiliRepository repo;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WifiManager.MulticastLock multicastLock;
    private CommandListener listener;
    private volatile boolean started = false;
    private volatile boolean polling = false;
    private Thread waitThread;

    public TvCastReceiverController(Context ctx) {
        this.appContext = ctx.getApplicationContext();
        this.repo = BiliRepository.get(ctx);
    }

    public void start(CommandListener listener) {
        this.listener = listener;
        acquireMulticastLock();
        String name = "BiliRust TV (" + Build.MODEL + ")";
        repo.tvReceiverStart(name, "", 19089, new BiliRepository.Callback<Integer>() {
            @Override
            public void onSuccess(Integer port) {
                started = true;
                resumePolling();
                if (listener != null) listener.onStarted(port);
            }

            @Override
            public void onError(String message) {
                releaseMulticastLock();
            }
        });
    }

    public synchronized void pausePolling() {
        polling = false;
        releaseMulticastLock();
        if (waitThread != null) {
            waitThread.interrupt();
            waitThread = null;
        }
    }

    public synchronized void resumePolling() {
        if (!started || polling) return;
        polling = true;
        acquireMulticastLock();
        final Thread t = new Thread(() -> {
            while (polling) {
                BiliModels.CastCommand cmd = repo.tvReceiverWaitCommandBlocking(15_000);
                if (!polling) break;
                if (cmd != null && listener != null) {
                    handler.post(() -> {
                        if (polling && listener != null) listener.onCommand(cmd);
                    });
                }
            }
        }, "BiliTvCastWait");
        t.setDaemon(true);
        waitThread = t;
        t.start();
    }

    public void updateStatus(BiliModels.TvPlaybackStatus status) {
        repo.tvReceiverUpdateStatus(status);
    }

    public void stop() {
        started = false;
        pausePolling();
        repo.tvReceiverStop();
    }

    private void acquireMulticastLock() {
        try {
            WifiManager wm = (WifiManager) appContext.getSystemService(Context.WIFI_SERVICE);
            if (wm != null && multicastLock == null) {
                multicastLock = wm.createMulticastLock("BiliRustTvCast");
                multicastLock.setReferenceCounted(false);
                multicastLock.acquire();
            }
        } catch (Throwable ignored) {
        }
    }

    private void releaseMulticastLock() {
        try {
            if (multicastLock != null && multicastLock.isHeld()) {
                multicastLock.release();
            }
        } catch (Throwable ignored) {
        } finally {
            multicastLock = null;
        }
    }
}

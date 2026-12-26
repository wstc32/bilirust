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
 * Starts the Rust UDP/HTTP receiver, holds a Wi-Fi MulticastLock for reliable LAN discovery,
 * and supports pausePolling()/resumePolling() so foreground player activities do not race
 * with background launcher activities on the same command queue.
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
    private boolean started = false;
    private boolean polling = false;

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            if (!polling) return;
            repo.tvReceiverPollCommand(new BiliRepository.Callback<BiliModels.CastCommand>() {
                @Override
                public void onSuccess(BiliModels.CastCommand cmd) {
                    if (cmd != null && listener != null && polling) {
                        listener.onCommand(cmd);
                    }
                    if (polling) handler.postDelayed(pollTask, 400);
                }

                @Override
                public void onError(String message) {
                    if (polling) handler.postDelayed(pollTask, 1000);
                }
            });
        }
    };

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

    public void pausePolling() {
        polling = false;
        handler.removeCallbacks(pollTask);
    }

    public void resumePolling() {
        if (!started || polling) return;
        polling = true;
        handler.removeCallbacks(pollTask);
        handler.post(pollTask);
    }

    public void updateStatus(BiliModels.TvPlaybackStatus status) {
        repo.tvReceiverUpdateStatus(status);
    }

    public void stop() {
        started = false;
        pausePolling();
        releaseMulticastLock();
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

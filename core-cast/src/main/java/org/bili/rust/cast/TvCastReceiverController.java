package org.bili.rust.cast;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

/**
 * TV-side BiliCast receiver controller (app-wide singleton).
 * Starts the Rust UDP/HTTP receiver, holds a Wi-Fi MulticastLock only while actively
 * listening in the foreground, and funnels commands through a single wait thread to
 * the currently attached foreground Activity listener.
 */
public final class TvCastReceiverController {
    public interface CommandListener {
        void onStarted(int port);
        void onCommand(BiliModels.CastCommand cmd);
        void onError(String message);
    }

    private static TvCastReceiverController instance;

    private final Context appContext;
    private final BiliRepository repo;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WifiManager.MulticastLock multicastLock;
    private CommandListener activeListener;
    private int sessionGen = 0;
    private boolean started = false;
    private boolean starting = false;
    private int boundPort = 0;
    private boolean polling = false;
    private Thread waitThread;
    // Command consumed from the Rust queue while no foreground listener was
    // attached (Activity transition); delivered to the next listener instead
    // of being dropped (T-02).
    private BiliModels.CastCommand pendingCommand;

    public static synchronized TvCastReceiverController get(Context ctx) {
        if (instance == null) {
            instance = new TvCastReceiverController(ctx);
        }
        return instance;
    }

    public TvCastReceiverController(Context ctx) {
        this.appContext = ctx.getApplicationContext();
        this.repo = BiliRepository.get(ctx);
    }

    public synchronized void start(CommandListener listener) {
        this.activeListener = listener;
        if (started) {
            polling = true;
            acquireMulticastLock();
            ensureWaitThreadLocked();
            notifyAll();
            if (listener != null && boundPort > 0) {
                final int port = boundPort;
                final CommandListener target = listener;
                handler.post(() -> {
                    synchronized (TvCastReceiverController.this) {
                        if (!started || activeListener != target) return;
                    }
                    target.onStarted(port);
                });
            }
            return;
        }
        if (starting) {
            polling = true;
            acquireMulticastLock();
            return;
        }
        starting = true;
        final int gen = ++sessionGen;
        acquireMulticastLock();
        String name = "BiliRust TV (" + Build.MODEL + ")";
        repo.tvReceiverStart(name, "", 19089, new BiliRepository.Callback<Integer>() {
            @Override
            public void onSuccess(Integer port) {
                final CommandListener target;
                final int resolvedPort;
                synchronized (TvCastReceiverController.this) {
                    if (gen != sessionGen) {
                        if (!starting && !started) {
                            releaseMulticastLock();
                            repo.tvReceiverStop();
                        }
                        return;
                    }
                    starting = false;
                    started = true;
                    resolvedPort = port != null ? port : 0;
                    boundPort = resolvedPort;
                    if (activeListener != null) {
                        polling = true;
                        acquireMulticastLock();
                        ensureWaitThreadLocked();
                        notifyAll();
                        target = activeListener;
                    } else {
                        polling = false;
                        releaseMulticastLock();
                        target = null;
                    }
                }
                if (target != null) {
                    handler.post(() -> {
                        synchronized (TvCastReceiverController.this) {
                            if (!started || activeListener != target) return;
                        }
                        target.onStarted(resolvedPort);
                    });
                }
            }

            @Override
            public void onError(String message) {
                final CommandListener target;
                synchronized (TvCastReceiverController.this) {
                    if (gen == sessionGen) {
                        starting = false;
                        releaseMulticastLock();
                        target = activeListener;
                    } else {
                        target = null;
                    }
                }
                if (target != null) {
                    handler.post(() -> {
                        synchronized (TvCastReceiverController.this) {
                            if (activeListener != target) return;
                        }
                        target.onError(message);
                    });
                }
            }
        });
    }

    private void deliverPendingLocked(CommandListener listener) {
        if (listener == null || pendingCommand == null) return;
        final BiliModels.CastCommand cmd = pendingCommand;
        pendingCommand = null;
        handler.post(() -> {
            synchronized (TvCastReceiverController.this) {
                if (!started || activeListener != listener) {
                    if (pendingCommand == null) pendingCommand = cmd;
                    return;
                }
            }
            listener.onCommand(cmd);
        });
    }

    public synchronized void attachListener(CommandListener listener) {
        this.activeListener = listener;
        if (started) {
            polling = true;
            acquireMulticastLock();
            ensureWaitThreadLocked();
            notifyAll();
            deliverPendingLocked(listener);
            if (listener != null && boundPort > 0) {
                final int port = boundPort;
                final CommandListener target = listener;
                handler.post(() -> {
                    synchronized (TvCastReceiverController.this) {
                        if (!started || activeListener != target) return;
                    }
                    target.onStarted(port);
                });
            }
        } else if (!starting) {
            start(listener);
        }
    }

    public synchronized void detachListener(CommandListener listener) {
        if (this.activeListener == listener) {
            this.activeListener = null;
            pausePolling();
        }
    }

    public synchronized void pausePolling() {
        polling = false;
        releaseMulticastLock();
        notifyAll();
    }

    public synchronized void resumePolling() {
        if (!started || activeListener == null) return;
        polling = true;
        acquireMulticastLock();
        ensureWaitThreadLocked();
        notifyAll();
    }

    private void ensureWaitThreadLocked() {
        if (waitThread != null && waitThread.isAlive()) return;
        final Thread t = new Thread(() -> {
            try {
                while (true) {
                    synchronized (TvCastReceiverController.this) {
                        while (!polling && started) {
                            try {
                                TvCastReceiverController.this.wait();
                            } catch (InterruptedException ignored) {
                            }
                        }
                        if (!started) {
                            if (waitThread == Thread.currentThread()) waitThread = null;
                            break;
                        }
                    }
                    long t0 = SystemClock.elapsedRealtime();
                    BiliModels.CastCommand cmd = repo.tvReceiverWaitCommandBlocking(15_000);
                    long elapsed = SystemClock.elapsedRealtime() - t0;
                    if (cmd != null) {
                        final CommandListener target;
                        synchronized (TvCastReceiverController.this) {
                            target = (polling && started) ? activeListener : null;
                        }
                        if (target != null) {
                            handler.post(() -> {
                                synchronized (TvCastReceiverController.this) {
                                    if (!polling || !started || activeListener != target) {
                                        if (started && pendingCommand == null) pendingCommand = cmd;
                                        return;
                                    }
                                }
                                target.onCommand(cmd);
                            });
                        } else {
                            synchronized (TvCastReceiverController.this) {
                                if (started) pendingCommand = cmd;
                            }
                        }
                    } else if (elapsed < 200L) {
                        // Backoff when Rust returns immediately (receiver stopped or JNI error).
                        synchronized (TvCastReceiverController.this) {
                            if (!polling || !started) continue;
                        }
                        try {
                            Thread.sleep(300L);
                        } catch (InterruptedException ignored) {
                        }
                    }
                }
            } finally {
                synchronized (TvCastReceiverController.this) {
                    if (waitThread == Thread.currentThread()) waitThread = null;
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

    /** Stop only if {@code listener} is still the attached one (or none is):
     *  a destroyed background Activity must not kill the receiver out from
     *  under the foreground Activity that has since attached (T-02). */
    public synchronized void stopIfCurrent(CommandListener listener) {
        if (activeListener == null || activeListener == listener) stop();
    }

    public synchronized void stop() {
        sessionGen++;
        started = false;
        starting = false;
        boundPort = 0;
        polling = false;
        activeListener = null;
        pendingCommand = null;
        releaseMulticastLock();
        notifyAll();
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

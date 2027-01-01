package org.bili.rust.tv;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.media3.ui.PlayerView;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;
import org.bili.rust.player.BiliPlayerController;
import org.bili.rust.player.DanmakuHeatmapView;
import org.bili.rust.player.DanmakuOverlayView;
import org.bili.rust.ui.DeepLinkHelper;
import org.bili.rust.ui.DisplaySafeAreaHelper;
import org.bili.rust.ui.FormatUtils;
import org.bili.rust.ui.QualitySheetDialog;
import org.bili.rust.ui.UiPrefs;

import java.util.List;

/**
 * Fullscreen Netflix/YouTube TV Cinema Player with auto-fading OSD,
 * Heatmap waveform, D-Pad + Gamepad controls, and BiliCast remote sync.
 */
public final class TvPlayerActivity extends AppCompatActivity {
    private BiliRepository repo;
    private UiPrefs prefs;
    private BiliPlayerController controller;
    private DanmakuOverlayView danmakuView;
    private org.bili.rust.player.SubtitleOverlayView subtitleView;
    private DanmakuHeatmapView heatmapView;
    private ProgressBar miniProgressBar;
    private View osdTop;
    private View osdBottomChin;
    private TextView tvTitle;
    private TextView btnTvQuality, btnTvDanmaku, btnTvSubtitle, btnTvSaveCover, btnTvSpeed, btnTvJump;
    private String currentCoverUrl = "";
    private BiliModels.SubtitleListResponse subtitleListResp;
    private String activeSubtitleLan = "";
    private java.util.List<BiliModels.SubtitleCue> activeSubtitleCues = new java.util.ArrayList<>();
    private float currentSpeed = 1.0f;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private String bvid = "";
    private long liveRoomId = 0;
    private long currentAid = 0;
    private long currentCid = 0;
    private long currentOwnerMid = 0;
    private String currentOwnerName = "";
    private int currentQn = 80;
    private int liveQn = 10000;
    private int pendingUserRequestedQn = 0;
    private int currentAudioId = 0;
    private boolean isLiked = false;
    private String autoLikedBvid = "";
    private boolean isFaved = false;
    private boolean isFollowing = false;
    private org.bili.rust.ui.LiveDanmakuClient liveDanmakuClient;
    private boolean liveDanmakuStoppedInStop = false;
    private Runnable sleepRunnable;
    private BiliModels.PlayStreamInfo lastStream;
    private List<BiliModels.VideoPage> videoPages;
    private String videoBaseTitle = "";
    private long currentSeasonId = 0L;
    private long currentEpId = 0L;
    private String pgcSeasonTitle = "";
    private List<BiliModels.BangumiEpisode> pgcEpisodes;
    private int currentPgcIndex = -1;
    private int pgcDetailRequestedGen = -1;
    private TextView btnTvPages, btnTvPrevEp, btnTvNextEp, btnTvLike, btnTvFav, btnTvFollow, btnTvRelated, btnTvComments, btnTvSleep;
    private long lastCastStatusSyncMs = 0L;
    private boolean lastCastPlayingState = false;
    private org.bili.rust.cast.TvCastReceiverController castReceiver;
    private final org.bili.rust.cast.TvCastReceiverController.CommandListener castListener =
            new org.bili.rust.cast.TvCastReceiverController.CommandListener() {
                @Override public void onStarted(int port) {}
                @Override public void onError(String message) {}
                @Override public void onCommand(BiliModels.CastCommand cmd) {
                    if (!isFinishing() && !isDestroyed() && cmd != null && cmd.cmd != null) {
                        handleRemoteCommand(cmd);
                    }
                }
            };
    private org.bili.rust.ui.ReplyPager tvReplyPager;
    private androidx.appcompat.app.AlertDialog tvCommentsDialog;
    private long currentReplyTotal = 0;
    // Remote scrub state (tap = step, long-press = accelerating preview).
    private int scrubKeyCode = 0;
    private int scrubDirection = 0;
    private long scrubStartElapsed = 0L;
    private long scrubTargetMs = 0L;
    private TextView seekOsd;
    // 进入流畅化：封面+loading 首屏、进入耗时日志、取流并行去重
    private android.widget.FrameLayout entryCover;
    private android.widget.ImageView entryCoverImg;
    private long entryStartElapsed = 0L;
    private boolean firstFrameLogged = false;
    private long playUrlRequestedCid = 0L;
    private int loadGen = 0;
    private final Runnable entryCoverTimeout = this::hideEntryCover;
    // Early parallel prefetch state (runs before setContentView / ExoPlayer init).
    private boolean playerReady = false;
    private int earlyGen = 0;
    private long earlyPlayUrlCid = 0L;
    private long earlySeekMs = 0L;
    private boolean earlyDetailRequested = false;
    private boolean earlyLiveRequested = false;
    private BiliModels.PlayStreamInfo earlyPlayStream;
    private BiliModels.LiveStreamInfo earlyLiveStream;
    private BiliModels.VideoDetail earlyVideoDetail;
    private boolean followStateSynced = false;
    private final Runnable deferredFollowRunnable = this::triggerDeferredFollowSync;
    // 返回两次确认：第一次出下拉+提示，窗口内第二次才退出
    private long backConfirmDeadline = 0L;
    private static final long BACK_CONFIRM_WINDOW_MS = 2600L;
    private final Runnable scrubTick = new Runnable() {
        @Override public void run() {
            if (scrubKeyCode == 0 || controller == null) return;
            long hold = android.os.SystemClock.elapsedRealtime() - scrubStartElapsed;
            if (!org.bili.rust.player.TvSeekLogic.isTap(hold)) {
                scrubTargetMs = org.bili.rust.player.TvSeekLogic.advance(
                        scrubTargetMs, scrubDirection, hold, 120L,
                        controller.getDuration());
                updateSeekOsd();
            }
            handler.postDelayed(this, 120L);
        }
    };

    private final Runnable hideOsdRunnable = () -> {
        backConfirmDeadline = 0L;
        if (osdTop != null) osdTop.animate().alpha(0f)
                .setDuration(org.bili.rust.ui.MotionHelper.DURATION_MEDIUM_MS)
                .setInterpolator(org.bili.rust.ui.MotionHelper.EMPHASIZED_DECELERATE)
                .withEndAction(() -> osdTop.setVisibility(View.GONE)).start();
        if (osdBottomChin != null) osdBottomChin.animate().alpha(0f)
                .setDuration(org.bili.rust.ui.MotionHelper.DURATION_MEDIUM_MS)
                .setInterpolator(org.bili.rust.ui.MotionHelper.EMPHASIZED_DECELERATE)
                .withEndAction(() -> osdBottomChin.setVisibility(View.GONE)).start();
        // Heatmap + mini progress hide together with the OSD, never linger.
        if (heatmapView != null) heatmapView.animate().alpha(0f)
                .setDuration(org.bili.rust.ui.MotionHelper.DURATION_MEDIUM_MS)
                .setInterpolator(org.bili.rust.ui.MotionHelper.EMPHASIZED_DECELERATE)
                .withEndAction(() -> heatmapView.setVisibility(View.GONE)).start();
        if (miniProgressBar != null) miniProgressBar.animate().alpha(0f)
                .setDuration(org.bili.rust.ui.MotionHelper.DURATION_MEDIUM_MS)
                .setInterpolator(org.bili.rust.ui.MotionHelper.EMPHASIZED_DECELERATE)
                .withEndAction(() -> miniProgressBar.setVisibility(View.GONE)).start();
    };

    private void clearEarlyPrefetchState() {
        earlyGen = -1;
        earlyPlayStream = null;
        earlyLiveStream = null;
        earlyVideoDetail = null;
        earlyDetailRequested = false;
        earlyLiveRequested = false;
        earlyPlayUrlCid = 0L;
    }

    private void kickoffEarlyPrefetch(Intent intent) {
        if (intent == null) return;
        String rawBvid = intent.getStringExtra("bvid");
        String targetBvid = rawBvid != null ? rawBvid : "";
        long targetLive = intent.getLongExtra("live_room_id", 0);
        long targetCid = intent.getLongExtra("cid", 0);
        long initPos = Math.max(0L, intent.getLongExtra("pos_ms", 0));
        if (targetBvid.isEmpty() && targetLive <= 0) {
            DeepLinkHelper.ParsedTarget deep = DeepLinkHelper.parseIntent(intent);
            if (deep != null && deep.isValid()) {
                targetBvid = deep.bvid != null ? deep.bvid : "";
                targetLive = deep.liveRoomId;
                if (deep.startMs > 0) initPos = deep.startMs;
            }
        }
        int targetQn = intent.getIntExtra("qn", org.bili.rust.ui.RoamingRuntimeHelper.resolveInitialQn(this, prefs, false, true, false));
        int targetLiveQn = org.bili.rust.ui.RoamingRuntimeHelper.resolveInitialQn(this, prefs, true, true, false);
        long targetSeasonId = intent.getLongExtra("season_id", 0L);
        long targetEpId = intent.getLongExtra("ep_id", 0L);
        earlyGen = loadGen + 1;
        earlySeekMs = initPos > 0 ? initPos : (!targetBvid.isEmpty() ? prefs.getVideoProgress(targetBvid) : 0L);
        earlyPlayStream = null;
        earlyLiveStream = null;
        earlyVideoDetail = null;
        earlyDetailRequested = false;
        earlyLiveRequested = false;
        earlyPlayUrlCid = 0L;
        final int gen = earlyGen;

        if (targetLive > 0) {
            earlyLiveRequested = true;
            repo.getLivePlayUrl(targetLive, targetLiveQn, new BiliRepository.Callback<BiliModels.LiveStreamInfo>() {
                @Override public void onSuccess(BiliModels.LiveStreamInfo stream) {
                    if (isFinishing() || isDestroyed() || gen != earlyGen) return;
                    if (playerReady && gen == loadGen && controller != null) {
                        controller.playLiveStream(stream);
                    } else {
                        earlyLiveStream = stream;
                    }
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed() || gen != earlyGen) return;
                    earlyLiveRequested = false;
                    if (playerReady && gen == loadGen) {
                        // loadLive() already returned waiting on the early
                        // request; fall back to one normal re-pull instead
                        // of leaving a black screen.
                        repo.getLivePlayUrl(liveRoomId, targetLiveQn, new BiliRepository.Callback<BiliModels.LiveStreamInfo>() {
                            @Override public void onSuccess(BiliModels.LiveStreamInfo stream) {
                                if (isFinishing() || isDestroyed() || gen != loadGen) return;
                                controller.playLiveStream(stream);
                            }
                            @Override public void onError(String msg2) {
                                if (isFinishing() || isDestroyed() || gen != loadGen) return;
                                hideEntryCover();
                                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this,
                                        "直播拉流失败: " + msg2, Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }
            });
        } else if (!targetBvid.isEmpty()) {
            earlyDetailRequested = true;
            repo.getVideoDetail(targetBvid, new BiliRepository.Callback<BiliModels.VideoDetail>() {
                @Override public void onSuccess(BiliModels.VideoDetail detail) {
                    if (isFinishing() || isDestroyed() || gen != earlyGen) return;
                    if (playerReady && gen == loadGen && controller != null) {
                        applyVideoDetail(detail, earlySeekMs, gen);
                    } else {
                        earlyVideoDetail = detail;
                    }
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed() || gen != earlyGen) return;
                    earlyDetailRequested = false;
                    if (playerReady && gen == loadGen) {
                        // loadVideo() already returned waiting on the early
                        // request; fall back to one normal detail re-pull.
                        repo.getVideoDetail(bvid, new BiliRepository.Callback<BiliModels.VideoDetail>() {
                            @Override public void onSuccess(BiliModels.VideoDetail detail) {
                                applyVideoDetail(detail, earlySeekMs, gen);
                            }
                            @Override public void onError(String msg2) {
                                if (isFinishing() || isDestroyed() || gen != loadGen) return;
                                hideEntryCover();
                                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this,
                                        "详情失败: " + msg2, Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }
            });
            if (targetCid > 0) {
                earlyPlayUrlCid = targetCid;
                BiliRepository.Callback<BiliModels.PlayStreamInfo> earlyCb = new BiliRepository.Callback<BiliModels.PlayStreamInfo>() {
                    @Override public void onSuccess(BiliModels.PlayStreamInfo stream) {
                        if (isFinishing() || isDestroyed() || gen != earlyGen) return;
                        if (playerReady && gen == loadGen && controller != null) {
                            applyPlayStream(stream, earlySeekMs);
                        } else {
                            earlyPlayStream = stream;
                        }
                    }
                    @Override public void onError(String message) {
                        if (isFinishing() || isDestroyed() || gen != earlyGen) return;
                        earlyPlayUrlCid = 0L;
                        if (playUrlRequestedCid == targetCid) {
                            playUrlRequestedCid = 0L;
                        }
                        if (playerReady && gen == loadGen) {
                            if (currentCid > 0 && currentCid == targetCid && lastStream == null) {
                                playUrlRequestedCid = currentCid;
                                fetchPlayUrl(currentCid, earlySeekMs);
                            } else {
                                hideEntryCover();
                                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this,
                                        "拉流失败: " + message, Toast.LENGTH_LONG).show();
                            }
                        }
                    }
                };
                if (targetSeasonId > 0 || targetEpId > 0) {
                    repo.getPgcPlayUrl(targetBvid, targetCid, targetEpId, targetSeasonId, targetQn, earlyCb);
                } else {
                    repo.getPlayUrl(targetBvid, targetCid, targetQn, earlyCb);
                }
            }
        }
    }

    private void triggerDeferredFollowSync() {
        if (followStateSynced || currentOwnerMid <= 0 || isFinishing() || isDestroyed()) return;
        followStateSynced = true;
        handler.removeCallbacks(deferredFollowRunnable);
        syncOwnerFollowState(currentOwnerMid);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        entryStartElapsed = android.os.SystemClock.elapsedRealtime();
        repo = BiliRepository.get(this);
        prefs = UiPrefs.get(this);
        repo.setRoamingConfig(prefs.buildRoamingConfigJson());
        kickoffEarlyPrefetch(getIntent());
        super.onCreate(savedInstanceState);
        org.bili.rust.ui.MotionHelper.applyTvActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_tv_player);
        androidx.core.view.WindowInsetsControllerCompat sysCtrl =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (sysCtrl != null) {
            sysCtrl.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            sysCtrl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        }

        org.bili.rust.player.HdrDolbyEngine.activateWindowColorMode(this, prefs.isHdrActivationEnabled());
        PlayerView playerView = findViewById(R.id.tv_player_view);
        danmakuView = findViewById(R.id.tv_danmaku_view);
        subtitleView = findViewById(R.id.tv_subtitle_view);
        heatmapView = findViewById(R.id.tv_heatmap_view);
        miniProgressBar = findViewById(R.id.tv_mini_progress_bar);
        if (miniProgressBar != null) {
            int tvAcc = tvAccent();
            miniProgressBar.setProgressTintList(android.content.res.ColorStateList.valueOf((tvAcc & 0x00FFFFFF) | 0xAA000000));
        }
        osdTop = findViewById(R.id.tv_osd_top);
        osdBottomChin = findViewById(R.id.tv_osd_bottom_chin);
        tvTitle = findViewById(R.id.tv_player_title);
        btnTvQuality = findViewById(R.id.btn_tv_quality);
        btnTvDanmaku = findViewById(R.id.btn_tv_danmaku);
        btnTvSubtitle = findViewById(R.id.btn_tv_subtitle);
        btnTvSaveCover = findViewById(R.id.btn_tv_save_cover);
        btnTvSpeed = findViewById(R.id.btn_tv_speed);
        btnTvJump = findViewById(R.id.btn_tv_jump);

        btnTvQuality.setOnClickListener(v -> openQualitySheet());
        btnTvDanmaku.setOnClickListener(v -> {
            toggleDanmaku();
            showOsdBriefly();
        });
        if (btnTvSubtitle != null) {
            btnTvSubtitle.setOnClickListener(v -> {
                openTvSubtitlePicker();
                showOsdBriefly();
            });
        }
        if (btnTvSaveCover != null) {
            btnTvSaveCover.setOnClickListener(v -> {
                org.bili.rust.ui.MediaExportHelper.saveCoverToGallery(
                        this, currentCoverUrl, videoBaseTitle, bvid);
                showOsdBriefly();
            });
        }
        currentSpeed = org.bili.rust.ui.RoamingRuntimeHelper.resolveInitialSpeed(prefs);
        btnTvSpeed.setText("倍速：" + currentSpeed + "x");
        btnTvSpeed.setOnClickListener(v -> {
            float[] speeds = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
            int idx = 2;
            for (int i = 0; i < speeds.length; i++) if (Math.abs(speeds[i] - currentSpeed) < 0.05f) { idx = i; break; }
            currentSpeed = speeds[(idx + 1) % speeds.length];
            prefs.setSavedSpeed(currentSpeed);
            controller.setSpeed(currentSpeed);
            btnTvSpeed.setText("倍速：" + currentSpeed + "x");
            showOsdBriefly();
        });
        btnTvJump.setOnClickListener(v -> showTvQuickJump());

        // Dynamically add full parity controls inside OSD bottom chin (D-Pad focusable)
        if (osdBottomChin instanceof android.view.ViewGroup && btnTvJump != null && btnTvJump.getParent() instanceof android.widget.LinearLayout) {
            android.widget.LinearLayout chinRow = (android.widget.LinearLayout) btnTvJump.getParent();
            btnTvPages = addChinPill(chinRow, "选集", v -> showEpisodeSelector());
            btnTvPages.setVisibility(View.GONE);
            btnTvPrevEp = addChinPill(chinRow, "上一集", v -> playPrevEpisode());
            btnTvPrevEp.setVisibility(View.GONE);
            btnTvNextEp = addChinPill(chinRow, "下一集", v -> playNextEpisode());
            btnTvNextEp.setVisibility(View.GONE);
            btnTvLike = addChinPill(chinRow, "赞/三连", v -> triggerTvLike());
            btnTvLike.setOnLongClickListener(v -> {
                triggerTvTriple(v);
                return true;
            });
            btnTvFav = addChinPill(chinRow, "收藏", v -> triggerTvFavorite());
            btnTvFollow = addChinPill(chinRow, "+ 关注", v -> toggleTvFollow());
            btnTvRelated = addChinPill(chinRow, "相关推荐", v -> showTvRelatedDialog());
            btnTvComments = addChinPill(chinRow, "热门评论", v -> showTvCommentsDialog(3));
            btnTvSleep = addChinPill(chinRow, "定时", v -> showTvSleepTimerDialog());
        }
        DisplaySafeAreaHelper.listenSafeInsets(osdTop, (l, t, r, b) -> {
            float d = Math.max(1f, getResources().getDisplayMetrics().density);
            int padH = Math.round(org.bili.rust.ui.LandscapeLayoutLogic.tvSafeHorizontalPaddingDp(
                    Math.round(Math.max(l, r) / d)) * d);
            int padL = Math.round(org.bili.rust.ui.LandscapeLayoutLogic.tvSafeHorizontalPaddingDp(
                    Math.round(l / d)) * d);
            int padR = Math.round(org.bili.rust.ui.LandscapeLayoutLogic.tvSafeHorizontalPaddingDp(
                    Math.round(r / d)) * d);
            int padT = Math.round(org.bili.rust.ui.LandscapeLayoutLogic.tvSafeVerticalPaddingDp(
                    Math.round(t / d)) * d);
            osdTop.setPadding(padL, padT, padR, Math.round(14 * d));
            if (osdBottomChin != null) {
                osdBottomChin.setPadding(padL, osdBottomChin.getPaddingTop(), padR, osdBottomChin.getPaddingBottom());
                if (osdBottomChin.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams) {
                    android.view.ViewGroup.MarginLayoutParams mlp =
                            (android.view.ViewGroup.MarginLayoutParams) osdBottomChin.getLayoutParams();
                    int minBot = Math.round(Math.max(56,
                            org.bili.rust.ui.LandscapeLayoutLogic.tvSafeVerticalPaddingDp(Math.round(b / d))) * d);
                    if (mlp.bottomMargin != minBot) {
                        mlp.bottomMargin = minBot;
                        osdBottomChin.setLayoutParams(mlp);
                    }
                }
            }
            if (heatmapView != null && heatmapView.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams) {
                android.view.ViewGroup.MarginLayoutParams mlp =
                        (android.view.ViewGroup.MarginLayoutParams) heatmapView.getLayoutParams();
                if (mlp.leftMargin != padH || mlp.rightMargin != padH) {
                    mlp.leftMargin = padH;
                    mlp.rightMargin = padH;
                    heatmapView.setLayoutParams(mlp);
                }
            }
        });
        seekOsd = new TextView(this);
        seekOsd.setTextColor(0xFFFFFFFF);
        seekOsd.setTextSize(26f);
        seekOsd.setTypeface(null, android.graphics.Typeface.BOLD);
        seekOsd.setGravity(android.view.Gravity.CENTER);
        seekOsd.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_player_overlay_btn);
        int seekPad = Math.round(28 * getResources().getDisplayMetrics().density);
        seekOsd.setPadding(seekPad, seekPad / 2, seekPad, seekPad / 2);
        seekOsd.setVisibility(View.GONE);
        if (osdTop != null && osdTop.getParent() instanceof android.widget.FrameLayout) {
            android.widget.FrameLayout.LayoutParams lp =
                    new android.widget.FrameLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                            android.view.Gravity.CENTER);
            ((android.widget.FrameLayout) osdTop.getParent()).addView(seekOsd, lp);
        }
        heatmapView.setVisibility(View.GONE);
        // No Media3 touch controller on TV (use_controller=false):
        // it competed with the remote OSD for focus and keys. The
        // activity D-Pad handler is the only input path.
        playerView.setFocusable(false);
        playerView.setFocusableInTouchMode(false);
        playerView.setUseController(false);

        danmakuView.setSafeZoneRatio(prefs.getDanmakuSafeZone());
        danmakuView.setDanmakuAlpha(prefs.getDanmakuAlpha());
        danmakuView.setTextScale(prefs.getDanmakuScale());
        danmakuView.setSpeedFactor(prefs.getDanmakuSpeed());

        controller = new BiliPlayerController(this, playerView, danmakuView);
        controller.setSubtitleOverlay(subtitleView);
        controller.setSubtitleStyle(buildSubtitleStyle());
        controller.setTrialVipQualityEnabled(prefs.isTrialVipQualityEnabled());
        controller.setTrialRenewalListener(() -> {
            if (isFinishing() || isDestroyed() || liveRoomId > 0 || currentCid <= 0) return;
            if (lastStream != null && lastStream.requestedQn > currentQn) {
                currentQn = lastStream.requestedQn;
            }
            fetchPlayUrl(currentCid, controller.getCurrentPosition());
        });
        controller.setQualityFallbackListener((requestedQn, actualQn, reason) -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || liveRoomId > 0) return;
            currentQn = actualQn;
            if (lastStream != null) lastStream.quality = actualQn;
            if (btnTvQuality != null) btnTvQuality.setText(QualitySheetDialog.defaultQnDesc(actualQn));
            String notice = org.bili.rust.ui.QualitySelectionLogic.buildFallbackNotice(
                    requestedQn, actualQn, lastStream, true);
            if (notice != null) {
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, notice, Toast.LENGTH_LONG).show();
            }
        }));
        controller.setSponsorBlockEnabled(prefs.isSponsorBlockEnabled() && repo.isSponsorBlockEnabled());
        controller.setReleaseAudioFocusOnPause(prefs.isReleaseAudioFocusEnabled());
        controller.setPreferLosslessAudio(prefs.isPreferLosslessEnabled());
        controller.setClearUnavailableAudio(prefs.isClearAudioEnabled());
        controller.setSpeed(currentSpeed);
        controller.setListener(new BiliPlayerController.Listener() {
            @Override
            public void onFirstFrameRendered() {
                if (isFinishing() || isDestroyed()) return;
                hideEntryCover();
                triggerDeferredFollowSync();
                if (!firstFrameLogged) {
                    firstFrameLogged = true;
                    try {
                        android.util.Log.w(org.bili.rust.player.PlaybackDiagnostics.TAG,
                                "tv_first_frame +" + (android.os.SystemClock.elapsedRealtime() - entryStartElapsed)
                                        + "ms v=" + org.bili.rust.player.PlaybackDiagnostics.sanitizeVideoTag(bvid, liveRoomId));
                    } catch (Throwable ignored) {}
                }
            }
            @Override
            public void onStallRecovery(String actionCode, int newQn, String userMessage) {
                if (isFinishing() || isDestroyed()) return;
                if (newQn > 0 && liveRoomId <= 0) {
                    currentQn = newQn;
                    if (lastStream != null) lastStream.quality = newQn;
                    if (btnTvQuality != null) btnTvQuality.setText(QualitySheetDialog.defaultQnDesc(newQn));
                }
                if (userMessage != null && !userMessage.isEmpty()) {
                    org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, userMessage, Toast.LENGTH_LONG).show();
                }
            }
            @Override
            public void onSponsorSkipped(BiliModels.SponsorSegment segment) {
                if (isFinishing() || isDestroyed()) return;
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "已自动跳过推广片段", Toast.LENGTH_SHORT).show();
            }
            @Override
            public void onPlaybackError(String message) {
                if (isFinishing() || isDestroyed()) return;
                hideEntryCover();
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, message, Toast.LENGTH_LONG).show();
            }
            @Override
            public void onPositionTick(long posMs, long durationMs, boolean isPlaying) {
                if (isFinishing() || isDestroyed()) return;
                long now = android.os.SystemClock.elapsedRealtime();
                if (isPlaying != lastCastPlayingState || now - lastCastStatusSyncMs >= 1000L) {
                    lastCastPlayingState = isPlaying;
                    lastCastStatusSyncMs = now;
                    BiliModels.TvPlaybackStatus st = new BiliModels.TvPlaybackStatus();
                    st.bvid = bvid != null ? bvid : "";
                    st.title = tvTitle.getText().toString();
                    st.posMs = posMs;
                    st.durationMs = durationMs;
                    st.playing = isPlaying;
                    st.danmakuEnabled = danmakuView.isDanmakuEnabled();
                    st.qn = liveRoomId > 0 ? liveQn : currentQn;
                    st.speed = currentSpeed;
                    st.volume = currentVolumePercent();
                    st.live = liveRoomId > 0;
                    repo.tvReceiverUpdateStatus(st);
                }
                if (scrubKeyCode == 0 && miniProgressBar != null && durationMs > 0) {
                    miniProgressBar.setProgress((int) Math.max(0, Math.min(1000, (posMs * 1000L) / durationMs)));
                }
            }
            @Override
            public void onPlaybackEnded() {
                if (prefs.isDisableAutoNextPlayEnabled()) return;
                if (isFinishing() || isDestroyed() || liveRoomId > 0) return;
                if (hasNextEpisode()) {
                    playNextEpisode();
                }
            }
            @Override
            public void onDanmakuSegmentNeeded(int segmentIndex) {
                if (liveRoomId <= 0 && currentAid > 0 && currentCid > 0) {
                    final int gen = loadGen;
                    final long cid = currentCid;
                    repo.getDanmaku(currentAid, cid, segmentIndex, new BiliRepository.Callback<List<BiliModels.DanmakuItem>>() {
                        @Override public void onSuccess(List<BiliModels.DanmakuItem> data) {
                            if (isFinishing() || isDestroyed() || gen != loadGen || cid != currentCid) return;
                            danmakuView.appendDanmakuList(data);
                        }
                        @Override public void onError(String message) {}
                    });
                }
            }
        });

        playerReady = true;
        handleIntent(getIntent());
        hideOsdImmediately();
    }

    @Override
    protected void onResume() {
        super.onResume();
        org.bili.rust.ui.ImageLoader.setPlaybackActive(true);
        castReceiver = org.bili.rust.cast.TvCastReceiverController.get(this);
        castReceiver.attachListener(castListener);
        if (liveDanmakuStoppedInStop) {
            liveDanmakuStoppedInStop = false;
            if (liveRoomId > 0) startLiveDanmakuIfNeeded();
        }
    }

    @Override
    protected void onPause() {
        endScrub(false);
        if (castReceiver != null) castReceiver.detachListener(castListener);
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        clearEarlyPrefetchState();
        handleIntent(intent);
        hideOsdImmediately();
    }

    private void showOsdBriefly() {
        endScrub(false);
        handler.removeCallbacks(hideOsdRunnable);
        if (heatmapView != null) {
            heatmapView.animate().cancel();
            heatmapView.setAlpha(1f);
            heatmapView.setVisibility(prefs != null && prefs.isHeatmapEnabled()
                    && liveRoomId <= 0 ? View.VISIBLE : View.GONE);
        }
        if (miniProgressBar != null) {
            miniProgressBar.animate().cancel();
            miniProgressBar.setAlpha(1f);
            miniProgressBar.setVisibility(liveRoomId > 0 ? View.GONE : View.VISIBLE);
        }
        if (osdTop != null) {
            osdTop.animate().cancel();
            osdTop.setVisibility(View.VISIBLE);
            osdTop.setAlpha(1f);
        }
        if (osdBottomChin != null) {
            osdBottomChin.animate().cancel();
            osdBottomChin.setVisibility(View.VISIBLE);
            osdBottomChin.setAlpha(1f);
        }
        handler.postDelayed(hideOsdRunnable, 4500);
    }

    /** 进入先出封面/骨架+loading，首帧到再撤，弱 GPU 不黑屏卡顿。 */
    private void showEntryCover(String pic) {
        android.view.View rootView = findViewById(android.R.id.content);
        if (!(rootView instanceof android.view.ViewGroup)) return;
        android.view.ViewGroup content = (android.view.ViewGroup) rootView;
        if (content.getChildCount() == 0) return;
        android.view.View frame = content.getChildAt(0);
        if (!(frame instanceof android.widget.FrameLayout)) return;
        if (entryCover == null) {
            entryCover = new android.widget.FrameLayout(this);
            entryCover.setBackgroundColor(0xFF000000);
            entryCoverImg = new android.widget.ImageView(this);
            entryCoverImg.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            entryCoverImg.setAlpha(0.55f);
            entryCover.addView(entryCoverImg, new android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT));
            ProgressBar spinner = new ProgressBar(this);
            entryCover.addView(spinner, new android.widget.FrameLayout.LayoutParams(
                    Math.round(56 * getResources().getDisplayMetrics().density),
                    Math.round(56 * getResources().getDisplayMetrics().density),
                    android.view.Gravity.CENTER));
            ((android.widget.FrameLayout) frame).addView(entryCover, 1,
                    new android.widget.FrameLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        }
        entryCover.animate().cancel();
        entryCover.setVisibility(View.VISIBLE);
        entryCover.setAlpha(1f);
        if (pic != null && !pic.isEmpty()) {
            org.bili.rust.ui.ImageLoader.loadSized(entryCoverImg, pic, 960, 540);
        } else {
            entryCoverImg.setImageDrawable(null);
        }
        handler.removeCallbacks(entryCoverTimeout);
        handler.postDelayed(entryCoverTimeout, 6000L);
    }

    private void hideEntryCover() {
        handler.removeCallbacks(entryCoverTimeout);
        if (entryCover == null || entryCover.getVisibility() != View.VISIBLE) return;
        entryCover.animate().cancel();
        entryCover.animate().alpha(0f)
                .setDuration(org.bili.rust.ui.MotionHelper.DURATION_MEDIUM_MS)
                .setInterpolator(org.bili.rust.ui.MotionHelper.EMPHASIZED_DECELERATE)
                .withEndAction(() -> entryCover.setVisibility(View.GONE)).start();
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        endScrub(false);
        // Save previous VOD progress and stop old ExoPlayer/buffers before switching source.
        if (controller != null) {
            if (bvid != null && !bvid.isEmpty() && liveRoomId <= 0) {
                long prevPosMs = controller.getCurrentPosition();
                if (prevPosMs > org.bili.rust.ui.PlayerSourceSwitchLogic.MIN_SAVE_PROGRESS_MS) {
                    if (prefs != null) prefs.saveVideoProgress(bvid, prevPosMs);
                    if (currentAid > 0 && currentCid > 0 && repo != null) {
                        repo.reportHeartbeat(currentAid, currentCid, prevPosMs / 1000L);
                    }
                }
            }
            controller.stopForSourceSwitch();
        }
        liveDanmakuStoppedInStop = false;
        String rawBvid = intent.getStringExtra("bvid");
        bvid = rawBvid != null ? rawBvid : "";
        liveRoomId = intent.getLongExtra("live_room_id", 0);
        currentCid = intent.getLongExtra("cid", 0);
        currentSeasonId = intent.getLongExtra("season_id", 0L);
        currentEpId = intent.getLongExtra("ep_id", 0L);
        currentAid = 0;
        currentAudioId = 0;
        currentReplyTotal = 0;
        pendingUserRequestedQn = 0;
        currentCoverUrl = "";
        lastStream = null;
        videoPages = null;
        videoBaseTitle = "";
        pgcDetailRequestedGen = -1;
        pgcEpisodes = null;
        currentPgcIndex = -1;
        pgcSeasonTitle = "";
        if (danmakuView != null) danmakuView.setDanmakuList(null);
        if (heatmapView != null) heatmapView.setDanmakuData(null, 0L);
        if (controller != null) {
            controller.setDiagnosticVideoTag(bvid, liveRoomId);
            controller.setSubtitleCues(null, false);
            controller.resetDanmakuSegments();
            controller.setSponsorSegments(null);
        }
        org.bili.rust.player.PlaybackDiagnostics.logLifecycle(
                "tv", "switch",
                org.bili.rust.player.PlaybackDiagnostics.sanitizeVideoTag(bvid, liveRoomId),
                System.identityHashCode(this));
        updateEpisodeChinVisibility();
        long initPos = Math.max(0L, intent.getLongExtra("pos_ms", 0));
        if (bvid.isEmpty() && liveRoomId <= 0) {
            DeepLinkHelper.ParsedTarget deep = DeepLinkHelper.parseIntent(intent);
            if (deep != null && deep.isValid()) {
                bvid = deep.bvid != null ? deep.bvid : "";
                liveRoomId = deep.liveRoomId;
                if (deep.startMs > 0) initPos = deep.startMs;
            }
        }
        currentQn = intent.getIntExtra("qn", org.bili.rust.ui.RoamingRuntimeHelper.resolveInitialQn(this, prefs, false, true, false));
        liveQn = org.bili.rust.ui.RoamingRuntimeHelper.resolveInitialQn(this, prefs, true, true, false);
        boolean dm = intent.getBooleanExtra("danmaku", repo.isDanmakuEnabled());
        String title = intent.getStringExtra("title");

        tvTitle.setText(title != null && !title.isEmpty() ? title : (liveRoomId > 0 ? "直播间 " + liveRoomId : bvid));
        danmakuView.setDanmakuEnabled(dm);
        if (btnTvDanmaku != null) {
            btnTvDanmaku.setText(dm ? "弹幕：开" : "弹幕：关");
            btnTvDanmaku.setTextColor(dm ? tvAccent() : 0xFFFFFFFF);
        }
        heatmapView.setVisibility(View.GONE);
        if (liveDanmakuClient != null) liveDanmakuClient.stop();
        isLiked = false;
        isFaved = false;
        isFollowing = false;
        currentOwnerMid = 0;
        currentOwnerName = "";
        updateChinMode(liveRoomId > 0);
        if (miniProgressBar != null) {
            miniProgressBar.setVisibility(liveRoomId > 0 ? View.GONE : View.VISIBLE);
        }
        updateFollowBtnUi();
        if (btnTvLike != null) btnTvLike.setText("赞/三连");
        if (btnTvFav != null) btnTvFav.setText("收藏");

        firstFrameLogged = false;
        playUrlRequestedCid = 0L;
        backConfirmDeadline = 0L;
        followStateSynced = false;
        handler.removeCallbacks(deferredFollowRunnable);
        loadGen++;
        entryStartElapsed = android.os.SystemClock.elapsedRealtime();
        String initPic = intent.getStringExtra("pic");
        if (initPic != null && !initPic.isEmpty()) currentCoverUrl = initPic;
        showEntryCover(initPic);
        if (liveRoomId > 0) loadLive(liveRoomId);
        else if (!bvid.isEmpty()) loadVideo(initPos);
    }

    private void loadLive(long roomId) {
        final int gen = loadGen;
        if (danmakuView != null) danmakuView.setLiveMode(true);
        if (btnTvPages != null) btnTvPages.setVisibility(View.GONE);
        if (btnTvQuality != null) btnTvQuality.setText(liveQnLabel(liveQn));
        handler.postDelayed(deferredFollowRunnable, 2000L);
        repo.getLiveRoomInfo(roomId, new BiliRepository.Callback<BiliModels.LiveRoomInfo>() {
            @Override
            public void onSuccess(BiliModels.LiveRoomInfo info) {
                if (isFinishing() || isDestroyed() || gen != loadGen || info == null) return;
                currentOwnerMid = info.uid;
                currentOwnerName = info.uname != null ? info.uname : "";
                String area = (info.areaName != null && !info.areaName.isEmpty()) ? ("[" + info.areaName + "] ") : "";
                String online = info.online > 0 ? (" · " + FormatUtils.formatCount(info.online) + "人气") : "";
                String t = (info.title != null && !info.title.isEmpty()) ? info.title : ("直播间 " + roomId);
                String anchor = !currentOwnerName.isEmpty() ? (" · " + currentOwnerName) : "";
                tvTitle.setText(area + t + anchor + online);
                if (followStateSynced) syncOwnerFollowState(currentOwnerMid);
            }
            @Override public void onError(String message) {}
        });
        if (gen == earlyGen && earlyLiveRequested) {
            if (earlyLiveStream != null) {
                BiliModels.LiveStreamInfo s = earlyLiveStream;
                earlyLiveStream = null;
                controller.playLiveStream(s);
            }
        } else {
            repo.getLivePlayUrl(roomId, liveQn, new BiliRepository.Callback<BiliModels.LiveStreamInfo>() {
                @Override public void onSuccess(BiliModels.LiveStreamInfo stream) {
                    if (isFinishing() || isDestroyed() || gen != loadGen) return;
                    controller.playLiveStream(stream);
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed() || gen != loadGen) return;
                    hideEntryCover();
                    org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "直播拉流失败: " + message, Toast.LENGTH_LONG).show();
                }
            });
        }
        startLiveDanmakuIfNeeded();
    }

    private void startLiveDanmakuIfNeeded() {
        if (liveRoomId <= 0 || repo == null) return;
        final int gen = loadGen;
        final long roomId = liveRoomId;
        if (liveDanmakuClient == null) liveDanmakuClient = new org.bili.rust.ui.LiveDanmakuClient();
        liveDanmakuClient.start(repo, roomId, list -> {
            if (isFinishing() || isDestroyed() || gen != loadGen || list == null || danmakuView == null || !danmakuView.isDanmakuEnabled()) return;
            for (BiliModels.LiveDanmakuMsg m : list) {
                if (m == null || m.text == null || m.text.isEmpty()) continue;
                String display = (m.uname != null && !m.uname.isEmpty()) ? (m.uname + ": " + m.text) : m.text;
                danmakuView.addLiveDanmaku(display);
            }
        });
    }

    private void applyVideoDetail(BiliModels.VideoDetail detail, long effectiveSeekMs, int gen) {
        if (isFinishing() || isDestroyed() || gen != loadGen || detail == null) return;
        currentAid = detail.aid;
        currentReplyTotal = Math.max(0, detail.reply);
        currentOwnerMid = detail.ownerMid;
        currentOwnerName = detail.ownerName != null ? detail.ownerName : "";
        if (followStateSynced) syncOwnerFollowState(currentOwnerMid);
        long targetCid = currentCid > 0 ? currentCid : detail.cid;
        currentCid = targetCid;
        videoPages = detail.pages;
        videoBaseTitle = detail.title != null ? detail.title : "";
        updateEpisodeChinVisibility();
        String idTag = org.bili.rust.ui.RoamingRuntimeHelper.formatIdBadge(prefs, bvid, detail.aid);
        tvTitle.setText(detail.title + ((prefs.isEnableAvEnabled() && !idTag.isEmpty()) ? " · " + idTag : ""));
        if (prefs.isAutoLikeEnabled() && !repo.isIncognito() && bvid != null && !bvid.equals(autoLikedBvid)) {
            BiliModels.AccountSession sess = repo.getSavedSession();
            if (sess != null && sess.mid > 0) {
                autoLikedBvid = bvid;
                repo.likeVideo(bvid, true, new BiliRepository.Callback<Boolean>() {
                    @Override public void onSuccess(Boolean ok) {
                        if (Boolean.TRUE.equals(ok)) {
                            isLiked = true;
                            if (btnTvLike != null) btnTvLike.setText("已赞");
                        }
                    }
                    @Override public void onError(String message) {}
                });
            }
        }
        controller.resetDanmakuSegments();
        controller.setSpeed(currentSpeed);
        if (detail.pic != null && !detail.pic.isEmpty()) {
            currentCoverUrl = detail.pic;
        }
        if (detail.pic != null && !detail.pic.isEmpty()
                && entryCover != null && entryCover.getVisibility() == View.VISIBLE) {
            org.bili.rust.ui.ImageLoader.loadSized(entryCoverImg, detail.pic, 960, 540);
        }
        if (playUrlRequestedCid != targetCid) {
            playUrlRequestedCid = targetCid;
            fetchPlayUrl(targetCid, effectiveSeekMs);
        }
        // 弹幕/防挡/推广段非首帧必需：延后加载，首帧与解码优先。
        handler.postDelayed(() -> {
            if (isFinishing() || isDestroyed() || gen != loadGen) return;
            loadDmMask(targetCid);
            loadDanmakuDeferred(detail, targetCid, gen);
        }, 1400L);
    }

    private void applyPlayStream(BiliModels.PlayStreamInfo stream, long seekMs) {
        lastStream = stream;
        int requestedForResolve = pendingUserRequestedQn > 0 ? pendingUserRequestedQn : currentQn;
        int preSelectQn = org.bili.rust.ui.QualitySelectionLogic.resolveEffectiveQn(stream, requestedForResolve, 0);
        stream.quality = preSelectQn;
        controller.playStreamWithAudio(stream, seekMs, currentAudioId);
        BiliModels.DashTrack active = controller.getActiveVideoTrack();
        int activeId = active != null ? active.id : 0;
        int effectiveQn = org.bili.rust.ui.QualitySelectionLogic.resolveEffectiveQn(stream, requestedForResolve, activeId);
        if (effectiveQn > 0) {
            currentQn = effectiveQn;
            stream.quality = effectiveQn;
            if (btnTvQuality != null) btnTvQuality.setText(QualitySheetDialog.defaultQnDesc(effectiveQn));
        }
        if (pendingUserRequestedQn > 0) {
            int req = pendingUserRequestedQn;
            pendingUserRequestedQn = 0;
            String notice = org.bili.rust.ui.QualitySelectionLogic.buildFallbackNotice(
                    req, effectiveQn, stream, false);
            if (notice != null) {
                org.bili.rust.ui.M3Feedback.snackbar(this, notice, Toast.LENGTH_LONG).show();
            } else {
                org.bili.rust.ui.RoamingRuntimeHelper.persistUserSelectedVodQn(this, prefs, true, effectiveQn);
                org.bili.rust.ui.M3Feedback.snackbar(this,
                        "已切换画质: " + QualitySheetDialog.defaultQnDesc(effectiveQn), Toast.LENGTH_SHORT).show();
            }
        }
        controller.setSpeed(currentSpeed);
    }

    private void requestBangumiDetailIfNeeded(final int gen) {
        if ((currentSeasonId <= 0 && currentEpId <= 0) || pgcDetailRequestedGen == gen || pgcEpisodes != null) {
            return;
        }
        pgcDetailRequestedGen = gen;
        repo.getBangumiDetail(currentSeasonId, currentEpId, new BiliRepository.Callback<BiliModels.BangumiDetail>() {
            @Override public void onSuccess(BiliModels.BangumiDetail bd) {
                if (isFinishing() || isDestroyed() || gen != loadGen || bd == null) return;
                pgcSeasonTitle = bd.title != null ? bd.title : "";
                pgcEpisodes = bd.episodes;
                syncCurrentPgcIndex();
                updateEpisodeChinVisibility();
            }
            @Override public void onError(String message) {
                if (gen == pgcDetailRequestedGen) pgcDetailRequestedGen = -1;
            }
        });
    }

    private void loadVideo(long seekMs) {
        final int gen = loadGen;
        if (danmakuView != null) danmakuView.setLiveMode(false);
        final long effectiveSeekMs = seekMs > 0 ? seekMs : prefs.getVideoProgress(bvid);
        handler.postDelayed(deferredFollowRunnable, 2000L);
        requestBangumiDetailIfNeeded(gen);
        // cid 已知时取流与详情并行（优先复用 onCreate 提前发起的请求）。
        if (currentCid > 0 && playUrlRequestedCid != currentCid) {
            playUrlRequestedCid = currentCid;
            if (gen == earlyGen && earlyPlayUrlCid == currentCid) {
                if (earlyPlayStream != null) {
                    BiliModels.PlayStreamInfo s = earlyPlayStream;
                    earlyPlayStream = null;
                    applyPlayStream(s, effectiveSeekMs);
                }
            } else {
                try {
                    android.util.Log.w(org.bili.rust.player.PlaybackDiagnostics.TAG,
                            "tv_fetch_parallel cid=" + currentCid);
                } catch (Throwable ignored) {}
                fetchPlayUrl(currentCid, effectiveSeekMs);
            }
        }
        if (gen == earlyGen && earlyDetailRequested) {
            if (earlyVideoDetail != null) {
                BiliModels.VideoDetail d = earlyVideoDetail;
                earlyVideoDetail = null;
                applyVideoDetail(d, effectiveSeekMs, gen);
            }
            return;
        }
        repo.getVideoDetail(bvid, new BiliRepository.Callback<BiliModels.VideoDetail>() {
            @Override
            public void onSuccess(BiliModels.VideoDetail detail) {
                applyVideoDetail(detail, effectiveSeekMs, gen);
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed() || gen != loadGen) return;
                hideEntryCover();
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "详情失败: " + message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void loadDanmakuDeferred(BiliModels.VideoDetail detail, long targetCid, int gen) {
        repo.getDanmaku(detail.aid, targetCid, 1, new BiliRepository.Callback<List<BiliModels.DanmakuItem>>() {
            @Override
            public void onSuccess(List<BiliModels.DanmakuItem> data) {
                if (isFinishing() || isDestroyed() || gen != loadGen) return;
                danmakuView.setDanmakuList(data);
                heatmapView.setDanmakuData(data, detail.duration * 1000L);
            }
            @Override public void onError(String message) {}
        });
        if (prefs.isSponsorBlockEnabled() && repo.isSponsorBlockEnabled()) {
            repo.getSponsorSegments(bvid, new BiliRepository.Callback<List<BiliModels.SponsorSegment>>() {
                @Override
                public void onSuccess(List<BiliModels.SponsorSegment> segs) {
                    if (isFinishing() || isDestroyed() || gen != loadGen) return;
                    controller.setSponsorSegments(segs);
                }
                @Override public void onError(String message) {}
            });
        }
    }

    private void syncCurrentPgcIndex() {
        currentPgcIndex = -1;
        if (pgcEpisodes == null) return;
        for (int i = 0; i < pgcEpisodes.size(); i++) {
            BiliModels.BangumiEpisode ep = pgcEpisodes.get(i);
            if ((currentEpId > 0 && ep.epId == currentEpId)
                    || (currentCid > 0 && ep.cid == currentCid)) {
                currentPgcIndex = i;
                break;
            }
        }
    }

    private void updateEpisodeChinVisibility() {
        boolean isPgcMulti = pgcEpisodes != null && pgcEpisodes.size() > 1;
        boolean isMultiP = videoPages != null && videoPages.size() > 1;
        boolean show = liveRoomId <= 0 && (isPgcMulti || isMultiP);
        if (btnTvPages != null) {
            btnTvPages.setVisibility(show ? View.VISIBLE : View.GONE);
            if (isPgcMulti) btnTvPages.setText("选集 (" + pgcEpisodes.size() + "集)");
            else if (isMultiP) btnTvPages.setText("选集 (" + videoPages.size() + "P)");
        }
        if (btnTvPrevEp != null) btnTvPrevEp.setVisibility(show ? View.VISIBLE : View.GONE);
        if (btnTvNextEp != null) btnTvNextEp.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private boolean hasNextEpisode() {
        if (pgcEpisodes != null && pgcEpisodes.size() > 1 && currentPgcIndex >= 0) {
            return currentPgcIndex + 1 < pgcEpisodes.size();
        }
        if (videoPages != null && videoPages.size() > 1) {
            for (int i = 0; i < videoPages.size(); i++) {
                if (videoPages.get(i).cid == currentCid) return i + 1 < videoPages.size();
            }
        }
        return false;
    }

    private void switchToPgcEpisode(int idx) {
        if (pgcEpisodes == null || idx < 0 || idx >= pgcEpisodes.size()) return;
        final int gen = ++loadGen;
        BiliModels.BangumiEpisode ep = pgcEpisodes.get(idx);
        currentPgcIndex = idx;
        currentEpId = ep.epId;
        bvid = ep.bvid;
        currentCid = ep.cid;
        currentAid = 0;
        currentReplyTotal = 0;
        lastStream = null;
        currentAudioId = 0;
        videoPages = null;
        isLiked = false;
        isFaved = false;
        if (btnTvLike != null) btnTvLike.setText("赞/三连");
        if (btnTvFav != null) btnTvFav.setText("收藏");
        String num = ep.title != null && !ep.title.isEmpty() ? ep.title : String.valueOf(idx + 1);
        String lt = ep.longTitle != null && !ep.longTitle.isEmpty() ? (" " + ep.longTitle) : "";
        tvTitle.setText((pgcSeasonTitle.isEmpty() ? "" : pgcSeasonTitle + " ") + "第" + num + "集" + lt);
        if (danmakuView != null) danmakuView.setDanmakuList(null);
        if (heatmapView != null) heatmapView.setDanmakuData(null, 0L);
        controller.resetDanmakuSegments();
        controller.setSponsorSegments(null);
        playUrlRequestedCid = currentCid;
        fetchPlayUrl(currentCid, 0L);
        repo.getVideoDetail(bvid, new BiliRepository.Callback<BiliModels.VideoDetail>() {
            @Override public void onSuccess(BiliModels.VideoDetail detail) {
                if (isFinishing() || isDestroyed() || gen != loadGen || detail == null) return;
                currentAid = detail.aid;
                currentReplyTotal = Math.max(0, detail.reply);
                loadDmMask(currentCid);
                loadDanmakuDeferred(detail, currentCid, gen);
            }
            @Override public void onError(String message) {}
        });
        org.bili.rust.ui.M3Feedback.snackbar(this, "正在播放第 " + num + " 集" + lt, Toast.LENGTH_SHORT).show();
    }

    private void switchToVideoPage(BiliModels.VideoPage chosen) {
        if (chosen == null) return;
        final int gen = ++loadGen;
        currentCid = chosen.cid;
        playUrlRequestedCid = chosen.cid;
        lastStream = null;
        String part = chosen.part != null ? chosen.part : "";
        tvTitle.setText((videoBaseTitle.isEmpty() ? "" : videoBaseTitle + " · ")
                + "P" + chosen.page + (part.isEmpty() ? "" : " " + part));
        controller.resetDanmakuSegments();
        if (danmakuView != null) danmakuView.setDanmakuList(null);
        if (heatmapView != null) heatmapView.setDanmakuData(null, 0L);
        fetchPlayUrl(chosen.cid, 0L);
        loadDmMask(chosen.cid);
        if (currentAid > 0) {
            final long cid = chosen.cid;
            final long durMs = chosen.duration > 0 ? chosen.duration * 1000L : 0L;
            repo.getDanmaku(currentAid, cid, 1, new BiliRepository.Callback<List<BiliModels.DanmakuItem>>() {
                @Override public void onSuccess(List<BiliModels.DanmakuItem> data) {
                    if (isFinishing() || isDestroyed() || gen != loadGen || cid != currentCid) return;
                    if (danmakuView != null) danmakuView.setDanmakuList(data);
                    if (heatmapView != null && durMs > 0) heatmapView.setDanmakuData(data, durMs);
                }
                @Override public void onError(String message) {}
            });
        }
        org.bili.rust.ui.M3Feedback.snackbar(this,
                "已切到 P" + chosen.page + (part.isEmpty() ? "" : " " + part), Toast.LENGTH_SHORT).show();
    }

    private void playNextEpisode() {
        if (pgcEpisodes != null && pgcEpisodes.size() > 1) {
            syncCurrentPgcIndex();
            int next = currentPgcIndex + 1;
            if (next < pgcEpisodes.size()) {
                switchToPgcEpisode(next);
            } else {
                org.bili.rust.ui.M3Feedback.snackbar(this, "已经是最后一集", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (videoPages != null && videoPages.size() > 1) {
            for (int i = 0; i < videoPages.size(); i++) {
                if (videoPages.get(i).cid == currentCid) {
                    if (i + 1 < videoPages.size()) {
                        switchToVideoPage(videoPages.get(i + 1));
                    } else {
                        org.bili.rust.ui.M3Feedback.snackbar(this, "已经是最后一P", Toast.LENGTH_SHORT).show();
                    }
                    return;
                }
            }
        }
    }

    private void playPrevEpisode() {
        if (pgcEpisodes != null && pgcEpisodes.size() > 1) {
            syncCurrentPgcIndex();
            int prev = currentPgcIndex - 1;
            if (prev >= 0) {
                switchToPgcEpisode(prev);
            } else {
                org.bili.rust.ui.M3Feedback.snackbar(this, "已经是第一集", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (videoPages != null && videoPages.size() > 1) {
            for (int i = 0; i < videoPages.size(); i++) {
                if (videoPages.get(i).cid == currentCid) {
                    if (i - 1 >= 0) {
                        switchToVideoPage(videoPages.get(i - 1));
                    } else {
                        org.bili.rust.ui.M3Feedback.snackbar(this, "已经是第一P", Toast.LENGTH_SHORT).show();
                    }
                    return;
                }
            }
        }
    }

    private void showEpisodeSelector() {
        showOsdBriefly();
        if (pgcEpisodes != null && pgcEpisodes.size() > 1) {
            syncCurrentPgcIndex();
            String[] labels = new String[pgcEpisodes.size()];
            for (int i = 0; i < pgcEpisodes.size(); i++) {
                BiliModels.BangumiEpisode ep = pgcEpisodes.get(i);
                String num = ep.title != null && !ep.title.isEmpty() ? ep.title : String.valueOf(i + 1);
                String lt = ep.longTitle != null && !ep.longTitle.isEmpty() ? ("  " + ep.longTitle) : "";
                labels[i] = "第" + num + "集" + lt;
            }
            TvChoiceDialog.show(this, "选择剧集（共 " + pgcEpisodes.size() + " 集）",
                    labels, Math.max(0, currentPgcIndex), this::switchToPgcEpisode);
            return;
        }
        if (videoPages == null || videoPages.size() <= 1) return;
        String[] labels = new String[videoPages.size()];
        int checked = 0;
        for (int i = 0; i < videoPages.size(); i++) {
            BiliModels.VideoPage p = videoPages.get(i);
            labels[i] = "P" + p.page + "  " + (p.part != null && !p.part.isEmpty() ? p.part : ("分P " + p.page));
            if (p.cid == currentCid) checked = i;
        }
        TvChoiceDialog.show(this, "选择分P", labels, checked,
                which -> switchToVideoPage(videoPages.get(which)));
    }

    private void fetchPlayUrl(long cid, long seekMs) {
        final int gen = loadGen;
        BiliRepository.Callback<BiliModels.PlayStreamInfo> cb = new BiliRepository.Callback<BiliModels.PlayStreamInfo>() {
            @Override
            public void onSuccess(BiliModels.PlayStreamInfo stream) {
                if (isFinishing() || isDestroyed() || gen != loadGen) return;
                applyPlayStream(stream, seekMs);
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed() || gen != loadGen) return;
                hideEntryCover();
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "拉流失败: " + message, Toast.LENGTH_LONG).show();
            }
        };
        if (currentSeasonId > 0 || currentEpId > 0) {
            repo.getPgcPlayUrl(bvid, cid, currentEpId, currentSeasonId, currentQn, cb);
        } else {
            repo.getPlayUrl(bvid, cid, currentQn, cb);
        }
    }

    private void openQualitySheet() {
        showOsdBriefly();
        if (liveRoomId > 0) {
            final int[] qns = {10000, 400, 250, 150};
            final String[] labels = {"原画 (最高码率)", "蓝光 (高码率)", "超清", "高清"};
            int checked = 0;
            for (int i = 0; i < qns.length; i++) if (qns[i] == liveQn) { checked = i; break; }
            TvChoiceDialog.show(this, "切换直播画质", labels, checked,
                    which -> switchLiveQn(qns[which]));
            return;
        }
        // TV frontend: remote-focus sections, not the Go/HD touch sheet.
        java.util.List<BiliModels.QualityOption> qualities = lastStream != null
                && lastStream.acceptQualities != null && !lastStream.acceptQualities.isEmpty()
                ? lastStream.acceptQualities : java.util.Collections.emptyList();
        java.util.List<BiliModels.DashTrack> audios = lastStream != null
                && lastStream.dashAudios != null ? lastStream.dashAudios
                : java.util.Collections.emptyList();
        if (qualities.isEmpty() && audios.isEmpty()) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "暂无可选画质", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] qLabels = new String[qualities.size()];
        int qChecked = -1;
        for (int i = 0; i < qualities.size(); i++) {
            BiliModels.QualityOption q = qualities.get(i);
            qLabels[i] = org.bili.rust.ui.QualitySelectionLogic.formatMenuOptionLabel(q, lastStream);
            if (q.qn == currentQn) qChecked = i;
        }
        String[] aLabels = new String[audios.size()];
        int aChecked = -1;
        for (int i = 0; i < audios.size(); i++) {
            BiliModels.DashTrack tr = audios.get(i);
            aLabels[i] = QualitySheetDialog.audioLabel(tr.id, tr.codecs);
            if (tr.id == currentAudioId) aChecked = i;
        }
        if (aChecked < 0 && audios.size() > 0) aChecked = 0;
        TvChoiceDialog.showSections(this, "画质与音质",
                new String[]{"清晰度", "音质"},
                new String[][]{qLabels, aLabels},
                new int[]{qChecked, aChecked},
                (section, which) -> {
                    if (section == 0) {
                        BiliModels.QualityOption q = qualities.get(which);
                        switchVodQn(q.qn, qLabels[which]);
                    } else {
                        BiliModels.DashTrack tr = audios.get(which);
                        currentAudioId = tr.id;
                        if (lastStream != null) {
                            controller.playStreamWithAudio(lastStream,
                                    controller.getCurrentPosition(), currentAudioId);
                            org.bili.rust.ui.M3Feedback.snackbar(
                                    TvPlayerActivity.this,
                                    "切换音轨: " + aLabels[which], Toast.LENGTH_SHORT).show();
                        }
                    }
                });
    }

    /** Switch live quality (shared by the OSD sheet and the phone remote). */
    private void switchLiveQn(int qn) {
        if (liveRoomId <= 0 || qn <= 0) return;
        liveQn = qn;
        prefs.setLiveQn(qn);
        if (btnTvQuality != null) btnTvQuality.setText(liveQnLabel(liveQn));
        repo.getLivePlayUrl(liveRoomId, liveQn, new BiliRepository.Callback<BiliModels.LiveStreamInfo>() {
            @Override public void onSuccess(BiliModels.LiveStreamInfo stream) {
                if (isFinishing() || isDestroyed()) return;
                controller.playLiveStream(stream);
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "已切换直播画质：" + liveQnLabel(liveQn), Toast.LENGTH_SHORT).show();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "切换失败：" + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** Switch VOD quality (shared by the OSD sheet and the phone remote). */
    private void switchVodQn(int qn, String desc) {
        if (qn <= 0) return;
        String cleanDesc = QualitySheetDialog.defaultQnDesc(qn);
        if (lastStream != null && org.bili.rust.ui.QualitySelectionLogic.hasDashTrack(lastStream, qn)) {
            lastStream.quality = qn;
            controller.playStreamWithAudio(lastStream, controller.getCurrentPosition(), currentAudioId);
            controller.setSpeed(currentSpeed);
            BiliModels.DashTrack active = controller.getActiveVideoTrack();
            int activeId = active != null ? active.id : 0;
            int actualQn = org.bili.rust.ui.QualitySelectionLogic.resolveEffectiveQn(lastStream, qn, activeId);
            currentQn = actualQn;
            lastStream.quality = actualQn;
            if (btnTvQuality != null) btnTvQuality.setText(QualitySheetDialog.defaultQnDesc(actualQn));
            String notice = org.bili.rust.ui.QualitySelectionLogic.buildFallbackNotice(
                    qn, actualQn, lastStream, actualQn < qn);
            if (notice != null) {
                org.bili.rust.ui.M3Feedback.snackbar(this, notice, Toast.LENGTH_LONG).show();
            } else {
                org.bili.rust.ui.RoamingRuntimeHelper.persistUserSelectedVodQn(this, prefs, true, actualQn);
                org.bili.rust.ui.M3Feedback.snackbar(this,
                        "已切换画质: " + QualitySheetDialog.defaultQnDesc(actualQn), Toast.LENGTH_SHORT).show();
            }
            return;
        }
        pendingUserRequestedQn = qn;
        currentQn = qn;
        if (btnTvQuality != null) btnTvQuality.setText(cleanDesc);
        if (currentCid > 0) fetchPlayUrl(currentCid, controller.getCurrentPosition());
        org.bili.rust.ui.M3Feedback.snackbar(this, "正在请求 " + cleanDesc + "…", Toast.LENGTH_SHORT).show();
    }

    private int currentVolumePercent() {
        try {
            android.media.AudioManager am =
                    (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) return -1;
            int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
            if (max <= 0) return -1;
            return Math.round(am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) * 100f / max);
        } catch (Throwable t) {
            return -1;
        }
    }

    private void setVolumePercent(int percent) {
        try {
            android.media.AudioManager am =
                    (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) return;
            int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
            int target = Math.round(Math.max(0, Math.min(100, percent)) * max / 100f);
            am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, target, 0);
        } catch (Throwable ignored) {
        }
    }

    private void toggleDanmaku() {
        boolean next = !danmakuView.isDanmakuEnabled();
        danmakuView.setDanmakuEnabled(next);
        repo.setDanmakuEnabled(next);
        if (btnTvDanmaku != null) {
            btnTvDanmaku.setText(next ? "弹幕：开" : "弹幕：关");
            btnTvDanmaku.setTextColor(next ? tvAccent() : 0xFFFFFFFF);
        }
        org.bili.rust.ui.M3Feedback.snackbar(this, next ? "弹幕已开启" : "弹幕已关闭", Toast.LENGTH_SHORT).show();
    }

    private TextView addChinPill(android.widget.LinearLayout row, String label, View.OnClickListener listener) {
        float d = getResources().getDisplayMetrics().density;
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(0xFFFFFFFF);
        tv.setTextSize(14f);
        tv.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_tv_pill_focus);
        tv.setPadding((int) (14 * d), (int) (7 * d), (int) (14 * d), (int) (7 * d));
        tv.setFocusable(true);
        tv.setOnClickListener(v -> {
            showOsdBriefly();
            if (listener != null) listener.onClick(v);
        });
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart((int) (10 * d));
        row.addView(tv, lp);
        return tv;
    }

    private void updateChinMode(boolean isLive) {
        int vodVis = isLive ? View.GONE : View.VISIBLE;
        if (btnTvSpeed != null) btnTvSpeed.setVisibility(vodVis);
        if (btnTvJump != null) btnTvJump.setVisibility(vodVis);
        if (btnTvLike != null) btnTvLike.setVisibility(vodVis);
        if (btnTvFav != null) btnTvFav.setVisibility(vodVis);
        if (btnTvRelated != null) btnTvRelated.setVisibility(vodVis);
        if (btnTvComments != null) btnTvComments.setVisibility(vodVis);
        if (isLive && btnTvPages != null) btnTvPages.setVisibility(View.GONE);
    }

    private static String liveQnLabel(int qn) {
        if (qn >= 10000) return "原画";
        if (qn >= 400) return "蓝光";
        if (qn >= 250) return "超清";
        return "高清";
    }

    private void syncOwnerFollowState(long mid) {
        if (mid <= 0) return;
        final boolean[] relationFailed = {false};
        final Boolean[] cardFollowing = {null};
        repo.getRelation(mid, new BiliRepository.Callback<Boolean>() {
            @Override public void onSuccess(Boolean following) {
                if (isFinishing() || isDestroyed()) return;
                isFollowing = Boolean.TRUE.equals(following);
                updateFollowBtnUi();
            }
            @Override public void onError(String message) {
                relationFailed[0] = true;
                if (cardFollowing[0] != null && !isFinishing() && !isDestroyed()) {
                    isFollowing = isFollowing || cardFollowing[0];
                    updateFollowBtnUi();
                }
            }
        });
        repo.getUserCard(mid, new BiliRepository.Callback<BiliModels.UserCardInfo>() {
            @Override public void onSuccess(BiliModels.UserCardInfo card) {
                if (isFinishing() || isDestroyed() || card == null) return;
                cardFollowing[0] = card.following;
                if (relationFailed[0]) {
                    isFollowing = isFollowing || card.following;
                    updateFollowBtnUi();
                }
            }
            @Override public void onError(String message) {}
        });
    }

    private void updateFollowBtnUi() {
        if (btnTvFollow == null) return;
        btnTvFollow.setText(isFollowing ? "已关注" : "+ 关注");
        btnTvFollow.setTextColor(isFollowing ? tvAccent() : 0xFFFFFFFF);
    }

    private void toggleTvFollow() {
        if (currentOwnerMid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "正在加载 UP 主信息", Toast.LENGTH_SHORT).show();
            return;
        }
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "请先在主页扫码登录后关注", Toast.LENGTH_SHORT).show();
            return;
        }
        final boolean targetFollow = !isFollowing;
        repo.modifyRelation(currentOwnerMid, targetFollow ? 1 : 2, new BiliRepository.Callback<Boolean>() {
            @Override public void onSuccess(Boolean ok) {
                if (isFinishing() || isDestroyed()) return;
                isFollowing = targetFollow;
                updateFollowBtnUi();
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this,
                        targetFollow ? ("已关注 " + currentOwnerName) : ("已取消关注 " + currentOwnerName),
                        Toast.LENGTH_SHORT).show();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "关注操作失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void triggerTvLike() {
        if (bvid == null || bvid.isEmpty()) return;
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "请先在主页扫码登录后点赞", Toast.LENGTH_SHORT).show();
            return;
        }
        final boolean next = !isLiked;
        repo.likeVideo(bvid, next, new BiliRepository.Callback<Boolean>() {
            @Override public void onSuccess(Boolean ok) {
                if (isFinishing() || isDestroyed()) return;
                isLiked = next;
                if (btnTvLike != null) {
                    btnTvLike.setText(isLiked ? "已赞" : "赞/三连");
                    btnTvLike.setTextColor(isLiked ? tvAccent() : 0xFFFFFFFF);
                }
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, isLiked ? "已点赞（长按可一键三连）" : "已取消点赞", Toast.LENGTH_SHORT).show();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "点赞失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void triggerTvTriple(View anchor) {
        if (bvid == null || bvid.isEmpty()) return;
        if (anchor != null) anchor.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "请先在主页扫码登录后一键三连", Toast.LENGTH_SHORT).show();
            return;
        }
        repo.tripleVideo(bvid, new BiliRepository.Callback<Boolean>() {
            @Override public void onSuccess(Boolean ok) {
                if (isFinishing() || isDestroyed()) return;
                isLiked = true;
                isFaved = true;
                if (btnTvLike != null) {
                    btnTvLike.setText("已三连");
                    btnTvLike.setTextColor(tvAccent());
                }
                if (btnTvFav != null) {
                    btnTvFav.setText("已收藏");
                    btnTvFav.setTextColor(tvAccent());
                }
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "一键三连成功！感谢支持", Toast.LENGTH_SHORT).show();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "三连失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void triggerTvFavorite() {
        if (currentAid <= 0) return;
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "请先在主页扫码登录后收藏", Toast.LENGTH_SHORT).show();
            return;
        }
        repo.getFavFolders(s.mid, new BiliRepository.Callback<List<BiliModels.FavFolder>>() {
            @Override public void onSuccess(List<BiliModels.FavFolder> folders) {
                if (isFinishing() || isDestroyed()) return;
                if (folders == null || folders.isEmpty()) {
                    org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "未找到收藏夹", Toast.LENGTH_SHORT).show();
                    return;
                }
                String[] names = new String[folders.size()];
                for (int i = 0; i < folders.size(); i++) {
                    names[i] = folders.get(i).title + " (" + folders.get(i).mediaCount + ")";
                }
                TvChoiceDialog.show(TvPlayerActivity.this, "添加到收藏夹", names, -1, which -> {
                            long fid = folders.get(which).id;
                            repo.favoriteVideo(currentAid, String.valueOf(fid), "", new BiliRepository.Callback<Boolean>() {
                                @Override public void onSuccess(Boolean ok) {
                                    if (isFinishing() || isDestroyed()) return;
                                    isFaved = true;
                                    if (btnTvFav != null) {
                                        btnTvFav.setText("已收藏");
                                        btnTvFav.setTextColor(tvAccent());
                                    }
                                    org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "已收藏到「" + folders.get(which).title + "」", Toast.LENGTH_SHORT).show();
                                }
                                @Override public void onError(String message) {
                                    if (isFinishing() || isDestroyed()) return;
                                    org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "收藏失败: " + message, Toast.LENGTH_SHORT).show();
                                }
                            });
                        });
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "获取收藏夹失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private int tvAccent() {
        return org.bili.rust.ui.ThemeHelper.paletteById(
                org.bili.rust.ui.UiPrefs.get(this).getThemePalette()).accentColor;
    }

    private void showTvRelatedDialog() {
        if (bvid == null || bvid.isEmpty()) return;
        repo.getRelatedVideos(bvid, new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
            @Override public void onSuccess(List<BiliModels.VideoCard> list) {
                if (isFinishing() || isDestroyed()) return;
                if (list == null || list.isEmpty()) {
                    org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "暂无相关推荐", Toast.LENGTH_SHORT).show();
                    return;
                }
                int limit = Math.min(list.size(), 15);
                String[] items = new String[limit];
                for (int i = 0; i < limit; i++) {
                    BiliModels.VideoCard c = list.get(i);
                    items[i] = c.title + "\n" + c.ownerName + " · " + FormatUtils.formatCount(c.view) + "播放";
                }
                TvChoiceDialog.show(TvPlayerActivity.this, "相关推荐（遥控器选播）", items, -1, which -> {
                            BiliModels.VideoCard chosen = list.get(which);
                            Intent ni = new Intent(TvPlayerActivity.this, TvPlayerActivity.class);
                            ni.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                            ni.putExtra("bvid", chosen.bvid);
                            ni.putExtra("cid", chosen.cid);
                            ni.putExtra("title", chosen.title);
                            org.bili.rust.ui.MotionHelper.startTv(TvPlayerActivity.this, ni);
                        });
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "获取相关推荐失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void cancelTvReplyPager() {
        if (tvReplyPager != null) {
            tvReplyPager.cancel();
            tvReplyPager = null;
        }
    }

    /**
     * Full comment browser for the TV player: streams every page of the selected sort order into
     * a D-Pad scrollable list, with a pause / resume button and a live loaded/total title.
     */
    private void showTvCommentsDialog(final int mode) {
        if (currentAid <= 0) return;
        cancelTvReplyPager();
        if (tvCommentsDialog != null && tvCommentsDialog.isShowing()) tvCommentsDialog.dismiss();
        final long aid = currentAid;
        final int totalHint = (int) Math.min(Integer.MAX_VALUE, Math.max(0, currentReplyTotal));
        repo.getReplies(aid, "", mode, new BiliRepository.Callback<BiliModels.ReplyPage>() {
            @Override public void onSuccess(BiliModels.ReplyPage page) {
                if (isFinishing() || isDestroyed()) return;
                List<BiliModels.ReplyItem> first = page != null && page.items != null
                        ? page.items : java.util.Collections.<BiliModels.ReplyItem>emptyList();
                if (first.isEmpty()) {
                    org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "暂无评论", Toast.LENGTH_SHORT).show();
                    return;
                }
                final String label = mode == 2 ? "最新评论" : "最热评论";
                final java.util.ArrayList<BiliModels.ReplyItem> rows = new java.util.ArrayList<>(first);
                final java.util.HashSet<Long> seen = new java.util.HashSet<>();
                for (BiliModels.ReplyItem it : first) seen.add(it.rpid);
                final android.widget.BaseAdapter listAdapter = new android.widget.BaseAdapter() {
                    @Override public int getCount() { return rows.size(); }
                    @Override public Object getItem(int position) { return rows.get(position); }
                    @Override public long getItemId(int position) { return position; }
                    @Override public View getView(int position, View convertView, android.view.ViewGroup parent) {
                        TextView tv;
                        if (convertView instanceof TextView) {
                            tv = (TextView) convertView;
                        } else {
                            tv = new TextView(TvPlayerActivity.this);
                            tv.setTextColor(0xFFEEEEEE);
                            tv.setTextSize(15f);
                            tv.setLineSpacing(0f, 1.15f);
                            int padH = (int) (18 * getResources().getDisplayMetrics().density);
                            int padV = (int) (10 * getResources().getDisplayMetrics().density);
                            tv.setPadding(padH, padV, padH, padV);
                        }
                        BiliModels.ReplyItem r = rows.get(position);
                        String msg = r.message != null ? r.message.replace('\n', ' ') : "";
                        tv.setText(r.uname + " · 赞 " + FormatUtils.formatCount(r.like) + "\n" + msg);
                        return tv;
                    }
                };
                final androidx.appcompat.app.AlertDialog dialog = new com.google.android.material.dialog.MaterialAlertDialogBuilder(TvPlayerActivity.this)
                        .setTitle(label + " · " + FormatUtils.formatCount(rows.size())
                                + (totalHint > 0 ? " / " + FormatUtils.formatCount(totalHint) : "") + " 条")
                        .setAdapter(listAdapter, null)
                        .setPositiveButton("暂停", null)
                        .setNeutralButton(mode == 2 ? "切到最热" : "切到最新",
                                (d, w) -> showTvCommentsDialog(mode == 2 ? 3 : 2))
                        .setNegativeButton("关闭", null)
                        .create();
                tvCommentsDialog = dialog;
                dialog.setOnDismissListener(d -> {
                    if (tvCommentsDialog == dialog) {
                        cancelTvReplyPager();
                        tvCommentsDialog = null;
                    }
                });
                String nextOffset = page.nextOffset != null ? page.nextOffset : "";
                if (page.isEnd || nextOffset.isEmpty()) {
                    dialog.show();
                    android.widget.Button pos = dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE);
                    if (pos != null) pos.setVisibility(View.GONE);
                    return;
                }
                final org.bili.rust.ui.ReplyPager pager = new org.bili.rust.ui.ReplyPager(
                        repo, new org.bili.rust.ui.ReplyPager.Sink() {
                            @Override public int size() { return rows.size(); }
                            @Override public int append(List<BiliModels.ReplyItem> items) {
                                int added = 0;
                                for (BiliModels.ReplyItem it : items) {
                                    if (it != null && seen.add(it.rpid)) {
                                        rows.add(it);
                                        added++;
                                    }
                                }
                                return added;
                            }
                        }, aid, mode, totalHint, nextOffset, (loaded, hint, done, paused, error) -> {
                            listAdapter.notifyDataSetChanged();
                            if (tvCommentsDialog != dialog || !dialog.isShowing()) return;
                            dialog.setTitle(label + " · " + FormatUtils.formatCount(loaded)
                                    + (totalHint > 0 ? " / " + FormatUtils.formatCount(totalHint) : "") + " 条"
                                    + (done ? " · 已全部载入" : (error ? " · 载入中断" : (paused ? " · 已暂停" : ""))));
                            android.widget.Button pos = dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE);
                            if (pos != null) {
                                if (done) {
                                    pos.setVisibility(View.GONE);
                                } else {
                                    pos.setVisibility(View.VISIBLE);
                                    pos.setText(error ? "重试" : (paused ? "继续载入" : "暂停"));
                                }
                            }
                        });
                tvReplyPager = pager;
                dialog.setOnShowListener(d -> {
                    android.widget.Button pos = dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE);
                    if (pos != null) pos.setOnClickListener(v -> {
                        if (pager.isDone()) return;
                        if (pager.isPaused() || pager.isError()) pager.resume();
                        else pager.pause();
                    });
                });
                dialog.show();
                if (dialog.getListView() != null) {
                    dialog.getListView().setFocusable(true);
                    dialog.getListView().requestFocus();
                }
                pager.resume();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "评论加载失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showTvSleepTimerDialog() {
        final String[] labels = {"关闭定时", "15 分钟后退出播放", "30 分钟后退出播放", "60 分钟后退出播放"};
        final long[] mins = {0L, 15L, 30L, 60L};
        TvChoiceDialog.show(this, "定时关闭", labels, -1, which -> {
                    if (sleepRunnable != null) {
                        handler.removeCallbacks(sleepRunnable);
                        sleepRunnable = null;
                    }
                    if (mins[which] <= 0) {
                        if (btnTvSleep != null) btnTvSleep.setText("定时");
                        org.bili.rust.ui.M3Feedback.snackbar(this, "已取消定时关闭", Toast.LENGTH_SHORT).show();
                    } else {
                        if (btnTvSleep != null) btnTvSleep.setText("定时:" + mins[which] + "分");
                        sleepRunnable = () -> {
                            if (!isFinishing() && !isDestroyed()) {
                                org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this, "定时时间到，已自动退出播放", Toast.LENGTH_LONG).show();
                                finish();
                            }
                        };
                        handler.postDelayed(sleepRunnable, mins[which] * 60_000L);
                        org.bili.rust.ui.M3Feedback.snackbar(this, "已设置 " + mins[which] + " 分钟后退出播放", Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void handleRemoteCommand(BiliModels.CastCommand cmd) {
        showOsdBriefly();
        switch (cmd.cmd) {
            case "play":
                if (cmd.bvid != null && !cmd.bvid.isEmpty()) {
                    repo.setDanmakuEnabled(cmd.danmaku);
                    Intent castIntent = new Intent(this, TvPlayerActivity.class);
                    castIntent.putExtra("bvid", cmd.bvid);
                    if (cmd.cid > 0) castIntent.putExtra("cid", cmd.cid);
                    if (cmd.title != null && !cmd.title.isEmpty()) castIntent.putExtra("title", cmd.title);
                    if (cmd.posMs > 0) castIntent.putExtra("pos_ms", cmd.posMs);
                    castIntent.putExtra("qn", cmd.qn > 0 ? cmd.qn : prefs.getDefaultWifiQn());
                    castIntent.putExtra("danmaku", cmd.danmaku);
                    setIntent(castIntent);
                    clearEarlyPrefetchState();
                    handleIntent(castIntent);
                }
                break;
            case "pause": controller.pause(); break;
            case "resume": controller.play(); break;
            case "seek": if (liveRoomId <= 0) controller.seekTo(cmd.posMs); break;
            case "seek_delta": if (liveRoomId <= 0) controller.seekBy(cmd.posMs); break;
            case "toggle_danmaku": toggleDanmaku(); break;
            case "speed":
                if (liveRoomId <= 0 && cmd.speed >= 0.25f && cmd.speed <= 3.0f) {
                    currentSpeed = cmd.speed;
                    prefs.setSavedSpeed(currentSpeed);
                    controller.setSpeed(currentSpeed);
                    if (btnTvSpeed != null) btnTvSpeed.setText("倍速：" + currentSpeed + "x");
                    org.bili.rust.ui.M3Feedback.snackbar(this, "倍速 " + currentSpeed + "x", Toast.LENGTH_SHORT).show();
                }
                break;
            case "volume":
                if (cmd.volume >= 0 && cmd.volume <= 100) {
                    setVolumePercent(cmd.volume);
                    org.bili.rust.ui.M3Feedback.snackbar(this, "音量 " + cmd.volume + "%", Toast.LENGTH_SHORT).show();
                }
                break;
            case "switch_qn":
                if (cmd.qn > 0) {
                    if (liveRoomId > 0) {
                        switchLiveQn(cmd.qn);
                    } else {
                        switchVodQn(cmd.qn, QualitySheetDialog.defaultQnDesc(cmd.qn));
                    }
                }
                break;
            case "stop": finish(); break;
        }
    }

    private boolean isOsdChinVisible() {
        return osdBottomChin != null && osdBottomChin.getVisibility() == View.VISIBLE;
    }

    private boolean isFocusInsideOsdChin() {
        if (osdBottomChin == null || osdBottomChin.getVisibility() != View.VISIBLE) return false;
        View focused = getCurrentFocus();
        if (focused == null) return false;
        android.view.ViewParent p = focused.getParent();
        while (p instanceof View) {
            if (p == osdBottomChin) return true;
            p = p.getParent();
        }
        return focused == osdBottomChin;
    }

    private void hideOsdImmediately() {
        handler.removeCallbacks(hideOsdRunnable);
        if (osdBottomChin != null) {
            osdBottomChin.clearFocus();
            osdBottomChin.animate().cancel();
            osdBottomChin.setVisibility(View.GONE);
        }
        if (osdTop != null) {
            osdTop.animate().cancel();
            osdTop.setVisibility(View.GONE);
        }
        if (heatmapView != null) {
            heatmapView.animate().cancel();
            heatmapView.setVisibility(View.GONE);
        }
        if (miniProgressBar != null) {
            miniProgressBar.animate().cancel();
            miniProgressBar.setVisibility(View.GONE);
        }
    }


    /**
     * Progress-bar remote logic, separate from OSD pill navigation:
     * when the chin is not focused, LEFT/RIGHT tap = 10s step and
     * long-press = scrub preview accelerating past hold thresholds,
     * released to seek. When the chin is focused, LEFT/RIGHT move
     * between pills (DOWN enters the chin, UP/BACK leaves it), so
     * seeking and player controls never fight over the same key.
     */
    private void endScrub(boolean commitSeek) {
        if (scrubKeyCode == 0) return;
        handler.removeCallbacks(scrubTick);
        if (commitSeek && controller != null && liveRoomId <= 0) {
            long hold = android.os.SystemClock.elapsedRealtime() - scrubStartElapsed;
            if (org.bili.rust.player.TvSeekLogic.isTap(hold)) {
                controller.seekBy(scrubDirection
                        * org.bili.rust.player.TvSeekLogic.TAP_STEP_MS);
            } else {
                controller.seekTo(scrubTargetMs);
            }
        }
        scrubKeyCode = 0;
        if (seekOsd != null) seekOsd.setVisibility(View.GONE);
        if (miniProgressBar != null && (osdBottomChin == null || osdBottomChin.getVisibility() != View.VISIBLE)) {
            miniProgressBar.animate().cancel();
            miniProgressBar.setVisibility(View.GONE);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (scrubKeyCode != 0 && key == scrubKeyCode
                && event.getAction() == KeyEvent.ACTION_UP) {
            endScrub(!event.isCanceled());
            return true;
        }
        if (scrubKeyCode != 0 && key == KeyEvent.KEYCODE_BACK
                && event.getAction() == KeyEvent.ACTION_DOWN) {
            endScrub(false);
            return true;
        }
        boolean seekKey = key == KeyEvent.KEYCODE_DPAD_LEFT
                || key == KeyEvent.KEYCODE_DPAD_RIGHT
                || key == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                || key == KeyEvent.KEYCODE_MEDIA_REWIND;
        if (seekKey && liveRoomId <= 0 && controller != null
                && !isOsdChinVisible()) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (scrubKeyCode == 0) {
                    scrubKeyCode = key;
                    scrubDirection = (key == KeyEvent.KEYCODE_DPAD_RIGHT
                            || key == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) ? 1 : -1;
                    scrubStartElapsed = android.os.SystemClock.elapsedRealtime();
                    scrubTargetMs = controller.getCurrentPosition();
                    handler.removeCallbacks(scrubTick);
                    handler.postDelayed(scrubTick, 120L);
                }
                return true; // repeats are driven by scrubTick, not key repeat
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void updateSeekOsd() {
        if (seekOsd == null || controller == null) return;
        long duration = controller.getDuration();
        seekOsd.setText((scrubDirection > 0 ? "▶▶ " : "◀◀ ")
                + FormatUtils.formatDuration(scrubTargetMs / 1000L)
                + (duration > 0 ? " / " + FormatUtils.formatDuration(duration / 1000L) : ""));
        seekOsd.setVisibility(View.VISIBLE);
        if (miniProgressBar != null && duration > 0) {
            miniProgressBar.animate().cancel();
            miniProgressBar.setAlpha(1f);
            miniProgressBar.setVisibility(View.VISIBLE);
            miniProgressBar.setProgress((int) Math.max(0, Math.min(1000,
                    scrubTargetMs * 1000L / duration)));
        }
    }

    /** TV quick jump: preset remote choices, no EditText / IME. */
    private void showTvQuickJump() {
        if (controller == null || liveRoomId > 0) return;
        long duration = controller.getDuration();
        long pos = controller.getCurrentPosition();
        String[] labels = {"回到开头", "跳到 25%", "跳到 50%", "跳到 75%",
                "后退 1 分钟", "前进 1 分钟", "前进 5 分钟"};
        TvChoiceDialog.show(this, "空降", labels, -1, which -> {
            long target;
            switch (which) {
                case 0: target = 0L; break;
                case 1: target = duration / 4L; break;
                case 2: target = duration / 2L; break;
                case 3: target = duration * 3L / 4L; break;
                case 4: target = pos - 60_000L; break;
                case 5: target = pos + 60_000L; break;
                default: target = pos + 300_000L; break;
            }
            target = org.bili.rust.player.TvSeekLogic.clampTarget(target, duration);
            controller.seekTo(target);
            org.bili.rust.ui.M3Feedback.snackbar(this,
                    "已空降到 " + FormatUtils.formatDuration(target / 1000L),
                    Toast.LENGTH_SHORT).show();
        });
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        boolean osdVisible = osdBottomChin != null && osdBottomChin.getVisibility() == View.VISIBLE;
        boolean osdFocused = isFocusInsideOsdChin();

        // 菜单键：第一次出下拉（顶部 OSD+下巴），已出时再按收起。
        // 弹幕开关在下巴按钮里，菜单键不再兼职切弹幕。
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (event.getRepeatCount() > 0) return true;
            if (osdVisible) {
                backConfirmDeadline = 0L;
                hideOsdImmediately();
            } else {
                showOsdBriefly();
            }
            return true;
        }
        // 返回键三段式（解决单击呼出下巴与双击退出冲突）：
        // 第1次（下巴隐藏）：呼出下巴并把焦点放到首个控制项，不弹退出提示；
        // 第2次（下巴已显示且未在确认窗口）：进入确认窗口并提示「再按一次返回退出播放」；
        // 第3次（确认窗口内再按）：退出播放器。
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.getRepeatCount() > 0) return true;
            if (!osdVisible) {
                backConfirmDeadline = 0L;
                showOsdBriefly();
                if (btnTvQuality != null) btnTvQuality.requestFocus();
                return true;
            }
            long now = android.os.SystemClock.elapsedRealtime();
            if (now < backConfirmDeadline) {
                backConfirmDeadline = 0L;
                finish();
            } else {
                backConfirmDeadline = now + BACK_CONFIRM_WINDOW_MS;
                showOsdBriefly();
                org.bili.rust.ui.M3Feedback.snackbar(this,
                        "再按一次返回退出播放", Toast.LENGTH_SHORT).show();
                handler.removeCallbacks(hideOsdRunnable);
                handler.postDelayed(hideOsdRunnable, BACK_CONFIRM_WINDOW_MS);
            }
            return true;
        }

        // Allow D-Pad navigation & click when user is interacting with OSD bottom chin controls
        if (osdVisible && (keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) && !osdFocused) {
            // Chin shown: L/R belong to chin buttons, never seek.
            if (btnTvQuality != null) btnTvQuality.requestFocus();
            showOsdBriefly();
            return true;
        }
        if (osdVisible && osdFocused) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                backConfirmDeadline = 0L;
                hideOsdImmediately();
                return true;
            }
            showOsdBriefly();
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                    || keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                return super.onKeyDown(keyCode, event);
            }
        }

        // Pressing DPAD_DOWN when OSD is hidden brings up OSD and focuses the bottom control bar
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && !osdFocused) {
            showOsdBriefly();
            if (btnTvQuality != null) btnTvQuality.requestFocus();
            return true;
        }

        showOsdBriefly();
        if (event.getRepeatCount() > 0 && (
                keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || keyCode == KeyEvent.KEYCODE_BUTTON_A
                || keyCode == KeyEvent.KEYCODE_MEDIA_NEXT || keyCode == KeyEvent.KEYCODE_CHANNEL_UP
                || keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN
                || keyCode == KeyEvent.KEYCODE_BUTTON_X || keyCode == KeyEvent.KEYCODE_BUTTON_Y
                || keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_SETTINGS)) {
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            controller.togglePlayPause();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_NEXT || keyCode == KeyEvent.KEYCODE_CHANNEL_UP) {
            playNextEpisode();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) {
            playPrevEpisode();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_R1 && liveRoomId <= 0) {
            controller.seekBy(org.bili.rust.player.TvSeekLogic.TAP_STEP_MS);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L1 && liveRoomId <= 0) {
            controller.seekBy(-org.bili.rust.player.TvSeekLogic.TAP_STEP_MS);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_X) {
            toggleDanmaku();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_Y || keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_SETTINGS) {
            openQualitySheet();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            org.bili.rust.ui.ImageLoader.trimMemory();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        org.bili.rust.ui.ImageLoader.setPlaybackActive(false);
        org.bili.rust.player.PlaybackDiagnostics.logLifecycle(
                "tv", "stop_pause",
                org.bili.rust.player.PlaybackDiagnostics.sanitizeVideoTag(bvid, liveRoomId),
                System.identityHashCode(this));
        endScrub(false);
        if (liveDanmakuClient != null) {
            liveDanmakuClient.stop();
            liveDanmakuStoppedInStop = (liveRoomId > 0);
        }
        if (castReceiver != null) castReceiver.detachListener(castListener);
        if (controller != null) {
            if (bvid != null && !bvid.isEmpty() && liveRoomId <= 0) {
                long posMs = controller.getCurrentPosition();
                if (prefs != null) prefs.saveVideoProgress(bvid, posMs);
                if (currentAid > 0 && currentCid > 0 && posMs > 3000L && repo != null) {
                    repo.reportHeartbeat(currentAid, currentCid, posMs / 1000L);
                }
            }
            controller.pause();
        }
    }

    @Override
    protected void onDestroy() {
        org.bili.rust.ui.ImageLoader.setPlaybackActive(false);
        org.bili.rust.player.PlaybackDiagnostics.logLifecycle(
                "tv", "destroy",
                org.bili.rust.player.PlaybackDiagnostics.sanitizeVideoTag(bvid, liveRoomId),
                System.identityHashCode(this));
        if (castReceiver != null) castReceiver.detachListener(castListener);
        cancelTvReplyPager();
        if (tvCommentsDialog != null) {
            try {
                if (tvCommentsDialog.isShowing()) tvCommentsDialog.dismiss();
            } catch (Throwable ignored) {}
            tvCommentsDialog = null;
        }
        if (liveDanmakuClient != null) {
            liveDanmakuClient.stop();
            liveDanmakuClient = null;
        }
        sleepRunnable = null;
        handler.removeCallbacksAndMessages(null);
        if (controller != null) controller.release();
        super.onDestroy();
    }

    @Override
    public void finish() {
        super.finish();
        org.bili.rust.ui.MotionHelper.finishTv(this);
    }

    private void loadDmMask(long cid) {
        if (danmakuView == null || bvid == null || bvid.isEmpty() || cid <= 0) return;
        final int gen = loadGen;
        repo.getDmMask(bvid, cid, new BiliRepository.Callback<BiliModels.DmMaskInfo>() {
            @Override public void onSuccess(BiliModels.DmMaskInfo info) {
                if (isFinishing() || isDestroyed() || gen != loadGen || cid != currentCid) return;
                danmakuView.setMaskSource(repo, info, prefs.isDmMaskEnabled());
            }
            @Override public void onError(String message) {}
        });
        loadSubtitlesForCid(cid, gen);
    }

    private org.bili.rust.player.SubtitleOverlayView.Style buildSubtitleStyle() {
        org.bili.rust.player.SubtitleOverlayView.Style s = new org.bili.rust.player.SubtitleOverlayView.Style();
        s.fontSizeSp = prefs.getSubtitleFontSizeSp();
        s.textColor = prefs.getSubtitleTextColor();
        s.strokeColor = prefs.getSubtitleStrokeColor();
        s.strokeWidthDp = prefs.getSubtitleStrokeWidthDp();
        s.bgColor = prefs.getSubtitleBgColor();
        s.removeBg = prefs.isSubtitleRemoveBg();
        s.bottomOffsetPercent = prefs.getSubtitleBottomOffsetPercent();
        s.bold = prefs.isSubtitleBold();
        return s;
    }

    private void loadSubtitlesForCid(long cid, int gen) {
        if (liveRoomId > 0 || bvid == null || bvid.isEmpty() || cid <= 0) return;
        activeSubtitleLan = "";
        activeSubtitleCues.clear();
        subtitleListResp = null;
        if (btnTvSubtitle != null) btnTvSubtitle.setText("字幕：关");
        if (controller != null) controller.setSubtitleCues(null, false);
        repo.getSubtitleList(bvid, cid, new BiliRepository.Callback<BiliModels.SubtitleListResponse>() {
            @Override public void onSuccess(BiliModels.SubtitleListResponse resp) {
                if (isFinishing() || isDestroyed() || gen != loadGen || cid != currentCid) return;
                subtitleListResp = resp;
                BiliModels.SubtitleTrack auto = org.bili.rust.ui.SubtitleSheetHelper.pickAutoTrack(resp, prefs);
                if (auto != null) {
                    selectTvSubtitleTrack(auto, true);
                }
            }
            @Override public void onError(String message) {}
        });
    }

    private void selectTvSubtitleTrack(BiliModels.SubtitleTrack track, boolean silent) {
        if (track == null) return;
        repo.fetchSubtitleCues(track.subtitleUrl, track.isConvertedZhCn,
                new BiliRepository.Callback<List<BiliModels.SubtitleCue>>() {
                    @Override public void onSuccess(List<BiliModels.SubtitleCue> cues) {
                        if (isFinishing() || isDestroyed()) return;
                        activeSubtitleLan = track.lan != null ? track.lan : "";
                        activeSubtitleCues.clear();
                        if (cues != null) activeSubtitleCues.addAll(cues);
                        String label = org.bili.rust.ui.SubtitleSheetHelper.formatTrackLabel(track);
                        if (btnTvSubtitle != null) btnTvSubtitle.setText("字幕：" + label);
                        if (controller != null) {
                            controller.setSubtitleStyle(buildSubtitleStyle());
                            controller.setSubtitleCues(activeSubtitleCues, !activeSubtitleCues.isEmpty());
                        }
                        if (!silent) {
                            org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this,
                                    "已加载字幕：" + label + "（" + activeSubtitleCues.size() + " 条）",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                    @Override public void onError(String message) {
                        if (!isFinishing() && !isDestroyed() && !silent) {
                            org.bili.rust.ui.M3Feedback.snackbar(TvPlayerActivity.this,
                                    "字幕加载失败：" + message, Toast.LENGTH_SHORT).show();
                        }
                    }
                });
    }

    private void openTvSubtitlePicker() {
        org.bili.rust.ui.SubtitleSheetHelper.showTrackDialog(
                this,
                subtitleListResp,
                activeSubtitleLan,
                activeSubtitleCues,
                videoBaseTitle,
                prefs,
                repo,
                true,
                new org.bili.rust.ui.SubtitleSheetHelper.OnTrackSelected() {
                    @Override public void onSelectOff() {
                        activeSubtitleLan = "";
                        activeSubtitleCues.clear();
                        if (btnTvSubtitle != null) btnTvSubtitle.setText("字幕：关");
                        if (controller != null) controller.setSubtitleCues(null, false);
                    }
                    @Override public void onSelectTrack(BiliModels.SubtitleTrack track) {
                        selectTvSubtitleTrack(track, false);
                    }
                    @Override public void onImportCues(List<BiliModels.SubtitleCue> cues, String label) {
                        activeSubtitleLan = "local-import";
                        activeSubtitleCues.clear();
                        if (cues != null) activeSubtitleCues.addAll(cues);
                        if (btnTvSubtitle != null) btnTvSubtitle.setText("字幕：" + label);
                        if (controller != null) {
                            controller.setSubtitleStyle(buildSubtitleStyle());
                            controller.setSubtitleCues(activeSubtitleCues, true);
                        }
                    }
                });
    }
}

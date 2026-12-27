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
    private DanmakuHeatmapView heatmapView;
    private ProgressBar miniProgressBar;
    private View osdTop;
    private View osdBottomChin;
    private TextView tvTitle;
    private TextView btnTvQuality, btnTvDanmaku, btnTvSpeed, btnTvJump;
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
    private int currentAudioId = 0;
    private boolean isLiked = false;
    private boolean isFaved = false;
    private boolean isFollowing = false;
    private boolean liveDmPolling = false;
    private final java.util.Set<String> seenLiveDmKeys = new java.util.HashSet<>();
    private Runnable sleepRunnable;
    private BiliModels.PlayStreamInfo lastStream;
    private List<BiliModels.VideoPage> videoPages;
    private TextView btnTvPages, btnTvLike, btnTvFav, btnTvFollow, btnTvRelated, btnTvComments, btnTvSleep;
    private long lastCastStatusSyncMs = 0L;
    private boolean lastCastPlayingState = false;
    private boolean pollingCast = true;

    private final Runnable liveDmPollRunnable = new Runnable() {
        @Override
        public void run() {
            if (!liveDmPolling || liveRoomId <= 0 || isFinishing() || isDestroyed()) return;
            repo.getLiveDanmakuHistory(liveRoomId, new BiliRepository.Callback<List<BiliModels.LiveDanmakuMsg>>() {
                @Override
                public void onSuccess(List<BiliModels.LiveDanmakuMsg> list) {
                    if (isFinishing() || isDestroyed() || !liveDmPolling) return;
                    if (list != null && danmakuView != null && danmakuView.isDanmakuEnabled()) {
                        for (BiliModels.LiveDanmakuMsg m : list) {
                            if (m == null || m.text == null || m.text.isEmpty()) continue;
                            String key = m.uid + "|" + m.timeline + "|" + m.text;
                            if (seenLiveDmKeys.add(key)) {
                                if (seenLiveDmKeys.size() > 600) seenLiveDmKeys.clear();
                                String display = (m.uname != null && !m.uname.isEmpty())
                                        ? (m.uname + ": " + m.text) : m.text;
                                danmakuView.addLocalDanmaku(display, 1, 0xFFFFFF);
                            }
                        }
                    }
                }
                @Override public void onError(String message) {}
            });
            handler.postDelayed(this, 3000L);
        }
    };

    private final Runnable hideOsdRunnable = () -> {
        if (osdTop != null) osdTop.animate().alpha(0f).setDuration(300)
                .withEndAction(() -> osdTop.setVisibility(View.GONE)).start();
        if (osdBottomChin != null) osdBottomChin.animate().alpha(0f).setDuration(300)
                .withEndAction(() -> osdBottomChin.setVisibility(View.GONE)).start();
    };

    private final Runnable castPollLoop = new Runnable() {
        @Override
        public void run() {
            if (!pollingCast || isFinishing() || isDestroyed()) return;
            repo.tvReceiverPollCommand(new BiliRepository.Callback<BiliModels.CastCommand>() {
                @Override
                public void onSuccess(BiliModels.CastCommand cmd) {
                    if (isFinishing() || isDestroyed()) return;
                    if (cmd != null && cmd.cmd != null) handleRemoteCommand(cmd);
                }
                @Override public void onError(String message) {}
            });
            handler.postDelayed(this, 350);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_tv_player);
        androidx.core.view.WindowInsetsControllerCompat sysCtrl =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (sysCtrl != null) {
            sysCtrl.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            sysCtrl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        }

        repo = BiliRepository.get(this);
        prefs = UiPrefs.get(this);
        org.bili.rust.player.HdrDolbyEngine.activateWindowColorMode(this, prefs.isHdrActivationEnabled());
        PlayerView playerView = findViewById(R.id.tv_player_view);
        danmakuView = findViewById(R.id.tv_danmaku_view);
        heatmapView = findViewById(R.id.tv_heatmap_view);
        miniProgressBar = findViewById(R.id.tv_mini_progress_bar);
        osdTop = findViewById(R.id.tv_osd_top);
        osdBottomChin = findViewById(R.id.tv_osd_bottom_chin);
        tvTitle = findViewById(R.id.tv_player_title);
        btnTvQuality = findViewById(R.id.btn_tv_quality);
        btnTvDanmaku = findViewById(R.id.btn_tv_danmaku);
        btnTvSpeed = findViewById(R.id.btn_tv_speed);
        btnTvJump = findViewById(R.id.btn_tv_jump);

        btnTvQuality.setOnClickListener(v -> openQualitySheet());
        btnTvDanmaku.setOnClickListener(v -> {
            toggleDanmaku();
            showOsdBriefly();
        });
        currentSpeed = prefs.getSavedSpeed();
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
        btnTvJump.setOnClickListener(v -> DeepLinkHelper.showQuickJumpDialog(
                this,
                controller != null ? controller.getDuration() : 0L,
                targetMs -> {
                    if (controller != null) {
                        controller.seekTo(targetMs);
                        Toast.makeText(this, "已空降到 " + FormatUtils.formatDuration(targetMs / 1000L), Toast.LENGTH_SHORT).show();
                    }
                },
                target -> {
                    Intent ni = new Intent(this, TvPlayerActivity.class);
                    if (target.liveRoomId > 0) {
                        ni.putExtra("live_room_id", target.liveRoomId);
                    } else {
                        ni.putExtra("bvid", target.bvid);
                        if (target.startMs > 0) ni.putExtra("pos_ms", target.startMs);
                    }
                    startActivity(ni);
                    finish();
                }));

        // Dynamically add full parity controls inside OSD bottom chin (D-Pad focusable)
        if (osdBottomChin instanceof android.view.ViewGroup && btnTvJump != null && btnTvJump.getParent() instanceof android.widget.LinearLayout) {
            android.widget.LinearLayout chinRow = (android.widget.LinearLayout) btnTvJump.getParent();
            btnTvPages = addChinPill(chinRow, "选集", v -> showEpisodeSelector());
            btnTvPages.setVisibility(View.GONE);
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
        DisplaySafeAreaHelper.applySafePadding(osdTop, true, true, true, false);
        heatmapView.setVisibility(View.GONE);
        playerView.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) visibility -> {
            boolean shown = visibility == View.VISIBLE;
            if (prefs.isHeatmapEnabled() && liveRoomId <= 0) {
                heatmapView.setVisibility(shown ? View.VISIBLE : View.GONE);
            }
            if (miniProgressBar != null) {
                miniProgressBar.setVisibility((!shown && liveRoomId <= 0) ? View.VISIBLE : View.GONE);
            }
        });

        danmakuView.setSafeZoneRatio(prefs.getDanmakuSafeZone());
        danmakuView.setDanmakuAlpha(prefs.getDanmakuAlpha());
        danmakuView.setTextScale(prefs.getDanmakuScale());
        danmakuView.setSpeedFactor(prefs.getDanmakuSpeed());

        controller = new BiliPlayerController(this, playerView, danmakuView);
        controller.setSponsorBlockEnabled(repo.isSponsorBlockEnabled());
        controller.setSpeed(currentSpeed);
        controller.setListener(new BiliPlayerController.Listener() {
            @Override
            public void onSponsorSkipped(BiliModels.SponsorSegment segment) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TvPlayerActivity.this, "已自动跳过推广片段", Toast.LENGTH_SHORT).show();
            }
            @Override
            public void onPlaybackError(String message) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TvPlayerActivity.this, message, Toast.LENGTH_LONG).show();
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
                    st.qn = currentQn;
                    repo.tvReceiverUpdateStatus(st);
                }
                if (miniProgressBar != null && durationMs > 0) {
                    miniProgressBar.setProgress((int) Math.max(0, Math.min(1000, (posMs * 1000L) / durationMs)));
                }
            }
            @Override
            public void onDanmakuSegmentNeeded(int segmentIndex) {
                if (liveRoomId <= 0 && currentAid > 0 && currentCid > 0) {
                    repo.getDanmaku(currentAid, currentCid, segmentIndex, new BiliRepository.Callback<List<BiliModels.DanmakuItem>>() {
                        @Override public void onSuccess(List<BiliModels.DanmakuItem> data) {
                            if (isFinishing() || isDestroyed()) return;
                            danmakuView.appendDanmakuList(data);
                        }
                        @Override public void onError(String message) {}
                    });
                }
            }
        });

        handleIntent(getIntent());
        showOsdBriefly();
        handler.postDelayed(castPollLoop, 400);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
        showOsdBriefly();
    }

    private void showOsdBriefly() {
        handler.removeCallbacks(hideOsdRunnable);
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

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String rawBvid = intent.getStringExtra("bvid");
        bvid = rawBvid != null ? rawBvid : "";
        liveRoomId = intent.getLongExtra("live_room_id", 0);
        currentCid = intent.getLongExtra("cid", 0);
        long initPos = Math.max(0L, intent.getLongExtra("pos_ms", 0));
        if (bvid.isEmpty() && liveRoomId <= 0) {
            DeepLinkHelper.ParsedTarget deep = DeepLinkHelper.parseIntent(intent);
            if (deep != null && deep.isValid()) {
                bvid = deep.bvid != null ? deep.bvid : "";
                liveRoomId = deep.liveRoomId;
                if (deep.startMs > 0) initPos = deep.startMs;
            }
        }
        currentQn = intent.getIntExtra("qn", prefs.getDefaultWifiQn());
        boolean dm = intent.getBooleanExtra("danmaku", repo.isDanmakuEnabled());
        String title = intent.getStringExtra("title");

        tvTitle.setText(title != null && !title.isEmpty() ? title : (liveRoomId > 0 ? "直播间 " + liveRoomId : bvid));
        danmakuView.setDanmakuEnabled(dm);
        if (btnTvDanmaku != null) btnTvDanmaku.setText(dm ? "弹幕：开" : "弹幕：关");
        heatmapView.setVisibility(View.GONE);
        liveDmPolling = false;
        handler.removeCallbacks(liveDmPollRunnable);
        seenLiveDmKeys.clear();
        isLiked = false;
        isFaved = false;
        isFollowing = false;
        currentOwnerMid = 0;
        currentOwnerName = "";
        updateChinMode(liveRoomId > 0);
        updateFollowBtnUi();
        if (btnTvLike != null) btnTvLike.setText("赞/三连");
        if (btnTvFav != null) btnTvFav.setText("收藏");

        if (liveRoomId > 0) loadLive(liveRoomId);
        else if (!bvid.isEmpty()) loadVideo(initPos);
    }

    private void loadLive(long roomId) {
        if (btnTvPages != null) btnTvPages.setVisibility(View.GONE);
        if (btnTvQuality != null) btnTvQuality.setText(liveQnLabel(liveQn));
        repo.getLiveRoomInfo(roomId, new BiliRepository.Callback<BiliModels.LiveRoomInfo>() {
            @Override
            public void onSuccess(BiliModels.LiveRoomInfo info) {
                if (isFinishing() || isDestroyed() || info == null) return;
                currentOwnerMid = info.uid;
                currentOwnerName = info.uname != null ? info.uname : "";
                String area = (info.areaName != null && !info.areaName.isEmpty()) ? ("[" + info.areaName + "] ") : "";
                String online = info.online > 0 ? (" · " + FormatUtils.formatCount(info.online) + "人气") : "";
                String t = (info.title != null && !info.title.isEmpty()) ? info.title : ("直播间 " + roomId);
                String anchor = !currentOwnerName.isEmpty() ? (" · " + currentOwnerName) : "";
                tvTitle.setText(area + t + anchor + online);
                syncOwnerFollowState(currentOwnerMid);
            }
            @Override public void onError(String message) {}
        });
        repo.getLivePlayUrl(roomId, liveQn, new BiliRepository.Callback<BiliModels.LiveStreamInfo>() {
            @Override public void onSuccess(BiliModels.LiveStreamInfo stream) {
                if (isFinishing() || isDestroyed()) return;
                controller.playLiveStream(stream);
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TvPlayerActivity.this, "直播拉流失败: " + message, Toast.LENGTH_LONG).show();
            }
        });
        liveDmPolling = true;
        handler.postDelayed(liveDmPollRunnable, 1200L);
    }

    private void loadVideo(long seekMs) {
        final long effectiveSeekMs = seekMs > 0 ? seekMs : prefs.getVideoProgress(bvid);
        repo.getVideoDetail(bvid, new BiliRepository.Callback<BiliModels.VideoDetail>() {
            @Override
            public void onSuccess(BiliModels.VideoDetail detail) {
                if (isFinishing() || isDestroyed()) return;
                currentAid = detail.aid;
                currentOwnerMid = detail.ownerMid;
                currentOwnerName = detail.ownerName != null ? detail.ownerName : "";
                syncOwnerFollowState(currentOwnerMid);
                long targetCid = currentCid > 0 ? currentCid : detail.cid;
                currentCid = targetCid;
                videoPages = detail.pages;
                if (btnTvPages != null) {
                    boolean multiP = videoPages != null && videoPages.size() > 1;
                    btnTvPages.setVisibility(multiP ? View.VISIBLE : View.GONE);
                    if (multiP) btnTvPages.setText("选集 (" + videoPages.size() + "P)");
                }
                tvTitle.setText(detail.title);
                controller.resetDanmakuSegments();
                controller.setSpeed(currentSpeed);
                fetchPlayUrl(targetCid, effectiveSeekMs);
                repo.getDanmaku(detail.aid, targetCid, 1, new BiliRepository.Callback<List<BiliModels.DanmakuItem>>() {
                    @Override
                    public void onSuccess(List<BiliModels.DanmakuItem> data) {
                        if (isFinishing() || isDestroyed()) return;
                        danmakuView.setDanmakuList(data);
                        heatmapView.setDanmakuData(data, detail.duration * 1000L);
                    }
                    @Override public void onError(String message) {}
                });
                if (repo.isSponsorBlockEnabled()) {
                    repo.getSponsorSegments(bvid, new BiliRepository.Callback<List<BiliModels.SponsorSegment>>() {
                        @Override
                        public void onSuccess(List<BiliModels.SponsorSegment> segs) {
                            if (isFinishing() || isDestroyed()) return;
                            controller.setSponsorSegments(segs);
                        }
                        @Override public void onError(String message) {}
                    });
                }
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TvPlayerActivity.this, "详情失败: " + message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showEpisodeSelector() {
        if (videoPages == null || videoPages.size() <= 1) return;
        showOsdBriefly();
        String[] labels = new String[videoPages.size()];
        int checked = 0;
        for (int i = 0; i < videoPages.size(); i++) {
            BiliModels.VideoPage p = videoPages.get(i);
            labels[i] = "P" + p.page + "  " + (p.part != null && !p.part.isEmpty() ? p.part : ("分P " + p.page));
            if (p.cid == currentCid) checked = i;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("选择分P")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    BiliModels.VideoPage chosen = videoPages.get(which);
                    currentCid = chosen.cid;
                    controller.resetDanmakuSegments();
                    fetchPlayUrl(chosen.cid, 0L);
                    if (currentAid > 0) {
                        repo.getDanmaku(currentAid, chosen.cid, 1, new BiliRepository.Callback<List<BiliModels.DanmakuItem>>() {
                            @Override public void onSuccess(List<BiliModels.DanmakuItem> data) {
                                if (isFinishing() || isDestroyed()) return;
                                danmakuView.setDanmakuList(data);
                            }
                            @Override public void onError(String message) {}
                        });
                    }
                    Toast.makeText(this, "已切换到 " + labels[which], Toast.LENGTH_SHORT).show();
                    dialog.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void fetchPlayUrl(long cid, long seekMs) {
        repo.getPlayUrl(bvid, cid, currentQn, new BiliRepository.Callback<BiliModels.PlayStreamInfo>() {
            @Override
            public void onSuccess(BiliModels.PlayStreamInfo stream) {
                if (isFinishing() || isDestroyed()) return;
                lastStream = stream;
                if (stream.quality > 0) {
                    currentQn = stream.quality;
                    btnTvQuality.setText(QualitySheetDialog.defaultQnDesc(stream.quality));
                }
                controller.playStreamWithAudio(stream, seekMs, currentAudioId);
                controller.setSpeed(currentSpeed);
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TvPlayerActivity.this, "拉流失败: " + message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void openQualitySheet() {
        showOsdBriefly();
        if (liveRoomId > 0) {
            final int[] qns = {10000, 400, 250, 150};
            final String[] labels = {"原画 (最高码率)", "蓝光 (高码率)", "超清", "高清"};
            int checked = 0;
            for (int i = 0; i < qns.length; i++) if (qns[i] == liveQn) { checked = i; break; }
            new android.app.AlertDialog.Builder(this)
                    .setTitle("切换直播画质")
                    .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                        liveQn = qns[which];
                        if (btnTvQuality != null) btnTvQuality.setText(liveQnLabel(liveQn));
                        repo.getLivePlayUrl(liveRoomId, liveQn, new BiliRepository.Callback<BiliModels.LiveStreamInfo>() {
                            @Override public void onSuccess(BiliModels.LiveStreamInfo stream) {
                                if (isFinishing() || isDestroyed()) return;
                                controller.playLiveStream(stream);
                                Toast.makeText(TvPlayerActivity.this, "已切换直播画质：" + liveQnLabel(liveQn), Toast.LENGTH_SHORT).show();
                            }
                            @Override public void onError(String message) {
                                if (isFinishing() || isDestroyed()) return;
                                Toast.makeText(TvPlayerActivity.this, "切换失败：" + message, Toast.LENGTH_SHORT).show();
                            }
                        });
                        dialog.dismiss();
                    })
                    .setNegativeButton("取消", null)
                    .show();
            return;
        }
        String hwBadge = org.bili.rust.player.HdrDolbyEngine.probe(this).buildBadgeSummary();
        QualitySheetDialog.show(this, lastStream, currentQn, currentAudioId, hwBadge, new QualitySheetDialog.OnSelectListener() {
            @Override
            public void onQualitySelected(int qn, String desc) {
                currentQn = qn;
                btnTvQuality.setText(desc);
                if (lastStream != null && lastStream.dashVideos != null) {
                    boolean found = false;
                    for (BiliModels.DashTrack t : lastStream.dashVideos) {
                        if (t.id == qn) { found = true; break; }
                    }
                    if (found) {
                        lastStream.quality = qn;
                        controller.playStreamWithAudio(lastStream, controller.getCurrentPosition(), currentAudioId);
                        Toast.makeText(TvPlayerActivity.this, "已切换画质: " + desc, Toast.LENGTH_SHORT).show();
                        return;
                    }
                }
                if (currentCid > 0) fetchPlayUrl(currentCid, controller.getCurrentPosition());
                Toast.makeText(TvPlayerActivity.this, "切换画质: " + desc, Toast.LENGTH_SHORT).show();
            }
            @Override
            public void onAudioSelected(int audioId, String desc) {
                currentAudioId = audioId;
                if (lastStream != null) {
                    controller.playStreamWithAudio(lastStream, controller.getCurrentPosition(), currentAudioId);
                    Toast.makeText(TvPlayerActivity.this, "切换音轨: " + desc, Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void toggleDanmaku() {
        boolean next = !danmakuView.isDanmakuEnabled();
        danmakuView.setDanmakuEnabled(next);
        repo.setDanmakuEnabled(next);
        if (btnTvDanmaku != null) btnTvDanmaku.setText(next ? "弹幕：开" : "弹幕：关");
        Toast.makeText(this, next ? "弹幕已开启" : "弹幕已关闭", Toast.LENGTH_SHORT).show();
    }

    private TextView addChinPill(android.widget.LinearLayout row, String label, View.OnClickListener listener) {
        float d = getResources().getDisplayMetrics().density;
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(0xFFFFFFFF);
        tv.setTextSize(13f);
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
        repo.getUserCard(mid, new BiliRepository.Callback<BiliModels.UserCardInfo>() {
            @Override public void onSuccess(BiliModels.UserCardInfo card) {
                if (isFinishing() || isDestroyed() || card == null) return;
                isFollowing = card.following;
                updateFollowBtnUi();
            }
            @Override public void onError(String message) {}
        });
    }

    private void updateFollowBtnUi() {
        if (btnTvFollow == null) return;
        btnTvFollow.setText(isFollowing ? "已关注" : "+ 关注");
        btnTvFollow.setTextColor(isFollowing ? 0xFFFB7299 : 0xFFFFFFFF);
    }

    private void toggleTvFollow() {
        if (currentOwnerMid <= 0) {
            Toast.makeText(this, "正在加载 UP 主信息", Toast.LENGTH_SHORT).show();
            return;
        }
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            Toast.makeText(this, "请先在主页扫码登录后关注", Toast.LENGTH_SHORT).show();
            return;
        }
        final boolean targetFollow = !isFollowing;
        repo.modifyRelation(currentOwnerMid, targetFollow ? 1 : 2, new BiliRepository.Callback<Boolean>() {
            @Override public void onSuccess(Boolean ok) {
                if (isFinishing() || isDestroyed()) return;
                isFollowing = targetFollow;
                updateFollowBtnUi();
                Toast.makeText(TvPlayerActivity.this,
                        targetFollow ? ("已关注 " + currentOwnerName) : ("已取消关注 " + currentOwnerName),
                        Toast.LENGTH_SHORT).show();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TvPlayerActivity.this, "关注操作失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void triggerTvLike() {
        if (bvid == null || bvid.isEmpty()) return;
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            Toast.makeText(this, "请先在主页扫码登录后点赞", Toast.LENGTH_SHORT).show();
            return;
        }
        final boolean next = !isLiked;
        repo.likeVideo(bvid, next, new BiliRepository.Callback<Boolean>() {
            @Override public void onSuccess(Boolean ok) {
                if (isFinishing() || isDestroyed()) return;
                isLiked = next;
                if (btnTvLike != null) {
                    btnTvLike.setText(isLiked ? "已赞" : "赞/三连");
                    btnTvLike.setTextColor(isLiked ? 0xFFFB7299 : 0xFFFFFFFF);
                }
                Toast.makeText(TvPlayerActivity.this, isLiked ? "已点赞（长按可一键三连）" : "已取消点赞", Toast.LENGTH_SHORT).show();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TvPlayerActivity.this, "点赞失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void triggerTvTriple(View anchor) {
        if (bvid == null || bvid.isEmpty()) return;
        if (anchor != null) anchor.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            Toast.makeText(this, "请先在主页扫码登录后一键三连", Toast.LENGTH_SHORT).show();
            return;
        }
        repo.tripleVideo(bvid, new BiliRepository.Callback<Boolean>() {
            @Override public void onSuccess(Boolean ok) {
                if (isFinishing() || isDestroyed()) return;
                isLiked = true;
                isFaved = true;
                if (btnTvLike != null) {
                    btnTvLike.setText("已三连");
                    btnTvLike.setTextColor(0xFFFB7299);
                }
                if (btnTvFav != null) {
                    btnTvFav.setText("已收藏");
                    btnTvFav.setTextColor(0xFFFB7299);
                }
                Toast.makeText(TvPlayerActivity.this, "一键三连成功！感谢支持", Toast.LENGTH_SHORT).show();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TvPlayerActivity.this, "三连失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void triggerTvFavorite() {
        if (currentAid <= 0) return;
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            Toast.makeText(this, "请先在主页扫码登录后收藏", Toast.LENGTH_SHORT).show();
            return;
        }
        repo.getFavFolders(s.mid, new BiliRepository.Callback<List<BiliModels.FavFolder>>() {
            @Override public void onSuccess(List<BiliModels.FavFolder> folders) {
                if (isFinishing() || isDestroyed()) return;
                if (folders == null || folders.isEmpty()) {
                    Toast.makeText(TvPlayerActivity.this, "未找到收藏夹", Toast.LENGTH_SHORT).show();
                    return;
                }
                String[] names = new String[folders.size()];
                for (int i = 0; i < folders.size(); i++) {
                    names[i] = folders.get(i).title + " (" + folders.get(i).mediaCount + ")";
                }
                new android.app.AlertDialog.Builder(TvPlayerActivity.this)
                        .setTitle("添加到收藏夹")
                        .setItems(names, (d, which) -> {
                            long fid = folders.get(which).id;
                            repo.favoriteVideo(currentAid, String.valueOf(fid), "", new BiliRepository.Callback<Boolean>() {
                                @Override public void onSuccess(Boolean ok) {
                                    if (isFinishing() || isDestroyed()) return;
                                    isFaved = true;
                                    if (btnTvFav != null) {
                                        btnTvFav.setText("已收藏");
                                        btnTvFav.setTextColor(0xFFFB7299);
                                    }
                                    Toast.makeText(TvPlayerActivity.this, "已收藏到「" + folders.get(which).title + "」", Toast.LENGTH_SHORT).show();
                                }
                                @Override public void onError(String message) {
                                    if (isFinishing() || isDestroyed()) return;
                                    Toast.makeText(TvPlayerActivity.this, "收藏失败: " + message, Toast.LENGTH_SHORT).show();
                                }
                            });
                        })
                        .setNegativeButton("取消", null)
                        .show();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TvPlayerActivity.this, "获取收藏夹失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showTvRelatedDialog() {
        if (bvid == null || bvid.isEmpty()) return;
        repo.getRelatedVideos(bvid, new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
            @Override public void onSuccess(List<BiliModels.VideoCard> list) {
                if (isFinishing() || isDestroyed()) return;
                if (list == null || list.isEmpty()) {
                    Toast.makeText(TvPlayerActivity.this, "暂无相关推荐", Toast.LENGTH_SHORT).show();
                    return;
                }
                int limit = Math.min(list.size(), 15);
                String[] items = new String[limit];
                for (int i = 0; i < limit; i++) {
                    BiliModels.VideoCard c = list.get(i);
                    items[i] = c.title + "\n" + c.ownerName + " · " + FormatUtils.formatCount(c.view) + "播放";
                }
                new android.app.AlertDialog.Builder(TvPlayerActivity.this)
                        .setTitle("相关推荐（遥控器选播）")
                        .setItems(items, (d, which) -> {
                            BiliModels.VideoCard chosen = list.get(which);
                            Intent ni = new Intent(TvPlayerActivity.this, TvPlayerActivity.class);
                            ni.putExtra("bvid", chosen.bvid);
                            ni.putExtra("cid", chosen.cid);
                            ni.putExtra("title", chosen.title);
                            startActivity(ni);
                            finish();
                        })
                        .setNegativeButton("关闭", null)
                        .show();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TvPlayerActivity.this, "获取相关推荐失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showTvCommentsDialog(final int mode) {
        if (currentAid <= 0) return;
        repo.getReplies(currentAid, "", mode, new BiliRepository.Callback<BiliModels.ReplyPage>() {
            @Override public void onSuccess(BiliModels.ReplyPage page) {
                if (isFinishing() || isDestroyed()) return;
                List<BiliModels.ReplyItem> items = page != null ? page.items : null;
                if (items == null || items.isEmpty()) {
                    Toast.makeText(TvPlayerActivity.this, "暂无评论", Toast.LENGTH_SHORT).show();
                    return;
                }
                int limit = Math.min(items.size(), 20);
                String[] lines = new String[limit];
                for (int i = 0; i < limit; i++) {
                    BiliModels.ReplyItem r = items.get(i);
                    lines[i] = r.uname + " (赞 " + FormatUtils.formatCount(r.like) + ")：\n" + r.message;
                }
                String title = (mode == 2 ? "最新评论" : "热门评论") + " (" + items.size() + ")";
                new android.app.AlertDialog.Builder(TvPlayerActivity.this)
                        .setTitle(title)
                        .setItems(lines, null)
                        .setNeutralButton(mode == 2 ? "切到最热" : "切到最新", (d, w) -> showTvCommentsDialog(mode == 2 ? 3 : 2))
                        .setNegativeButton("关闭", null)
                        .show();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TvPlayerActivity.this, "评论加载失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showTvSleepTimerDialog() {
        final String[] labels = {"关闭定时", "15 分钟后退出播放", "30 分钟后退出播放", "60 分钟后退出播放"};
        final long[] mins = {0L, 15L, 30L, 60L};
        new android.app.AlertDialog.Builder(this)
                .setTitle("定时关闭")
                .setItems(labels, (d, which) -> {
                    if (sleepRunnable != null) {
                        handler.removeCallbacks(sleepRunnable);
                        sleepRunnable = null;
                    }
                    if (mins[which] <= 0) {
                        if (btnTvSleep != null) btnTvSleep.setText("定时");
                        Toast.makeText(this, "已取消定时关闭", Toast.LENGTH_SHORT).show();
                    } else {
                        if (btnTvSleep != null) btnTvSleep.setText("定时:" + mins[which] + "分");
                        sleepRunnable = () -> {
                            if (!isFinishing() && !isDestroyed()) {
                                Toast.makeText(TvPlayerActivity.this, "定时时间到，已自动退出播放", Toast.LENGTH_LONG).show();
                                finish();
                            }
                        };
                        handler.postDelayed(sleepRunnable, mins[which] * 60_000L);
                        Toast.makeText(this, "已设置 " + mins[which] + " 分钟后退出播放", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void handleRemoteCommand(BiliModels.CastCommand cmd) {
        showOsdBriefly();
        switch (cmd.cmd) {
            case "play":
                if (cmd.bvid != null && !cmd.bvid.isEmpty()) {
                    liveRoomId = 0;
                    bvid = cmd.bvid;
                    currentCid = cmd.cid;
                    currentQn = cmd.qn > 0 ? cmd.qn : 80;
                    danmakuView.setDanmakuEnabled(cmd.danmaku);
                    repo.setDanmakuEnabled(cmd.danmaku);
                    if (btnTvDanmaku != null) btnTvDanmaku.setText(cmd.danmaku ? "弹幕：开" : "弹幕：关");
                    loadVideo(cmd.posMs);
                }
                break;
            case "pause": controller.pause(); break;
            case "resume": controller.play(); break;
            case "seek": if (liveRoomId <= 0) controller.seekTo(cmd.posMs); break;
            case "seek_delta": if (liveRoomId <= 0) controller.seekBy(cmd.posMs); break;
            case "toggle_danmaku": toggleDanmaku(); break;
            case "stop": finish(); break;
        }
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
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        boolean osdVisible = osdBottomChin != null && osdBottomChin.getVisibility() == View.VISIBLE;
        boolean osdFocused = isFocusInsideOsdChin();

        // Allow D-Pad navigation & click when user is interacting with OSD bottom chin controls
        if (osdVisible && osdFocused) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_BACK) {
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
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            controller.togglePlayPause();
            return true;
        }
        if ((keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_BUTTON_R1) && liveRoomId <= 0) {
            controller.seekBy(15_000);
            Toast.makeText(this, "快进 15 秒", Toast.LENGTH_SHORT).show();
            return true;
        }
        if ((keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_BUTTON_L1) && liveRoomId <= 0) {
            controller.seekBy(-15_000);
            Toast.makeText(this, "快退 15 秒", Toast.LENGTH_SHORT).show();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_BUTTON_X) {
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
    protected void onStop() {
        super.onStop();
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
        pollingCast = false;
        liveDmPolling = false;
        sleepRunnable = null;
        handler.removeCallbacksAndMessages(null);
        if (controller != null) controller.release();
        super.onDestroy();
    }
}

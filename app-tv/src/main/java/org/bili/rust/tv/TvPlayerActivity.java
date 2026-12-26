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
    private int currentQn = 80;
    private int currentAudioId = 0;
    private BiliModels.PlayStreamInfo lastStream;
    private List<BiliModels.VideoPage> videoPages;
    private TextView btnTvPages;
    private long lastCastStatusSyncMs = 0L;
    private boolean lastCastPlayingState = false;
    private boolean pollingCast = true;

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

        // Dynamically add multi-P episode button inside OSD bottom chin (visible when pages.size() > 1)
        if (osdBottomChin instanceof android.view.ViewGroup && btnTvJump != null && btnTvJump.getParent() instanceof android.widget.LinearLayout) {
            android.widget.LinearLayout chinRow = (android.widget.LinearLayout) btnTvJump.getParent();
            float d = getResources().getDisplayMetrics().density;
            btnTvPages = new TextView(this);
            btnTvPages.setText("选集");
            btnTvPages.setTextColor(0xFFFFFFFF);
            btnTvPages.setTextSize(13f);
            btnTvPages.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_tv_pill_focus);
            btnTvPages.setPadding((int) (14 * d), (int) (7 * d), (int) (14 * d), (int) (7 * d));
            btnTvPages.setFocusable(true);
            btnTvPages.setVisibility(View.GONE);
            btnTvPages.setOnClickListener(v -> showEpisodeSelector());
            android.widget.LinearLayout.LayoutParams plp = new android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.setMarginStart((int) (10 * d));
            chinRow.addView(btnTvPages, plp);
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
        danmakuView.setDanmakuEnabled(liveRoomId <= 0 && dm);
        if (btnTvDanmaku != null) btnTvDanmaku.setText((liveRoomId <= 0 && dm) ? "弹幕：开" : "弹幕：关");
        heatmapView.setVisibility(View.GONE);

        if (liveRoomId > 0) loadLive(liveRoomId);
        else if (!bvid.isEmpty()) loadVideo(initPos);
    }

    private void loadLive(long roomId) {
        if (btnTvPages != null) btnTvPages.setVisibility(View.GONE);
        repo.getLivePlayUrl(roomId, 10000, new BiliRepository.Callback<BiliModels.LiveStreamInfo>() {
            @Override public void onSuccess(BiliModels.LiveStreamInfo stream) {
                if (isFinishing() || isDestroyed()) return;
                controller.playLiveStream(stream);
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TvPlayerActivity.this, "直播拉流失败: " + message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void loadVideo(long seekMs) {
        final long effectiveSeekMs = seekMs > 0 ? seekMs : prefs.getVideoProgress(bvid);
        repo.getVideoDetail(bvid, new BiliRepository.Callback<BiliModels.VideoDetail>() {
            @Override
            public void onSuccess(BiliModels.VideoDetail detail) {
                if (isFinishing() || isDestroyed()) return;
                currentAid = detail.aid;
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
        if (liveRoomId > 0) {
            Toast.makeText(this, "直播当前使用最高可用画质", Toast.LENGTH_SHORT).show();
            return;
        }
        showOsdBriefly();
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
        if (liveRoomId > 0) return;
        boolean next = !danmakuView.isDanmakuEnabled();
        danmakuView.setDanmakuEnabled(next);
        repo.setDanmakuEnabled(next);
        if (btnTvDanmaku != null) btnTvDanmaku.setText(next ? "弹幕：开" : "弹幕：关");
        Toast.makeText(this, next ? "弹幕已开启" : "弹幕已关闭", Toast.LENGTH_SHORT).show();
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
        if ((keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_BUTTON_X) && liveRoomId <= 0) {
            toggleDanmaku();
            return true;
        }
        if ((keyCode == KeyEvent.KEYCODE_BUTTON_Y || keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_SETTINGS) && liveRoomId <= 0) {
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
        handler.removeCallbacksAndMessages(null);
        if (controller != null) controller.release();
        super.onDestroy();
    }
}

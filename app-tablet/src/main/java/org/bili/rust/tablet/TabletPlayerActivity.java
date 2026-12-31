package org.bili.rust.tablet;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.app.PictureInPictureParams;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Rational;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;
import org.bili.rust.cast.CastSenderDialog;
import org.bili.rust.player.AudioKeepAliveService;
import org.bili.rust.player.BiliPlayerController;
import org.bili.rust.player.DanmakuHeatmapView;
import org.bili.rust.player.DanmakuOverlayView;
import org.bili.rust.player.FloatingPlayerWindow;
import org.bili.rust.player.PlayerGestureOverlay;
import org.bili.rust.ui.AspectRatioFrameLayout;
import org.bili.rust.ui.DeepLinkHelper;
import org.bili.rust.ui.DisplaySafeAreaHelper;
import org.bili.rust.ui.EmoteManager;
import org.bili.rust.ui.EmotePickerDialog;
import org.bili.rust.ui.FormatUtils;
import org.bili.rust.ui.QualitySheetDialog;
import org.bili.rust.ui.ReplyAdapter;
import org.bili.rust.ui.ThemeHelper;
import org.bili.rust.ui.UiPrefs;

import java.util.List;

public final class TabletPlayerActivity extends AppCompatActivity {
    private BiliRepository repo;
    private UiPrefs prefs;
    private BiliPlayerController controller;
    private PlayerView playerView;
    private DanmakuOverlayView danmakuView;
    private org.bili.rust.player.SubtitleOverlayView subtitleView;
    private String currentCoverUrl = "";
    private BiliModels.SubtitleListResponse subtitleListResp;
    private String activeSubtitleLan = "";
    private String activeSubtitleLabel = "关";
    private java.util.List<BiliModels.SubtitleCue> activeSubtitleCues = new java.util.ArrayList<>();
    private DanmakuHeatmapView heatmapView;
    private ProgressBar miniProgressBar;
    private PlayerGestureOverlay gestureOverlay;
    private ReplyAdapter replyAdapter;
    private org.bili.rust.ui.VideoCardAdapter relatedAdapter;
    private RecyclerView rvReplies, rvRelated, rvLiveChat;
    private View repliesPane, liveChatPane;
    private org.bili.rust.ui.LiveChatAdapter liveChatAdapter;
    private android.widget.ImageView ivUpAvatar;
    private TextView tvUpName, btnFollowUp;
    private boolean isFollowingUp = false;
    private org.bili.rust.ui.LiveRoomChrome liveChrome;
    private org.bili.rust.ui.LiveDanmakuClient liveDanmakuClient;
    private boolean isPortraitLive = false;
    private boolean liveVoiceRoom = false;
    private boolean liveCoStreamFlag = false;
    private boolean liveCoStream = false;
    private java.util.List<BiliModels.LiveSeat> liveParticipants = java.util.Collections.emptyList();
    private boolean liveFullApplied = false;
    private boolean liveLandscapeChatOpen = false;
    private float liveAspect = 0f;
    private LinearLayout rootPane;
    private View leftPrimaryPane, leftPrimaryInner, tabletBelowVideo, paneDivider, rightSupportPane;
    private androidx.cardview.widget.CardView playerCard;
    private AspectRatioFrameLayout tabletPlayerContainer;
    private int safeLeft = 0, safeTop = 0, safeRight = 0, safeBottom = 0;
    private View infoPane;
    private View belowPlayerContainer;
    private TextView tvTitle, tvStats, tvDesc, btnDanmaku, btnSpeed, btnQuality, btnLike, btnBgAudio, btnMiniWindow, btnLoadMoreReplies, tabReplies, tabRelated, tabInfo, btnSortHot, btnSortNew;
    private int replySortMode = 3; // 3=最热门, 2=最新
    private boolean bgAudioEnabled = false;

    private String bvid = "";
    private long liveRoomId = 0;
    private long currentAid = 0;
    private long currentCid = 0;
    private int currentQn = 80;
    private int pendingUserRequestedQn = 0;
    private QualitySheetDialog.Handle activeQualitySheetHandle;
    private int currentLiveQn = 10000;
    private String currentLiveUname = "";
    private BiliModels.LiveStreamInfo lastLiveStream;
    private ViewTreeObserver.OnScrollChangedListener actionBarScrollListener;
    private int currentAudioId = 0;
    private float currentSpeed = 1.0f;
    private String replyNextOffset = "";
    private boolean replyIsEnd = true;
    private boolean loadingReplies = false;
    private boolean replyLoadFailed = false;
    private org.bili.rust.ui.ReplyPager replyPager;
    private int replyTotalHint = 0;
    private View commentComposer, btnReplyEmote, btnReplySend;
    private android.widget.EditText etReplyInput;
    private BiliModels.ReplyItem replyTarget;
    private boolean replySending = false;
    private android.net.Uri pendingReplyImageUri;
    private final androidx.activity.result.ActivityResultLauncher<String> pickReplyImage =
            registerForActivityResult(
                    new androidx.activity.result.contract.ActivityResultContracts.GetContent(),
                    uri -> {
                        if (uri != null) {
                            pendingReplyImageUri = uri;
                            if (btnReplySend != null) btnReplySend.setVisibility(View.VISIBLE);
                            org.bili.rust.ui.M3Feedback.snackbar(this, "已选图片，点发送发表带图评论", Toast.LENGTH_SHORT).show();
                        }
                    });

    private void postReplyWithOptionalImage(String text, long root, long parent,
                                            BiliRepository.Callback<Boolean> cb) {
        if (pendingReplyImageUri == null) {
            repo.postReply(currentAid, text, root, parent, cb);
            return;
        }
        final android.net.Uri uri = pendingReplyImageUri;
        new Thread(() -> {
            try {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                try (java.io.InputStream is = getContentResolver().openInputStream(uri)) {
                    if (is == null) throw new IllegalStateException("no stream");
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        bos.write(buf, 0, n);
                        if (bos.size() > 20 * 1024 * 1024) throw new IllegalStateException("too large");
                    }
                }
                String mime = getContentResolver().getType(uri);
                if (mime == null || mime.isEmpty()) mime = "image/jpeg";
                String name = "comment." + (mime.contains("png") ? "png" : mime.contains("gif") ? "gif" : "jpg");
                repo.uploadReplyImage(bos.toByteArray(), name, mime,
                        new BiliRepository.Callback<BiliModels.ReplyPicture>() {
                            @Override public void onSuccess(BiliModels.ReplyPicture pic) {
                                java.util.List<BiliModels.ReplyPicture> pics = new java.util.ArrayList<>();
                                pics.add(pic);
                                pendingReplyImageUri = null;
                                repo.postReplyTyped(currentAid, 1, text, root, parent, pics, cb);
                            }
                            @Override public void onError(String message) {
                                cb.onError("图片上传失败: " + message);
                            }
                        });
            } catch (Throwable t) {
                runOnUiThread(() -> cb.onError("读取图片失败"));
            }
        }).start();
    }

    private boolean isLiked = false;
    private BiliModels.PlayStreamInfo lastStream;
    private List<BiliModels.VideoPage> videoPages;
    private long currentSeasonId = 0L;
    private long currentEpId = 0L;
    private String pgcSeasonTitle = "";
    private List<BiliModels.BangumiEpisode> pgcEpisodes;
    private int currentPgcIndex = -1;
    private int loadGen = 0;
    private final android.os.Handler loadHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable deferredSecondaryRunnable;
    private int secondaryTriggeredGen = -1;
    private View episodeOverlayBar;
    private TextView btnEpOverlayPick;
    private View watchEpisodeBar;
    private TextView tvWatchEpTitle;
    private long initialSeekMs = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applySavedTheme(this);
        super.onCreate(savedInstanceState);
        org.bili.rust.ui.MotionHelper.applyActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        setContentView(R.layout.activity_tablet_player);

        rootPane = findViewById(R.id.tablet_player_root);
        leftPrimaryPane = findViewById(R.id.left_primary_pane);
        leftPrimaryInner = findViewById(R.id.left_primary_inner);
        tabletBelowVideo = findViewById(R.id.tablet_below_video);
        playerCard = findViewById(R.id.player_card);
        tabletPlayerContainer = findViewById(R.id.tablet_player_container);
        paneDivider = findViewById(R.id.pane_divider);
        rightSupportPane = findViewById(R.id.right_support_pane);
        DisplaySafeAreaHelper.listenSafeInsets(rootPane, (l, t, r, b) -> {
            safeLeft = l; safeTop = t; safeRight = r; safeBottom = b;
            if (liveChrome != null) liveChrome.setBottomInset(b);
            if (!isTabletFullscreen && !liveFullApplied) rootPane.setPadding(l, t, r, b);
        });
        // Edge-to-edge: lift the side pane above the soft keyboard so the inline comment composer stays visible
        ViewCompat.setOnApplyWindowInsetsListener(rightSupportPane, (v, insets) -> {
            int ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom;
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), ime);
            return insets;
        });
        applyResponsivePaneLayout();

        repo = BiliRepository.get(this);
        prefs = UiPrefs.get(this);
        repo.setRoamingConfig(prefs.buildRoamingConfigJson());
        org.bili.rust.player.HdrDolbyEngine.activateWindowColorMode(this, prefs.isHdrActivationEnabled());
        bvid = getIntent().getStringExtra("bvid");
        liveRoomId = getIntent().getLongExtra("live_room_id", 0);
        currentQn = org.bili.rust.ui.RoamingRuntimeHelper.resolveInitialQn(this, prefs, liveRoomId > 0, false, false);
        currentSeasonId = getIntent().getLongExtra("season_id", 0L);
        currentEpId = getIntent().getLongExtra("ep_id", 0L);
        initialSeekMs = Math.max(0L, getIntent().getLongExtra("pos_ms", 0L));
        openCommentsOnStart = getIntent().getBooleanExtra("open_comments", false);
        if ((bvid == null || bvid.isEmpty()) && liveRoomId <= 0) {
            DeepLinkHelper.ParsedTarget deep = DeepLinkHelper.parseIntent(getIntent());
            if (deep != null && deep.isValid()) {
                bvid = deep.bvid;
                liveRoomId = deep.liveRoomId;
                if (deep.startMs > 0) initialSeekMs = deep.startMs;
            }
        }
        String initTitle = getIntent().getStringExtra("title");
        String initPic = getIntent().getStringExtra("pic");
        if (initPic != null && !initPic.isEmpty()) currentCoverUrl = initPic;
        String liveUname = getIntent().getStringExtra("live_uname");

        playerView = findViewById(R.id.player_view);
        danmakuView = findViewById(R.id.danmaku_view);
        subtitleView = findViewById(R.id.subtitle_view);
        if (danmakuView != null) danmakuView.setLiveMode(liveRoomId > 0);
        heatmapView = findViewById(R.id.heatmap_view);
        miniProgressBar = findViewById(R.id.mini_progress_bar);
        if (miniProgressBar != null) {
            int pAccent = ThemeHelper.accentColor(this);
            miniProgressBar.setProgressTintList(android.content.res.ColorStateList.valueOf((pAccent & 0x00FFFFFF) | 0xAA000000));
            miniProgressBar.setVisibility(liveRoomId > 0 ? View.GONE : View.VISIBLE);
        }
        gestureOverlay = findViewById(R.id.gesture_overlay);
        EmoteManager.getInstance().load(findViewById(android.R.id.content), ok -> {
            if (ok && !isFinishing() && !isDestroyed() && replyAdapter != null) {
                replyAdapter.notifyDataSetChanged();
            }
        });
        rvReplies = findViewById(R.id.rv_replies);
        repliesPane = findViewById(R.id.replies_pane);
        rvRelated = findViewById(R.id.rv_related);
        liveChatPane = findViewById(R.id.live_chat_pane);
        rvLiveChat = findViewById(R.id.rv_live_chat);
        ivUpAvatar = findViewById(R.id.iv_up_avatar);
        tvUpName = findViewById(R.id.tv_up_name);
        btnFollowUp = findViewById(R.id.btn_follow_up);
        View authorRow = findViewById(R.id.author_row);
        if (authorRow != null) authorRow.setOnClickListener(v -> openUpSpace());
        if (btnFollowUp != null) btnFollowUp.setOnClickListener(v -> toggleFollowUp());
        infoPane = findViewById(R.id.info_pane);
        belowPlayerContainer = findViewById(R.id.tablet_below_video);
        tvTitle = findViewById(R.id.tv_video_title);
        org.bili.rust.ui.RichTextHelper.makeSelectable(tvTitle);
        org.bili.rust.ui.SmoothFeedHelper.requestHighRefreshRate(this);
        tvStats = findViewById(R.id.tv_video_stats);
        tvDesc = findViewById(R.id.tv_video_desc);
        btnDanmaku = findViewById(R.id.btn_danmaku_toggle);
        btnSpeed = findViewById(R.id.btn_speed);
        btnQuality = findViewById(R.id.btn_quality);
        btnLike = findViewById(R.id.btn_like);
        btnBgAudio = findViewById(R.id.btn_bg_audio);
        btnMiniWindow = findViewById(R.id.btn_mini_window);
        bgAudioEnabled = prefs.isBackgroundAudioEnabled();
        updateBgAudioPill();
        btnLoadMoreReplies = findViewById(R.id.btn_load_more_replies);
        tabReplies = findViewById(R.id.tab_replies);
        tabRelated = findViewById(R.id.tab_related);
        tabInfo = findViewById(R.id.tab_info);
        btnSortHot = findViewById(R.id.btn_sort_hot);
        btnSortNew = findViewById(R.id.btn_sort_new);
        if (btnSortHot != null) {
            btnSortHot.setOnClickListener(v -> {
                if (replySortMode == 3) return;
                replySortMode = 3;
                updateReplySortPills();
                if (currentAid > 0) loadReplies(currentAid, "", false);
            });
        }
        if (btnSortNew != null) {
            btnSortNew.setOnClickListener(v -> {
                if (replySortMode == 2) return;
                replySortMode = 2;
                updateReplySortPills();
                if (currentAid > 0) loadReplies(currentAid, "", false);
            });
        }
        updateReplySortPills();

        heatmapView.setVisibility(View.GONE);
        // YouTube-style native bottom-right bar: Gear (Quality/Audio) + adjacent Fullscreen button
        playerView.setFullscreenButtonClickListener(isFull -> setTabletFullscreen(!isTabletFullscreen));
        View exoSettings = playerView.findViewById(androidx.media3.ui.R.id.exo_settings);
        if (exoSettings != null) {
            exoSettings.setVisibility(View.VISIBLE);
            exoSettings.setOnClickListener(v -> btnQuality.performClick());
        }
        playerView.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) visibility -> {
            boolean shown = visibility == View.VISIBLE;
            if (controller != null) controller.applyControllerMode(liveRoomId > 0);
            View btnBack = findViewById(R.id.btn_back);
            View btnLock = findViewById(R.id.btn_lock);
            View btnPlayerDanmaku = findViewById(R.id.btn_player_send_danmaku);
            boolean locked = gestureOverlay != null && gestureOverlay.isLocked();
            if (btnBack != null) btnBack.setVisibility((shown && !locked && liveRoomId <= 0) ? View.VISIBLE : View.GONE);
            if (btnLock != null) btnLock.setVisibility(shown ? View.VISIBLE : View.GONE);
            if (btnPlayerDanmaku != null) btnPlayerDanmaku.setVisibility((shown && !locked && liveRoomId <= 0) ? View.VISIBLE : View.GONE);
            if (liveRoomId > 0 && liveChrome != null) {
                if (org.bili.rust.ui.LiveFullscreenLogic.shouldSyncTopChromeWithController(currentLiveMode())) {
                    liveChrome.setTopBarVisible(shown && !locked);
                } else {
                    liveChrome.setTopBarVisible(true);
                }
            }
            if (episodeOverlayBar != null) {
                episodeOverlayBar.setVisibility((shown && !locked && hasMultipleEpisodes()) ? View.VISIBLE : View.GONE);
            }
            if (prefs.isHeatmapEnabled() && liveRoomId <= 0) {
                heatmapView.setVisibility(shown ? View.VISIBLE : View.GONE);
            }
            if (miniProgressBar != null) {
                miniProgressBar.setVisibility((!shown && liveRoomId <= 0) ? View.VISIBLE : View.GONE);
            }
            View gear = playerView.findViewById(androidx.media3.ui.R.id.exo_settings);
            if (gear != null) {
                gear.setVisibility(View.VISIBLE);
                gear.setOnClickListener(v -> btnQuality.performClick());
            }
        });
        danmakuView.setSafeZoneRatio(prefs.getDanmakuSafeZone());
        danmakuView.setDanmakuAlpha(prefs.getDanmakuAlpha());
        danmakuView.setTextScale(prefs.getDanmakuScale());
        danmakuView.setSpeedFactor(prefs.getDanmakuSpeed());

        tvTitle.setText(initTitle != null ? initTitle : bvid);
        findViewById(R.id.btn_back).setOnClickListener(v -> {
            if (gestureOverlay != null && gestureOverlay.isLocked()) {
                org.bili.rust.ui.M3Feedback.snackbar(this, "屏幕已锁定，请先点击右上角锁图标解锁", Toast.LENGTH_SHORT).show();
                return;
            }
            if (isTabletFullscreen) setTabletFullscreen(false);
            else finish();
        });
        if (prefs.isCareModeEnabled()) {
            tvTitle.setTextSize(20f);
            tvStats.setTextSize(14.5f);
        }
        if (liveRoomId > 0) {
            int[] vodOnly = {R.id.btn_like, R.id.btn_coin, R.id.btn_fav, R.id.btn_cast, R.id.btn_jump_time, R.id.btn_speed};
            for (int id : vodOnly) {
                View v = findViewById(id);
                if (v != null) v.setVisibility(View.GONE);
            }
            btnQuality.setText("原画");
            if (btnBgAudio != null) btnBgAudio.setText(bgAudioEnabled ? "听直播: 开" : "听直播");
        }

        controller = new BiliPlayerController(this, playerView, danmakuView);
        controller.setDiagnosticVideoTag(bvid, liveRoomId);
        org.bili.rust.player.PlaybackDiagnostics.logLifecycle(
                "tablet", "create",
                org.bili.rust.player.PlaybackDiagnostics.sanitizeVideoTag(bvid, liveRoomId),
                System.identityHashCode(this));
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
            btnQuality.setText(QualitySheetDialog.defaultQnDesc(actualQn));
            if (activeQualitySheetHandle != null && activeQualitySheetHandle.isShowing()) {
                activeQualitySheetHandle.syncState(actualQn, lastStream);
            }
            String notice = org.bili.rust.ui.QualitySelectionLogic.buildFallbackNotice(
                    requestedQn, actualQn, lastStream, true);
            if (notice != null) {
                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, notice, Toast.LENGTH_LONG).show();
            }
        }));
        controller.setSponsorBlockEnabled(prefs.isSponsorBlockEnabled() && repo.isSponsorBlockEnabled());
        controller.setReleaseAudioFocusOnPause(prefs.isReleaseAudioFocusEnabled());
        controller.setPreferLosslessAudio(prefs.isPreferLosslessEnabled());
        controller.setClearUnavailableAudio(prefs.isClearAudioEnabled());
        controller.setListener(new BiliPlayerController.Listener() {
            @Override
            public void onFirstFrameRendered() {
                if (isFinishing() || isDestroyed()) return;
                triggerPendingSecondaryNow();
            }
            @Override
            public void onStallRecovery(String actionCode, int newQn, String userMessage) {
                if (isFinishing() || isDestroyed()) return;
                if (newQn > 0 && liveRoomId <= 0) {
                    currentQn = newQn;
                    if (lastStream != null) lastStream.quality = newQn;
                    if (btnQuality != null) btnQuality.setText(QualitySheetDialog.defaultQnDesc(newQn));
                    if (activeQualitySheetHandle != null && activeQualitySheetHandle.isShowing()) {
                        activeQualitySheetHandle.syncState(newQn, lastStream);
                    }
                }
                if (userMessage != null && !userMessage.isEmpty()) {
                    org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, userMessage, Toast.LENGTH_LONG).show();
                }
            }
            @Override
            public void onSponsorSkipped(BiliModels.SponsorSegment segment) {
                if (isFinishing() || isDestroyed()) return;
                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "已自动跳过广告片段", Toast.LENGTH_SHORT).show();
            }
            @Override
            public void onPlaybackError(String message) {
                if (isFinishing() || isDestroyed()) return;
                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, message, Toast.LENGTH_LONG).show();
            }
            @Override
            public void onPositionTick(long posMs, long durationMs, boolean isPlaying) {
                if (isFinishing() || isDestroyed()) return;
                if (miniProgressBar != null && durationMs > 0) {
                    miniProgressBar.setProgress((int) Math.max(0, Math.min(1000, (posMs * 1000L) / durationMs)));
                }
            }
            @Override
            public void onPlaybackEnded() {
                if (isFinishing() || isDestroyed() || liveRoomId > 0) return;
                if (prefs.isDisableAutoNextPlayEnabled()) return;
                if (hasNextEpisode()) playNextEpisode();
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
            @Override
            public void onVideoSizeChanged(int width, int height, boolean isPortrait) {
                if (isFinishing() || isDestroyed()) return;
                if (tabletPlayerContainer != null && width > 0 && height > 0) {
                    if (liveRoomId > 0) {
                        liveAspect = (float) width / (float) height;
                        if (!liveVoiceRoom) isPortraitLive = isPortrait;
                        boolean co = org.bili.rust.ui.LiveCoStreamLogic.isCoStream(
                                liveAspect, liveCoStreamFlag, liveVoiceRoom);
                        if (co != liveCoStream) {
                            liveCoStream = co;
                            if (liveChrome != null) {
                                if (co) liveChrome.showCoStream(currentLiveUname, liveParticipants);
                                else liveChrome.hideCoStream();
                            }
                        }
                    }
                    boolean liveFull = liveRoomId > 0 && (isPortrait || liveVoiceRoom);
                    tabletPlayerContainer.setMaxHeightPx((int) (getResources().getDisplayMetrics().heightPixels
                            * (liveFull ? 1.0f : isPortrait ? 0.82f : 0.62f)));
                    tabletPlayerContainer.setAspectRatio((float) width / (float) height);
                }
                if (liveRoomId > 0) applyLiveLayout();
            }
        });

        setupGestures();

        boolean dmEnabled = repo.isDanmakuEnabled();
        danmakuView.setDanmakuEnabled(dmEnabled);
        updateDanmakuPill(dmEnabled);

        replyAdapter = new ReplyAdapter();
        replyAdapter.setOnReplyLikeListener((item, nextLike, onSuccessUi) -> {
            if (currentAid <= 0) return;
            repo.likeReply(currentAid, item.rpid, nextLike, new BiliRepository.Callback<Boolean>() {
                @Override public void onSuccess(Boolean data) {
                    if (isFinishing() || isDestroyed()) return;
                    onSuccessUi.run();
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed()) return;
                    org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, message, Toast.LENGTH_SHORT).show();
                }
            });
        });
        replyAdapter.setOnTimestampClickListener((targetMs, label) -> {
            if (controller != null && liveRoomId <= 0) {
                controller.seekTo(targetMs);
                controller.play();
                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "已一键空降到 " + label, Toast.LENGTH_SHORT).show();
            }
        });
        replyAdapter.setOnSegmentClickListener(seg -> {
            if ("web".equals(seg.kind)) {
                String url = seg.jumpUrl != null && !seg.jumpUrl.isEmpty() ? seg.jumpUrl : seg.text;
                org.bili.rust.ui.LinkRouter.dispatch(this, url,
                        new org.bili.rust.ui.LinkRouter.Host() {
                    @Override public void onVideo(BiliModels.VideoCard card) {
                        Intent ni = new Intent(TabletPlayerActivity.this, TabletPlayerActivity.class);
                        ni.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        ni.putExtra("bvid", card.bvid);
                        ni.putExtra("title", card.title);
                        if (card.startMs > 0) ni.putExtra("pos_ms", card.startMs);
                        org.bili.rust.ui.MotionHelper.startWithSlide(TabletPlayerActivity.this, ni);
                    }
                    @Override public void onLive(long roomId) {
                        Intent ni = new Intent(TabletPlayerActivity.this, TabletPlayerActivity.class);
                        ni.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        ni.putExtra("live_room_id", roomId);
                        org.bili.rust.ui.MotionHelper.startWithSlide(TabletPlayerActivity.this, ni);
                    }
                    @Override public void onDynamic(String idStr) {
                        org.bili.rust.ui.LinkRouter.openDynamic(TabletPlayerActivity.this, idStr,
                                card -> {
                                    Intent ni = new Intent(TabletPlayerActivity.this, TabletPlayerActivity.class);
                                    ni.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                                    ni.putExtra("bvid", card.bvid);
                                    ni.putExtra("title", card.title);
                                    if (card.startMs > 0) ni.putExtra("pos_ms", card.startMs);
                                    org.bili.rust.ui.MotionHelper.startWithSlide(TabletPlayerActivity.this, ni);
                                },
                                (roomId, title, uname) -> {
                                    Intent ni = new Intent(TabletPlayerActivity.this, TabletPlayerActivity.class);
                                    ni.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                                    ni.putExtra("live_room_id", roomId);
                                    ni.putExtra("title", title);
                                    ni.putExtra("live_uname", uname);
                                    org.bili.rust.ui.MotionHelper.startWithSlide(TabletPlayerActivity.this, ni);
                                });
                    }
                    @Override public void onSpace(long mid) {
                        org.bili.rust.ui.UpSpaceDialog.show(TabletPlayerActivity.this, mid, "", "",
                                card -> {
                                    Intent ni = new Intent(TabletPlayerActivity.this, TabletPlayerActivity.class);
                                    ni.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                                    ni.putExtra("bvid", card.bvid);
                                    ni.putExtra("title", card.title);
                                    org.bili.rust.ui.MotionHelper.startWithSlide(TabletPlayerActivity.this, ni);
                                });
                    }
                });
            } else if ("at".equals(seg.kind) && seg.rid > 0) {
                org.bili.rust.ui.UpSpaceDialog.show(this, seg.rid,
                        seg.text != null ? seg.text.replace("@", "") : "", "",
                        card -> {
                            Intent ni = new Intent(TabletPlayerActivity.this, TabletPlayerActivity.class);
                            ni.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                            ni.putExtra("bvid", card.bvid);
                            ni.putExtra("title", card.title);
                            org.bili.rust.ui.MotionHelper.startWithSlide(TabletPlayerActivity.this, ni);
                        });
            } else if ("topic".equals(seg.kind)) {
                org.bili.rust.ui.M3Feedback.snackbar(this, seg.text, Toast.LENGTH_SHORT).show();
            }
        });
        replyAdapter.setOnReplyActionListener(this::beginReplyTo);
        setupReplyComposer();
        rvReplies.setLayoutManager(new LinearLayoutManager(this));
        rvReplies.setAdapter(replyAdapter);
        rvReplies.setItemAnimator(null);

        relatedAdapter = new org.bili.rust.ui.VideoCardAdapter(card -> {
            Intent ni = new Intent(this, TabletPlayerActivity.class);
            ni.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            ni.putExtra("bvid", card.bvid);
            ni.putExtra("title", card.title);
            if (card.pic != null && !card.pic.isEmpty()) ni.putExtra("pic", card.pic);
            org.bili.rust.ui.MotionHelper.startWithSlide(this, ni);
        }, org.bili.rust.ui.VideoCardAdapter.CardStyle.TABLET_BORDERLESS);
        if (rvRelated != null) {
            rvRelated.setLayoutManager(new androidx.recyclerview.widget.GridLayoutManager(this, 2));
            rvRelated.setAdapter(relatedAdapter);
        }

        tabReplies.setOnClickListener(v -> showRightTab(0));
        if (tabRelated != null) tabRelated.setOnClickListener(v -> showRightTab(1));
        tabInfo.setOnClickListener(v -> showRightTab(2));
        if (liveRoomId > 0) {
            tabReplies.setText("直播互动");
            if (tabRelated != null) tabRelated.setVisibility(View.GONE);
            tabInfo.setText("主播简介");
            liveChatAdapter = new org.bili.rust.ui.LiveChatAdapter();
            if (rvLiveChat != null) {
                LinearLayoutManager lm = new LinearLayoutManager(this);
                lm.setStackFromEnd(true);
                rvLiveChat.setItemAnimator(null);
                rvLiveChat.setLayoutManager(lm);
                rvLiveChat.setAdapter(liveChatAdapter);
            }
            setupLiveDanmakuInput();
            liveChrome = org.bili.rust.ui.LiveRoomChrome.attach(this, tabletPlayerContainer,
                    liveChatPane, (android.widget.EditText) findViewById(R.id.et_live_danmaku_input), new org.bili.rust.ui.LiveRoomChrome.Callbacks() {
                        @Override public void onBack() { onBackPressed(); }
                        @Override public void onFollow() { toggleFollowUp(); }
                        @Override public void onToggleDanmaku() { btnDanmaku.performClick(); }
                        @Override public void onMiniWindow() { launchMiniWindow(); }
                        @Override public void onFullscreen() { setTabletFullscreen(!isTabletFullscreen); }
                    }, liveRoomId);
            // Chat overlays only for portrait streams / voice halls;
            // landscape streams keep the side pane (no crop, no black bars).
            applyLiveLayout();
        }
        showRightTab(0);

        btnLoadMoreReplies.setOnClickListener(v -> onLoadMoreRepliesClicked());

        setupActions();

        if (liveRoomId > 0) loadLive(liveUname);
        else if (bvid != null && !bvid.isEmpty()) loadVideo();
    }

    private boolean isTabletFullscreen = false;
    private boolean openCommentsOnStart = false;
    private boolean didAutoScrollComments = false;

    private void showRightTab(int idx) {
        if (liveRoomId > 0) {
            if (repliesPane != null) repliesPane.setVisibility(View.GONE);
            if (rvRelated != null) rvRelated.setVisibility(View.GONE);
            if (liveChatPane != null) liveChatPane.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
            if (infoPane != null) infoPane.setVisibility(idx == 2 ? View.VISIBLE : View.GONE);
        } else {
            if (liveChatPane != null) liveChatPane.setVisibility(View.GONE);
            if (repliesPane != null) repliesPane.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
            if (rvRelated != null) rvRelated.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
            if (infoPane != null) infoPane.setVisibility(idx == 2 ? View.VISIBLE : View.GONE);
        }
        TextView[] tabs = {tabReplies, tabRelated, tabInfo};
        for (int i = 0; i < tabs.length; i++) {
            if (tabs[i] == null) continue;
            boolean sel = (i == idx);
            tabs[i].setTextColor(sel ? ThemeHelper.brandPink(this) : ThemeHelper.textSecondary(this));
            tabs[i].setTypeface(null, sel ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
    }

    private org.bili.rust.ui.LiveFullscreenLogic.Mode currentLiveMode() {
        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        float d = getResources().getDisplayMetrics().density;
        float widthDp = w / Math.max(1f, d);
        boolean isLandscapeWindow = w > h;
        return org.bili.rust.ui.LiveFullscreenLogic.resolveMode(
                isLandscapeWindow, widthDp, isTabletFullscreen, liveLandscapeChatOpen,
                isPortraitLive, liveVoiceRoom, liveCoStream);
    }

    private void setTabletFullscreen(boolean full) {
        isTabletFullscreen = full;
        if (!full) {
            liveLandscapeChatOpen = false;
        }
        if (liveRoomId > 0) {
            applyLiveLayout();
            return;
        }
        float d = getResources().getDisplayMetrics().density;
        if (rightSupportPane != null) rightSupportPane.setVisibility(full ? View.GONE : View.VISIBLE);
        if (paneDivider != null) paneDivider.setVisibility(full ? View.GONE : View.VISIBLE);
        if (tabletBelowVideo != null) tabletBelowVideo.setVisibility(full ? View.GONE : View.VISIBLE);
        if (leftPrimaryInner != null) {
            int p = full ? 0 : (int) (10 * d);
            leftPrimaryInner.setPadding(p, p, p, p);
        }
        if (playerCard != null) {
            playerCard.setRadius(full ? 0f : 14f * d);
            ViewGroup.LayoutParams clp = playerCard.getLayoutParams();
            clp.height = full ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
            playerCard.setLayoutParams(clp);
        }
        if (tabletPlayerContainer != null) {
            tabletPlayerContainer.setFullBleed(full);
            ViewGroup.LayoutParams tlp = tabletPlayerContainer.getLayoutParams();
            tlp.height = full ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
            tabletPlayerContainer.setLayoutParams(tlp);
        }
        if (rootPane != null) {
            if (full) {
                rootPane.setBackgroundColor(Color.BLACK);
                rootPane.setPadding(0, 0, 0, 0);
            } else {
                rootPane.setBackgroundColor(androidx.core.content.ContextCompat.getColor(this, org.bili.rust.ui.R.color.yt_surface_root));
                rootPane.setPadding(safeLeft, safeTop, safeRight, safeBottom);
            }
        }
        if (full && leftPrimaryPane != null) {
            leftPrimaryPane.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        View btnFs = findViewById(R.id.btn_tablet_fullscreen);
        if (btnFs instanceof TextView) ((TextView) btnFs).setText(full ? "退出全屏" : "全屏");
        androidx.core.view.WindowInsetsControllerCompat ctrl = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (ctrl != null) {
            if (full) {
                ctrl.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                ctrl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            } else {
                ctrl.show(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            }
        }
        if (!full) {
            applyResponsivePaneLayout();
        }
    }

    private void setupGestures() {
        gestureOverlay.configure(
                prefs.getLeftLongPressSpeed(),
                prefs.getRightLongPressSpeed(),
                prefs.isPinchRotateEnabled(),
                prefs.isHorizontalSeekEnabled(),
                prefs.isBrightnessVolumeGestureEnabled()
        );
        gestureOverlay.setLongPressAccelerateEnabled(!prefs.isForbidPlayerLongClickAccelerateEnabled());
        gestureOverlay.setScaleToSwitchRatio(prefs.isScaleToSwitchRatioEnabled());
        gestureOverlay.setControllerHostView(playerView);
        gestureOverlay.setCareMode(prefs.isCareModeEnabled());
        android.widget.ImageView btnLock = findViewById(R.id.btn_lock);
        if (btnLock != null) {
            btnLock.setImageResource(org.bili.rust.ui.R.drawable.ic_action_unlock);
            btnLock.setOnClickListener(v -> {
                boolean next = !gestureOverlay.isLocked();
                gestureOverlay.setLocked(next);
                btnLock.setImageResource(next
                        ? org.bili.rust.ui.R.drawable.ic_action_lock
                        : org.bili.rust.ui.R.drawable.ic_action_unlock);
                View btnBack = findViewById(R.id.btn_back);
                if (next) {
                    if (btnBack != null) btnBack.setVisibility(View.GONE);
                    playerView.hideController();
                    btnLock.setVisibility(View.VISIBLE);
                    btnLock.postDelayed(() -> {
                        if (gestureOverlay != null && gestureOverlay.isLocked() && !playerView.isControllerFullyVisible()) {
                            btnLock.setVisibility(View.GONE);
                        }
                    }, 2200L);
                } else {
                    if (btnBack != null && playerView.isControllerFullyVisible()) btnBack.setVisibility(View.VISIBLE);
                    View btnPlayerDm = findViewById(R.id.btn_player_send_danmaku);
                    if (btnPlayerDm != null && playerView.isControllerFullyVisible()) btnPlayerDm.setVisibility(View.VISIBLE);
                }
                org.bili.rust.ui.M3Feedback.snackbar(this, next ? "已锁定屏幕防误触，再次点击解锁" : "已解锁屏幕手势", Toast.LENGTH_SHORT).show();
            });
        }
        View btnFs = findViewById(R.id.btn_tablet_fullscreen);
        if (btnFs != null) {
            btnFs.setOnClickListener(v -> setTabletFullscreen(!isTabletFullscreen));
        }
        View videoSurface = playerView.getVideoSurfaceView() != null ? playerView.getVideoSurfaceView() : playerView;
        gestureOverlay.attach(videoSurface, new PlayerGestureOverlay.Callbacks() {
            @Override
            public void onSingleTap() {
                if (playerView.isControllerFullyVisible()) playerView.hideController();
                else playerView.showController();
            }
            @Override public void onDoubleTapCenter() { controller.togglePlayPause(); }
            @Override public void onSeekDeltaPreview(long targetMs, long deltaMs) {}
            @Override public void onSeekCommit(long targetMs) { controller.seekTo(targetMs); }
            @Override public long getCurrentPositionMs() { return controller.getCurrentPosition(); }
            @Override public long getDurationMs() { return controller.getDuration(); }
            @Override public void onTempSpeedStart(float speed, boolean isFast) { controller.setSpeed(speed); }
            @Override public void onTempSpeedEnd() { controller.setSpeed(currentSpeed); }
            @Override public void onRatioSwitchRequested(boolean fill) {
                if (playerView != null) {
                    playerView.setResizeMode(fill
                            ? androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            : androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT);
                }
            }
            @Override public void onLockedTap() {
                if (btnLock != null) {
                    btnLock.setVisibility(View.VISIBLE);
                    btnLock.postDelayed(() -> {
                        if (gestureOverlay != null && gestureOverlay.isLocked() && !playerView.isControllerFullyVisible()) {
                            btnLock.setVisibility(View.GONE);
                        }
                    }, 2500L);
                }
            }
        });
        if (!prefs.hasSeenGestureGuide()) {
            gestureOverlay.showOnboardingGuide(() -> prefs.setHasSeenGestureGuide(true));
        }
    }

    private void updateDanmakuPill(boolean on) {
        btnDanmaku.setText(on ? "弹幕" : "弹幕关");
        btnDanmaku.setBackgroundResource(on ? org.bili.rust.ui.R.drawable.bg_ghost_pill_active : org.bili.rust.ui.R.drawable.bg_ghost_pill);
        btnDanmaku.setTextColor(on ? ThemeHelper.accentColor(this) : ThemeHelper.textPrimary(this));
    }

    private void updateBgAudioPill() {
        if (btnBgAudio == null) return;
        btnBgAudio.setText(bgAudioEnabled ? "听视频: 开" : "听视频");
        btnBgAudio.setBackgroundResource(bgAudioEnabled ? org.bili.rust.ui.R.drawable.bg_ghost_pill_active : org.bili.rust.ui.R.drawable.bg_ghost_pill);
        btnBgAudio.setTextColor(bgAudioEnabled ? ThemeHelper.accentColor(this) : ThemeHelper.textPrimary(this));
    }

    private void ensureNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                androidx.core.app.ActivityCompat.requestPermissions(
                        this, new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1099);
            }
        }
    }

    private void launchMiniWindow() {
        if ((currentEpId > 0 || currentSeasonId > 0) && !prefs.isAllowMiniPlayEnabled()) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "已在漫游设置中关闭番剧小窗播放", Toast.LENGTH_SHORT).show();
            return;
        }
        ensureNotificationPermissionIfNeeded();
        if (FloatingPlayerWindow.canDrawOverlays(this)) {
            boolean ok = FloatingPlayerWindow.show(this, controller,
                    prefs.isMiniSubtitleEnabled(),
                    () -> FloatingPlayerWindow.bringActivityToFront(this, TabletPlayerActivity.class),
                    null);
            if (ok) {
                AudioKeepAliveService.start(this, tvTitle.getText().toString(), "小窗播放中",
                        controller, TabletPlayerActivity.class);
                moveTaskToBack(true);
                return;
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            try {
                enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9)).build());
                return;
            } catch (Throwable ignored) {}
        }
        requestOverlayPermission();
    }

    private void requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(intent);
                org.bili.rust.ui.M3Feedback.snackbar(this, "请开启「显示在其他应用上层」以使用自由悬浮窗", Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {}
        }
    }

    private void setupActions() {
        btnLike.setOnClickListener(v -> {
            if (bvid == null || bvid.isEmpty()) return;
            boolean next = !isLiked;
            repo.likeVideo(bvid, next, new BiliRepository.Callback<Boolean>() {
                @Override
                public void onSuccess(Boolean data) {
                    if (isFinishing() || isDestroyed()) return;
                    isLiked = next;
                    btnLike.setText(isLiked ? "已点赞" : "点赞");
                    btnLike.setBackgroundResource(isLiked ? org.bili.rust.ui.R.drawable.bg_ghost_pill_active : org.bili.rust.ui.R.drawable.bg_ghost_pill);
                    btnLike.setTextColor(isLiked ? ThemeHelper.accentColor(TabletPlayerActivity.this) : ThemeHelper.textPrimary(TabletPlayerActivity.this));
                    btnLike.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(isLiked ? ThemeHelper.accentColor(TabletPlayerActivity.this) : ThemeHelper.textSecondary(TabletPlayerActivity.this)));
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed()) return;
                    org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, message, Toast.LENGTH_SHORT).show();
                }
            });
        });
        TextView btnCoin = findViewById(R.id.btn_coin);
        btnCoin.setOnClickListener(v -> {
            if (bvid == null || bvid.isEmpty()) return;
            String[] opts = {"投 1 个硬币", "投 2 个硬币"};
            new MaterialAlertDialogBuilder(this).setTitle("确认投币支持 UP 主").setItems(opts, (d, which) -> {
                int count = which + 1;
                repo.coinVideo(bvid, count, false, new BiliRepository.Callback<Boolean>() {
                    @Override public void onSuccess(Boolean data) {
                        if (isFinishing() || isDestroyed()) return;
                        btnCoin.setText("已投币");
                        btnCoin.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_ghost_pill_active);
                        btnCoin.setTextColor(ThemeHelper.brandPink(TabletPlayerActivity.this));
                        org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "投币成功（" + count + "币）", Toast.LENGTH_SHORT).show();
                    }
                    @Override public void onError(String message) {
                        if (isFinishing() || isDestroyed()) return;
                        org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, message, Toast.LENGTH_SHORT).show();
                    }
                });
            }).setNegativeButton("取消", null).show();
        });
        TextView btnFav = findViewById(R.id.btn_fav);
        btnFav.setOnClickListener(v -> {
            if (currentAid <= 0) return;
            BiliModels.AccountSession s = repo.getSavedSession();
            if (s == null || s.mid <= 0) {
                org.bili.rust.ui.AuthHubDialog.showTabletAuth(this, ns -> {
                    if (ns != null && ns.mid > 0) btnFav.performClick();
                });
                return;
            }
            repo.getFavFolders(s.mid, new BiliRepository.Callback<List<BiliModels.FavFolder>>() {
                @Override
                public void onSuccess(List<BiliModels.FavFolder> folders) {
                    if (isFinishing() || isDestroyed()) return;
                    if (folders == null || folders.isEmpty()) return;
                    if (folders.size() == 1) {
                        BiliModels.FavFolder f = folders.get(0);
                        repo.favoriteVideo(currentAid, String.valueOf(f.id), "", new BiliRepository.Callback<Boolean>() {
                            @Override public void onSuccess(Boolean data) {
                                if (isFinishing() || isDestroyed()) return;
                                btnFav.setText("已收藏");
                                btnFav.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_ghost_pill_active);
                                btnFav.setTextColor(ThemeHelper.brandPink(TabletPlayerActivity.this));
                                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "已收藏到 " + f.title, Toast.LENGTH_SHORT).show();
                            }
                            @Override public void onError(String message) {
                                if (isFinishing() || isDestroyed()) return;
                                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, message, Toast.LENGTH_SHORT).show();
                            }
                        });
                        return;
                    }
                    String[] names = new String[folders.size()];
                    for (int i = 0; i < folders.size(); i++) names[i] = folders.get(i).title + " (" + folders.get(i).mediaCount + ")";
                    new MaterialAlertDialogBuilder(TabletPlayerActivity.this).setTitle("选择收藏夹").setItems(names, (d, which) -> {
                        BiliModels.FavFolder f = folders.get(which);
                        repo.favoriteVideo(currentAid, String.valueOf(f.id), "", new BiliRepository.Callback<Boolean>() {
                            @Override public void onSuccess(Boolean data) {
                                if (isFinishing() || isDestroyed()) return;
                                btnFav.setText("已收藏");
                                btnFav.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_ghost_pill_active);
                                btnFav.setTextColor(ThemeHelper.brandPink(TabletPlayerActivity.this));
                                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "已收藏到 " + f.title, Toast.LENGTH_SHORT).show();
                            }
                            @Override public void onError(String message) {
                                if (isFinishing() || isDestroyed()) return;
                                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, message, Toast.LENGTH_SHORT).show();
                            }
                        });
                    }).setNegativeButton("取消", null).show();
                }
                @Override public void onError(String message) {}
            });
        });
        findViewById(R.id.btn_toview).setOnClickListener(v -> {
            if (bvid == null || bvid.isEmpty()) return;
            repo.addWatchLater(bvid, new BiliRepository.Callback<Boolean>() {
                @Override public void onSuccess(Boolean data) {
                    if (isFinishing() || isDestroyed()) return;
                    org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "已加入稍后再看", Toast.LENGTH_SHORT).show();
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed()) return;
                    org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, message, Toast.LENGTH_SHORT).show();
                }
            });
        });
        btnDanmaku.setOnClickListener(v -> {
            boolean next = !danmakuView.isDanmakuEnabled();
            danmakuView.setDanmakuEnabled(next);
            repo.setDanmakuEnabled(next);
            updateDanmakuPill(next);
        });
        btnDanmaku.setOnLongClickListener(v -> {
            openSendDanmakuDialog();
            return true;
        });
        View btnSendDm = findViewById(R.id.btn_player_send_danmaku);
        if (btnSendDm != null) {
            btnSendDm.setOnClickListener(v -> openSendDanmakuDialog());
        }
        setupProminentEpisodeControls();
        setupActionBarSwipeHint();
        View btnJump = findViewById(R.id.btn_jump_time);
        if (btnJump != null) {
            btnJump.setOnClickListener(v -> DeepLinkHelper.showQuickJumpDialog(
                    this,
                    controller != null ? controller.getDuration() : 0L,
                    targetMs -> {
                        if (controller != null) {
                            controller.seekTo(targetMs);
                            org.bili.rust.ui.M3Feedback.snackbar(this, "已空降到 " + FormatUtils.formatDuration(targetMs / 1000L), Toast.LENGTH_SHORT).show();
                        }
                    },
                    target -> {
                        Intent ni = new Intent(this, TabletPlayerActivity.class);
                        ni.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        if (target.liveRoomId > 0) {
                            ni.putExtra("live_room_id", target.liveRoomId);
                        } else {
                            ni.putExtra("bvid", target.bvid);
                            if (target.startMs > 0) ni.putExtra("pos_ms", target.startMs);
                        }
                        org.bili.rust.ui.MotionHelper.startWithSlide(this, ni);
                    }));
        }
        currentSpeed = org.bili.rust.ui.RoamingRuntimeHelper.resolveInitialSpeed(prefs);
        btnSpeed.setText(currentSpeed + "x");
        btnSpeed.setOnClickListener(v -> {
            float[] speeds = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f};
            String[] labels = {"0.5x", "0.75x", "1.0x（正常）", "1.25x", "1.5x", "2.0x", "3.0x"};
            new MaterialAlertDialogBuilder(this).setTitle("选择播放倍速").setItems(labels, (d, which) -> {
                currentSpeed = speeds[which];
                prefs.setSavedSpeed(currentSpeed);
                controller.setSpeed(currentSpeed);
                btnSpeed.setText(currentSpeed + "x");
            }).show();
        });
        btnQuality.setOnClickListener(v -> {
            if (liveRoomId > 0) {
                showLiveQualityPicker();
                return;
            }
            String hwBadge = org.bili.rust.player.HdrDolbyEngine.probe(this).buildBadgeSummary();
            activeQualitySheetHandle = QualitySheetDialog.showWithHandle(this, lastStream, currentQn, currentAudioId, hwBadge, new QualitySheetDialog.OnSelectListener() {
                @Override
                public void onQualitySelected(int qn, String desc) {
                    if (lastStream != null && org.bili.rust.ui.QualitySelectionLogic.hasDashTrack(lastStream, qn)) {
                        lastStream.quality = qn;
                        controller.playStreamWithAudio(lastStream, controller.getCurrentPosition(), currentAudioId);
                        if (Math.abs(currentSpeed - 1.0f) > 0.01f) controller.setSpeed(currentSpeed);
                        BiliModels.DashTrack active = controller.getActiveVideoTrack();
                        int activeId = active != null ? active.id : 0;
                        int actualQn = org.bili.rust.ui.QualitySelectionLogic.resolveEffectiveQn(lastStream, qn, activeId);
                        currentQn = actualQn;
                        lastStream.quality = actualQn;
                        btnQuality.setText(QualitySheetDialog.defaultQnDesc(actualQn));
                        if (activeQualitySheetHandle != null && activeQualitySheetHandle.isShowing()) {
                            activeQualitySheetHandle.syncState(actualQn, lastStream);
                        }
                        String notice = org.bili.rust.ui.QualitySelectionLogic.buildFallbackNotice(
                                qn, actualQn, lastStream, actualQn < qn);
                        if (notice != null) {
                            org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, notice, Toast.LENGTH_LONG).show();
                        } else {
                            org.bili.rust.ui.RoamingRuntimeHelper.persistUserSelectedVodQn(
                                    TabletPlayerActivity.this, prefs, isTabletFullscreen, actualQn);
                            org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this,
                                    "已切换画质: " + QualitySheetDialog.defaultQnDesc(actualQn), Toast.LENGTH_SHORT).show();
                        }
                    } else if (currentCid > 0) {
                        pendingUserRequestedQn = qn;
                        currentQn = qn;
                        btnQuality.setText(desc);
                        org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this,
                                "正在请求 " + desc + "…", Toast.LENGTH_SHORT).show();
                        fetchPlayUrl(currentCid, controller.getCurrentPosition());
                    }
                }
                @Override
                public void onAudioSelected(int audioId, String desc) {
                    currentAudioId = audioId;
                    if (lastStream != null) {
                        controller.playStreamWithAudio(lastStream, controller.getCurrentPosition(), currentAudioId);
                        org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "切换音轨: " + desc, Toast.LENGTH_SHORT).show();
                    }
                }
            });
        });
        findViewById(R.id.btn_cast).setOnClickListener(v -> {
            if (liveRoomId > 0) { org.bili.rust.ui.M3Feedback.snackbar(this, "直播暂不支持投屏", Toast.LENGTH_SHORT).show(); return; }
            CastSenderDialog.show(this, bvid, currentCid, tvTitle.getText().toString(),
                    controller.getCurrentPosition(), currentQn, danmakuView.isDanmakuEnabled(),
                    lastStream != null ? lastStream.durlFallback : "",
                    () -> { if (controller != null) controller.pause(); });
        });
        btnBgAudio.setOnClickListener(v -> {
            bgAudioEnabled = !bgAudioEnabled;
            if (bgAudioEnabled) ensureNotificationPermissionIfNeeded();
            updateBgAudioPill();
            org.bili.rust.ui.M3Feedback.snackbar(this, bgAudioEnabled
                    ? "本次已开启听视频：切后台将省电纯播音频（通知栏可关闭）"
                    : "已关闭本次后台听视频", Toast.LENGTH_SHORT).show();
        });
        btnMiniWindow.setOnClickListener(v -> launchMiniWindow());
        btnLike.setOnLongClickListener(v -> {
            if (bvid == null || bvid.isEmpty()) return true;
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            BiliModels.AccountSession s = repo.getSavedSession();
            if (s == null || s.mid <= 0) {
                org.bili.rust.ui.M3Feedback.snackbar(this, "请先登录后一键三连", Toast.LENGTH_SHORT).show();
                org.bili.rust.ui.AuthHubDialog.showTabletAuth(this, ns -> {
                    if (ns != null && ns.mid > 0) btnLike.performLongClick();
                });
                return true;
            }
            repo.tripleVideo(bvid, new BiliRepository.Callback<Boolean>() {
                @Override
                public void onSuccess(Boolean data) {
                    if (isFinishing() || isDestroyed()) return;
                    isLiked = true;
                    btnLike.setText("已三连");
                    btnLike.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_ghost_pill_active);
                    btnLike.setTextColor(ThemeHelper.brandPink(TabletPlayerActivity.this));
                    TextView bCoin = findViewById(R.id.btn_coin);
                    if (bCoin != null) {
                        bCoin.setText("已投币");
                        bCoin.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_ghost_pill_active);
                        bCoin.setTextColor(ThemeHelper.brandPink(TabletPlayerActivity.this));
                    }
                    TextView bFav = findViewById(R.id.btn_fav);
                    if (bFav != null) {
                        bFav.setText("已收藏");
                        bFav.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_ghost_pill_active);
                        bFav.setTextColor(ThemeHelper.brandPink(TabletPlayerActivity.this));
                    }
                    org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "一键三连成功！（点赞 + 投2币 + 收藏）", Toast.LENGTH_SHORT).show();
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed()) return;
                    org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, message, Toast.LENGTH_SHORT).show();
                }
            });
            return true;
        });
        findViewById(R.id.btn_gesture_help).setOnClickListener(v -> showMoreMenu());
    }

    private void setupActionBarSwipeHint() {
        final HorizontalScrollView scroll = findViewById(R.id.action_bar_scroll);
        final TextView hint = findViewById(R.id.tv_action_swipe_hint);
        if (scroll == null || hint == null) return;
        scroll.post(() -> {
            if (!isFinishing() && !isDestroyed() && scroll.canScrollHorizontally(1)) {
                hint.setVisibility(View.VISIBLE);
            }
        });
        actionBarScrollListener = () -> {
            if (scroll.getScrollX() > 8) {
                hint.setVisibility(View.INVISIBLE);
                if (actionBarScrollListener != null && scroll.getViewTreeObserver().isAlive()) {
                    scroll.getViewTreeObserver().removeOnScrollChangedListener(actionBarScrollListener);
                }
            }
        };
        scroll.getViewTreeObserver().addOnScrollChangedListener(actionBarScrollListener);
        hint.postDelayed(() -> hint.setVisibility(View.INVISIBLE), 8000L);
    }

    private void showMoreMenu() {
        java.util.List<String> labels = new java.util.ArrayList<>();
        java.util.List<Runnable> actions = new java.util.ArrayList<>();
        if (liveRoomId <= 0) {
            if (pgcEpisodes != null && pgcEpisodes.size() > 1) {
                labels.add("选集（共 " + pgcEpisodes.size() + " 集）");
                actions.add(this::showEpisodeSelector);
                labels.add("下一集");
                actions.add(this::playNextEpisode);
                labels.add("上一集");
                actions.add(this::playPrevEpisode);
            } else if (videoPages != null && videoPages.size() > 1) {
                labels.add("选择分P（共 " + videoPages.size() + "P）");
                actions.add(this::showEpisodeSelector);
                labels.add("下一P");
                actions.add(this::playNextEpisode);
                labels.add("上一P");
                actions.add(this::playPrevEpisode);
            }
            labels.add("发送弹幕");
            actions.add(this::openSendDanmakuDialog);
            labels.add("分享视频");
            actions.add(() -> {
                if (bvid == null || bvid.isEmpty()) return;
                repo.shareVideo(bvid, new BiliRepository.Callback<Boolean>() {
                    @Override public void onSuccess(Boolean data) {}
                    @Override public void onError(String message) {}
                });
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("text/plain");
                share.putExtra(Intent.EXTRA_TEXT, tvTitle.getText() + " https://www.bilibili.com/video/" + bvid);
                startActivity(Intent.createChooser(share, "分享视频"));
            });
            labels.add("一键三连（赞+2币+藏）");
            actions.add(() -> btnLike.performLongClick());
            labels.add("加入稍后再看");
            actions.add(() -> {
                if (bvid == null || bvid.isEmpty()) return;
                repo.addWatchLater(bvid, new BiliRepository.Callback<Boolean>() {
                    @Override public void onSuccess(Boolean data) {
                        if (!isFinishing() && !isDestroyed()) org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "已加入稍后再看", Toast.LENGTH_SHORT).show();
                    }
                    @Override public void onError(String message) {
                        if (!isFinishing() && !isDestroyed()) org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, message, Toast.LENGTH_SHORT).show();
                    }
                });
            });
            labels.add("进入 UP 主空间");
            actions.add(this::openUpSpace);
            labels.add("字幕（" + activeSubtitleLabel + "）");
            actions.add(this::openSubtitlePicker);
            labels.add("字幕样式设置");
            actions.add(() -> org.bili.rust.ui.SubtitleSheetHelper.showStyleDialog(
                    this, prefs, false, () -> {
                        if (controller != null) {
                            controller.setSubtitleStyle(buildSubtitleStyle());
                        }
                    }));
            if (currentCoverUrl != null && !currentCoverUrl.trim().isEmpty()) {
                labels.add("保存封面");
                actions.add(() -> org.bili.rust.ui.MediaExportHelper.saveCoverToGallery(
                        this, currentCoverUrl, tvTitle != null ? tvTitle.getText().toString() : bvid, bvid));
            }
        } else {
            labels.add("分享直播间");
            actions.add(() -> {
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("text/plain");
                share.putExtra(Intent.EXTRA_TEXT, tvTitle.getText() + " https://live.bilibili.com/" + liveRoomId);
                startActivity(Intent.createChooser(share, "分享直播间"));
            });
        }
        labels.add("定时关闭（睡眠定时）");
        actions.add(this::showSleepTimerDialog);
        labels.add("切换画面比例（适应/裁剪/拉伸）");
        actions.add(this::cycleAspectRatioMode);
        labels.add("自由悬浮窗权限设置");
        actions.add(this::requestOverlayPermission);
        labels.add("手势操作说明");
        actions.add(() -> gestureOverlay.showOnboardingGuide(() -> prefs.setHasSeenGestureGuide(true)));

        new MaterialAlertDialogBuilder(this)
                .setTitle("更多操作")
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .show();
    }

    private boolean hasMultipleEpisodes() {
        if (liveRoomId > 0) return false;
        return (pgcEpisodes != null && pgcEpisodes.size() > 1)
                || (videoPages != null && videoPages.size() > 1);
    }

    private String currentEpisodeBadgeText() {
        if (pgcEpisodes != null && pgcEpisodes.size() > 1) {
            return "选集 (" + pgcEpisodes.size() + "集)";
        }
        if (videoPages != null && videoPages.size() > 1) {
            return "选集 (" + videoPages.size() + "P)";
        }
        return "选集";
    }

    private void setupProminentEpisodeControls() {
        float d = getResources().getDisplayMetrics().density;
        int accent = org.bili.rust.ui.ThemeHelper.paletteById(prefs.getThemePalette()).accentColor;
        if (tabletPlayerContainer instanceof android.widget.FrameLayout && episodeOverlayBar == null) {
            android.widget.LinearLayout bar = new android.widget.LinearLayout(this);
            bar.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(0xB8101218);
            bg.setCornerRadius(17 * d);
            bg.setStroke((int) Math.max(1, d * 0.7f), 0x33FFFFFF);
            bar.setBackground(bg);
            bar.setPadding((int) (6 * d), 0, (int) (6 * d), 0);

            TextView btnPrev = makeOverlayEpPill("上一集", 0xFFEAECEF, d);
            btnPrev.setOnClickListener(v -> playPrevEpisode());
            btnEpOverlayPick = makeOverlayEpPill("选集", accent, d);
            btnEpOverlayPick.setTypeface(null, android.graphics.Typeface.BOLD);
            btnEpOverlayPick.setOnClickListener(v -> showEpisodeSelector());
            TextView btnNext = makeOverlayEpPill("下一集", 0xFFEAECEF, d);
            btnNext.setOnClickListener(v -> playNextEpisode());

            bar.addView(btnPrev);
            bar.addView(makeOverlaySep(d));
            bar.addView(btnEpOverlayPick);
            bar.addView(makeOverlaySep(d));
            bar.addView(btnNext);

            bar.setMinimumHeight((int) (34 * d));
            android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    android.view.Gravity.BOTTOM | android.view.Gravity.END);
            lp.setMarginEnd((int) (12 * d));
            lp.bottomMargin = (int) (66 * d);
            ((android.widget.FrameLayout) tabletPlayerContainer).addView(bar, lp);
            bar.setVisibility(View.GONE);
            episodeOverlayBar = bar;
        }
        if (tvStats != null && tvStats.getParent() instanceof android.widget.LinearLayout && watchEpisodeBar == null) {
            android.widget.LinearLayout parent = (android.widget.LinearLayout) tvStats.getParent();
            int insertIdx = parent.indexOfChild(tvStats) + 1;
            android.widget.LinearLayout card = new android.widget.LinearLayout(this);
            card.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            card.setGravity(android.view.Gravity.CENTER_VERTICAL);
            boolean night = org.bili.rust.ui.ThemeHelper.isNightActive(this);
            android.graphics.drawable.GradientDrawable cBg = new android.graphics.drawable.GradientDrawable();
            cBg.setColor(androidx.core.content.ContextCompat.getColor(
                    this, org.bili.rust.ui.R.color.cinema_surface_2));
            cBg.setCornerRadius(10 * d);
            card.setBackground(cBg);
            card.setPadding((int) (12 * d), (int) (9 * d), (int) (10 * d), (int) (9 * d));

            tvWatchEpTitle = new TextView(this);
            tvWatchEpTitle.setText("选集");
            tvWatchEpTitle.setTextColor(org.bili.rust.ui.ThemeHelper.textPrimary(this));
            tvWatchEpTitle.setTextSize(13f);
            tvWatchEpTitle.setTypeface(null, android.graphics.Typeface.BOLD);
            card.addView(tvWatchEpTitle, new android.widget.LinearLayout.LayoutParams(
                    0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView btnNextInline = new TextView(this);
            btnNextInline.setText("下一集");
            btnNextInline.setTextSize(12f);
            btnNextInline.setTextColor(accent);
            btnNextInline.setTypeface(null, android.graphics.Typeface.BOLD);
            android.graphics.drawable.GradientDrawable nBg = new android.graphics.drawable.GradientDrawable();
            nBg.setColor((accent & 0x00FFFFFF) | 0x1F000000);
            nBg.setCornerRadius(12 * d);
            btnNextInline.setBackground(nBg);
            btnNextInline.setPadding((int) (10 * d), (int) (4 * d), (int) (10 * d), (int) (4 * d));
            btnNextInline.setOnClickListener(v -> playNextEpisode());
            card.addView(btnNextInline);

            TextView btnAll = new TextView(this);
            btnAll.setText("全部 >");
            btnAll.setTextSize(12f);
            btnAll.setTextColor(org.bili.rust.ui.ThemeHelper.textSecondary(this));
            btnAll.setPadding((int) (10 * d), (int) (4 * d), (int) (2 * d), (int) (4 * d));
            card.addView(btnAll);

            card.setOnClickListener(v -> showEpisodeSelector());
            android.widget.LinearLayout.LayoutParams clp = new android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.topMargin = (int) (8 * d);
            clp.bottomMargin = (int) (4 * d);
            parent.addView(card, insertIdx, clp);
            card.setVisibility(View.GONE);
            watchEpisodeBar = card;
        }
        refreshEpisodeUi();
    }

    private TextView makeOverlayEpPill(String text, int color, float d) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(12f);
        tv.setGravity(android.view.Gravity.CENTER);
        tv.setPadding((int) (8 * d), 0, (int) (8 * d), 0);
        tv.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        return tv;
    }

    private View makeOverlaySep(float d) {
        View v = new View(this);
        v.setBackgroundColor(0x38FFFFFF);
        v.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
                (int) Math.max(1, d * 0.7f), (int) (14 * d)));
        return v;
    }

    private void refreshEpisodeUi() {
        boolean show = hasMultipleEpisodes();
        String badge = currentEpisodeBadgeText();
        if (btnEpOverlayPick != null) btnEpOverlayPick.setText(badge);
        if (episodeOverlayBar != null) {
            boolean ctrlShown = playerView != null && playerView.isControllerFullyVisible();
            boolean locked = gestureOverlay != null && gestureOverlay.isLocked();
            episodeOverlayBar.setVisibility((show && ctrlShown && !locked) ? View.VISIBLE : View.GONE);
        }
        if (watchEpisodeBar != null) {
            watchEpisodeBar.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show && tvWatchEpTitle != null) {
                if (pgcEpisodes != null && pgcEpisodes.size() > 1) {
                    syncCurrentPgcIndex();
                    String cur = currentPgcIndex >= 0 ? pgcEpisodes.get(currentPgcIndex).title : "1";
                    tvWatchEpTitle.setText("选集 · 第 " + cur + " 集 / 共 " + pgcEpisodes.size() + " 集");
                } else if (videoPages != null && videoPages.size() > 1) {
                    tvWatchEpTitle.setText("分P · 共 " + videoPages.size() + " P");
                }
            }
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
        BiliModels.BangumiEpisode ep = pgcEpisodes.get(idx);
        currentPgcIndex = idx;
        currentEpId = ep.epId;
        bvid = ep.bvid;
        currentCid = ep.cid;
        String num = ep.title != null && !ep.title.isEmpty() ? ep.title : String.valueOf(idx + 1);
        String lt = ep.longTitle != null && !ep.longTitle.isEmpty() ? (" " + ep.longTitle) : "";
        tvTitle.setText((pgcSeasonTitle.isEmpty() ? "" : pgcSeasonTitle + " ") + "第" + num + "集" + lt);
        refreshEpisodeUi();
        controller.resetDanmakuSegments();
        fetchPlayUrl(currentCid, 0L);
        repo.getVideoDetail(bvid, new BiliRepository.Callback<BiliModels.VideoDetail>() {
            @Override public void onSuccess(BiliModels.VideoDetail d) {
                if (isFinishing() || isDestroyed() || d == null) return;
                currentAid = d.aid;
                repo.getDanmaku(d.aid, currentCid, 1, new BiliRepository.Callback<List<BiliModels.DanmakuItem>>() {
                    @Override public void onSuccess(List<BiliModels.DanmakuItem> data) {
                        if (!isFinishing() && !isDestroyed()) danmakuView.setDanmakuList(data);
                    }
                    @Override public void onError(String message) {}
                });
            }
            @Override public void onError(String message) {}
        });
        org.bili.rust.ui.M3Feedback.snackbar(this, "正在播放第 " + num + " 集" + lt, Toast.LENGTH_SHORT).show();
    }

    private void playNextEpisode() {
        if (pgcEpisodes != null && pgcEpisodes.size() > 1) {
            syncCurrentPgcIndex();
            if (currentPgcIndex + 1 < pgcEpisodes.size()) switchToPgcEpisode(currentPgcIndex + 1);
            else org.bili.rust.ui.M3Feedback.snackbar(this, "已经是最后一集", Toast.LENGTH_SHORT).show();
            return;
        }
        if (videoPages != null && videoPages.size() > 1) {
            for (int i = 0; i < videoPages.size(); i++) {
                if (videoPages.get(i).cid == currentCid && i + 1 < videoPages.size()) {
                    BiliModels.VideoPage p = videoPages.get(i + 1);
                    currentCid = p.cid;
                    controller.resetDanmakuSegments();
                    fetchPlayUrl(p.cid, 0L);
                    org.bili.rust.ui.M3Feedback.snackbar(this, "已切换到 P" + p.page + " " + p.part, Toast.LENGTH_SHORT).show();
                    return;
                }
            }
            org.bili.rust.ui.M3Feedback.snackbar(this, "已经是最后一P", Toast.LENGTH_SHORT).show();
        }
    }

    private void playPrevEpisode() {
        if (pgcEpisodes != null && pgcEpisodes.size() > 1) {
            syncCurrentPgcIndex();
            if (currentPgcIndex - 1 >= 0) switchToPgcEpisode(currentPgcIndex - 1);
            else org.bili.rust.ui.M3Feedback.snackbar(this, "已经是第一集", Toast.LENGTH_SHORT).show();
            return;
        }
        if (videoPages != null && videoPages.size() > 1) {
            for (int i = 0; i < videoPages.size(); i++) {
                if (videoPages.get(i).cid == currentCid && i - 1 >= 0) {
                    BiliModels.VideoPage p = videoPages.get(i - 1);
                    currentCid = p.cid;
                    controller.resetDanmakuSegments();
                    fetchPlayUrl(p.cid, 0L);
                    org.bili.rust.ui.M3Feedback.snackbar(this, "已切换到 P" + p.page + " " + p.part, Toast.LENGTH_SHORT).show();
                    return;
                }
            }
            org.bili.rust.ui.M3Feedback.snackbar(this, "已经是第一P", Toast.LENGTH_SHORT).show();
        }
    }

    private void showEpisodeSelector() {
        if (pgcEpisodes != null && pgcEpisodes.size() > 1) {
            syncCurrentPgcIndex();
            org.bili.rust.ui.EpisodePickerDrawer.showPgc(this, pgcEpisodes, currentPgcIndex,
                    new org.bili.rust.ui.EpisodePickerDrawer.Listener() {
                        @Override public void onSelect(int index) { switchToPgcEpisode(index); }
                        @Override public void onPrev() { playPrevEpisode(); }
                        @Override public void onNext() { playNextEpisode(); }
                    });
            return;
        }
        if (videoPages == null || videoPages.size() <= 1) return;
        int checked = 0;
        for (int i = 0; i < videoPages.size(); i++) {
            if (videoPages.get(i).cid == currentCid) { checked = i; break; }
        }
        org.bili.rust.ui.EpisodePickerDrawer.showPages(this, videoPages, checked,
                new org.bili.rust.ui.EpisodePickerDrawer.Listener() {
                    @Override public void onSelect(int which) {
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
                        refreshEpisodeUi();
                        org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this,
                                "已切换到 P" + chosen.page + " " + chosen.part, Toast.LENGTH_SHORT).show();
                    }
                    @Override public void onPrev() { playPrevEpisode(); }
                    @Override public void onNext() { playNextEpisode(); }
                });
    }

    private long currentOwnerMid = 0;
    private String currentOwnerName = "";
    private String currentOwnerFace = "";
    private int currentResizeModeIdx = 0;
    private final android.os.Handler sleepHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable sleepRunnable;

    // ---- Left swipe on the detail area -> UP space ----
    // Arbitration: touches starting on the video keep horizontal seek /
    // vertical brightness-volume / sticky shrink (PlayerGestureOverlay);
    // below the player, a clearly horizontal left drag is claimed here,
    // vertical drags stay with page scroll. Edge starts are left to the
    // system back gesture.
    private float upSwipeDownX, upSwipeDownY, upSwipeStartX;
    private int upSwipeClaim = 0; // 0 none, 1 horizontal, 2 released
    private android.view.VelocityTracker upSwipeVelocity;
    private android.widget.TextView upSwipeHint;
    private int lastUpSwipeHintReady = -1;

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        float d = getResources().getDisplayMetrics().density;
        int decorW = getWindow().getDecorView().getWidth();
        int width = (belowPlayerContainer != null && belowPlayerContainer.getWidth() > 0)
                ? belowPlayerContainer.getWidth() : decorW;
        switch (ev.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN: {
                if (belowPlayerContainer != null) belowPlayerContainer.animate().cancel();
                upSwipeDownX = ev.getX();
                upSwipeDownY = ev.getY();
                upSwipeStartX = upSwipeDownX;
                upSwipeClaim = 0;
                boolean belowPlayer = isTouchInBelowPlayer(ev);
                // Action pill row scrolls horizontally itself: touches
                // starting there never claim the UP-space swipe.
                boolean inActionBar = false;
                View actionScroll = findViewById(R.id.action_bar_scroll);
                if (actionScroll != null && actionScroll.getVisibility() == View.VISIBLE) {
                    int[] loc = new int[2];
                    actionScroll.getLocationInWindow(loc);
                    inActionBar = ev.getX() >= loc[0]
                            && ev.getX() < loc[0] + actionScroll.getWidth()
                            && ev.getY() >= loc[1]
                            && ev.getY() < loc[1] + actionScroll.getHeight();
                }
                if (!belowPlayer || inActionBar || currentOwnerMid <= 0
                        || org.bili.rust.ui.SwipeNavLogic.startsInEdgeZone(
                                ev.getX(), decorW, 24f * d)) {
                    upSwipeClaim = 2;
                }
                if (upSwipeVelocity != null) upSwipeVelocity.recycle();
                upSwipeVelocity = android.view.VelocityTracker.obtain();
                upSwipeVelocity.addMovement(ev);
                break;
            }
            case android.view.MotionEvent.ACTION_MOVE: {
                if (upSwipeVelocity != null) upSwipeVelocity.addMovement(ev);
                if (upSwipeClaim == 2) break;
                float dx = ev.getX() - upSwipeDownX;
                float dy = ev.getY() - upSwipeDownY;
                if (upSwipeClaim == 0) {
                    org.bili.rust.ui.SwipeNavLogic.Claim c =
                            org.bili.rust.ui.SwipeNavLogic.claim(dx, dy, 18f * d);
                    if (c == org.bili.rust.ui.SwipeNavLogic.Claim.VERTICAL) {
                        upSwipeClaim = 2;
                        break;
                    }
                    if (c != org.bili.rust.ui.SwipeNavLogic.Claim.HORIZONTAL
                            || dx > 0) {
                        if (c == org.bili.rust.ui.SwipeNavLogic.Claim.HORIZONTAL) {
                            upSwipeClaim = 2;
                        }
                        break;
                    }
                    upSwipeClaim = 1;
                    upSwipeStartX = ev.getX();
                    android.view.MotionEvent cancel =
                            android.view.MotionEvent.obtain(ev);
                    cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                }
                float dragDx = ev.getX() - upSwipeStartX;
                if (belowPlayerContainer != null) {
                    belowPlayerContainer.setTranslationX(
                            org.bili.rust.ui.SwipeNavLogic.oneWayFollowOffset(dragDx, true));
                }
                updateUpSwipeHint(dragDx, width);
                return true;
            }
            case android.view.MotionEvent.ACTION_UP:
            case android.view.MotionEvent.ACTION_CANCEL: {
                if (upSwipeClaim == 1) {
                    float dx = ev.getX() - upSwipeStartX;
                    float vx = 0f;
                    if (upSwipeVelocity != null) {
                        upSwipeVelocity.addMovement(ev);
                        upSwipeVelocity.computeCurrentVelocity(1000);
                        vx = upSwipeVelocity.getXVelocity();
                    }
                    boolean commit = ev.getActionMasked()
                            != android.view.MotionEvent.ACTION_CANCEL
                            && org.bili.rust.ui.SwipeNavLogic.oneWayCommit(
                                    dx, vx, width, true);
                    if (upSwipeHint != null) upSwipeHint.setVisibility(View.GONE);
                    if (belowPlayerContainer != null) {
                        long dur = org.bili.rust.ui.SwipeNavLogic.settleDurationMs(
                                belowPlayerContainer.getTranslationX(), width, vx);
                        belowPlayerContainer.animate().translationX(0f)
                                .setDuration(dur)
                                .setInterpolator(org.bili.rust.ui.MotionHelper.EMPHASIZED_DECELERATE)
                                .start();
                    }
                    upSwipeClaim = 0;
                    if (upSwipeVelocity != null) {
                        upSwipeVelocity.recycle();
                        upSwipeVelocity = null;
                    }
                    if (commit) openUpSpace();
                    return true;
                }
                upSwipeClaim = 0;
                if (upSwipeVelocity != null) {
                    upSwipeVelocity.recycle();
                    upSwipeVelocity = null;
                }
                break;
            }
            default:
                break;
        }
        return super.dispatchTouchEvent(ev);
    }


    /** Hint revealed in the blank strip right of the sliding detail. */
    private void updateUpSwipeHint(float dx, int width) {
        if (upSwipeHint == null) {
            float d = getResources().getDisplayMetrics().density;
            upSwipeHint = new android.widget.TextView(this);
            upSwipeHint.setTextColor(ThemeHelper.brandPink(this));
            upSwipeHint.setTextSize(15f);
            upSwipeHint.setTypeface(null, android.graphics.Typeface.BOLD);
            upSwipeHint.setGravity(android.view.Gravity.CENTER);
            upSwipeHint.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels * 0.45f));
            android.widget.FrameLayout.LayoutParams lp =
                    new android.widget.FrameLayout.LayoutParams(
                            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT);
            lp.gravity = android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL;
            lp.rightMargin = (int) (12 * d);
            upSwipeHint.setLayoutParams(lp);
            ((android.view.ViewGroup) getWindow().getDecorView()).addView(upSwipeHint);
        }
        boolean ready = org.bili.rust.ui.SwipeNavLogic.oneWayCommit(dx, 0f, width, true);
        int readyFlag = ready ? 1 : 0;
        if (lastUpSwipeHintReady != readyFlag) {
            lastUpSwipeHintReady = readyFlag;
            upSwipeHint.setText(ready ? "松手进入UP主主页" : "继续左滑\n进入UP主主页");
        }
        upSwipeHint.setAlpha(Math.min(1f, Math.abs(dx) / (width * 0.35f)));
        if (upSwipeHint.getVisibility() != View.VISIBLE) upSwipeHint.setVisibility(View.VISIBLE);
    }

    private boolean isTouchInBelowPlayer(android.view.MotionEvent ev) {
        if (belowPlayerContainer == null || !belowPlayerContainer.isShown()
                || belowPlayerContainer.getVisibility() != View.VISIBLE) {
            return false;
        }
        if (isTabletFullscreen || liveRoomId > 0) return false;
        if (gestureOverlay != null && gestureOverlay.isLocked()) return false;
        int w = belowPlayerContainer.getWidth();
        int h = belowPlayerContainer.getHeight();
        if (w <= 0 || h <= 0) return false;
        int[] loc = new int[2];
        belowPlayerContainer.getLocationInWindow(loc);
        float x = ev.getX();
        float y = ev.getY();
        return x >= loc[0] && x < loc[0] + w && y >= loc[1] && y < loc[1] + h;
    }

    private void openUpSpace() {
        if (currentOwnerMid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "正在获取 UP 主信息...", Toast.LENGTH_SHORT).show();
            return;
        }
        org.bili.rust.ui.UpSpaceDialog.show(this, currentOwnerMid, currentOwnerName, currentOwnerFace, card -> {
            Intent ni = new Intent(this, TabletPlayerActivity.class);
            ni.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            ni.putExtra("bvid", card.bvid);
            ni.putExtra("title", card.title);
            if (card.pic != null && !card.pic.isEmpty()) ni.putExtra("pic", card.pic);
            org.bili.rust.ui.MotionHelper.startWithSlide(this, ni);
        });
    }

    private void showSleepTimerDialog() {
        String[] labels = {"关闭定时", "15 分钟后暂停", "30 分钟后暂停", "60 分钟后暂停"};
        int[] mins = {0, 15, 30, 60};
        new MaterialAlertDialogBuilder(this).setTitle("定时关闭").setItems(labels, (d, which) -> {
            if (sleepRunnable != null) {
                sleepHandler.removeCallbacks(sleepRunnable);
                sleepRunnable = null;
            }
            int m = mins[which];
            if (m <= 0) {
                org.bili.rust.ui.M3Feedback.snackbar(this, "已关闭定时暂停", Toast.LENGTH_SHORT).show();
                return;
            }
            sleepRunnable = () -> {
                if (controller != null) controller.pause();
                org.bili.rust.ui.M3Feedback.snackbar(this, "定时时间到，已自动暂停播放", Toast.LENGTH_LONG).show();
            };
            sleepHandler.postDelayed(sleepRunnable, m * 60_000L);
            org.bili.rust.ui.M3Feedback.snackbar(this, "已设置 " + m + " 分钟后自动暂停", Toast.LENGTH_SHORT).show();
        }).show();
    }

    private void cycleAspectRatioMode() {
        int[] modes = {
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT,
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
        };
        String[] names = {"适应屏幕", "填充裁剪", "拉伸撑满"};
        currentResizeModeIdx = (currentResizeModeIdx + 1) % modes.length;
        playerView.setResizeMode(modes[currentResizeModeIdx]);
        org.bili.rust.ui.M3Feedback.snackbar(this, "画面比例：" + names[currentResizeModeIdx], Toast.LENGTH_SHORT).show();
    }

    private void openSendDanmakuDialog() {
        if (liveRoomId > 0) {
            openSendLiveDanmakuDialog();
            return;
        }
        if (bvid == null || bvid.isEmpty() || currentCid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "当前视频加载完成后即可发弹幕", Toast.LENGTH_SHORT).show();
            return;
        }
        BiliModels.AccountSession sess = repo.getSavedSession();
        if (sess == null || sess.mid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "请先登录后发送弹幕", Toast.LENGTH_SHORT).show();
            org.bili.rust.ui.AuthHubDialog.showTabletAuth(this, ns -> {
                if (ns != null && ns.mid > 0) openSendDanmakuDialog();
            });
            return;
        }
        float d = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * d), (int) (14 * d), (int) (20 * d), (int) (8 * d));

        android.widget.EditText input = new android.widget.EditText(this);
        input.setHint("发一条友善的弹幕见证当下（最多 100 字）");
        input.setMaxLines(3);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(100)});
        box.addView(input);

        final int[] selectedMode = {1};
        final int[] selectedColor = {0xFFFFFF};
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setPadding(0, (int) (10 * d), 0, (int) (6 * d));
        String[] modeLabels = {"滚动", "顶部", "底部"};
        int[] modeValues = {1, 5, 4};
        TextView[] modeViews = new TextView[3];
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView tv = new TextView(this);
            tv.setText(modeLabels[i]);
            tv.setTextSize(12.5f);
            tv.setPadding((int) (12 * d), (int) (6 * d), (int) (12 * d), (int) (6 * d));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd((int) (8 * d));
            tv.setLayoutParams(lp);
            tv.setOnClickListener(v -> {
                selectedMode[0] = modeValues[idx];
                for (int j = 0; j < 3; j++) {
                    modeViews[j].setBackgroundResource(j == idx
                            ? org.bili.rust.ui.R.drawable.bg_ghost_pill_active
                            : org.bili.rust.ui.R.drawable.bg_ghost_pill);
                    modeViews[j].setTextColor(j == idx ? ThemeHelper.accentColor(this) : ThemeHelper.textPrimary(this));
                }
            });
            modeViews[i] = tv;
            modeRow.addView(tv);
        }
        modeViews[0].performClick();
        box.addView(modeRow);

        LinearLayout colorRow = new LinearLayout(this);
        colorRow.setOrientation(LinearLayout.HORIZONTAL);
        colorRow.setPadding(0, (int) (4 * d), 0, (int) (4 * d));
        String[] colorLabels = {"白", "樱粉", "暖黄", "天蓝", "翠绿"};
        int[] colorValues = {0xFFFFFF, 0xFB7299, 0xFFD54F, 0x4FC3F7, 0x81C784};
        TextView[] colorViews = new TextView[colorLabels.length];
        for (int i = 0; i < colorLabels.length; i++) {
            final int idx = i;
            TextView tv = new TextView(this);
            tv.setText(colorLabels[i]);
            tv.setTextSize(12f);
            tv.setPadding((int) (10 * d), (int) (5 * d), (int) (10 * d), (int) (5 * d));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd((int) (6 * d));
            tv.setLayoutParams(lp);
            tv.setOnClickListener(v -> {
                selectedColor[0] = colorValues[idx];
                for (int j = 0; j < colorViews.length; j++) {
                    colorViews[j].setBackgroundResource(j == idx
                            ? org.bili.rust.ui.R.drawable.bg_ghost_pill_active
                            : org.bili.rust.ui.R.drawable.bg_ghost_pill);
                    colorViews[j].setTextColor(j == idx ? ThemeHelper.accentColor(this) : ThemeHelper.textPrimary(this));
                }
            });
            colorViews[i] = tv;
            colorRow.addView(tv);
        }
        colorViews[0].performClick();
        box.addView(colorRow);

        new MaterialAlertDialogBuilder(this)
                .setTitle("发送弹幕")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("发射", (di, w) -> {
                    String text = input.getText().toString().trim();
                    if (text.isEmpty()) return;
                    long posMs = controller != null ? controller.getCurrentPosition() : 0L;
                    repo.sendDanmaku(bvid, currentCid, text, posMs, selectedMode[0], selectedColor[0],
                            new BiliRepository.Callback<Boolean>() {
                                @Override
                                public void onSuccess(Boolean data) {
                                    if (isFinishing() || isDestroyed()) return;
                                    if (!danmakuView.isDanmakuEnabled()) {
                                        danmakuView.setDanmakuEnabled(true);
                                        updateDanmakuPill(true);
                                    }
                                    danmakuView.addLocalDanmaku(text, selectedMode[0], selectedColor[0]);
                                    org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "弹幕已发射", Toast.LENGTH_SHORT).show();
                                }
                                @Override
                                public void onError(String message) {
                                    if (isFinishing() || isDestroyed()) return;
                                    org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "发送失败: " + message, Toast.LENGTH_SHORT).show();
                                }
                            });
                })
                .show();
    }

    private static String liveQnLabel(int qn) {
        if (qn >= 20000) return "4K 原画";
        if (qn >= 10000) return "原画";
        if (qn >= 400) return "蓝光";
        if (qn >= 250) return "超清";
        if (qn >= 150) return "高清";
        return "流畅";
    }

    private void showLiveQualityPicker() {
        java.util.List<Integer> qns = (lastLiveStream != null && !lastLiveStream.acceptQn.isEmpty())
                ? lastLiveStream.acceptQn
                : java.util.Arrays.asList(10000, 400, 250, 150);
        String[] labels = new String[qns.size()];
        for (int i = 0; i < qns.size(); i++) {
            int q = qns.get(i);
            labels[i] = liveQnLabel(q) + (q == currentLiveQn ? "（当前）" : "");
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("选择直播清晰度")
                .setItems(labels, (d, which) -> {
                    currentLiveQn = qns.get(which);
                    btnQuality.setText(liveQnLabel(currentLiveQn));
                    loadLive(currentLiveUname);
                    org.bili.rust.ui.M3Feedback.snackbar(this, "已切换直播画质：" + liveQnLabel(currentLiveQn), Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void updateFollowButtonUi() {
        if (btnFollowUp == null) return;
        btnFollowUp.setVisibility(currentOwnerMid > 0 ? View.VISIBLE : View.GONE);
        btnFollowUp.setText(isFollowingUp ? "已关注" : "关注");
        org.bili.rust.ui.IconHelper.compoundStart(btnFollowUp,
                isFollowingUp ? org.bili.rust.ui.R.drawable.ic_line_check
                        : org.bili.rust.ui.R.drawable.ic_line_plus,
                isFollowingUp ? ThemeHelper.textSecondary(this) : ThemeHelper.ctaText(this), 15);
        btnFollowUp.setBackgroundResource(isFollowingUp
                ? org.bili.rust.ui.R.drawable.bg_ghost_pill
                : org.bili.rust.ui.R.drawable.bg_white_cta);
        btnFollowUp.setTextColor(isFollowingUp
                ? ThemeHelper.textSecondary(this)
                : ThemeHelper.ctaText(this));
    }

    private void syncFollowState(long uid) {
        if (uid <= 0) return;
        currentOwnerMid = uid;
        updateFollowButtonUi();
        // x/relation authoritative; card only fallback (OR, never un-follow).
        final boolean[] relationFailed = {false};
        final Boolean[] cardFollowing = {null};
        repo.getRelation(uid, new BiliRepository.Callback<Boolean>() {
            @Override
            public void onSuccess(Boolean following) {
                if (isFinishing() || isDestroyed() || uid != currentOwnerMid) return;
                isFollowingUp = Boolean.TRUE.equals(following);
                if (liveChrome != null) liveChrome.setFollowing(isFollowingUp);
                updateFollowButtonUi();
            }
            @Override
            public void onError(String message) {
                relationFailed[0] = true;
                if (cardFollowing[0] != null && !isFinishing() && !isDestroyed()
                        && uid == currentOwnerMid) {
                    isFollowingUp = isFollowingUp || cardFollowing[0];
                    if (liveChrome != null) liveChrome.setFollowing(isFollowingUp);
                    updateFollowButtonUi();
                }
            }
        });
        repo.getUserCard(uid, new BiliRepository.Callback<BiliModels.UserCardInfo>() {
            @Override
            public void onSuccess(BiliModels.UserCardInfo card) {
                if (isFinishing() || isDestroyed() || card == null) return;
                cardFollowing[0] = card.following;
                if (relationFailed[0] && uid == currentOwnerMid) {
                    isFollowingUp = isFollowingUp || card.following;
                    if (liveChrome != null) liveChrome.setFollowing(isFollowingUp);
                }
                if (card.name != null && !card.name.isEmpty()) {
                    currentOwnerName = card.name;
                    if (tvUpName != null) tvUpName.setText(card.name);
                }
                if (card.face != null && !card.face.isEmpty()) {
                    currentOwnerFace = card.face;
                    if (ivUpAvatar != null) org.bili.rust.ui.ImageLoader.loadCircle(ivUpAvatar, card.face);
                }
                updateFollowButtonUi();
            }
            @Override public void onError(String message) {}
        });
    }

    private void toggleFollowUp() {
        if (currentOwnerMid <= 0) return;
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "请先登录后关注 UP 主", Toast.LENGTH_SHORT).show();
            org.bili.rust.ui.AuthHubDialog.showTabletAuth(this, ns -> {
                if (ns != null && ns.mid > 0) toggleFollowUp();
            });
            return;
        }
        int act = isFollowingUp ? 2 : 1;
        repo.modifyRelation(currentOwnerMid, act, new BiliRepository.Callback<Boolean>() {
            @Override
            public void onSuccess(Boolean data) {
                if (isFinishing() || isDestroyed()) return;
                isFollowingUp = !isFollowingUp;
                if (liveChrome != null) liveChrome.setFollowing(isFollowingUp);
                updateFollowButtonUi();
                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this,
                        isFollowingUp ? "已关注 " + currentOwnerName : "已取消关注", Toast.LENGTH_SHORT).show();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "操作失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }


    /** Inline composer pinned under the live chat list (in addition to the
     *  in-player danmaku entry). Sending goes through the existing Rust path
     *  (repo.sendLiveDanmaku); this is only Android input glue. */
    private void setupLiveDanmakuInput() {
        android.widget.EditText input = findViewById(R.id.et_live_danmaku_input);
        View send = findViewById(R.id.btn_live_danmaku_send);
        if (input == null || send == null) return;
        BiliModels.AccountSession sess = repo.getSavedSession();
        if (sess == null || sess.mid <= 0) {
            input.setHint("登录后发送直播弹幕");
        }
        Runnable submit = () -> {
            String text = input.getText().toString().trim();
            if (text.isEmpty()) return;
            sendLiveDanmakuText(text, () -> input.setText(""));
        };
        send.setOnClickListener(v -> submit.run());
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) {
                submit.run();
                return true;
            }
            return false;
        });
        input.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) return;
            BiliModels.AccountSession s = repo.getSavedSession();
            if (s == null || s.mid <= 0) {
                input.clearFocus();
                org.bili.rust.ui.M3Feedback.snackbar(this, "请先登录后发送直播弹幕", Toast.LENGTH_SHORT).show();
                org.bili.rust.ui.AuthHubDialog.showTabletAuth(this, ns -> {
                    if (ns != null && ns.mid > 0) {
                        input.setHint("发一条友善的直播弹幕...");
                        input.requestFocus();
                    }
                });
            }
        });
    }

    private void sendLiveDanmakuText(String text, Runnable onSent) {
        if (liveRoomId <= 0 || text == null || text.trim().isEmpty()) return;
        BiliModels.AccountSession sess = repo.getSavedSession();
        if (sess == null || sess.mid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "请先登录后发送直播弹幕", Toast.LENGTH_SHORT).show();
            org.bili.rust.ui.AuthHubDialog.showTabletAuth(this, ns -> {
                if (ns != null && ns.mid > 0) sendLiveDanmakuText(text, onSent);
            });
            return;
        }
        String msg = text.trim();
        repo.sendLiveDanmaku(liveRoomId, msg, new BiliRepository.Callback<Boolean>() {
            @Override
            public void onSuccess(Boolean data) {
                if (isFinishing() || isDestroyed()) return;
                if (liveChatAdapter != null) {
                    liveChatAdapter.addLocalMessage(sess.uname, msg);
                    if (rvLiveChat != null) rvLiveChat.scrollToPosition(Math.max(0, liveChatAdapter.getItemCount() - 1));
                }
                if (danmakuView != null && danmakuView.isDanmakuEnabled()) {
                    danmakuView.addLocalDanmaku(msg, 1, 0xFB7299);
                }
                if (onSent != null) onSent.run();
                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "直播弹幕已发送", Toast.LENGTH_SHORT).show();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "发送失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void openSendLiveDanmakuDialog() {
        if (liveRoomId <= 0) return;
        BiliModels.AccountSession sess = repo.getSavedSession();
        if (sess == null || sess.mid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "请先登录后发送直播弹幕", Toast.LENGTH_SHORT).show();
            org.bili.rust.ui.AuthHubDialog.showTabletAuth(this, ns -> {
                if (ns != null && ns.mid > 0) openSendLiveDanmakuDialog();
            });
            return;
        }
        float d = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * d), (int) (14 * d), (int) (20 * d), (int) (6 * d));
        android.widget.EditText input = new android.widget.EditText(this);
        input.setHint("发一条友善的直播弹幕（最多 30 字）");
        input.setMaxLines(2);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(30)});
        box.addView(input);

        new MaterialAlertDialogBuilder(this)
                .setTitle("发送直播弹幕")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("发送", (di, w) -> {
                    String text = input.getText().toString().trim();
                    if (!text.isEmpty()) sendLiveDanmakuText(text, null);
                })
                .show();
    }

    private void startLiveDanmakuStream() {
        if (liveDanmakuClient == null) {
            liveDanmakuClient = new org.bili.rust.ui.LiveDanmakuClient();
        }
        liveDanmakuClient.start(repo, liveRoomId, data -> {
            if (isFinishing() || isDestroyed() || liveChatAdapter == null) return;
            List<BiliModels.LiveDanmakuMsg> added = liveChatAdapter.appendNewMessages(data);
            if (!added.isEmpty()) {
                if (rvLiveChat != null) rvLiveChat.scrollToPosition(Math.max(0, liveChatAdapter.getItemCount() - 1));
                if (danmakuView != null && danmakuView.isDanmakuEnabled()) {
                    // Paced queue: one by one on screen, no border box
                    // (only danmaku the user sent gets the sakura border).
                    for (int i = 0; i < added.size(); i++) {
                        danmakuView.addLiveDanmaku(added.get(i).text);
                    }
                }
            }
        });
    }

    private void loadLive(String uname) {
        final int gen = loadGen;
        currentLiveUname = uname != null ? uname : "";
        tvStats.setText((!currentLiveUname.isEmpty() ? currentLiveUname + " · " : "") + "直播间 " + liveRoomId);
        if (tvUpName != null && !currentLiveUname.isEmpty()) tvUpName.setText(currentLiveUname);
        tvDesc.setText("正在直播 · 房间 " + liveRoomId);
        startLiveDanmakuStream();
        final boolean[] playStarted = {false};
        Runnable startPlay = () -> {
            if (playStarted[0] || gen != loadGen) return;
            playStarted[0] = true;
            repo.getLivePlayUrl(liveRoomId, currentLiveQn, new BiliRepository.Callback<BiliModels.LiveStreamInfo>() {
                @Override
                public void onSuccess(BiliModels.LiveStreamInfo stream) {
                    if (isFinishing() || isDestroyed() || gen != loadGen) return;
                    lastLiveStream = stream;
                    currentLiveQn = stream.qn > 0 ? stream.qn : currentLiveQn;
                    btnQuality.setText(liveQnLabel(currentLiveQn));
                    if (!liveVoiceRoom && stream.isPortrait) isPortraitLive = true;
                    applyLiveLayout();
                    controller.playLiveStream(stream);
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed() || gen != loadGen) return;
                    if (liveVoiceRoom) {
                        android.util.Log.w("LiveRoom", "voice room play url failed: " + message);
                        return;
                    }
                    org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, message, Toast.LENGTH_SHORT).show();
                }
            });
        };
        repo.getLiveRoomInfo(liveRoomId, new BiliRepository.Callback<BiliModels.LiveRoomInfo>() {
            @Override
            public void onSuccess(BiliModels.LiveRoomInfo info) {
                if (isFinishing() || isDestroyed() || gen != loadGen) return;
                if (info == null) {
                    startPlay.run();
                    return;
                }
                if (info.title != null && !info.title.isEmpty()) tvTitle.setText(info.title);
                String anchor = (info.uname != null && !info.uname.isEmpty()) ? info.uname : currentLiveUname;
                currentLiveUname = anchor;
                currentOwnerName = anchor;
                if (tvUpName != null && !anchor.isEmpty()) tvUpName.setText(anchor);
                if (info.face != null && !info.face.isEmpty()) {
                    currentOwnerFace = info.face;
                    if (ivUpAvatar != null) org.bili.rust.ui.ImageLoader.loadCircle(ivUpAvatar, info.face);
                }
                tvStats.setText(info.areaName + " · " + FormatUtils.formatCount(info.online) + "人气 · "
                        + FormatUtils.formatCount(info.fans) + "粉丝 · 房间 " + info.roomId);
                tvDesc.setText("主播：" + anchor + "\n分区：" + info.areaName + "\n房间号：" + info.roomId
                        + "\n状态：" + (info.liveStatus == 1 ? "直播中" : "未开播"));
                if (info.isFollowing) {
                    isFollowingUp = true;
                    if (liveChrome != null) liveChrome.setFollowing(true);
                    updateFollowButtonUi();
                }
                if (liveChrome != null) liveChrome.updateInfo(info, isFollowingUp);
                liveVoiceRoom = info.isVoice;
                liveCoStreamFlag = info.isCoStream;
                liveParticipants = info.participants;
                if (info.uname != null && !info.uname.isEmpty()) currentLiveUname = info.uname;
                if (liveChrome != null) {
                    if (liveVoiceRoom) {
                        liveChrome.hideCoStream();
                        liveChrome.setBackdrop(null);
                        liveChrome.showVoiceRoom(info);
                    } else {
                        liveChrome.hideVoiceRoom();
                        liveChrome.setBackdrop(info.cover != null && !info.cover.isEmpty()
                                ? info.cover : info.face);
                    }
                }
                applyLiveLayout();
                if (info.uid > 0) syncFollowState(info.uid);
                startPlay.run();
            }
            @Override public void onError(String message) {
                if (!isFinishing() && !isDestroyed()) startPlay.run();
            }
        });
    }

    /**
     * Driven strictly by {@link org.bili.rust.ui.LiveFullscreenLogic}:
     * - SPLIT_PANE: 16:9 left video + right interactive chat pane (320..380dp)
     * - LANDSCAPE_FULLSCREEN / LANDSCAPE_FULLSCREEN_CHAT: FIT full-screen video +
     *   optional translucent right drawer overlay (never uses portrait bubble logic)
     * - PORTRAIT_FULLSCREEN_BUBBLE: portrait stream / voice hall on portrait window
     */
    private void applyLiveLayout() {
        if (liveRoomId <= 0 || tabletPlayerContainer == null) return;
        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        float d = getResources().getDisplayMetrics().density;
        org.bili.rust.ui.LiveFullscreenLogic.Mode mode = currentLiveMode();
        androidx.core.view.WindowInsetsControllerCompat ctrl =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        View btnFs = findViewById(R.id.btn_tablet_fullscreen);

        if (mode == org.bili.rust.ui.LiveFullscreenLogic.Mode.PORTRAIT_FULLSCREEN_BUBBLE) {
            liveFullApplied = true;
            if (rightSupportPane != null) rightSupportPane.setVisibility(View.GONE);
            if (paneDivider != null) paneDivider.setVisibility(View.GONE);
            if (tabletBelowVideo != null) tabletBelowVideo.setVisibility(View.GONE);
            if (leftPrimaryInner != null) leftPrimaryInner.setPadding(0, 0, 0, 0);
            if (playerCard != null) {
                playerCard.setRadius(0f);
                ViewGroup.LayoutParams clp = playerCard.getLayoutParams();
                clp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                playerCard.setLayoutParams(clp);
            }
            tabletPlayerContainer.setFullBleed(true);
            tabletPlayerContainer.setMaxHeightPx(h);
            ViewGroup.LayoutParams tlp = tabletPlayerContainer.getLayoutParams();
            tlp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            tabletPlayerContainer.setLayoutParams(tlp);
            if (leftPrimaryPane != null) {
                leftPrimaryPane.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            if (rootPane != null) {
                rootPane.setBackgroundColor(Color.BLACK);
                rootPane.setPadding(safeLeft, 0, safeRight, 0);
            }
            float screenAspect = h > 0 ? (float) w / (float) h : 0f;
            boolean zoom = !liveVoiceRoom && liveAspect > 0f
                    && liveAspect <= screenAspect * 1.35f;
            playerView.setResizeMode(zoom
                    ? androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    : androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT);
            if (!zoom && !liveVoiceRoom && liveAspect > 0f) {
                int boxH = Math.min(h, Math.round(w / liveAspect));
                android.widget.FrameLayout.LayoutParams plp =
                        new android.widget.FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, boxH);
                plp.gravity = android.view.Gravity.CENTER;
                playerView.setLayoutParams(plp);
            } else {
                playerView.setLayoutParams(new android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            if (ctrl != null) ctrl.show(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            if (btnFs instanceof TextView) ((TextView) btnFs).setText("全屏");
            if (liveChrome != null) {
                liveChrome.setLandscapeFullscreenControls(false, false, null);
                liveChrome.setPortrait(true, liveChatAdapter);
                liveChrome.setBottomInset(safeBottom);
                liveChrome.setTopBarVisible(true);
            }
        } else if (mode == org.bili.rust.ui.LiveFullscreenLogic.Mode.LANDSCAPE_FULLSCREEN
                || mode == org.bili.rust.ui.LiveFullscreenLogic.Mode.LANDSCAPE_FULLSCREEN_CHAT) {
            liveFullApplied = false;
            boolean drawerOpen = org.bili.rust.ui.LiveFullscreenLogic.shouldUseLandscapeDrawer(mode);
            if (rightSupportPane != null) rightSupportPane.setVisibility(View.GONE);
            if (paneDivider != null) paneDivider.setVisibility(View.GONE);
            if (tabletBelowVideo != null) tabletBelowVideo.setVisibility(View.GONE);
            if (leftPrimaryInner != null) leftPrimaryInner.setPadding(0, 0, 0, 0);
            if (playerCard != null) {
                playerCard.setRadius(0f);
                ViewGroup.LayoutParams clp = playerCard.getLayoutParams();
                clp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                playerCard.setLayoutParams(clp);
            }
            tabletPlayerContainer.setFullBleed(true);
            tabletPlayerContainer.setMaxHeightPx(h);
            ViewGroup.LayoutParams tlp = tabletPlayerContainer.getLayoutParams();
            tlp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            tabletPlayerContainer.setLayoutParams(tlp);
            if (leftPrimaryPane != null) {
                leftPrimaryPane.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            if (rootPane != null) {
                rootPane.setBackgroundColor(Color.BLACK);
                rootPane.setPadding(0, 0, 0, 0);
            }
            playerView.setLayoutParams(new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            playerView.setResizeMode(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT);
            if (btnFs instanceof TextView) ((TextView) btnFs).setText("退出全屏");
            if (ctrl != null) {
                ctrl.setSystemBarsBehavior(
                        androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                ctrl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            }
            if (liveChrome != null) {
                liveChrome.setPortrait(false, liveChatAdapter);
                liveChrome.setLandscapeChatDrawer(drawerOpen, liveChatAdapter, safeRight, safeBottom);
                liveChrome.setLandscapeFullscreenControls(true, liveLandscapeChatOpen, () -> {
                    liveLandscapeChatOpen = !liveLandscapeChatOpen;
                    applyLiveLayout();
                });
                boolean locked = gestureOverlay != null && gestureOverlay.isLocked();
                liveChrome.setTopBarVisible(playerView.isControllerFullyVisible() && !locked);
            }
        } else {
            // SPLIT_PANE
            liveFullApplied = false;
            if (liveChrome != null) {
                liveChrome.setLandscapeFullscreenControls(false, false, null);
                liveChrome.setLandscapeChatDrawer(false, liveChatAdapter, 0, 0);
                liveChrome.setPortrait(false, liveChatAdapter);
                liveChrome.setTopBarVisible(true);
            }
            playerView.setLayoutParams(new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            playerView.setResizeMode(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT);
            if (rightSupportPane != null) rightSupportPane.setVisibility(View.VISIBLE);
            if (paneDivider != null) paneDivider.setVisibility(View.VISIBLE);
            if (tabletBelowVideo != null) tabletBelowVideo.setVisibility(View.VISIBLE);
            int pad = (int) (10 * d);
            if (leftPrimaryInner != null) leftPrimaryInner.setPadding(pad, pad, pad, pad);
            if (playerCard != null) {
                playerCard.setRadius(14f * d);
                ViewGroup.LayoutParams clp = playerCard.getLayoutParams();
                clp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                playerCard.setLayoutParams(clp);
            }
            tabletPlayerContainer.setFullBleed(false);
            ViewGroup.LayoutParams tlp = tabletPlayerContainer.getLayoutParams();
            tlp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            tabletPlayerContainer.setLayoutParams(tlp);
            if (rootPane != null) {
                rootPane.setBackgroundColor(androidx.core.content.ContextCompat.getColor(
                        this, org.bili.rust.ui.R.color.yt_surface_root));
                rootPane.setPadding(safeLeft, safeTop, safeRight, safeBottom);
            }
            if (btnFs instanceof TextView) ((TextView) btnFs).setText("全屏");
            if (ctrl != null) ctrl.show(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            applyResponsivePaneLayout();
            showRightTab(0);
        }
    }

    private void triggerPendingSecondaryNow() {
        if (deferredSecondaryRunnable != null) {
            Runnable r = deferredSecondaryRunnable;
            deferredSecondaryRunnable = null;
            loadHandler.removeCallbacks(r);
            r.run();
        }
    }

    private void loadVideo() {
        final int gen = loadGen;
        if (currentSeasonId > 0 || currentEpId > 0) {
            repo.getBangumiDetail(currentSeasonId, currentEpId, new BiliRepository.Callback<BiliModels.BangumiDetail>() {
                @Override public void onSuccess(BiliModels.BangumiDetail bd) {
                    if (isFinishing() || isDestroyed() || gen != loadGen || bd == null) return;
                    pgcSeasonTitle = bd.title != null ? bd.title : "";
                    pgcEpisodes = bd.episodes;
                    syncCurrentPgcIndex();
                    refreshEpisodeUi();
                }
                @Override public void onError(String message) {}
            });
        }
        repo.getVideoDetail(bvid, new BiliRepository.Callback<BiliModels.VideoDetail>() {
            @Override
            public void onSuccess(BiliModels.VideoDetail detail) {
                if (isFinishing() || isDestroyed() || gen != loadGen) return;
                currentAid = detail.aid;
                currentCid = detail.cid;
                videoPages = detail.pages;
                refreshEpisodeUi();
                currentOwnerMid = detail.ownerMid;
                currentOwnerName = detail.ownerName != null ? detail.ownerName : "";
                currentOwnerFace = detail.ownerFace != null ? detail.ownerFace : "";
                if (detail.pic != null && !detail.pic.isEmpty()) currentCoverUrl = detail.pic;
                tvTitle.setText(detail.title);
                String idTag = org.bili.rust.ui.RoamingRuntimeHelper.formatIdBadge(prefs, bvid, detail.aid);
                String idSuffix = (prefs.isEnableAvEnabled() && !idTag.isEmpty()) ? (" · " + idTag) : "";
                tvStats.setText(detail.ownerName + " · " + FormatUtils.formatCount(detail.view) + "次观看 · "
                        + FormatUtils.formatCount(detail.danmaku) + "弹幕 · " + FormatUtils.formatCount(detail.like) + "赞" + idSuffix);
                if (prefs.isAutoLikeEnabled() && !repo.isIncognito()) {
                    BiliModels.AccountSession sess = repo.getSavedSession();
                    if (sess != null && sess.mid > 0) {
                        repo.likeVideo(bvid, true, new BiliRepository.Callback<Boolean>() {
                            @Override public void onSuccess(Boolean ok) {}
                            @Override public void onError(String message) {}
                        });
                    }
                }
                org.bili.rust.ui.IconHelper.compoundEnd(tvStats, org.bili.rust.ui.R.drawable.ic_line_chevron_right, org.bili.rust.ui.ThemeHelper.textSecondary(TabletPlayerActivity.this), 16);
                tvStats.setOnClickListener(v -> openUpSpace());
                if (tvUpName != null) tvUpName.setText(detail.ownerName);
                if (ivUpAvatar != null && detail.ownerFace != null && !detail.ownerFace.isEmpty()) {
                    org.bili.rust.ui.ImageLoader.loadCircle(ivUpAvatar, detail.ownerFace);
                }
                if (detail.ownerMid > 0) syncFollowState(detail.ownerMid);
                tvDesc.setText(detail.desc != null && !detail.desc.isEmpty() ? detail.desc : "UP 主很懒，还没有填写简介");
                controller.resetDanmakuSegments();
                long savedPos = initialSeekMs > 0 ? initialSeekMs : prefs.getVideoProgress(bvid);
                initialSeekMs = 0L;
                // Prioritize playurl fetch immediately; defer secondary metadata requests until
                // first frame renders (or 900ms) so BiliRepository's thread pool & bandwidth focus on startup.
                fetchPlayUrl(detail.cid, savedPos);
                if (savedPos >= 5000L) {
                    org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "已续播定位进度", Toast.LENGTH_SHORT).show();
                }

                if (tabReplies != null && detail.reply > 0) {
                    tabReplies.setText("评论 · " + FormatUtils.formatCount(detail.reply));
                }

                if (deferredSecondaryRunnable != null) {
                    loadHandler.removeCallbacks(deferredSecondaryRunnable);
                }
                final String targetBvid = bvid;
                deferredSecondaryRunnable = () -> {
                    if (isFinishing() || isDestroyed() || gen != loadGen || secondaryTriggeredGen == gen) return;
                    secondaryTriggeredGen = gen;
                    deferredSecondaryRunnable = null;
                    loadDmMask(detail.cid);
                    loadSubtitlesForCid(detail.cid);
                    repo.getDanmaku(detail.aid, detail.cid, 1, new BiliRepository.Callback<List<BiliModels.DanmakuItem>>() {
                        @Override
                        public void onSuccess(List<BiliModels.DanmakuItem> data) {
                            if (isFinishing() || isDestroyed() || gen != loadGen) return;
                            danmakuView.setDanmakuList(data);
                            heatmapView.setDanmakuData(data, detail.duration * 1000L);
                        }
                        @Override public void onError(String message) {}
                    });
                    if (replyAdapter != null) replyAdapter.setInlineSubReplies(repo, detail.aid);
                    replyTotalHint = (int) Math.min(Integer.MAX_VALUE, Math.max(0, detail.reply));
                    loadReplies(detail.aid, "", false);
                    repo.getRelatedVideos(targetBvid, new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
                        @Override
                        public void onSuccess(List<BiliModels.VideoCard> data) {
                            if (isFinishing() || isDestroyed() || gen != loadGen) return;
                            if (relatedAdapter != null) relatedAdapter.setItems(data);
                        }
                        @Override public void onError(String message) {}
                    });
                    if (prefs.isSponsorBlockEnabled() && repo.isSponsorBlockEnabled()) {
                        repo.getSponsorSegments(targetBvid, new BiliRepository.Callback<List<BiliModels.SponsorSegment>>() {
                            @Override public void onSuccess(List<BiliModels.SponsorSegment> data) {
                                if (isFinishing() || isDestroyed() || gen != loadGen) return;
                                controller.setSponsorSegments(data);
                            }
                            @Override public void onError(String message) {}
                        });
                    }
                };
                loadHandler.postDelayed(deferredSecondaryRunnable, 900L);
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed() || gen != loadGen) return;
                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static boolean hasDashTrack(BiliModels.PlayStreamInfo stream, int qn) {
        if (stream == null || stream.dashVideos == null) return false;
        for (BiliModels.DashTrack t : stream.dashVideos) {
            if (t.id == qn) return true;
        }
        return false;
    }

    private void fetchPlayUrl(long cid, long seekMs) {
        final int gen = loadGen;
        BiliRepository.Callback<BiliModels.PlayStreamInfo> cb = new BiliRepository.Callback<BiliModels.PlayStreamInfo>() {
            @Override
            public void onSuccess(BiliModels.PlayStreamInfo stream) {
                if (isFinishing() || isDestroyed() || gen != loadGen) return;
                lastStream = stream;
                int requestedForResolve = pendingUserRequestedQn > 0 ? pendingUserRequestedQn : currentQn;
                int preSelectQn = org.bili.rust.ui.QualitySelectionLogic.resolveEffectiveQn(stream, requestedForResolve, 0);
                stream.quality = preSelectQn;
                controller.playStreamWithAudio(stream, seekMs, currentAudioId);
                BiliModels.DashTrack active = controller.getActiveVideoTrack();
                int activeId = active != null ? active.id : 0;
                int effectiveQn = org.bili.rust.ui.QualitySelectionLogic.resolveEffectiveQn(stream, requestedForResolve, activeId);
                currentQn = effectiveQn;
                stream.quality = effectiveQn;
                String desc = QualitySheetDialog.defaultQnDesc(effectiveQn);
                btnQuality.setText(desc);
                if (activeQualitySheetHandle != null && activeQualitySheetHandle.isShowing()) {
                    activeQualitySheetHandle.syncState(effectiveQn, stream);
                }
                if (pendingUserRequestedQn > 0) {
                    int req = pendingUserRequestedQn;
                    pendingUserRequestedQn = 0;
                    String notice = org.bili.rust.ui.QualitySelectionLogic.buildFallbackNotice(
                            req, effectiveQn, stream, false);
                    if (notice != null) {
                        org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, notice, Toast.LENGTH_LONG).show();
                    } else {
                        org.bili.rust.ui.RoamingRuntimeHelper.persistUserSelectedVodQn(
                                TabletPlayerActivity.this, prefs, isTabletFullscreen, effectiveQn);
                        org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this,
                                "已切换画质: " + desc, Toast.LENGTH_SHORT).show();
                    }
                } else {
                    String spec = controller.getActiveMediaBadge();
                    if (!spec.isEmpty()) {
                        org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "已激活：" + spec, Toast.LENGTH_SHORT).show();
                    }
                }
                if (Math.abs(currentSpeed - 1.0f) > 0.01f) {
                    controller.setSpeed(currentSpeed);
                }
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed() || gen != loadGen) return;
                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, message, Toast.LENGTH_SHORT).show();
            }
        };
        if (currentSeasonId > 0 || currentEpId > 0) {
            repo.getPgcPlayUrl(bvid, cid, currentEpId, currentSeasonId, currentQn, cb);
        } else {
            repo.getPlayUrl(bvid, cid, currentQn, cb);
        }
    }

    private void updateReplySortPills() {
        boolean isHot = (replySortMode == 3);
        if (btnSortHot != null) {
            ((com.google.android.material.chip.Chip) btnSortHot).setChecked(isHot);
            btnSortHot.setTextColor(isHot ? ThemeHelper.brandPink(this) : ThemeHelper.textPrimary(this));
            btnSortHot.setTypeface(null, android.graphics.Typeface.BOLD);
        }
        if (btnSortNew != null) {
            ((com.google.android.material.chip.Chip) btnSortNew).setChecked(!isHot);
            btnSortNew.setTextColor(!isHot ? ThemeHelper.brandPink(this) : ThemeHelper.textPrimary(this));
            btnSortNew.setTypeface(null, android.graphics.Typeface.BOLD);
        }
    }

    private void cancelReplyPager() {
        if (replyPager != null) {
            replyPager.cancel();
            replyPager = null;
        }
    }

    private boolean isLoggedInForComments() {
        BiliModels.AccountSession cur = repo != null ? repo.getSavedSession() : null;
        return cur != null && cur.mid > 0;
    }

    private void loadReplies(long aid, String offset, boolean append) {
        final int gen = loadGen;
        loadingReplies = true;
        replyLoadFailed = false;
        if (!append) cancelReplyPager();
        repo.getReplies(aid, offset, replySortMode, new BiliRepository.Callback<BiliModels.ReplyPage>() {
            @Override
            public void onSuccess(BiliModels.ReplyPage page) {
                if (isFinishing() || isDestroyed() || gen != loadGen) return;
                loadingReplies = false;
                replyLoadFailed = false;
                List<BiliModels.ReplyItem> items = page != null && page.items != null
                        ? page.items : java.util.Collections.emptyList();
                if (append) {
                    replyAdapter.appendItems(items);
                } else {
                    replyAdapter.setItems(items);
                }
                replyNextOffset = page != null && page.nextOffset != null ? page.nextOffset : "";
                replyIsEnd = page == null || page.isEnd || replyNextOffset.isEmpty();
                if (!append) {
                    replyPager = new org.bili.rust.ui.ReplyPager(repo, replyAdapter, aid, replySortMode,
                            replyTotalHint, replyNextOffset, TabletPlayerActivity.this::onReplyPagerState);
                }
                updateCommentsFooter();
                if (!append && openCommentsOnStart && !didAutoScrollComments
                        && liveRoomId <= 0 && rvReplies != null) {
                    didAutoScrollComments = true;
                    showRightTab(0);
                    rvReplies.post(() -> {
                        if (!isFinishing() && !isDestroyed() && rvReplies != null) {
                            rvReplies.scrollToPosition(0);
                        }
                    });
                }
                if (!replyIsEnd) startReplyPagerIfNeeded();
            }
            @Override public void onError(String message) {
                loadingReplies = false;
                if (isFinishing() || isDestroyed()) return;
                replyLoadFailed = true;
                if (!append) {
                    replyIsEnd = true;
                    replyNextOffset = "";
                    replyAdapter.setItems(java.util.Collections.emptyList());
                }
                updateCommentsFooter();
            }
        });
    }

    /** Auto-streams every remaining comment page (expanding a video's comments means all of them). */
    private void startReplyPagerIfNeeded() {
        if (liveRoomId > 0 || currentAid <= 0 || loadingReplies || replyIsEnd) return;
        if (!isLoggedInForComments()) {
            updateCommentsFooter();
            return;
        }
        if (replyPager == null) {
            replyPager = new org.bili.rust.ui.ReplyPager(repo, replyAdapter, currentAid, replySortMode,
                    replyTotalHint, replyNextOffset, this::onReplyPagerState);
            if (replyPager.isDone()) {
                replyIsEnd = true;
                updateCommentsFooter();
                return;
            }
        }
        replyPager.resume();
        updateCommentsFooter();
    }

    private void onReplyPagerState(int loaded, int totalHint, boolean done, boolean paused, boolean error) {
        if (isFinishing() || isDestroyed()) return;
        if (done) replyIsEnd = true;
        updateCommentsFooter();
    }

    private void updateCommentsFooter() {
        if (btnLoadMoreReplies == null) return;
        if (!isLoggedInForComments()) {
            btnLoadMoreReplies.setText("登录后查看完整评论");
            btnLoadMoreReplies.setVisibility(View.VISIBLE);
            return;
        }
        int loaded = replyAdapter != null ? replyAdapter.getRootCount() : 0;
        if (replyLoadFailed && loaded == 0) {
            btnLoadMoreReplies.setText("评论加载失败 · 点击重试");
            btnLoadMoreReplies.setVisibility(View.VISIBLE);
            return;
        }
        String loadedStr = FormatUtils.formatCount(loaded);
        String totalStr = replyTotalHint > 0 ? FormatUtils.formatCount(replyTotalHint) : null;
        boolean done = replyIsEnd || (replyPager != null && replyPager.isDone());
        boolean error = replyPager != null && replyPager.isError();
        boolean paused = replyPager != null && replyPager.isPaused();
        String text;
        if (error) {
            text = "评论载入中断（已载入 " + loadedStr + " 条）· 点击重试";
        } else if (done) {
            text = loaded <= 0 ? "暂无评论" : "已载入全部 " + loadedStr + " 条评论";
        } else if (paused) {
            text = "已载入 " + loadedStr + (totalStr != null ? " / " + totalStr : "") + " 条 · 点击继续载入";
        } else {
            text = "正在载入全部评论 · " + loadedStr + (totalStr != null ? " / " + totalStr : "") + " 条";
        }
        btnLoadMoreReplies.setText(text);
        btnLoadMoreReplies.setVisibility(View.VISIBLE);
    }

    private void onLoadMoreRepliesClicked() {
        if (liveRoomId > 0 || currentAid <= 0) return;
        if (replyLoadFailed) {
            loadReplies(currentAid, "", false);
            return;
        }
        if (!isLoggedInForComments()) {
            org.bili.rust.ui.AuthHubDialog.showTabletAuth(this, ns -> {
                if (ns != null && ns.mid > 0 && currentAid > 0) loadReplies(currentAid, "", false);
            });
            return;
        }
        if (replyPager != null && (replyPager.isPaused() || replyPager.isError())) {
            replyPager.resume();
            updateCommentsFooter();
            return;
        }
        startReplyPagerIfNeeded();
    }

    /** Wires the inline composer docked at the bottom of the comment pane. */
    private void setupReplyComposer() {
        commentComposer = findViewById(R.id.comment_composer);
        etReplyInput = findViewById(R.id.et_reply_input);
        btnReplyEmote = findViewById(R.id.btn_reply_emote);
        btnReplySend = findViewById(R.id.btn_reply_send);
        View btnReplyImage = findViewById(R.id.btn_reply_image);
        if (btnReplyImage != null) {
            btnReplyImage.setOnClickListener(v -> pickReplyImage.launch("image/*"));
        }
        if (etReplyInput != null) {
            etReplyInput.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(android.text.Editable s) {
                    boolean hasText = s != null && s.toString().trim().length() > 0;
                    if (btnReplySend != null) btnReplySend.setVisibility(hasText ? View.VISIBLE : View.GONE);
                    if (replySending && btnReplySend != null) btnReplySend.setVisibility(View.GONE);
                }
            });
        }
        if (btnReplyEmote != null) {
            btnReplyEmote.setOnClickListener(v -> {
                if (etReplyInput == null) return;
                EmotePickerDialog.show(btnReplyEmote, token -> {
                    int rawStart = etReplyInput.getSelectionStart();
                    int rawEnd = etReplyInput.getSelectionEnd();
                    int start = Math.max(0, Math.min(rawStart, rawEnd));
                    int end = Math.max(0, Math.max(rawStart, rawEnd));
                    if (end > etReplyInput.getText().length()) end = etReplyInput.getText().length();
                    if (start > end) start = end;
                    etReplyInput.getText().replace(start, end, token);
                    etReplyInput.requestFocus();
                    etReplyInput.setSelection(Math.min(etReplyInput.getText().length(), start + token.length()));
                });
            });
        }
        if (btnReplySend != null) {
            btnReplySend.setOnClickListener(v -> submitReplyFromComposer());
        }
    }

    /** Focuses the inline composer, optionally as a reply to a specific comment. */
    private void beginReplyTo(BiliModels.ReplyItem target) {
        if (liveRoomId > 0 || currentAid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "当前视频加载完成后即可发表评论", Toast.LENGTH_SHORT).show();
            return;
        }
        BiliModels.AccountSession sess = repo.getSavedSession();
        if (sess == null || sess.mid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "请先登录后发表或回复评论", Toast.LENGTH_SHORT).show();
            org.bili.rust.ui.AuthHubDialog.showTabletAuth(this, ns -> {
                if (ns != null && ns.mid > 0 && currentAid > 0) {
                    loadReplies(currentAid, "", false);
                }
            });
            return;
        }
        replyTarget = target;
        if (etReplyInput != null) {
            etReplyInput.setHint(target != null ? "回复 @" + target.uname : "发一条友善的评论...");
            etReplyInput.requestFocus();
            showSoftKeyboard(etReplyInput);
        }
    }

    private void submitReplyFromComposer() {
        if (replySending || etReplyInput == null) return;
        if (liveRoomId > 0 || currentAid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "当前视频加载完成后即可发表评论", Toast.LENGTH_SHORT).show();
            return;
        }
        final String text = etReplyInput.getText().toString().trim();
        if (text.isEmpty() && pendingReplyImageUri == null) return;
        BiliModels.AccountSession sess = repo.getSavedSession();
        if (sess == null || sess.mid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "请先登录后发表或回复评论", Toast.LENGTH_SHORT).show();
            org.bili.rust.ui.AuthHubDialog.showTabletAuth(this, ns -> {
                if (ns != null && ns.mid > 0 && currentAid > 0) {
                    loadReplies(currentAid, "", false);
                    submitReplyFromComposer();
                }
            });
            return;
        }
        final BiliModels.ReplyItem target = replyTarget;
        long root = target != null ? target.rpid : 0L;
        long parent = target != null ? target.rpid : 0L;
        replySending = true;
        if (btnReplySend != null) {
            btnReplySend.setVisibility(View.GONE);
            btnReplySend.setEnabled(false);
        }
        postReplyWithOptionalImage(text, root, parent, new BiliRepository.Callback<Boolean>() {
            @Override
            public void onSuccess(Boolean data) {
                if (isFinishing() || isDestroyed()) return;
                replySending = false;
                if (btnReplySend != null) btnReplySend.setEnabled(true);
                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this,
                        target != null ? "回复成功" : "评论发布成功", Toast.LENGTH_SHORT).show();
                clearReplyComposer();
                if (!loadingReplies) loadReplies(currentAid, "", false);
            }
            @Override
            public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                replySending = false;
                if (btnReplySend != null) {
                    btnReplySend.setEnabled(true);
                    btnReplySend.setVisibility(View.VISIBLE);
                }
                org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this, "发布失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void clearReplyComposer() {
        replyTarget = null;
        if (etReplyInput != null) {
            etReplyInput.setText("");
            etReplyInput.setHint("发一条友善的评论...");
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(etReplyInput.getWindowToken(), 0);
            etReplyInput.clearFocus();
        }
        if (btnReplySend != null) btnReplySend.setVisibility(View.GONE);
    }

    private void showSoftKeyboard(View target) {
        if (target == null) return;
        target.postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                target.requestFocus();
                imm.showSoftInput(target, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        }, 120L);
    }

    private void applyResponsivePaneLayout() {
        if (rootPane == null || leftPrimaryPane == null || rightSupportPane == null || paneDivider == null) return;
        float d = getResources().getDisplayMetrics().density;
        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        float widthDp = w / d;
        boolean sideBySide = (w >= h) && (widthDp >= 720f);
        int divPx = Math.max(1, Math.round(d));

        if (sideBySide) {
            rootPane.setOrientation(LinearLayout.HORIZONTAL);
            if (liveRoomId > 0) {
                int chatW = Math.round(org.bili.rust.ui.LiveFullscreenLogic.splitChatPaneWidthDp(widthDp) * d);
                leftPrimaryPane.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
                paneDivider.setLayoutParams(new LinearLayout.LayoutParams(divPx, ViewGroup.LayoutParams.MATCH_PARENT));
                rightSupportPane.setLayoutParams(new LinearLayout.LayoutParams(chatW, ViewGroup.LayoutParams.MATCH_PARENT));
            } else {
                leftPrimaryPane.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 65f));
                paneDivider.setLayoutParams(new LinearLayout.LayoutParams(divPx, ViewGroup.LayoutParams.MATCH_PARENT));
                rightSupportPane.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 35f));
            }
        } else {
            rootPane.setOrientation(LinearLayout.VERTICAL);
            leftPrimaryPane.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f));
            paneDivider.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, divPx));
            rightSupportPane.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (liveRoomId > 0) {
            applyLiveLayout();
        } else {
            applyResponsivePaneLayout();
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_SPACE) { controller.togglePlayPause(); return true; }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && liveRoomId <= 0) { controller.seekBy(10_000); return true; }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && liveRoomId <= 0) { controller.seekBy(-10_000); return true; }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            if (am != null) {
                am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                        keyCode == KeyEvent.KEYCODE_DPAD_UP ? android.media.AudioManager.ADJUST_RAISE : android.media.AudioManager.ADJUST_LOWER,
                        android.media.AudioManager.FLAG_SHOW_UI);
                return true;
            }
        }
        if (keyCode == KeyEvent.KEYCODE_M && controller.getPlayer() != null) {
            float vol = controller.getPlayer().getVolume();
            controller.getPlayer().setVolume(vol > 0f ? 0f : 1f);
            org.bili.rust.ui.M3Feedback.snackbar(this, vol > 0f ? "已静音" : "已取消静音", Toast.LENGTH_SHORT).show();
            return true;
        }
        if ((keyCode == KeyEvent.KEYCODE_LEFT_BRACKET || keyCode == KeyEvent.KEYCODE_RIGHT_BRACKET) && liveRoomId <= 0) {
            float[] sp = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f};
            int idx = 2;
            for (int i = 0; i < sp.length; i++) if (Math.abs(sp[i] - currentSpeed) < 0.05f) { idx = i; break; }
            idx = Math.max(0, Math.min(sp.length - 1, idx + (keyCode == KeyEvent.KEYCODE_RIGHT_BRACKET ? 1 : -1)));
            currentSpeed = sp[idx];
            prefs.setSavedSpeed(currentSpeed);
            controller.setSpeed(currentSpeed);
            btnSpeed.setText(currentSpeed + "x");
            org.bili.rust.ui.M3Feedback.snackbar(this, "倍速: " + currentSpeed + "x", Toast.LENGTH_SHORT).show();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_D && liveRoomId <= 0) { btnDanmaku.performClick(); return true; }
        if (keyCode == KeyEvent.KEYCODE_F) { setTabletFullscreen(!isTabletFullscreen); return true; }
        if (keyCode == KeyEvent.KEYCODE_ESCAPE && isTabletFullscreen) { setTabletFullscreen(false); return true; }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        if (gestureOverlay != null && gestureOverlay.isLocked()) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "屏幕已锁定，请先点击右上角锁图标解锁", Toast.LENGTH_SHORT).show();
            return;
        }
        if (liveRoomId > 0
                && org.bili.rust.ui.LiveFullscreenLogic.onBackAction(currentLiveMode())
                == org.bili.rust.ui.LiveFullscreenLogic.BackAction.EXIT_FULLSCREEN) {
            setTabletFullscreen(false);
            return;
        }
        if (isTabletFullscreen) {
            setTabletFullscreen(false);
            return;
        }
        if (replyTarget != null) {
            clearReplyComposer();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) return;
        setIntent(intent);
        switchToIntent(intent);
    }

    private void switchToIntent(Intent intent) {
        if (controller != null && bvid != null && !bvid.isEmpty() && liveRoomId <= 0) {
            long prevPosMs = controller.getCurrentPosition();
            if (prevPosMs > org.bili.rust.ui.PlayerSourceSwitchLogic.MIN_SAVE_PROGRESS_MS) {
                prefs.saveVideoProgress(bvid, prevPosMs);
                if (currentAid > 0 && currentCid > 0) {
                    repo.reportHeartbeat(currentAid, currentCid, prevPosMs / 1000L);
                }
            }
        }
        if (deferredSecondaryRunnable != null) {
            loadHandler.removeCallbacks(deferredSecondaryRunnable);
            deferredSecondaryRunnable = null;
        }
        loadGen++;
        secondaryTriggeredGen = -1;
        cancelReplyPager();
        if (liveDanmakuClient != null) {
            liveDanmakuClient.stop();
            liveDanmakuClient = null;
        }
        if (liveChrome != null) {
            liveChrome.release();
            liveChrome = null;
        }
        FloatingPlayerWindow.dismissActive();
        AudioKeepAliveService.stop(this);
        if (controller != null) {
            controller.stopForSourceSwitch();
        }

        String nextBvid = intent.getStringExtra("bvid");
        long nextLiveId = intent.getLongExtra("live_room_id", 0);
        long nextSeasonId = intent.getLongExtra("season_id", 0L);
        long nextEpId = intent.getLongExtra("ep_id", 0L);
        long nextSeekMs = Math.max(0L, intent.getLongExtra("pos_ms", 0L));
        boolean nextOpenComments = intent.getBooleanExtra("open_comments", false);
        if ((nextBvid == null || nextBvid.isEmpty()) && nextLiveId <= 0) {
            DeepLinkHelper.ParsedTarget deep = DeepLinkHelper.parseIntent(intent);
            if (deep != null && deep.isValid()) {
                nextBvid = deep.bvid;
                nextLiveId = deep.liveRoomId;
                if (deep.startMs > 0) nextSeekMs = deep.startMs;
            }
        }
        String initTitle = intent.getStringExtra("title");
        String initPic = intent.getStringExtra("pic");
        String liveUname = intent.getStringExtra("live_uname");

        org.bili.rust.ui.PlayerSourceSwitchLogic.SessionState prev =
                org.bili.rust.ui.PlayerSourceSwitchLogic.SessionState.empty();
        prev.loadGen = loadGen - 1;
        org.bili.rust.ui.PlayerSourceSwitchLogic.SessionState next =
                org.bili.rust.ui.PlayerSourceSwitchLogic.resetForNewSource(
                        prev, nextBvid, nextLiveId, 0L, nextSeasonId, nextEpId, nextSeekMs,
                        org.bili.rust.ui.RoamingRuntimeHelper.resolveInitialQn(
                                this, prefs, nextLiveId > 0, false, false),
                        initPic, nextOpenComments);

        bvid = next.bvid;
        liveRoomId = next.liveRoomId;
        currentAid = 0;
        currentCid = 0;
        currentSeasonId = next.seasonId;
        currentEpId = next.epId;
        initialSeekMs = next.initialSeekMs;
        currentQn = next.currentQn;
        pendingUserRequestedQn = 0;
        currentAudioId = 0;
        lastStream = null;
        lastLiveStream = null;
        videoPages = null;
        pgcSeasonTitle = "";
        pgcEpisodes = null;
        currentPgcIndex = -1;
        currentOwnerMid = 0;
        currentOwnerName = "";
        currentOwnerFace = "";
        currentCoverUrl = next.coverUrl;
        isLiked = false;
        isFollowingUp = false;
        replyNextOffset = "";
        replyIsEnd = true;
        loadingReplies = false;
        replyLoadFailed = false;
        replyTotalHint = 0;
        openCommentsOnStart = next.openCommentsOnStart;
        didAutoScrollComments = false;
        isPortraitLive = false;
        liveVoiceRoom = false;
        liveCoStreamFlag = false;
        liveCoStream = false;
        liveParticipants = java.util.Collections.emptyList();
        liveFullApplied = false;
        liveLandscapeChatOpen = false;
        liveAspect = 0f;
        activeSubtitleLan = "";
        activeSubtitleLabel = "关";
        activeSubtitleCues.clear();
        subtitleListResp = null;

        if (danmakuView != null) {
            danmakuView.setLiveMode(liveRoomId > 0);
            danmakuView.setDanmakuList(null);
        }
        if (heatmapView != null) {
            heatmapView.setDanmakuData(null, 0L);
            heatmapView.setVisibility(View.GONE);
        }
        if (miniProgressBar != null) {
            miniProgressBar.setProgress(0);
            miniProgressBar.setVisibility(liveRoomId > 0 ? View.GONE : View.VISIBLE);
        }
        if (relatedAdapter != null) relatedAdapter.setItems(java.util.Collections.emptyList());
        if (replyAdapter != null) replyAdapter.setItems(java.util.Collections.emptyList());
        if (tvTitle != null) tvTitle.setText(initTitle != null ? initTitle : (liveRoomId > 0 ? "直播间 " + liveRoomId : bvid));
        if (tvStats != null) tvStats.setText("");
        if (tvDesc != null) tvDesc.setText("");
        if (btnQuality != null) btnQuality.setText(liveRoomId > 0 ? "原画" : QualitySheetDialog.defaultQnDesc(currentQn));
        if (btnBgAudio != null) {
            btnBgAudio.setText(liveRoomId > 0
                    ? (bgAudioEnabled ? "听直播: 开" : "听直播")
                    : (bgAudioEnabled ? "听视频: 开" : "听视频"));
        }
        if (ivUpAvatar != null) ivUpAvatar.setImageDrawable(null);
        if (tvUpName != null) tvUpName.setText("");
        updateFollowButtonUi();
        refreshEpisodeUi();

        int[] vodOnly = {R.id.btn_like, R.id.btn_coin, R.id.btn_fav, R.id.btn_cast, R.id.btn_jump_time, R.id.btn_speed};
        for (int id : vodOnly) {
            View v = findViewById(id);
            if (v != null) v.setVisibility(liveRoomId > 0 ? View.GONE : View.VISIBLE);
        }
        if (liveRoomId > 0) {
            if (tabReplies != null) tabReplies.setText("直播互动");
            if (tabRelated != null) tabRelated.setVisibility(View.GONE);
            if (tabInfo != null) tabInfo.setText("主播简介");
            if (liveChatAdapter == null) liveChatAdapter = new org.bili.rust.ui.LiveChatAdapter();
            if (rvLiveChat != null && rvLiveChat.getAdapter() == null) {
                LinearLayoutManager lm = new LinearLayoutManager(this);
                lm.setStackFromEnd(true);
                rvLiveChat.setItemAnimator(null);
                rvLiveChat.setLayoutManager(lm);
                rvLiveChat.setAdapter(liveChatAdapter);
            }
            setupLiveDanmakuInput();
            liveChrome = org.bili.rust.ui.LiveRoomChrome.attach(this, tabletPlayerContainer,
                    liveChatPane, (android.widget.EditText) findViewById(R.id.et_live_danmaku_input), new org.bili.rust.ui.LiveRoomChrome.Callbacks() {
                        @Override public void onBack() { onBackPressed(); }
                        @Override public void onFollow() { toggleFollowUp(); }
                        @Override public void onToggleDanmaku() { btnDanmaku.performClick(); }
                        @Override public void onMiniWindow() { launchMiniWindow(); }
                        @Override public void onFullscreen() { setTabletFullscreen(!isTabletFullscreen); }
                    }, liveRoomId);
            applyLiveLayout();
        } else {
            if (tabReplies != null) tabReplies.setText("评论");
            if (tabRelated != null) tabRelated.setVisibility(View.VISIBLE);
            if (tabInfo != null) tabInfo.setText("简介");
            applyResponsivePaneLayout();
        }
        showRightTab(0);

        if (controller != null) {
            controller.setDiagnosticVideoTag(bvid, liveRoomId);
        }
        org.bili.rust.player.PlaybackDiagnostics.logLifecycle(
                "tablet", "switch",
                org.bili.rust.player.PlaybackDiagnostics.sanitizeVideoTag(bvid, liveRoomId),
                System.identityHashCode(this));

        if (liveRoomId > 0) loadLive(liveUname);
        else if (!bvid.isEmpty()) loadVideo();
    }

    @Override
    protected void onStart() {
        super.onStart();
        org.bili.rust.ui.ImageLoader.setPlaybackActive(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (controller != null) {
            if (FloatingPlayerWindow.isShowing()) {
                FloatingPlayerWindow.dismissActive();
                controller.reattachMainPlayerView();
            }
            if (controller.isAudioOnlyMode()) {
                controller.setAudioOnlyMode(false);
            }
        }
        AudioKeepAliveService.stop(this);
    }

    @Override
    protected void onStop() {
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        org.bili.rust.ui.ImageLoader.setPlaybackActive(false);
        super.onStop();
        if (controller == null) return;
        boolean inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode();
        if (inPip || FloatingPlayerWindow.isShowing()) return;
        if (bgAudioEnabled && controller.isPlaying()) {
            org.bili.rust.player.PlaybackDiagnostics.logLifecycle(
                    "tablet", "stop_bgaudio",
                    org.bili.rust.player.PlaybackDiagnostics.sanitizeVideoTag(bvid, liveRoomId),
                    System.identityHashCode(this));
            controller.setAudioOnlyMode(true);
            AudioKeepAliveService.start(this, tvTitle.getText().toString(), "听视频模式 · 省电纯音频",
                    controller, TabletPlayerActivity.class);
        } else {
            org.bili.rust.player.PlaybackDiagnostics.logLifecycle(
                    "tablet", "stop_pause",
                    org.bili.rust.player.PlaybackDiagnostics.sanitizeVideoTag(bvid, liveRoomId),
                    System.identityHashCode(this));
            if (bvid != null && !bvid.isEmpty()) {
                long posMs = controller.getCurrentPosition();
                prefs.saveVideoProgress(bvid, posMs);
                if (currentAid > 0 && currentCid > 0 && posMs > 3000L) {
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
                "tablet", "destroy",
                org.bili.rust.player.PlaybackDiagnostics.sanitizeVideoTag(bvid, liveRoomId),
                System.identityHashCode(this));
        if (deferredSecondaryRunnable != null) {
            loadHandler.removeCallbacks(deferredSecondaryRunnable);
            deferredSecondaryRunnable = null;
        }
        cancelReplyPager();
        if (actionBarScrollListener != null) {
            View actionScroll = findViewById(R.id.action_bar_scroll);
            if (actionScroll != null) {
                actionScroll.getViewTreeObserver().removeOnScrollChangedListener(actionBarScrollListener);
            }
            actionBarScrollListener = null;
        }
        if (liveDanmakuClient != null) {
            liveDanmakuClient.stop();
            liveDanmakuClient = null;
        }
        if (liveChrome != null) {
            liveChrome.release();
            liveChrome = null;
        }
        if (sleepRunnable != null) {
            sleepHandler.removeCallbacks(sleepRunnable);
            sleepRunnable = null;
        }
        FloatingPlayerWindow.dismissActive();
        AudioKeepAliveService.stop(this);
        if (controller != null) controller.release();
        super.onDestroy();
    }

    private void loadDmMask(long cid) {
        if (danmakuView == null || bvid == null || bvid.isEmpty() || cid <= 0) return;
        final int gen = loadGen;
        repo.getDmMask(bvid, cid, new BiliRepository.Callback<BiliModels.DmMaskInfo>() {
            @Override public void onSuccess(BiliModels.DmMaskInfo info) {
                if (isFinishing() || isDestroyed() || gen != loadGen) return;
                danmakuView.setMaskSource(repo, info, prefs.isDmMaskEnabled());
            }
            @Override public void onError(String message) {}
        });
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

    private void loadSubtitlesForCid(long cid) {
        if (liveRoomId > 0 || bvid == null || bvid.isEmpty() || cid <= 0) return;
        final int gen = loadGen;
        activeSubtitleLan = "";
        activeSubtitleLabel = "关";
        activeSubtitleCues.clear();
        subtitleListResp = null;
        if (controller != null) controller.setSubtitleCues(null, false);
        repo.getSubtitleList(bvid, cid, new BiliRepository.Callback<BiliModels.SubtitleListResponse>() {
            @Override public void onSuccess(BiliModels.SubtitleListResponse resp) {
                if (isFinishing() || isDestroyed() || gen != loadGen || cid != currentCid) return;
                subtitleListResp = resp;
                BiliModels.SubtitleTrack auto = org.bili.rust.ui.SubtitleSheetHelper.pickAutoTrack(resp, prefs);
                if (auto != null) {
                    selectSubtitleTrack(auto, true);
                }
            }
            @Override public void onError(String message) {}
        });
    }

    private void selectSubtitleTrack(BiliModels.SubtitleTrack track, boolean silent) {
        if (track == null) return;
        repo.fetchSubtitleCues(track.subtitleUrl, track.isConvertedZhCn,
                new BiliRepository.Callback<List<BiliModels.SubtitleCue>>() {
                    @Override public void onSuccess(List<BiliModels.SubtitleCue> cues) {
                        if (isFinishing() || isDestroyed()) return;
                        activeSubtitleLan = track.lan != null ? track.lan : "";
                        activeSubtitleLabel = org.bili.rust.ui.SubtitleSheetHelper.formatTrackLabel(track);
                        activeSubtitleCues.clear();
                        if (cues != null) activeSubtitleCues.addAll(cues);
                        if (controller != null) {
                            controller.setSubtitleStyle(buildSubtitleStyle());
                            controller.setSubtitleCues(activeSubtitleCues, !activeSubtitleCues.isEmpty());
                        }
                        if (!silent) {
                            org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this,
                                    "已加载字幕：" + activeSubtitleLabel + "（" + activeSubtitleCues.size() + " 条）",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                    @Override public void onError(String message) {
                        if (!isFinishing() && !isDestroyed() && !silent) {
                            org.bili.rust.ui.M3Feedback.snackbar(TabletPlayerActivity.this,
                                    "字幕加载失败：" + message, Toast.LENGTH_SHORT).show();
                        }
                    }
                });
    }

    private void openSubtitlePicker() {
        org.bili.rust.ui.SubtitleSheetHelper.showTrackDialog(
                this,
                subtitleListResp,
                activeSubtitleLan,
                activeSubtitleCues,
                tvTitle != null ? tvTitle.getText().toString() : bvid,
                prefs,
                repo,
                false,
                new org.bili.rust.ui.SubtitleSheetHelper.OnTrackSelected() {
                    @Override public void onSelectOff() {
                        activeSubtitleLan = "";
                        activeSubtitleLabel = "关";
                        activeSubtitleCues.clear();
                        if (controller != null) controller.setSubtitleCues(null, false);
                    }
                    @Override public void onSelectTrack(BiliModels.SubtitleTrack track) {
                        selectSubtitleTrack(track, false);
                    }
                    @Override public void onImportCues(List<BiliModels.SubtitleCue> cues, String label) {
                        activeSubtitleLan = "local-import";
                        activeSubtitleLabel = label;
                        activeSubtitleCues.clear();
                        if (cues != null) activeSubtitleCues.addAll(cues);
                        if (controller != null) {
                            controller.setSubtitleStyle(buildSubtitleStyle());
                            controller.setSubtitleCues(activeSubtitleCues, true);
                        }
                    }
                });
    }

    @Override
    public void finish() {
        super.finish();
        org.bili.rust.ui.MotionHelper.finishWithSlide(this);
    }
}

package org.bili.rust.player;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.MergingMediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.ui.PlayerView;

import org.bili.rust.bridge.BiliModels;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shared Media3 ExoPlayer controller featuring:
 * - Multi-SoC hardware decode optimization (Qualcomm / MediaTek / Unisoc / Kirin / Exynos / TV boxes)
 * - Automatic decoder fallback & AVC stream recovery on playback error
 * - True Audio-Only ("Listen to Video") mode that disables video track parsing in background
 * - Seamless surface re-attachment for Floating Mini-Player Window
 */
public final class BiliPlayerController {
    public interface Listener {
        void onSponsorSkipped(BiliModels.SponsorSegment segment);
        void onPositionTick(long posMs, long durationMs, boolean isPlaying);
        default void onDanmakuSegmentNeeded(int segmentIndex) {}
        default void onVideoSizeChanged(int width, int height, boolean isPortrait) {}
        default void onPlaybackError(String message) {}
        default void onFirstFrameRendered() {}
        default void onPlaybackEnded() {}
        default void onStallRecovery(String actionCode, int newQn, String userMessage) {}
    }

    public interface QualityFallbackListener {
        void onQualityFallback(int requestedQn, int actualQn, String reason);
    }

    private static final long DANMAKU_SEGMENT_MS = 360_000L;
    private static final Object ACTIVE_LOCK = new Object();
    private static java.lang.ref.WeakReference<BiliPlayerController> activeControllerRef =
            new java.lang.ref.WeakReference<>(null);

    private final Context appContext;
    private final ExoPlayer player;
    private final DefaultTrackSelector trackSelector;
    private final PlaybackBufferConfig bufferConfig;
    private final FastFailoverLoadErrorHandlingPolicy errorHandlingPolicy =
            new FastFailoverLoadErrorHandlingPolicy();
    private final DefaultHttpDataSource.Factory httpDataSourceFactory = new DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(PlaybackBufferConfig.CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(PlaybackBufferConfig.READ_TIMEOUT_MS);
    private int activeFilterTier = 0; // 0=none 1=CAS 2=FSR1 3=NIS 4=SGSR1
    // Auto-tier calibration climb state (mode -1 only).
    private boolean autoCalibrating = false;
    private int autoCeilingTier = 1;
    private String autoReason = "";
    private int lastSourceW = 0;
    private int lastSourceH = 0;
    private boolean lastIsHdr = false;
    private String activeMediaBadge = "";
    private final PlayerView playerView;
    private final DanmakuOverlayView danmakuView;
    private SubtitleOverlayView subtitleView;
    private List<BiliModels.SubtitleCue> activeSubtitleCues = new ArrayList<>();
    private boolean subtitleEnabled = false;
    private SubtitleOverlayView.Style subtitleStyle = new SubtitleOverlayView.Style();
    private boolean trialVipQualityEnabled = false;
    private Runnable trialRenewalListener;
    private long lastTrialRenewalMs = 0L;
    private int consecutiveStreamRenewals = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<BiliModels.SponsorSegment> sponsorSegments = new ArrayList<>();
    private final Set<String> skippedSponsorIds = new HashSet<>();
    private final Set<Integer> requestedDanmakuSegments = new HashSet<>();
    private boolean sponsorBlockEnabled = true;
    private boolean releaseAudioFocusOnPause = false;
    private boolean preferLosslessAudio = false;
    private boolean clearUnavailableAudio = false;
    private boolean liveMode = false;
    private boolean audioOnlyMode = false;
    private boolean forceAvcFallback = false;
    private volatile boolean released = false;
    private BiliModels.PlayStreamInfo lastStream;
    private BiliModels.DashTrack activeVideoTrack;
    private QualityFallbackListener qualityFallbackListener;
    private int lastPreferredAudioId = 0;
    private int dashBackupIndex = 0;
    private boolean triedDurlFallback = false;
    private final List<String> liveCandidateUrls = new ArrayList<>();
    private int liveUrlIndex = 0;
    private BiliModels.LiveStreamInfo currentLiveStream;
    private long lastStatusDispatchMs = 0;
    private Listener listener;
    private int lastVideoSizeW = 0;
    private int lastVideoSizeH = 0;
    private String diagnosticVideoTag = "none";
    private long playStartElapsedMs = 0L;
    private boolean firstFrameLoggedForStream = false;
    private boolean hasStartedPlayback = false;
    private long bufferingStartElapsedMs = 0L;
    private int bufferingCount = 0;
    private long totalBufferingMs = 0L;
    private long stablePlayingStartElapsedMs = 0L;
    private long lastStallRecoveryElapsedMs = 0L;
    private int stallRecoveryAttempts = 0;

    /**
     * Resolves the displayed video size (rotation applied) and notifies the listener whenever it
     * changes. Reads the player video size first and falls back to the selected video track format,
     * so vertical streams are still detected on devices/pipelines that never deliver
     * Player.Listener.onVideoSizeChanged.
     */
    private void dispatchVideoSizeIfChanged() {
        if (released || listener == null) return;
        int codedW = 0;
        int codedH = 0;
        int rotation = 0;
        try {
            androidx.media3.common.VideoSize vs = player.getVideoSize();
            if (vs != null && vs.width > 0 && vs.height > 0) {
                codedW = vs.width;
                codedH = vs.height;
                rotation = vs.unappliedRotationDegrees;
            }
        } catch (Throwable ignored) {}
        if (codedW <= 0 || codedH <= 0) {
            try {
                androidx.media3.common.Tracks tracks = player.getCurrentTracks();
                for (androidx.media3.common.Tracks.Group group : tracks.getGroups()) {
                    if (group.getType() != C.TRACK_TYPE_VIDEO || group.length == 0) continue;
                    androidx.media3.common.Format format = group.getTrackFormat(0);
                    if (format != null && format.width > 0 && format.height > 0) {
                        codedW = format.width;
                        codedH = format.height;
                        rotation = format.rotationDegrees;
                        break;
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (codedW <= 0 || codedH <= 0) return;
        boolean rotated = (rotation % 180) != 0;
        int displayWidth = rotated ? codedH : codedW;
        int displayHeight = rotated ? codedW : codedH;
        if (displayWidth == lastVideoSizeW && displayHeight == lastVideoSizeH) return;
        lastVideoSizeW = displayWidth;
        lastVideoSizeH = displayHeight;
        listener.onVideoSizeChanged(displayWidth, displayHeight, displayHeight > displayWidth);
    }

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (released) return;
            dispatchVideoSizeIfChanged();
            long pos = player.getCurrentPosition();
            long dur = Math.max(0, player.getDuration());
            boolean playing = player.isPlaying();
            checkAutoTierClimb(playing);
            if (!liveMode && !audioOnlyMode) {
                if (danmakuView != null) {
                    float spd = player.getPlaybackParameters().speed;
                    danmakuView.syncClock(pos, playing, spd);
                }
                if (subtitleView != null) {
                    subtitleView.updatePosition(pos);
                }
                checkSponsorSkip(pos);

                int segIdx = (int) (Math.max(0, pos) / DANMAKU_SEGMENT_MS) + 1;
                if (listener != null && requestedDanmakuSegments.add(segIdx)) {
                    listener.onDanmakuSegmentNeeded(segIdx);
                }
            }

            long now = android.os.SystemClock.elapsedRealtime();
            if (playing) {
                if (stablePlayingStartElapsedMs == 0L) {
                    stablePlayingStartElapsedMs = now;
                } else if (stallRecoveryAttempts > 0
                        && StallRecoveryPolicy.shouldResetAttempts(true, now - stablePlayingStartElapsedMs)) {
                    stallRecoveryAttempts = 0;
                    PlaybackDiagnostics.logRecovery(
                            diagnosticVideoTag, "reset_attempts",
                            currentActiveQn(), currentActiveQn(), dashBackupIndex, 0, "stable_playback");
                }
            } else {
                stablePlayingStartElapsedMs = 0L;
                if (player.getPlaybackState() == Player.STATE_BUFFERING && player.getPlayWhenReady()) {
                    if (bufferingStartElapsedMs == 0L) {
                        bufferingStartElapsedMs = now;
                    }
                    long stallMs = now - bufferingStartElapsedMs;
                    long sinceLast = lastStallRecoveryElapsedMs > 0L
                            ? (now - lastStallRecoveryElapsedMs) : Long.MAX_VALUE;
                    if (StallRecoveryPolicy.isStallTimedOut(hasStartedPlayback, stallMs, sinceLast)) {
                        attemptStallRecovery(now, stallMs);
                    }
                }
            }

            if (listener != null && (now - lastStatusDispatchMs >= 220)) {
                lastStatusDispatchMs = now;
                listener.onPositionTick(pos, dur, playing);
            }
            if (playing) {
                handler.postDelayed(this, audioOnlyMode ? 250 : 120);
            } else if (player.getPlaybackState() == Player.STATE_BUFFERING) {
                handler.postDelayed(this, 400);
            }
        }
    };

    @OptIn(markerClass = UnstableApi.class)
    public BiliPlayerController(Context context, PlayerView playerView, DanmakuOverlayView danmakuView) {
        this.appContext = context.getApplicationContext();
        this.playerView = playerView;
        this.danmakuView = danmakuView;
        this.trackSelector = new DefaultTrackSelector(context);
        // Enable multi-channel Dolby Atmos (E-AC-3 JOC) / Hi-Res FLAC / HDR10 / Dolby Vision track flexibility
        this.trackSelector.setParameters(
                this.trackSelector.buildUponParameters()
                        .setAllowAudioMixedMimeTypeAdaptiveness(true)
                        .setAllowAudioMixedChannelCountAdaptiveness(true)
                        .setAllowVideoMixedMimeTypeAdaptiveness(true)
                        .setExceedAudioConstraintsIfNecessary(true)
                        .build()
        );
        AudioAttributes audioAttrs = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_AUTO)
                .build();
        this.bufferConfig = PlaybackBufferConfig.forDevice(detectLowRamDevice());
        this.player = new ExoPlayer.Builder(context, HardwareCodecOptimizer.buildRenderersFactory(context))
                .setTrackSelector(trackSelector)
                .setLoadControl(this.bufferConfig.buildLoadControl())
                .setAudioAttributes(audioAttrs, true)
                .setHandleAudioBecomingNoisy(true)
                .build();
        PlaybackDiagnostics.logLoadControl(this.bufferConfig);
        PlaybackDiagnostics.logLifecycle("controller", "create", diagnosticVideoTag, System.identityHashCode(this));
        // Zero-ghosting seamless VSync frame-rate matching (eliminates 24/30fps pulldown judder on 60/120Hz screens)
        try {
            this.player.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS);
        } catch (Throwable ignored) {}
        if (playerView != null) {
            playerView.setPlayer(this.player);
            playerView.setControllerAutoShow(false);
            playerView.setControllerShowTimeoutMs(3000);
            playerView.setControllerHideOnTouch(true);
            playerView.hideController();
        }
        this.player.addListener(new Player.Listener() {
            @Override
            public void onRenderedFirstFrame() {
                if (released) return;
                if (!firstFrameLoggedForStream) {
                    firstFrameLoggedForStream = true;
                    long startupMs = playStartElapsedMs > 0L
                            ? (android.os.SystemClock.elapsedRealtime() - playStartElapsedMs) : 0L;
                    PlaybackDiagnostics.logFirstFrame(
                            diagnosticVideoTag, startupMs, currentActiveQn(), dashBackupIndex);
                }
                if (listener != null) listener.onFirstFrameRendered();
            }

            @Override
            public void onVideoSizeChanged(androidx.media3.common.VideoSize videoSize) {
                if (released) return;
                dispatchVideoSizeIfChanged();
            }

            @Override
            public void onTracksChanged(androidx.media3.common.Tracks tracks) {
                if (released) return;
                dispatchVideoSizeIfChanged();
            }

            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (released) return;
                dispatchVideoSizeIfChanged();
                long now = android.os.SystemClock.elapsedRealtime();
                if (playbackState == Player.STATE_BUFFERING) {
                    if (bufferingStartElapsedMs == 0L) {
                        bufferingStartElapsedMs = now;
                        bufferingCount++;
                    }
                    stablePlayingStartElapsedMs = 0L;
                    startTicking();
                } else if (playbackState == Player.STATE_READY) {
                    consecutiveStreamRenewals = 0;
                    hasStartedPlayback = true;
                    if (bufferingStartElapsedMs > 0L) {
                        long dur = Math.max(0L, now - bufferingStartElapsedMs);
                        totalBufferingMs += dur;
                        PlaybackDiagnostics.logBufferingSummary(
                                diagnosticVideoTag, bufferingCount, totalBufferingMs, dur);
                        bufferingStartElapsedMs = 0L;
                    }
                    startTicking();
                } else if (playbackState == Player.STATE_ENDED) {
                    bufferingStartElapsedMs = 0L;
                    if (tryTriggerTrialRenewal(player.getCurrentPosition(), Math.max(0L, player.getDuration()))) {
                        return;
                    }
                    if (releaseAudioFocusOnPause) {
                        abandonSystemAudioFocus();
                    }
                    if (listener != null) listener.onPlaybackEnded();
                }
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                if (released) return;
                if (releaseAudioFocusOnPause && !isPlaying) {
                    abandonSystemAudioFocus();
                }
                startTicking();
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                if (released) return;
                String errName = error != null ? error.getErrorCodeName() : "UNKNOWN";
                int errCode = error != null ? error.errorCode : 0;
                if (liveMode && currentLiveStream != null) {
                    if (liveUrlIndex + 1 < liveCandidateUrls.size()) {
                        liveUrlIndex++;
                        PlaybackDiagnostics.logError(
                                diagnosticVideoTag, errCode, errName, liveUrlIndex, "live_switch_backup");
                        prepareLiveUrl(liveCandidateUrls.get(liveUrlIndex), currentLiveStream);
                        return;
                    }
                    PlaybackDiagnostics.logError(
                            diagnosticVideoTag, errCode, errName, liveUrlIndex, "live_failed");
                    if (listener != null) {
                        listener.onPlaybackError("直播流加载失败 (" + errName + ")");
                    }
                    return;
                }
                if (!liveMode && lastStream != null) {
                    long resumePos = Math.max(0, player.getCurrentPosition());
                    if (isHttpForbiddenOrGone(error)
                            && tryTriggerTrialRenewal(resumePos, Math.max(0L, player.getDuration()))) {
                        PlaybackDiagnostics.logError(
                                diagnosticVideoTag, errCode, errName, dashBackupIndex, "stream_renewal");
                        return;
                    }
                    // 1. Try DASH backup URLs for current video/audio track first
                    BiliModels.DashTrack currentVideo = HardwareCodecOptimizer.selectOptimalVideoTrack(
                            lastStream.dashVideos, lastStream.quality, forceAvcFallback);
                    BiliModels.DashTrack currentAudio = (lastStream.dashAudios != null && !lastStream.dashAudios.isEmpty())
                            ? pickBestAudio(appContext, lastStream.dashAudios, lastPreferredAudioId,
                                    preferLosslessAudio, clearUnavailableAudio)
                            : null;
                    int maxBackups = computeMaxBackups(currentVideo, currentAudio);
                    if (dashBackupIndex < maxBackups) {
                        dashBackupIndex++;
                        PlaybackDiagnostics.logError(
                                diagnosticVideoTag, errCode, errName, dashBackupIndex, "dash_switch_backup");
                        playStreamInternal(lastStream, resumePos, lastPreferredAudioId, true);
                        return;
                    }
                    // 2. Hardware decoder error recovery: fall back to AVC/H.264 stream
                    if (!forceAvcFallback) {
                        forceAvcFallback = true;
                        dashBackupIndex = 0;
                        PlaybackDiagnostics.logError(
                                diagnosticVideoTag, errCode, errName, dashBackupIndex, "avc_fallback");
                        playStreamInternal(lastStream, resumePos, lastPreferredAudioId, true);
                        return;
                    }
                    // 3. Final fallback to MP4/FLV durlFallback if available
                    if (!triedDurlFallback && lastStream.durlFallback != null && !lastStream.durlFallback.isEmpty()) {
                        triedDurlFallback = true;
                        PlaybackDiagnostics.logError(
                                diagnosticVideoTag, errCode, errName, dashBackupIndex, "durl_fallback");
                        playDurlFallback(lastStream, resumePos);
                        return;
                    }
                }
                PlaybackDiagnostics.logError(
                        diagnosticVideoTag, errCode, errName, dashBackupIndex, "vod_failed");
                if (listener != null) {
                    listener.onPlaybackError("视频播放失败，请尝试切换画质或重试 (" + errName + ")");
                }
            }
        });
    }

    public ExoPlayer getPlayer() {
        return player;
    }

    /**
     * Re-binds the ExoPlayer output back to the main PlayerView after returning from Floating Window.
     */
    public void reattachMainPlayerView() {
        if (released) return;
        if (playerView != null) {
            playerView.setPlayer(null);
            playerView.setPlayer(player);
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    public void setAudioOnlyMode(boolean enabled) {
        if (released || this.audioOnlyMode == enabled) return;
        this.audioOnlyMode = enabled;
        trackSelector.setParameters(
                trackSelector.buildUponParameters()
                        .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, enabled)
                        .build()
        );
    }

    public boolean isAudioOnlyMode() {
        return audioOnlyMode;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setQualityFallbackListener(QualityFallbackListener listener) {
        this.qualityFallbackListener = listener;
    }

    public BiliModels.DashTrack getActiveVideoTrack() {
        return activeVideoTrack;
    }

    public void setSponsorBlockEnabled(boolean enabled) {
        this.sponsorBlockEnabled = enabled;
    }

    public void setReleaseAudioFocusOnPause(boolean enabled) {
        this.releaseAudioFocusOnPause = enabled;
    }

    public void setPreferLosslessAudio(boolean enabled) {
        this.preferLosslessAudio = enabled;
    }

    public void setClearUnavailableAudio(boolean enabled) {
        this.clearUnavailableAudio = enabled;
    }

    private void abandonSystemAudioFocus() {
        try {
            android.media.AudioManager am = (android.media.AudioManager)
                    appContext.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                am.abandonAudioFocus(null);
            }
        } catch (Throwable ignored) {}
    }

    public void resetDanmakuSegments() {
        requestedDanmakuSegments.clear();
        requestedDanmakuSegments.add(1);
    }

    public void setSponsorSegments(List<BiliModels.SponsorSegment> segments) {
        sponsorSegments.clear();
        skippedSponsorIds.clear();
        if (segments != null) {
            sponsorSegments.addAll(segments);
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    public void playStream(BiliModels.PlayStreamInfo stream, long seekMs) {
        playStreamWithAudio(stream, seekMs, 0);
    }

    @OptIn(markerClass = UnstableApi.class)
    public void playStreamWithAudio(BiliModels.PlayStreamInfo stream, long seekMs, int preferredAudioId) {
        if (released || stream == null) return;
        claimActivePlayback();
        this.forceAvcFallback = false;
        this.dashBackupIndex = 0;
        this.triedDurlFallback = false;
        resetTelemetryForNewStream();
        playStreamInternal(stream, seekMs, preferredAudioId, false);
    }

    @OptIn(markerClass = UnstableApi.class)
    private void playStreamInternal(BiliModels.PlayStreamInfo stream, long seekMs, int preferredAudioId, boolean isRetry) {
        if (released || stream == null) return;
        this.liveMode = false;
        this.lastStream = stream;
        this.lastPreferredAudioId = preferredAudioId;
        this.currentLiveStream = null;
        this.liveCandidateUrls.clear();
        this.liveUrlIndex = 0;

        Map<String, String> headers = new HashMap<>();
        headers.put("Referer", stream.referer != null ? stream.referer : "https://www.bilibili.com/");
        headers.put("User-Agent", stream.userAgent != null ? stream.userAgent : "Mozilla/5.0");

        httpDataSourceFactory.setDefaultRequestProperties(headers);
        DefaultHttpDataSource.Factory dsFactory = httpDataSourceFactory;

        MediaSource source = null;
        boolean isHdr10OrDv = false;
        BiliModels.DashTrack chosenVideo = null;
        BiliModels.DashTrack chosenAudio = null;
        int requestedQnBeforeSelect = stream.requestedQn > 0 ? stream.requestedQn : stream.quality;
        if (!stream.dashVideos.isEmpty()) {
            BiliModels.DashTrack bestVideo = HardwareCodecOptimizer.selectOptimalVideoTrack(
                    stream.dashVideos, stream.quality, forceAvcFallback);
            if (bestVideo != null) {
                chosenVideo = bestVideo;
                isHdr10OrDv = HdrDolbyEngine.isHdrOr10BitTrack(bestVideo, stream.quality);
                String videoUrl = pickTrackUrl(bestVideo, dashBackupIndex);
                MediaSource videoSrc = new ProgressiveMediaSource.Factory(dsFactory)
                        .setLoadErrorHandlingPolicy(errorHandlingPolicy)
                        .createMediaSource(MediaItem.fromUri(Uri.parse(videoUrl)));

                if (!stream.dashAudios.isEmpty()) {
                    BiliModels.DashTrack bestAudio = pickBestAudio(appContext, stream.dashAudios,
                            preferredAudioId, preferLosslessAudio, clearUnavailableAudio);
                    chosenAudio = bestAudio;
                    String audioUrl = pickTrackUrl(bestAudio, dashBackupIndex);
                    MediaSource audioSrc = new ProgressiveMediaSource.Factory(dsFactory)
                            .setLoadErrorHandlingPolicy(errorHandlingPolicy)
                            .createMediaSource(MediaItem.fromUri(Uri.parse(audioUrl)));
                    source = new MergingMediaSource(videoSrc, audioSrc);
                } else {
                    source = videoSrc;
                }
            }
        } else if (stream.durlFallback != null && !stream.durlFallback.isEmpty()) {
            triedDurlFallback = true;
            source = new ProgressiveMediaSource.Factory(dsFactory)
                    .setLoadErrorHandlingPolicy(errorHandlingPolicy)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(stream.durlFallback)));
        }

        this.activeVideoTrack = chosenVideo;
        String diagReason = forceAvcFallback && chosenVideo != null && chosenVideo.id < requestedQnBeforeSelect
                ? "decoder_avc_fallback" : "";
        QualityDiagnostics.logStreamSelection(stream, chosenVideo, forceAvcFallback, diagReason);
        if (forceAvcFallback && chosenVideo != null && chosenVideo.id < requestedQnBeforeSelect
                && qualityFallbackListener != null) {
            qualityFallbackListener.onQualityFallback(requestedQnBeforeSelect, chosenVideo.id, "decoder_avc_fallback");
        }

        // Quality filter tiers for SDR: CAS sharpening (restored in 6de0ae4)
        // and FSR1 spatial upscale (EASU+RCAS). The effect pipeline was
        // dropped in 6aa0a5f because Media3 1.4.1 suppresses video-size
        // reporting; portrait layout now also resolves size from the
        // selected track format + tick polling (dispatchVideoSizeIfChanged)
        // and Rust stream dimensions, so effects no longer break vertical
        // detection. HDR/Dolby/10-bit always bypasses untouched.
        // Audio path is untouched: no loudness/compression processing.
        applyQualityFilter(isHdr10OrDv, chosenVideo);

        this.activeMediaBadge = HdrDolbyEngine.describeTrackSpec(chosenVideo, chosenAudio, stream.quality);
        applyControllerMode(false);
        if (!isRetry) {
            consecutiveStreamRenewals = 0;
            if (playerView != null) {
                playerView.hideController();
            }
        }

        if (source != null) {
            player.setMediaSource(source);
            player.prepare();
            if (seekMs > 0) {
                player.seekTo(seekMs);
            }
            player.setPlayWhenReady(true);
            startTicking();
        } else if (listener != null) {
            listener.onPlaybackError("未找到可用的视频播放流");
        }
    }

    /**
     * Quality filter tiers (SDR only; HDR/Dolby always bypasses):
     * 0 off, 1 CAS, 2 FSR1 (EASU+RCAS), 3 NIS (sharp), 4 SGSR1.
     * Manual mode (pref != -1) is remembered and never overridden.
     * Auto mode (-1) identifies the GPU, then calibration-climbs from the
     * safe CAS tier during stable playback: CAS -> FSR1 -> NIS/SGSR1,
     * only while measured frame intervals show clear headroom, and
     * remembers the highest stable tier for this device. Upscale tiers
     * only engage when the source is below display size.
     * NIS/SGSR1 are not vendor-locked (NIS SDK is cross-vendor GLSL;
     * SGSR1 is generic GLSL tuned for Adreno), so vendor only picks the
     * preferred top-tier flavour, never locks a tier out.
     */
    @OptIn(markerClass = UnstableApi.class)
    private void applyQualityFilter(boolean isHdr10OrDv, BiliModels.DashTrack chosenVideo) {
        try {
            lastIsHdr = isHdr10OrDv;
            if (chosenVideo != null) {
                lastSourceW = chosenVideo.width;
                lastSourceH = chosenVideo.height;
            }
            android.content.SharedPreferences prefs = appContext.getSharedPreferences(
                    "bili_rust_ui_prefs", android.content.Context.MODE_PRIVATE);
            int mode = prefs.contains("quality_filter_mode")
                    ? prefs.getInt("quality_filter_mode", -1)
                    : (prefs.getBoolean("cas_sharpen", true) ? -1 : 0);
            int tier;
            autoCalibrating = false;
            autoModeActive = !(mode >= 0 && mode <= 4);
            if (isHdr10OrDv || mode == 0) {
                tier = 0;
            } else if (mode >= 1 && mode <= 4) {
                tier = mode;
            } else {
                int calibrated = prefs.getInt("auto_tier_calibrated", 0);
                if (calibrated >= 1 && calibrated <= 4) {
                    // Re-clamp against today's GPU identification:
                    // a tier calibrated when the renderer string was
                    // missing must not exceed the weak-GPU ceiling.
                    tier = Math.min(calibrated, Math.max(1, gpuCeilingTier()));
                } else {
                    // First run: start safe at CAS, climb while playing.
                    tier = 1;
                    autoCalibrating = true;
                    autoCeilingTier = gpuCeilingTier();
                    autoReason = gpuClassReason();
                }
            }
            tier = clampTierForSource(tier);
            setFilterTier(tier);
            QualityFilterStats.resetWindow();
        } catch (Throwable ignored) {}
    }

    /**
     * Upscale tiers need source < display. In auto mode, when source already matches or exceeds
     * display resolution, return 0 (bypass GL pass) so MediaCodec routes straight to HWC overlay.
     */
    private int clampTierForSource(int tier) {
        if (tier < 1) return tier;
        int[] disp = displaySize();
        if (disp[0] > 0 && lastSourceW >= disp[0] && lastSourceH >= disp[1]) {
            return autoModeActive ? 0 : (tier >= 2 ? 1 : tier);
        }
        return tier;
    }

    private int[] displaySize() {
        try {
            android.util.DisplayMetrics dm =
                    appContext.getResources().getDisplayMetrics();
            return new int[]{
                    Math.max(dm.widthPixels, dm.heightPixels),
                    Math.min(dm.widthPixels, dm.heightPixels)};
        } catch (Throwable ignored) {
            return new int[]{0, 0};
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    private void setFilterTier(int tier) {
        if (tier == activeFilterTier) return;
        try {
            int[] disp = displaySize();
            int targetW = disp[0] > 0 ? disp[0] : 1920;
            int targetH = disp[1] > 0 ? disp[1] : 1080;
            // Cap the GL upscale target at 1080p-class pixels: a
            // 1920x1200 tablet panel does not need a 2.3Mpx FSR/NIS
            // pass on a Mali-G57; the compositor scales the last
            // step for free. This was the HD frame-drop source.
            while ((long) targetW * targetH > 1920L * 1080L) {
                targetW = Math.round(targetW * 0.92f);
                targetH = Math.round(targetH * 0.92f);
            }
            if (lastSourceH > lastSourceW) {
                int tmp = targetW; targetW = targetH; targetH = tmp;
            }
            switch (tier) {
                case 2:
                    player.setVideoEffects(java.util.Arrays.asList(
                            new Fsr1GlEffects.EasuEffect(targetW, targetH),
                            new Fsr1GlEffects.RcasEffect(0.2f)));
                    break;
                case 3:
                    player.setVideoEffects(java.util.Collections.singletonList(
                            new NisGlEffect(targetW, targetH, 0.5f)));
                    break;
                case 4:
                    player.setVideoEffects(java.util.Collections.singletonList(
                            new Sgsr1GlEffect(targetW, targetH)));
                    break;
                case 1:
                    player.setVideoEffects(java.util.Collections.singletonList(
                            new CasSharpenGlEffect(0.45f)));
                    break;
                default:
                    player.setVideoEffects(java.util.Collections.emptyList());
                    break;
            }
            activeFilterTier = tier;
            try {
                android.util.Log.w(PlaybackDiagnostics.TAG, "Quality filter tier=" + tier
                        + " source=" + lastSourceW + "x" + lastSourceH);
            } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}
    }

    /**
     * GPU class -> calibration ceiling tier. Identification uses the GL
     * renderer string when captured, else SoC/board strings. This only
     * caps how far calibration may climb; measured frame headroom decides
     * the actual tier, and manual selection can pick any tier on any GPU.
     */
    private String gpuIdentity() {
        String renderer = QualityFilterStats.glRenderer != null ? QualityFilterStats.glRenderer : "";
        String vendor = QualityFilterStats.glVendor != null ? QualityFilterStats.glVendor : "";
        String id = (renderer + " " + vendor).toLowerCase(java.util.Locale.US);
        if (id.trim().length() < 3) {
            String soc = "";
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                try {
                    soc = android.os.Build.SOC_MODEL != null ? android.os.Build.SOC_MODEL : "";
                } catch (Throwable ignored) {}
            }
            id = (soc + " " + android.os.Build.HARDWARE + " "
                    + android.os.Build.BOARD + " " + android.os.Build.DEVICE)
                    .toLowerCase(java.util.Locale.US);
        }
        return id;
    }

    private boolean isTelevision() {
        try {
            android.app.UiModeManager uiMode = (android.app.UiModeManager)
                    appContext.getSystemService(android.content.Context.UI_MODE_SERVICE);
            return uiMode != null && uiMode.getCurrentModeType()
                    == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private int gpuCeilingTier() {
        String id = gpuIdentity();
        // Preferred top flavour: Adreno -> SGSR1 (its tuning target),
        // everything else -> NIS. Both run cross-vendor.
        int top = id.contains("adreno") || id.contains("snapdragon")
                || id.contains("qualcomm") || id.matches(".*\\bsm[0-9]{4}.*")
                ? 4 : 3;
        if (isTelevision()) {
            // TV boxes: mostly weak Mali/PowerVR; only strong chips climb.
            if (id.contains("adreno 7") || id.contains("mali-g7")
                    || id.contains("mali-g710") || id.contains("mali-g715")) {
                return top;
            }
            return 1;
        }
        // Low-end GPUs: stay at CAS.
        if (id.matches(".*adreno \\(tm\\) [0-5][0-9]{2}.*")
                || id.contains("adreno 5") || id.contains("adreno 6")
                || id.contains("mali-g31") || id.contains("mali-g52")
                || id.contains("mali-g51") || id.contains("mali-g57")
                || id.contains("mali-g5") || id.contains("mali-t")
                || id.contains("powervr") || id.contains("t616")
                || id.contains("ums9230") || id.contains("ums")
                || id.contains("helio g") || id.contains("unisoc")
                || id.contains("amlogic") || id.contains("rockchip")) {
            return id.contains("adreno 6") ? 2 : 1;
        }
        // Mid-range: FSR1 is the ceiling unless calibration proves more
        // via the top flavour on strong parts below.
        if (id.contains("adreno 7") || id.contains("mali-g7")
                || id.contains("mali-g710") || id.contains("mali-g715")
                || id.contains("mali-g720") || id.contains("xclipse")
                || id.contains("immortalis") || id.contains("snapdragon 8")
                || id.contains("dimensity 9") || id.contains("tensor")
                || id.matches(".*\\bsm8[0-9]{3}.*")) {
            return top;
        }
        return 2;
    }

    private String gpuClassReason() {
        int ceiling = gpuCeilingTier();
        String id = gpuIdentity();
        String vendor = id.contains("adreno") ? "Adreno"
                : id.contains("mali") ? "Mali"
                : id.contains("powervr") ? "PowerVR"
                : id.contains("xclipse") ? "Xclipse" : "GPU";
        switch (ceiling) {
            case 4: return vendor + " 高端，升档上限 SGSR1";
            case 3: return vendor + " 高端，升档上限 NIS";
            case 2: return vendor + " 中端，升档上限 FSR1";
            default: return vendor + " 低端/TV盒子，CAS 保底";
        }
    }

    /**
     * Calibration climb, driven from the tick loop. Quietly trials the
     * next tier only after stable playback with measured headroom;
     * never starts high and drops. Remembers the highest stable tier.
     */
    private boolean autoModeActive;

    private void checkAutoTierClimb(boolean playing) {
        if (!playing || lastIsHdr) return;
        if (!autoCalibrating) {
            // A tier calibrated once is not trusted forever: if real
            // playback now strains (heavier stream, danmaku storm,
            // thermal), demote one tier and remember the lower tier.
            if (!autoModeActive || activeFilterTier <= 1) return;
            long w = QualityFilterStats.windowMs();
            int f = QualityFilterStats.frames();
            if (w < 5000 || f < 120) return;
            if (QualityFilterStats.slowRatio() > 0.22f
                    || QualityFilterStats.loadRatio() > 1.32f) {
                int demoted = activeFilterTier >= 3 ? 2 : 1;
                setFilterTier(demoted);
                finishCalibration(demoted);
                QualityFilterStats.resetWindow();
            } else if (w > 15000) {
                QualityFilterStats.resetWindow();
            }
            return;
        }
        // Upscale calibration only makes sense below display size.
        int[] disp = displaySize();
        if (disp[0] > 0 && lastSourceW >= disp[0] && lastSourceH >= disp[1]) return;
        long window = QualityFilterStats.windowMs();
        int frames = QualityFilterStats.frames();
        if (window < 4000 || frames < 100) return;
        float slow = QualityFilterStats.slowRatio();
        float load = QualityFilterStats.loadRatio();
        int current = activeFilterTier;
        if (slow > 0.22f || load > 1.32f) {
            // Current tier already strains: settle one below (or CAS).
            int settle = Math.max(1, current == 2 ? 1 : current);
            if (current > 1 && settle < current) setFilterTier(settle);
            finishCalibration(settle);
            return;
        }
        boolean headroom = slow < 0.15f && load < 1.25f;
        if (!headroom) {
            if (window > 12000) finishCalibration(current);
            return;
        }
        int next = nextClimbTier(current);
        if (next <= current || next > autoCeilingTier) {
            finishCalibration(current);
            return;
        }
        setFilterTier(next);
        QualityFilterStats.resetWindow();
    }

    private int nextClimbTier(int current) {
        // CAS -> FSR1 -> preferred top flavour (SGSR1 Adreno / NIS else).
        if (current <= 1) return 2;
        if (current == 2) return autoCeilingTier >= 3 ? autoCeilingTier : 2;
        return current;
    }

    private void finishCalibration(int tier) {
        autoCalibrating = false;
        try {
            appContext.getSharedPreferences("bili_rust_ui_prefs",
                            android.content.Context.MODE_PRIVATE)
                    .edit()
                    .putInt("auto_tier_calibrated", tier)
                    .putString("auto_tier_reason", autoReason)
                    .putString("gl_renderer", QualityFilterStats.glRenderer)
                    .apply();
            try {
                android.util.Log.w(PlaybackDiagnostics.TAG,
                        "Auto quality tier calibrated: " + tier + " (" + autoReason + ")");
            } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}
    }

    @OptIn(markerClass = UnstableApi.class)
    private void playDurlFallback(BiliModels.PlayStreamInfo stream, long seekMs) {
        if (released || stream == null || stream.durlFallback == null || stream.durlFallback.isEmpty()) return;
        Map<String, String> headers = new HashMap<>();
        headers.put("Referer", stream.referer != null ? stream.referer : "https://www.bilibili.com/");
        headers.put("User-Agent", stream.userAgent != null ? stream.userAgent : "Mozilla/5.0");
        httpDataSourceFactory.setDefaultRequestProperties(headers);
        MediaSource source = new ProgressiveMediaSource.Factory(httpDataSourceFactory)
                .setLoadErrorHandlingPolicy(errorHandlingPolicy)
                .createMediaSource(MediaItem.fromUri(Uri.parse(stream.durlFallback)));
        player.setMediaSource(source);
        player.prepare();
        if (seekMs > 0) player.seekTo(seekMs);
        player.setPlayWhenReady(true);
        startTicking();
    }

    static int computeMaxBackups(BiliModels.DashTrack video, BiliModels.DashTrack audio) {
        int v = (video != null && video.backupUrls != null) ? video.backupUrls.size() : 0;
        int a = (audio != null && audio.backupUrls != null) ? audio.backupUrls.size() : 0;
        return Math.max(v, a);
    }

    static String pickTrackUrl(BiliModels.DashTrack track, int backupIndex) {
        if (track == null) return "";
        if (backupIndex > 0 && track.backupUrls != null && backupIndex <= track.backupUrls.size()) {
            String candidate = track.backupUrls.get(backupIndex - 1);
            if (candidate != null && !candidate.isEmpty()) {
                return candidate;
            }
        }
        return track.baseUrl != null ? track.baseUrl : "";
    }

    public String getActiveMediaBadge() {
        return activeMediaBadge != null ? activeMediaBadge : "";
    }

    private static BiliModels.DashTrack pickBestAudio(
            Context ctx, List<BiliModels.DashTrack> audios, int preferredId,
            boolean preferLossless, boolean clearUnavailable) {
        List<BiliModels.DashTrack> pool = audios;
        if (clearUnavailable) {
            List<BiliModels.DashTrack> valid = new ArrayList<>();
            for (BiliModels.DashTrack a : audios) {
                if (a != null && a.baseUrl != null && !a.baseUrl.trim().isEmpty()) {
                    valid.add(a);
                }
            }
            if (!valid.isEmpty()) pool = valid;
        }
        if (preferredId > 0) {
            for (BiliModels.DashTrack a : pool) {
                if (a.id == preferredId) return a;
            }
        }
        HdrDolbyEngine.Capabilities caps = HdrDolbyEngine.probe(ctx);
        if (preferLossless && caps.audioFlacHiRes) {
            for (BiliModels.DashTrack a : pool) {
                String c = a.codecs != null ? a.codecs.toLowerCase(java.util.Locale.US) : "";
                if (a.id == 30251 || c.contains("flac")) return a;
            }
        }
        // Auto-activate Dolby Atmos (30250 / E-AC-3 JOC) when hardware/Spatializer supports it
        if (caps.audioDolbyAtmos || caps.audioDolbyDigital) {
            for (BiliModels.DashTrack a : pool) {
                String c = a.codecs != null ? a.codecs.toLowerCase(java.util.Locale.US) : "";
                if (a.id == 30250 || c.contains("ec-3")) return a;
            }
        }
        // Next prefer Hi-Res FLAC lossless (30251) when supported
        if (caps.audioFlacHiRes) {
            for (BiliModels.DashTrack a : pool) {
                String c = a.codecs != null ? a.codecs.toLowerCase(java.util.Locale.US) : "";
                if (a.id == 30251 || c.contains("flac")) return a;
            }
        }
        // Otherwise pick highest-bandwidth standard AAC track
        BiliModels.DashTrack best = pool.get(0);
        for (BiliModels.DashTrack a : pool) {
            if (a.bandwidth > best.bandwidth) best = a;
        }
        return best;
    }

    @OptIn(markerClass = UnstableApi.class)
    public void playLiveStream(BiliModels.LiveStreamInfo stream) {
        if (released || stream == null || stream.playUrl == null || stream.playUrl.isEmpty()) {
            if (!released && listener != null) {
                listener.onPlaybackError("直播流加载失败，请重试");
            }
            return;
        }
        claimActivePlayback();
        this.liveMode = true;
        this.currentLiveStream = stream;
        this.liveCandidateUrls.clear();
        this.liveCandidateUrls.add(stream.playUrl);
        if (stream.backupUrls != null) {
            for (String backup : stream.backupUrls) {
                if (backup != null && !backup.isEmpty() && !this.liveCandidateUrls.contains(backup)) {
                    this.liveCandidateUrls.add(backup);
                }
            }
        }
        this.liveUrlIndex = 0;
        resetTelemetryForNewStream();
        applyControllerMode(true);
        if (playerView != null) {
            playerView.hideController();
        }
        prepareLiveUrl(this.liveCandidateUrls.get(0), stream);
    }

    /**
     * Hides seek bar, timestamps, and prev/next/rew/ffwd buttons on live streams,
     * and restores them cleanly on VOD playback.
     */
    public void applyControllerMode(boolean isLive) {
        if (playerView == null) return;
        int vodVis = isLive ? android.view.View.GONE : android.view.View.VISIBLE;
        int[] vodControls = {
                androidx.media3.ui.R.id.exo_progress,
                androidx.media3.ui.R.id.exo_progress_placeholder,
                androidx.media3.ui.R.id.exo_time,
                androidx.media3.ui.R.id.exo_position,
                androidx.media3.ui.R.id.exo_duration,
                androidx.media3.ui.R.id.exo_prev,
                androidx.media3.ui.R.id.exo_next,
                androidx.media3.ui.R.id.exo_rew,
                androidx.media3.ui.R.id.exo_ffwd,
                androidx.media3.ui.R.id.exo_rew_with_amount,
                androidx.media3.ui.R.id.exo_ffwd_with_amount
        };
        for (int id : vodControls) {
            android.view.View v = playerView.findViewById(id);
            if (v != null) v.setVisibility(vodVis);
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    private void prepareLiveUrl(String url, BiliModels.LiveStreamInfo stream) {
        if (released) return;
        Map<String, String> headers = new HashMap<>();
        headers.put("Referer", stream.referer != null ? stream.referer : "https://live.bilibili.com/");
        headers.put("User-Agent", stream.userAgent != null ? stream.userAgent : "Mozilla/5.0");

        httpDataSourceFactory.setDefaultRequestProperties(headers);
        DefaultHttpDataSource.Factory dsFactory = httpDataSourceFactory;

        MediaItem mediaItem = MediaItem.fromUri(Uri.parse(url));
        MediaSource source;
        if (stream.isHls || url.contains(".m3u8")) {
            source = new HlsMediaSource.Factory(dsFactory)
                    .setLoadErrorHandlingPolicy(errorHandlingPolicy)
                    .createMediaSource(mediaItem);
        } else {
            source = new ProgressiveMediaSource.Factory(dsFactory)
                    .setLoadErrorHandlingPolicy(errorHandlingPolicy)
                    .createMediaSource(mediaItem);
        }
        player.setMediaSource(source);
        player.prepare();
        player.setPlayWhenReady(true);
        startTicking();
    }

    private void checkSponsorSkip(long posMs) {
        if (!sponsorBlockEnabled || sponsorSegments.isEmpty()) return;
        double sec = posMs / 1000.0;
        for (BiliModels.SponsorSegment seg : sponsorSegments) {
            if (sec >= seg.startSec && sec < seg.endSec - 0.5 && !skippedSponsorIds.contains(seg.uuid)) {
                skippedSponsorIds.add(seg.uuid);
                player.seekTo((long) (seg.endSec * 1000.0));
                if (listener != null) {
                    listener.onSponsorSkipped(seg);
                }
                break;
            }
        }
    }

    public void startTicking() {
        if (released) return;
        handler.removeCallbacks(tickRunnable);
        handler.post(tickRunnable);
    }

    public void stopTicking() {
        handler.removeCallbacks(tickRunnable);
    }

    public void setSpeed(float speed) {
        if (released) return;
        player.setPlaybackParameters(new PlaybackParameters(speed));
    }

    public void play() {
        if (released) return;
        player.play();
    }

    public void pause() {
        if (released) return;
        player.pause();
    }

    public void togglePlayPause() {
        if (released) return;
        if (player.getPlayWhenReady()) player.pause();
        else player.play();
    }

    public boolean isPlayWhenReady() {
        if (released) return false;
        return player.getPlayWhenReady();
    }

    public void seekBy(long deltaMs) {
        if (released) return;
        long target = Math.max(0, player.getCurrentPosition() + deltaMs);
        player.seekTo(target);
        startTicking();
    }

    public void seekTo(long posMs) {
        if (released) return;
        player.seekTo(Math.max(0, posMs));
        startTicking();
    }

    public long getCurrentPosition() {
        if (released) return 0L;
        return player.getCurrentPosition();
    }

    public long getDuration() {
        if (released) return 0L;
        return Math.max(0, player.getDuration());
    }

    public boolean isEnded() {
        return !released && player.getPlaybackState() == androidx.media3.common.Player.STATE_ENDED;
    }

    public boolean isPlaying() {
        if (released) return false;
        return player.isPlaying();
    }

    public boolean isReleased() {
        return released;
    }

    public void setSubtitleOverlay(SubtitleOverlayView view) {
        this.subtitleView = view;
        if (view != null) {
            view.setStyle(subtitleStyle);
            view.setCues(activeSubtitleCues);
            view.setSubtitleEnabled(subtitleEnabled);
            view.updatePosition(getCurrentPosition());
        }
    }

    public void setSubtitleCues(List<BiliModels.SubtitleCue> cues, boolean enabled) {
        activeSubtitleCues.clear();
        if (cues != null) {
            activeSubtitleCues.addAll(cues);
        }
        subtitleEnabled = enabled;
        if (subtitleView != null) {
            subtitleView.setCues(activeSubtitleCues);
            subtitleView.setSubtitleEnabled(enabled);
            subtitleView.updatePosition(getCurrentPosition());
        }
    }

    public void setSubtitleStyle(SubtitleOverlayView.Style style) {
        subtitleStyle = style != null ? style.copy() : new SubtitleOverlayView.Style();
        if (subtitleView != null) {
            subtitleView.setStyle(subtitleStyle);
        }
    }

    public List<BiliModels.SubtitleCue> getActiveSubtitleCues() {
        return new ArrayList<>(activeSubtitleCues);
    }

    public boolean isSubtitleEnabled() {
        return subtitleEnabled;
    }

    public SubtitleOverlayView.Style getSubtitleStyle() {
        return subtitleStyle.copy();
    }

    public void setTrialVipQualityEnabled(boolean enabled) {
        this.trialVipQualityEnabled = enabled;
    }

    public void setTrialRenewalListener(Runnable listener) {
        this.trialRenewalListener = listener;
    }

    static boolean shouldRenewStreamOnHttpError(
            boolean trialEnabled,
            boolean isPreview,
            boolean tryLookUsed,
            int quality,
            long expiresAtSec,
            long nowSec,
            int consecutiveRenewals) {
        if (consecutiveRenewals >= 2) {
            return false;
        }
        return isPreview
                || tryLookUsed
                || quality > 80
                || trialEnabled
                || (expiresAtSec > 0L && nowSec + 60L >= expiresAtSec);
    }

    private boolean tryTriggerTrialRenewal(long posMs, long durMs) {
        if (trialRenewalListener == null || lastStream == null) {
            return false;
        }
        long nowSec = System.currentTimeMillis() / 1000L;
        if (!shouldRenewStreamOnHttpError(
                trialVipQualityEnabled,
                lastStream.isPreview,
                lastStream.tryLookUsed,
                lastStream.quality,
                lastStream.expiresAtSec,
                nowSec,
                consecutiveStreamRenewals)) {
            return false;
        }
        if (durMs > 0 && posMs >= durMs - 5000L) {
            return false;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastTrialRenewalMs < 10_000L) {
            return false;
        }
        lastTrialRenewalMs = now;
        consecutiveStreamRenewals++;
        handler.post(trialRenewalListener);
        return true;
    }

    private static boolean isHttpForbiddenOrGone(PlaybackException error) {
        if (error == null) return false;
        int code = error.errorCode;
        return code == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
                || (error.getMessage() != null && (error.getMessage().contains("403") || error.getMessage().contains("410")));
    }

    public void setDiagnosticVideoTag(String bvid, long liveRoomId) {
        this.diagnosticVideoTag = PlaybackDiagnostics.sanitizeVideoTag(bvid, liveRoomId);
    }

    private boolean detectLowRamDevice() {
        if (isTelevision()) return true;
        try {
            android.app.ActivityManager am = (android.app.ActivityManager)
                    appContext.getSystemService(Context.ACTIVITY_SERVICE);
            return am != null && am.isLowRamDevice();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private int currentActiveQn() {
        if (activeVideoTrack != null && activeVideoTrack.id > 0) return activeVideoTrack.id;
        if (lastStream != null && lastStream.quality > 0) return lastStream.quality;
        return 0;
    }

    private void resetTelemetryForNewStream() {
        long now = android.os.SystemClock.elapsedRealtime();
        playStartElapsedMs = now;
        firstFrameLoggedForStream = false;
        hasStartedPlayback = false;
        bufferingStartElapsedMs = 0L;
        bufferingCount = 0;
        totalBufferingMs = 0L;
        stablePlayingStartElapsedMs = 0L;
        lastStallRecoveryElapsedMs = 0L;
        stallRecoveryAttempts = 0;
    }

    private void claimActivePlayback() {
        BiliPlayerController previous = null;
        synchronized (ACTIVE_LOCK) {
            BiliPlayerController cur = activeControllerRef.get();
            if (cur != null && cur != this && !cur.released) {
                previous = cur;
            }
            activeControllerRef = new java.lang.ref.WeakReference<>(this);
        }
        if (previous != null) {
            previous.stopForPreemption();
        }
    }

    private void stopForPreemption() {
        if (released) return;
        PlaybackDiagnostics.logLifecycle("controller", "preempt", diagnosticVideoTag, System.identityHashCode(this));
        stopTicking();
        try {
            if (audioOnlyMode) {
                setAudioOnlyMode(false);
            }
            player.stop();
            player.clearMediaItems();
        } catch (Throwable ignored) {}
        try {
            AudioKeepAliveService.stop(appContext);
        } catch (Throwable ignored) {}
    }

    /**
     * Stops the current media session and clears all per-video state before loading a new source
     * in a reused singleTop PlayerActivity. Releases decoder buffers immediately.
     */
    public void stopForSourceSwitch() {
        if (released) return;
        PlaybackDiagnostics.logLifecycle("controller", "source_switch", diagnosticVideoTag, System.identityHashCode(this));
        stopTicking();
        try {
            if (audioOnlyMode) {
                setAudioOnlyMode(false);
            }
            player.stop();
            player.clearMediaItems();
        } catch (Throwable ignored) {}
        try {
            AudioKeepAliveService.stop(appContext);
        } catch (Throwable ignored) {}
        this.lastStream = null;
        this.activeVideoTrack = null;
        this.forceAvcFallback = false;
        this.dashBackupIndex = 0;
        this.triedDurlFallback = false;
        this.liveCandidateUrls.clear();
        this.liveUrlIndex = 0;
        this.currentLiveStream = null;
        this.consecutiveStreamRenewals = 0;
        this.lastVideoSizeW = 0;
        this.lastVideoSizeH = 0;
        this.activeMediaBadge = "";
        setSubtitleCues(null, false);
        resetDanmakuSegments();
        setSponsorSegments(null);
        resetTelemetryForNewStream();
    }

    private void attemptStallRecovery(long now, long stallMs) {
        if (released) return;
        if (liveMode && currentLiveStream != null) {
            if (stallRecoveryAttempts < StallRecoveryPolicy.MAX_RECOVERY_ATTEMPTS
                    && liveUrlIndex + 1 < liveCandidateUrls.size()) {
                liveUrlIndex++;
                stallRecoveryAttempts++;
                lastStallRecoveryElapsedMs = now;
                bufferingStartElapsedMs = now;
                PlaybackDiagnostics.logRecovery(
                        diagnosticVideoTag, "live_switch_backup", 0, 0,
                        liveUrlIndex, stallRecoveryAttempts, "stall_" + stallMs + "ms");
                prepareLiveUrl(liveCandidateUrls.get(liveUrlIndex), currentLiveStream);
                if (listener != null) {
                    listener.onStallRecovery("stall_live_switch", 0, "直播卡顿，已自动切换线路");
                }
            } else {
                lastStallRecoveryElapsedMs = now;
                bufferingStartElapsedMs = now;
                stallRecoveryAttempts++;
                PlaybackDiagnostics.logRecovery(
                        diagnosticVideoTag, "live_exhausted", 0, 0,
                        liveUrlIndex, stallRecoveryAttempts, "stall_" + stallMs + "ms");
                if (listener != null) {
                    listener.onStallRecovery("stall_exhausted", 0, "直播持续卡顿，请检查网络或切换清晰度");
                }
            }
            return;
        }
        if (lastStream == null) return;
        BiliModels.DashTrack currentVideo = HardwareCodecOptimizer.selectOptimalVideoTrack(
                lastStream.dashVideos, lastStream.quality, forceAvcFallback);
        BiliModels.DashTrack currentAudio = (lastStream.dashAudios != null && !lastStream.dashAudios.isEmpty())
                ? pickBestAudio(appContext, lastStream.dashAudios, lastPreferredAudioId,
                        preferLosslessAudio, clearUnavailableAudio)
                : null;
        int maxBackups = computeMaxBackups(currentVideo, currentAudio);
        List<Integer> availQns = new ArrayList<>();
        if (lastStream.dashVideos != null) {
            for (BiliModels.DashTrack t : lastStream.dashVideos) {
                if (t != null && t.id > 0 && !availQns.contains(t.id)) {
                    availQns.add(t.id);
                }
            }
        }
        int curQn = currentActiveQn() > 0 ? currentActiveQn() : lastStream.quality;
        boolean hasDurl = lastStream.durlFallback != null && !lastStream.durlFallback.isEmpty();
        StallRecoveryPolicy.Decision d = StallRecoveryPolicy.decideNextAction(
                stallRecoveryAttempts,
                dashBackupIndex,
                maxBackups,
                curQn,
                availQns,
                forceAvcFallback,
                triedDurlFallback,
                hasDurl);

        stallRecoveryAttempts++;
        lastStallRecoveryElapsedMs = now;
        bufferingStartElapsedMs = now;
        long resumePos = Math.max(0L, player.getCurrentPosition());
        PlaybackDiagnostics.logRecovery(
                diagnosticVideoTag,
                d.action.name(),
                curQn,
                d.targetQn > 0 ? d.targetQn : curQn,
                dashBackupIndex,
                stallRecoveryAttempts,
                d.reasonCode + "_stall_" + stallMs + "ms");

        switch (d.action) {
            case SWITCH_BACKUP:
                dashBackupIndex++;
                playStreamInternal(lastStream, resumePos, lastPreferredAudioId, true);
                break;
            case DOWNGRADE_QUALITY:
                lastStream.quality = d.targetQn;
                dashBackupIndex = 0;
                playStreamInternal(lastStream, resumePos, lastPreferredAudioId, true);
                break;
            case AVC_FALLBACK:
                forceAvcFallback = true;
                dashBackupIndex = 0;
                playStreamInternal(lastStream, resumePos, lastPreferredAudioId, true);
                break;
            case DURL_FALLBACK:
                triedDurlFallback = true;
                playDurlFallback(lastStream, resumePos);
                break;
            case GIVE_UP:
            default:
                break;
        }
        if (listener != null && !d.userMessage.isEmpty()) {
            listener.onStallRecovery(d.reasonCode, d.targetQn, d.userMessage);
        }
    }

    public void release() {
        if (released) return;
        released = true;
        synchronized (ACTIVE_LOCK) {
            if (activeControllerRef.get() == this) {
                activeControllerRef.clear();
            }
        }
        PlaybackDiagnostics.logLifecycle("controller", "release", diagnosticVideoTag, System.identityHashCode(this));
        listener = null;
        trialRenewalListener = null;
        stopTicking();
        player.release();
    }
}

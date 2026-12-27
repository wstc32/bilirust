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
    }

    private static final long DANMAKU_SEGMENT_MS = 360_000L;

    private final Context appContext;
    private final ExoPlayer player;
    private final DefaultTrackSelector trackSelector;
    private boolean casShaderActive = false;
    private String activeMediaBadge = "";
    private final PlayerView playerView;
    private final DanmakuOverlayView danmakuView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<BiliModels.SponsorSegment> sponsorSegments = new ArrayList<>();
    private final Set<String> skippedSponsorIds = new HashSet<>();
    private final Set<Integer> requestedDanmakuSegments = new HashSet<>();
    private boolean sponsorBlockEnabled = true;
    private boolean liveMode = false;
    private boolean audioOnlyMode = false;
    private boolean forceAvcFallback = false;
    private volatile boolean released = false;
    private BiliModels.PlayStreamInfo lastStream;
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
            if (!liveMode && !audioOnlyMode) {
                if (danmakuView != null) {
                    float spd = player.getPlaybackParameters().speed;
                    danmakuView.syncClock(pos, playing, spd);
                }
                checkSponsorSkip(pos);

                int segIdx = (int) (Math.max(0, pos) / DANMAKU_SEGMENT_MS) + 1;
                if (listener != null && requestedDanmakuSegments.add(segIdx)) {
                    listener.onDanmakuSegmentNeeded(segIdx);
                }
            }

            long now = android.os.SystemClock.elapsedRealtime();
            if (listener != null && (now - lastStatusDispatchMs >= 220)) {
                lastStatusDispatchMs = now;
                listener.onPositionTick(pos, dur, playing);
            }
            handler.postDelayed(this, playing ? (audioOnlyMode ? 250 : 120) : 200);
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
        this.player = new ExoPlayer.Builder(context, HardwareCodecOptimizer.buildRenderersFactory(context))
                .setTrackSelector(trackSelector)
                .setAudioAttributes(audioAttrs, true)
                .setHandleAudioBecomingNoisy(true)
                .build();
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
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                if (released) return;
                if (liveMode && currentLiveStream != null) {
                    if (liveUrlIndex + 1 < liveCandidateUrls.size()) {
                        liveUrlIndex++;
                        prepareLiveUrl(liveCandidateUrls.get(liveUrlIndex), currentLiveStream);
                        return;
                    }
                    if (listener != null) {
                        listener.onPlaybackError("直播流加载失败 (" + error.getErrorCodeName() + ")");
                    }
                    return;
                }
                if (!liveMode && lastStream != null) {
                    long resumePos = Math.max(0, player.getCurrentPosition());
                    // 1. Try DASH backup URLs for current video/audio track first
                    BiliModels.DashTrack currentVideo = HardwareCodecOptimizer.selectOptimalVideoTrack(
                            lastStream.dashVideos, lastStream.quality, forceAvcFallback);
                    BiliModels.DashTrack currentAudio = (lastStream.dashAudios != null && !lastStream.dashAudios.isEmpty())
                            ? pickBestAudio(appContext, lastStream.dashAudios, lastPreferredAudioId)
                            : null;
                    int maxBackups = computeMaxBackups(currentVideo, currentAudio);
                    if (dashBackupIndex < maxBackups) {
                        dashBackupIndex++;
                        playStreamInternal(lastStream, resumePos, lastPreferredAudioId, true);
                        return;
                    }
                    // 2. Hardware decoder error recovery: fall back to AVC/H.264 stream
                    if (!forceAvcFallback) {
                        forceAvcFallback = true;
                        dashBackupIndex = 0;
                        playStreamInternal(lastStream, resumePos, lastPreferredAudioId, true);
                        return;
                    }
                    // 3. Final fallback to MP4/FLV durlFallback if available
                    if (!triedDurlFallback && lastStream.durlFallback != null && !lastStream.durlFallback.isEmpty()) {
                        triedDurlFallback = true;
                        playDurlFallback(lastStream, resumePos);
                        return;
                    }
                }
                if (listener != null) {
                    listener.onPlaybackError("视频播放失败，请尝试切换画质或重试 (" + error.getErrorCodeName() + ")");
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

    public void setSponsorBlockEnabled(boolean enabled) {
        this.sponsorBlockEnabled = enabled;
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
        this.forceAvcFallback = false;
        this.dashBackupIndex = 0;
        this.triedDurlFallback = false;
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

        DefaultHttpDataSource.Factory dsFactory = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(headers);

        MediaSource source = null;
        boolean isHdr10OrDv = false;
        BiliModels.DashTrack chosenVideo = null;
        BiliModels.DashTrack chosenAudio = null;
        if (!stream.dashVideos.isEmpty()) {
            BiliModels.DashTrack bestVideo = HardwareCodecOptimizer.selectOptimalVideoTrack(
                    stream.dashVideos, stream.quality, forceAvcFallback);
            if (bestVideo != null) {
                chosenVideo = bestVideo;
                isHdr10OrDv = HdrDolbyEngine.isHdrOr10BitTrack(bestVideo, stream.quality);
                String videoUrl = pickTrackUrl(bestVideo, dashBackupIndex);
                MediaSource videoSrc = new ProgressiveMediaSource.Factory(dsFactory)
                        .createMediaSource(MediaItem.fromUri(Uri.parse(videoUrl)));

                if (!stream.dashAudios.isEmpty()) {
                    BiliModels.DashTrack bestAudio = pickBestAudio(appContext, stream.dashAudios, preferredAudioId);
                    chosenAudio = bestAudio;
                    String audioUrl = pickTrackUrl(bestAudio, dashBackupIndex);
                    MediaSource audioSrc = new ProgressiveMediaSource.Factory(dsFactory)
                            .createMediaSource(MediaItem.fromUri(Uri.parse(audioUrl)));
                    source = new MergingMediaSource(videoSrc, audioSrc);
                } else {
                    source = videoSrc;
                }
            }
        } else if (stream.durlFallback != null && !stream.durlFallback.isEmpty()) {
            triedDurlFallback = true;
            source = new ProgressiveMediaSource.Factory(dsFactory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(stream.durlFallback)));
        }

        // CAS sharpening restored for SDR (720p on large screens was blurry
        // without it). It was dropped in 6aa0a5f because the Media3 1.4.1
        // effect pipeline suppresses video-size reporting; portrait layout
        // now also resolves size from the selected track format + tick
        // polling (dispatchVideoSizeIfChanged) and Rust stream dimensions,
        // so the effect no longer breaks vertical detection.
        // HDR/Dolby/10-bit always bypasses to SurfaceView -> HWC untouched.
        // Audio path is untouched: no loudness/compression processing.
        try {
            boolean casEnabled = appContext.getSharedPreferences(
                    "bili_rust_ui_prefs", android.content.Context.MODE_PRIVATE)
                    .getBoolean("cas_sharpen", true);
            if (!isHdr10OrDv && casEnabled && !casShaderActive) {
                player.setVideoEffects(java.util.Collections.singletonList(
                        new CasSharpenGlEffect(0.45f)));
                casShaderActive = true;
            } else if ((isHdr10OrDv || !casEnabled) && casShaderActive) {
                player.setVideoEffects(java.util.Collections.emptyList());
                casShaderActive = false;
            }
        } catch (Throwable ignored) {}

        this.activeMediaBadge = HdrDolbyEngine.describeTrackSpec(chosenVideo, chosenAudio, stream.quality);
        applyControllerMode(false);
        if (!isRetry && playerView != null) {
            playerView.hideController();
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

    @OptIn(markerClass = UnstableApi.class)
    private void playDurlFallback(BiliModels.PlayStreamInfo stream, long seekMs) {
        if (released || stream == null || stream.durlFallback == null || stream.durlFallback.isEmpty()) return;
        Map<String, String> headers = new HashMap<>();
        headers.put("Referer", stream.referer != null ? stream.referer : "https://www.bilibili.com/");
        headers.put("User-Agent", stream.userAgent != null ? stream.userAgent : "Mozilla/5.0");
        DefaultHttpDataSource.Factory dsFactory = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(headers);
        MediaSource source = new ProgressiveMediaSource.Factory(dsFactory)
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

    private static BiliModels.DashTrack pickBestAudio(Context ctx, List<BiliModels.DashTrack> audios, int preferredId) {
        if (preferredId > 0) {
            for (BiliModels.DashTrack a : audios) {
                if (a.id == preferredId) return a;
            }
        }
        HdrDolbyEngine.Capabilities caps = HdrDolbyEngine.probe(ctx);
        // Auto-activate Dolby Atmos (30250 / E-AC-3 JOC) when hardware/Spatializer supports it
        if (caps.audioDolbyAtmos || caps.audioDolbyDigital) {
            for (BiliModels.DashTrack a : audios) {
                String c = a.codecs != null ? a.codecs.toLowerCase(java.util.Locale.US) : "";
                if (a.id == 30250 || c.contains("ec-3")) return a;
            }
        }
        // Next prefer Hi-Res FLAC lossless (30251) when supported
        if (caps.audioFlacHiRes) {
            for (BiliModels.DashTrack a : audios) {
                String c = a.codecs != null ? a.codecs.toLowerCase(java.util.Locale.US) : "";
                if (a.id == 30251 || c.contains("flac")) return a;
            }
        }
        // Otherwise pick highest-bandwidth standard AAC track
        BiliModels.DashTrack best = audios.get(0);
        for (BiliModels.DashTrack a : audios) {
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

        DefaultHttpDataSource.Factory dsFactory = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(headers);

        MediaItem mediaItem = MediaItem.fromUri(Uri.parse(url));
        MediaSource source;
        if (stream.isHls || url.contains(".m3u8")) {
            source = new HlsMediaSource.Factory(dsFactory).createMediaSource(mediaItem);
        } else {
            source = new ProgressiveMediaSource.Factory(dsFactory).createMediaSource(mediaItem);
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
    }

    public void seekTo(long posMs) {
        if (released) return;
        player.seekTo(Math.max(0, posMs));
    }

    public long getCurrentPosition() {
        if (released) return 0L;
        return player.getCurrentPosition();
    }

    public long getDuration() {
        if (released) return 0L;
        return Math.max(0, player.getDuration());
    }

    public boolean isPlaying() {
        if (released) return false;
        return player.isPlaying();
    }

    public boolean isReleased() {
        return released;
    }

    public void release() {
        if (released) return;
        released = true;
        listener = null;
        stopTicking();
        player.release();
    }
}

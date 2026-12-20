package com.zez.manager.music.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.util.Log;
import android.view.TextureView;
import android.webkit.WebView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.core.app.NotificationCompat;
import androidx.media.app.NotificationCompat.MediaStyle;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.MergingMediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.zez.manager.MainActivity;
import com.zez.manager.R;
import com.zez.manager.music.download.MusicDownloadManager;
import com.zez.manager.music.model.MusicTrack;
import com.zez.manager.music.util.MusicRecommendationEngine;
import com.zez.manager.music.util.YouTubeApiHelper;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Unified Media3 ExoPlayer service for Zez YMusic.
 * Features:
 * - 96 MB LRU disk cache (SimpleCache) backed by DoH-resilient OkHttpDataSource
 * - 600ms fast-start LoadControl buffering
 * - Seamless Audio-Only <-> Video surface & resolution switching preserving exact position
 * - Hardware Equalizer, BassBoost, Virtualizer (MusicAudioFxController) & Speed/Pitch
 * - Full MediaSessionCompat lock-screen/notification controls
 */
@OptIn(markerClass = UnstableApi.class)
public class MusicPlayerService extends Service implements AudioManager.OnAudioFocusChangeListener {
    private static final String TAG = "MusicPlayerService";

    public static final String ACTION_PLAY_TRACK = "com.zez.manager.music.ACTION_PLAY_TRACK";
    public static final String ACTION_RESUME = "com.zez.manager.music.ACTION_RESUME";
    public static final String ACTION_PAUSE = "com.zez.manager.music.ACTION_PAUSE";
    public static final String ACTION_TOGGLE = "com.zez.manager.music.ACTION_TOGGLE";
    public static final String ACTION_NEXT = "com.zez.manager.music.ACTION_NEXT";
    public static final String ACTION_PREV = "com.zez.manager.music.ACTION_PREV";
    public static final String ACTION_SEEK = "com.zez.manager.music.ACTION_SEEK";
    public static final String ACTION_STOP = "com.zez.manager.music.ACTION_STOP";
    public static final String ACTION_SET_VIDEO_MODE = "com.zez.manager.music.ACTION_SET_VIDEO_MODE";
    public static final String ACTION_SWITCH_VIDEO_QUALITY = "com.zez.manager.music.ACTION_SWITCH_VIDEO_QUALITY";
    public static final String ACTION_SET_PLAYBACK_PARAMS = "com.zez.manager.music.ACTION_SET_PLAYBACK_PARAMS";
    public static final String ACTION_APPLY_AUDIO_FX = "com.zez.manager.music.ACTION_APPLY_AUDIO_FX";

    public static final String EXTRA_TRACK = "extra_track";
    public static final String EXTRA_SEEK_SECONDS = "extra_seek_seconds";
    public static final String EXTRA_VIDEO_MODE = "extra_video_mode";
    public static final String EXTRA_QUALITY_LABEL = "extra_quality_label";
    public static final String EXTRA_SPEED = "extra_speed";
    public static final String EXTRA_PITCH = "extra_pitch";

    private static final String CHANNEL_ID = "zez_music_channel";
    private static final int NOTIFICATION_ID = 4001;
    private static final long MAX_CACHE_BYTES = 96L * 1024L * 1024L;

    private static volatile MusicPlayerService activeService;
    private static WeakReference<TextureView> boundTextureViewRef;
    private static SimpleCache sharedMediaCache;
    private static WebView activeWebView = null;

    private ExoPlayer exoPlayer;
    private MusicAudioFxController audioFxController;
    private MediaSessionCompat mediaSession;
    private Handler handler;
    private AudioManager audioManager;
    private AudioFocusRequest audioFocusRequest;
    private PowerManager.WakeLock wakeLock;
    private final ExecutorService streamExecutor = Executors.newSingleThreadExecutor();

    private MusicTrack currentTrack;
    private String currentVideoId;
    private String currentResolvedAudioUrl;
    private Bitmap currentThumbnailBitmap;
    private boolean isPlaying = false;
    private boolean isBuffering = false;
    private boolean playWhenReady = true;
    private boolean resumeOnFocusGain = false;
    private boolean hasRetriedWithFallback = false;
    private boolean isVideoModeActive = false;
    private volatile boolean videoRenderedOnCurrentSurface = false;
    private String requestedQualityLabel = "Auto";
    private float currentSpeed = 1.0f;
    private float currentPitch = 1.0f;
    private int lastReportedPositionSeconds = 0;
    private int fallbackAttempts = 0;
    private final java.util.concurrent.atomic.AtomicLong playbackGeneration = new java.util.concurrent.atomic.AtomicLong(0L);
    private okhttp3.OkHttpClient sharedStreamHttpClient;

    private static final long BUFFERING_WATCHDOG_MS = 12000L;
    private final Runnable bufferingWatchdogRunnable = new Runnable() {
        @Override
        public void run() {
            if (isBuffering && currentVideoId != null && exoPlayer != null
                    && exoPlayer.getPlaybackState() == Player.STATE_BUFFERING) {
                Log.w(TAG, "Buffering watchdog triggered after " + BUFFERING_WATCHDOG_MS + "ms for " + currentVideoId);
                long resumePosMs = Math.max(0L, exoPlayer.getCurrentPosition());
                if (fallbackAttempts < 2) {
                    triggerPlaybackFallback(currentVideoId, resumePosMs, "Stream timed out while buffering");
                } else {
                    isBuffering = false;
                    isPlaying = false;
                    stopProgressUpdates();
                    MusicPlayerManager.getInstance().updatePlaybackState(false, false);
                    MusicPlayerManager.getInstance().notifyError("Stream timed out — please try again");
                    updateNotification();
                }
            }
        }
    };

    private void armBufferingWatchdog() {
        if (handler != null) {
            handler.removeCallbacks(bufferingWatchdogRunnable);
            handler.postDelayed(bufferingWatchdogRunnable, BUFFERING_WATCHDOG_MS);
        }
    }

    private void disarmBufferingWatchdog() {
        if (handler != null) {
            handler.removeCallbacks(bufferingWatchdogRunnable);
        }
    }

    private static synchronized SimpleCache getSharedCache(Context context) {
        if (sharedMediaCache == null) {
            File cacheDir = new File(context.getApplicationContext().getCacheDir(), "ymusic_media_cache");
            if (!cacheDir.exists()) cacheDir.mkdirs();
            sharedMediaCache = new SimpleCache(
                    cacheDir,
                    new LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
                    new StandaloneDatabaseProvider(context.getApplicationContext())
            );
        }
        return sharedMediaCache;
    }

    public static long getMediaCacheSizeBytes(Context context) {
        try {
            if (sharedMediaCache != null) return sharedMediaCache.getCacheSpace();
            File dir = new File(context.getApplicationContext().getCacheDir(), "ymusic_media_cache");
            return dirSize(dir);
        } catch (Exception e) {
            return 0L;
        }
    }

    private static long dirSize(File f) {
        if (f == null || !f.exists()) return 0L;
        if (f.isFile()) return f.length();
        long sum = 0L;
        File[] list = f.listFiles();
        if (list != null) {
            for (File child : list) sum += dirSize(child);
        }
        return sum;
    }

    public static void clearMediaCache(Context context) {
        try {
            if (sharedMediaCache != null) {
                for (String key : new java.util.HashSet<>(sharedMediaCache.getKeys())) {
                    sharedMediaCache.removeResource(key);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "clearMediaCache warning: " + e.getMessage());
        }
    }

    private final Runnable surfaceFrameRecoveryRunnable = new Runnable() {
        @Override
        public void run() {
            TextureView cur = boundTextureViewRef != null ? boundTextureViewRef.get() : null;
            if (isVideoModeActive && exoPlayer != null && cur != null && cur.isAvailable()
                    && !videoRenderedOnCurrentSurface
                    && exoPlayer.getPlaybackState() == Player.STATE_READY
                    && exoPlayer.getVideoFormat() != null) {
                exoPlayer.clearVideoTextureView(cur);
                exoPlayer.setVideoTextureView(cur);
                exoPlayer.seekTo(Math.max(0L, exoPlayer.getCurrentPosition()));
            }
        }
    };

    public static void attachVideoTexture(TextureView tv) {
        boundTextureViewRef = tv != null ? new WeakReference<>(tv) : null;
        MusicPlayerService svc = activeService;
        if (svc != null && svc.handler != null) {
            svc.handler.post(() -> {
                TextureView latest = boundTextureViewRef != null ? boundTextureViewRef.get() : null;
                if (svc.exoPlayer != null && tv != null && latest == tv) {
                    svc.videoRenderedOnCurrentSurface = false;
                    svc.handler.removeCallbacks(svc.surfaceFrameRecoveryRunnable);
                    svc.exoPlayer.setVideoTextureView(tv);
                    if (svc.isVideoModeActive && svc.exoPlayer.getPlaybackState() == Player.STATE_READY) {
                        boolean isLocal = svc.currentTrack != null && svc.currentTrack.getLocalFilePath() != null;
                        if (svc.exoPlayer.getVideoFormat() == null && !svc.isBuffering && svc.currentVideoId != null && !isLocal) {
                            svc.playOnlineVideo(svc.currentVideoId, Math.max(0L, svc.exoPlayer.getCurrentPosition()), svc.exoPlayer.getPlayWhenReady());
                        } else if (svc.exoPlayer.getVideoFormat() != null) {
                            svc.handler.postDelayed(svc.surfaceFrameRecoveryRunnable, 220L);
                        }
                    }
                }
            });
        }
    }

    public static void detachVideoTexture(TextureView tv) {
        TextureView existing = boundTextureViewRef != null ? boundTextureViewRef.get() : null;
        if (existing == tv) {
            boundTextureViewRef = null;
        }
        MusicPlayerService svc = activeService;
        if (svc != null && svc.handler != null) {
            svc.handler.post(() -> {
                TextureView cur = boundTextureViewRef != null ? boundTextureViewRef.get() : null;
                if (svc.exoPlayer != null && cur == null) {
                    svc.handler.removeCallbacks(svc.surfaceFrameRecoveryRunnable);
                    svc.videoRenderedOnCurrentSurface = false;
                    svc.exoPlayer.clearVideoTextureView(tv);
                }
            });
        }
    }

    public static WebView getActiveWebView() { return activeWebView; }
    public static void setActiveWebView(WebView wv) { activeWebView = wv; }

    public static int parseDurationToSeconds(String durStr) {
        if (durStr == null || durStr.trim().isEmpty()) return 0;
        try {
            String[] parts = durStr.trim().split(":");
            if (parts.length == 2) {
                return Integer.parseInt(parts[0].trim()) * 60 + Integer.parseInt(parts[1].trim());
            } else if (parts.length == 3) {
                return Integer.parseInt(parts[0].trim()) * 3600 + Integer.parseInt(parts[1].trim()) * 60 + Integer.parseInt(parts[2].trim());
            }
        } catch (Exception ignored) {}
        return 0;
    }

    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            if (exoPlayer != null && isPlaying) {
                try {
                    long posMs = Math.max(0L, exoPlayer.getCurrentPosition());
                    long durMs = exoPlayer.getDuration();
                    int pos = (int) (posMs / 1000L);
                    int dur = durMs > 0 && durMs != C.TIME_UNSET ? (int) (durMs / 1000L) : 0;
                    if (dur <= 0 && currentTrack != null) {
                        dur = parseDurationToSeconds(currentTrack.getDuration());
                    }
                    lastReportedPositionSeconds = pos;
                    MusicPlayerManager.getInstance().updateProgress(pos, dur);
                    syncMediaSessionPlaybackState(posMs);
                } catch (Exception ignored) {}
                handler.postDelayed(this, 500);
            }
        }
    };

    private void syncMediaSessionPlaybackState(long positionMs) {
        if (mediaSession != null) {
            long actions = PlaybackStateCompat.ACTION_PLAY | PlaybackStateCompat.ACTION_PAUSE
                    | PlaybackStateCompat.ACTION_PLAY_PAUSE | PlaybackStateCompat.ACTION_SKIP_TO_NEXT
                    | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS | PlaybackStateCompat.ACTION_SEEK_TO;
            int state = isPlaying ? PlaybackStateCompat.STATE_PLAYING
                    : (isBuffering ? PlaybackStateCompat.STATE_BUFFERING : PlaybackStateCompat.STATE_PAUSED);
            mediaSession.setPlaybackState(new PlaybackStateCompat.Builder()
                    .setActions(actions)
                    .setState(state, positionMs, isPlaying ? currentSpeed : 0.0f)
                    .build());
        }
    }

    private void startProgressUpdates() {
        handler.removeCallbacks(progressRunnable);
        handler.post(progressRunnable);
    }

    private void stopProgressUpdates() {
        handler.removeCallbacks(progressRunnable);
    }

    private void ensureExoPlayer() {
        if (exoPlayer != null) return;
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(8000, 32000, 600, 1500)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build();

        exoPlayer = new ExoPlayer.Builder(getApplicationContext())
                .setLoadControl(loadControl)
                .build();

        exoPlayer.setAudioAttributes(
                new androidx.media3.common.AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                false
        );
        exoPlayer.setWakeMode(C.WAKE_MODE_NETWORK);
        exoPlayer.setPlaybackParameters(new PlaybackParameters(currentSpeed, currentPitch));

        if (boundTextureViewRef != null && boundTextureViewRef.get() != null) {
            exoPlayer.setVideoTextureView(boundTextureViewRef.get());
        }

        if (audioFxController == null) {
            audioFxController = new MusicAudioFxController();
        }
        int sessionId = exoPlayer.getAudioSessionId();
        if (sessionId != C.AUDIO_SESSION_ID_UNSET && sessionId > 0) {
            audioFxController.attachToAudioSession(getApplicationContext(), sessionId);
        }

        exoPlayer.addListener(new Player.Listener() {
            @Override
            public void onAudioSessionIdChanged(int audioSessionId) {
                if (audioFxController != null && audioSessionId > 0) {
                    audioFxController.attachToAudioSession(getApplicationContext(), audioSessionId);
                }
            }

            @Override
            public void onVideoSizeChanged(@NonNull VideoSize videoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    MusicPlayerManager.getInstance().notifyVideoSizeChanged(videoSize.width, videoSize.height);
                }
            }

            @Override
            public void onRenderedFirstFrame() {
                videoRenderedOnCurrentSurface = true;
                if (handler != null) {
                    handler.removeCallbacks(surfaceFrameRecoveryRunnable);
                }
            }

            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (playbackState == Player.STATE_BUFFERING) {
                    isBuffering = true;
                    isPlaying = false;
                    armBufferingWatchdog();
                    MusicPlayerManager.getInstance().updatePlaybackState(exoPlayer.getPlayWhenReady(), true);
                    updateNotification();
                } else if (playbackState == Player.STATE_READY) {
                    disarmBufferingWatchdog();
                    isBuffering = false;
                    isPlaying = exoPlayer.getPlayWhenReady();
                    long durMs = exoPlayer.getDuration();
                    int dur = durMs > 0 && durMs != C.TIME_UNSET ? (int) (durMs / 1000L)
                            : (currentTrack != null ? parseDurationToSeconds(currentTrack.getDuration()) : 0);
                    int pos = (int) Math.max(0L, exoPlayer.getCurrentPosition() / 1000L);
                    MusicPlayerManager.getInstance().updatePlaybackState(isPlaying, false);
                    MusicPlayerManager.getInstance().updateProgress(pos, dur);
                    if (isPlaying) {
                        acquireWakeLock();
                        startProgressUpdates();
                    } else {
                        releaseWakeLock();
                        stopProgressUpdates();
                    }
                    updateNotification();
                } else if (playbackState == Player.STATE_ENDED) {
                    disarmBufferingWatchdog();
                    isPlaying = false;
                    isBuffering = false;
                    releaseWakeLock();
                    stopProgressUpdates();
                    if (currentTrack != null) {
                        MusicRecommendationEngine.recordTrackPlayed(getApplicationContext(), currentTrack, true);
                    }
                    MusicPlayerManager.getInstance().updatePlaybackState(false, false);
                    MusicPlayerManager.getInstance().onTrackCompleted();
                }
            }

            @Override
            public void onIsPlayingChanged(boolean playing) {
                if (exoPlayer != null && exoPlayer.getPlaybackState() == Player.STATE_READY) {
                    isPlaying = playing;
                    MusicPlayerManager.getInstance().updatePlaybackState(playing, false);
                    if (playing) {
                        acquireWakeLock();
                        startProgressUpdates();
                    } else {
                        releaseWakeLock();
                        stopProgressUpdates();
                    }
                    updateNotification();
                }
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                Log.w(TAG, "ExoPlayer error code=" + error.getErrorCodeName() + " msg=" + error.getMessage());
                disarmBufferingWatchdog();
                isBuffering = false;
                if (currentVideoId != null && fallbackAttempts < 2) {
                    final long resumePosMs = exoPlayer != null ? Math.max(0L, exoPlayer.getCurrentPosition()) : 0L;
                    triggerPlaybackFallback(currentVideoId, resumePosMs, "Playback error: " + error.getErrorCodeName());
                    return;
                }
                isPlaying = false;
                stopProgressUpdates();
                MusicPlayerManager.getInstance().updatePlaybackState(false, false);
                MusicPlayerManager.getInstance().notifyError("Playback error: " + error.getErrorCodeName());
            }
        });
    }

    private void triggerPlaybackFallback(String vid, long resumePosMs, String finalErrMsg) {
        if (vid == null) return;
        fallbackAttempts++;
        hasRetriedWithFallback = fallbackAttempts >= 2;
        final int attemptNum = fallbackAttempts;
        final long gen = playbackGeneration.get();
        isBuffering = true;
        MusicPlayerManager.getInstance().updatePlaybackState(playWhenReady, true);
        armBufferingWatchdog();
        streamExecutor.execute(() -> {
            YouTubeApiHelper api = YouTubeApiHelper.getInstance();
            if (isVideoModeActive && attemptNum == 1) {
                // First video error: try a fast single-stream muxed 360p fallback before dropping video
                api.invalidateCachedStream(vid);
                YouTubeApiHelper.VideoStreamOption muxedOpt = api.pickPreferredVideoOptionSync(vid, "360p");
                if (muxedOpt != null && muxedOpt.hasAudio && muxedOpt.url != null) {
                    handler.post(() -> {
                        if (exoPlayer != null && vid.equals(currentVideoId) && gen == playbackGeneration.get()) {
                            MusicPlayerManager.getInstance().setCurrentVideoQualityLabel(muxedOpt.qualityLabel);
                            prepareMediaSourceUrl(muxedOpt.url, buildStreamHeaders(muxedOpt.url, muxedOpt.userAgent), resumePosMs, playWhenReady);
                        }
                    });
                    return;
                }
            }

            api.invalidateCachedStream(vid);
            String fallbackUrl = attemptNum == 1 ? api.getFallbackStreamUrlSync(vid) : null;
            if (fallbackUrl == null || fallbackUrl.isEmpty()) {
                fallbackUrl = com.zez.manager.util.BackendFailoverManager.getActiveBackendUrl(getApplicationContext())
                        + "/api/music/stream?videoId=" + vid;
            }
            final String finalUrl = fallbackUrl;
            handler.post(() -> {
                if (exoPlayer != null && vid.equals(currentVideoId) && gen == playbackGeneration.get()) {
                    prepareMediaSourceUrl(finalUrl, buildStreamHeaders(finalUrl), resumePosMs, playWhenReady);
                }
            });
        });
    }

    private synchronized okhttp3.OkHttpClient getStreamHttpClient() {
        if (sharedStreamHttpClient == null) {
            sharedStreamHttpClient = YouTubeApiHelper.getInstance().getHttpClient().newBuilder()
                    .addInterceptor(chain -> {
                        okhttp3.Request req = chain.request();
                        String url = req.url().toString();
                        // ANDROID_VR returns 403 on unbounded Range: bytes=X- or full GET; VISIONOS/IOS do not.
                        if (url.contains("googlevideo.com") && !YouTubeApiHelper.getInstance().isVisionOsStream(url)) {
                            String range = req.header("Range");
                            if (range == null || range.isEmpty()) {
                                req = req.newBuilder().header("Range", "bytes=0-1572863").build();
                            } else if (range.startsWith("bytes=") && range.endsWith("-")) {
                                try {
                                    long start = Long.parseLong(range.substring(6, range.length() - 1).trim());
                                    req = req.newBuilder().header("Range", "bytes=" + start + "-" + (start + 1572863L)).build();
                                } catch (Exception ignored) {}
                            }
                        }
                        return chain.proceed(req);
                    })
                    .build();
        }
        return sharedStreamHttpClient;
    }

    private DataSource.Factory createCacheDataSourceFactory(Map<String, String> headers) {
        OkHttpDataSource.Factory okFactory = new OkHttpDataSource.Factory(getStreamHttpClient());
        if (headers != null && !headers.isEmpty()) {
            okFactory.setDefaultRequestProperties(headers);
        }
        DefaultDataSource.Factory upstreamFactory = new DefaultDataSource.Factory(getApplicationContext(), okFactory);
        return new CacheDataSource.Factory()
                .setCache(getSharedCache(getApplicationContext()))
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR);
    }

    private void prepareMediaSourceUrl(String url, Map<String, String> headers, long startPositionMs, boolean autoPlay) {
        ensureExoPlayer();
        DataSource.Factory dsFactory = createCacheDataSourceFactory(headers);
        MediaSource source = new DefaultMediaSourceFactory(dsFactory).createMediaSource(MediaItem.fromUri(Uri.parse(url)));
        if (boundTextureViewRef != null && boundTextureViewRef.get() != null) {
            exoPlayer.setVideoTextureView(boundTextureViewRef.get());
        }
        exoPlayer.setMediaSource(source, Math.max(0L, startPositionMs));
        exoPlayer.setPlayWhenReady(autoPlay);
        exoPlayer.prepare();
    }

    private void prepareMergedVideoAudioSource(
            YouTubeApiHelper.VideoStreamOption videoOpt,
            String audioUrl,
            long startPositionMs,
            boolean autoPlay) {
        ensureExoPlayer();
        if (videoOpt.hasAudio || audioUrl == null || audioUrl.isEmpty()) {
            prepareMediaSourceUrl(videoOpt.url, buildStreamHeaders(videoOpt.url, videoOpt.userAgent), startPositionMs, autoPlay);
            return;
        }
        DataSource.Factory videoDs = createCacheDataSourceFactory(buildStreamHeaders(videoOpt.url, videoOpt.userAgent));
        DataSource.Factory audioDs = createCacheDataSourceFactory(buildStreamHeaders(audioUrl));
        MediaSource videoSource = new ProgressiveMediaSource.Factory(videoDs)
                .createMediaSource(MediaItem.fromUri(Uri.parse(videoOpt.url)));
        MediaSource audioSource = new ProgressiveMediaSource.Factory(audioDs)
                .createMediaSource(MediaItem.fromUri(Uri.parse(audioUrl)));
        MergingMediaSource merged = new MergingMediaSource(videoSource, audioSource);
        if (boundTextureViewRef != null && boundTextureViewRef.get() != null) {
            exoPlayer.setVideoTextureView(boundTextureViewRef.get());
        }
        exoPlayer.setMediaSource(merged, Math.max(0L, startPositionMs));
        exoPlayer.setPlayWhenReady(autoPlay);
        exoPlayer.prepare();
    }

    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                pausePlayback();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        activeService = this;
        handler = new Handler(Looper.getMainLooper());
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);

        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ZezMusic:WakeLock");
            wakeLock.setReferenceCounted(false);
        }

        createNotificationChannel();
        ensureExoPlayer();

        try {
            mediaSession = new MediaSessionCompat(this, "ZezYMusicSession");
            mediaSession.setCallback(new MediaSessionCompat.Callback() {
                @Override public void onPlay() { resumePlayback(); }
                @Override public void onPause() { pausePlayback(); }
                @Override public void onSkipToNext() { MusicPlayerManager.getInstance().next(); }
                @Override public void onSkipToPrevious() { MusicPlayerManager.getInstance().previous(); }
                @Override public void onSeekTo(long pos) { seekTo((int) (pos / 1000L)); }
                @Override public void onStop() { stopPlayback(); stopSelf(); }
            });
            mediaSession.setActive(true);
        } catch (Exception e) {
            Log.e(TAG, "Error initializing MediaSessionCompat", e);
        }

        try {
            registerReceiver(noisyReceiver, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        } catch (Exception e) {
            Log.e(TAG, "Error registering noisy receiver", e);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "YMusic Playback", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Background playback controls for YMusic");
            channel.setShowBadge(false);
            channel.setSound(null, null);
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(channel);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) return START_NOT_STICKY;
        switch (intent.getAction()) {
            case ACTION_PLAY_TRACK:
                MusicTrack track = (MusicTrack) intent.getSerializableExtra(EXTRA_TRACK);
                isVideoModeActive = intent.getBooleanExtra(EXTRA_VIDEO_MODE, MusicPlayerManager.getInstance().isVideoMode());
                requestedQualityLabel = intent.getStringExtra(EXTRA_QUALITY_LABEL);
                if (requestedQualityLabel == null) requestedQualityLabel = "Auto";
                if (track != null) playTrack(track);
                break;
            case ACTION_RESUME:
                resumePlayback();
                break;
            case ACTION_PAUSE:
                pausePlayback();
                break;
            case ACTION_TOGGLE:
                if (isPlaying) pausePlayback(); else resumePlayback();
                break;
            case ACTION_NEXT:
                MusicPlayerManager.getInstance().next();
                break;
            case ACTION_PREV:
                MusicPlayerManager.getInstance().previous();
                break;
            case ACTION_SEEK:
                seekTo(intent.getIntExtra(EXTRA_SEEK_SECONDS, 0));
                break;
            case ACTION_SET_VIDEO_MODE: {
                boolean wantVideo = intent.getBooleanExtra(EXTRA_VIDEO_MODE, false);
                String qLabel = intent.getStringExtra(EXTRA_QUALITY_LABEL);
                if (qLabel != null) requestedQualityLabel = qLabel;
                boolean needVideoUpgrade = wantVideo && exoPlayer != null && exoPlayer.getVideoFormat() == null
                        && !isBuffering && currentVideoId != null;
                if (wantVideo != isVideoModeActive || needVideoUpgrade) {
                    isVideoModeActive = wantVideo;
                    switchModePreservingPosition();
                }
                break;
            }
            case ACTION_SWITCH_VIDEO_QUALITY: {
                String qLabel = intent.getStringExtra(EXTRA_QUALITY_LABEL);
                if (qLabel != null) {
                    requestedQualityLabel = qLabel;
                    isVideoModeActive = true;
                    switchModePreservingPosition();
                }
                break;
            }
            case ACTION_SET_PLAYBACK_PARAMS: {
                currentSpeed = Math.max(0.25f, Math.min(3.0f, intent.getFloatExtra(EXTRA_SPEED, 1.0f)));
                currentPitch = Math.max(0.5f, Math.min(2.0f, intent.getFloatExtra(EXTRA_PITCH, 1.0f)));
                if (exoPlayer != null) {
                    exoPlayer.setPlaybackParameters(new PlaybackParameters(currentSpeed, currentPitch));
                }
                break;
            }
            case ACTION_APPLY_AUDIO_FX:
                if (audioFxController != null) {
                    audioFxController.applySavedSettings(getApplicationContext());
                }
                break;
            case ACTION_STOP:
                stopPlayback();
                stopSelf();
                break;
        }
        return START_NOT_STICKY;
    }

    private void switchModePreservingPosition() {
        if (currentVideoId == null || exoPlayer == null) return;
        if (currentTrack != null && currentTrack.getLocalFilePath() != null) {
            File lf = new File(currentTrack.getLocalFilePath());
            if (lf.exists()) return;
        }
        playbackGeneration.incrementAndGet();
        final long posMs = Math.max(0L, exoPlayer.getCurrentPosition());
        final boolean wasPlaying = exoPlayer.getPlayWhenReady();
        final String vid = currentVideoId;
        MusicPlayerManager.getInstance().updatePlaybackState(wasPlaying, true);
        if (isVideoModeActive) {
            playOnlineVideo(vid, posMs, wasPlaying);
        } else {
            videoRenderedOnCurrentSurface = false;
            if (handler != null) handler.removeCallbacks(surfaceFrameRecoveryRunnable);
            if (currentResolvedAudioUrl != null && !currentResolvedAudioUrl.isEmpty()) {
                prepareMediaSourceUrl(currentResolvedAudioUrl, buildStreamHeaders(currentResolvedAudioUrl), posMs, wasPlaying);
            } else {
                playOnlineAudio(vid, posMs, wasPlaying);
            }
        }
    }

    private void playTrack(MusicTrack track) {
        final long gen = playbackGeneration.incrementAndGet();
        this.currentTrack = track;
        this.currentVideoId = track.getId();
        this.currentResolvedAudioUrl = null;
        this.isPlaying = false;
        this.isBuffering = true;
        this.playWhenReady = true;
        this.hasRetriedWithFallback = false;
        this.fallbackAttempts = 0;

        disarmBufferingWatchdog();
        stopProgressUpdates();
        requestAudioFocus();
        loadThumbnailBitmap(track.getThumbnailUrl());
        updateNotification();
        armBufferingWatchdog();

        int initialDur = parseDurationToSeconds(track.getDuration());
        MusicPlayerManager.getInstance().updatePlaybackState(false, true);
        MusicPlayerManager.getInstance().updateProgress(0, initialDur);

        if (track.getLocalFilePath() != null) {
            String lp = track.getLocalFilePath();
            if (lp.startsWith("content://")) {
                prepareLocalUri(Uri.parse(lp));
                return;
            } else {
                File localFile = new File(lp);
                if (!localFile.exists() || localFile.length() == 0) {
                    File altFile = com.zez.manager.music.download.MusicDownloadHelper.getDestinationFile(this, localFile.getName());
                    if (altFile.exists() && altFile.length() > 0) localFile = altFile;
                }
                if (localFile.exists() && localFile.length() > 0) {
                    prepareLocalUri(Uri.fromFile(localFile));
                    return;
                }
            }
        }

        if (isVideoModeActive) {
            playOnlineVideo(track.getId(), 0L, true);
        } else {
            playOnlineAudio(track.getId(), 0L, true);
        }
    }

    private void prepareLocalUri(Uri uri) {
        ensureExoPlayer();
        DefaultDataSource.Factory localFactory = new DefaultDataSource.Factory(getApplicationContext());
        MediaSource src = new DefaultMediaSourceFactory(localFactory).createMediaSource(MediaItem.fromUri(uri));
        if (boundTextureViewRef != null && boundTextureViewRef.get() != null) {
            exoPlayer.setVideoTextureView(boundTextureViewRef.get());
        }
        exoPlayer.setMediaSource(src, 0L);
        exoPlayer.setPlayWhenReady(true);
        exoPlayer.prepare();
    }

    private Map<String, String> buildStreamHeaders(String streamUrl) {
        return buildStreamHeaders(streamUrl, YouTubeApiHelper.getInstance().getStreamUserAgent(streamUrl));
    }

    private Map<String, String> buildStreamHeaders(String streamUrl, String explicitUa) {
        Map<String, String> headers = new HashMap<>();
        String ua = explicitUa != null ? explicitUa : YouTubeApiHelper.UA_ANDROID_VR;
        headers.put("User-Agent", ua);
        if (YouTubeApiHelper.UA_VISIONOS.equals(ua) || YouTubeApiHelper.getInstance().isVisionOsStream(streamUrl)) {
            headers.put("Origin", "https://www.youtube.com");
            headers.put("Referer", "https://www.youtube.com/");
        }
        return headers;
    }

    private void playOnlineAudio(String videoId, long startPosMs, boolean autoPlay) {
        final long gen = playbackGeneration.get();
        armBufferingWatchdog();
        String cachedUrl = YouTubeApiHelper.getInstance().getCachedAudioStreamIfValid(videoId);
        if (cachedUrl != null && !cachedUrl.isEmpty()) {
            currentResolvedAudioUrl = cachedUrl;
            MusicDownloadManager.getInstance().registerCapturedStreamUrl(videoId, cachedUrl);
            prepareMediaSourceUrl(cachedUrl, buildStreamHeaders(cachedUrl), startPosMs, autoPlay);
            return;
        }
        YouTubeApiHelper.getInstance().extractAudioStream(videoId, new YouTubeApiHelper.Callback<String>() {
            @Override
            public void onSuccess(String streamUrl) {
                if (currentVideoId == null || !currentVideoId.equals(videoId) || gen != playbackGeneration.get()) return;
                currentResolvedAudioUrl = streamUrl;
                MusicDownloadManager.getInstance().registerCapturedStreamUrl(videoId, streamUrl);
                prepareMediaSourceUrl(streamUrl, buildStreamHeaders(streamUrl), startPosMs, autoPlay);
            }

            @Override
            public void onError(Exception e) {
                if (currentVideoId == null || !currentVideoId.equals(videoId) || gen != playbackGeneration.get()) return;
                triggerPlaybackFallback(videoId, startPosMs, "Could not resolve audio stream");
            }
        });
    }

    private void playOnlineVideo(String videoId, long startPosMs, boolean autoPlay) {
        final long gen = playbackGeneration.get();
        armBufferingWatchdog();
        streamExecutor.execute(() -> {
            YouTubeApiHelper api = YouTubeApiHelper.getInstance();
            YouTubeApiHelper.VideoStreamOption opt = api.pickPreferredVideoOptionSync(videoId, requestedQualityLabel);
            String audioUrl = api.getCachedAudioStreamIfValid(videoId);
            if (audioUrl == null && opt != null && !opt.hasAudio) {
                audioUrl = api.getStreamUrlSync(videoId, true);
            }
            final String resolvedAudio = audioUrl;
            handler.post(() -> {
                if (currentVideoId == null || !currentVideoId.equals(videoId) || gen != playbackGeneration.get()) return;
                if (opt == null || opt.url == null) {
                    playOnlineAudio(videoId, startPosMs, autoPlay);
                    return;
                }
                if (resolvedAudio != null) {
                    currentResolvedAudioUrl = resolvedAudio;
                    MusicDownloadManager.getInstance().registerCapturedStreamUrl(videoId, resolvedAudio);
                }
                MusicPlayerManager.getInstance().setCurrentVideoQualityLabel(opt.qualityLabel);
                prepareMergedVideoAudioSource(opt, resolvedAudio, startPosMs, autoPlay);
            });
        });
    }

    private void resumePlayback() {
        playWhenReady = true;
        requestAudioFocus();
        ensureExoPlayer();
        if (exoPlayer.getPlaybackState() == Player.STATE_IDLE && currentTrack != null) {
            playTrack(currentTrack);
            return;
        }
        exoPlayer.setPlayWhenReady(true);
        exoPlayer.play();
        isPlaying = true;
        acquireWakeLock();
        MusicPlayerManager.getInstance().updatePlaybackState(true, false);
        updateNotification();
        startProgressUpdates();
    }

    private void pausePlayback() {
        disarmBufferingWatchdog();
        playWhenReady = false;
        resumeOnFocusGain = false;
        if (exoPlayer != null) {
            exoPlayer.pause();
        }
        isPlaying = false;
        releaseWakeLock();
        stopProgressUpdates();
        MusicPlayerManager.getInstance().updatePlaybackState(false, false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_DETACH);
        } else {
            stopForeground(false);
        }
        updateNotification();
    }

    private void seekTo(int seconds) {
        if (exoPlayer != null) {
            long targetMs = Math.max(0L, seconds * 1000L);
            exoPlayer.seekTo(targetMs);
            lastReportedPositionSeconds = seconds;
            long durMs = exoPlayer.getDuration();
            int dur = durMs > 0 && durMs != C.TIME_UNSET ? (int) (durMs / 1000L) : 0;
            MusicPlayerManager.getInstance().updateProgress(seconds, dur);
            syncMediaSessionPlaybackState(targetMs);
        }
    }

    private void stopPlayback() {
        playbackGeneration.incrementAndGet();
        disarmBufferingWatchdog();
        videoRenderedOnCurrentSurface = false;
        if (handler != null) handler.removeCallbacks(surfaceFrameRecoveryRunnable);
        playWhenReady = false;
        isBuffering = false;
        resumeOnFocusGain = false;
        currentVideoId = null;
        if (exoPlayer != null) {
            try {
                exoPlayer.stop();
                exoPlayer.clearMediaItems();
            } catch (Exception ignored) {}
        }
        stopProgressUpdates();
        isPlaying = false;
        releaseWakeLock();
        abandonAudioFocus();
        MusicPlayerManager.getInstance().clearFromServiceStop();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(NOTIFICATION_ID);
    }

    private void loadThumbnailBitmap(String url) {
        currentThumbnailBitmap = null;
        if (url == null || url.isEmpty()) return;
        Glide.with(this)
                .asBitmap()
                .load(url)
                .into(new CustomTarget<Bitmap>(256, 256) {
                    @Override
                    public void onResourceReady(@NonNull Bitmap resource, @Nullable Transition<? super Bitmap> transition) {
                        currentThumbnailBitmap = resource;
                        updateNotification();
                    }
                    @Override public void onLoadCleared(@Nullable Drawable placeholder) {}
                });
    }

    private void updateNotification() {
        if (currentTrack == null) return;

        Intent contentIntent = new Intent(this, MainActivity.class);
        contentIntent.putExtra("select_tab", "music");
        contentIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPendingIntent = PendingIntent.getActivity(
                this, 0, contentIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        PendingIntent prevPendingIntent = PendingIntent.getService(
                this, 1, new Intent(this, MusicPlayerService.class).setAction(ACTION_PREV),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent togglePendingIntent = PendingIntent.getService(
                this, 2, new Intent(this, MusicPlayerService.class).setAction(ACTION_TOGGLE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent nextPendingIntent = PendingIntent.getService(
                this, 3, new Intent(this, MusicPlayerService.class).setAction(ACTION_NEXT),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stopPendingIntent = PendingIntent.getService(
                this, 4, new Intent(this, MusicPlayerService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        int playPauseIcon = isPlaying ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play;
        String playPauseTitle = isPlaying ? "Pause" : "Play";

        if (mediaSession != null) {
            long posMs = exoPlayer != null ? Math.max(0L, exoPlayer.getCurrentPosition()) : (lastReportedPositionSeconds * 1000L);
            syncMediaSessionPlaybackState(posMs);
            long durationMs = parseDurationToSeconds(currentTrack.getDuration()) * 1000L;
            MediaMetadataCompat.Builder metaBuilder = new MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, currentTrack.getTitle())
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, currentTrack.getArtist())
                    .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, "YMusic")
                    .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, durationMs);
            if (currentThumbnailBitmap != null) {
                metaBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, currentThumbnailBitmap);
                metaBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ART, currentThumbnailBitmap);
            }
            mediaSession.setMetadata(metaBuilder.build());
        }

        MediaStyle mediaStyle = new MediaStyle()
                .setShowActionsInCompactView(0, 1, 2)
                .setShowCancelButton(true)
                .setCancelButtonIntent(stopPendingIntent);
        if (mediaSession != null) mediaStyle.setMediaSession(mediaSession.getSessionToken());

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_music)
                .setContentTitle(currentTrack.getTitle())
                .setContentText(currentTrack.getArtist())
                .setContentIntent(contentPendingIntent)
                .setDeleteIntent(stopPendingIntent)
                .setOngoing(isPlaying)
                .setOnlyAlertOnce(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setStyle(mediaStyle)
                .addAction(android.R.drawable.ic_media_previous, "Previous", prevPendingIntent)
                .addAction(playPauseIcon, playPauseTitle, togglePendingIntent)
                .addAction(android.R.drawable.ic_media_next, "Next", nextPendingIntent)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Close", stopPendingIntent);

        if (currentThumbnailBitmap != null) builder.setLargeIcon(currentThumbnailBitmap);

        Notification notification = builder.build();
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (isPlaying || isBuffering) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_DETACH);
            } else {
                stopForeground(false);
            }
            if (nm != null) nm.notify(NOTIFICATION_ID, notification);
        }
    }

    private void requestAudioFocus() {
        if (audioManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            audioFocusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attributes)
                    .setOnAudioFocusChangeListener(this, handler)
                    .build();
            audioManager.requestAudioFocus(audioFocusRequest);
        } else {
            audioManager.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        }
    }

    private void abandonAudioFocus() {
        if (audioManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioFocusRequest != null) {
            audioManager.abandonAudioFocusRequest(audioFocusRequest);
        } else {
            audioManager.abandonAudioFocus(this);
        }
    }

    @Override
    public void onAudioFocusChange(int focusChange) {
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS) {
            resumeOnFocusGain = false;
            pausePlayback();
        } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            if (isPlaying) {
                resumeOnFocusGain = true;
                pausePlayback();
            }
        } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
            if (resumeOnFocusGain) {
                resumeOnFocusGain = false;
                resumePlayback();
            }
        }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        if (!isPlaying) {
            stopPlayback();
            stopSelf();
        }
    }

    private void acquireWakeLock() {
        if (wakeLock != null && !wakeLock.isHeld()) {
            try { wakeLock.acquire(10 * 60 * 1000L); } catch (Exception ignored) {}
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            try { wakeLock.release(); } catch (Exception ignored) {}
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (activeService == this) activeService = null;
        stopPlayback();
        if (audioFxController != null) {
            audioFxController.release();
            audioFxController = null;
        }
        if (exoPlayer != null) {
            try { exoPlayer.release(); } catch (Exception ignored) {}
            exoPlayer = null;
        }
        streamExecutor.shutdownNow();
        try { unregisterReceiver(noisyReceiver); } catch (Exception ignored) {}
        if (mediaSession != null) {
            mediaSession.release();
            mediaSession = null;
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

package com.zez.app.music.player;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.zez.app.music.util.YouTubeApiHelper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Clean native TextureView + silent MediaPlayer video renderer for YMusic.
 * Renders only the raw video stream with zero YouTube overlays or timeline bars,
 * staying synchronized with MusicPlayerManager audio playback.
 */
public class NativeVideoPlayerController {
    private static final String TAG = "NativeVideoPlayer";

    private final Context context;
    private TextureView textureView;
    private ProgressBar loadingIndicator;
    private MediaPlayer mediaPlayer;
    private Surface surface;

    private String currentVideoId;
    private String currentQualityLabel = "Auto";
    private List<YouTubeApiHelper.VideoStreamOption> availableQualities;
    private boolean isPrepared = false;
    private boolean isPreparing = false;
    private int videoWidth = 16;
    private int videoHeight = 9;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public NativeVideoPlayerController(Context context) {
        this.context = context;
    }

    public String getCurrentQualityLabel() {
        return currentQualityLabel;
    }

    public void attachAndPlay(FrameLayout container, String videoId) {
        if (container == null || videoId == null || videoId.isEmpty()) return;
        boolean sameVideo = videoId.equals(this.currentVideoId);
        this.currentVideoId = videoId;

        if (textureView == null) {
            textureView = new TextureView(context);
            textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(@NonNull SurfaceTexture st, int width, int height) {
                    surface = new Surface(st);
                    if (mediaPlayer != null) {
                        try { mediaPlayer.setSurface(surface); } catch (Exception ignored) {}
                    }
                    applyAspectRatioTransform();
                }

                @Override
                public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture st, int width, int height) {
                    applyAspectRatioTransform();
                }

                @Override
                public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture st) {
                    if (mediaPlayer != null) {
                        try { mediaPlayer.setSurface(null); } catch (Exception ignored) {}
                    }
                    if (surface != null) {
                        surface.release();
                        surface = null;
                    }
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(@NonNull SurfaceTexture st) {}
            });
        }

        if (loadingIndicator == null) {
            loadingIndicator = new ProgressBar(context);
            loadingIndicator.setIndeterminate(true);
        }

        if (textureView.getParent() != container) {
            if (textureView.getParent() instanceof ViewGroup) {
                ((ViewGroup) textureView.getParent()).removeView(textureView);
            }
            if (loadingIndicator.getParent() instanceof ViewGroup) {
                ((ViewGroup) loadingIndicator.getParent()).removeView(loadingIndicator);
            }
            container.removeAllViews();
            container.addView(textureView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            container.addView(loadingIndicator, lp);
        }

        if (textureView.isAvailable() && surface == null) {
            surface = new Surface(textureView.getSurfaceTexture());
        }

        if (sameVideo && mediaPlayer != null && (isPrepared || isPreparing)) {
            if (surface != null) {
                try { mediaPlayer.setSurface(surface); } catch (Exception ignored) {}
            }
            setLoadingVisible(isPreparing);
            syncPlaybackState(MusicPlayerManager.getInstance().isPlaying());
            return;
        }

        loadAndPlayVideo(videoId, null);
    }

    private void loadAndPlayVideo(String videoId, YouTubeApiHelper.VideoStreamOption explicitOption) {
        setLoadingVisible(true);
        if (explicitOption != null) {
            startStream(videoId, explicitOption);
            return;
        }

        YouTubeApiHelper.getInstance().extractVideoQualities(videoId, new YouTubeApiHelper.Callback<List<YouTubeApiHelper.VideoStreamOption>>() {
            @Override
            public void onSuccess(List<YouTubeApiHelper.VideoStreamOption> options) {
                if (!videoId.equals(currentVideoId)) return;
                availableQualities = options;
                YouTubeApiHelper.VideoStreamOption chosen = pickDefaultQuality(options);
                if (chosen == null) {
                    setLoadingVisible(false);
                    Toast.makeText(context, "No video stream available for this track", Toast.LENGTH_SHORT).show();
                    return;
                }
                startStream(videoId, chosen);
            }

            @Override
            public void onError(Exception e) {
                if (!videoId.equals(currentVideoId)) return;
                setLoadingVisible(false);
                Toast.makeText(context, "Video unavailable: " + (e.getMessage() != null ? e.getMessage() : "Network error"), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private YouTubeApiHelper.VideoStreamOption pickDefaultQuality(List<YouTubeApiHelper.VideoStreamOption> options) {
        if (options == null || options.isEmpty()) return null;
        if (!"Auto".equals(currentQualityLabel)) {
            for (YouTubeApiHelper.VideoStreamOption o : options) {
                if (currentQualityLabel.equalsIgnoreCase(o.qualityLabel)) return o;
            }
        }
        // Prefer 480p or 360p for fast startup without stalling audio
        for (YouTubeApiHelper.VideoStreamOption o : options) {
            if (o.height == 480 || o.height == 360) return o;
        }
        return options.get(options.size() - 1);
    }

    private void startStream(String videoId, YouTubeApiHelper.VideoStreamOption opt) {
        releasePlayerOnly();
        currentQualityLabel = opt.qualityLabel;
        isPrepared = false;
        isPreparing = true;
        setLoadingVisible(true);

        try {
            mediaPlayer = new MediaPlayer();
            if (surface != null) {
                mediaPlayer.setSurface(surface);
            }
            mediaPlayer.setVolume(0f, 0f);
            mediaPlayer.setOnVideoSizeChangedListener((mp, w, h) -> {
                if (w > 0 && h > 0) {
                    videoWidth = w;
                    videoHeight = h;
                    applyAspectRatioTransform();
                }
            });
            mediaPlayer.setOnPreparedListener(mp -> {
                if (!videoId.equals(currentVideoId)) return;
                isPreparing = false;
                isPrepared = true;
                setLoadingVisible(false);
                int audioSec = MusicPlayerManager.getInstance().getCurrentSeconds();
                if (audioSec > 0) {
                    try { mp.seekTo(audioSec * 1000); } catch (Exception ignored) {}
                }
                if (MusicPlayerManager.getInstance().isPlaying()) {
                    try { mp.start(); } catch (Exception ignored) {}
                }
            });
            mediaPlayer.setOnErrorListener((mp, what, extra) -> {
                Log.w(TAG, "Native video MediaPlayer error what=" + what + " extra=" + extra);
                isPreparing = false;
                isPrepared = false;
                setLoadingVisible(false);
                return true;
            });

            Map<String, String> headers = new HashMap<>();
            headers.put("User-Agent", opt.userAgent != null ? opt.userAgent : YouTubeApiHelper.UA_ANDROID_VR);
            if (YouTubeApiHelper.UA_VISIONOS.equals(opt.userAgent)) {
                headers.put("Origin", "https://www.youtube.com");
                headers.put("Referer", "https://www.youtube.com/");
            }
            mediaPlayer.setDataSource(context.getApplicationContext(), Uri.parse(opt.url), headers);
            mediaPlayer.prepareAsync();
        } catch (Exception e) {
            Log.e(TAG, "Failed starting native video stream: " + e.getMessage(), e);
            isPreparing = false;
            isPrepared = false;
            setLoadingVisible(false);
        }
    }

    public void syncPlaybackState(boolean isPlaying) {
        if (mediaPlayer == null || !isPrepared) return;
        try {
            if (isPlaying && !mediaPlayer.isPlaying()) {
                mediaPlayer.start();
            } else if (!isPlaying && mediaPlayer.isPlaying()) {
                mediaPlayer.pause();
            }
        } catch (Exception ignored) {}
    }

    public void syncProgressSeconds(int audioSeconds) {
        if (mediaPlayer == null || !isPrepared) return;
        try {
            int vidMs = mediaPlayer.getCurrentPosition();
            int targetMs = audioSeconds * 1000;
            if (Math.abs(vidMs - targetMs) > 1500) {
                mediaPlayer.seekTo(targetMs);
            }
        } catch (Exception ignored) {}
    }

    public void showQualityPickerDialog(Context uiContext) {
        if (currentVideoId == null) return;
        if (availableQualities != null && !availableQualities.isEmpty()) {
            presentQualityList(uiContext, availableQualities);
            return;
        }
        Toast.makeText(uiContext, "Loading video qualities...", Toast.LENGTH_SHORT).show();
        YouTubeApiHelper.getInstance().extractVideoQualities(currentVideoId, new YouTubeApiHelper.Callback<List<YouTubeApiHelper.VideoStreamOption>>() {
            @Override
            public void onSuccess(List<YouTubeApiHelper.VideoStreamOption> options) {
                availableQualities = options;
                presentQualityList(uiContext, options);
            }

            @Override
            public void onError(Exception e) {
                Toast.makeText(uiContext, "Could not load video qualities", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void presentQualityList(Context uiContext, List<YouTubeApiHelper.VideoStreamOption> options) {
        if (options == null || options.isEmpty()) {
            Toast.makeText(uiContext, "No qualities available", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[options.size()];
        int checked = 0;
        for (int i = 0; i < options.size(); i++) {
            YouTubeApiHelper.VideoStreamOption o = options.get(i);
            labels[i] = o.qualityLabel + (o.qualityLabel.equalsIgnoreCase(currentQualityLabel) ? " (Active)" : "");
            if (o.qualityLabel.equalsIgnoreCase(currentQualityLabel)) {
                checked = i;
            }
        }
        new AlertDialog.Builder(uiContext)
                .setTitle("Video Quality")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    YouTubeApiHelper.VideoStreamOption selected = options.get(which);
                    Toast.makeText(uiContext, "Switching to " + selected.qualityLabel, Toast.LENGTH_SHORT).show();
                    startStream(currentVideoId, selected);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void applyAspectRatioTransform() {
        if (textureView == null || videoWidth <= 0 || videoHeight <= 0) return;
        int viewWidth = textureView.getWidth();
        int viewHeight = textureView.getHeight();
        if (viewWidth <= 0 || viewHeight <= 0) return;

        float aspectRatio = (float) videoHeight / (float) videoWidth;
        int newWidth;
        int newHeight;
        if (viewHeight > (int) (viewWidth * aspectRatio)) {
            newWidth = viewWidth;
            newHeight = (int) (viewWidth * aspectRatio);
        } else {
            newWidth = (int) (viewHeight / aspectRatio);
            newHeight = viewHeight;
        }
        int xoff = (viewWidth - newWidth) / 2;
        int yoff = (viewHeight - newHeight) / 2;

        Matrix txform = new Matrix();
        textureView.getTransform(txform);
        txform.setScale((float) newWidth / viewWidth, (float) newHeight / viewHeight);
        txform.postTranslate(xoff, yoff);
        textureView.setTransform(txform);
    }

    private void setLoadingVisible(boolean visible) {
        mainHandler.post(() -> {
            if (loadingIndicator != null) {
                loadingIndicator.setVisibility(visible ? android.view.View.VISIBLE : android.view.View.GONE);
            }
        });
    }

    private void releasePlayerOnly() {
        isPrepared = false;
        isPreparing = false;
        if (mediaPlayer != null) {
            try {
                mediaPlayer.reset();
                mediaPlayer.release();
            } catch (Exception ignored) {}
            mediaPlayer = null;
        }
    }

    public void release() {
        releasePlayerOnly();
        currentVideoId = null;
        setLoadingVisible(false);
    }
}

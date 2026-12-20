package com.zez.manager.music.player;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.TextureView;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.zez.manager.music.util.YouTubeApiHelper;

import java.util.List;

/**
 * Lightweight video viewport controller that binds directly to MusicPlayerService's
 * unified ExoPlayer instance — zero duplicate MediaPlayer, zero double network streams,
 * seamless Fit/Fill crop toggle and quality switching preserving exact millisecond position.
 */
public class NativeVideoPlayerController {
    private final Context context;
    private TextureView textureView;
    private ProgressBar loadingIndicator;

    private String currentVideoId;
    private List<YouTubeApiHelper.VideoStreamOption> availableQualities;
    private boolean fillCropMode = false;
    private int videoWidth = 16;
    private int videoHeight = 9;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public NativeVideoPlayerController(Context context) {
        this.context = context;
    }

    public String getCurrentQualityLabel() {
        return MusicPlayerManager.getInstance().getCurrentVideoQualityLabel();
    }

    public boolean isFillCropMode() {
        return fillCropMode;
    }

    public boolean toggleFillCropMode() {
        fillCropMode = !fillCropMode;
        applyAspectRatioTransform();
        return fillCropMode;
    }

    public void attachAndPlay(FrameLayout container, String videoId) {
        if (container == null || videoId == null || videoId.isEmpty()) return;
        this.currentVideoId = videoId;

        if (textureView == null) {
            textureView = new TextureView(context);
            textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(@NonNull SurfaceTexture st, int width, int height) {
                    MusicPlayerManager.getInstance().attachVideoTextureView(textureView);
                    applyAspectRatioTransform();
                }

                @Override
                public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture st, int width, int height) {
                    applyAspectRatioTransform();
                }

                @Override
                public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture st) {
                    MusicPlayerManager.getInstance().detachVideoTextureView(textureView);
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
            container.removeAllViews();
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER);
            container.addView(textureView, lp);

            FrameLayout.LayoutParams pLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            container.addView(loadingIndicator, pLp);
        }

        if (textureView.isAvailable()) {
            MusicPlayerManager.getInstance().attachVideoTextureView(textureView);
            applyAspectRatioTransform();
        }
        setLoadingVisible(MusicPlayerManager.getInstance().isBuffering());
    }

    public void onVideoSizeChanged(int width, int height) {
        if (width > 0 && height > 0) {
            this.videoWidth = width;
            this.videoHeight = height;
            mainHandler.post(this::applyAspectRatioTransform);
        }
    }

    public void syncPlaybackState(boolean isPlaying) {
        // Unified ExoPlayer in MusicPlayerService drives both audio and video automatically.
    }

    public void syncProgressSeconds(int audioSeconds) {
        // Unified ExoPlayer keeps audio and video in exact sync automatically.
    }

    public void setLoadingVisible(boolean visible) {
        mainHandler.post(() -> {
            if (loadingIndicator != null) {
                loadingIndicator.setVisibility(visible ? android.view.View.VISIBLE : android.view.View.GONE);
            }
        });
    }

    public void showQualityPickerDialog(Context uiContext) {
        if (currentVideoId == null) return;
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
            Toast.makeText(uiContext, "No video qualities available", Toast.LENGTH_SHORT).show();
            return;
        }
        String activeLabel = getCurrentQualityLabel();
        String[] labels = new String[options.size()];
        int checked = 0;
        for (int i = 0; i < options.size(); i++) {
            YouTubeApiHelper.VideoStreamOption o = options.get(i);
            labels[i] = o.qualityLabel + (o.hasAudio ? "" : " (HD)");
            if (o.qualityLabel.equalsIgnoreCase(activeLabel)) checked = i;
        }
        new AlertDialog.Builder(uiContext)
                .setTitle("Video Quality")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    YouTubeApiHelper.VideoStreamOption selected = options.get(which);
                    Toast.makeText(uiContext, "Switching to " + selected.qualityLabel, Toast.LENGTH_SHORT).show();
                    MusicPlayerManager.getInstance().switchVideoQuality(selected.qualityLabel);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void applyAspectRatioTransform() {
        if (textureView == null || videoWidth <= 0 || videoHeight <= 0) return;
        int viewWidth = textureView.getWidth();
        int viewHeight = textureView.getHeight();
        if (viewWidth <= 0 || viewHeight <= 0) return;

        float viewRatio = (float) viewWidth / (float) viewHeight;
        float videoRatio = (float) videoWidth / (float) videoHeight;
        float scaleX = 1f;
        float scaleY = 1f;

        if (fillCropMode) {
            if (videoRatio > viewRatio) {
                scaleX = videoRatio / viewRatio;
            } else {
                scaleY = viewRatio / videoRatio;
            }
        } else {
            if (videoRatio > viewRatio) {
                scaleY = viewRatio / videoRatio;
            } else {
                scaleX = videoRatio / viewRatio;
            }
        }

        Matrix matrix = new Matrix();
        matrix.setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f);
        textureView.setTransform(matrix);
    }

    public void release() {
        if (textureView != null) {
            MusicPlayerManager.getInstance().detachVideoTextureView(textureView);
        }
        currentVideoId = null;
        setLoadingVisible(false);
    }
}

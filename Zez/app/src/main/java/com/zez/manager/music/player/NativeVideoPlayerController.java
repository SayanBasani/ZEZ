package com.zez.manager.music.player;

import android.app.Activity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import android.app.Dialog;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.zez.manager.R;
import com.zez.manager.music.model.MusicTrack;
import com.zez.manager.music.util.YouTubeApiHelper;

import java.util.List;
import java.util.Locale;

/**
 * Unified ExoPlayer video viewport controller supporting:
 * - Zero-stale-surface fresh TextureView mounting across sheet minimize/reopen & Audio/Video toggles
 * - Seamless Landscape & Portrait fullscreen video mode with interactive HUD controls
 * - Fit/Fill aspect ratio transform preserved across orientation switches
 */
public class NativeVideoPlayerController {
    private static final long HUD_AUTO_HIDE_MS = 3500L;

    public interface FullscreenExitListener {
        void onFullscreenExited(boolean fillMode);
    }

    private final Context context;
    private TextureView textureView;
    private FrameLayout activeContainer;
    private ProgressBar loadingIndicator;

    private String currentVideoId;
    private List<YouTubeApiHelper.VideoStreamOption> availableQualities;
    private boolean fillCropMode = false;
    private int videoWidth = 16;
    private int videoHeight = 9;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    // Fullscreen state
    private Dialog fullscreenDialog;
    private FrameLayout fullscreenVideoContainer;
    private View fsControlsOverlay;
    private TextView tvFsTitle;
    private TextView tvFsArtist;
    private TextView btnFsFitFill;
    private TextView tvFsQuality;
    private TextView tvFsOrientationLabel;
    private ImageButton btnFsPlayPause;
    private SeekBar sbFsProgress;
    private TextView tvFsCurrentTime;
    private TextView tvFsTotalTime;
    private boolean fsUserSeeking = false;
    private boolean fsLandscape = true;
    private boolean reattachInlineOnFsDismiss = true;
    private int savedActivityOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
    private final Runnable hideHudRunnable = this::hideFullscreenHud;

    private final View.OnLayoutChangeListener containerLayoutListener =
            (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                if ((right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)) {
                    applyAspectRatioTransform();
                }
            };

    public NativeVideoPlayerController(Context context) {
        this.context = context;
    }

    /**
     * Pure helper to pick initial fullscreen orientation from video dimensions.
     * Wide/square videos default to landscape; vertical videos default to portrait.
     */
    public static boolean shouldStartFullscreenInLandscape(int width, int height) {
        if (width <= 0 || height <= 0) return true;
        return width >= height;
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
        if (btnFsFitFill != null) {
            btnFsFitFill.setText(fillCropMode ? "Fill" : "Fit");
        }
        return fillCropMode;
    }

    public boolean isFullscreen() {
        return fullscreenDialog != null && fullscreenDialog.isShowing();
    }

    public void attachAndPlay(FrameLayout container, String videoId) {
        if (container == null || videoId == null || videoId.isEmpty()) return;
        this.currentVideoId = videoId;

        boolean needFreshSurface = (textureView == null
                || textureView.getParent() != container
                || !textureView.isAvailable());

        if (needFreshSurface) {
            mountFreshTextureView(container);
        } else {
            this.activeContainer = container;
            MusicPlayerManager.getInstance().attachVideoTextureView(textureView);
            applyAspectRatioTransform();
        }
        setLoadingVisible(MusicPlayerManager.getInstance().isBuffering());
    }

    /**
     * Called from onResume or when restoring the visible video viewport after minimize/backgrounding.
     */
    public void ensureSurfaceAttached(FrameLayout inlineContainer, String videoId) {
        if (videoId == null || videoId.isEmpty()) return;
        if (isFullscreen() && fullscreenVideoContainer != null) {
            attachAndPlay(fullscreenVideoContainer, videoId);
            syncFullscreenTrackUi(MusicPlayerManager.getInstance().getCurrentTrack());
            syncFullscreenPlaybackUi(MusicPlayerManager.getInstance().isPlaying());
            return;
        }
        if (inlineContainer != null && inlineContainer.getVisibility() == View.VISIBLE) {
            attachAndPlay(inlineContainer, videoId);
        }
    }

    private void mountFreshTextureView(FrameLayout container) {
        detachAndClearTextureView();
        if (activeContainer != null && activeContainer != container) {
            activeContainer.removeOnLayoutChangeListener(containerLayoutListener);
        }
        activeContainer = container;
        container.removeOnLayoutChangeListener(containerLayoutListener);
        container.addOnLayoutChangeListener(containerLayoutListener);
        container.removeAllViews();

        final TextureView freshTv = new TextureView(context);
        freshTv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(@NonNull SurfaceTexture st, int width, int height) {
                if (textureView == freshTv) {
                    MusicPlayerManager.getInstance().attachVideoTextureView(freshTv);
                    applyAspectRatioTransform();
                }
            }

            @Override
            public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture st, int width, int height) {
                if (textureView == freshTv) {
                    applyAspectRatioTransform();
                }
            }

            @Override
            public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture st) {
                MusicPlayerManager.getInstance().detachVideoTextureView(freshTv);
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(@NonNull SurfaceTexture st) {}
        });
        textureView = freshTv;

        if (loadingIndicator == null) {
            loadingIndicator = new ProgressBar(context);
            loadingIndicator.setIndeterminate(true);
        } else if (loadingIndicator.getParent() instanceof ViewGroup) {
            ((ViewGroup) loadingIndicator.getParent()).removeView(loadingIndicator);
        }

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER);
        container.addView(freshTv, lp);

        FrameLayout.LayoutParams pLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        container.addView(loadingIndicator, pLp);

        if (freshTv.isAvailable()) {
            MusicPlayerManager.getInstance().attachVideoTextureView(freshTv);
            applyAspectRatioTransform();
        }
    }

    private void detachAndClearTextureView() {
        if (textureView != null) {
            TextureView old = textureView;
            textureView = null;
            MusicPlayerManager.getInstance().detachVideoTextureView(old);
            if (old.getParent() instanceof ViewGroup) {
                ((ViewGroup) old.getParent()).removeView(old);
            }
        }
    }

    public void enterFullscreen(
            Activity activity,
            FrameLayout inlineContainer,
            FullscreenExitListener exitListener) {
        if (activity == null || activity.isFinishing() || inlineContainer == null) return;
        MusicTrack current = MusicPlayerManager.getInstance().getCurrentTrack();
        if (current == null) return;
        this.currentVideoId = current.getId();

        if (isFullscreen()) return;

        reattachInlineOnFsDismiss = true;
        savedActivityOrientation = activity.getRequestedOrientation();
        fsLandscape = shouldStartFullscreenInLandscape(videoWidth, videoHeight);

        fullscreenDialog = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        View fsRoot = activity.getLayoutInflater().inflate(R.layout.dialog_ymusic_fullscreen_video, null);
        fullscreenDialog.setContentView(fsRoot);

        Window win = fullscreenDialog.getWindow();
        if (win != null) {
            win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            win.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                WindowManager.LayoutParams wlp = win.getAttributes();
                wlp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                win.setAttributes(wlp);
            }
            WindowCompat.setDecorFitsSystemWindows(win, false);
            WindowInsetsControllerCompat insets = WindowCompat.getInsetsController(win, win.getDecorView());
            if (insets != null) {
                insets.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                insets.hide(WindowInsetsCompat.Type.systemBars());
            }
        }

        bindFullscreenViews(activity, fsRoot);
        applyFullscreenOrientation(activity);
        syncFullscreenTrackUi(current);
        syncFullscreenPlaybackUi(MusicPlayerManager.getInstance().isPlaying());

        fullscreenDialog.setOnDismissListener(dialog -> {
            mainHandler.removeCallbacks(hideHudRunnable);
            try {
                activity.setRequestedOrientation(savedActivityOrientation);
            } catch (Exception ignored) {}

            detachAndClearTextureView();
            fullscreenVideoContainer = null;
            fsControlsOverlay = null;
            tvFsTitle = null;
            tvFsArtist = null;
            btnFsFitFill = null;
            tvFsQuality = null;
            tvFsOrientationLabel = null;
            btnFsPlayPause = null;
            sbFsProgress = null;
            tvFsCurrentTime = null;
            tvFsTotalTime = null;
            fullscreenDialog = null;

            if (reattachInlineOnFsDismiss && !activity.isFinishing() && MusicPlayerManager.getInstance().isVideoMode()) {
                MusicTrack latest = MusicPlayerManager.getInstance().getCurrentTrack();
                if (latest != null) {
                    attachAndPlay(inlineContainer, latest.getId());
                }
                if (exitListener != null) {
                    exitListener.onFullscreenExited(fillCropMode);
                }
            }
        });

        fullscreenDialog.show();
        attachAndPlay(fullscreenVideoContainer, current.getId());
        scheduleHudAutoHide();
    }

    private void bindFullscreenViews(Activity activity, View fsRoot) {
        fullscreenVideoContainer = fsRoot.findViewById(R.id.fs_video_container);
        fsControlsOverlay = fsRoot.findViewById(R.id.fs_controls_overlay);
        tvFsTitle = fsRoot.findViewById(R.id.tv_fs_title);
        tvFsArtist = fsRoot.findViewById(R.id.tv_fs_artist);
        btnFsFitFill = fsRoot.findViewById(R.id.btn_fs_fit_fill);
        tvFsQuality = fsRoot.findViewById(R.id.tv_fs_quality);
        tvFsOrientationLabel = fsRoot.findViewById(R.id.tv_fs_orientation_label);
        btnFsPlayPause = fsRoot.findViewById(R.id.btn_fs_play_pause);
        sbFsProgress = fsRoot.findViewById(R.id.sb_fs_progress);
        tvFsCurrentTime = fsRoot.findViewById(R.id.tv_fs_current_time);
        tvFsTotalTime = fsRoot.findViewById(R.id.tv_fs_total_time);

        View.OnClickListener exitClick = v -> exitFullscreen();
        fsRoot.findViewById(R.id.btn_fs_back).setOnClickListener(exitClick);
        fsRoot.findViewById(R.id.btn_fs_exit).setOnClickListener(exitClick);

        if (fullscreenVideoContainer != null) {
            fullscreenVideoContainer.setOnClickListener(v -> toggleFullscreenHud());
        }
        if (fsControlsOverlay != null) {
            fsControlsOverlay.setOnClickListener(v -> toggleFullscreenHud());
        }

        if (btnFsFitFill != null) {
            btnFsFitFill.setText(fillCropMode ? "Fill" : "Fit");
            btnFsFitFill.setOnClickListener(v -> {
                toggleFillCropMode();
                scheduleHudAutoHide();
            });
        }
        if (tvFsQuality != null) {
            tvFsQuality.setText(getCurrentQualityLabel());
            tvFsQuality.setOnClickListener(v -> {
                showQualityPickerDialog(activity);
                scheduleHudAutoHide();
            });
        }

        View btnOrientation = fsRoot.findViewById(R.id.btn_fs_orientation);
        if (btnOrientation != null) {
            btnOrientation.setOnClickListener(v -> {
                fsLandscape = !fsLandscape;
                applyFullscreenOrientation(activity);
                scheduleHudAutoHide();
            });
        }

        if (btnFsPlayPause != null) {
            btnFsPlayPause.setOnClickListener(v -> {
                MusicPlayerManager.getInstance().togglePlayPause();
                scheduleHudAutoHide();
            });
        }
        fsRoot.findViewById(R.id.btn_fs_prev).setOnClickListener(v -> {
            MusicPlayerManager.getInstance().previous();
            scheduleHudAutoHide();
        });
        fsRoot.findViewById(R.id.btn_fs_next).setOnClickListener(v -> {
            MusicPlayerManager.getInstance().next();
            scheduleHudAutoHide();
        });
        fsRoot.findViewById(R.id.btn_fs_rew10).setOnClickListener(v -> {
            MusicPlayerManager.getInstance().seekBySeconds(-10);
            scheduleHudAutoHide();
        });
        fsRoot.findViewById(R.id.btn_fs_fwd10).setOnClickListener(v -> {
            MusicPlayerManager.getInstance().seekBySeconds(10);
            scheduleHudAutoHide();
        });

        if (sbFsProgress != null) {
            sbFsProgress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser && tvFsCurrentTime != null) {
                        tvFsCurrentTime.setText(formatSeconds(progress));
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                    fsUserSeeking = true;
                    mainHandler.removeCallbacks(hideHudRunnable);
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    fsUserSeeking = false;
                    MusicPlayerManager.getInstance().seekTo(seekBar.getProgress());
                    scheduleHudAutoHide();
                }
            });
        }
    }

    private void applyFullscreenOrientation(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        activity.setRequestedOrientation(
                fsLandscape ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        : ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
        if (tvFsOrientationLabel != null) {
            tvFsOrientationLabel.setText(fsLandscape ? "Portrait" : "Landscape");
        }
        mainHandler.postDelayed(this::applyAspectRatioTransform, 120L);
    }

    private void toggleFullscreenHud() {
        if (fsControlsOverlay == null) return;
        if (fsControlsOverlay.getVisibility() == View.VISIBLE) {
            hideFullscreenHud();
        } else {
            fsControlsOverlay.setVisibility(View.VISIBLE);
            scheduleHudAutoHide();
        }
    }

    private void hideFullscreenHud() {
        mainHandler.removeCallbacks(hideHudRunnable);
        if (fsControlsOverlay != null && MusicPlayerManager.getInstance().isPlaying()) {
            fsControlsOverlay.setVisibility(View.GONE);
        }
    }

    private void scheduleHudAutoHide() {
        mainHandler.removeCallbacks(hideHudRunnable);
        if (MusicPlayerManager.getInstance().isPlaying()) {
            mainHandler.postDelayed(hideHudRunnable, HUD_AUTO_HIDE_MS);
        }
    }

    public void exitFullscreen() {
        reattachInlineOnFsDismiss = true;
        if (fullscreenDialog != null && fullscreenDialog.isShowing()) {
            fullscreenDialog.dismiss();
        }
    }

    public void onTrackChanged(MusicTrack track) {
        if (track == null) return;
        this.currentVideoId = track.getId();
        if (isFullscreen()) {
            syncFullscreenTrackUi(track);
            if (fullscreenVideoContainer != null) {
                attachAndPlay(fullscreenVideoContainer, track.getId());
            }
        }
    }

    private void syncFullscreenTrackUi(MusicTrack track) {
        if (track == null) return;
        if (tvFsTitle != null) tvFsTitle.setText(track.getTitle());
        if (tvFsArtist != null) tvFsArtist.setText(track.getArtist());
        if (tvFsQuality != null) tvFsQuality.setText(getCurrentQualityLabel());
        if (btnFsFitFill != null) btnFsFitFill.setText(fillCropMode ? "Fill" : "Fit");
    }

    public void onVideoSizeChanged(int width, int height) {
        if (width > 0 && height > 0) {
            this.videoWidth = width;
            this.videoHeight = height;
            mainHandler.post(this::applyAspectRatioTransform);
        }
    }

    public void syncPlaybackState(boolean isPlaying) {
        syncFullscreenPlaybackUi(isPlaying);
    }

    private void syncFullscreenPlaybackUi(boolean isPlaying) {
        if (btnFsPlayPause != null) {
            btnFsPlayPause.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play_arrow);
        }
        if (tvFsQuality != null) {
            tvFsQuality.setText(getCurrentQualityLabel());
        }
        if (!isPlaying && fsControlsOverlay != null) {
            mainHandler.removeCallbacks(hideHudRunnable);
            fsControlsOverlay.setVisibility(View.VISIBLE);
        } else if (isPlaying && isFullscreen() && fsControlsOverlay != null
                && fsControlsOverlay.getVisibility() == View.VISIBLE) {
            scheduleHudAutoHide();
        }
    }

    public void syncProgressSeconds(int currentSeconds, int totalSeconds) {
        if (!isFullscreen()) return;
        if (totalSeconds > 0 && sbFsProgress != null && !fsUserSeeking) {
            sbFsProgress.setMax(totalSeconds);
            sbFsProgress.setProgress(currentSeconds);
            if (tvFsCurrentTime != null) tvFsCurrentTime.setText(formatSeconds(currentSeconds));
            if (tvFsTotalTime != null) tvFsTotalTime.setText(formatSeconds(totalSeconds));
        } else if (tvFsCurrentTime != null && !fsUserSeeking) {
            tvFsCurrentTime.setText(formatSeconds(currentSeconds));
        }
    }

    public void setLoadingVisible(boolean visible) {
        mainHandler.post(() -> {
            if (loadingIndicator != null) {
                loadingIndicator.setVisibility(visible ? View.VISIBLE : View.GONE);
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
        new MaterialAlertDialogBuilder(uiContext)
                .setTitle("Video Quality")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    YouTubeApiHelper.VideoStreamOption selected = options.get(which);
                    Toast.makeText(uiContext, "Switching to " + selected.qualityLabel, Toast.LENGTH_SHORT).show();
                    MusicPlayerManager.getInstance().switchVideoQuality(selected.qualityLabel);
                    if (tvFsQuality != null) tvFsQuality.setText(selected.qualityLabel);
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

    private static String formatSeconds(int totalSecs) {
        int m = Math.max(0, totalSecs) / 60;
        int s = Math.max(0, totalSecs) % 60;
        return String.format(Locale.US, "%d:%02d", m, s);
    }

    public void release() {
        reattachInlineOnFsDismiss = false;
        mainHandler.removeCallbacks(hideHudRunnable);
        if (fullscreenDialog != null && fullscreenDialog.isShowing()) {
            fullscreenDialog.dismiss();
        }
        if (activeContainer != null) {
            activeContainer.removeOnLayoutChangeListener(containerLayoutListener);
            activeContainer = null;
        }
        detachAndClearTextureView();
        currentVideoId = null;
        setLoadingVisible(false);
    }
}

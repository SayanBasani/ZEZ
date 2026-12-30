package com.zez.app.util;

import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.Locale;

/**
 * Single-instance voice note playback manager so only one audio bubble plays at a time.
 */
public class VoiceNotePlayer {
    public interface Listener {
        void onStateChanged(String activeMessageId, boolean isPlaying, int positionMs, int durationMs);
    }

    private static final float[] SPEEDS = {1.0f, 1.5f, 2.0f};
    private static volatile VoiceNotePlayer instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private String activeMessageId;
    private String activeSourceUrl;
    private boolean isPlaying = false;
    private boolean isPreparing = false;
    private int durationMs = 0;
    private int positionMs = 0;
    private int speedIndex = 0;
    private Listener listener;

    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            if (player != null && isPlaying) {
                try {
                    positionMs = Math.max(0, player.getCurrentPosition());
                    if (durationMs <= 0) durationMs = Math.max(0, player.getDuration());
                } catch (Exception ignored) {}
                emit();
                handler.postDelayed(this, 100L);
            }
        }
    };

    public static synchronized VoiceNotePlayer getInstance() {
        if (instance == null) {
            instance = new VoiceNotePlayer();
        }
        return instance;
    }

    private VoiceNotePlayer() {}

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public String getActiveMessageId() {
        return activeMessageId;
    }

    public boolean isPlayingMessage(String messageId) {
        return isPlaying && messageId != null && messageId.equals(activeMessageId);
    }

    public float getProgressFor(String messageId) {
        if (messageId == null || !messageId.equals(activeMessageId) || durationMs <= 0) return 0f;
        return Math.max(0f, Math.min(1f, (float) positionMs / durationMs));
    }

    public int getDisplayDurationMsFor(String messageId) {
        if (messageId != null && messageId.equals(activeMessageId)) {
            return isPlaying || positionMs > 0 ? positionMs : durationMs;
        }
        return 0;
    }

    public float getCurrentSpeed() {
        return SPEEDS[speedIndex];
    }

    public float cycleSpeed() {
        speedIndex = (speedIndex + 1) % SPEEDS.length;
        float next = SPEEDS[speedIndex];
        applySpeedIfSupported(next);
        emit();
        return next;
    }

    public static String formatSpeedLabel(float speed) {
        if (Math.abs(speed - 1.5f) < 0.05f) return "1.5x";
        if (Math.abs(speed - 2.0f) < 0.05f) return "2x";
        return "1x";
    }

    public static String formatMs(int ms) {
        int totalSec = Math.max(0, ms / 1000);
        int mins = totalSec / 60;
        int secs = totalSec % 60;
        return String.format(Locale.getDefault(), "%d:%02d", mins, secs);
    }

    public void toggle(String messageId, String sourceUrl) {
        if (messageId == null || sourceUrl == null || sourceUrl.trim().isEmpty()) return;
        if (messageId.equals(activeMessageId) && sourceUrl.equals(activeSourceUrl) && player != null && !isPreparing) {
            if (isPlaying) {
                try { player.pause(); } catch (Exception ignored) {}
                isPlaying = false;
                handler.removeCallbacks(progressTick);
                emit();
            } else {
                try {
                    applySpeedIfSupported(SPEEDS[speedIndex]);
                    player.start();
                    isPlaying = true;
                    handler.post(progressTick);
                    emit();
                } catch (Exception e) {
                    stopAndRelease();
                }
            }
            return;
        }

        stopAndRelease();
        activeMessageId = messageId;
        activeSourceUrl = sourceUrl;
        isPreparing = true;
        durationMs = 0;
        positionMs = 0;
        emit();

        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            mp.setDataSource(sourceUrl);
            mp.setOnPreparedListener(ready -> {
                if (player != ready) {
                    ready.release();
                    return;
                }
                isPreparing = false;
                durationMs = Math.max(0, ready.getDuration());
                applySpeedIfSupported(SPEEDS[speedIndex]);
                ready.start();
                isPlaying = true;
                handler.post(progressTick);
                emit();
            });
            mp.setOnCompletionListener(done -> {
                if (player != done) return;
                handler.removeCallbacks(progressTick);
                isPlaying = false;
                positionMs = 0;
                try { done.seekTo(0); } catch (Exception ignored) {}
                emit();
            });
            mp.setOnErrorListener((errMp, what, extra) -> {
                if (player == errMp) stopAndRelease();
                return true;
            });
            player = mp;
            mp.prepareAsync();
        } catch (Exception e) {
            stopAndRelease();
        }
    }

    public void seekTo(String messageId, float fraction) {
        if (player == null || isPreparing || messageId == null || !messageId.equals(activeMessageId) || durationMs <= 0) return;
        int target = Math.max(0, Math.min(durationMs, Math.round(durationMs * fraction)));
        try {
            player.seekTo(target);
            positionMs = target;
            emit();
        } catch (Exception ignored) {}
    }

    public void stopAndRelease() {
        handler.removeCallbacks(progressTick);
        String prevId = activeMessageId;
        isPlaying = false;
        isPreparing = false;
        positionMs = 0;
        durationMs = 0;
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
        activeMessageId = null;
        activeSourceUrl = null;
        if (prevId != null && listener != null) {
            listener.onStateChanged(prevId, false, 0, 0);
        }
    }

    private void applySpeedIfSupported(float speed) {
        if (player == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        try {
            PlaybackParams params = player.getPlaybackParams();
            params.setSpeed(speed);
            player.setPlaybackParams(params);
        } catch (Exception ignored) {}
    }

    private void emit() {
        if (listener != null && activeMessageId != null) {
            listener.onStateChanged(activeMessageId, isPlaying, positionMs, durationMs);
        }
    }
}

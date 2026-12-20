package com.zez.manager.music.player;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.TextureView;

import androidx.core.content.ContextCompat;

import com.zez.manager.music.model.MusicTrack;
import com.zez.manager.music.util.MusicHistoryManager;
import com.zez.manager.music.util.MusicRecommendationEngine;
import com.zez.manager.music.util.YouTubeApiHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Central YMusic Playback & Smart Radio Manager.
 * Guarantees non-repeating smart Up-Next radio queuing, pre-resolution of next track stream,
 * speed/pitch, sleep-timer live countdown, and unified ExoPlayer audio/video surface coordination.
 */
public class MusicPlayerManager {
    private static final String TAG = "MusicPlayerManager";
    private static MusicPlayerManager instance;

    public static final int REPEAT_MODE_NONE = 0;
    public static final int REPEAT_MODE_ALL = 1;
    public static final int REPEAT_MODE_ONE = 2;

    public interface PlayerListener {
        void onTrackChanged(MusicTrack track);
        void onPlaybackStateChanged(boolean isPlaying, boolean isBuffering);
        void onProgressUpdate(int currentSeconds, int totalSeconds);
        void onError(String error);
        default void onQueueChanged(List<MusicTrack> queue, int currentIndex) {}
        default void onVideoModeChanged(boolean isVideoMode) {}
        default void onVideoSizeChanged(int width, int height) {}
        default void onSleepTimerTick(long remainingMs) {}
    }

    private final List<MusicTrack> queue = new ArrayList<>();
    private final Set<String> playedSessionIds = new HashSet<>();
    private final Set<String> playedTitleKeys = new HashSet<>();
    private int currentIndex = -1;
    private MusicTrack currentTrack;
    private boolean isPlaying = false;
    private boolean isBuffering = false;
    private int currentSeconds = 0;
    private int totalSeconds = 0;
    private int repeatMode = REPEAT_MODE_NONE;
    private boolean isShuffle = false;
    private boolean isVideoMode = false;
    private boolean autoPlaySimilar = true;
    private String currentVideoQualityLabel = "Auto";
    private float playbackSpeed = 1.0f;
    private float playbackPitch = 1.0f;

    private final CopyOnWriteArrayList<PlayerListener> listeners = new CopyOnWriteArrayList<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private long sleepTimerEndMs = 0L;
    private boolean sleepAfterCurrentTrack = false;
    private Runnable sleepTickerRunnable;
    private Context appContext;
    private volatile boolean isFetchingRelated = false;

    private MusicPlayerManager() {}

    public static synchronized MusicPlayerManager getInstance() {
        if (instance == null) {
            instance = new MusicPlayerManager();
        }
        return instance;
    }

    public void init(Context context) {
        if (this.appContext == null && context != null) {
            this.appContext = context.getApplicationContext();
        }
    }

    public void registerListener(PlayerListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
            if (currentTrack != null) listener.onTrackChanged(currentTrack);
            listener.onPlaybackStateChanged(isPlaying, isBuffering);
            listener.onProgressUpdate(currentSeconds, totalSeconds);
            listener.onQueueChanged(new ArrayList<>(queue), currentIndex);
            listener.onVideoModeChanged(isVideoMode);
            listener.onSleepTimerTick(getSleepTimerRemainingMs());
        }
    }

    public void unregisterListener(PlayerListener listener) {
        if (listener != null) listeners.remove(listener);
    }

    public synchronized void playTrack(MusicTrack track) {
        if (track == null) return;
        queue.clear();
        playedSessionIds.clear();
        playedTitleKeys.clear();
        queue.add(track);
        currentIndex = 0;
        playCurrentTrack();
        notifyQueueChanged();
        fetchAndAppendRelatedRadio(track, false);
    }

    public synchronized void playQueue(List<MusicTrack> tracks, int startIndex) {
        if (tracks == null || tracks.isEmpty()) return;
        queue.clear();
        playedSessionIds.clear();
        playedTitleKeys.clear();
        queue.addAll(tracks);
        currentIndex = (startIndex >= 0 && startIndex < queue.size()) ? startIndex : 0;
        playCurrentTrack();
        notifyQueueChanged();
        if (autoPlaySimilar && (queue.size() - currentIndex) <= 3 && currentTrack != null) {
            fetchAndAppendRelatedRadio(currentTrack, false);
        }
    }

    private void recordPlayedInSession(MusicTrack track) {
        if (track == null) return;
        if (track.getId() != null) playedSessionIds.add(track.getId());
        String key = MusicRecommendationEngine.normalizeTitleKey(track.getTitle());
        if (key.length() >= 4) playedTitleKeys.add(key);
    }

    private void fetchAndAppendRelatedRadio(MusicTrack seedTrack, boolean advanceWhenLoaded) {
        if (seedTrack == null || seedTrack.getId() == null || seedTrack.getId().isEmpty() || isFetchingRelated) {
            return;
        }
        isFetchingRelated = true;
        final Set<String> exclIds;
        final Set<String> exclTitles;
        synchronized (this) {
            exclIds = new HashSet<>(playedSessionIds);
            exclTitles = new HashSet<>(playedTitleKeys);
            for (MusicTrack q : queue) {
                if (q == null) continue;
                if (q.getId() != null) exclIds.add(q.getId());
                String k = MusicRecommendationEngine.normalizeTitleKey(q.getTitle());
                if (k.length() >= 4) exclTitles.add(k);
            }
        }

        YouTubeApiHelper.getInstance().getSmartUpNextTracks(
                appContext,
                seedTrack.getId(),
                seedTrack.getArtist(),
                exclIds,
                exclTitles,
                new YouTubeApiHelper.Callback<List<MusicTrack>>() {
                    @Override
                    public void onSuccess(List<MusicTrack> related) {
                        isFetchingRelated = false;
                        if (related == null || related.isEmpty()) return;
                        boolean addedAny = false;
                        int startNextIdx = -1;
                        synchronized (MusicPlayerManager.this) {
                            Set<String> existing = new HashSet<>();
                            for (MusicTrack q : queue) {
                                if (q != null && q.getId() != null) existing.add(q.getId());
                            }
                            for (MusicTrack r : related) {
                                if (r != null && r.getId() != null && !existing.contains(r.getId())) {
                                    if (startNextIdx == -1) startNextIdx = queue.size();
                                    queue.add(r);
                                    existing.add(r.getId());
                                    addedAny = true;
                                }
                            }
                            if (addedAny) {
                                notifyQueueChanged();
                                prefetchNextInQueue();
                                if (advanceWhenLoaded && startNextIdx >= 0 && startNextIdx < queue.size()) {
                                    currentIndex = startNextIdx;
                                    playCurrentTrack();
                                }
                            }
                        }
                    }

                    @Override
                    public void onError(Exception e) {
                        isFetchingRelated = false;
                    }
                });
    }

    private void prefetchNextInQueue() {
        MusicTrack upNext = getNextUpTrack();
        if (upNext != null && upNext.getId() != null) {
            YouTubeApiHelper.getInstance().prefetchAudioStream(upNext.getId());
        }
    }

    public synchronized MusicTrack getNextUpTrack() {
        if (queue.isEmpty() || currentIndex < 0) return null;
        int nextIdx = currentIndex + 1;
        if (nextIdx < queue.size()) {
            return queue.get(nextIdx);
        }
        if (repeatMode == REPEAT_MODE_ALL && queue.size() > 1) {
            return queue.get(0);
        }
        return null;
    }

    public synchronized void addToQueue(MusicTrack track) {
        if (track == null) return;
        queue.add(track);
        notifyQueueChanged();
        prefetchNextInQueue();
        if (currentTrack == null) {
            currentIndex = 0;
            playCurrentTrack();
        }
    }

    public synchronized void addNextToQueue(MusicTrack track) {
        if (track == null) return;
        if (queue.isEmpty() || currentIndex < 0) {
            addToQueue(track);
            return;
        }
        queue.add(currentIndex + 1, track);
        notifyQueueChanged();
        prefetchNextInQueue();
    }

    public synchronized void playQueueIndex(int index) {
        if (index >= 0 && index < queue.size()) {
            currentIndex = index;
            playCurrentTrack();
            notifyQueueChanged();
            if (autoPlaySimilar && (queue.size() - currentIndex) <= 3 && currentTrack != null) {
                fetchAndAppendRelatedRadio(currentTrack, false);
            }
        }
    }

    public synchronized void moveQueueItem(int fromIndex, int toIndex) {
        if (fromIndex < 0 || fromIndex >= queue.size() || toIndex < 0 || toIndex >= queue.size() || fromIndex == toIndex) {
            return;
        }
        MusicTrack item = queue.remove(fromIndex);
        queue.add(toIndex, item);
        if (currentIndex == fromIndex) {
            currentIndex = toIndex;
        } else if (fromIndex < currentIndex && toIndex >= currentIndex) {
            currentIndex--;
        } else if (fromIndex > currentIndex && toIndex <= currentIndex) {
            currentIndex++;
        }
        notifyQueueChanged();
        prefetchNextInQueue();
    }

    public synchronized void removeFromQueue(int index) {
        if (index >= 0 && index < queue.size()) {
            queue.remove(index);
            if (index < currentIndex) {
                currentIndex--;
            } else if (index == currentIndex) {
                if (queue.isEmpty()) {
                    currentTrack = null;
                    currentIndex = -1;
                    pause();
                    notifyTrackChanged(null);
                } else {
                    if (currentIndex >= queue.size()) currentIndex = 0;
                    playCurrentTrack();
                }
            }
            notifyQueueChanged();
            prefetchNextInQueue();
        }
    }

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

    private void playCurrentTrack() {
        if (currentIndex < 0 || currentIndex >= queue.size()) return;
        currentTrack = queue.get(currentIndex);
        currentSeconds = 0;
        totalSeconds = parseDurationToSeconds(currentTrack != null ? currentTrack.getDuration() : null);
        isPlaying = true;
        isBuffering = true;

        recordPlayedInSession(currentTrack);

        if (appContext != null && currentTrack != null) {
            MusicHistoryManager.addTrackToPlaybackHistory(appContext, currentTrack);
            MusicRecommendationEngine.recordTrackPlayed(appContext, currentTrack, false);
        }

        notifyTrackChanged(currentTrack);
        notifyPlaybackState(true, true);
        notifyProgress(0, totalSeconds);
        prefetchNextInQueue();

        if (appContext != null) {
            Intent intent = new Intent(appContext, MusicPlayerService.class);
            intent.setAction(MusicPlayerService.ACTION_PLAY_TRACK);
            intent.putExtra(MusicPlayerService.EXTRA_TRACK, currentTrack);
            intent.putExtra(MusicPlayerService.EXTRA_VIDEO_MODE, isVideoMode);
            intent.putExtra(MusicPlayerService.EXTRA_QUALITY_LABEL, currentVideoQualityLabel);
            try {
                ContextCompat.startForegroundService(appContext, intent);
            } catch (Exception e) {
                Log.e(TAG, "Failed to start MusicPlayerService", e);
            }
        }
    }

    public void togglePlayPause() {
        if (isPlaying) pause(); else play();
    }

    public void play() {
        if (currentTrack == null && !queue.isEmpty()) {
            currentIndex = 0;
            playCurrentTrack();
            return;
        }
        sendServiceAction(MusicPlayerService.ACTION_RESUME);
    }

    public void pause() {
        sendServiceAction(MusicPlayerService.ACTION_PAUSE);
    }

    /** Safe external interruption (e.g. incoming/active VoIP call or Alarm). */
    public void pauseForExternalEvent() {
        if (isPlaying || isBuffering) {
            pause();
        }
    }

    private void sendServiceAction(String action) {
        if (appContext != null) {
            Intent intent = new Intent(appContext, MusicPlayerService.class);
            intent.setAction(action);
            try {
                ContextCompat.startForegroundService(appContext, intent);
            } catch (Exception e) {
                Log.e(TAG, "Failed to send " + action, e);
            }
        }
    }

    public synchronized void clearFromServiceStop() {
        isPlaying = false;
        isBuffering = false;
        currentTrack = null;
        currentIndex = -1;
        currentSeconds = 0;
        totalSeconds = 0;
        notifyTrackChanged(null);
        notifyPlaybackState(false, false);
        notifyProgress(0, 0);
    }

    public void stop() {
        clearFromServiceStop();
        if (appContext != null) {
            try {
                appContext.stopService(new Intent(appContext, MusicPlayerService.class));
            } catch (Exception e) {
                Log.e(TAG, "Failed to stop MusicPlayerService", e);
            }
        }
    }

    public synchronized void onTrackCompleted() {
        if (sleepAfterCurrentTrack) {
            sleepAfterCurrentTrack = false;
            notifySleepTimerTick(0L);
            pause();
            return;
        }
        if (repeatMode == REPEAT_MODE_ONE) {
            seekTo(0);
            play();
            return;
        }
        advanceNext(false);
    }

    public synchronized void next() {
        advanceNext(true);
    }

    private synchronized void advanceNext(boolean userSkipped) {
        if (queue.isEmpty()) return;
        if (userSkipped && appContext != null && currentTrack != null
                && currentSeconds > 0 && currentSeconds < 25 && totalSeconds > 60) {
            MusicRecommendationEngine.recordTrackSkipped(appContext, currentTrack);
        }

        if (isShuffle && queue.size() > 1) {
            List<Integer> candidates = new ArrayList<>();
            for (int i = 0; i < queue.size(); i++) {
                if (i == currentIndex) continue;
                MusicTrack cand = queue.get(i);
                if (cand != null && cand.getId() != null && !playedSessionIds.contains(cand.getId())) {
                    candidates.add(i);
                }
            }
            if (candidates.isEmpty()) {
                for (int i = 0; i < queue.size(); i++) {
                    if (i != currentIndex) candidates.add(i);
                }
            }
            Collections.shuffle(candidates);
            currentIndex = candidates.get(0);
        } else {
            currentIndex++;
            if (currentIndex >= queue.size()) {
                if (repeatMode == REPEAT_MODE_ALL) {
                    currentIndex = 0;
                } else if (autoPlaySimilar) {
                    currentIndex = queue.size() - 1;
                    MusicTrack seed = currentTrack != null ? currentTrack : queue.get(currentIndex);
                    if (seed != null && seed.getId() != null) {
                        fetchAndAppendRelatedRadio(seed, true);
                    } else {
                        pause();
                    }
                    return;
                } else {
                    currentIndex = queue.size() - 1;
                    pause();
                    return;
                }
            } else if (autoPlaySimilar && (queue.size() - currentIndex) <= 3 && currentTrack != null) {
                fetchAndAppendRelatedRadio(currentTrack, false);
            }
        }
        playCurrentTrack();
        notifyQueueChanged();
    }

    public synchronized void previous() {
        if (queue.isEmpty()) return;
        if (currentSeconds > 5) {
            seekTo(0);
            return;
        }
        currentIndex--;
        if (currentIndex < 0) {
            currentIndex = (repeatMode == REPEAT_MODE_ALL) ? queue.size() - 1 : 0;
        }
        playCurrentTrack();
        notifyQueueChanged();
    }

    public void seekTo(int seconds) {
        if (appContext != null) {
            Intent intent = new Intent(appContext, MusicPlayerService.class);
            intent.setAction(MusicPlayerService.ACTION_SEEK);
            intent.putExtra(MusicPlayerService.EXTRA_SEEK_SECONDS, Math.max(0, seconds));
            try {
                ContextCompat.startForegroundService(appContext, intent);
            } catch (Exception e) {
                Log.e(TAG, "Failed to send SEEK", e);
            }
        }
    }

    public void seekBySeconds(int deltaSec) {
        int max = totalSeconds > 0 ? totalSeconds : Integer.MAX_VALUE;
        int target = Math.max(0, Math.min(max, currentSeconds + deltaSec));
        seekTo(target);
    }

    public void toggleShuffle() { isShuffle = !isShuffle; }
    public boolean isShuffle() { return isShuffle; }

    public void setAutoPlaySimilar(boolean enabled) {
        this.autoPlaySimilar = enabled;
        if (enabled && currentTrack != null && (queue.size() - currentIndex) <= 3) {
            fetchAndAppendRelatedRadio(currentTrack, false);
        }
    }
    public boolean isAutoPlaySimilar() { return autoPlaySimilar; }

    public void setSleepAfterCurrentTrack(boolean endOfTrack) {
        if (endOfTrack) {
            setSleepTimerMinutes(0);
            sleepAfterCurrentTrack = true;
            notifySleepTimerTick(-1L);
        } else {
            sleepAfterCurrentTrack = false;
            notifySleepTimerTick(0L);
        }
    }
    public boolean isSleepAfterCurrentTrack() { return sleepAfterCurrentTrack; }

    public void setSleepTimerMinutes(int minutes) {
        sleepAfterCurrentTrack = false;
        if (sleepTickerRunnable != null) {
            mainHandler.removeCallbacks(sleepTickerRunnable);
            sleepTickerRunnable = null;
        }
        if (minutes > 0) {
            sleepTimerEndMs = System.currentTimeMillis() + (long) minutes * 60_000L;
            sleepTickerRunnable = new Runnable() {
                @Override
                public void run() {
                    long rem = sleepTimerEndMs - System.currentTimeMillis();
                    if (rem <= 0L) {
                        sleepTimerEndMs = 0L;
                        notifySleepTimerTick(0L);
                        pause();
                    } else {
                        notifySleepTimerTick(rem);
                        mainHandler.postDelayed(this, 1000L);
                    }
                }
            };
            mainHandler.post(sleepTickerRunnable);
        } else {
            sleepTimerEndMs = 0L;
            notifySleepTimerTick(0L);
        }
    }

    public long getSleepTimerRemainingMs() {
        if (sleepAfterCurrentTrack) return -1L;
        if (sleepTimerEndMs <= 0L) return 0L;
        return Math.max(0L, sleepTimerEndMs - System.currentTimeMillis());
    }

    public void toggleRepeat() {
        if (repeatMode == REPEAT_MODE_NONE) repeatMode = REPEAT_MODE_ALL;
        else if (repeatMode == REPEAT_MODE_ALL) repeatMode = REPEAT_MODE_ONE;
        else repeatMode = REPEAT_MODE_NONE;
    }

    public int getRepeatMode() { return repeatMode; }
    public boolean isRepeat() { return repeatMode != REPEAT_MODE_NONE; }

    public void setVideoMode(boolean isVideo) {
        boolean changed = this.isVideoMode != isVideo;
        this.isVideoMode = isVideo;
        if (appContext != null && currentTrack != null && (changed || isVideo)) {
            Intent intent = new Intent(appContext, MusicPlayerService.class);
            intent.setAction(MusicPlayerService.ACTION_SET_VIDEO_MODE);
            intent.putExtra(MusicPlayerService.EXTRA_VIDEO_MODE, isVideo);
            intent.putExtra(MusicPlayerService.EXTRA_QUALITY_LABEL, currentVideoQualityLabel);
            try { ContextCompat.startForegroundService(appContext, intent); } catch (Exception ignored) {}
        }
        mainHandler.post(() -> {
            for (PlayerListener listener : listeners) listener.onVideoModeChanged(isVideoMode);
        });
    }

    public void switchVideoQuality(String qualityLabel) {
        this.currentVideoQualityLabel = qualityLabel != null ? qualityLabel : "Auto";
        this.isVideoMode = true;
        if (appContext != null && currentTrack != null) {
            Intent intent = new Intent(appContext, MusicPlayerService.class);
            intent.setAction(MusicPlayerService.ACTION_SWITCH_VIDEO_QUALITY);
            intent.putExtra(MusicPlayerService.EXTRA_QUALITY_LABEL, this.currentVideoQualityLabel);
            try { ContextCompat.startForegroundService(appContext, intent); } catch (Exception ignored) {}
        }
        mainHandler.post(() -> {
            for (PlayerListener listener : listeners) listener.onVideoModeChanged(true);
        });
    }

    public void setCurrentVideoQualityLabel(String label) {
        if (label != null && !label.isEmpty()) this.currentVideoQualityLabel = label;
    }

    public String getCurrentVideoQualityLabel() { return currentVideoQualityLabel; }

    public void setPlaybackSpeedAndPitch(float speed, float pitch) {
        this.playbackSpeed = Math.max(0.25f, Math.min(3.0f, speed));
        this.playbackPitch = Math.max(0.5f, Math.min(2.0f, pitch));
        if (appContext != null) {
            Intent intent = new Intent(appContext, MusicPlayerService.class);
            intent.setAction(MusicPlayerService.ACTION_SET_PLAYBACK_PARAMS);
            intent.putExtra(MusicPlayerService.EXTRA_SPEED, this.playbackSpeed);
            intent.putExtra(MusicPlayerService.EXTRA_PITCH, this.playbackPitch);
            try { ContextCompat.startForegroundService(appContext, intent); } catch (Exception ignored) {}
        }
    }
    public float getPlaybackSpeed() { return playbackSpeed; }
    public float getPlaybackPitch() { return playbackPitch; }

    public void notifyAudioFxChanged() {
        if (appContext != null) {
            Intent intent = new Intent(appContext, MusicPlayerService.class);
            intent.setAction(MusicPlayerService.ACTION_APPLY_AUDIO_FX);
            try { ContextCompat.startForegroundService(appContext, intent); } catch (Exception ignored) {}
        }
    }

    public void attachVideoTextureView(TextureView tv) {
        MusicPlayerService.attachVideoTexture(tv);
    }

    public void detachVideoTextureView(TextureView tv) {
        MusicPlayerService.detachVideoTexture(tv);
    }

    public boolean isVideoMode() { return isVideoMode; }
    public MusicTrack getCurrentTrack() { return currentTrack; }
    public List<MusicTrack> getQueue() { return new ArrayList<>(queue); }

    public synchronized void clearQueue() {
        queue.clear();
        if (currentTrack != null) {
            queue.add(currentTrack);
            currentIndex = 0;
        } else {
            currentIndex = -1;
        }
        notifyQueueChanged();
    }

    public int getCurrentIndex() { return currentIndex; }
    public boolean isPlaying() { return isPlaying; }
    public boolean isBuffering() { return isBuffering; }
    public int getCurrentSeconds() { return currentSeconds; }
    public int getTotalSeconds() { return totalSeconds; }

    public void updatePlaybackState(boolean playing, boolean buffering) {
        this.isPlaying = playing;
        this.isBuffering = buffering;
        notifyPlaybackState(playing, buffering);
    }

    public void updateProgress(int current, int total) {
        this.currentSeconds = current;
        if (total > 0) this.totalSeconds = total;
        notifyProgress(current, this.totalSeconds);
    }

    public void notifyVideoSizeChanged(int width, int height) {
        mainHandler.post(() -> {
            for (PlayerListener listener : listeners) listener.onVideoSizeChanged(width, height);
        });
    }

    public void notifyError(String error) {
        mainHandler.post(() -> {
            for (PlayerListener listener : listeners) listener.onError(error);
        });
    }

    private void notifyTrackChanged(MusicTrack track) {
        mainHandler.post(() -> {
            for (PlayerListener listener : listeners) listener.onTrackChanged(track);
        });
    }

    private void notifyPlaybackState(boolean playing, boolean buffering) {
        mainHandler.post(() -> {
            for (PlayerListener listener : listeners) listener.onPlaybackStateChanged(playing, buffering);
        });
    }

    private void notifyProgress(int current, int total) {
        mainHandler.post(() -> {
            for (PlayerListener listener : listeners) listener.onProgressUpdate(current, total);
        });
    }

    private void notifyQueueChanged() {
        mainHandler.post(() -> {
            for (PlayerListener listener : listeners) listener.onQueueChanged(new ArrayList<>(queue), currentIndex);
        });
    }

    private void notifySleepTimerTick(long remainingMs) {
        mainHandler.post(() -> {
            for (PlayerListener listener : listeners) listener.onSleepTimerTick(remainingMs);
        });
    }
}

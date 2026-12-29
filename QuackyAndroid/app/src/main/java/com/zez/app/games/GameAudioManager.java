package com.zez.app.games;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.Build;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.zez.app.R;

import java.util.HashSet;
import java.util.Set;

/**
 * Shared low-latency SoundPool + Haptic feedback coordinator across all QuackyAndroid games
 * (Snakes & Ladders, Tic-Tac-Toe, Triangle Chain). Uses async SharedPreferences.apply().
 */
public final class GameAudioManager {

    public static final String PREF_NAME = "zez_game_audio_prefs";
    public static final String KEY_SOUND_ENABLED = "global_sound_enabled";
    public static final String KEY_HAPTICS_ENABLED = "global_haptics_enabled";

    private static final String TC_PREF_NAME = "zez_tc_audio_prefs";
    private static final String TC_KEY_SOUND = "tc_sound_enabled";

    public static final boolean DEFAULT_SOUND_ENABLED = true;
    public static final boolean DEFAULT_HAPTICS_ENABLED = true;

    private static final float SFX_VOLUME = 0.88f;
    private static final long SFX_DEDUPE_MS = 35L;

    public enum HapticEvent {
        TAP,
        PEG_SELECT,
        HOVER_SNAP,
        HOP_TICK,
        MOVE_PLACE,
        LADDER_CLIMB,
        SNAKE_BITE,
        INVALID_REJECT,
        WIN_CONFIRM
    }

    private final Context appContext;
    private SoundPool soundPool;
    private final Set<Integer> loadedSampleIds = new HashSet<>();
    private volatile boolean released = false;

    private int sfxDiceTick = 0;
    private int sfxTokenHop = 0;
    private int sfxTokenO = 0;
    private int sfxLadderClimb = 0;
    private int sfxSnakeSlide = 0;
    private int sfxGameWin = 0;
    private int sfxGameDraw = 0;

    private int lastSfxId = 0;
    private long lastSfxMs = 0L;

    public GameAudioManager(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        initSoundPool();
    }

    public static boolean isSoundEnabled(@NonNull Context context) {
        SharedPreferences globalPrefs = getPrefs(context);
        if (globalPrefs.contains(KEY_SOUND_ENABLED)) {
            return globalPrefs.getBoolean(KEY_SOUND_ENABLED, DEFAULT_SOUND_ENABLED);
        }
        return context.getApplicationContext()
                .getSharedPreferences(TC_PREF_NAME, Context.MODE_PRIVATE)
                .getBoolean(TC_KEY_SOUND, DEFAULT_SOUND_ENABLED);
    }

    public static void setSoundEnabled(@NonNull Context context, boolean enabled) {
        Context app = context.getApplicationContext();
        getPrefs(app).edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply();
        app.getSharedPreferences(TC_PREF_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(TC_KEY_SOUND, enabled).apply();
    }

    public static boolean isHapticsEnabled(@NonNull Context context) {
        return getPrefs(context).getBoolean(KEY_HAPTICS_ENABLED, DEFAULT_HAPTICS_ENABLED);
    }

    public static void setHapticsEnabled(@NonNull Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_HAPTICS_ENABLED, enabled).apply();
    }

    public static boolean shouldPlaySfx(boolean soundEnabled, boolean sampleLoaded, boolean released, boolean ringerSilent) {
        return soundEnabled && sampleLoaded && !released && !ringerSilent;
    }

    private static SharedPreferences getPrefs(@NonNull Context context) {
        return context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    private void initSoundPool() {
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            soundPool = new SoundPool.Builder()
                    .setMaxStreams(6)
                    .setAudioAttributes(attrs)
                    .build();
            soundPool.setOnLoadCompleteListener((pool, sampleId, status) -> {
                if (status == 0 && !released) {
                    loadedSampleIds.add(sampleId);
                }
            });
            sfxDiceTick = soundPool.load(appContext, R.raw.sfx_dice_tick, 1);
            sfxTokenHop = soundPool.load(appContext, R.raw.sfx_token_hop, 1);
            sfxTokenO = soundPool.load(appContext, R.raw.sfx_token_o, 1);
            sfxLadderClimb = soundPool.load(appContext, R.raw.sfx_ladder_climb, 1);
            sfxSnakeSlide = soundPool.load(appContext, R.raw.sfx_snake_slide, 1);
            sfxGameWin = soundPool.load(appContext, R.raw.sfx_game_win, 1);
            sfxGameDraw = soundPool.load(appContext, R.raw.sfx_game_draw, 1);
        } catch (Exception ignored) {
            soundPool = null;
        }
    }

    private boolean isRingerSilent() {
        try {
            AudioManager am = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
            return am != null && am.getRingerMode() == AudioManager.RINGER_MODE_SILENT;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void playSample(int sampleId, float volume) {
        if (released || soundPool == null || sampleId <= 0) return;
        boolean loaded = loadedSampleIds.contains(sampleId);
        if (!shouldPlaySfx(isSoundEnabled(appContext), loaded, released, isRingerSilent())) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (sampleId == lastSfxId && (now - lastSfxMs) < SFX_DEDUPE_MS) {
            return;
        }
        lastSfxId = sampleId;
        lastSfxMs = now;
        try {
            soundPool.play(sampleId, volume, volume, 1, 0, 1.0f);
        } catch (Exception ignored) {}
    }

    public void playDiceTick() {
        playSample(sfxDiceTick, 0.72f);
    }

    public void playTokenHop() {
        playSample(sfxTokenHop, 0.78f);
    }

    public void playMarkX() {
        playSample(sfxTokenHop, SFX_VOLUME);
    }

    public void playMarkO() {
        playSample(sfxTokenO, SFX_VOLUME);
    }

    public void playLadderClimb() {
        playSample(sfxLadderClimb, 0.92f);
    }

    public void playSnakeSlide() {
        playSample(sfxSnakeSlide, 0.90f);
    }

    public void playWin() {
        playSample(sfxGameWin, 0.95f);
    }

    public void playDraw() {
        playSample(sfxGameDraw, 0.85f);
    }

    public static void performHaptic(@Nullable View view, @NonNull HapticEvent event) {
        if (view == null) return;
        if (!isHapticsEnabled(view.getContext())) return;
        int constant;
        switch (event) {
            case PEG_SELECT:
            case HOVER_SNAP:
            case HOP_TICK:
                constant = HapticFeedbackConstants.CLOCK_TICK;
                break;
            case LADDER_CLIMB:
            case WIN_CONFIRM:
                constant = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                        ? HapticFeedbackConstants.CONFIRM
                        : HapticFeedbackConstants.VIRTUAL_KEY;
                break;
            case SNAKE_BITE:
            case INVALID_REJECT:
                constant = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                        ? HapticFeedbackConstants.REJECT
                        : HapticFeedbackConstants.LONG_PRESS;
                break;
            case TAP:
            case MOVE_PLACE:
            default:
                constant = HapticFeedbackConstants.VIRTUAL_KEY;
                break;
        }
        try {
            view.performHapticFeedback(constant);
        } catch (Exception ignored) {}
    }

    public void release() {
        released = true;
        loadedSampleIds.clear();
        try {
            if (soundPool != null) {
                soundPool.release();
                soundPool = null;
            }
        } catch (Exception ignored) {}
    }
}

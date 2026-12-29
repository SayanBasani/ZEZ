package com.zez.app.games.trianglechain;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.zez.app.R;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Local, offline-safe audio manager for Triangle Chain:
 * - SoundPool for low-latency preloaded SFX (band snap, token launch/land, combos, victory)
 * - Async TextToSpeech for spoken "Duo", "Trio", "Triango" cues
 * - Optional looping MediaPlayer for marimba BGM (defaults to OFF)
 * - Independent persisted preferences for SFX (ON), Voice (ON), and Music (OFF)
 */
public final class TriangleChainAudioManager {

    private static final String PREF_NAME = "zez_tc_audio_prefs";
    public static final String KEY_SOUND_ENABLED = "tc_sound_enabled";
    public static final String KEY_VOICE_ENABLED = "tc_voice_enabled";
    public static final String KEY_MUSIC_ENABLED = "tc_music_enabled";

    private static final float SFX_VOLUME = 0.88f;
    private static final float BGM_VOLUME_NORMAL = 0.24f;
    private static final float BGM_VOLUME_DUCKED = 0.08f;
    private static final long SFX_DEDUPE_MS = 45L;
    private static final long SPEECH_DEDUPE_MS = 450L;

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private SoundPool soundPool;
    private final Set<Integer> loadedSampleIds = new HashSet<>();
    private int sfxBandPlace = 0;
    private int sfxTokenLaunch = 0;
    private int sfxTokenLand = 0;
    private int sfxComboDuo = 0;
    private int sfxComboTrio = 0;
    private int sfxComboTriango = 0;
    private int sfxVictory = 0;
    private int sfxVoiceDuo = 0;
    private int sfxVoiceTrio = 0;
    private int sfxVoiceTriango = 0;

    private TextToSpeech tts;
    private volatile boolean ttsReady = false;
    private MediaPlayer bgmPlayer;
    private boolean isForeground = false;
    private volatile boolean released = false;

    private int lastSfxId = 0;
    private long lastSfxMs = 0L;
    private String lastSpokenPhrase = "";
    private long lastSpokenMs = 0L;

    public TriangleChainAudioManager(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        initSoundPool();
        initTts();
    }

    public static final boolean DEFAULT_SOUND_ENABLED = true;
    public static final boolean DEFAULT_VOICE_ENABLED = true;
    public static final boolean DEFAULT_MUSIC_ENABLED = false;

    public static boolean isSoundEnabled(@NonNull Context context) {
        return getPrefs(context).getBoolean(KEY_SOUND_ENABLED, DEFAULT_SOUND_ENABLED);
    }

    public static void setSoundEnabled(@NonNull Context context, boolean enabled) {
        Context app = context.getApplicationContext();
        getPrefs(app).edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply();
        com.zez.app.games.GameAudioManager.setSoundEnabled(app, enabled);
    }

    public static boolean isVoiceEnabled(@NonNull Context context) {
        return getPrefs(context).getBoolean(KEY_VOICE_ENABLED, DEFAULT_VOICE_ENABLED);
    }

    public static void setVoiceEnabled(@NonNull Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_VOICE_ENABLED, enabled).apply();
    }

    public static boolean isMusicEnabled(@NonNull Context context) {
        return getPrefs(context).getBoolean(KEY_MUSIC_ENABLED, DEFAULT_MUSIC_ENABLED);
    }

    public static void setMusicEnabled(@NonNull Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_MUSIC_ENABLED, enabled).apply();
    }

    public static boolean shouldPlaySfx(boolean soundEnabled, boolean sampleLoaded, boolean released, boolean ringerSilent) {
        return soundEnabled && sampleLoaded && !released && !ringerSilent;
    }

    public static boolean shouldSpeakVoice(boolean voiceEnabled, boolean ttsReady, boolean released, boolean ringerSilent) {
        return voiceEnabled && ttsReady && !released && !ringerSilent;
    }

    public static boolean shouldPlayMusic(boolean musicEnabled, boolean isForeground, boolean released, boolean ringerSilent) {
        return musicEnabled && isForeground && !released && !ringerSilent;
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
                    .setMaxStreams(5)
                    .setAudioAttributes(attrs)
                    .build();
            soundPool.setOnLoadCompleteListener((pool, sampleId, status) -> {
                if (status == 0 && !released) {
                    loadedSampleIds.add(sampleId);
                }
            });
            sfxBandPlace = soundPool.load(appContext, R.raw.tc_sfx_band_place, 1);
            sfxTokenLaunch = soundPool.load(appContext, R.raw.tc_sfx_token_launch, 1);
            sfxTokenLand = soundPool.load(appContext, R.raw.tc_sfx_token_land, 1);
            sfxComboDuo = soundPool.load(appContext, R.raw.tc_sfx_combo_duo, 1);
            sfxComboTrio = soundPool.load(appContext, R.raw.tc_sfx_combo_trio, 1);
            sfxComboTriango = soundPool.load(appContext, R.raw.tc_sfx_combo_triango, 1);
            sfxVictory = soundPool.load(appContext, R.raw.tc_sfx_victory, 1);
            sfxVoiceDuo = soundPool.load(appContext, R.raw.tc_voice_duo, 1);
            sfxVoiceTrio = soundPool.load(appContext, R.raw.tc_voice_trio, 1);
            sfxVoiceTriango = soundPool.load(appContext, R.raw.tc_voice_triango, 1);
        } catch (Exception ignored) {
            soundPool = null;
        }
    }

    private void initTts() {
        try {
            tts = new TextToSpeech(appContext, status -> {
                if (released) return;
                if (status == TextToSpeech.SUCCESS && tts != null) {
                    int res = tts.setLanguage(Locale.US);
                    ttsReady = (res != TextToSpeech.LANG_MISSING_DATA
                            && res != TextToSpeech.LANG_NOT_SUPPORTED);
                    if (ttsReady) {
                        tts.setSpeechRate(1.06f);
                        tts.setPitch(1.04f);
                    }
                }
            });
        } catch (Exception ignored) {
            ttsReady = false;
        }
    }

    private boolean isSystemAudioAllowed() {
        if (released) return false;
        try {
            AudioManager am = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getRingerMode() == AudioManager.RINGER_MODE_SILENT) {
                return false;
            }
        } catch (Exception ignored) {}
        return true;
    }

    public void playBandPlaced() {
        playSfx(sfxBandPlace);
    }

    public void playTokenLaunch() {
        playSfx(sfxTokenLaunch);
    }

    public void playTokenLand() {
        playSfx(sfxTokenLand);
    }

    public void dispatchFeedback(@NonNull TriangleChainFeedbackEngine.FeedbackEvent event) {
        if (released || !isSystemAudioAllowed()) return;
        switch (event) {
            case BAND_PLACED:
                playSfx(sfxBandPlace);
                break;
            case CLAIM_SINGLE:
            case CLAIM_MULTI_SILENT:
                playSfx(sfxTokenLand);
                break;
            case COMBO_DUO:
                playSfx(sfxComboDuo);
                speakComboCue("Duo", sfxVoiceDuo);
                break;
            case COMBO_TRIO:
                playSfx(sfxComboTrio);
                speakComboCue("Trio", sfxVoiceTrio);
                break;
            case WIN_TRIANGO:
                playSfx(sfxComboTriango);
                mainHandler.postDelayed(() -> {
                    if (!released) playSfx(sfxVictory);
                }, 260L);
                speakComboCue("Triango", sfxVoiceTriango);
                break;
            case DRAW:
            case RESIGNED:
                playSfx(sfxTokenLand);
                break;
            case BASELINE_SYNC:
            case NONE:
            default:
                break;
        }
    }

    private void playSfx(int soundId) {
        if (soundId <= 0 || soundPool == null || !isSoundEnabled(appContext) || !isSystemAudioAllowed()) {
            return;
        }
        if (!loadedSampleIds.contains(soundId)) {
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (soundId == lastSfxId && (now - lastSfxMs) < SFX_DEDUPE_MS) {
            return;
        }
        lastSfxId = soundId;
        lastSfxMs = now;
        try {
            soundPool.play(soundId, SFX_VOLUME, SFX_VOLUME, 1, 0, 1.0f);
        } catch (Exception ignored) {}
    }

    private void speakComboCue(@NonNull String phrase, int bundledSampleId) {
        if (released || !isVoiceEnabled(appContext) || !isSystemAudioAllowed()) {
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (phrase.equals(lastSpokenPhrase) && (now - lastSpokenMs) < SPEECH_DEDUPE_MS) {
            return;
        }
        if (soundPool != null && bundledSampleId > 0 && loadedSampleIds.contains(bundledSampleId)) {
            lastSpokenPhrase = phrase;
            lastSpokenMs = now;
            duckBgmTemporarily();
            try {
                soundPool.play(bundledSampleId, 0.92f, 0.92f, 1, 0, 1.0f);
                return;
            } catch (Exception ignored) {}
        }
        speak(phrase);
    }

    private void speak(@Nullable String phrase) {
        if (phrase == null || phrase.isEmpty()) return;
        if (released || !ttsReady || tts == null || !isVoiceEnabled(appContext) || !isSystemAudioAllowed()) {
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (phrase.equals(lastSpokenPhrase) && (now - lastSpokenMs) < SPEECH_DEDUPE_MS) {
            return;
        }
        lastSpokenPhrase = phrase;
        lastSpokenMs = now;
        duckBgmTemporarily();
        try {
            tts.stop();
            tts.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "tc_" + phrase);
        } catch (Exception ignored) {}
    }

    private void duckBgmTemporarily() {
        if (bgmPlayer == null) return;
        try {
            if (bgmPlayer.isPlaying()) {
                bgmPlayer.setVolume(BGM_VOLUME_DUCKED, BGM_VOLUME_DUCKED);
                mainHandler.postDelayed(() -> {
                    if (!released && bgmPlayer != null) {
                        try {
                            bgmPlayer.setVolume(BGM_VOLUME_NORMAL, BGM_VOLUME_NORMAL);
                        } catch (Exception ignored) {}
                    }
                }, 850L);
            }
        } catch (Exception ignored) {}
    }

    public void onActivityResumed() {
        isForeground = true;
        syncMusicPlayback();
    }

    public void onActivityPaused() {
        isForeground = false;
        pauseMusic();
    }

    public void syncMusicPlayback() {
        if (released) return;
        if (isForeground && isMusicEnabled(appContext) && isSystemAudioAllowed()) {
            startOrResumeMusic();
        } else {
            pauseMusic();
        }
    }

    private void startOrResumeMusic() {
        if (released) return;
        try {
            if (bgmPlayer == null) {
                bgmPlayer = MediaPlayer.create(appContext, R.raw.tc_bgm_marimba_loop);
                if (bgmPlayer == null) return;
                bgmPlayer.setLooping(true);
                bgmPlayer.setVolume(BGM_VOLUME_NORMAL, BGM_VOLUME_NORMAL);
            }
            if (!bgmPlayer.isPlaying()) {
                bgmPlayer.start();
            }
        } catch (Exception ignored) {
            releaseBgmPlayer();
        }
    }

    private void pauseMusic() {
        try {
            if (bgmPlayer != null && bgmPlayer.isPlaying()) {
                bgmPlayer.pause();
            }
        } catch (Exception ignored) {}
    }

    private void releaseBgmPlayer() {
        if (bgmPlayer != null) {
            try {
                if (bgmPlayer.isPlaying()) bgmPlayer.stop();
            } catch (Exception ignored) {}
            try {
                bgmPlayer.release();
            } catch (Exception ignored) {}
            bgmPlayer = null;
        }
    }

    public void stopPlayback() {
        pauseMusic();
        try {
            if (tts != null) tts.stop();
        } catch (Exception ignored) {}
    }

    public void release() {
        released = true;
        isForeground = false;
        mainHandler.removeCallbacksAndMessages(null);
        releaseBgmPlayer();
        loadedSampleIds.clear();
        try {
            if (soundPool != null) {
                soundPool.release();
                soundPool = null;
            }
        } catch (Exception ignored) {}
        try {
            if (tts != null) {
                tts.stop();
                tts.shutdown();
                tts = null;
            }
        } catch (Exception ignored) {}
    }
}

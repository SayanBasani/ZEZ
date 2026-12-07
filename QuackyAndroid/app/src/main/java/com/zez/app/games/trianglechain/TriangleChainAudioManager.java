package com.zez.app.games.trianglechain;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;

import androidx.annotation.NonNull;

import java.util.Locale;

/**
 * Local, offline-safe audio & voice announcement manager for Triangle Chain.
 * Persists mute state and handles ToneGenerator + TextToSpeech lifecycle cleanly.
 */
public final class TriangleChainAudioManager {

    private static final String PREF_NAME = "zez_tc_audio_prefs";
    private static final String KEY_SOUND_ENABLED = "tc_sound_enabled";

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private volatile boolean ttsReady = false;
    private volatile boolean released = false;
    private ToneGenerator toneGenerator;

    public TriangleChainAudioManager(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        initTts();
    }

    public static boolean isSoundEnabled(@NonNull Context context) {
        return getPrefs(context).getBoolean(KEY_SOUND_ENABLED, true);
    }

    public static void setSoundEnabled(@NonNull Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_SOUND_ENABLED, enabled).commit();
    }

    private static SharedPreferences getPrefs(@NonNull Context context) {
        return context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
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
                        tts.setSpeechRate(1.08f);
                        tts.setPitch(1.05f);
                    }
                }
            });
        } catch (Exception ignored) {
            ttsReady = false;
        }
    }

    private boolean canPlayAudio() {
        if (released || !isSoundEnabled(appContext)) return false;
        try {
            AudioManager am = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getRingerMode() == AudioManager.RINGER_MODE_SILENT) {
                return false;
            }
        } catch (Exception ignored) {}
        return true;
    }

    public void dispatchFeedback(@NonNull TriangleChainFeedbackEngine.FeedbackEvent event) {
        if (!canPlayAudio()) return;
        switch (event) {
            case BAND_PLACED:
            case CLAIM_SINGLE:
            case CLAIM_MULTI_SILENT:
                playPopTone(ToneGenerator.TONE_PROP_BEEP, 55);
                break;
            case COMBO_DUO:
                playPopTone(ToneGenerator.TONE_PROP_ACK, 85);
                speak("Duo");
                break;
            case COMBO_TRIO:
                playPopTone(ToneGenerator.TONE_PROP_ACK, 110);
                speak("Trio");
                break;
            case WIN_TRIANGO:
                playVictoryChime();
                speak("Triango");
                break;
            case DRAW:
                playPopTone(ToneGenerator.TONE_PROP_BEEP2, 120);
                break;
            case BASELINE_SYNC:
            case NONE:
            default:
                break;
        }
    }

    private void playPopTone(int toneType, int durationMs) {
        try {
            if (toneGenerator == null) {
                toneGenerator = new ToneGenerator(AudioManager.STREAM_MUSIC, 72);
            }
            toneGenerator.startTone(toneType, durationMs);
        } catch (Exception ignored) {}
    }

    private void playVictoryChime() {
        playPopTone(ToneGenerator.TONE_PROP_ACK, 120);
        mainHandler.postDelayed(() -> {
            if (!released && canPlayAudio()) {
                playPopTone(ToneGenerator.TONE_PROP_BEEP2, 160);
            }
        }, 140);
    }

    private void speak(@NonNull String phrase) {
        if (released || !ttsReady || tts == null || !canPlayAudio()) return;
        try {
            tts.stop();
            tts.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "tc_" + phrase);
        } catch (Exception ignored) {}
    }

    public void stopPlayback() {
        try {
            if (tts != null) tts.stop();
        } catch (Exception ignored) {}
    }

    public void release() {
        released = true;
        mainHandler.removeCallbacksAndMessages(null);
        try {
            if (tts != null) {
                tts.stop();
                tts.shutdown();
                tts = null;
            }
        } catch (Exception ignored) {}
        try {
            if (toneGenerator != null) {
                toneGenerator.release();
                toneGenerator = null;
            }
        } catch (Exception ignored) {}
    }
}

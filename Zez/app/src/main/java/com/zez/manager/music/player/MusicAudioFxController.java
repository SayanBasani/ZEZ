package com.zez.manager.music.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.Virtualizer;
import android.util.Log;

import java.util.Arrays;

/**
 * Hardware Android AudioFX engine for YMusic (Equalizer presets, custom band gains,
 * Bass Boost, and Stereo Virtualizer) persisted locally and attached to ExoPlayer's audioSessionId.
 */
public final class MusicAudioFxController {
    private static final String TAG = "MusicAudioFx";
    private static final String PREF_NAME = "ymusic_audio_fx_v1";
    private static final String KEY_ENABLED = "fx_enabled";
    private static final String KEY_PRESET = "fx_preset_idx";
    private static final String KEY_BANDS = "fx_custom_bands_";
    private static final String KEY_BASS = "fx_bass_boost";
    private static final String KEY_VIRTUALIZER = "fx_virtualizer";

    public static final String[] PRESET_NAMES = {
            "Flat", "Bass Boost", "Treble", "Voice", "Jazz", "Rock", "Pop", "Classical", "Electronic", "Custom"
    };

    // Normalized band curves in dB [-12..+12] across 5 bands (~60Hz, ~230Hz, ~910Hz, ~3.6kHz, ~14kHz)
    private static final float[][] PRESET_CURVES_DB = {
            {0f, 0f, 0f, 0f, 0f},          // Flat
            {6f, 4f, 0f, -1f, -1f},        // Bass Boost
            {-1f, 0f, 1f, 4f, 6f},         // Treble
            {-3f, 0f, 4f, 4f, 1f},         // Voice
            {4f, 2f, -2f, 2f, 4f},         // Jazz
            {5f, 2f, -1f, 3f, 5f},         // Rock
            {-1f, 3f, 4f, 1f, -1f},        // Pop
            {4f, 2f, -1f, 2f, 4f},         // Classical
            {4f, 1f, 1f, 3f, 4f},          // Electronic
    };

    private Equalizer equalizer;
    private BassBoost bassBoost;
    private Virtualizer virtualizer;
    private int attachedAudioSessionId = 0;

    public synchronized void attachToAudioSession(Context context, int audioSessionId) {
        if (context == null || audioSessionId <= 0) return;
        if (attachedAudioSessionId == audioSessionId && equalizer != null) {
            applySavedSettings(context);
            return;
        }
        release();
        attachedAudioSessionId = audioSessionId;
        try {
            equalizer = new Equalizer(0, audioSessionId);
        } catch (Throwable t) {
            Log.w(TAG, "Equalizer unsupported on session " + audioSessionId + ": " + t.getMessage());
            equalizer = null;
        }
        try {
            bassBoost = new BassBoost(0, audioSessionId);
        } catch (Throwable t) {
            Log.w(TAG, "BassBoost unsupported: " + t.getMessage());
            bassBoost = null;
        }
        try {
            virtualizer = new Virtualizer(0, audioSessionId);
        } catch (Throwable t) {
            Log.w(TAG, "Virtualizer unsupported: " + t.getMessage());
            virtualizer = null;
        }
        applySavedSettings(context);
    }

    public synchronized void applySavedSettings(Context context) {
        if (context == null) return;
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        boolean enabled = sp.getBoolean(KEY_ENABLED, false);
        int presetIdx = sp.getInt(KEY_PRESET, 0);
        int bassStrength = sp.getInt(KEY_BASS, 0); // 0..1000
        int virtStrength = sp.getInt(KEY_VIRTUALIZER, 0); // 0..1000

        if (equalizer != null) {
            try {
                equalizer.setEnabled(enabled);
                short numBands = equalizer.getNumberOfBands();
                short[] range = equalizer.getBandLevelRange(); // millibels
                short minMb = range != null && range.length >= 2 ? range[0] : (short) -1500;
                short maxMb = range != null && range.length >= 2 ? range[1] : (short) 1500;
                for (short i = 0; i < numBands; i++) {
                    float db;
                    if (presetIdx >= 0 && presetIdx < PRESET_CURVES_DB.length) {
                        int mapIdx = Math.min(PRESET_CURVES_DB[presetIdx].length - 1,
                                Math.round(i * (PRESET_CURVES_DB[presetIdx].length - 1f) / Math.max(1, numBands - 1)));
                        db = PRESET_CURVES_DB[presetIdx][mapIdx];
                    } else {
                        db = sp.getFloat(KEY_BANDS + i, 0f);
                    }
                    int mb = Math.round(db * 100f);
                    mb = Math.max(minMb, Math.min(maxMb, mb));
                    equalizer.setBandLevel(i, (short) mb);
                }
            } catch (Throwable t) {
                Log.w(TAG, "Error applying EQ bands: " + t.getMessage());
            }
        }
        if (bassBoost != null) {
            try {
                bassBoost.setEnabled(enabled && bassStrength > 0);
                if (bassBoost.getStrengthSupported()) {
                    bassBoost.setStrength((short) Math.max(0, Math.min(1000, bassStrength)));
                }
            } catch (Throwable ignored) {}
        }
        if (virtualizer != null) {
            try {
                virtualizer.setEnabled(enabled && virtStrength > 0);
                if (virtualizer.getStrengthSupported()) {
                    virtualizer.setStrength((short) Math.max(0, Math.min(1000, virtStrength)));
                }
            } catch (Throwable ignored) {}
        }
    }

    public static boolean isEnabled(Context context) {
        return context != null && context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false);
    }

    public static void setEnabled(Context context, boolean enabled) {
        if (context == null) return;
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    public static int getPresetIndex(Context context) {
        return context == null ? 0 : context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getInt(KEY_PRESET, 0);
    }

    public static void setPresetIndex(Context context, int presetIndex) {
        if (context == null) return;
        SharedPreferences.Editor ed = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit();
        ed.putInt(KEY_PRESET, presetIndex);
        ed.putBoolean(KEY_ENABLED, true);
        if (presetIndex >= 0 && presetIndex < PRESET_CURVES_DB.length) {
            float[] c = PRESET_CURVES_DB[presetIndex];
            for (int i = 0; i < c.length; i++) {
                ed.putFloat(KEY_BANDS + i, c[i]);
            }
        }
        ed.apply();
    }

    public static float[] getBandDbValues(Context context, int count) {
        float[] out = new float[count];
        if (context == null) return out;
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        int preset = sp.getInt(KEY_PRESET, 0);
        if (preset >= 0 && preset < PRESET_CURVES_DB.length) {
            float[] c = PRESET_CURVES_DB[preset];
            for (int i = 0; i < count; i++) {
                out[i] = i < c.length ? c[i] : c[c.length - 1];
            }
            return out;
        }
        for (int i = 0; i < count; i++) {
            out[i] = sp.getFloat(KEY_BANDS + i, 0f);
        }
        return out;
    }

    public static void setCustomBandDb(Context context, int bandIndex, float db) {
        if (context == null) return;
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        int currentPreset = sp.getInt(KEY_PRESET, 0);
        SharedPreferences.Editor ed = sp.edit();
        if (currentPreset >= 0 && currentPreset < PRESET_CURVES_DB.length) {
            float[] c = Arrays.copyOf(PRESET_CURVES_DB[currentPreset], 5);
            for (int i = 0; i < c.length; i++) {
                ed.putFloat(KEY_BANDS + i, c[i]);
            }
        }
        ed.putInt(KEY_PRESET, PRESET_NAMES.length - 1); // Custom
        ed.putFloat(KEY_BANDS + bandIndex, Math.max(-12f, Math.min(12f, db)));
        ed.putBoolean(KEY_ENABLED, true);
        ed.apply();
    }

    public static int getBassBoost(Context context) {
        return context == null ? 0 : context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getInt(KEY_BASS, 0);
    }

    public static void setBassBoost(Context context, int strength0To1000) {
        if (context == null) return;
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
                .putInt(KEY_BASS, Math.max(0, Math.min(1000, strength0To1000)))
                .putBoolean(KEY_ENABLED, true)
                .apply();
    }

    public static int getVirtualizer(Context context) {
        return context == null ? 0 : context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getInt(KEY_VIRTUALIZER, 0);
    }

    public static void setVirtualizer(Context context, int strength0To1000) {
        if (context == null) return;
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
                .putInt(KEY_VIRTUALIZER, Math.max(0, Math.min(1000, strength0To1000)))
                .putBoolean(KEY_ENABLED, true)
                .apply();
    }

    public static void resetAll(Context context) {
        if (context == null) return;
        SharedPreferences.Editor ed = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit();
        ed.putBoolean(KEY_ENABLED, false);
        ed.putInt(KEY_PRESET, 0);
        ed.putInt(KEY_BASS, 0);
        ed.putInt(KEY_VIRTUALIZER, 0);
        for (int i = 0; i < 8; i++) ed.putFloat(KEY_BANDS + i, 0f);
        ed.apply();
    }

    public synchronized void release() {
        attachedAudioSessionId = 0;
        if (equalizer != null) {
            try { equalizer.release(); } catch (Throwable ignored) {}
            equalizer = null;
        }
        if (bassBoost != null) {
            try { bassBoost.release(); } catch (Throwable ignored) {}
            bassBoost = null;
        }
        if (virtualizer != null) {
            try { virtualizer.release(); } catch (Throwable ignored) {}
            virtualizer = null;
        }
    }
}

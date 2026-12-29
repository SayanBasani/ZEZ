package com.zez.app.util;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.UUID;

public class PreferencesHelper {
    private static final String PREF_NAME = "zez_prefs";
    private static final String KEY_DEVICE_ID = "device_id";
    private static final String KEY_DEVICE_TOKEN = "device_token";
    private static final String KEY_PERSISTENT_UUID = "persistent_uuid";
    private static final String KEY_API_URL = "api_url";
    private static final String KEY_LAST_SYNC = "last_sync_time";
    public static final String KEY_THEME_MODE = "theme_mode";
    public static final String KEY_THEME_PALETTE = "theme_palette";
    public static final String KEY_DYNAMIC_COLOR = "dynamic_color";
    public static final String KEY_FONT_SCALE = "font_scale";
    public static final String KEY_FONT_FAMILY = "font_family";
    public static final String KEY_ACCENT_COLOR = "accent_color";
    public static final String KEY_INCOMING_BUBBLE_COLOR = "incoming_bubble_color";

    public static final String PALETTE_GRAPHITE = "graphite";
    public static final String PALETTE_ARCTIC = "arctic";
    public static final String PALETTE_MIDNIGHT = "midnight";
    public static final String PALETTE_AMOLED = "amoled";
    public static final String PALETTE_OCEAN = "ocean";
    public static final String PALETTE_SAGE = "sage";
    public static final String PALETTE_SUNSET = "sunset";
    public static final String PALETTE_ROSE = "rose";

    public static final String DEFAULT_PALETTE = PALETTE_GRAPHITE;

    public static final String DEFAULT_ACCENT_COLOR = "#2563EB";
    public static final String COLOR_EMERALD = "#10B981";
    public static final String COLOR_CRIMSON = "#EF4444";
    public static final String COLOR_PINK = "#EC4899";
    public static final String COLOR_VIOLET = "#8B5CF6";
    public static final String COLOR_AMBER = "#F59E0B";
    public static final String COLOR_CYAN = "#06B6D4";

    public static final String[] ACCENT_PALETTE = {
            DEFAULT_ACCENT_COLOR,
            COLOR_EMERALD,
            COLOR_CRIMSON,
            COLOR_PINK,
            COLOR_VIOLET,
            COLOR_AMBER,
            COLOR_CYAN
    };

    public static final float FONT_SCALE_SMALL = 0.85f;
    public static final float FONT_SCALE_DEFAULT = 1.0f;
    public static final float FONT_SCALE_LARGE = 1.15f;
    public static final float FONT_SCALE_HUGE = 1.30f;

    public static final String FONT_FAMILY_SANS = "sans";
    public static final String FONT_FAMILY_CONDENSED = "condensed";
    public static final String FONT_FAMILY_MEDIUM = "medium";
    public static final String FONT_FAMILY_SERIF = "serif";
    public static final String FONT_FAMILY_MONOSPACE = "monospace";
    public static final String FONT_FAMILY_CASUAL = "casual";
    public static final String FONT_FAMILY_CURSIVE = "cursive";
    public static final String FONT_FAMILY_LIGHT = "light";
    public static final String FONT_FAMILY_BLACK = "black";

    public static final int THEME_SYSTEM = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM; // -1
    public static final int THEME_LIGHT = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO; // 1
    public static final int THEME_DARK = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES; // 2

    // Default primary API URL (with seamless multi-backend auto-failover across 4 nodes)
    public static final String DEFAULT_API_URL = "https://zez-backend.sayanbasani1.workers.dev";
    public static final String EMULATOR_API_URL = "http://10.0.2.2:3000";

    private static SharedPreferences getPrefs(Context context) {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isEmulator() {
        return android.os.Build.FINGERPRINT.contains("generic")
                || android.os.Build.FINGERPRINT.contains("emu64")
                || android.os.Build.FINGERPRINT.contains("sdk_gphone")
                || android.os.Build.HARDWARE.contains("goldfish")
                || android.os.Build.HARDWARE.contains("ranchu")
                || android.os.Build.MODEL.contains("google_sdk")
                || android.os.Build.MODEL.contains("Emulator")
                || android.os.Build.MODEL.contains("sdk_gphone")
                || android.os.Build.MODEL.contains("Android SDK")
                || android.os.Build.PRODUCT.contains("sdk_gphone");
    }

    public static String getPersistentUuid(Context context) {
        SharedPreferences prefs = getPrefs(context);
        String uuid = prefs.getString(KEY_PERSISTENT_UUID, null);
        if (uuid == null) {
            uuid = UUID.randomUUID().toString();
            prefs.edit().putString(KEY_PERSISTENT_UUID, uuid).apply();
        }
        return uuid;
    }

    public static String getDeviceId(Context context) {
        return getPrefs(context).getString(KEY_DEVICE_ID, null);
    }

    public static void setDeviceId(Context context, String deviceId) {
        getPrefs(context).edit().putString(KEY_DEVICE_ID, deviceId).apply();
    }

    public static String getDeviceToken(Context context) {
        return SecureTokenStore.readToken(getPrefs(context), KEY_DEVICE_TOKEN);
    }

    public static void setDeviceToken(Context context, String token) {
        SecureTokenStore.saveToken(getPrefs(context), KEY_DEVICE_TOKEN, token);
    }

    public static void clearAuthSession(Context context) {
        getPrefs(context).edit()
                .remove(KEY_DEVICE_TOKEN)
                .remove(KEY_DEVICE_ID)
                .apply();
    }

    public static String getApiUrl(Context context) {
        return BackendFailoverManager.getActiveBackendUrl(context);
    }

    private static String getAssetConfigUrl(Context context) {
        try (java.io.InputStream is = context.getAssets().open("backend_config.properties")) {
            java.util.Properties props = new java.util.Properties();
            props.load(is);
            return props.getProperty("BACKEND_URL");
        } catch (Exception ignored) {
            return null;
        }
    }

    public static void setApiUrl(Context context, String url) {
        BackendFailoverManager.setActiveBackendUrl(context, url);
    }

    public static void resetApiUrl(Context context) {
        BackendFailoverManager.resetToDefault(context);
    }

    public static long getLastSyncTime(Context context) {
        return getPrefs(context).getLong(KEY_LAST_SYNC, 0);
    }

    public static void setLastSyncTime(Context context, long time) {
        getPrefs(context).edit().putLong(KEY_LAST_SYNC, time).apply();
    }

    public static int getThemeMode(Context context) {
        return getPrefs(context).getInt(KEY_THEME_MODE, THEME_SYSTEM);
    }

    public static void setThemeMode(Context context, int mode) {
        getPrefs(context).edit().putInt(KEY_THEME_MODE, mode).apply();
    }

    public static String getThemePalette(Context context) {
        return getPrefs(context).getString(KEY_THEME_PALETTE, DEFAULT_PALETTE);
    }

    public static void setThemePalette(Context context, String palette) {
        if (palette != null) {
            getPrefs(context).edit().putString(KEY_THEME_PALETTE, palette).apply();
        }
    }

    public static boolean isDynamicColorEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_DYNAMIC_COLOR, false);
    }

    public static void setDynamicColorEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).apply();
    }

    public static void resetAppearance(Context context) {
        setThemeMode(context, THEME_SYSTEM);
        setThemePalette(context, DEFAULT_PALETTE);
        setDynamicColorEnabled(context, false);
    }

    public static final float MIN_BASE_FONT_SP = 10f;
    public static final float DEFAULT_BASE_FONT_SP = 14f;
    public static final float MAX_BASE_FONT_SP = 28f;

    public static float clampFontScale(float scale) {
        if (Float.isNaN(scale) || Float.isInfinite(scale)) return FONT_SCALE_DEFAULT;
        float minScale = MIN_BASE_FONT_SP / DEFAULT_BASE_FONT_SP;
        float maxScale = MAX_BASE_FONT_SP / DEFAULT_BASE_FONT_SP;
        return Math.max(minScale, Math.min(maxScale, scale));
    }

    public static float baseSpToScale(float sp) {
        float clamped = Math.max(MIN_BASE_FONT_SP, Math.min(MAX_BASE_FONT_SP, sp));
        return clamped / DEFAULT_BASE_FONT_SP;
    }

    public static int scaleToBaseSp(float scale) {
        return Math.round(clampFontScale(scale) * DEFAULT_BASE_FONT_SP);
    }

    public static float getFontScale(Context context) {
        return clampFontScale(getPrefs(context).getFloat(KEY_FONT_SCALE, FONT_SCALE_DEFAULT));
    }

    public static void setFontScale(Context context, float scale) {
        getPrefs(context).edit().putFloat(KEY_FONT_SCALE, clampFontScale(scale)).commit();
    }

    public static String getFontFamily(Context context) {
        String family = getPrefs(context).getString(KEY_FONT_FAMILY, FONT_FAMILY_SANS);
        return family != null ? family : FONT_FAMILY_SANS;
    }

    public static void setFontFamily(Context context, String family) {
        String safe = (family != null && !family.trim().isEmpty()) ? family : FONT_FAMILY_SANS;
        getPrefs(context).edit().putString(KEY_FONT_FAMILY, safe).commit();
    }

    public static void resetTypography(Context context) {
        getPrefs(context).edit()
                .putFloat(KEY_FONT_SCALE, FONT_SCALE_DEFAULT)
                .putString(KEY_FONT_FAMILY, FONT_FAMILY_SANS)
                .commit();
    }

    public static final String KEY_OUTGOING_BUBBLE_COLOR = "outgoing_bubble_color";
    public static final String KEY_INCOMING_TEXT_COLOR = "incoming_text_color";
    public static final String KEY_OUTGOING_TEXT_COLOR = "outgoing_text_color";

    /**
     * Validates and normalizes a 6-digit hex color (e.g. "#2563EB" or "2563eb").
     * Returns "#RRGGBB" uppercase or null if invalid.
     */
    public static String normalizeHexColor(String input) {
        if (input == null) return null;
        String trimmed = input.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.startsWith("#")) {
            trimmed = trimmed.substring(1);
        }
        if (trimmed.length() != 6) return null;
        for (int i = 0; i < 6; i++) {
            char c = trimmed.charAt(i);
            boolean isHex = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!isHex) return null;
        }
        return "#" + trimmed.toUpperCase(java.util.Locale.US);
    }

    public static String getAccentColor(Context context) {
        return getPrefs(context).getString(KEY_ACCENT_COLOR, DEFAULT_ACCENT_COLOR);
    }

    public static int getAccentColorInt(Context context) {
        String hex = getAccentColor(context);
        try {
            return android.graphics.Color.parseColor(hex);
        } catch (Exception e) {
            return android.graphics.Color.parseColor(DEFAULT_ACCENT_COLOR);
        }
    }

    public static void setAccentColor(Context context, String colorHex) {
        String normalized = normalizeHexColor(colorHex);
        if (normalized != null) {
            getPrefs(context).edit().putString(KEY_ACCENT_COLOR, normalized).commit();
        }
    }

    public static String getIncomingBubbleColor(Context context) {
        return getPrefs(context).getString(KEY_INCOMING_BUBBLE_COLOR, null);
    }

    public static void setIncomingBubbleColor(Context context, String colorHex) {
        String normalized = normalizeHexColor(colorHex);
        if (normalized != null) {
            getPrefs(context).edit().putString(KEY_INCOMING_BUBBLE_COLOR, normalized).commit();
        } else {
            getPrefs(context).edit().remove(KEY_INCOMING_BUBBLE_COLOR).commit();
        }
    }

    public static String getOutgoingBubbleColor(Context context) {
        return getPrefs(context).getString(KEY_OUTGOING_BUBBLE_COLOR, null);
    }

    public static void setOutgoingBubbleColor(Context context, String colorHex) {
        String normalized = normalizeHexColor(colorHex);
        if (normalized != null) {
            getPrefs(context).edit().putString(KEY_OUTGOING_BUBBLE_COLOR, normalized).commit();
        } else {
            getPrefs(context).edit().remove(KEY_OUTGOING_BUBBLE_COLOR).commit();
        }
    }

    public static int getEffectiveOutgoingBubbleColorInt(Context context) {
        String custom = getOutgoingBubbleColor(context);
        if (custom != null) {
            try {
                return android.graphics.Color.parseColor(custom);
            } catch (Exception ignored) {}
        }
        return getAccentColorInt(context);
    }

    public static String getIncomingTextColor(Context context) {
        return getPrefs(context).getString(KEY_INCOMING_TEXT_COLOR, null);
    }

    public static void setIncomingTextColor(Context context, String colorHex) {
        String normalized = normalizeHexColor(colorHex);
        if (normalized != null) {
            getPrefs(context).edit().putString(KEY_INCOMING_TEXT_COLOR, normalized).commit();
        } else {
            getPrefs(context).edit().remove(KEY_INCOMING_TEXT_COLOR).commit();
        }
    }

    public static String getOutgoingTextColor(Context context) {
        return getPrefs(context).getString(KEY_OUTGOING_TEXT_COLOR, null);
    }

    public static void setOutgoingTextColor(Context context, String colorHex) {
        String normalized = normalizeHexColor(colorHex);
        if (normalized != null) {
            getPrefs(context).edit().putString(KEY_OUTGOING_TEXT_COLOR, normalized).commit();
        } else {
            getPrefs(context).edit().remove(KEY_OUTGOING_TEXT_COLOR).commit();
        }
    }

    public static void resetBubbleCustomizations(Context context) {
        getPrefs(context).edit()
                .remove(KEY_INCOMING_BUBBLE_COLOR)
                .remove(KEY_OUTGOING_BUBBLE_COLOR)
                .remove(KEY_INCOMING_TEXT_COLOR)
                .remove(KEY_OUTGOING_TEXT_COLOR)
                .commit();
    }

    public static void resetAllColorStudio(Context context) {
        getPrefs(context).edit()
                .putString(KEY_ACCENT_COLOR, DEFAULT_ACCENT_COLOR)
                .remove(KEY_INCOMING_BUBBLE_COLOR)
                .remove(KEY_OUTGOING_BUBBLE_COLOR)
                .remove(KEY_INCOMING_TEXT_COLOR)
                .remove(KEY_OUTGOING_TEXT_COLOR)
                .commit();
    }

    private static final String KEY_NOTIF_ONBOARDING_PROMPTED = "notif_onboarding_prompted";

    public static boolean hasPromptedNotifOnboarding(Context context) {
        return getPrefs(context).getBoolean(KEY_NOTIF_ONBOARDING_PROMPTED, false);
    }

    public static void setPromptedNotifOnboarding(Context context, boolean prompted) {
        getPrefs(context).edit().putBoolean(KEY_NOTIF_ONBOARDING_PROMPTED, prompted).apply();
    }
}

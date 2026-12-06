package com.zez.app.wallpaper;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.zez.app.util.ChatPreferencesHelper;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

/**
 * Persistent storage for global and per-conversation wallpaper metadata.
 * Stores lightweight JSON strings only (never raw bitmaps or Base64 data).
 * Individual conversation overrides are keyed by stable conversation IDs and are
 * strictly isolated from global wallpaper updates/resets.
 */
public final class WallpaperPreferences {

    private static final String PREF_NAME = "zez_wallpaper_prefs";
    private static final String KEY_GLOBAL_WALLPAPER = "global_wallpaper_v1";
    private static final String KEY_CONV_PREFIX = "conv_wallpaper_";
    private static final String KEY_CONV_INDEX = "conv_wallpaper_index";
    private static final String KEY_LEGACY_MIGRATED = "legacy_migrated_v1";

    private WallpaperPreferences() {}

    private static SharedPreferences getPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public static synchronized void ensureLegacyMigrated(Context context) {
        if (context == null) return;
        SharedPreferences prefs = getPrefs(context);
        if (prefs.getBoolean(KEY_LEGACY_MIGRATED, false)) return;

        String legacyTheme = ChatPreferencesHelper.getChatTheme(context);
        float legacyDim = ChatPreferencesHelper.getWallpaperDim(context);

        if (!prefs.contains(KEY_GLOBAL_WALLPAPER)) {
            ChatWallpaperModel migrated = null;
            if ("custom".equalsIgnoreCase(legacyTheme)) {
                File legacyFile = new File(context.getFilesDir(), "custom_chat_wallpaper.jpg");
                if (legacyFile.exists()) {
                    migrated = ChatWallpaperModel.customImage(
                            "custom_legacy",
                            "My Photo",
                            Uri.fromFile(legacyFile).toString()
                    );
                }
            } else if ("charcoal".equalsIgnoreCase(legacyTheme)) {
                migrated = WallpaperRepository.findById("solid_charcoal");
            } else if ("emerald".equalsIgnoreCase(legacyTheme)) {
                migrated = WallpaperRepository.findById("grad_emerald");
            } else if ("ocean".equalsIgnoreCase(legacyTheme)) {
                migrated = WallpaperRepository.findById("grad_ocean");
            } else if ("sunset".equalsIgnoreCase(legacyTheme)) {
                migrated = WallpaperRepository.findById("grad_sunset");
            }

            if (migrated != null) {
                migrated = new ChatWallpaperModel(migrated);
                migrated.setDimOverlay(legacyDim);
                prefs.edit().putString(KEY_GLOBAL_WALLPAPER, migrated.toJson()).apply();
            } else if (legacyDim > 0.001f) {
                ChatWallpaperModel def = ChatWallpaperModel.systemDefault();
                def.setDimOverlay(legacyDim);
                prefs.edit().putString(KEY_GLOBAL_WALLPAPER, def.toJson()).apply();
            }
        }

        prefs.edit().putBoolean(KEY_LEGACY_MIGRATED, true).apply();
    }

    @NonNull
    public static ChatWallpaperModel getGlobalWallpaper(Context context) {
        ensureLegacyMigrated(context);
        String raw = getPrefs(context).getString(KEY_GLOBAL_WALLPAPER, null);
        ChatWallpaperModel model = ChatWallpaperModel.fromJson(raw);
        return model != null ? model : ChatWallpaperModel.systemDefault();
    }

    public static synchronized void setGlobalWallpaper(Context context, @Nullable ChatWallpaperModel model) {
        SharedPreferences prefs = getPrefs(context);
        ChatWallpaperModel previous = getGlobalWallpaper(context);
        if (model == null || model.getType() == ChatWallpaperModel.Type.SYSTEM_DEFAULT) {
            if (model != null && model.getDimOverlay() > 0.001f) {
                prefs.edit().putString(KEY_GLOBAL_WALLPAPER, model.toJson()).apply();
            } else {
                prefs.edit().remove(KEY_GLOBAL_WALLPAPER).apply();
            }
        } else {
            prefs.edit().putString(KEY_GLOBAL_WALLPAPER, model.toJson()).apply();
        }
        cleanupUnreferencedManagedImage(context, previous);
    }

    public static synchronized void resetGlobalWallpaper(Context context) {
        ChatWallpaperModel previous = getGlobalWallpaper(context);
        // Deliberately removes ONLY the global key; all per-conversation keys stay intact.
        getPrefs(context).edit().remove(KEY_GLOBAL_WALLPAPER).apply();
        cleanupUnreferencedManagedImage(context, previous);
    }

    @Nullable
    public static ChatWallpaperModel getConversationWallpaper(Context context, @Nullable String conversationKey) {
        if (conversationKey == null || conversationKey.trim().isEmpty()) return null;
        ensureLegacyMigrated(context);
        String raw = getPrefs(context).getString(KEY_CONV_PREFIX + conversationKey, null);
        return ChatWallpaperModel.fromJson(raw);
    }

    public static boolean hasConversationOverride(Context context, @Nullable String conversationKey) {
        if (conversationKey == null || conversationKey.trim().isEmpty()) return false;
        return getPrefs(context).contains(KEY_CONV_PREFIX + conversationKey);
    }

    public static synchronized void setConversationWallpaper(Context context, @Nullable String conversationKey,
                                                             @Nullable ChatWallpaperModel model) {
        if (conversationKey == null || conversationKey.trim().isEmpty()) return;
        if (model == null) {
            resetConversationWallpaper(context, conversationKey);
            return;
        }
        SharedPreferences prefs = getPrefs(context);
        ChatWallpaperModel previous = getConversationWallpaper(context, conversationKey);
        Set<String> index = new HashSet<>(prefs.getStringSet(KEY_CONV_INDEX, new HashSet<>()));
        index.add(conversationKey);
        prefs.edit()
                .putString(KEY_CONV_PREFIX + conversationKey, model.toJson())
                .putStringSet(KEY_CONV_INDEX, index)
                .apply();
        cleanupUnreferencedManagedImage(context, previous);
    }

    public static synchronized void resetConversationWallpaper(Context context, @Nullable String conversationKey) {
        if (conversationKey == null || conversationKey.trim().isEmpty()) return;
        SharedPreferences prefs = getPrefs(context);
        ChatWallpaperModel previous = getConversationWallpaper(context, conversationKey);
        Set<String> index = new HashSet<>(prefs.getStringSet(KEY_CONV_INDEX, new HashSet<>()));
        index.remove(conversationKey);
        prefs.edit()
                .remove(KEY_CONV_PREFIX + conversationKey)
                .putStringSet(KEY_CONV_INDEX, index)
                .apply();
        cleanupUnreferencedManagedImage(context, previous);
    }

    @NonNull
    public static ChatWallpaperModel getEffectiveWallpaper(Context context, @Nullable String conversationKey) {
        ChatWallpaperModel conv = getConversationWallpaper(context, conversationKey);
        if (conv != null) {
            return conv;
        }
        return getGlobalWallpaper(context);
    }

    /**
     * Safely deletes an app-managed wallpaper file only when no global or
     * per-conversation configuration still references its URI.
     */
    private static void cleanupUnreferencedManagedImage(Context context, @Nullable ChatWallpaperModel candidate) {
        if (candidate == null || candidate.getType() != ChatWallpaperModel.Type.CUSTOM_IMAGE) return;
        String uri = candidate.getImageUri();
        if (uri == null || uri.isEmpty()) return;

        File managedDir = new File(context.getFilesDir(), "wallpapers");
        String managedPrefix = Uri.fromFile(managedDir).toString();
        if (!uri.startsWith(managedPrefix)) return;

        if (isUriReferenced(context, uri)) return;

        try {
            String path = Uri.parse(uri).getPath();
            if (path != null) {
                File f = new File(path);
                if (f.exists() && f.getParentFile() != null && f.getParentFile().equals(managedDir)) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        } catch (Exception ignored) {}
    }

    private static boolean isUriReferenced(Context context, String uri) {
        ChatWallpaperModel global = getGlobalWallpaper(context);
        if (global.getType() == ChatWallpaperModel.Type.CUSTOM_IMAGE && uri.equals(global.getImageUri())) {
            return true;
        }
        SharedPreferences prefs = getPrefs(context);
        Set<String> index = prefs.getStringSet(KEY_CONV_INDEX, new HashSet<>());
        for (String key : index) {
            ChatWallpaperModel conv = ChatWallpaperModel.fromJson(prefs.getString(KEY_CONV_PREFIX + key, null));
            if (conv != null && conv.getType() == ChatWallpaperModel.Type.CUSTOM_IMAGE && uri.equals(conv.getImageUri())) {
                return true;
            }
        }
        return false;
    }
}

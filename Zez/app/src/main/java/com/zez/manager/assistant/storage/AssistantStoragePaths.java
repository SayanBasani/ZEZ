package com.zez.manager.assistant.storage;

import android.content.Context;

import java.io.File;

/**
 * Defines strictly application-owned storage directories for the ZEZ Assistant.
 *
 * <p>All assistant-owned files reside in app-private internal storage (or app-specific
 * external storage when large model storage is explicitly needed) so Android's package
 * uninstall automatically removes every assistant artifact without touching shared user folders.
 */
public final class AssistantStoragePaths {
    public static final String ROOT_DIR_NAME = "assistant";
    public static final String MODELS_SUBDIR = "models";
    public static final String TEMP_DOWNLOADS_SUBDIR = "downloads_tmp";
    public static final String RUNTIME_SUBDIR = "runtime";
    public static final String LOGS_SUBDIR = "logs";
    public static final String RECENTLY_DELETED_SUBDIR = "recently_deleted";
    public static final String RECENTLY_DELETED_META_FILE = "recently_deleted_meta.json";
    public static final String EXTERNAL_MODELS_DIR_NAME = "assistant_models";
    public static final String PREFS_NAME = "assistant_prefs";
    public static final String HISTORY_DB_NAME = "zez_assistant_history.db";

    private AssistantStoragePaths() {}

    public static File getAssistantRootDir(Context context) {
        return new File(context.getApplicationContext().getFilesDir(), ROOT_DIR_NAME);
    }

    public static File getModelsDir(Context context) {
        return new File(getAssistantRootDir(context), MODELS_SUBDIR);
    }

    public static File getTempDownloadsDir(Context context) {
        return new File(getAssistantRootDir(context), TEMP_DOWNLOADS_SUBDIR);
    }

    public static File getRuntimeDataDir(Context context) {
        return new File(getAssistantRootDir(context), RUNTIME_SUBDIR);
    }

    public static File getLogsDir(Context context) {
        return new File(getAssistantRootDir(context), LOGS_SUBDIR);
    }

    public static File getRecentlyDeletedDir(Context context) {
        return new File(getAssistantRootDir(context), RECENTLY_DELETED_SUBDIR);
    }

    public static File getRecentlyDeletedMetadataFile(Context context) {
        return new File(getAssistantRootDir(context), RECENTLY_DELETED_META_FILE);
    }

    public static File getAssistantCacheDir(Context context) {
        return new File(context.getApplicationContext().getCacheDir(), ROOT_DIR_NAME);
    }

    /**
     * App-specific external directory for large model packages if internal storage is constrained.
     * Removed automatically by Android on package uninstall. Returns {@code null} if external
     * storage is currently unmounted.
     */
    public static File getAppSpecificExternalModelsDir(Context context) {
        return context.getApplicationContext().getExternalFilesDir(EXTERNAL_MODELS_DIR_NAME);
    }

    /**
     * Cleans only incomplete temporary staging files inside {@code tempDir}.
     * Never touches validated installed models or user-owned files.
     *
     * @return number of temporary files/directories removed.
     */
    public static int cleanupIncompleteTempFiles(File tempDir) {
        if (tempDir == null || !tempDir.exists() || !tempDir.isDirectory()) {
            return 0;
        }
        File[] children = tempDir.listFiles();
        if (children == null) {
            return 0;
        }
        int removed = 0;
        for (File child : children) {
            if (deleteRecursively(child)) {
                removed++;
            }
        }
        return removed;
    }

    private static boolean deleteRecursively(File target) {
        if (target == null || !target.exists()) {
            return false;
        }
        if (target.isDirectory()) {
            File[] children = target.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        return target.delete();
    }
}

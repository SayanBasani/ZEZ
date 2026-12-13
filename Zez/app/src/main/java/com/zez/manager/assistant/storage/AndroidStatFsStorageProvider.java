package com.zez.manager.assistant.storage;

import android.content.Context;
import android.os.StatFs;

import java.io.File;

/**
 * Android {@link StatFs}-backed storage availability provider for internal app storage.
 */
public final class AndroidStatFsStorageProvider implements ModelStoragePreflightManager.StorageAvailabilityProvider {
    private final Context appContext;

    public AndroidStatFsStorageProvider(Context context) {
        this.appContext = context != null ? context.getApplicationContext() : null;
    }

    @Override
    public long getAvailableBytes() {
        if (appContext == null) return -1L;
        try {
            File target = appContext.getFilesDir();
            if (target == null || !target.exists()) return -1L;
            StatFs statFs = new StatFs(target.getAbsolutePath());
            return statFs.getAvailableBytes();
        } catch (Throwable t) {
            return -1L;
        }
    }
}

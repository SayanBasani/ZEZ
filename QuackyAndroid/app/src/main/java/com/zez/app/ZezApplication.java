package com.zez.app;

import android.app.Application;
import android.util.Log;

import com.zez.app.receiver.BootReceiver;
import com.zez.app.service.QuackyBackgroundService;
import com.zez.app.util.AlarmHelper;
import com.zez.app.util.ChatNotificationHelper;
import com.zez.app.util.ChatNotificationManager;
import com.zez.app.util.QuackyStorageHelper;

public class ZezApplication extends Application {
    private static final String TAG = "ZezApplication";

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "Zez Application initialized.");

        // Apply saved theme (System Default / Light / Dark) & dynamic colors
        com.zez.app.theme.ThemeManager.init(this);

        // Pre-register notification channels & start background/main-loop services asynchronously
        final java.util.concurrent.ExecutorService startupExec = java.util.concurrent.Executors.newSingleThreadExecutor();
        startupExec.execute(() -> {
            ChatNotificationHelper.createNotificationChannel(this);
            ChatNotificationHelper.createCallNotificationChannel(this);
            BootReceiver.schedulePeriodicSync(this);
            QuackyStorageHelper.initDirectories(this);
            try {
                AlarmHelper.schedulePeriodicAlarmSync(this);
                AlarmHelper.syncWithBackend(this, null);
            } catch (Exception e) {
                Log.e(TAG, "Failed to initialize alarm background sync: " + e.getMessage(), e);
            }
        });
        startupExec.shutdown();

        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            ChatNotificationManager.getInstance().start(this);
            QuackyBackgroundService.ensureRunning(this);
        });
    }
}

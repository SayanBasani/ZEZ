package com.zez.app.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.zez.app.MainActivity;
import com.zez.app.R;
import com.zez.app.receiver.QuackyRestartReceiver;
import com.zez.app.util.ChatNotificationManager;
import com.zez.app.util.ChatPreferencesHelper;

/**
 * Self-hosted minimal silent foreground service (Option B, zero Firebase/Google dependency).
 * Keeps the /ws/notify WebSocket alive in the background so incoming Quacky messages and calls
 * trigger immediate notifications and full-screen ringing even when the app is closed or locked.
 * Uses IMPORTANCE_MIN (no sound, no vibration, no popup, no badge) for minimal battery & UI impact.
 */
public class QuackyBackgroundService extends Service {
    private static final String TAG = "QuackyBgService";
    public static final String CHANNEL_ID = "quacky_bg_listener_min";
    public static final int NOTIFICATION_ID = 3901;

    public static boolean shouldStayRunning(Context context) {
        if (context == null) return false;
        return ChatPreferencesHelper.isChatRegistered(context)
                && ChatPreferencesHelper.isAlwaysOnCallListenerEnabled(context);
    }

    public static void ensureRunning(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        if (!shouldStayRunning(appCtx)) {
            stopIfRunning(appCtx);
            return;
        }
        try {
            ContextCompat.startForegroundService(appCtx, new Intent(appCtx, QuackyBackgroundService.class));
        } catch (Throwable t) {
            Log.w(TAG, "Foreground service start deferred: " + t.getMessage());
        }
        ChatNotificationManager.getInstance().start(appCtx);
        ChatNotificationManager.getInstance().ensureConnectedAsync(appCtx);
        QuackyRestartReceiver.scheduleNextAlarm(appCtx);
    }

    public static void ensureRunningFromReceiver(Context context, boolean systemBroadcastAllowed) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        if (!shouldStayRunning(appCtx)) return;
        if (systemBroadcastAllowed) {
            try {
                ContextCompat.startForegroundService(appCtx, new Intent(appCtx, QuackyBackgroundService.class));
            } catch (Throwable t) {
                Log.w(TAG, "Receiver foreground start skipped: " + t.getMessage());
            }
        }
        ChatNotificationManager.getInstance().start(appCtx);
        ChatNotificationManager.getInstance().ensureConnectedAsync(appCtx);
        QuackyRestartReceiver.scheduleNextAlarm(appCtx);
    }

    public static void stopIfRunning(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        dismissPersistentNotification(appCtx);
        try {
            appCtx.stopService(new Intent(appCtx, QuackyBackgroundService.class));
        } catch (Throwable ignored) {}
    }

    public static void dismissPersistentNotification(Context context) {
        if (context == null) return;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(NOTIFICATION_ID);
            }
        } catch (Throwable ignored) {}
    }

    private void ensureSilentChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    "Background Connection",
                    NotificationManager.IMPORTANCE_MIN
            );
            ch.setDescription("Keeps Quacky connected for instant messages and calls.");
            ch.setShowBadge(false);
            ch.enableLights(false);
            ch.enableVibration(false);
            ch.setSound(null, null);
            ch.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
            nm.createNotificationChannel(ch);
        }
    }

    private Notification buildSilentNotification() {
        ensureSilentChannel();
        Intent launch = new Intent(this, MainActivity.class);
        launch.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                this,
                0,
                launch,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notifications)
                .setContentTitle("Quacky")
                .setContentText("Listening for messages & calls")
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setSilent(true)
                .setOngoing(true)
                .setShowWhen(false)
                .setContentIntent(pi)
                .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Context appCtx = getApplicationContext();
        if (!shouldStayRunning(appCtx)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            Notification n = buildSilentNotification();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIFICATION_ID, n);
            }
        } catch (Throwable t) {
            Log.w(TAG, "startForeground failed: " + t.getMessage());
        }
        ChatNotificationManager.getInstance().start(appCtx);
        ChatNotificationManager.getInstance().ensureConnectedAsync(appCtx);
        QuackyRestartReceiver.scheduleNextAlarm(appCtx);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        dismissPersistentNotification(getApplicationContext());
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

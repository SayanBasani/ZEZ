package com.zez.app.service;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;

import com.zez.app.receiver.QuackyRestartReceiver;
import com.zez.app.util.ChatNotificationManager;
import com.zez.app.util.ChatPreferencesHelper;

/**
 * Coordinator for self-hosted real-time call & message delivery without any persistent taskbar
 * foreground notification. Keeps WebSocket + AlarmManager/WorkManager wakeup checks active so
 * Android notifications and full-screen ringing popups appear ONLY when a real call or message arrives.
 */
public class QuackyBackgroundService extends Service {
    private static final String TAG = "QuackyBgService";
    public static final String CHANNEL_ID = "quacky_bg_sync_channel";
    public static final int NOTIFICATION_ID = 3901;

    public static boolean shouldStayRunning(Context context) {
        if (context == null) return false;
        return ChatPreferencesHelper.isChatRegistered(context)
                && ChatPreferencesHelper.isAlwaysOnCallListenerEnabled(context);
    }

    public static void ensureRunning(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        // Ensure zero constant taskbar notification stays visible from older foreground behavior
        stopIfRunning(appCtx);
        deleteLegacySyncChannel(appCtx);
        if (!ChatPreferencesHelper.isChatRegistered(appCtx)) {
            return;
        }
        ChatNotificationManager.getInstance().start(appCtx);
        ChatNotificationManager.getInstance().ensureConnectedAsync(appCtx);
        if (ChatPreferencesHelper.isAlwaysOnCallListenerEnabled(appCtx)) {
            QuackyRestartReceiver.scheduleNextAlarm(appCtx);
        }
    }

    /**
     * Silent wakeup path from AlarmManager/Boot receivers without launching a persistent
     * foreground-service taskbar notification.
     */
    public static void ensureRunningFromReceiver(Context context, boolean systemBroadcastAllowed) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        dismissPersistentNotification(appCtx);
        if (!shouldStayRunning(appCtx)) return;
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

    private static void deleteLegacySyncChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) != null) {
                nm.deleteNotificationChannel(CHANNEL_ID);
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Context appCtx = getApplicationContext();
        dismissPersistentNotification(appCtx);
        deleteLegacySyncChannel(appCtx);
        try {
            stopForeground(true);
        } catch (Throwable ignored) {}
        stopSelf();
        return START_NOT_STICKY;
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

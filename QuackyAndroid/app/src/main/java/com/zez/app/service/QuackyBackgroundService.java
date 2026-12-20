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
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.zez.app.MainActivity;
import com.zez.app.R;
import com.zez.app.receiver.QuackyRestartReceiver;
import com.zez.app.util.BackgroundCallHelper;
import com.zez.app.util.ChatNotificationManager;
import com.zez.app.util.ChatPreferencesHelper;

/**
 * Lightweight self-hosted persistent call & message WebSocket foreground service
 * (zero Firebase/external push dependencies). Keeps a silent IMPORTANCE_MIN
 * notification so Android does not kill the real-time socket when Quacky is closed
 * or swiped from Recents, enabling instant incoming-call full-screen wakeups.
 */
public class QuackyBackgroundService extends Service {
    private static final String TAG = "QuackyBgService";
    public static final String CHANNEL_ID = "quacky_bg_sync_channel";
    public static final int NOTIFICATION_ID = 3901;
    private static final long KEEPALIVE_INTERVAL_MS = 25_000L;

    private final Handler keepaliveHandler = new Handler(Looper.getMainLooper());
    private final Runnable keepaliveRunnable = new Runnable() {
        @Override
        public void run() {
            Context appCtx = getApplicationContext();
            if (!shouldStayRunning(appCtx)) {
                stopSelf();
                return;
            }
            ChatNotificationManager.getInstance().ensureConnectedAsync(appCtx);
            keepaliveHandler.postDelayed(this, KEEPALIVE_INTERVAL_MS);
        }
    };

    public static boolean shouldStayRunning(Context context) {
        if (context == null) return false;
        return ChatPreferencesHelper.isChatRegistered(context)
                && ChatPreferencesHelper.isAlwaysOnCallListenerEnabled(context);
    }

    public static void ensureRunning(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        if (!ChatPreferencesHelper.isChatRegistered(appCtx)) {
            stopIfRunning(appCtx);
            return;
        }
        ChatNotificationManager.getInstance().start(appCtx);
        QuackyRestartReceiver.scheduleNextAlarm(appCtx);
        if (!ChatPreferencesHelper.isAlwaysOnCallListenerEnabled(appCtx)) {
            stopIfRunning(appCtx);
            return;
        }
        startForegroundServiceSafely(appCtx);
    }

    /**
     * Safe entry point from BroadcastReceivers (Alarm/Boot). On Android 12+,
     * background FGS launches can be restricted unless battery-exempted or on BOOT_COMPLETED,
     * so failures fall back silently to QuackyRestartReceiver + in-process poller.
     */
    public static void ensureRunningFromReceiver(Context context, boolean systemBroadcastAllowed) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        if (!shouldStayRunning(appCtx)) return;
        ChatNotificationManager.getInstance().start(appCtx);
        if (systemBroadcastAllowed || BackgroundCallHelper.isIgnoringBatteryOptimizations(appCtx)
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            startForegroundServiceSafely(appCtx);
        }
    }

    private static void startForegroundServiceSafely(Context appCtx) {
        try {
            Intent intent = new Intent(appCtx, QuackyBackgroundService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appCtx.startForegroundService(intent);
            } else {
                appCtx.startService(intent);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Deferred background service start: " + t.getMessage());
        }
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

    private static void ensureSilentChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel existing = nm.getNotificationChannel(CHANNEL_ID);
            if (existing != null && existing.getImportance() <= NotificationManager.IMPORTANCE_MIN) {
                return;
            }
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Call & Message Listener",
                    NotificationManager.IMPORTANCE_MIN
            );
            channel.setDescription("Keeps Quacky ready to ring immediately for incoming calls");
            channel.setSound(null, null);
            channel.enableVibration(false);
            channel.enableLights(false);
            channel.setShowBadge(false);
            channel.setLockscreenVisibility(NotificationCompat.VISIBILITY_SECRET);
            nm.createNotificationChannel(channel);
        } catch (Throwable ignored) {}
    }

    private Notification buildForegroundNotification() {
        ensureSilentChannel(this);
        Intent launchIntent = new Intent(this, MainActivity.class);
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                this,
                3902,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_call)
                .setContentTitle("Quacky Call Service")
                .setContentText("Ready for incoming calls & messages")
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setSilent(true)
                .setOngoing(true)
                .setShowWhen(false)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
                .build();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        promoteToForeground();
    }

    private void promoteToForeground() {
        try {
            Notification notif = buildForegroundNotification();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING);
            } else {
                startForeground(NOTIFICATION_ID, notif);
            }
        } catch (Throwable t) {
            Log.w(TAG, "promoteToForeground error: " + t.getMessage());
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Context appCtx = getApplicationContext();
        if (!shouldStayRunning(appCtx)) {
            dismissPersistentNotification(appCtx);
            try {
                stopForeground(true);
            } catch (Throwable ignored) {}
            stopSelf();
            return START_NOT_STICKY;
        }

        promoteToForeground();
        ChatNotificationManager.getInstance().start(appCtx);
        ChatNotificationManager.getInstance().ensureConnectedAsync(appCtx);
        QuackyRestartReceiver.scheduleNextAlarm(appCtx);

        keepaliveHandler.removeCallbacks(keepaliveRunnable);
        keepaliveHandler.postDelayed(keepaliveRunnable, KEEPALIVE_INTERVAL_MS);
        return START_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        Context appCtx = getApplicationContext();
        if (shouldStayRunning(appCtx)) {
            QuackyRestartReceiver.scheduleNextAlarm(appCtx, 1500L);
        }
    }

    @Override
    public void onDestroy() {
        keepaliveHandler.removeCallbacks(keepaliveRunnable);
        Context appCtx = getApplicationContext();
        if (shouldStayRunning(appCtx)) {
            QuackyRestartReceiver.scheduleNextAlarm(appCtx, 2500L);
        } else {
            dismissPersistentNotification(appCtx);
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

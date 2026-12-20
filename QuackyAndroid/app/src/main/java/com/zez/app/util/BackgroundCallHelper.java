package com.zez.app.util;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

import androidx.core.content.ContextCompat;

/**
 * Diagnostics and system-permission helpers for self-hosted (non-Firebase)
 * closed-app incoming call delivery via persistent WebSocket + fullScreenIntent.
 */
public final class BackgroundCallHelper {

    public static final class ReadinessStatus {
        public final boolean ready;
        public final String summary;

        public ReadinessStatus(boolean ready, String summary) {
            this.ready = ready;
            this.summary = summary;
        }
    }

    private BackgroundCallHelper() {}

    public static boolean isIgnoringBatteryOptimizations(Context context) {
        if (context == null) return false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isIgnoringBatteryOptimizations(context.getPackageName());
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean canUseFullScreenIntent(Context context) {
        if (context == null) return false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true;
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            return nm == null || nm.canUseFullScreenIntent();
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static boolean canPostNotifications(Context context) {
        if (context == null) return false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true;
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static ReadinessStatus getReadiness(Context context) {
        boolean registered = ChatPreferencesHelper.isChatRegistered(context);
        boolean listenerEnabled = ChatPreferencesHelper.isAlwaysOnCallListenerEnabled(context);
        boolean notifGranted = canPostNotifications(context);
        boolean batteryIgnored = isIgnoringBatteryOptimizations(context);
        boolean fullScreenAllowed = canUseFullScreenIntent(context);
        return computeReadinessSummary(registered, listenerEnabled, notifGranted, batteryIgnored, fullScreenAllowed);
    }

    public static ReadinessStatus computeReadinessSummary(
            boolean registered,
            boolean listenerEnabled,
            boolean notifGranted,
            boolean batteryIgnored,
            boolean fullScreenAllowed) {
        if (!registered) {
            return new ReadinessStatus(false, "Sign in to Chat to receive incoming calls");
        }
        if (!listenerEnabled) {
            return new ReadinessStatus(false, "Background call listener is paused (only rings while app is open)");
        }
        if (!notifGranted) {
            return new ReadinessStatus(false, "Setup needed: Notification permission required");
        }
        if (!fullScreenAllowed) {
            return new ReadinessStatus(false, "Setup needed: Allow Full-Screen incoming calls");
        }
        if (!batteryIgnored) {
            return new ReadinessStatus(false, "Quiet mode · Allow unrestricted battery for Doze reliability");
        }
        return new ReadinessStatus(true, "Active · Rings cleanly even when Quacky is closed");
    }

    public static void requestBatteryOptimizationExemption(Activity activity) {
        if (activity == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                intent.setData(Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(intent);
                return;
            } catch (Throwable ignored) {}
            try {
                activity.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Throwable ignored) {}
        }
    }

    public static void openFullScreenIntentSettings(Activity activity) {
        if (activity == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT);
                intent.setData(Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(intent);
                return;
            } catch (Throwable ignored) {}
        }
        openAppNotificationSettings(activity);
    }

    public static void openAppNotificationSettings(Activity activity) {
        if (activity == null) return;
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName());
            } else {
                intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + activity.getPackageName()));
            }
            activity.startActivity(intent);
        } catch (Throwable ignored) {}
    }
}

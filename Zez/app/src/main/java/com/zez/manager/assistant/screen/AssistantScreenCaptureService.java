package com.zez.manager.assistant.screen;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import androidx.core.app.NotificationCompat;

import com.zez.manager.R;

import java.util.Collections;

/**
 * Ephemeral foreground service for Android 14+ MediaProjection compliance.
 * Captures at most one in-memory frame on explicit user consent, never writes
 * screenshots to disk, and immediately stops itself and its foreground notification.
 */
public final class AssistantScreenCaptureService extends Service {
    public static final String ACTION_START_CAPTURE = "com.zez.manager.assistant.ACTION_START_CAPTURE";
    public static final String ACTION_STOP_CAPTURE = "com.zez.manager.assistant.ACTION_STOP_CAPTURE";
    public static final String EXTRA_RESULT_CODE = "extra_result_code";
    public static final String EXTRA_RESULT_DATA = "extra_result_data";

    private static final String CHANNEL_ID = "zez_assistant_screen_capture";
    private static final int NOTIFICATION_ID = 4109;

    private static volatile ScreenCaptureBridge.Callback activeCallback;

    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private boolean frameDelivered;

    public static void setActiveCallback(ScreenCaptureBridge.Callback callback) {
        activeCallback = callback;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP_CAPTURE.equals(intent.getAction())) {
            releaseResources();
            stopForegroundCompat();
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_START_CAPTURE.equals(intent.getAction())) {
            int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
            Intent resultData = intent.getParcelableExtra(EXTRA_RESULT_DATA);
            if (resultData == null) {
                notifyFailure("Missing MediaProjection consent token.");
                stopSelf();
                return START_NOT_STICKY;
            }

            startForegroundWithProjectionType();
            beginSingleFrameCapture(resultCode, resultData);
        }
        return START_NOT_STICKY;
    }

    private void startForegroundWithProjectionType() {
        createNotificationChannel();
        Intent stopIntent = new Intent(this, AssistantScreenCaptureService.class);
        stopIntent.setAction(ACTION_STOP_CAPTURE);
        PendingIntent stopPending = PendingIntent.getService(
                this, 0, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("ZEZ Screen Understanding")
                .setContentText("One-time screen capture in progress")
                .setSmallIcon(R.drawable.ic_assistant)
                .setOngoing(true)
                .addAction(0, "Stop", stopPending)
                .build();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void beginSingleFrameCapture(int resultCode, Intent resultData) {
        MediaProjectionManager mgr = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (mgr == null) {
            notifyFailure("MediaProjectionManager unavailable.");
            stopCleanly();
            return;
        }

        try {
            mediaProjection = mgr.getMediaProjection(resultCode, resultData);
            if (mediaProjection == null) {
                notifyFailure("MediaProjection session unavailable.");
                stopCleanly();
                return;
            }

            Handler mainHandler = new Handler(Looper.getMainLooper());
            mediaProjection.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    super.onStop();
                    if (!frameDelivered && activeCallback != null) {
                        activeCallback.onProjectionRevoked();
                    }
                    stopCleanly();
                }
            }, mainHandler);

            DisplayMetrics metrics = new DisplayMetrics();
            WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            if (wm != null && wm.getDefaultDisplay() != null) {
                wm.getDefaultDisplay().getRealMetrics(metrics);
            }
            int width = Math.max(360, metrics.widthPixels);
            int height = Math.max(640, metrics.heightPixels);
            int density = Math.max(160, metrics.densityDpi);

            imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
            imageReader.setOnImageAvailableListener(reader -> {
                if (frameDelivered) return;
                frameDelivered = true;
                try (Image image = reader.acquireLatestImage()) {
                    if (image != null && activeCallback != null) {
                        // In-memory dimensions only; frame bytes discarded immediately without disk write
                        activeCallback.onFrameCaptured(
                                image.getWidth(),
                                image.getHeight(),
                                Collections.emptyList(),
                                false);
                    } else if (activeCallback != null) {
                        activeCallback.onCaptureFailed("Captured frame was empty.");
                    }
                } catch (Exception ex) {
                    notifyFailure("Frame capture error: " + ex.getClass().getSimpleName());
                } finally {
                    stopCleanly();
                }
            }, mainHandler);

            virtualDisplay = mediaProjection.createVirtualDisplay(
                    "zez-assistant-single-frame",
                    width,
                    height,
                    density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    imageReader.getSurface(),
                    null,
                    mainHandler);
        } catch (SecurityException se) {
            notifyFailure("MediaProjection permission revoked or invalid.");
            stopCleanly();
        } catch (Exception ex) {
            notifyFailure("MediaProjection error: " + ex.getClass().getSimpleName());
            stopCleanly();
        }
    }

    private void notifyFailure(String msg) {
        if (activeCallback != null) {
            activeCallback.onCaptureFailed(msg);
        }
    }

    private void stopCleanly() {
        releaseResources();
        stopForegroundCompat();
        stopSelf();
    }

    private void releaseResources() {
        if (virtualDisplay != null) {
            try {
                virtualDisplay.release();
            } catch (Exception ignored) {}
            virtualDisplay = null;
        }
        if (imageReader != null) {
            try {
                imageReader.close();
            } catch (Exception ignored) {}
            imageReader = null;
        }
        if (mediaProjection != null) {
            try {
                mediaProjection.stop();
            } catch (Exception ignored) {}
            mediaProjection = null;
        }
    }

    private void stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "ZEZ Screen Understanding",
                    NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.createNotificationChannel(channel);
            }
        }
    }

    @Override
    public void onDestroy() {
        releaseResources();
        super.onDestroy();
    }
}

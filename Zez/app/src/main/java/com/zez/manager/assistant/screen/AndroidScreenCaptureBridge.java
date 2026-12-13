package com.zez.manager.assistant.screen;

import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Build;

import androidx.core.content.ContextCompat;

/**
 * Android {@link ScreenCaptureBridge} dispatching single-frame MediaProjection capture
 * through {@link AssistantScreenCaptureService}.
 */
public final class AndroidScreenCaptureBridge implements ScreenCaptureBridge {
    private final Context appContext;

    public AndroidScreenCaptureBridge(Context context) {
        this.appContext = context != null ? context.getApplicationContext() : null;
    }

    @Override
    public boolean isCaptureSupported() {
        if (appContext == null) return false;
        return appContext.getSystemService(Context.MEDIA_PROJECTION_SERVICE) instanceof MediaProjectionManager;
    }

    public Intent createConsentIntent() {
        if (appContext == null) return null;
        MediaProjectionManager mgr =
                (MediaProjectionManager) appContext.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        return mgr != null ? mgr.createScreenCaptureIntent() : null;
    }

    @Override
    public boolean startSingleFrameCapture(int resultCode, Object consentData, Callback callback) {
        if (appContext == null || !(consentData instanceof Intent)) {
            return false;
        }
        AssistantScreenCaptureService.setActiveCallback(callback);
        Intent serviceIntent = new Intent(appContext, AssistantScreenCaptureService.class);
        serviceIntent.setAction(AssistantScreenCaptureService.ACTION_START_CAPTURE);
        serviceIntent.putExtra(AssistantScreenCaptureService.EXTRA_RESULT_CODE, resultCode);
        serviceIntent.putExtra(AssistantScreenCaptureService.EXTRA_RESULT_DATA, (Intent) consentData);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(appContext, serviceIntent);
        } else {
            appContext.startService(serviceIntent);
        }
        return true;
    }

    @Override
    public void stopCapture() {
        AssistantScreenCaptureService.setActiveCallback(null);
        if (appContext == null) return;
        Intent stopIntent = new Intent(appContext, AssistantScreenCaptureService.class);
        stopIntent.setAction(AssistantScreenCaptureService.ACTION_STOP_CAPTURE);
        appContext.startService(stopIntent);
    }
}

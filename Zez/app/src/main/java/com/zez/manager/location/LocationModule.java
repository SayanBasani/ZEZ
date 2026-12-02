package com.zez.manager.location;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.content.ContextCompat;

import java.util.List;

/**
 * Modular entry point for Zez offline location tracking.
 * Keeping all integration behind this class allows effortless removal if needed.
 */
public final class LocationModule {
    private LocationModule() {}

    public static void init(Context context) {
        if (context == null) return;
        LocationTracker.ensureTrackingActive(context);
        LocationTracker.requestImmediateCurrentLocation(context);
        LocationSyncWorker.schedulePeriodic(context);
        LocationSyncWorker.enqueueConnectedFlush(context);
    }

    public static void onPermissionsUpdated(Context context) {
        if (context == null) return;
        LocationTracker.ensureTrackingActive(context);
        LocationTracker.requestImmediateCurrentLocation(context);
        LocationSyncWorker.schedulePeriodic(context);
        LocationSyncWorker.enqueueConnectedFlush(context);
    }

    public static void collectMissingPermissions(Context context, List<String> needed) {
        if (context == null || needed == null) return;
        boolean hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;

        if (!hasFine) needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (!hasCoarse) needed.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        if ((hasFine || hasCoarse) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.ACCESS_BACKGROUND_LOCATION);
            }
        }
    }
}

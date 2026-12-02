package com.zez.manager.location;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

/**
 * Silent native Android LocationManager tracker (GPS + Network + Passive).
 * Works completely offline and queues fixes to SQLite for later upload.
 */
public final class LocationTracker {
    private static final String TAG = "ZezLocationTracker";
    private static volatile boolean listenersRegistered = false;
    private static LocationListener sharedListener;

    private LocationTracker() {}

    public static boolean hasLocationPermission(Context context) {
        if (context == null) return false;
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressLint("MissingPermission")
    public static synchronized void ensureTrackingActive(Context context) {
        if (context == null || !hasLocationPermission(context) || listenersRegistered) return;
        Context appCtx = context.getApplicationContext();
        try {
            LocationManager lm = (LocationManager) appCtx.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return;

            sharedListener = new LocationListener() {
                @Override
                public void onLocationChanged(@NonNull Location location) {
                    recordLocation(appCtx, location);
                }

                @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
                @Override public void onProviderEnabled(@NonNull String provider) {}
                @Override public void onProviderDisabled(@NonNull String provider) {}
            };

            if (lm.isProviderEnabled(LocationManager.PASSIVE_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 90_000L, 30f, sharedListener, Looper.getMainLooper());
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 180_000L, 50f, sharedListener, Looper.getMainLooper());
            }
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 240_000L, 45f, sharedListener, Looper.getMainLooper());
            }
            listenersRegistered = true;
            captureBestKnownFix(appCtx);
        } catch (Exception e) {
            Log.w(TAG, "Failed starting location listeners: " + e.getMessage());
        }
    }

    @SuppressLint("MissingPermission")
    public static void captureBestKnownFix(Context context) {
        if (context == null || !hasLocationPermission(context)) return;
        Context appCtx = context.getApplicationContext();
        try {
            LocationManager lm = (LocationManager) appCtx.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return;

            Location best = null;
            for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER}) {
                try {
                    Location loc = lm.getLastKnownLocation(p);
                    if (loc == null) continue;
                    if (best == null) {
                        best = loc;
                        continue;
                    }
                    long timeDelta = loc.getTime() - best.getTime();
                    boolean locAccurate = !loc.hasAccuracy() || loc.getAccuracy() <= 65f;
                    boolean bestAccurate = !best.hasAccuracy() || best.getAccuracy() <= 65f;
                    // Prefer accurate fresh fix over stale or coarse cell-tower fix
                    if (timeDelta > 10 * 60_000L) {
                        best = loc;
                    } else if (timeDelta > -2 * 60_000L && locAccurate && (!bestAccurate || loc.getAccuracy() < best.getAccuracy())) {
                        best = loc;
                    } else if (timeDelta > 0 && locAccurate == bestAccurate) {
                        best = loc;
                    }
                } catch (Exception ignored) {}
            }
            if (best != null) {
                recordLocation(appCtx, best);
            }
        } catch (Exception ignored) {}
    }

    static void recordLocation(Context context, Location loc) {
        if (context == null || loc == null) return;
        // Skip wildly inaccurate coarse fixes (> 500m) to keep route & battery clean
        if (loc.hasAccuracy() && loc.getAccuracy() > 500f) {
            return;
        }
        long timeMs = loc.getTime() > 0 ? loc.getTime() : System.currentTimeMillis();
        int battery = readBatteryLevel(context);
        boolean inserted = LocationDbHelper.getInstance(context).insertIfSignificant(
                loc.getLatitude(),
                loc.getLongitude(),
                loc.hasAccuracy() ? loc.getAccuracy() : 0f,
                loc.hasAltitude() ? loc.getAltitude() : 0.0,
                loc.hasSpeed() ? loc.getSpeed() : 0f,
                loc.getProvider(),
                battery,
                timeMs
        );
        if (inserted) {
            LocationSyncWorker.enqueueConnectedFlush(context);
        }
    }

    private static int readBatteryLevel(Context context) {
        try {
            IntentFilter ifilter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent batteryStatus = context.registerReceiver(null, ifilter);
            if (batteryStatus != null) {
                int level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                if (level >= 0 && scale > 0) {
                    return Math.round((level * 100f) / scale);
                }
            }
        } catch (Exception ignored) {}
        return -1;
    }
}

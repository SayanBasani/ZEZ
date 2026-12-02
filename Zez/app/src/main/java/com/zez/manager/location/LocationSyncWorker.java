package com.zez.manager.location;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.zez.manager.util.ApiClient;
import com.zez.manager.util.BackendFailoverManager;
import com.zez.manager.util.PreferencesHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Background WorkManager worker that periodically samples location and flushes
 * offline-queued points to /api/location/sync whenever internet is connected.
 */
public class LocationSyncWorker extends Worker {
    private static final String TAG = "ZezLocationSync";
    private static final String PERIODIC_WORK_NAME = "zez_periodic_location_sync";
    private static final String FLUSH_WORK_NAME = "zez_location_connected_flush";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    public LocationSyncWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context ctx = getApplicationContext();
        LocationTracker.captureBestKnownFix(ctx);

        String token = PreferencesHelper.getDeviceToken(ctx);
        if (token == null || token.trim().isEmpty()) {
            if (!ApiClient.registerDeviceSync(ctx)) {
                return Result.retry();
            }
            token = PreferencesHelper.getDeviceToken(ctx);
        }
        if (token == null || token.trim().isEmpty()) {
            return Result.retry();
        }

        LocationDbHelper db = LocationDbHelper.getInstance(ctx);
        OkHttpClient client = BackendFailoverManager.getSharedHttpClient(ctx);
        int totalSynced = 0;

        // Check if admin requested an immediate live fix
        try {
            Request reqCheck = new Request.Builder()
                    .url(BackendFailoverManager.getActiveBackendUrl(ctx) + "/api/location/pending-request")
                    .addHeader("Authorization", "Bearer " + token)
                    .get()
                    .build();
            try (Response rCheck = client.newCall(reqCheck).execute()) {
                if (rCheck.isSuccessful() && rCheck.body() != null) {
                    JsonObject jCheck = com.google.gson.JsonParser.parseString(rCheck.body().string()).getAsJsonObject();
                    if (jCheck.has("locationRequested") && jCheck.get("locationRequested").getAsBoolean()) {
                        LocationTracker.requestImmediateCurrentLocation(ctx);
                    }
                }
            }
        } catch (Exception ignored) {}

        // Drain offline queue in resilient 100-point chunks until empty or network interrupts
        for (int chunk = 0; chunk < 25; chunk++) {
            List<LocationDbHelper.LocationPoint> pending = db.getUnsyncedPoints(100);
            if (pending.isEmpty()) {
                return Result.success();
            }

            JsonArray arr = new JsonArray();
            List<Long> sentIds = new ArrayList<>();
            for (LocationDbHelper.LocationPoint pt : pending) {
                JsonObject o = new JsonObject();
                o.addProperty("latitude", pt.latitude);
                o.addProperty("longitude", pt.longitude);
                o.addProperty("accuracy", pt.accuracy);
                o.addProperty("altitude", pt.altitude);
                o.addProperty("speed", pt.speed);
                o.addProperty("provider", pt.provider);
                o.addProperty("batteryLevel", pt.batteryLevel);
                o.addProperty("isMoving", pt.isMoving);
                o.addProperty("recordedAt", pt.recordedAtMs);
                arr.add(o);
                sentIds.add(pt.id);
            }

            JsonObject payload = new JsonObject();
            payload.add("locations", arr);

            String baseUrl = BackendFailoverManager.getActiveBackendUrl(ctx);
            Request req = new Request.Builder()
                    .url(baseUrl + "/api/location/sync")
                    .addHeader("Authorization", "Bearer " + token)
                    .post(RequestBody.create(payload.toString(), JSON))
                    .build();

            try (Response resp = client.newCall(req).execute()) {
                if (resp.isSuccessful()) {
                    db.markSynced(sentIds);
                    totalSynced += sentIds.size();
                    Log.d(TAG, "Synced chunk of " + sentIds.size() + " location points (total=" + totalSynced + ")");
                    if (pending.size() < 100) {
                        return Result.success();
                    }
                } else if (resp.code() == 401) {
                    PreferencesHelper.setDeviceToken(ctx, null);
                    return Result.retry();
                } else {
                    Log.w(TAG, "Location sync chunk failed HTTP " + resp.code() + ", retrying later");
                    return Result.retry();
                }
            } catch (Exception e) {
                Log.w(TAG, "Location sync deferred (offline/network): " + e.getMessage());
                return Result.retry();
            }
        }

        // More than 2,500 queued points: schedule immediate follow-up flush
        enqueueConnectedFlush(ctx);
        return Result.success();
    }

    public static void schedulePeriodic(Context context) {
        if (context == null) return;
        PeriodicWorkRequest req = new PeriodicWorkRequest.Builder(LocationSyncWorker.class, 15, TimeUnit.MINUTES)
                .build();
        WorkManager.getInstance(context.getApplicationContext()).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
        );
    }

    public static void enqueueConnectedFlush(Context context) {
        if (context == null) return;
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();
        OneTimeWorkRequest req = new OneTimeWorkRequest.Builder(LocationSyncWorker.class)
                .setConstraints(constraints)
                .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build();
        WorkManager.getInstance(context.getApplicationContext()).enqueueUniqueWork(
                FLUSH_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                req
        );
    }
}

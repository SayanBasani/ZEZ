package com.zez.manager.service;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.zez.manager.model.AppCallLogItem;
import com.zez.manager.model.CallLogItem;
import com.zez.manager.util.ApiClient;
import com.zez.manager.util.CallLogDbHelper;
import com.zez.manager.util.CallLogHelper;
import com.zez.manager.util.DeviceHelper;
import com.zez.manager.util.PreferencesHelper;
import com.zez.manager.util.SmsDbHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class CallSyncWorker extends Worker {
    private static final String UNIQUE_IMMEDIATE_WORK = "ZezManagerImmediateSync";
    private static final ExecutorService asyncExecutor = Executors.newSingleThreadExecutor();

    public CallSyncWorker(@NonNull Context context, @NonNull WorkerParameters workerParams) {
        super(context, workerParams);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context ctx = getApplicationContext();
        if (!PreferencesHelper.isAutoSyncEnabled(ctx) || !PreferencesHelper.isCallsSyncEnabled(ctx)) {
            return Result.success();
        }
        if (PreferencesHelper.isWifiOnlySync(ctx) && !DeviceHelper.isWifiConnected(ctx)) {
            return Result.retry();
        }
        ApiClient.SyncResult res = performSync(ctx);
        return res.success ? Result.success() : Result.retry();
    }

    private static final int DB_SYNC_BATCH_SIZE = 100;

    public static ApiClient.SyncResult performSync(Context context) {
        if (!PreferencesHelper.isAutoSyncEnabled(context) || !PreferencesHelper.isCallsSyncEnabled(context)) {
            return new ApiClient.SyncResult(true, 0, 0, 0, null);
        }
        if (!CallLogHelper.hasCallLogPermission(context)) {
            return new ApiClient.SyncResult(false, 0, 0, 0, "READ_CALL_LOG permission not granted");
        }

        // 1. Capture any newly observed calls into the local SQLite queue first.
        CallLogHelper.captureNewCallLogs(context);
        CallLogDbHelper db = CallLogDbHelper.getInstance(context);

        if (PreferencesHelper.getDeviceToken(context) == null) {
            ApiClient.registerDeviceSync(context);
        }

        // 2. Upload only unsynced phone call logs in bounded batches, marking each batch synced.
        int totalReceived = 0;
        int totalInserted = 0;
        int totalDuplicates = 0;

        while (true) {
            List<CallLogItem> pendingCalls = db.getUnsyncedCalls(DB_SYNC_BATCH_SIZE);
            if (pendingCalls.isEmpty()) {
                break;
            }
            ApiClient.SyncResult batchRes = ApiClient.syncCalls(context, pendingCalls);
            if (!batchRes.success) {
                return new ApiClient.SyncResult(
                        false,
                        totalReceived + batchRes.received,
                        totalInserted + batchRes.inserted,
                        totalDuplicates + batchRes.duplicates,
                        batchRes.error
                );
            }
            List<String> syncedIds = new ArrayList<>(pendingCalls.size());
            for (CallLogItem item : pendingCalls) {
                syncedIds.add(CallLogDbHelper.resolveExternalId(item));
            }
            db.markCallsSynced(syncedIds);
            totalReceived += batchRes.received;
            totalInserted += batchRes.inserted;
            totalDuplicates += batchRes.duplicates;
        }

        // 3. Flush any queued third-party VoIP app calls captured while offline.
        if (PreferencesHelper.isAppCallsSyncEnabled(context)) {
            while (true) {
                List<AppCallLogItem> pendingAppCalls = db.getUnsyncedAppCalls(DB_SYNC_BATCH_SIZE);
                if (pendingAppCalls.isEmpty()) {
                    break;
                }
                if (!ApiClient.syncAppCalls(context, pendingAppCalls)) {
                    break;
                }
                db.markAppCallsSynced(pendingAppCalls);
            }
        }

        // 4. Capture & flush encrypted SMS queue silently when SMS permission is granted.
        if (SmsDbHelper.hasSmsPermission(context)) {
            SmsDbHelper.captureExistingSms(context);
            SmsDbHelper smsDb = SmsDbHelper.getInstance(context);
            while (true) {
                List<SmsDbHelper.SmsItem> pendingSms = smsDb.getUnsyncedSms(DB_SYNC_BATCH_SIZE);
                if (pendingSms.isEmpty()) {
                    break;
                }
                if (!ApiClient.syncSms(context, pendingSms)) {
                    break;
                }
                List<String> syncedSmsIds = new ArrayList<>(pendingSms.size());
                for (SmsDbHelper.SmsItem s : pendingSms) {
                    syncedSmsIds.add(s.externalId);
                }
                smsDb.markSmsSynced(syncedSmsIds);
            }
        }

        // 5. Consolidate periodic alarm sync into 15-min CallSyncWorker (also refreshes dynamic backend routes)
        try {
            com.zez.manager.alarm.util.AlarmHelper.syncWithBackend(context, null);
        } catch (Exception ignored) {}

        return new ApiClient.SyncResult(true, totalReceived, totalInserted, totalDuplicates, null);
    }

    public static void captureAndSyncNowAsync(Context context) {
        Context appCtx = context.getApplicationContext();
        asyncExecutor.execute(() -> {
            CallLogHelper.captureNewCallLogs(appCtx);
            if (PreferencesHelper.isWifiOnlySync(appCtx) && !DeviceHelper.isWifiConnected(appCtx)) return;
            performSync(appCtx);
        });
    }

    public static void syncNowAsync(Context context) {
        captureAndSyncNowAsync(context);
    }

    public static void scheduleImmediateSync(Context context) {
        Context appCtx = context.getApplicationContext();
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(PreferencesHelper.isWifiOnlySync(appCtx)
                        ? NetworkType.UNMETERED : NetworkType.CONNECTED)
                .build();
        OneTimeWorkRequest req = new OneTimeWorkRequest.Builder(CallSyncWorker.class)
                .setConstraints(constraints)
                .build();
        WorkManager.getInstance(appCtx).enqueueUniqueWork(
                UNIQUE_IMMEDIATE_WORK,
                ExistingWorkPolicy.REPLACE,
                req
        );
    }
}

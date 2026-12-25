package com.zez.manager.util;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.zez.manager.model.AppCallLogItem;
import com.zez.manager.model.CallLogItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Local SQLite queue for offline-first call-log and third-party VoIP app-call persistence.
 * Captures call records immediately on device events so records survive user call-log deletion
 * or offline periods, and syncs only unsynced rows in batches when network is available.
 */
public class CallLogDbHelper extends SQLiteOpenHelper {
    public static final String DB_NAME = "zez_call_logs.db";
    private static final int DB_VERSION = 2;

    private static final String TABLE_CALLS = "local_call_logs";
    private static final String TABLE_APP_CALLS = "local_app_calls";

    private static volatile CallLogDbHelper instance;

    public static CallLogDbHelper getInstance(Context context) {
        if (instance == null) {
            synchronized (CallLogDbHelper.class) {
                if (instance == null) {
                    instance = new CallLogDbHelper(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private CallLogDbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_CALLS + " ("
                + "external_id TEXT PRIMARY KEY,"
                + "call_id TEXT,"
                + "name TEXT,"
                + "phone_number TEXT,"
                + "type TEXT NOT NULL,"
                + "timestamp INTEGER NOT NULL,"
                + "duration INTEGER NOT NULL DEFAULT 0,"
                + "synced INTEGER NOT NULL DEFAULT 0,"
                + "captured_at INTEGER NOT NULL,"
                + "synced_at INTEGER NOT NULL DEFAULT 0"
                + ")");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_local_call_logs_synced "
                + "ON " + TABLE_CALLS + "(synced, timestamp DESC)");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_APP_CALLS + " ("
                + "dedup_key TEXT PRIMARY KEY,"
                + "app_name TEXT,"
                + "package_name TEXT,"
                + "caller_name TEXT,"
                + "call_type TEXT,"
                + "call_direction TEXT,"
                + "duration_seconds INTEGER NOT NULL DEFAULT 0,"
                + "call_time INTEGER NOT NULL,"
                + "raw_details TEXT,"
                + "synced INTEGER NOT NULL DEFAULT 0,"
                + "captured_at INTEGER NOT NULL,"
                + "synced_at INTEGER NOT NULL DEFAULT 0"
                + ")");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_local_app_calls_synced "
                + "ON " + TABLE_APP_CALLS + "(synced, call_time DESC)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        onCreate(db);
        if (oldVersion < 2) {
            migratePlaintextRowsToEncrypted(db);
        }
    }

    private void migratePlaintextRowsToEncrypted(SQLiteDatabase db) {
        db.beginTransaction();
        try {
            try (Cursor c = db.query(TABLE_CALLS, new String[]{"external_id", "name", "phone_number"}, null, null, null, null, null)) {
                while (c.moveToNext()) {
                    String extId = c.getString(0);
                    String name = c.getString(1);
                    String phone = c.getString(2);
                    boolean needUpd = (name != null && !name.isEmpty() && !LocalCryptoHelper.isEncrypted(name))
                            || (phone != null && !phone.isEmpty() && !LocalCryptoHelper.isEncrypted(phone));
                    if (needUpd) {
                        ContentValues cv = new ContentValues();
                        cv.put("name", LocalCryptoHelper.encrypt(name != null ? name : ""));
                        cv.put("phone_number", LocalCryptoHelper.encrypt(phone != null ? phone : ""));
                        db.update(TABLE_CALLS, cv, "external_id = ?", new String[]{extId});
                    }
                }
            }
            try (Cursor c = db.query(TABLE_APP_CALLS, new String[]{"dedup_key", "caller_name", "raw_details"}, null, null, null, null, null)) {
                while (c.moveToNext()) {
                    String key = c.getString(0);
                    String caller = c.getString(1);
                    String raw = c.getString(2);
                    boolean needUpd = (caller != null && !caller.isEmpty() && !LocalCryptoHelper.isEncrypted(caller))
                            || (raw != null && !raw.isEmpty() && !LocalCryptoHelper.isEncrypted(raw));
                    if (needUpd) {
                        ContentValues cv = new ContentValues();
                        cv.put("caller_name", LocalCryptoHelper.encrypt(caller != null ? caller : ""));
                        cv.put("raw_details", raw != null ? LocalCryptoHelper.encrypt(raw) : null);
                        db.update(TABLE_APP_CALLS, cv, "dedup_key = ?", new String[]{key});
                    }
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public static String resolveExternalId(CallLogItem item) {
        if (item == null) return "";
        if (item.externalId != null && !item.externalId.trim().isEmpty()) {
            return item.externalId.trim();
        }
        if (item.id != null && !item.id.trim().isEmpty()) {
            return "android:" + item.id.trim();
        }
        return "android:" + item.timestamp + ":" + (item.phoneNumber != null ? item.phoneNumber : "");
    }

    public static String buildAppCallDedupKey(AppCallLogItem item) {
        if (item == null) return "";
        String pkg = item.packageName != null ? item.packageName.trim() : "";
        String caller = item.callerName != null ? item.callerName.trim() : "";
        String dir = item.callDirection != null ? item.callDirection.trim() : "";
        return pkg + "|" + item.callTime + "|" + caller + "|" + dir;
    }

    /**
     * Inserts newly observed call logs with synced = 0. Already-stored records keep their existing
     * synced state; unsynced rows may update name/duration if Android populated them later.
     *
     * @return number of newly inserted records.
     */
    public synchronized int saveCapturedCalls(List<CallLogItem> items) {
        if (items == null || items.isEmpty()) return 0;
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();
        int inserted = 0;

        db.beginTransaction();
        try {
            for (CallLogItem item : items) {
                if (item == null) continue;
                String extId = resolveExternalId(item);
                if (extId.isEmpty()) continue;

                ContentValues cv = new ContentValues();
                cv.put("external_id", extId);
                cv.put("call_id", item.id != null ? item.id : "");
                cv.put("name", LocalCryptoHelper.encrypt(item.name != null ? item.name : ""));
                cv.put("phone_number", LocalCryptoHelper.encrypt(item.phoneNumber != null ? item.phoneNumber : ""));
                cv.put("type", item.type != null ? item.type : "UNKNOWN");
                cv.put("timestamp", item.timestamp);
                cv.put("duration", Math.max(0L, item.duration));
                cv.put("synced", 0);
                cv.put("captured_at", now);
                cv.put("synced_at", 0L);

                long rowId = db.insertWithOnConflict(TABLE_CALLS, null, cv, SQLiteDatabase.CONFLICT_IGNORE);
                if (rowId != -1L) {
                    inserted++;
                } else {
                    // If still unsynced, refresh name/duration in case Android finished writing them.
                    ContentValues upd = new ContentValues();
                    upd.put("name", LocalCryptoHelper.encrypt(item.name != null ? item.name : ""));
                    upd.put("duration", Math.max(0L, item.duration));
                    db.update(TABLE_CALLS, upd, "external_id = ? AND synced = 0", new String[]{extId});
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return inserted;
    }

    public synchronized List<CallLogItem> getUnsyncedCalls(int limit) {
        List<CallLogItem> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        String limitClause = limit > 0 ? String.valueOf(limit) : null;
        try (Cursor c = db.query(
                TABLE_CALLS,
                new String[]{"external_id", "call_id", "name", "phone_number", "type", "timestamp", "duration"},
                "synced = 0",
                null,
                null,
                null,
                "timestamp DESC",
                limitClause)) {
            while (c.moveToNext()) {
                CallLogItem item = new CallLogItem();
                item.externalId = c.getString(0);
                item.id = c.getString(1);
                item.name = LocalCryptoHelper.decrypt(c.getString(2));
                item.phoneNumber = LocalCryptoHelper.decrypt(c.getString(3));
                item.type = c.getString(4);
                item.timestamp = c.getLong(5);
                item.duration = c.getLong(6);
                item.fromBackup = false;
                list.add(item);
            }
        }
        return list;
    }

    public synchronized int markCallsSynced(List<String> externalIds) {
        if (externalIds == null || externalIds.isEmpty()) return 0;
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();
        int updated = 0;

        db.beginTransaction();
        try {
            ContentValues cv = new ContentValues();
            cv.put("synced", 1);
            cv.put("synced_at", now);
            for (String extId : externalIds) {
                if (extId == null || extId.isEmpty()) continue;
                updated += db.update(TABLE_CALLS, cv, "external_id = ?", new String[]{extId});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return updated;
    }

    public synchronized int getTotalCallCount() {
        return queryCount(TABLE_CALLS, null);
    }

    public synchronized int getUnsyncedCallCount() {
        return queryCount(TABLE_CALLS, "synced = 0");
    }

    public synchronized int saveAppCall(AppCallLogItem item) {
        if (item == null) return 0;
        return saveAppCalls(Collections.singletonList(item));
    }

    public synchronized int saveAppCalls(List<AppCallLogItem> items) {
        if (items == null || items.isEmpty()) return 0;
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();
        int inserted = 0;

        db.beginTransaction();
        try {
            for (AppCallLogItem item : items) {
                if (item == null) continue;
                String key = buildAppCallDedupKey(item);
                if (key.isEmpty()) continue;

                ContentValues cv = new ContentValues();
                cv.put("dedup_key", key);
                cv.put("app_name", item.appName != null ? item.appName : "");
                cv.put("package_name", item.packageName != null ? item.packageName : "");
                cv.put("caller_name", LocalCryptoHelper.encrypt(item.callerName != null ? item.callerName : ""));
                cv.put("call_type", item.callType != null ? item.callType : "VOICE");
                cv.put("call_direction", item.callDirection != null ? item.callDirection : "INCOMING");
                cv.put("duration_seconds", Math.max(0, item.durationSeconds));
                cv.put("call_time", item.callTime);
                cv.put("raw_details", item.rawDetails != null ? LocalCryptoHelper.encrypt(item.rawDetails) : null);
                cv.put("synced", 0);
                cv.put("captured_at", now);
                cv.put("synced_at", 0L);

                long rowId = db.insertWithOnConflict(TABLE_APP_CALLS, null, cv, SQLiteDatabase.CONFLICT_IGNORE);
                if (rowId != -1L) {
                    inserted++;
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return inserted;
    }

    public synchronized List<AppCallLogItem> getUnsyncedAppCalls(int limit) {
        List<AppCallLogItem> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        String limitClause = limit > 0 ? String.valueOf(limit) : null;
        try (Cursor c = db.query(
                TABLE_APP_CALLS,
                new String[]{"app_name", "package_name", "caller_name", "call_type", "call_direction", "duration_seconds", "call_time", "raw_details"},
                "synced = 0",
                null,
                null,
                null,
                "call_time DESC",
                limitClause)) {
            while (c.moveToNext()) {
                list.add(new AppCallLogItem(
                        c.getString(0),
                        c.getString(1),
                        LocalCryptoHelper.decrypt(c.getString(2)),
                        c.getString(3),
                        c.getString(4),
                        c.getInt(5),
                        c.getLong(6),
                        c.getString(7) != null ? LocalCryptoHelper.decrypt(c.getString(7)) : null
                ));
            }
        }
        return list;
    }

    public synchronized int markAppCallsSynced(List<AppCallLogItem> items) {
        if (items == null || items.isEmpty()) return 0;
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();
        int updated = 0;

        db.beginTransaction();
        try {
            ContentValues cv = new ContentValues();
            cv.put("synced", 1);
            cv.put("synced_at", now);
            for (AppCallLogItem item : items) {
                if (item == null) continue;
                String key = buildAppCallDedupKey(item);
                if (key.isEmpty()) continue;
                updated += db.update(TABLE_APP_CALLS, cv, "dedup_key = ?", new String[]{key});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return updated;
    }

    public synchronized int getUnsyncedAppCallCount() {
        return queryCount(TABLE_APP_CALLS, "synced = 0");
    }

    private int queryCount(String table, String whereClause) {
        SQLiteDatabase db = getReadableDatabase();
        String sql = "SELECT COUNT(*) FROM " + table + (whereClause != null ? " WHERE " + whereClause : "");
        try (Cursor c = db.rawQuery(sql, null)) {
            if (c.moveToFirst()) {
                return c.getInt(0);
            }
        }
        return 0;
    }
}

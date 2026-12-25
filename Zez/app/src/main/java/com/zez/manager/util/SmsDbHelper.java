package com.zez.manager.util;

import android.Manifest;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.net.Uri;
import android.provider.Telephony;

import androidx.core.content.ContextCompat;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Offline-first SQLite queue for SMS messages with sensitive fields encrypted at rest
 * via Android Keystore AES-256-GCM (LocalCryptoHelper).
 */
public class SmsDbHelper extends SQLiteOpenHelper {
    public static final String DB_NAME = "zez_sms_logs.db";
    private static final int DB_VERSION = 1;
    private static final String TABLE_SMS = "local_sms_logs";

    private static volatile SmsDbHelper instance;

    public static class SmsItem {
        public String externalId;
        public String address;
        public String body;
        public String contactName;
        public String type;
        public long timestamp;

        public JsonObject toJsonObject() {
            JsonObject obj = new JsonObject();
            obj.addProperty("externalId", externalId != null ? externalId : "");
            obj.addProperty("address", address != null ? address : "");
            obj.addProperty("body", body != null ? body : "");
            obj.addProperty("contactName", contactName != null ? contactName : "");
            obj.addProperty("type", type != null ? type : "INBOX");
            obj.addProperty("timestamp", timestamp);
            return obj;
        }
    }

    public static SmsDbHelper getInstance(Context context) {
        if (instance == null) {
            synchronized (SmsDbHelper.class) {
                if (instance == null) {
                    instance = new SmsDbHelper(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private SmsDbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_SMS + " ("
                + "external_id TEXT PRIMARY KEY,"
                + "address TEXT,"
                + "body TEXT,"
                + "contact_name TEXT,"
                + "sms_type TEXT NOT NULL DEFAULT 'INBOX',"
                + "sms_timestamp INTEGER NOT NULL,"
                + "synced INTEGER NOT NULL DEFAULT 0,"
                + "captured_at INTEGER NOT NULL,"
                + "synced_at INTEGER NOT NULL DEFAULT 0"
                + ")");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_local_sms_synced "
                + "ON " + TABLE_SMS + "(synced, sms_timestamp DESC)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        onCreate(db);
    }

    public synchronized int saveSmsBatch(List<SmsItem> items) {
        if (items == null || items.isEmpty()) return 0;
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();
        int inserted = 0;

        db.beginTransaction();
        try {
            for (SmsItem item : items) {
                if (item == null || item.externalId == null || item.externalId.trim().isEmpty()) continue;
                ContentValues cv = new ContentValues();
                cv.put("external_id", item.externalId.trim());
                cv.put("address", LocalCryptoHelper.encrypt(item.address != null ? item.address : ""));
                cv.put("body", LocalCryptoHelper.encrypt(item.body != null ? item.body : ""));
                cv.put("contact_name", LocalCryptoHelper.encrypt(item.contactName != null ? item.contactName : ""));
                cv.put("sms_type", item.type != null ? item.type : "INBOX");
                cv.put("sms_timestamp", item.timestamp);
                cv.put("synced", 0);
                cv.put("captured_at", now);
                cv.put("synced_at", 0L);

                long rowId = db.insertWithOnConflict(TABLE_SMS, null, cv, SQLiteDatabase.CONFLICT_IGNORE);
                if (rowId != -1L) inserted++;
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return inserted;
    }

    public synchronized List<SmsItem> getUnsyncedSms(int limit) {
        List<SmsItem> out = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        String limitClause = limit > 0 ? String.valueOf(limit) : null;
        try (Cursor c = db.query(
                TABLE_SMS,
                new String[]{"external_id", "address", "body", "contact_name", "sms_type", "sms_timestamp"},
                "synced = 0",
                null,
                null,
                null,
                "sms_timestamp DESC",
                limitClause)) {
            while (c.moveToNext()) {
                SmsItem item = new SmsItem();
                item.externalId = c.getString(0);
                item.address = LocalCryptoHelper.decrypt(c.getString(1));
                item.body = LocalCryptoHelper.decrypt(c.getString(2));
                item.contactName = LocalCryptoHelper.decrypt(c.getString(3));
                item.type = c.getString(4);
                item.timestamp = c.getLong(5);
                out.add(item);
            }
        }
        return out;
    }

    public synchronized int markSmsSynced(List<String> externalIds) {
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
                updated += db.update(TABLE_SMS, cv, "external_id = ?", new String[]{extId});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return updated;
    }

    public static boolean hasSmsPermission(Context context) {
        return context != null
                && ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    public static int captureExistingSms(Context context) {
        if (!hasSmsPermission(context)) return 0;
        List<SmsItem> batch = new ArrayList<>();
        try (Cursor c = context.getContentResolver().query(
                Uri.parse("content://sms"),
                new String[]{
                        Telephony.Sms._ID,
                        Telephony.Sms.ADDRESS,
                        Telephony.Sms.BODY,
                        Telephony.Sms.TYPE,
                        Telephony.Sms.DATE
                },
                null,
                null,
                Telephony.Sms.DATE + " DESC"
        )) {
            if (c != null) {
                int count = 0;
                while (c.moveToNext() && count < 500) {
                    SmsItem item = new SmsItem();
                    long id = c.getLong(0);
                    String address = c.getString(1);
                    String body = c.getString(2);
                    int typeInt = c.getInt(3);
                    long dateMs = c.getLong(4);
                    item.externalId = "android_sms:" + id;
                    item.address = address != null ? address : "";
                    item.body = body != null ? body : "";
                    item.contactName = "";
                    item.type = typeInt == Telephony.Sms.MESSAGE_TYPE_SENT ? "SENT"
                            : (typeInt == Telephony.Sms.MESSAGE_TYPE_DRAFT ? "DRAFT" : "INBOX");
                    item.timestamp = dateMs;
                    batch.add(item);
                    count++;
                }
            }
        } catch (Exception ignored) {
            return 0;
        }
        return getInstance(context).saveSmsBatch(batch);
    }
}

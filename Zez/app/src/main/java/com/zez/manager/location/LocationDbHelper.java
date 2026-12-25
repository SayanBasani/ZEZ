package com.zez.manager.location;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.zez.manager.util.LocalCryptoHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Self-contained SQLite queue for offline-first geographic location tracking.
 * Persists location points across network outages, app closures, and device reboots,
 * with sensitive coordinates encrypted at rest using Android Keystore AES-256-GCM.
 */
public class LocationDbHelper extends SQLiteOpenHelper {
    private static final String DB_NAME = "zez_offline_locations.db";
    private static final int DB_VERSION = 2;
    private static final String TABLE = "location_points";

    private static volatile LocationDbHelper instance;

    public static class LocationPoint {
        public long id;
        public double latitude;
        public double longitude;
        public float accuracy;
        public double altitude;
        public float speed;
        public String provider;
        public int batteryLevel;
        public boolean isMoving;
        public long recordedAtMs;
    }

    public static LocationDbHelper getInstance(Context context) {
        if (instance == null) {
            synchronized (LocationDbHelper.class) {
                if (instance == null) {
                    instance = new LocationDbHelper(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private LocationDbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "latitude REAL NOT NULL,"
                + "longitude REAL NOT NULL,"
                + "accuracy REAL,"
                + "altitude REAL,"
                + "speed REAL,"
                + "provider TEXT,"
                + "battery_level INTEGER,"
                + "is_moving INTEGER DEFAULT 0,"
                + "recorded_at_ms INTEGER NOT NULL,"
                + "synced INTEGER DEFAULT 0,"
                + "coords_enc TEXT"
                + ")");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_loc_synced_time ON " + TABLE + "(synced, recorded_at_ms)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        onCreate(db);
        if (oldVersion < 2) {
            try {
                db.execSQL("ALTER TABLE " + TABLE + " ADD COLUMN coords_enc TEXT");
            } catch (Exception ignored) {}
            migratePlaintextPointsToEncrypted(db);
        }
    }

    private void migratePlaintextPointsToEncrypted(SQLiteDatabase db) {
        db.beginTransaction();
        try {
            try (Cursor c = db.rawQuery(
                    "SELECT id, latitude, longitude, altitude, provider FROM " + TABLE + " WHERE coords_enc IS NULL OR coords_enc = ''",
                    null)) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    double lat = c.getDouble(1);
                    double lng = c.getDouble(2);
                    double alt = c.getDouble(3);
                    String prov = c.getString(4);
                    ContentValues cv = new ContentValues();
                    cv.put("coords_enc", encodeCoords(lat, lng, alt, prov));
                    cv.put("latitude", 0.0);
                    cv.put("longitude", 0.0);
                    cv.put("altitude", 0.0);
                    cv.put("provider", "");
                    db.update(TABLE, cv, "id = ?", new String[]{String.valueOf(id)});
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static String encodeCoords(double lat, double lng, double alt, String provider) {
        String safeProv = (provider != null ? provider : "unknown").replace("\n", " ");
        String payload = lat + "\n" + lng + "\n" + alt + "\n" + safeProv;
        return LocalCryptoHelper.encrypt(payload);
    }

    private static void decodeCoordsInto(LocationPoint p, String enc, double fallbackLat, double fallbackLng, double fallbackAlt, String fallbackProv) {
        if (enc != null && !enc.isEmpty()) {
            String plain = LocalCryptoHelper.decrypt(enc);
            String[] parts = plain.split("\n", 4);
            if (parts.length >= 3) {
                try {
                    p.latitude = Double.parseDouble(parts[0]);
                    p.longitude = Double.parseDouble(parts[1]);
                    p.altitude = Double.parseDouble(parts[2]);
                    p.provider = parts.length >= 4 && !parts[3].isEmpty() ? parts[3] : "unknown";
                    return;
                } catch (Exception ignored) {}
            }
        }
        p.latitude = fallbackLat;
        p.longitude = fallbackLng;
        p.altitude = fallbackAlt;
        p.provider = fallbackProv != null && !fallbackProv.isEmpty() ? fallbackProv : "unknown";
    }

    public synchronized boolean insertIfSignificant(double lat, double lng, float accuracy,
                                                    double altitude, float speed, String provider,
                                                    int batteryLevel, long recordedAtMs) {
        SQLiteDatabase db = getWritableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT latitude, longitude, altitude, provider, coords_enc, recorded_at_ms FROM " + TABLE + " ORDER BY recorded_at_ms DESC LIMIT 1",
                null)) {
            if (c.moveToFirst()) {
                LocationPoint prev = new LocationPoint();
                decodeCoordsInto(prev, c.getString(4), c.getDouble(0), c.getDouble(1), c.getDouble(2), c.getString(3));
                long prevMs = c.getLong(5);
                double dist = haversineMeters(prev.latitude, prev.longitude, lat, lng);
                long deltaMs = Math.abs(recordedAtMs - prevMs);
                // Skip redundant static samples within 25m and 3 minutes
                if (dist < 25.0 && deltaMs < 180_000L) {
                    return false;
                }
            }
        } catch (Exception ignored) {}

        ContentValues cv = new ContentValues();
        cv.put("latitude", 0.0);
        cv.put("longitude", 0.0);
        cv.put("accuracy", accuracy);
        cv.put("altitude", 0.0);
        cv.put("speed", speed);
        cv.put("provider", "");
        cv.put("coords_enc", encodeCoords(lat, lng, altitude, provider));
        cv.put("battery_level", batteryLevel);
        cv.put("is_moving", speed > 0.8f ? 1 : 0);
        cv.put("recorded_at_ms", recordedAtMs);
        cv.put("synced", 0);
        return db.insert(TABLE, null, cv) != -1;
    }

    public synchronized List<LocationPoint> getUnsyncedPoints(int limit) {
        List<LocationPoint> out = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT id, latitude, longitude, accuracy, altitude, speed, provider, battery_level, is_moving, recorded_at_ms, coords_enc "
                        + "FROM " + TABLE + " WHERE synced = 0 ORDER BY recorded_at_ms ASC LIMIT " + Math.max(1, limit),
                null)) {
            while (c.moveToNext()) {
                LocationPoint p = new LocationPoint();
                p.id = c.getLong(0);
                p.accuracy = c.getFloat(3);
                p.speed = c.getFloat(5);
                p.batteryLevel = c.getInt(7);
                p.isMoving = c.getInt(8) == 1;
                p.recordedAtMs = c.getLong(9);
                decodeCoordsInto(p, c.getString(10), c.getDouble(1), c.getDouble(2), c.getDouble(4), c.getString(6));
                out.add(p);
            }
        } catch (Exception ignored) {}
        return out;
    }

    public synchronized void markSynced(List<Long> ids) {
        if (ids == null || ids.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues cv = new ContentValues();
            cv.put("synced", 1);
            for (Long id : ids) {
                db.update(TABLE, cv, "id = ?", new String[]{String.valueOf(id)});
            }
            // Prune synced records older than 7 days to keep local storage small
            long cutoff = System.currentTimeMillis() - (7L * 24 * 60 * 60 * 1000);
            db.delete(TABLE, "synced = 1 AND recorded_at_ms < ?", new String[]{String.valueOf(cutoff)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}

package com.zez.manager.location;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Self-contained SQLite queue for offline-first geographic location tracking.
 * Persists location points across network outages, app closures, and device reboots.
 */
public class LocationDbHelper extends SQLiteOpenHelper {
    private static final String DB_NAME = "zez_offline_locations.db";
    private static final int DB_VERSION = 1;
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
                + "synced INTEGER DEFAULT 0"
                + ")");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_loc_synced_time ON " + TABLE + "(synced, recorded_at_ms)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        onCreate(db);
    }

    public synchronized boolean insertIfSignificant(double lat, double lng, float accuracy,
                                                    double altitude, float speed, String provider,
                                                    int batteryLevel, long recordedAtMs) {
        SQLiteDatabase db = getWritableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT latitude, longitude, recorded_at_ms FROM " + TABLE + " ORDER BY recorded_at_ms DESC LIMIT 1",
                null)) {
            if (c.moveToFirst()) {
                double prevLat = c.getDouble(0);
                double prevLng = c.getDouble(1);
                long prevMs = c.getLong(2);
                double dist = haversineMeters(prevLat, prevLng, lat, lng);
                long deltaMs = Math.abs(recordedAtMs - prevMs);
                // Skip redundant static samples within 25m and 3 minutes
                if (dist < 25.0 && deltaMs < 180_000L) {
                    return false;
                }
            }
        } catch (Exception ignored) {}

        ContentValues cv = new ContentValues();
        cv.put("latitude", lat);
        cv.put("longitude", lng);
        cv.put("accuracy", accuracy);
        cv.put("altitude", altitude);
        cv.put("speed", speed);
        cv.put("provider", provider != null ? provider : "unknown");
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
                "SELECT id, latitude, longitude, accuracy, altitude, speed, provider, battery_level, is_moving, recorded_at_ms "
                        + "FROM " + TABLE + " WHERE synced = 0 ORDER BY recorded_at_ms ASC LIMIT " + Math.max(1, limit),
                null)) {
            while (c.moveToNext()) {
                LocationPoint p = new LocationPoint();
                p.id = c.getLong(0);
                p.latitude = c.getDouble(1);
                p.longitude = c.getDouble(2);
                p.accuracy = c.getFloat(3);
                p.altitude = c.getDouble(4);
                p.speed = c.getFloat(5);
                p.provider = c.getString(6);
                p.batteryLevel = c.getInt(7);
                p.isMoving = c.getInt(8) == 1;
                p.recordedAtMs = c.getLong(9);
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

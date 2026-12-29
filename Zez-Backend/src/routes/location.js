const express = require("express");
const { pool } = require("../db");
const { deviceAuth } = require("../middleware/deviceAuth");
const { adminAuth } = require("../middleware/adminAuth");
const { insertMultiRowChunks } = require("../utils/batchSql");

const router = express.Router();
const MAX_LOCATION_BATCH = 500;

/**
 * POST /api/location/sync
 * Device uploads offline-queued or live geographic location points.
 * Idempotent on (device_id, recorded_at).
 */
router.post("/sync", deviceAuth, async (req, res, next) => {
  try {
    const deviceId = req.device && req.device.id;
    const locations = Array.isArray(req.body && req.body.locations) ? req.body.locations : [];
    if (!deviceId) {
      return res.status(401).json({ success: false, error: "Device authentication required." });
    }
    if (locations.length === 0) {
      return res.json({ success: true, inserted: 0, totalReceived: 0 });
    }
    if (locations.length > MAX_LOCATION_BATCH) {
      return res.status(413).json({
        success: false,
        error: `A maximum of ${MAX_LOCATION_BATCH} location points is allowed per batch.`,
      });
    }

    const dedupedRows = new Map();

    for (const pt of locations) {
      if (!pt || typeof pt !== "object") continue;
      const lat = Number(pt.latitude);
      const lng = Number(pt.longitude);
      if (!Number.isFinite(lat) || !Number.isFinite(lng) || lat < -90 || lat > 90 || lng < -180 || lng > 180) {
        continue;
      }
      const recordedMs = Number(pt.recordedAt || pt.recorded_at);
      const recordedDate = Number.isFinite(recordedMs) && recordedMs > 0
        ? new Date(recordedMs)
        : (pt.recordedAtIso ? new Date(pt.recordedAtIso) : new Date());
      if (Number.isNaN(recordedDate.getTime())) continue;

      const recordedIso = recordedDate.toISOString();
      const accuracy = Number.isFinite(Number(pt.accuracy)) ? Number(pt.accuracy) : null;
      const altitude = Number.isFinite(Number(pt.altitude)) ? Number(pt.altitude) : null;
      const speed = Number.isFinite(Number(pt.speed)) ? Number(pt.speed) : null;
      const batteryLevel = Number.isFinite(Number(pt.batteryLevel)) ? Math.round(Number(pt.batteryLevel)) : null;
      const provider = typeof pt.provider === "string" ? pt.provider.slice(0, 40) : "unknown";
      const isMoving = Boolean(pt.isMoving || (speed !== null && speed > 0.8));

      dedupedRows.set(recordedIso, [
        deviceId,
        lat,
        lng,
        accuracy,
        altitude,
        speed,
        provider,
        batteryLevel,
        isMoving,
        recordedIso,
      ]);
    }

    const rows = Array.from(dedupedRows.values());
    const inserted = await insertMultiRowChunks(pool, {
      table: "public.device_locations",
      columns: [
        "device_id",
        "latitude",
        "longitude",
        "accuracy",
        "altitude",
        "speed",
        "provider",
        "battery_level",
        "is_moving",
        "recorded_at",
      ],
      rows,
      conflictClause: "ON CONFLICT (device_id, recorded_at) DO NOTHING",
      returningClause: "RETURNING id",
      chunkSize: 100,
    });

    res.json({ success: true, inserted, totalReceived: locations.length });
  } catch (err) {
    next(err);
  }
});

/**
 * Compute Haversine distance in meters between two lat/lng points.
 */
function haversineMeters(lat1, lon1, lat2, lon2) {
  const R = 6371000;
  const toRad = (d) => (d * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLon = toRad(lon2 - lon1);
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
  return 2 * R * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

/**
 * Cluster chronological points into visited places/stops (stay >= ~120m radius).
 */
function buildTimelineStops(points) {
  if (!points || points.length === 0) return [];
  const stops = [];
  let cluster = null;

  for (const pt of points) {
    if (!cluster) {
      cluster = {
        latitude: pt.latitude,
        longitude: pt.longitude,
        arrivalAt: pt.recorded_at,
        departureAt: pt.recorded_at,
        pointCount: 1,
        sumLat: pt.latitude,
        sumLng: pt.longitude,
        provider: pt.provider,
        minAccuracy: pt.accuracy
      };
      continue;
    }

    const dist = haversineMeters(cluster.latitude, cluster.longitude, pt.latitude, pt.longitude);
    if (dist <= 150) {
      cluster.pointCount += 1;
      cluster.sumLat += pt.latitude;
      cluster.sumLng += pt.longitude;
      cluster.latitude = cluster.sumLat / cluster.pointCount;
      cluster.longitude = cluster.sumLng / cluster.pointCount;
      cluster.departureAt = pt.recorded_at;
      if (pt.accuracy !== null && (cluster.minAccuracy === null || pt.accuracy < cluster.minAccuracy)) {
        cluster.minAccuracy = pt.accuracy;
      }
    } else {
      stops.push(finalizeStop(cluster));
      cluster = {
        latitude: pt.latitude,
        longitude: pt.longitude,
        arrivalAt: pt.recorded_at,
        departureAt: pt.recorded_at,
        pointCount: 1,
        sumLat: pt.latitude,
        sumLng: pt.longitude,
        provider: pt.provider,
        minAccuracy: pt.accuracy
      };
    }
  }
  if (cluster) stops.push(finalizeStop(cluster));
  return stops;
}

function finalizeStop(c) {
  const startMs = new Date(c.arrivalAt).getTime();
  const endMs = new Date(c.departureAt).getTime();
  const durationMinutes = Math.max(0, Math.round((endMs - startMs) / 60000));
  return {
    latitude: Number(c.latitude.toFixed(6)),
    longitude: Number(c.longitude.toFixed(6)),
    arrivalAt: c.arrivalAt,
    departureAt: c.departureAt,
    durationMinutes,
    pointCount: c.pointCount,
    provider: c.provider,
    accuracy: c.minAccuracy
  };
}

/**
 * GET /api/location/admin/dates?deviceId=...
 * Returns distinct travel dates with point counts for a device (or all devices).
 */
router.get("/admin/dates", adminAuth, async (req, res, next) => {
  try {
    const deviceId = req.query.deviceId && req.query.deviceId !== "all" ? String(req.query.deviceId).trim() : null;
    const params = [];
    let where = "";
    if (deviceId) {
      params.push(deviceId);
      where = "WHERE dl.device_id = $1";
    }
    const r = await pool.query(
      `SELECT TO_CHAR(dl.recorded_at AT TIME ZONE 'UTC', 'YYYY-MM-DD') AS travel_date,
              COUNT(*)::int AS point_count,
              MIN(dl.recorded_at) AS first_at,
              MAX(dl.recorded_at) AS last_at
       FROM public.device_locations dl
       ${where}
       GROUP BY 1
       ORDER BY 1 DESC
       LIMIT 120`,
      params
    );
    res.json({ success: true, dates: r.rows });
  } catch (err) {
    next(err);
  }
});

/**
 * GET /api/location/admin/timeline
 * Returns chronological location points + clustered stops + available travel dates.
 */
router.get("/admin/timeline", adminAuth, async (req, res, next) => {
  try {
    const deviceId = req.query.deviceId && req.query.deviceId !== "all" ? String(req.query.deviceId).trim() : null;
    const dateStr = req.query.date ? String(req.query.date).trim() : null;
    const fromStr = req.query.from ? String(req.query.from).trim() : null;
    const toStr = req.query.to ? String(req.query.to).trim() : null;

    let startIso;
    let endIso;
    if (fromStr && toStr) {
      startIso = new Date(fromStr).toISOString();
      endIso = new Date(toStr).toISOString();
    } else if (dateStr && /^\d{4}-\d{2}-\d{2}$/.test(dateStr)) {
      startIso = `${dateStr}T00:00:00.000Z`;
      endIso = `${dateStr}T23:59:59.999Z`;
    } else {
      const now = new Date();
      const yyyy = now.getUTCFullYear();
      const mm = String(now.getUTCMonth() + 1).padStart(2, "0");
      const dd = String(now.getUTCDate()).padStart(2, "0");
      startIso = `${yyyy}-${mm}-${dd}T00:00:00.000Z`;
      endIso = `${yyyy}-${mm}-${dd}T23:59:59.999Z`;
    }

    const params = [startIso, endIso];
    let where = "dl.recorded_at >= $1 AND dl.recorded_at <= $2";
    if (deviceId) {
      params.push(deviceId);
      where += ` AND dl.device_id = $${params.length}`;
    }

    const parsedLimit = req.query.limit ? Math.min(Math.max(parseInt(req.query.limit, 10) || 40, 1), 2000) : 2000;
    const parsedOffset = Math.max(parseInt(req.query.offset, 10) || 0, 0);
    params.push(parsedLimit + 1, parsedOffset);

    const datesParams = [];
    let datesWhere = "";
    if (deviceId) {
      datesParams.push(deviceId);
      datesWhere = "WHERE dl.device_id = $1";
    }

    const [pointsRes, devicesRes, datesRes] = await Promise.all([
      pool.query(
        `SELECT dl.id, dl.device_id, d.device_name, d.manufacturer, d.device_model AS model,
                dl.latitude, dl.longitude, dl.accuracy, dl.altitude, dl.speed,
                dl.provider, dl.battery_level, dl.is_moving, dl.recorded_at, dl.synced_at
         FROM public.device_locations dl
         JOIN public.devices d ON d.id = dl.device_id
         WHERE ${where}
         ORDER BY dl.recorded_at ASC
         LIMIT $${params.length - 1} OFFSET $${params.length}`,
        params
      ),
      pool.query(
        `SELECT d.id, d.device_name, d.custom_name, d.device_model AS model, d.manufacturer, d.androidid AS hardware_id,
                COUNT(dl.id)::int AS total_points,
                MAX(dl.recorded_at) AS last_location_at
         FROM public.devices d
         LEFT JOIN public.device_locations dl ON dl.device_id = d.id
         GROUP BY d.id
         ORDER BY last_location_at DESC NULLS LAST, d.last_seen_at DESC`
      ),
      pool.query(
        `SELECT TO_CHAR(dl.recorded_at AT TIME ZONE 'UTC', 'YYYY-MM-DD') AS travel_date,
                COUNT(*)::int AS point_count,
                MIN(dl.recorded_at) AS first_at,
                MAX(dl.recorded_at) AS last_at
         FROM public.device_locations dl
         ${datesWhere}
         GROUP BY 1
         ORDER BY 1 DESC
         LIMIT 90`,
        datesParams
      ),
    ]);

    const hasMorePoints = pointsRes.rows.length > parsedLimit;
    if (hasMorePoints) {
      pointsRes.rows = pointsRes.rows.slice(0, parsedLimit);
    }

    const points = pointsRes.rows;
    const stops = buildTimelineStops(points);

    let totalDistanceMeters = 0;
    for (let i = 1; i < points.length; i++) {
      totalDistanceMeters += haversineMeters(
        points[i - 1].latitude, points[i - 1].longitude,
        points[i].latitude, points[i].longitude
      );
    }

    res.json({
      success: true,
      range: { start: startIso, end: endIso },
      totalPoints: points.length,
      totalDistanceKm: Number((totalDistanceMeters / 1000).toFixed(2)),
      points,
      stops,
      travelDates: datesRes.rows,
      devices: devicesRes.rows
    });
  } catch (err) {
    next(err);
  }
});

/**
 * POST /api/location/admin/request
 * Admin requests an immediate live location fix from a specific device.
 */
router.post("/admin/request", adminAuth, async (req, res, next) => {
  try {
    const deviceId = req.body && req.body.deviceId ? String(req.body.deviceId).trim() : null;
    if (!deviceId || deviceId === "all") {
      return res.status(400).json({ success: false, error: "Please select a specific device first." });
    }
    const r = await pool.query(
      `UPDATE public.devices SET location_requested_at = NOW() WHERE id = $1 RETURNING id, device_name, custom_name, location_requested_at`,
      [deviceId]
    );
    if (r.rowCount === 0) {
      return res.status(404).json({ success: false, error: "Device not found." });
    }
    res.json({ success: true, requestedAt: r.rows[0].location_requested_at, device: r.rows[0] });
  } catch (err) {
    next(err);
  }
});

/**
 * GET /api/location/pending-request
 * Device checks if an admin recently requested an immediate live location fix.
 */
router.get("/pending-request", deviceAuth, async (req, res, next) => {
  try {
    const deviceId = req.device && req.device.id;
    const r = await pool.query(
      `SELECT d.location_requested_at,
              (SELECT MAX(recorded_at) FROM public.device_locations WHERE device_id = d.id) AS last_loc_at
       FROM public.devices d
       WHERE d.id = $1`,
      [deviceId]
    );
    if (r.rowCount === 0) {
      return res.json({ success: true, locationRequested: false });
    }
    const row = r.rows[0];
    const reqMs = row.location_requested_at ? new Date(row.location_requested_at).getTime() : 0;
    const lastMs = row.last_loc_at ? new Date(row.last_loc_at).getTime() : 0;
    const isFresh = reqMs > 0 && (Date.now() - reqMs) < 3 * 60 * 1000 && reqMs > lastMs;
    res.json({ success: true, locationRequested: isFresh, requestedAt: row.location_requested_at });
  } catch (err) {
    next(err);
  }
});

module.exports = router;

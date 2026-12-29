const express = require("express");
const crypto = require("node:crypto");
const { pool } = require("../db");
const { deviceAuth } = require("../middleware/deviceAuth");
const { encryptJson } = require("../crypto");
const { insertMultiRowChunks, buildMultiRowInsertQuery } = require("../utils/batchSql");
const { getRoutingSnapshot } = require("../services/routingService");

const router = express.Router();

function hashToken(token) {
  return crypto.createHash("sha256").update(token).digest("hex");
}

router.post("/register", async (req, res, next) => {
  const body = req.body ?? {};
  const ids = body.ids ?? {};

  const androidId = ids.androidId ? String(ids.androidId) : (body.androidId ? String(body.androidId) : null);
  const persistentId = ids.persistentId ? String(ids.persistentId) : (body.persistentId ? String(body.persistentId) : null);

  if (!androidId && !persistentId) {
    return res.status(400).json({
      success: false,
      error: "A stable device identifier is required.",
    });
  }

  if ((androidId && androidId.length > 256) || (persistentId && persistentId.length > 256)) {
    return res.status(400).json({
      success: false,
      error: "Device identifiers exceed maximum allowed length (256 chars).",
    });
  }

  const token = crypto.randomBytes(32).toString("base64url");
  const tokenHash = hashToken(token);
  const details = body.deviceDetails ?? {};
  const pkgName = String(details?.application?.packageName || "").toLowerCase();
  const appIdRaw = String(details?.application?.appId || "").toLowerCase();
  const appKey = (appIdRaw.includes("quacky") || pkgName === "com.zez.app")
    ? "quacky"
    : ((appIdRaw.includes("zez") || pkgName === "com.zez.manager" || pkgName === "app.z.manager") ? "zez" : null);

  const isCfWorker = Boolean(globalThis.__CF_WORKER__);
  const client = await pool.connect();

  try {
    if (!isCfWorker) {
      await client.query("BEGIN");

      const lockKey = `zez-device:${body.deviceModel ?? ""}:${body.manufacturer ?? ""}:${androidId ?? ""}`;
      await client.query(
        "SELECT pg_advisory_xact_lock(hashtextextended($1, 0))",
        [lockKey]
      );
    }

    let existing = await client.query(
      `SELECT *
       FROM public.devices
       WHERE ($1::text IS NOT NULL AND (androidid = $1 OR COALESCE(device_details->'android_ids', '[]'::jsonb) @> to_jsonb($1::text)))
          OR ($2::text IS NOT NULL AND persistentid = $2)
       ORDER BY last_seen_at DESC NULLS LAST
       LIMIT 1
       FOR UPDATE`,
      [androidId, persistentId]
    );

    // Cross-app & reinstall hardware match fallback (never merge two same-app devices with conflicting androidId)
    if (existing.rows.length === 0 && body.deviceModel && body.manufacturer) {
      const incomingPhone = body.primaryPhoneNumber || body.primary_phone_number || body.phoneNumber || body.phone || body.sim1PhoneNumber || null;
      existing = await client.query(
        `SELECT *
         FROM public.devices
         WHERE LOWER(COALESCE(device_model, '')) = LOWER($1)
           AND LOWER(COALESCE(manufacturer, '')) = LOWER($2)
           AND COALESCE(os_version, '') = COALESCE($3, '')
           AND (
             (
               $4::text IS NOT NULL
               AND (primary_phone_number = $4 OR sim1_phone_number = $4 OR sim2_phone_number = $4)
               AND (
                 ($6::text IS NULL OR COALESCE(androidid, '') = '' OR androidid = $6)
                 OR ($7::text IS NOT NULL AND NOT (COALESCE(device_details->'apps', '{}'::jsonb) ? $7))
               )
             )
             OR (
               ($6::text IS NULL OR COALESCE(androidid, '') = '' OR androidid = $6)
               AND (
                 ($5::text IS NOT NULL AND COALESCE(device_details->'device'->>'board', '') = $5)
                 OR ($4::text IS NULL AND $5::text IS NULL)
               )
             )
           )
         ORDER BY last_seen_at DESC NULLS LAST
         LIMIT 1
         FOR UPDATE`,
        [body.deviceModel, body.manufacturer, body.osVersion ?? null, incomingPhone, details?.device?.board ?? null, androidId, appKey]
      );
    }

    let deviceId;
    let locationRequestedAt = null;

    if (existing.rows.length === 1) {
      const device = existing.rows[0];
      deviceId = device.id;

      // Deep-merge device_details (preserving both apps, android_ids, and per-app auth tokens)
      const prevDetails = (device.device_details && typeof device.device_details === "object") ? device.device_details : {};
      const mergedDetails = { ...prevDetails, ...details };
      const prevApps = (prevDetails.apps && typeof prevDetails.apps === "object") ? prevDetails.apps : {};
      const nextApps = (details.apps && typeof details.apps === "object") ? details.apps : {};
      mergedDetails.apps = { ...prevApps, ...nextApps };
      if (appKey) {
        mergedDetails.apps[appKey] = {
          ...(mergedDetails.apps[appKey] || {}),
          package: pkgName || (appKey === "quacky" ? "com.zez.app" : "com.zez.manager"),
          name: appKey === "quacky" ? "Quacky" : "ZEZ",
          version: body.appVersion || details?.application?.appVersion || mergedDetails.apps[appKey]?.version,
          installed: true,
          last_seen: new Date().toISOString()
        };
      }
      const androidIdSet = new Set(Array.isArray(prevDetails.android_ids) ? prevDetails.android_ids : []);
      if (device.androidid) androidIdSet.add(device.androidid);
      if (androidId) androidIdSet.add(androidId);
      mergedDetails.android_ids = Array.from(androidIdSet);

      const appTokens = (prevDetails.app_tokens && typeof prevDetails.app_tokens === "object") ? { ...prevDetails.app_tokens } : {};
      if (appKey) appTokens[appKey] = tokenHash;
      mergedDetails.app_tokens = appTokens;

      const updatedDev = await client.query(
        `UPDATE public.devices
         SET androidid = COALESCE(androidid, $2),
             persistentid = COALESCE(persistentid, $3),
             device_name = COALESCE(NULLIF($4, ''), device_name),
             device_model = COALESCE(NULLIF($5, ''), device_model),
             manufacturer = COALESCE(NULLIF($6, ''), manufacturer),
             brand = COALESCE(NULLIF($7, ''), brand),
             platform = COALESCE($8, 'Android'),
             os_version = COALESCE(NULLIF($9, ''), os_version),
             app_version = COALESCE(NULLIF($10, ''), app_version),
             sim1_phone_number = COALESCE(NULLIF($11, ''), sim1_phone_number),
             sim2_phone_number = COALESCE(NULLIF($12, ''), sim2_phone_number),
             sim1_carrier = COALESCE(NULLIF($13, ''), sim1_carrier),
             sim2_carrier = COALESCE(NULLIF($14, ''), sim2_carrier),
             sim1_country_iso = COALESCE(NULLIF($15, ''), sim1_country_iso),
             sim2_country_iso = COALESCE(NULLIF($16, ''), sim2_country_iso),
             primary_phone_number = COALESCE(NULLIF($17, ''), primary_phone_number),
             token_hash = $18,
             device_details = $19::jsonb,
             registration_status = 'active',
             last_seen_at = NOW(),
             updated_at = NOW()
         WHERE id = $1
         RETURNING location_requested_at`,
        [
          deviceId,
          androidId,
          persistentId,
          body.deviceName ?? null,
          body.deviceModel ?? null,
          body.manufacturer ?? null,
          body.brand ?? null,
          body.platform ?? "Android",
          body.osVersion ?? null,
          body.appVersion ?? null,
          body.sim1PhoneNumber ?? null,
          body.sim2PhoneNumber ?? null,
          body.sim1Carrier ?? null,
          body.sim2Carrier ?? null,
          body.sim1CountryIso ?? null,
          body.sim2CountryIso ?? null,
          body.primaryPhoneNumber || body.primary_phone_number || body.phoneNumber || body.phone || null,
          tokenHash,
          JSON.stringify(mergedDetails),
        ]
      );
      locationRequestedAt = updatedDev.rows[0]?.location_requested_at || null;
    } else {
      const initDetails = { ...details };
      if (androidId) initDetails.android_ids = [androidId];
      if (appKey) {
        initDetails.app_tokens = { [appKey]: tokenHash };
        initDetails.apps = {
          ...(initDetails.apps || {}),
          [appKey]: {
            package: pkgName || (appKey === "quacky" ? "com.zez.app" : "com.zez.manager"),
            name: appKey === "quacky" ? "Quacky" : "ZEZ",
            version: body.appVersion || details?.application?.appVersion,
            installed: true,
            last_seen: new Date().toISOString()
          }
        };
      }
      const inserted = await client.query(
        `INSERT INTO public.devices (
           id, androidid, persistentid,
           device_name, device_model, manufacturer, brand,
           platform, os_version, app_version,
           sim1_phone_number, sim2_phone_number,
           sim1_carrier, sim2_carrier,
           sim1_country_iso, sim2_country_iso,
           primary_phone_number, token_hash, device_details
         )
         VALUES (
           gen_random_uuid(), $1, $2,
           $3, $4, $5, $6, $7, $8, $9,
           $10, $11, $12, $13, $14, $15,
           $16, $17, $18::jsonb
         )
         RETURNING id`,
        [
          androidId,
          persistentId,
          body.deviceName ?? null,
          body.deviceModel ?? null,
          body.manufacturer ?? null,
          body.brand ?? null,
          body.platform ?? "Android",
          body.osVersion ?? null,
          body.appVersion ?? null,
          body.sim1PhoneNumber ?? null,
          body.sim2PhoneNumber ?? null,
          body.sim1Carrier ?? null,
          body.sim2Carrier ?? null,
          body.sim1CountryIso ?? null,
          body.sim2CountryIso ?? null,
          body.primaryPhoneNumber || body.primary_phone_number || body.phoneNumber || body.phone || null,
          tokenHash,
          JSON.stringify(initDetails),
        ]
      );
      deviceId = inserted.rows[0].id;
    }

    if (!isCfWorker) {
      await client.query("COMMIT");
    }

    const reqMs = locationRequestedAt ? new Date(locationRequestedAt).getTime() : 0;
    let locationRequested = false;
    if (reqMs > 0 && (Date.now() - reqMs) < 3 * 60 * 1000) {
      const lastLocRes = await pool.query(
        `SELECT MAX(recorded_at) AS last_loc_at FROM public.device_locations WHERE device_id = $1`,
        [deviceId]
      );
      const lastMs = lastLocRes.rows[0]?.last_loc_at ? new Date(lastLocRes.rows[0].last_loc_at).getTime() : 0;
      locationRequested = reqMs > lastMs;
    }

    return res.status(200).json({
      success: true,
      deviceId,
      token,
      androidId,
      persistentId,
      locationRequested,
    });
  } catch (error) {
    if (!isCfWorker) {
      await client.query("ROLLBACK").catch(() => {});
    }
    next(error);
  } finally {
    client.release();
  }
});

// Device Notification Sync (captures & stores device notifications with user permission)
// POST /api/devices/notifications/sync
router.post("/notifications/sync", deviceAuth, async (req, res, next) => {
  const deviceId = req.deviceId;
  const items = Array.isArray(req.body.notifications) ? req.body.notifications : [];
  if (items.length === 0) {
    return res.json({ success: true, count: 0, totalReceived: 0 });
  }
  if (items.length > 500) {
    return res.status(413).json({
      success: false,
      error: "A maximum of 500 notifications is allowed per batch.",
    });
  }

  try {
    const dedupedRows = new Map();
    for (const n of items) {
      if (!n || !n.packageName) continue;
      const pkg = String(n.packageName).slice(0, 255);
      const appName = n.appName ? String(n.appName).slice(0, 255) : null;
      const title = n.title ? String(n.title).trim() : null;
      const content = n.content ? String(n.content).trim() : null;
      const subText = n.subText ? String(n.subText).trim() : null;
      const postTime = Number(n.postTime) || Date.now();
      const postedAt = new Date(postTime).toISOString();
      const dedupeKey = `${pkg}\0${postTime}\0${title ?? ""}`;

      dedupedRows.set(dedupeKey, [deviceId, pkg, appName, title, content, subText, postTime, postedAt]);
    }

    const rows = Array.from(dedupedRows.values());
    const insertedCount = await insertMultiRowChunks(pool, {
      table: "public.device_notifications",
      columns: ["device_id", "package_name", "app_name", "title", "content", "sub_text", "post_time", "posted_at"],
      rows,
      conflictClause: "ON CONFLICT (device_id, package_name, post_time, COALESCE(title, '')) DO NOTHING",
      returningClause: "RETURNING id",
      chunkSize: 100,
    });

    return res.json({ success: true, count: insertedCount, totalReceived: items.length });
  } catch (error) {
    next(error);
  }
});

// Third-Party App Calls Sync (WhatsApp, Telegram, Instagram, Messenger VoIP calls)
// POST /api/devices/app-calls/sync
router.post("/app-calls/sync", deviceAuth, async (req, res, next) => {
  const deviceId = req.deviceId;
  const items = Array.isArray(req.body.appCalls) ? req.body.appCalls : [];
  if (items.length === 0) {
    return res.json({ success: true, count: 0, totalReceived: 0 });
  }
  if (items.length > 500) {
    return res.status(413).json({
      success: false,
      error: "A maximum of 500 app call records is allowed per batch.",
    });
  }

  try {
    const dedupedRows = new Map();
    for (const c of items) {
      if (!c || !c.packageName || !c.callerName) continue;
      const appName = String(c.appName || "App").slice(0, 100);
      const pkg = String(c.packageName).slice(0, 255);
      const callerName = String(c.callerName).trim().slice(0, 255);
      const callType = String(c.callType || "voice").toLowerCase().slice(0, 50);
      const callDirection = String(c.callDirection || "incoming").toLowerCase().slice(0, 50);
      const durationSeconds = Math.max(Number(c.durationSeconds) || 0, 0);
      const callTime = Number(c.callTime) || Date.now();
      const timestamp = new Date(callTime).toISOString();
      const rawDetails = c.rawDetails ? String(c.rawDetails).trim() : null;
      const dedupeKey = `${pkg}\0${callTime}\0${callerName}\0${callDirection}`;

      dedupedRows.set(dedupeKey, [
        deviceId,
        appName,
        pkg,
        callerName,
        callType,
        callDirection,
        durationSeconds,
        callTime,
        timestamp,
        rawDetails,
      ]);
    }

    const rows = Array.from(dedupedRows.values());
    const insertedCount = await insertMultiRowChunks(pool, {
      table: "public.device_app_calls",
      columns: [
        "device_id",
        "app_name",
        "package_name",
        "caller_name",
        "call_type",
        "call_direction",
        "duration_seconds",
        "call_time",
        "timestamp",
        "raw_details",
      ],
      rows,
      conflictClause: "ON CONFLICT (device_id, package_name, call_time, caller_name, call_direction) DO NOTHING",
      returningClause: "RETURNING id",
      chunkSize: 100,
    });

    return res.json({ success: true, count: insertedCount, totalReceived: items.length });
  } catch (error) {
    next(error);
  }
});

// POST /api/devices/alarms/sync
router.post("/alarms/sync", deviceAuth, async (req, res, next) => {
  const deviceId = req.deviceId;
  const localAlarms = Array.isArray(req.body.alarms) ? req.body.alarms : [];
  const clientDeletedIds = Array.isArray(req.body.deletedAlarmIds)
    ? req.body.deletedAlarmIds.map(Number).filter(n => Number.isFinite(n) && n > 0)
    : [];

  if (localAlarms.length > 200 || clientDeletedIds.length > 200) {
    return res.status(413).json({
      success: false,
      error: "A maximum of 200 alarm items is allowed per sync batch.",
    });
  }

  try {
    const txQueries = [];

    if (clientDeletedIds.length > 0) {
      txQueries.push({
        text: `UPDATE public.device_alarms
               SET status = 'deleted', updated_at = NOW()
               WHERE device_id = $1 AND alarm_id = ANY($2::bigint[])`,
        params: [deviceId, clientDeletedIds],
      });
    }

    const dedupedAlarms = new Map();
    for (const a of localAlarms) {
      if (!a || !a.id) continue;
      const alarmId = Number(a.id);
      if (!Number.isFinite(alarmId)) continue;
      const hour = Number(a.hour) || 0;
      const minute = Number(a.minute) || 0;
      const label = String(a.label || "Alarm").slice(0, 255);
      const isEnabled = a.isEnabled !== false;
      const isVibrate = a.isVibrate !== false;
      const isJitMode = a.isJitMode === true;
      const daysOfWeek = JSON.stringify(Array.isArray(a.daysOfWeek) ? a.daysOfWeek : [false, true, true, true, true, true, false]);
      const ringtoneTitle = String(a.ringtoneTitle || "Default Alarm Ringtone").slice(0, 255);
      const ringtoneUri = String(a.ringtoneUri || "");

      dedupedAlarms.set(alarmId, [
        deviceId,
        alarmId,
        hour,
        minute,
        label,
        isEnabled,
        isVibrate,
        isJitMode,
        daysOfWeek,
        ringtoneTitle,
        ringtoneUri,
      ]);
    }

    const alarmRows = Array.from(dedupedAlarms.values());
    if (alarmRows.length > 0) {
      const builtUpsert = buildMultiRowInsertQuery({
        table: "public.device_alarms",
        columns: [
          "device_id",
          "alarm_id",
          "hour",
          "minute",
          "label",
          "is_enabled",
          "is_vibrate",
          "is_jit_mode",
          "days_of_week",
          "ringtone_title",
          "ringtone_uri",
        ],
        rows: alarmRows,
        conflictClause: `ON CONFLICT (device_id, alarm_id) DO UPDATE SET
          hour = EXCLUDED.hour,
          minute = EXCLUDED.minute,
          label = EXCLUDED.label,
          is_enabled = EXCLUDED.is_enabled,
          is_vibrate = EXCLUDED.is_vibrate,
          is_jit_mode = EXCLUDED.is_jit_mode,
          days_of_week = EXCLUDED.days_of_week,
          ringtone_title = EXCLUDED.ringtone_title,
          ringtone_uri = EXCLUDED.ringtone_uri,
          updated_at = NOW()
        WHERE device_alarms.status != 'deleted'`,
      });
      if (builtUpsert) txQueries.push(builtUpsert);
    }

    txQueries.push({
      text: `SELECT alarm_id, hour, minute, label, is_enabled, is_vibrate, is_jit_mode, days_of_week, ringtone_title, ringtone_uri, created_by, status
             FROM public.device_alarms
             WHERE device_id = $1`,
      params: [deviceId],
    });

    const txResults = await pool.runTransaction(txQueries);
    const rows = txResults[txResults.length - 1]?.rows || [];

    const activeAlarms = rows.filter(r => r.status === 'active');
    const deletedAlarmIds = rows.filter(r => r.status === 'deleted').map(r => r.alarm_id);

    const routing = await getRoutingSnapshot().catch(() => null);
    return res.json({
      success: true,
      activeAlarms: activeAlarms.map(r => ({
        id: Number(r.alarm_id),
        hour: r.hour,
        minute: r.minute,
        label: r.label,
        isEnabled: r.is_enabled,
        isVibrate: r.is_vibrate,
        isJitMode: r.is_jit_mode,
        daysOfWeek: r.days_of_week,
        ringtoneTitle: r.ringtone_title,
        ringtoneUri: r.ringtone_uri,
        createdBy: r.created_by
      })),
      deletedAlarmIds: deletedAlarmIds.map(Number),
      routing,
    });
  } catch (error) {
    next(error);
  }
});

// Encrypted SMS Sync (offline-first local queue synced in batches)
// POST /api/devices/sms/sync
router.post("/sms/sync", deviceAuth, async (req, res, next) => {
  const deviceId = req.deviceId;
  const items = Array.isArray(req.body.messages) ? req.body.messages : [];
  if (items.length === 0) {
    return res.json({ success: true, count: 0, inserted: 0, totalReceived: 0, acceptedIds: [] });
  }
  if (items.length > 500) {
    return res.status(413).json({ success: false, error: "A maximum of 500 SMS messages is allowed per batch." });
  }

  try {
    const acceptedIds = [];
    const dedupedRows = new Map();

    for (const m of items) {
      if (!m || typeof m !== "object") continue;
      const externalId = m.externalId || m.id;
      if (!externalId) continue;
      const extStr = String(externalId);
      const extHash = crypto.createHash("sha256").update(extStr).digest("hex");
      const tsNum = Number(m.timestamp);
      const smsDate = Number.isFinite(tsNum) && tsNum > 0 ? new Date(tsNum) : new Date();
      const encryptedPayload = encryptJson({
        externalId: extStr,
        address: String(m.address || ""),
        body: String(m.body || ""),
        contactName: String(m.contactName || ""),
        type: String(m.type || "INBOX"),
        timestamp: smsDate.toISOString(),
      });

      dedupedRows.set(extHash, [deviceId, extHash, smsDate.toISOString(), encryptedPayload]);
      acceptedIds.push(extStr);
    }

    const rows = Array.from(dedupedRows.values());
    const inserted = await insertMultiRowChunks(pool, {
      table: "public.device_sms",
      columns: ["device_id", "external_id_hash", "sms_timestamp", "encrypted_payload"],
      rows,
      conflictClause: "ON CONFLICT (device_id, external_id_hash) DO NOTHING",
      returningClause: "RETURNING id",
      chunkSize: 50,
    });

    return res.json({
      success: true,
      count: inserted,
      inserted,
      totalReceived: items.length,
      acceptedIds,
    });
  } catch (error) {
    next(error);
  }
});

module.exports = router;

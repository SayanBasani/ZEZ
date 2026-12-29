const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");
const fs = require("node:fs");
const path = require("node:path");
const zlib = require("node:zlib");

const app = require("../src/server");
const { pool } = require("../src/db");
const { hashToken } = require("../src/middleware/webSessionAuth");
const { createAdminToken } = require("../src/middleware/adminAuth");
const { runWithRequestContext, waitUntil } = require("../src/utils/requestContext");
const b2Storage = require("../src/services/b2StorageService");

function startTestServer() {
  return new Promise((resolve) => {
    const srv = http.createServer(app);
    srv.listen(0, "127.0.0.1", () => {
      const addr = srv.address();
      resolve({ server: srv, baseUrl: `http://127.0.0.1:${addr.port}` });
    });
  });
}

test("Phase 20: Static assets cache headers, compressed logos (<30KB), .assetsignore, and DB schema indexes", () => {
  const publicDir = path.join(__dirname, "..", "src", "public");

  for (const rel of [
    "admin/images/quacky-logo.png",
    "admin/images/zez-logo.png",
    "home/images/quacky-logo.png",
  ]) {
    const stat = fs.statSync(path.join(publicDir, rel));
    assert.ok(stat.size > 0 && stat.size < 30 * 1024, `${rel} should be < 30 KB (got ${stat.size} bytes)`);
  }

  const assetsIgnore = fs.readFileSync(path.join(publicDir, ".assetsignore"), "utf8");
  assert.equal(assetsIgnore.includes("downloads/*.apk"), true);

  const headersFile = fs.readFileSync(path.join(publicDir, "_headers"), "utf8");
  assert.equal(headersFile.includes("/chat/assets/*"), true);
  assert.equal(headersFile.includes("max-age=31536000, immutable"), true);

  const apks = fs.readdirSync(path.join(publicDir, "downloads")).filter((f) => f.endsWith(".apk"));
  assert.ok(apks.length <= 4, `Expected superseded old APKs cleaned up, found ${apks.length}`);

  const dbSrc = fs.readFileSync(path.join(__dirname, "..", "src", "db.js"), "utf8");
  assert.equal(dbSrc.includes("idx_chat_messages_recv_updated"), true);
  assert.equal(dbSrc.includes("idx_chat_conversations_user1"), true);
  assert.equal(dbSrc.includes("idx_chat_conversations_user2"), true);
  assert.equal(dbSrc.includes("idx_device_notifications_unique_nonnull"), true);
});

test("Phase 20: Express compression() and /chat/assets immutable cache headers", async () => {
  const origQuery = pool.query.bind(pool);
  const origRunTx = pool.runTransaction.bind(pool);
  const adminToken = createAdminToken("perf-admin");

  pool.query = async (sql) => {
    const q = String(sql).replace(/\s+/g, " ").trim();
    if (q.includes("FROM public.devices")) {
      const fakeRows = Array.from({ length: 25 }, (_, i) => ({
        id: `aaaaaaaa-0000-4000-8000-${String(i).padStart(12, "0")}`,
        androidid: `aid-${i}`,
        device_name: `Benchmark Phone ${i} with extended diagnostic label for gzip compression threshold`,
        device_model: "Pixel 9 Pro",
        manufacturer: "Google",
        brand: "google",
        platform: "Android",
        os_version: "15",
        app_version: "1.0.84",
        device_details: {},
        registration_status: "active",
        last_seen_at: new Date().toISOString(),
        created_at: new Date().toISOString(),
        updated_at: new Date().toISOString(),
        total_calls: i,
      }));
      return { rowCount: fakeRows.length, rows: fakeRows };
    }
    return { rowCount: 0, rows: [] };
  };

  const { server, baseUrl } = await startTestServer();
  try {
    // 1. Express compression middleware gzips API JSON >= 1KB
    const compRes = await new Promise((resolve, reject) => {
      const req = http.get(
        `${baseUrl}/api/admin/devices`,
        {
          headers: {
            Authorization: `Bearer ${adminToken}`,
            "Accept-Encoding": "gzip",
          },
        },
        (res) => {
          const chunks = [];
          res.on("data", (c) => chunks.push(c));
          res.on("end", () => resolve({ headers: res.headers, statusCode: res.statusCode, body: Buffer.concat(chunks) }));
        }
      );
      req.on("error", reject);
    });
    assert.equal(compRes.statusCode, 200);
    assert.equal(compRes.headers["content-encoding"], "gzip");
    const parsed = JSON.parse(zlib.gunzipSync(compRes.body).toString("utf8"));
    assert.equal(parsed.success, true);
    assert.equal(parsed.devices.length, 25);

    // 2. Hashed /chat/assets/* serves long-lived immutable Cache-Control
    const assetsDir = path.join(__dirname, "..", "src", "public", "chat", "assets");
    const assetFile = fs.readdirSync(assetsDir).find((f) => f.endsWith(".js"));
    assert.ok(assetFile, "Built /chat/assets/*.js bundle should exist");
    const assetRes = await fetch(`${baseUrl}/chat/assets/${assetFile}`);
    assert.equal(assetRes.status, 200);
    const cacheCtrl = assetRes.headers.get("cache-control") || "";
    assert.equal(cacheCtrl.includes("immutable"), true);
    assert.equal(cacheCtrl.includes("max-age=31536000"), true);
  } finally {
    pool.query = origQuery;
    pool.runTransaction = origRunTx;
    await new Promise((r) => server.close(r));
  }
});

test("Phase 20: Batch multi-row sync routes, caps (413), NULL notification dedupe, and atomic tx", async () => {
  const origQuery = pool.query.bind(pool);
  const origRunTx = pool.runTransaction.bind(pool);
  const queries = [];
  const txCalls = [];

  const phoneToken = "p20_batch_token_001";
  const deviceId = "bbbbbbbb-0000-4000-8000-000000000001";

  pool.query = async (sql, params = []) => {
    const q = String(sql).replace(/\s+/g, " ").trim();
    if (q.includes("FROM public.devices") && q.includes("token_hash")) {
      return params[0] === hashToken(phoneToken)
        ? { rowCount: 1, rows: [{ id: deviceId }] }
        : { rowCount: 0, rows: [] };
    }
    queries.push({ q, params });
    if (q.startsWith("INSERT INTO public.device_")) {
      const m = q.match(/\$\d+/g) || [];
      return { rowCount: Math.max(1, Math.floor(params.length / Math.max(1, q.split("VALUES")[0].split(",").length))), rows: [] };
    }
    return { rowCount: 0, rows: [] };
  };

  pool.runTransaction = async (qs) => {
    txCalls.push(qs);
    return qs.map((item) => {
      const q = String(item.text).trim();
      if (q.startsWith("SELECT alarm_id")) {
        return {
          rowCount: 1,
          rows: [{
            alarm_id: "1",
            hour: 7,
            minute: 30,
            label: "Morning",
            is_enabled: true,
            is_vibrate: true,
            is_jit_mode: false,
            days_of_week: [false, true, true, true, true, true, false],
            ringtone_title: "Default",
            ringtone_uri: "",
            created_by: "device",
            status: "active",
          }],
        };
      }
      return { rowCount: 1, rows: [] };
    });
  };

  const { server, baseUrl } = await startTestServer();
  const headers = {
    "Content-Type": "application/json",
    Authorization: `Bearer ${phoneToken}`,
  };

  try {
    // 1. Notifications batch insert + NULL title dedupe + 500 cap
    queries.length = 0;
    const notifBatch = Array.from({ length: 120 }, (_, i) => ({
      packageName: "com.whatsapp",
      postTime: 1798500000000 + (i < 10 ? 0 : i), // first 10 collide with null title
      title: i < 10 ? null : `Msg ${i}`,
      content: "Hello",
    }));
    const nRes = await fetch(`${baseUrl}/api/devices/notifications/sync`, {
      method: "POST",
      headers,
      body: JSON.stringify({ notifications: notifBatch }),
    });
    assert.equal(nRes.status, 200);
    assert.ok(queries.length <= 2, `Expected chunked batch INSERT (<=2 queries), ran ${queries.length}`);
    assert.equal(queries[0].q.includes("COALESCE(title, '')"), true);

    const nTooMany = await fetch(`${baseUrl}/api/devices/notifications/sync`, {
      method: "POST",
      headers,
      body: JSON.stringify({ notifications: new Array(501).fill({ packageName: "x" }) }),
    });
    assert.equal(nTooMany.status, 413);

    // 2. App calls batch insert + 500 cap
    queries.length = 0;
    const acRes = await fetch(`${baseUrl}/api/devices/app-calls/sync`, {
      method: "POST",
      headers,
      body: JSON.stringify({
        appCalls: Array.from({ length: 60 }, (_, i) => ({
          packageName: "com.whatsapp",
          callerName: `Caller ${i}`,
          callTime: 1798500000000 + i,
        })),
      }),
    });
    assert.equal(acRes.status, 200);
    assert.equal(queries.length, 1);

    const acTooMany = await fetch(`${baseUrl}/api/devices/app-calls/sync`, {
      method: "POST",
      headers,
      body: JSON.stringify({ appCalls: new Array(501).fill({ packageName: "x", callerName: "y" }) }),
    });
    assert.equal(acTooMany.status, 413);

    // 3. Alarms atomic transaction batch + 200 cap
    const alRes = await fetch(`${baseUrl}/api/devices/alarms/sync`, {
      method: "POST",
      headers,
      body: JSON.stringify({
        deletedAlarmIds: [99],
        alarms: [
          { id: 1, hour: 7, minute: 30, label: "Old" },
          { id: 1, hour: 7, minute: 35, label: "Updated" },
        ],
      }),
    });
    assert.equal(alRes.status, 200);
    assert.equal(txCalls.length, 1);
    assert.equal(txCalls[0].length, 3); // DELETE + UPSERT + SELECT inside 1 atomic transaction

    const alTooMany = await fetch(`${baseUrl}/api/devices/alarms/sync`, {
      method: "POST",
      headers,
      body: JSON.stringify({ alarms: new Array(201).fill({ id: 1 }) }),
    });
    assert.equal(alTooMany.status, 413);

    // 4. SMS batch insert (80 items -> 2 chunks of 50+30)
    queries.length = 0;
    const smsRes = await fetch(`${baseUrl}/api/devices/sms/sync`, {
      method: "POST",
      headers,
      body: JSON.stringify({
        messages: Array.from({ length: 80 }, (_, i) => ({
          externalId: `sms-${i}`,
          address: "+1555000",
          body: "hi",
          timestamp: 1798500000000 + i,
        })),
      }),
    });
    assert.equal(smsRes.status, 200);
    assert.equal(queries.length, 2);

    // 5. Location batch insert + 500 cap
    queries.length = 0;
    const locRes = await fetch(`${baseUrl}/api/location/sync`, {
      method: "POST",
      headers,
      body: JSON.stringify({
        locations: Array.from({ length: 120 }, (_, i) => ({
          latitude: 22.5 + i * 0.001,
          longitude: 88.3,
          recordedAt: 1798500000000 + i * 1000,
        })),
      }),
    });
    assert.equal(locRes.status, 200);
    assert.equal(queries.length, 2);

    const locTooMany = await fetch(`${baseUrl}/api/location/sync`, {
      method: "POST",
      headers,
      body: JSON.stringify({ locations: new Array(501).fill({ latitude: 1, longitude: 1 }) }),
    });
    assert.equal(locTooMany.status, 413);

    // 6. Call sync uses atomic pool.runTransaction (device UPDATE + multi-row INSERT)
    txCalls.length = 0;
    const callSyncRes = await fetch(`${baseUrl}/api/calls/sync`, {
      method: "POST",
      headers,
      body: JSON.stringify({
        calls: [
          { externalId: "call-1", phoneNumber: "+1555111", type: "INCOMING", duration: 15, timestamp: Date.now() },
          { externalId: "call-2", phoneNumber: "+1555222", type: "OUTGOING", duration: 30, timestamp: Date.now() },
        ],
      }),
    });
    assert.equal(callSyncRes.status, 200);
    assert.equal(txCalls.length, 1);
    assert.equal(txCalls[0].length, 2);
  } finally {
    pool.query = origQuery;
    pool.runTransaction = origRunTx;
    await new Promise((r) => server.close(r));
  }
});

test("Phase 20: Chat poll/messages skip no-op mark-read UPDATEs, merge peer queries, B2 cache & waitUntil work", async () => {
  const origQuery = pool.query.bind(pool);
  const queries = [];

  const aliceId = "aaaaaaaa-0000-4000-8000-000000000001";
  const bobId = "bbbbbbbb-0000-4000-8000-000000000002";
  const convId = "cccccccc-0000-4000-8000-000000000001";
  const webSid = "p20_web_sid_token_001";

  pool.query = async (sql, params = []) => {
    const q = String(sql).replace(/\s+/g, " ").trim();
    if (q.includes("FROM public.web_chat_sessions") && q.includes("token_hash")) {
      return params[0] === hashToken(webSid)
        ? {
            rowCount: 1,
            rows: [{
              session_id: "eeeeeeee-0000-4000-8000-000000000001",
              user_id: aliceId,
              phone_device_id: "dddddddd-0000-4000-8000-000000000001",
              browser_label: "Chrome",
              expires_at: new Date(Date.now() + 3600_000).toISOString(),
              last_active_at: new Date().toISOString(),
            }],
          }
        : { rowCount: 0, rows: [] };
    }
    queries.push(q);
    if (q.includes("FROM public.chat_conversations c")) {
      return {
        rowCount: 1,
        rows: [{
          id: convId,
          is_secret_mode: false,
          secret_session_id: null,
          secret_mode_updated_at: new Date().toISOString(),
          secret_mode_by: null,
          peer_id: bobId,
          peer_last_seen: new Date().toISOString(),
          peer_name: "Bob",
          peer_avatar_url: null,
        }],
      };
    }
    if (q.includes("FROM public.chat_conversations WHERE id = $1")) {
      return {
        rowCount: 1,
        rows: [{ id: convId, user1_id: aliceId, user2_id: bobId, is_secret_mode: false, secret_session_id: null }],
      };
    }
    if (q.includes("FROM public.chat_messages m")) {
      return {
        rowCount: 1,
        rows: [{
          id: "11111111-1111-4111-8111-111111111111",
          conversation_id: convId,
          sender_id: bobId,
          receiver_id: aliceId,
          message_text: "already read",
          status: "read",
          created_at: new Date().toISOString(),
        }],
      };
    }
    if (q.includes("WITH del_logs AS")) {
      return { rowCount: 1, rows: [{ id: aliceId }] };
    }
    if (q.includes("FROM public.chat_users WHERE id = $1")) {
      return { rowCount: 1, rows: [{ id: bobId, last_seen: new Date().toISOString(), name: "Bob" }] };
    }
    return { rowCount: 0, rows: [] };
  };

  const { server, baseUrl } = await startTestServer();
  try {
    // Idle /poll must run 0 mark-read UPDATEs and merge conv + peer into 1 query
    queries.length = 0;
    const pollRes = await fetch(
      `${baseUrl}/api/chat/poll?userId=${aliceId}&conversationId=${convId}`,
      { headers: { Cookie: `quacky_web_sid=${webSid}` } }
    );
    assert.equal(pollRes.status, 200);
    const pollData = await pollRes.json();
    assert.equal(pollData.peer_status.name, "Bob");
    assert.equal(
      queries.some((q) => q.startsWith("UPDATE public.chat_messages")),
      false,
      "Idle /poll should not execute UPDATE public.chat_messages"
    );
    const convQueries = queries.filter((q) => q.includes("FROM public.chat_conversations"));
    assert.equal(convQueries.length, 1, "Expected merged conversation_mode + peer_status query");

    // GET /messages with all messages already 'read' skips UPDATE mark-read write
    queries.length = 0;
    const msgRes = await fetch(
      `${baseUrl}/api/chat/messages?userId=${aliceId}&conversationId=${convId}`,
      { headers: { Cookie: `quacky_web_sid=${webSid}` } }
    );
    assert.equal(msgRes.status, 200);
    assert.equal(
      queries.some((q) => q.startsWith("UPDATE public.chat_messages")),
      false,
      "Already-read /messages response should skip UPDATE public.chat_messages"
    );

    // RequestContext registers async promises via cfCtx.waitUntil
    const registered = [];
    const fakeCtx = { waitUntil: (p) => registered.push(p) };
    runWithRequestContext(fakeCtx, () => {
      waitUntil(Promise.resolve("bg-task"));
    });
    assert.equal(registered.length, 1);

    // Admin atomic CTE delete + bounded roster + devices pagination
    const adminToken = createAdminToken("perf-admin");
    queries.length = 0;
    const delDevRes = await fetch(`${baseUrl}/api/admin/devices/${aliceId}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${adminToken}` },
    });
    assert.equal(delDevRes.status, 200);
    assert.ok(queries.some((q) => q.includes("WITH del_logs AS")), "Expected atomic CTE device deletion");

    const rosterRes = await fetch(`${baseUrl}/api/admin/chats/devices-roster`, {
      headers: { Authorization: `Bearer ${adminToken}` },
    });
    assert.equal(rosterRes.status, 200);
    const rosterJson = await rosterRes.json();
    assert.equal(rosterJson.limit, 100);

    // B2 getStorageStats caches repeated reads within 60s TTL (and mocks fetch to verify single scan)
    const origFetch = global.fetch;
    const origEnv = { ...process.env };
    let fetchCalls = 0;
    process.env.B2_KEY_ID = "test-key";
    process.env.B2_APPLICATION_KEY = "test-app-secret";
    process.env.B2_BUCKET_NAME = "test-bucket";
    process.env.B2_ENDPOINT = "https://s3.us-west-000.backblazeb2.com";
    b2Storage.invalidateStorageStatsCache();
    global.fetch = async (url, opts) => {
      if (String(url).includes("backblazeb2.com")) {
        fetchCalls++;
        return new Response(
          `<?xml version="1.0" encoding="UTF-8"?><ListBucketResult><IsTruncated>false</IsTruncated><Contents><Key>avatars/a.png</Key><Size>123</Size><LastModified>2026-12-29T00:00:00.000Z</LastModified></Contents></ListBucketResult>`,
          { status: 200, headers: { "Content-Type": "application/xml" } }
        );
      }
      return origFetch(url, opts);
    };
    try {
      const s1 = await b2Storage.getStorageStats();
      const s2 = await b2Storage.getStorageStats();
      assert.equal(s1.totalObjects, 1);
      assert.equal(s2.totalObjects, 1);
      assert.equal(fetchCalls, 1, "Second getStorageStats() call should hit 60s memory cache");

      const s3 = await b2Storage.getStorageStats({ forceRefresh: true });
      assert.equal(s3.totalObjects, 1);
      assert.equal(fetchCalls, 2, "forceRefresh should bypass B2 stats cache");
    } finally {
      global.fetch = origFetch;
      process.env = origEnv;
      b2Storage.invalidateStorageStatsCache();
    }
  } finally {
    pool.query = origQuery;
    await new Promise((r) => server.close(r));
  }
});

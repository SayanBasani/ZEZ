const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");
const crypto = require("node:crypto");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const app = require("../src/server");
const { pool, isUuid, isPositiveBigInt } = require("../src/db");
const { createAdminToken } = require("../src/middleware/adminAuth");
const { hashToken } = require("../src/middleware/webSessionAuth");
const { globalApiRateLimiter } = require("../src/middleware/security");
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

test("DB ID type validators handle UUIDs and BIGINTs accurately", () => {
  assert.equal(isUuid("11111111-1111-4111-8111-111111111111"), true);
  assert.equal(isUuid("not-a-uuid"), false);
  assert.equal(isUuid("12345"), false);

  assert.equal(isPositiveBigInt("1"), true);
  assert.equal(isPositiveBigInt("9876543210123"), true);
  assert.equal(isPositiveBigInt("0"), false);
  assert.equal(isPositiveBigInt("-5"), false);
  assert.equal(isPositiveBigInt("11111111-1111-4111-8111-111111111111"), false);
});

test("globalApiRateLimiter exempts static/UI routes and supports high-rate /api/call relay polling", () => {
  const mkRes = () => {
    const state = { statusCode: 200, body: null };
    return {
      state,
      status(code) {
        state.statusCode = code;
        return this;
      },
      json(payload) {
        state.body = payload;
        return this;
      },
    };
  };

  // 1. Static / Web UI / health routes must stay exempt even beyond 350 requests
  for (let i = 0; i < 350; i++) {
    let nextCalled = false;
    const res = mkRes();
    globalApiRateLimiter(
      { path: i % 2 === 0 ? "/chat/assets/index.js" : "/health", ip: "198.51.100.10", headers: {} },
      res,
      () => { nextCalled = true; }
    );
    assert.equal(nextCalled, true);
    assert.equal(res.state.statusCode, 200);
  }

  // 2. HTTP call relay routes allow > 300 req/min without consuming general API quota
  for (let i = 0; i < 400; i++) {
    let nextCalled = false;
    const res = mkRes();
    globalApiRateLimiter(
      { path: "/api/call/audio", ip: "198.51.100.11", headers: {} },
      res,
      () => { nextCalled = true; }
    );
    assert.equal(nextCalled, true);
    assert.equal(res.state.statusCode, 200);
  }

  // Same IP should still have full 300 req/min budget on regular /api routes
  for (let i = 0; i < 300; i++) {
    let nextCalled = false;
    const res = mkRes();
    globalApiRateLimiter(
      { path: "/api/chat/conversations", ip: "198.51.100.11", headers: {} },
      res,
      () => { nextCalled = true; }
    );
    assert.equal(nextCalled, true);
    assert.equal(res.state.statusCode, 200);
  }

  // 301st normal API request from same IP must return 429
  let blockedNext = false;
  const blockedRes = mkRes();
  globalApiRateLimiter(
    { path: "/api/chat/conversations", ip: "198.51.100.11", headers: {} },
    blockedRes,
    () => { blockedNext = true; }
  );
  assert.equal(blockedNext, false);
  assert.equal(blockedRes.state.statusCode, 429);
  assert.equal(blockedRes.state.body?.code, "RATE_LIMIT_EXCEEDED");
});

test("Phase 19 security & schema fixes: chat/register auth, avatar url, typing fallback, UUID calls, download/latest", async () => {
  const origQuery = pool.query.bind(pool);
  const origGetB2Config = b2Storage.getB2Config;
  b2Storage.getB2Config = () => ({ isConfigured: false, bucketName: "" });
  const queries = [];

  const phoneToken = "p19_fix_phone_token_001";
  const deviceId = "aaaaaaaa-0000-4000-8000-000000000001";
  const aliceId = "bbbbbbbb-0000-4000-8000-000000000001";
  const bobId = "bbbbbbbb-0000-4000-8000-000000000002";
  const convId = "cccccccc-0000-4000-8000-000000000001";
  const callUuid1 = "dddddddd-0000-4000-8000-000000000001";
  const callUuid2 = "dddddddd-0000-4000-8000-000000000002";
  const webSid = "p19_web_sid_token_001";

  pool.query = async (sql, params = []) => {
    const q = String(sql).replace(/\s+/g, " ").trim();
    queries.push({ q, params });

    if (q.includes("information_schema.columns") && q.includes("call_logs")) {
      return { rowCount: 1, rows: [{ data_type: "uuid" }] };
    }
    if (q.includes("FROM public.devices") && q.includes("token_hash")) {
      if (params[0] === hashToken(phoneToken)) {
        return { rowCount: 1, rows: [{ id: deviceId }] };
      }
      return { rowCount: 0, rows: [] };
    }
    if (q.includes("FROM public.web_chat_sessions") && q.includes("token_hash")) {
      if (params[0] === hashToken(webSid)) {
        return {
          rowCount: 1,
          rows: [{
            session_id: "eeeeeeee-0000-4000-8000-000000000001",
            id: "eeeeeeee-0000-4000-8000-000000000001",
            user_id: aliceId,
            phone_device_id: deviceId,
            browser_label: "Chrome",
            expires_at: new Date(Date.now() + 3600_000).toISOString(),
            revoked_at: null,
          }],
        };
      }
      return { rowCount: 0, rows: [] };
    }
    if (q.startsWith("UPDATE public.web_chat_sessions SET last_active_at")) {
      return { rowCount: 1, rows: [] };
    }
    if (q.startsWith("SELECT id FROM public.chat_users WHERE device_id = $1")) {
      return params[0] === deviceId ? { rowCount: 1, rows: [{ id: aliceId }] } : { rowCount: 0, rows: [] };
    }
    if (q.includes("chat_users")) {
      return {
        rowCount: 1,
        rows: [{
          id: aliceId,
          phone_number: "+15550001919",
          name: "Alice Fixpack",
          device_id: deviceId,
          avatar_url: null,
        }],
      };
    }
    if (q.includes("FROM public.chat_conversations")) {
      return {
        rowCount: 1,
        rows: [{ id: convId, user1_id: aliceId, user2_id: bobId }],
      };
    }
    if (q.includes("FROM public.call_logs") && !q.includes("ORDER BY") && params.includes(callUuid1)) {
      return {
        rowCount: 1,
        rows: [{
          id: callUuid1,
          device_id: deviceId,
          phone_number: "+15551234567",
          call_type: "incoming",
          duration_seconds: 42,
          call_timestamp: new Date().toISOString(),
        }],
      };
    }
    if (q.includes("FROM public.call_logs") && q.includes("ORDER BY call_timestamp DESC")) {
      return { rowCount: 0, rows: [] };
    }
    if (q.startsWith("DELETE FROM public.call_logs WHERE id = $1::uuid")) {
      return { rowCount: 1, rows: [{ id: params[0] }] };
    }
    if (q.startsWith("DELETE FROM public.call_logs WHERE id = ANY($1::uuid[])")) {
      return { rowCount: Array.isArray(params[0]) ? params[0].length : 0, rows: [] };
    }
    if (q.includes("FROM public.app_releases")) {
      return { rowCount: 0, rows: [] };
    }
    return { rowCount: 0, rows: [] };
  };

  const { server, baseUrl } = await startTestServer();
  const createdAvatarPaths = [];

  try {
    // 1. Unauthenticated POST /api/chat/register must fail with 401
    const unauthReg = await fetch(`${baseUrl}/api/chat/register`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ phone_number: "+15550001919", name: "Attacker" }),
    });
    assert.equal(unauthReg.status, 401);

    // 2. Authenticated POST /api/chat/register succeeds and uses req.deviceId
    const authReg = await fetch(`${baseUrl}/api/chat/register`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${phoneToken}`,
      },
      body: JSON.stringify({
        phone_number: "+15550001919",
        name: "Alice Fixpack",
        device_id: "99999999-9999-4999-8999-999999999999",
      }),
    });
    assert.equal(authReg.status, 200);
    const regData = await authReg.json();
    assert.equal(regData.success, true);
    const regUser = regData.user || regData;
    assert.equal(regUser.device_id, deviceId);
    assert.equal(
      queries.some((x) => x.q.includes("UPDATE public.chat_users") && x.params.includes("99999999-9999-4999-8999-999999999999")),
      false,
      "Spoofed body device_id must never be written to chat_users"
    );

    // 3. POST /api/chat/typing handles cache miss via chat_conversations DB lookup and conversation_id fallback
    const typingRes = await fetch(`${baseUrl}/api/chat/typing`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${phoneToken}`,
      },
      body: JSON.stringify({ userId: aliceId, conversation_id: convId }),
    });
    assert.equal(typingRes.status, 200);
    const typingJson = await typingRes.json();
    assert.equal(typingJson.success, true);
    assert.ok(
      queries.some((x) => x.q.includes("FROM public.chat_conversations") && x.params.includes(convId)),
      "Expected typing route to look up participants in chat_conversations on cache miss"
    );

    // 4. POST /api/chat/upload-avatar returns both url and avatar_url
    const pngBytes = Buffer.from(
      "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
      "base64"
    );
    const fd = new FormData();
    fd.append("avatar", new Blob([pngBytes], { type: "image/png" }), "avatar.png");
    const uploadRes = await fetch(`${baseUrl}/api/chat/upload-avatar`, {
      method: "POST",
      headers: { Cookie: `quacky_web_sid=${webSid}` },
      body: fd,
    });
    assert.equal(uploadRes.status, 200);
    const uploadData = await uploadRes.json();
    assert.equal(uploadData.success, true);
    assert.ok(uploadData.avatar_url && uploadData.url, "Expected both avatar_url and url in upload response");
    assert.equal(uploadData.avatar_url, uploadData.url);
    if (uploadData.url.startsWith("/uploads/avatars/")) {
      createdAvatarPaths.push(path.join(__dirname, "..", "src", "public", uploadData.url));
    }

    // 5. UUID support across callRead & admin call deletion
    const adminToken = createAdminToken("test-admin");
    const callReadOne = await fetch(`${baseUrl}/api/calls/read/${callUuid1}`, {
      headers: { Authorization: `Bearer ${phoneToken}` },
    });
    const callReadOneBody = await callReadOne.text();
    assert.equal(callReadOne.status, 200, `GET /api/calls/read/:id failed (${callReadOne.status}): ${callReadOneBody} | queries=${JSON.stringify(queries.slice(-5))}`);

    const callCursor = await fetch(`${baseUrl}/api/calls/read?beforeId=${callUuid1}`, {
      headers: { Authorization: `Bearer ${phoneToken}` },
    });
    assert.equal(callCursor.status, 200);

    const delSingle = await fetch(`${baseUrl}/api/admin/calls/${callUuid1}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${adminToken}` },
    });
    assert.equal(delSingle.status, 200);

    const delBatch = await fetch(`${baseUrl}/api/admin/calls/batch-delete`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${adminToken}`,
      },
      body: JSON.stringify({ callIds: [callUuid1, callUuid2] }),
    });
    assert.equal(delBatch.status, 200);
    const delBatchData = await delBatch.json();
    assert.equal(delBatchData.deletedCount, 2);

    // 6. GET /api/app/download/latest must NOT return 400 Invalid release ID
    const dlRes = await fetch(`${baseUrl}/api/app/download/latest?appId=quacky`);
    assert.notEqual(dlRes.status, 400);
    assert.ok(
      queries.some((x) => x.q.includes("FROM public.app_releases") && x.params.includes("quacky")),
      "Expected /api/app/download/latest to query app_releases for quacky"
    );
  } finally {
    pool.query = origQuery;
    b2Storage.getB2Config = origGetB2Config;
    for (const p of createdAvatarPaths) {
      try { if (fs.existsSync(p)) fs.unlinkSync(p); } catch (_) {}
    }
    await new Promise((resolve) => server.close(resolve));
  }
});

test("Static HTML & built Web Chat bundle integrity checks", () => {
  const homeHtml = fs.readFileSync(path.join(__dirname, "..", "src", "public", "home", "index.html"), "utf8");
  assert.equal(homeHtml.includes('href="/api/app/download/latest"'), false);
  assert.equal(homeHtml.includes('href="/downloads/app-release-latest.apk"'), true);

  const adminHtml = fs.readFileSync(path.join(__dirname, "..", "src", "public", "admin", "index.html"), "utf8");
  const fullCsvListeners = adminHtml.match(/getElementById\('btnExportFullCallsCsv'\)/g) || [];
  assert.equal(fullCsvListeners.length, 1, "Expected single btnExportFullCallsCsv listener");
  assert.equal(adminHtml.includes("body: JSON.stringify({ objectKey, expiresInSeconds: 3600 })"), true);
  assert.equal(adminHtml.includes("body: JSON.stringify({ objectKey })"), true);

  // Verify every inline <script> block in admin/index.html parses without syntax errors
  const scriptMatches = [...adminHtml.matchAll(/<script\b[^>]*>([\s\S]*?)<\/script>/gi)];
  assert.ok(scriptMatches.length > 0);
  for (const m of scriptMatches) {
    if (m[1].trim()) {
      new vm.Script(m[1]);
    }
  }

  const chatIndex = path.join(__dirname, "..", "src", "public", "chat", "index.html");
  assert.equal(fs.existsSync(chatIndex), true, "Built /chat/index.html should exist");
});

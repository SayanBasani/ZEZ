const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");

const app = require("../src/server");
const { pool } = require("../src/db");
const realtimeEvents = require("../src/services/realtimeEvents");
const {
  invalidateRoutingCache,
  getRoutingSnapshot,
  computeRelaySignature,
  dispatchRealtimeEvent,
} = require("../src/services/routingService");

function startTestServer() {
  return new Promise((resolve) => {
    const srv = http.createServer(app);
    srv.listen(0, "127.0.0.1", () => {
      const addr = srv.address();
      resolve({ server: srv, baseUrl: `http://127.0.0.1:${addr.port}` });
    });
  });
}

test("Phase 29: GET /api/app/routes returns shared DB routes with primary and WS flags", async () => {
  const origQuery = pool.query.bind(pool);
  invalidateRoutingCache();
  pool.query = async (sql) => {
    const q = String(sql).replace(/\s+/g, " ").trim();
    if (q.includes("FROM public.backend_routes")) {
      return {
        rowCount: 2,
        rows: [
          {
            id: 1,
            url: "https://zez-backend.sayanbasani1.workers.dev",
            label: "Cloudflare Edge Worker",
            supports_ws: false,
            is_active: true,
            is_primary: true,
            priority: 10,
            updated_at: "2026-12-29T15:00:00.000Z",
          },
          {
            id: 2,
            url: "https://zez-chat-backend.onrender.com",
            label: "Render Primary",
            supports_ws: true,
            is_active: true,
            is_primary: false,
            priority: 20,
            updated_at: "2026-12-29T15:00:00.000Z",
          },
        ],
      };
    }
    return { rowCount: 0, rows: [] };
  };

  const { server, baseUrl } = await startTestServer();
  try {
    const res = await fetch(`${baseUrl}/api/app/routes`);
    assert.equal(res.status, 200);
    const json = await res.json();
    assert.equal(json.success, true);
    assert.equal(json.activeBackendUrl, "https://zez-backend.sayanbasani1.workers.dev");
    assert.equal(json.activeWsUrl, "https://zez-chat-backend.onrender.com");
    assert.equal(json.routes.length, 2);
  } finally {
    pool.query = origQuery;
    invalidateRoutingCache();
    server.close();
  }
});

test("Phase 29: POST /api/internal/realtime-relay rejects invalid HMAC and dispatches valid relay events", async () => {
  const prevSecret = process.env.ADMIN_SESSION_SECRET;
  process.env.ADMIN_SESSION_SECRET = "phase29_test_shared_secret_value_12345";
  const { server, baseUrl } = await startTestServer();
  try {
    // 1. Unauthenticated / invalid signature rejected
    const badRes = await fetch(`${baseUrl}/api/internal/realtime-relay`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ eventName: "message:u1", payload: { id: "m1" } }),
    });
    assert.equal(badRes.status, 401);

    // 2. Valid HMAC signature wakes realtimeEvents listener immediately
    let received = null;
    const listener = (payload) => { received = payload; };
    realtimeEvents.once("message:u-relay", listener);

    const rawBody = JSON.stringify({ eventName: "message:u-relay", payload: { id: "m-relay-1" } });
    const ts = String(Date.now());
    const sig = computeRelaySignature(ts, rawBody);
    assert.ok(sig && sig.length === 64);

    const okRes = await fetch(`${baseUrl}/api/internal/realtime-relay`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Zez-Relay-Ts": ts,
        "X-Zez-Relay-Sig": sig,
      },
      body: rawBody,
    });
    assert.equal(okRes.status, 200);
    assert.deepEqual(received, { id: "m-relay-1" });
  } finally {
    process.env.ADMIN_SESSION_SECRET = prevSecret;
    server.close();
  }
});

test("Phase 29: GET /api/chat/pulse returns 3-in-1 status flags and active backend routing", async () => {
  const origQuery = pool.query.bind(pool);
  invalidateRoutingCache();
  pool.query = async (sql) => {
    const q = String(sql).replace(/\s+/g, " ").trim();
    if (q.includes("FROM public.devices")) {
      return { rowCount: 1, rows: [{ id: "dev-1" }] };
    }
    if (q.includes("FROM public.chat_users WHERE device_id")) {
      return { rowCount: 1, rows: [{ id: "user-1" }] };
    }
    if (q.includes("FROM public.chat_messages")) {
      return { rowCount: 1, rows: [{ "?column?": 1 }] };
    }
    if (q.includes("FROM public.active_calls")) {
      return { rowCount: 1, rows: [{ id: "call-99" }] };
    }
    if (q.includes("FROM public.device_alarms")) {
      return { rowCount: 1, rows: [{ cnt: 2, max_ts: 1798560000 }] };
    }
    if (q.includes("FROM public.backend_routes")) {
      return {
        rowCount: 1,
        rows: [
          {
            id: 10,
            url: "https://zez-chat-backend.onrender.com",
            label: "Render Primary",
            supports_ws: true,
            is_active: true,
            is_primary: true,
            priority: 10,
            updated_at: "2026-12-29T15:30:00.000Z",
          },
        ],
      };
    }
    return { rowCount: 0, rows: [] };
  };

  const { server, baseUrl } = await startTestServer();
  try {
    const unauth = await fetch(`${baseUrl}/api/chat/pulse?userId=user-1`);
    assert.equal(unauth.status, 401);

    const res = await fetch(`${baseUrl}/api/chat/pulse?userId=user-1`, {
      headers: { Authorization: "Bearer test-device-token" },
    });
    assert.equal(res.status, 200);
    const json = await res.json();
    assert.equal(json.success, true);
    assert.equal(json.hasNewMessages, true);
    assert.equal(json.hasIncomingCall, true);
    assert.equal(json.incomingCallId, "call-99");
    assert.equal(json.alarmsVersion, "2:1798560000");
    assert.equal(json.routing.activeBackendUrl, "https://zez-chat-backend.onrender.com");
    assert.equal(json.routing.activeWsUrl, "https://zez-chat-backend.onrender.com");
  } finally {
    pool.query = origQuery;
    invalidateRoutingCache();
    server.close();
  }
});

test("Phase 29: dispatchRealtimeEvent relays cross-host without looping back to source origin", async () => {
  const prevSecret = process.env.ADMIN_SESSION_SECRET;
  process.env.ADMIN_SESSION_SECRET = "phase29_cross_host_test_secret_12345";
  const origQuery = pool.query.bind(pool);
  const { server, baseUrl } = await startTestServer();

  invalidateRoutingCache();
  pool.query = async (sql) => {
    const q = String(sql).replace(/\s+/g, " ").trim();
    if (q.includes("FROM public.backend_routes")) {
      return {
        rowCount: 2,
        rows: [
          {
            id: 1,
            url: "https://zez-backend.sayanbasani1.workers.dev",
            label: "Cloudflare Edge",
            supports_ws: false,
            is_active: true,
            is_primary: true,
            priority: 10,
          },
          {
            id: 2,
            url: baseUrl,
            label: "Local WS Host",
            supports_ws: true,
            is_active: true,
            is_primary: false,
            priority: 20,
          },
        ],
      };
    }
    return { rowCount: 0, rows: [] };
  };

  try {
    await getRoutingSnapshot({ forceRefresh: true });
    const receivedPromise = new Promise((resolve) => {
      let count = 0;
      realtimeEvents.on("message:u-cross", (p) => {
        count++;
        if (count === 2) resolve({ count, payload: p });
      });
    });

    dispatchRealtimeEvent("message:u-cross", { id: "cross-1" }, {
      headers: { host: "zez-backend.sayanbasani1.workers.dev", "x-forwarded-proto": "https" },
      get: () => "zez-backend.sayanbasani1.workers.dev",
    });

    const outcome = await Promise.race([
      receivedPromise,
      new Promise((_, rej) => setTimeout(() => rej(new Error("Timed out waiting for cross-host relay")), 3000)),
    ]);
    assert.equal(outcome.count, 2);
    assert.deepEqual(outcome.payload, { id: "cross-1" });
  } finally {
    realtimeEvents.removeAllListeners("message:u-cross");
    pool.query = origQuery;
    invalidateRoutingCache();
    process.env.ADMIN_SESSION_SECRET = prevSecret;
    server.close();
  }
});

const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");
const net = require("node:net");
const crypto = require("node:crypto");

// Ensure DATABASE_URL exists for isolated unit tests before requiring db/server
if (!process.env.DATABASE_URL) {
  process.env.DATABASE_URL = "postgresql://test:test@127.0.0.1:5432/testdb?sslmode=verify-full";
}

const { redactSensitiveText, validateRuntimeConfig } = require("../src/config/runtimeConfig");
const { attachRealtimeWebSockets, closeRealtimeWebSockets, _internals } = require("../src/services/callRelayWs");
const { startLifecycleCleanupScheduler, stopLifecycleCleanupScheduler } = require("../src/services/gameLifecycle");
const db = require("../src/db");
const app = require("../src/server");

test("Phase 20: validateRuntimeConfig rejects missing DATABASE_URL and weak production secrets", () => {
  const missingDb = validateRuntimeConfig({ NODE_ENV: "development" });
  assert.equal(missingDb.ok, false);
  assert.ok(missingDb.errors.some((e) => e.includes("DATABASE_URL")));

  const devOk = validateRuntimeConfig({ NODE_ENV: "development", DATABASE_URL: "postgresql://u:p@h/db" });
  assert.equal(devOk.ok, true);

  const prodMissingSecret = validateRuntimeConfig({
    NODE_ENV: "production",
    DATABASE_URL: "postgresql://u:p@h/db",
    ADMIN_SESSION_SECRET: "short",
  });
  assert.equal(prodMissingSecret.ok, false);
  assert.ok(prodMissingSecret.errors.some((e) => e.includes("ADMIN_SESSION_SECRET")));

  const prodOk = validateRuntimeConfig({
    NODE_ENV: "production",
    DATABASE_URL: "postgresql://u:p@h/db",
    ADMIN_SESSION_SECRET: "a-very-strong-production-secret-32chars",
    CORS_ALLOWED_ORIGINS: "https://admin.example.com",
  });
  assert.equal(prodOk.ok, true);
  assert.equal(prodOk.warnings.length, 0);
});

test("Phase 20: redactSensitiveText strips Bearer tokens, DB URL passwords, and secret assignments", () => {
  const raw = "Failed connecting postgresql://neon_user:superSecretPass@ep-host/neondb with Authorization: Bearer abc.def.ghi and token=tok_12345";
  const clean = redactSensitiveText(raw);
  assert.equal(clean.includes("superSecretPass"), false);
  assert.equal(clean.includes("abc.def.ghi"), false);
  assert.equal(clean.includes("tok_12345"), false);
  assert.ok(clean.includes("[REDACTED]"));
});

test("Phase 20 (mocked DB): /health stays 200 for liveness while /ready returns 503 when DB is unavailable", async () => {
  const originalQuery = db.pool.query.bind(db.pool);
  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const { port } = server.address();
  const base = `http://127.0.0.1:${port}`;

  try {
    db.pool.query = async (sql) => {
      if (String(sql).trim() === "SELECT 1") return { rows: [{ "?column?": 1 }] };
      return originalQuery(sql);
    };
    const healthOk = await fetch(`${base}/health`);
    assert.equal(healthOk.status, 200);
    const readyOk = await fetch(`${base}/ready`);
    assert.equal(readyOk.status, 200);
    const readyOkJson = await readyOk.json();
    assert.equal(readyOkJson.database, "connected");

    // Simulate DB outage
    db.pool.query = async () => {
      throw new Error("Simulated Neon outage postgresql://user:secret@host/db");
    };
    const healthDuringOutage = await fetch(`${base}/health`);
    assert.equal(healthDuringOutage.status, 200);
    const readyDuringOutage = await fetch(`${base}/ready`);
    assert.equal(readyDuringOutage.status, 503);
    const readyOutageJson = await readyDuringOutage.json();
    assert.equal(readyOutageJson.database, "unavailable");

    const readyAlias = await fetch(`${base}/health/ready`);
    assert.equal(readyAlias.status, 503);
  } finally {
    db.pool.query = originalQuery;
    await new Promise((r) => server.close(r));
  }
});

test("Phase 20 (mocked auth): WebSocket route registration, /ws/notify connection, and graceful closeRealtimeWebSockets", async () => {
  const server = http.createServer((_req, res) => {
    res.writeHead(200);
    res.end("ok");
  });

  attachRealtimeWebSockets(server, {
    authenticateUpgrade: async () => ({ ok: true, userId: "p20-user-1" }),
    authorizeCallParticipant: async () => ({ ok: true }),
  });

  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const { port } = server.address();

  const rawUpgrade = (reqPath) =>
    new Promise((resolve, reject) => {
      const sock = net.createConnection({ host: "127.0.0.1", port }, () => {
        const key = crypto.randomBytes(16).toString("base64");
        sock.write(
          `GET ${reqPath} HTTP/1.1\r\n` +
          `Host: 127.0.0.1:${port}\r\n` +
          `Upgrade: websocket\r\n` +
          `Connection: Upgrade\r\n` +
          `Sec-WebSocket-Key: ${key}\r\n` +
          `Sec-WebSocket-Version: 13\r\n\r\n`
        );
      });
      sock.once("data", (buf) => resolve({ sock, head: buf.toString("utf8") }));
      sock.once("error", reject);
    });

  let notifySock = null;
  try {
    const unknownRes = await rawUpgrade("/ws/unknown");
    assert.ok(unknownRes.head.startsWith("HTTP/1.1 404"));
    unknownRes.sock.destroy();

    const notifyRes = await rawUpgrade("/ws/notify");
    notifySock = notifyRes.sock;
    assert.ok(notifyRes.head.startsWith("HTTP/1.1 101 Switching Protocols"));
    assert.equal(_internals.notifySubscribers.get("p20-user-1")?.size, 1);

    const closedPromise = new Promise((resolve) => {
      notifySock.once("close", resolve);
      notifySock.once("end", resolve);
    });
    closeRealtimeWebSockets();
    await Promise.race([
      closedPromise,
      new Promise((r) => setTimeout(r, 1500)),
    ]);

    assert.equal(_internals.notifySubscribers.size, 0);
    assert.equal(_internals.callRooms.size, 0);
  } finally {
    if (notifySock && !notifySock.destroyed) notifySock.destroy();
    await new Promise((r) => server.close(r));
  }
});

test("Phase 20: startLifecycleCleanupScheduler and stopLifecycleCleanupScheduler manage timer idempotently", () => {
  const noopPool = { query: async () => ({ rowCount: 0 }) };
  startLifecycleCleanupScheduler(noopPool, 60_000);
  startLifecycleCleanupScheduler(noopPool, 60_000);
  stopLifecycleCleanupScheduler();
  stopLifecycleCleanupScheduler();
});

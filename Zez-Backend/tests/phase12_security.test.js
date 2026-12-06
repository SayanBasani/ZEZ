const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");
const express = require("express");
const { createAdminToken, adminAuth } = require("../src/middleware/adminAuth");
const { sanitizeKey } = require("../src/services/b2StorageService");
const { adminLoginRateLimiter, sanitizePrototypePollution } = require("../src/middleware/security");
const storageRouter = require("../src/routes/storage");
const musicRouter = require("../src/routes/music");

async function withServer(app, fn) {
  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  try {
    const addr = server.address();
    return await fn(`http://127.0.0.1:${addr.port}`);
  } finally {
    await new Promise((r) => server.close(r));
  }
}

test("adminAuth rejects query-string tokens and requires Bearer header", async () => {
  const token = createAdminToken("admin");
  const app = express();
  app.get("/protected", adminAuth, (req, res) => res.json({ ok: true, user: req.admin.username }));

  await withServer(app, async (base) => {
    const queryRes = await fetch(`${base}/protected?token=${encodeURIComponent(token)}`);
    assert.equal(queryRes.status, 401);

    const headerRes = await fetch(`${base}/protected`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(headerRes.status, 200);
    const data = await headerRes.json();
    assert.equal(data.ok, true);
  });
});

test("storage routes reject unauthenticated upload, presign, and delete", async () => {
  const app = express();
  app.use(express.json());
  app.use("/api/storage", storageRouter);

  await withServer(app, async (base) => {
    const delRes = await fetch(`${base}/api/storage/file/avatars/test.png`, { method: "DELETE" });
    assert.equal(delRes.status, 401);

    const upRes = await fetch(`${base}/api/storage/upload`, { method: "POST" });
    assert.equal(upRes.status, 401);

    const preRes = await fetch(`${base}/api/storage/presigned-upload`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ fileName: "a.png", mimeType: "image/png" }),
    });
    assert.equal(preRes.status, 401);
  });
});

test("b2StorageService.sanitizeKey blocks path traversal and null bytes", () => {
  assert.throws(() => sanitizeKey("../etc/passwd"));
  assert.throws(() => sanitizeKey("avatars/../../secret"));
  assert.throws(() => sanitizeKey("avatars/test\0.png"));
  assert.equal(sanitizeKey("avatars/user-1.png"), "avatars/user-1.png");
});

test("music routes reject malformed videoId payloads", async () => {
  const app = express();
  app.use("/api/music", musicRouter);

  await withServer(app, async (base) => {
    for (const bad of ["../etc", "abc", "12345678901;rm", "https://evil.com"]) {
      const r1 = await fetch(`${base}/api/music/resolve?videoId=${encodeURIComponent(bad)}`);
      assert.equal(r1.status, 400);
      const r2 = await fetch(`${base}/api/music/stream?videoId=${encodeURIComponent(bad)}`);
      assert.equal(r2.status, 400);
      const r3 = await fetch(`${base}/api/music/download?videoId=${encodeURIComponent(bad)}`);
      assert.equal(r3.status, 400);
    }
  });
});

test("sanitizePrototypePollution strips __proto__, constructor, prototype keys", () => {
  const app = express();
  app.use(express.json());
  app.use(sanitizePrototypePollution);
  app.post("/echo", (req, res) => res.json({ keys: Object.keys(req.body) }));

  return withServer(app, async (base) => {
    const res = await fetch(`${base}/echo`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: '{"safe":1,"constructor":{"x":1},"prototype":{"y":2}}',
    });
    const data = await res.json();
    assert.deepEqual(data.keys, ["safe"]);
  });
});

test("adminLoginRateLimiter locks out after 5 failed attempts", async () => {
  const app = express();
  app.use(express.json());
  app.post("/login", adminLoginRateLimiter, (_req, res) => {
    res.status(401).json({ success: false, error: "Invalid credentials" });
  });

  await withServer(app, async (base) => {
    for (let i = 0; i < 5; i++) {
      const r = await fetch(`${base}/login`, {
        method: "POST",
        headers: { "content-type": "application/json", "cf-connecting-ip": "198.51.100.42" },
        body: "{}",
      });
      assert.equal(r.status, 401);
    }
    const blocked = await fetch(`${base}/login`, {
      method: "POST",
      headers: { "content-type": "application/json", "cf-connecting-ip": "198.51.100.42" },
      body: "{}",
    });
    assert.equal(blocked.status, 429);
  });
});

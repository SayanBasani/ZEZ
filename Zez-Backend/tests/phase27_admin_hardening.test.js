const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const http = require("node:http");

process.env.DATABASE_URL = process.env.DATABASE_URL || "postgresql://user:pass@localhost:5432/testdb";
process.env.ENCRYPTION_KEY = process.env.ENCRYPTION_KEY || "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
process.env.ADMIN_USERNAME = "admin";
process.env.ADMIN_PASSWORD = "test-admin-password-27";

const { pool, hashPassword } = require("../src/db");
const app = require("../src/server");

test("Phase 27: Modular admin assets, zero inline handlers, lazy Leaflet, SMS card button, and pagination", () => {
  const adminDir = path.join(__dirname, "..", "src", "public", "admin");
  const html = fs.readFileSync(path.join(adminDir, "index.html"), "utf8");
  const css = fs.readFileSync(path.join(adminDir, "admin.css"), "utf8");
  const js = fs.readFileSync(path.join(adminDir, "admin.js"), "utf8");

  assert.ok(html.includes('href="/admin/admin.css"'));
  assert.ok(html.includes('src="/admin/admin.js"'));
  assert.ok(!html.includes("unpkg.com/leaflet"), "Leaflet should be lazy-loaded on Map tab, not eager in index.html");
  assert.ok(js.includes("ensureLeafletLoaded"));
  assert.ok(css.length > 10000);

  // Zero inline event handler attributes in HTML or JS template literals
  const inlinePattern = /\bon(click|change|input|submit|mouseover|mouseout|keydown|keyup)\s*=/i;
  assert.equal(inlinePattern.test(html), false, "index.html must not contain inline event handlers");
  assert.equal(inlinePattern.test(js), false, "admin.js must not contain inline event handlers");

  // Calls 35-vs-100 cap removed & pagination bars exist
  assert.ok(!js.includes("Math.min(currentCallLimit || 35, 35)"));
  assert.ok(html.includes('id="devicesPaginationBar"'));
  assert.ok(html.includes('id="b2PaginationBar"'));
  assert.ok(html.includes('id="sysFilesPaginationBar"'));
  assert.ok(html.includes('id="devSmsPaginationBar"'));
  // Mobile device cards include SMS button
  const smsBtnCount = (js.match(/data-action="open-device-sms"/g) || []).length;
  assert.ok(smsBtnCount >= 2, `Expected SMS button in both table and mobile card views, found ${smsBtnCount}`);
});

test("Phase 27: Tight CSP, HSTS, no X-XSS-Protection, and unified HttpOnly cookie auth + CSRF block", async () => {
  const adminHash = hashPassword("test-admin-password-27");
  const origQuery = pool.query.bind(pool);
  pool.query = async (sql) => {
    const q = String(sql).trim();
    if (q.includes("FROM public.admin_users") && q.includes("LOWER(username)")) {
      return { rowCount: 1, rows: [{ id: 1, username: "admin", password_hash: adminHash }] };
    }
    return { rowCount: 0, rows: [] };
  };

  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const { port } = server.address();
  const baseUrl = `http://127.0.0.1:${port}`;

  try {
    // 1. Security headers on /admin/
    const pageRes = await fetch(`${baseUrl}/admin/`, {
      headers: { "x-forwarded-proto": "https" },
    });
    assert.equal(pageRes.status, 200);
    assert.equal(pageRes.headers.get("x-xss-protection"), null);
    assert.equal(pageRes.headers.get("x-content-type-options"), "nosniff");
    assert.equal(pageRes.headers.get("x-frame-options"), "SAMEORIGIN");
    assert.ok((pageRes.headers.get("strict-transport-security") || "").includes("max-age=31536000"));
    const csp = pageRes.headers.get("content-security-policy") || "";
    assert.ok(csp.includes("script-src 'self' https://unpkg.com"), `Unexpected CSP: ${csp}`);
    assert.ok(!csp.includes("script-src 'self' 'unsafe-inline'"), "script-src must not allow unsafe-inline");

    // 2. Login sets HttpOnly SameSite=Strict cookie
    const loginRes = await fetch(`${baseUrl}/api/admin/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json", "x-forwarded-proto": "https" },
      body: JSON.stringify({ username: "admin", password: "test-admin-password-27" }),
    });
    assert.equal(loginRes.status, 200);
    const setCookie = loginRes.headers.get("set-cookie") || "";
    assert.ok(setCookie.includes("zez_admin_sid="), "Missing zez_admin_sid cookie");
    assert.ok(setCookie.includes("HttpOnly"));
    assert.ok(setCookie.includes("SameSite=Strict"));
    assert.ok(setCookie.includes("Secure"));

    const cookiePair = setCookie.split(";")[0];

    // 3. GET /api/admin/me authenticates via HttpOnly cookie alone
    const meRes = await fetch(`${baseUrl}/api/admin/me`, {
      headers: { Cookie: cookiePair },
    });
    assert.equal(meRes.status, 200);
    const meBody = await meRes.json();
    assert.equal(meBody.success, true);
    assert.equal(meBody.admin.username, "admin");

    // 4. Cross-origin cookie mutation is blocked (CSRF defense)
    const csrfRes = await fetch(`${baseUrl}/api/admin/calls/batch-delete`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Cookie: cookiePair,
        Origin: "https://evil-attacker.invalid",
      },
      body: JSON.stringify({ ids: [] }),
    });
    assert.equal(csrfRes.status, 403);

    // 5. Logout clears cookie
    const logoutRes = await fetch(`${baseUrl}/api/admin/logout`, {
      method: "POST",
      headers: { Cookie: cookiePair },
    });
    assert.equal(logoutRes.status, 200);
    const clearCookie = logoutRes.headers.get("set-cookie") || "";
    assert.ok(clearCookie.includes("Max-Age=0"));
  } finally {
    pool.query = origQuery;
    server.close();
  }
});

const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");

const app = require("../src/server");
const { isOriginAllowed, normalizeOrigin } = require("../src/config/corsConfig");

async function withServer(fn) {
  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const { port } = server.address();
  try {
    await fn(`http://127.0.0.1:${port}`);
  } finally {
    await new Promise((r) => server.close(r));
  }
}

test("normalizeOrigin and isOriginAllowed handle production, Render, localhost, trailing slashes, and malformed origins", () => {
  assert.equal(normalizeOrigin("  HTTPS://Zez-Chat-Backend0-1.OnRender.COM/ "), "https://zez-chat-backend0-1.onrender.com");
  assert.equal(normalizeOrigin("https://evil.example.com/path"), null);
  assert.equal(normalizeOrigin("javascript:alert(1)"), null);
  assert.equal(normalizeOrigin("https://user:pass@zez-chat-backend0-1.onrender.com"), null);

  assert.equal(isOriginAllowed("https://zez-chat-backend0-1.onrender.com", {}), true);
  assert.equal(isOriginAllowed("https://zez-chat-backend.onrender.com/", {}), true);
  assert.equal(isOriginAllowed("https://zez-chat-backend-87vv.onrender.com", {}), true);
  assert.equal(isOriginAllowed("https://zez-backend.sayanbasani1.workers.dev", {}), true);
  assert.equal(isOriginAllowed("https://dynamic-render-preview.onrender.com", {
    RENDER_EXTERNAL_URL: "https://dynamic-render-preview.onrender.com/",
  }), true);
  assert.equal(isOriginAllowed("https://custom.example.com", {
    CORS_ALLOWED_ORIGINS: " https://custom.example.com/ , https://other.example.com ",
  }), true);
  assert.equal(isOriginAllowed("http://localhost:5173", {}), true);
  assert.equal(isOriginAllowed("http://127.0.0.1:3000", {}), true);
  assert.equal(isOriginAllowed("", {}), true);
  assert.equal(isOriginAllowed(undefined, {}), true);

  assert.equal(isOriginAllowed("https://evil.example.com", {}), false);
  assert.equal(isOriginAllowed("null", {}), false);
  assert.equal(isOriginAllowed("not-a-valid-url", {}), false);
});

test("HTTP CORS allows Render & Cloudflare origins, handles OPTIONS preflight, and rejects unauthorized origins", async () => {
  await withServer(async (baseUrl) => {
    const originsToAllow = [
      "https://zez-chat-backend0-1.onrender.com",
      "https://zez-chat-backend.onrender.com",
      "https://zez-chat-backend-87vv.onrender.com",
      "https://zez-backend.sayanbasani1.workers.dev",
      "http://localhost:5173",
    ];

    for (const origin of originsToAllow) {
      const res = await fetch(`${baseUrl}/health`, { headers: { Origin: origin } });
      assert.equal(res.status, 200);
      assert.equal(res.headers.get("access-control-allow-origin"), origin);
      assert.equal(res.headers.get("access-control-allow-credentials"), "true");
    }

    // OPTIONS preflight on /api/admin/login from Render origin
    const preflight = await fetch(`${baseUrl}/api/admin/login`, {
      method: "OPTIONS",
      headers: {
        Origin: "https://zez-chat-backend0-1.onrender.com",
        "Access-Control-Request-Method": "POST",
        "Access-Control-Request-Headers": "Content-Type, Authorization",
      },
    });
    assert.equal(preflight.status, 204);
    assert.equal(preflight.headers.get("access-control-allow-origin"), "https://zez-chat-backend0-1.onrender.com");
    assert.equal(preflight.headers.get("access-control-allow-credentials"), "true");

    // Missing Origin (native Android client)
    const noOrigin = await fetch(`${baseUrl}/health`);
    assert.equal(noOrigin.status, 200);

    // Unauthorized and malformed origins rejected with 403 CORS_FORBIDDEN (never wildcard *)
    for (const badOrigin of ["https://evil.example.com", "null", "https://zez-chat-backend0-1.onrender.com/bad"]) {
      const bad = await fetch(`${baseUrl}/health`, { headers: { Origin: badOrigin } });
      assert.equal(bad.status, 403);
      assert.equal(bad.headers.get("access-control-allow-origin"), null);
      const body = await bad.json();
      assert.equal(body.code, "CORS_FORBIDDEN");
    }
  });
});

test("Public, home, chat, admin, auth, and invalid routes behave safely", async () => {
  await withServer(async (baseUrl) => {
    // Root route redirects unauthenticated visitors to public /home landing page (never /admin)
    const rootRes = await fetch(`${baseUrl}/`, { redirect: "manual" });
    assert.equal(rootRes.status, 302);
    assert.equal(rootRes.headers.get("location"), "/home");

    // Public /home landing page serves Quacky dashboard without Zez or Admin links
    for (const homePath of ["/home", "/home/"]) {
      const homeRes = await fetch(`${baseUrl}${homePath}`);
      assert.equal(homeRes.status, 200);
      const html = await homeRes.text();
      assert.ok(html.includes("Quacky"));
      assert.ok(!html.includes("/admin"));
    }

    // /chat web login placeholder serves 200
    const chatRes = await fetch(`${baseUrl}/chat`);
    assert.equal(chatRes.status, 200);

    // Admin portal routes continue serving Admin HTML cleanly
    for (const adminPath of ["/admin", "/admin/"]) {
      const adminRes = await fetch(`${baseUrl}${adminPath}`);
      assert.equal(adminRes.status, 200);
      const html = await adminRes.text();
      assert.ok(html.includes("ZEZ") || html.includes("/api/admin"));
    }

    // Invalid routes return 404
    const badPublic = await fetch(`${baseUrl}/does-not-exist-xyz`);
    assert.equal(badPublic.status, 404);
    const badAdmin = await fetch(`${baseUrl}/admin/does-not-exist-xyz`);
    assert.equal(badAdmin.status, 404);

    // Protected admin endpoint blocks unauthorized access
    const unauthAdmin = await fetch(`${baseUrl}/api/admin/overview`, {
      headers: { Origin: "https://zez-chat-backend0-1.onrender.com" },
    });
    assert.equal(unauthAdmin.status, 401);

    // Admin login route from Render origin passes CORS and reaches auth validation (not 403 CORS_FORBIDDEN)
    const loginRes = await fetch(`${baseUrl}/api/admin/login`, {
      method: "POST",
      headers: {
        Origin: "https://zez-chat-backend0-1.onrender.com",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ username: "", password: "" }),
    });
    assert.notEqual(loginRes.status, 403);
  });
});

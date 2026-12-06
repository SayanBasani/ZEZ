const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");
const crypto = require("node:crypto");

const app = require("../src/server");
const { pool } = require("../src/db");

test("CORS allowlist permits legitimate origins and blocks untrusted origins", async () => {
  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const { port } = server.address();

  try {
    // Allowed localhost origin
    const okRes = await fetch(`http://127.0.0.1:${port}/api/games/snakes-and-ladders/board-config`, {
      headers: { Origin: "http://localhost:5173" },
    });
    assert.equal(okRes.status, 200);
    assert.equal(okRes.headers.get("access-control-allow-origin"), "http://localhost:5173");

    // Disallowed third-party origin
    const badRes = await fetch(`http://127.0.0.1:${port}/api/games/snakes-and-ladders/board-config`, {
      headers: { Origin: "https://evil.example.com" },
    });
    assert.equal(badRes.status, 403);
    const badJson = await badRes.json();
    assert.equal(badJson.code, "CORS_FORBIDDEN");
  } finally {
    await new Promise((r) => server.close(r));
  }
});

test("Chat and Snakes & Ladders reject unauthenticated and spoofed requests", async () => {
  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const { port } = server.address();

  try {
    const chatUnauth = await fetch(`http://127.0.0.1:${port}/api/chat/conversations?userId=11111111-1111-4111-8111-111111111111`);
    assert.equal(chatUnauth.status, 401);

    const chatSendUnauth = await fetch(`http://127.0.0.1:${port}/api/chat/messages/send`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ senderId: "11111111-1111-4111-8111-111111111111", receiverId: "22222222-2222-4222-8222-222222222222", text: "hi" }),
    });
    assert.equal(chatSendUnauth.status, 401);

    const slUnauth = await fetch(`http://127.0.0.1:${port}/api/games/snakes-and-ladders/history`);
    assert.equal(slUnauth.status, 401);

    const invalidJson = await fetch(`http://127.0.0.1:${port}/api/chat/messages/send`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: "{bad-json",
    });
    assert.equal(invalidJson.status, 400);
    const invalidData = await invalidJson.json();
    assert.equal(invalidData.code, "INVALID_JSON");
  } finally {
    await new Promise((r) => server.close(r));
  }
});

test("Chat endpoints enforce deviceAuth and reject cross-user IDOR against live DB", async () => {
  const runId = crypto.randomUUID().slice(0, 8);
  const devAId = crypto.randomUUID();
  const tokenA = `p13_http_a_${crypto.randomBytes(16).toString("hex")}`;
  const hashA = crypto.createHash("sha256").update(tokenA).digest("hex");
  const userAId = crypto.randomUUID();
  const userBId = crypto.randomUUID();

  await pool.query(
    `INSERT INTO public.devices (id, persistentid, androidid, token_hash, registration_status, device_name)
     VALUES ($1, $2, $3, $4, 'active', 'Phase13-HTTP-A')`,
    [devAId, `p13-hp-${runId}`, `p13-ha-${runId}`, hashA]
  );
  await pool.query(
    `INSERT INTO public.chat_users (id, phone_number, name, device_id)
     VALUES ($1, $2, 'P13 HTTP A', $3)`,
    [userAId, `+1888${runId}01`, devAId]
  );

  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const { port } = server.address();

  try {
    // 1. Spoofing another userId with valid token A -> 403 FORBIDDEN
    const spoofRes = await fetch(`http://127.0.0.1:${port}/api/chat/conversations?userId=${userBId}`, {
      headers: { Authorization: `Bearer ${tokenA}` },
    });
    assert.equal(spoofRes.status, 403);
    const spoofJson = await spoofRes.json();
    assert.equal(spoofJson.code, "FORBIDDEN");

    // 2. Valid authenticated own conversations -> 200 OK
    const ownRes = await fetch(`http://127.0.0.1:${port}/api/chat/conversations?userId=${userAId}`, {
      headers: { Authorization: `Bearer ${tokenA}` },
    });
    assert.equal(ownRes.status, 200);
    const ownJson = await ownRes.json();
    assert.equal(ownJson.success, true);
  } finally {
    await new Promise((r) => server.close(r));
    await pool.query("DELETE FROM public.chat_users WHERE id = $1", [userAId]).catch(() => {});
    await pool.query("DELETE FROM public.devices WHERE id = $1", [devAId]).catch(() => {});
    await pool.end().catch(() => {});
  }
});

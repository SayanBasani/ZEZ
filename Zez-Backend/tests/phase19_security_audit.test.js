const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");
const crypto = require("node:crypto");
const fs = require("node:fs");
const path = require("node:path");

const app = require("../src/server");
const { pool } = require("../src/db");

test.after(async () => {
  await pool.end();
});

test("Phase 19: Tic-Tac-Toe BOLA/IDOR participant enforcement across create, get, events, move, rematch, end", async () => {
  const runId = crypto.randomUUID().slice(0, 8);
  const devA = crypto.randomUUID();
  const devB = crypto.randomUUID();
  const devC = crypto.randomUUID();
  const tokA = `p19_a_${crypto.randomBytes(16).toString("hex")}`;
  const tokB = `p19_b_${crypto.randomBytes(16).toString("hex")}`;
  const tokC = `p19_c_${crypto.randomBytes(16).toString("hex")}`;
  const hash = (t) => crypto.createHash("sha256").update(t).digest("hex");

  const userA = crypto.randomUUID();
  const userB = crypto.randomUUID();
  const userC = crypto.randomUUID();
  const gameId = crypto.randomUUID();
  const selfGameId = crypto.randomUUID();

  await pool.query(
    `INSERT INTO public.devices (id, persistentid, androidid, token_hash, registration_status, device_name)
     VALUES ($1, $2, $3, $4, 'active', 'P19-A'),
            ($5, $6, $7, $8, 'active', 'P19-B'),
            ($9, $10, $11, $12, 'active', 'P19-C')`,
    [
      devA, `p19-pa-${runId}`, `p19-aa-${runId}`, hash(tokA),
      devB, `p19-pb-${runId}`, `p19-ab-${runId}`, hash(tokB),
      devC, `p19-pc-${runId}`, `p19-ac-${runId}`, hash(tokC),
    ]
  );

  await pool.query(
    `INSERT INTO public.chat_users (id, phone_number, name, device_id)
     VALUES ($1, $2, 'P19 A', $3),
            ($4, $5, 'P19 B', $6),
            ($7, $8, 'P19 C', $9)`,
    [
      userA, `+1777${runId}01`, devA,
      userB, `+1777${runId}02`, devB,
      userC, `+1777${runId}03`, devC,
    ]
  );

  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const { port } = server.address();
  const base = `http://127.0.0.1:${port}`;

  const reqJson = (urlPath, token, method = "GET", body = null) =>
    fetch(`${base}${urlPath}`, {
      method,
      headers: {
        Authorization: `Bearer ${token}`,
        ...(body !== null ? { "Content-Type": "application/json" } : {}),
      },
      ...(body !== null ? { body: JSON.stringify(body) } : {}),
    });

  try {
    // 1. Attacker C cannot create a game claiming A as host
    const spoofCreate = await reqJson("/api/chat/game/create", tokC, "POST", {
      gameId,
      hostId: userA,
      guestId: userB,
    });
    assert.equal(spoofCreate.status, 403);

    // 2. Host A creates legitimate 2-player game
    const createOk = await reqJson("/api/chat/game/create", tokA, "POST", {
      gameId,
      hostId: userA,
      guestId: userB,
      hostName: "Player A",
      guestName: "Player B",
    });
    assert.equal(createOk.status, 200);

    // 3. Attacker C cannot read state or long-poll events
    const getForbidden = await reqJson(`/api/chat/game/${gameId}`, tokC);
    assert.equal(getForbidden.status, 403);

    const eventsForbidden = await reqJson(`/api/chat/game/${gameId}/events?sinceVersion=0`, tokC);
    assert.equal(eventsForbidden.status, 403);

    // 4. Attacker C cannot move, rematch (even omitting userId), or end game
    const moveForbidden = await reqJson(`/api/chat/game/${gameId}/move`, tokC, "POST", {
      userId: userC,
      cellIndex: 0,
    });
    assert.equal(moveForbidden.status, 403);

    const rematchForbidden = await reqJson(`/api/chat/game/${gameId}/rematch`, tokC, "POST", {});
    assert.equal(rematchForbidden.status, 403);

    const endForbidden = await reqJson(`/api/chat/game/${gameId}/end`, tokC, "POST", {});
    assert.equal(endForbidden.status, 403);

    // 5. Legitimate guest B joins and host A moves & ends
    const joinOk = await reqJson(`/api/chat/game/${gameId}/join`, tokB, "POST", { userId: userB });
    assert.equal(joinOk.status, 200);

    const moveOk = await reqJson(`/api/chat/game/${gameId}/move`, tokA, "POST", {
      userId: userA,
      cellIndex: 4,
    });
    assert.equal(moveOk.status, 200);
    const moveJson = await moveOk.json();
    assert.equal(moveJson.game.board[4], "X");

    const endOk = await reqJson(`/api/chat/game/${gameId}/end`, tokA, "POST", {});
    assert.equal(endOk.status, 200);
    const endJson = await endOk.json();
    assert.equal(endJson.game.status, "ended");
    assert.equal(endJson.game.endedBy, userA);

    // 6. Self-play game also blocks third-party attacker C from moving
    const selfCreate = await reqJson("/api/chat/game/create", tokA, "POST", {
      gameId: selfGameId,
      hostId: userA,
      guestId: userA,
    });
    assert.equal(selfCreate.status, 200);

    const selfMoveForbidden = await reqJson(`/api/chat/game/${selfGameId}/move`, tokC, "POST", {
      userId: userC,
      cellIndex: 0,
    });
    assert.equal(selfMoveForbidden.status, 403);

    // 7. Device token cannot access admin endpoints across location, releases, or storage delete
    const locAdmin = await reqJson("/api/location/admin/dates", tokA);
    assert.equal(locAdmin.status, 401);

    const relAdmin = await reqJson("/api/app/releases", tokA, "GET");
    assert.equal(relAdmin.status, 401);

    const rollbackAdmin = await reqJson("/api/app/settings/rollback", tokA, "POST", { enabled: true });
    assert.equal(rollbackAdmin.status, 401);

    const delStorage = await reqJson("/api/storage/file/nonexistent.txt", tokA, "DELETE");
    assert.equal(delStorage.status, 401);
  } finally {
    await pool.query("DELETE FROM public.chat_games WHERE id = ANY($1::uuid[])", [[gameId, selfGameId]]).catch(() => {});
    await pool.query("DELETE FROM public.chat_users WHERE id = ANY($1::uuid[])", [[userA, userB, userC]]).catch(() => {});
    await pool.query("DELETE FROM public.devices WHERE id = ANY($1::uuid[])", [[devA, devB, devC]]).catch(() => {});
    server.close();
  }
});

test("Phase 19: Storage download blocks path traversal and forces nosniff/attachment on active web files", async () => {
  const cacheDir = path.join(__dirname, "..", "src", "cache", "storage");
  fs.mkdirSync(cacheDir, { recursive: true });
  const probeName = `p19-probe-${crypto.randomUUID().slice(0, 8)}.html`;
  const probePath = path.join(cacheDir, probeName);
  fs.writeFileSync(probePath, "<html><script>alert(1)</script></html>", "utf8");

  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const { port } = server.address();
  const base = `http://127.0.0.1:${port}`;

  try {
    const trav = await fetch(`${base}/api/storage/file/..%2F..%2Fpackage.json`);
    assert.notEqual(trav.status, 200);

    const htmlRes = await fetch(`${base}/api/storage/file/${probeName}`);
    assert.equal(htmlRes.status, 200);
    assert.equal(htmlRes.headers.get("x-content-type-options"), "nosniff");
    assert.equal(htmlRes.headers.get("content-type"), "application/octet-stream");
    const disp = htmlRes.headers.get("content-disposition") || "";
    assert.ok(disp.startsWith("attachment;"), `Expected attachment disposition, got: ${disp}`);
  } finally {
    try { fs.unlinkSync(probePath); } catch (_) {}
    server.close();
  }
});

const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");
const net = require("node:net");
const crypto = require("node:crypto");

const app = require("../src/server");
const { pool } = require("../src/db");
const { attachRealtimeWebSockets, _internals } = require("../src/services/callRelayWs");

function buildClientWsFrame(opcode, payloadBuf) {
  const payload = Buffer.isBuffer(payloadBuf) ? payloadBuf : Buffer.from(payloadBuf || "");
  const mask = crypto.randomBytes(4);
  const len = payload.length;
  let header;
  if (len < 126) {
    header = Buffer.alloc(2);
    header[0] = 0x80 | opcode;
    header[1] = 0x80 | len;
  } else if (len < 65536) {
    header = Buffer.alloc(4);
    header[0] = 0x80 | opcode;
    header[1] = 0x80 | 126;
    header.writeUInt16BE(len, 2);
  } else {
    header = Buffer.alloc(10);
    header[0] = 0x80 | opcode;
    header[1] = 0x80 | 127;
    header.writeBigUInt64BE(BigInt(len), 2);
  }
  const masked = Buffer.from(payload);
  for (let i = 0; i < masked.length; i++) masked[i] ^= mask[i & 3];
  return Buffer.concat([header, mask, masked]);
}

function rawWsHandshake(port, path, headers = {}) {
  return new Promise((resolve, reject) => {
    const socket = net.createConnection({ host: "127.0.0.1", port }, () => {
      const key = crypto.randomBytes(16).toString("base64");
      const hdrLines = [
        `GET ${path} HTTP/1.1`,
        `Host: 127.0.0.1:${port}`,
        "Upgrade: websocket",
        "Connection: Upgrade",
        `Sec-WebSocket-Key: ${key}`,
        "Sec-WebSocket-Version: 13",
      ];
      for (const [k, v] of Object.entries(headers)) {
        hdrLines.push(`${k}: ${v}`);
      }
      hdrLines.push("\r\n");
      socket.write(hdrLines.join("\r\n"));
    });

    let buf = Buffer.alloc(0);
    const onData = (chunk) => {
      buf = Buffer.concat([buf, chunk]);
      const idx = buf.indexOf("\r\n\r\n");
      if (idx !== -1) {
        socket.removeListener("data", onData);
        const head = buf.subarray(0, idx).toString("utf8");
        const statusLine = head.split("\r\n")[0] || "";
        const m = statusLine.match(/^HTTP\/1\.1\s+(\d+)/);
        const statusCode = m ? Number(m[1]) : 0;
        const rest = buf.subarray(idx + 4);
        resolve({ statusCode, head, socket, rest });
      }
    };
    socket.on("data", onData);
    socket.on("error", reject);
  });
}

test("WebSocket callRelayWs enforces auth, anti-spoofing, room auth, frame validation, and rate limits", async () => {
  const server = http.createServer((_req, res) => {
    res.writeHead(404);
    res.end();
  });
  _internals.wsUpgradeRateMap.clear();
  attachRealtimeWebSockets(server, {
    authenticateUpgrade: async (req) => {
      const auth = req.headers.authorization || "";
      if (auth === "Bearer tok-a") return { ok: true, deviceId: "dev-a", userId: "user-a" };
      if (auth === "Bearer tok-b") return { ok: true, deviceId: "dev-b", userId: "user-b" };
      if (auth === "Bearer tok-c") return { ok: true, deviceId: "dev-c", userId: "user-c" };
      return { ok: false, status: 401, reason: "Unauthorized" };
    },
    authorizeCallParticipant: async (callId, userId) => {
      if (callId !== "call-1") return { ok: false, status: 404, reason: "Not Found" };
      if (userId === "user-a" || userId === "user-b") return { ok: true };
      return { ok: false, status: 403, reason: "Forbidden" };
    },
  });

  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const { port } = server.address();

  try {
    // 1. Missing token -> 401
    const unauth = await rawWsHandshake(port, "/ws/notify");
    assert.equal(unauth.statusCode, 401);
    unauth.socket.destroy();

    // 1b. Disallowed WebSocket Origin -> 403
    const badOrigin = await rawWsHandshake(port, "/ws/notify", {
      Authorization: "Bearer tok-a",
      Origin: "https://evil.example.com",
    });
    assert.equal(badOrigin.statusCode, 403);
    badOrigin.socket.destroy();

    // 2. Invalid token -> 401
    const badTok = await rawWsHandshake(port, "/ws/call?callId=call-1", { Authorization: "Bearer bad" });
    assert.equal(badTok.statusCode, 401);
    badTok.socket.destroy();

    // 3. Spoofed userId query -> 403
    const spoof = await rawWsHandshake(port, "/ws/notify?userId=user-b", { Authorization: "Bearer tok-a" });
    assert.equal(spoof.statusCode, 403);
    spoof.socket.destroy();

    // 4. Non-participant joining call-1 -> 403
    const nonPart = await rawWsHandshake(port, "/ws/call?callId=call-1", { Authorization: "Bearer tok-c" });
    assert.equal(nonPart.statusCode, 403);
    nonPart.socket.destroy();

    // 5. Legitimate participants A and B connect to /ws/call and exchange ping + audio
    const wsA = await rawWsHandshake(port, "/ws/call?callId=call-1", { Authorization: "Bearer tok-a" });
    assert.equal(wsA.statusCode, 101);
    const wsB = await rawWsHandshake(port, "/ws/call?callId=call-1", { Authorization: "Bearer tok-b" });
    assert.equal(wsB.statusCode, 101);

    const bReceived = new Promise((resolve) => {
      wsB.socket.once("data", (d) => resolve(d));
    });
    wsA.socket.write(buildClientWsFrame(0x02, Buffer.from([0x01, 0xaa, 0xbb])));
    const relayed = await bReceived;
    assert.ok(relayed.length >= 5);

    // 6. Invalid packet type closes socket cleanly
    const aClosed = new Promise((resolve) => wsA.socket.once("close", resolve));
    wsA.socket.write(buildClientWsFrame(0x02, Buffer.from([0x7f, 0x01])));
    await aClosed;
    wsB.socket.destroy();

    // 7. Oversized notify frame closes socket
    const wsN = await rawWsHandshake(port, "/ws/notify", { Authorization: "Bearer tok-a" });
    assert.equal(wsN.statusCode, 101);
    const nClosed = new Promise((resolve) => wsN.socket.once("close", resolve));
    wsN.socket.write(buildClientWsFrame(0x01, Buffer.alloc(20 * 1024, 0x41)));
    await nClosed;

    // 8. Rate-limit enforcement (> 30 upgrades -> 429)
    let got429 = false;
    for (let i = 0; i < 32; i++) {
      const r = await rawWsHandshake(port, "/ws/notify");
      r.socket.destroy();
      if (r.statusCode === 429) {
        got429 = true;
        break;
      }
    }
    assert.equal(got429, true);
  } finally {
    _internals.wsUpgradeRateMap.clear();
    await new Promise((r) => server.close(r));
  }
});

test("WebSocket /ws/notify immediately replays pending incoming call on reconnect", async () => {
  const server = http.createServer((_req, res) => {
    res.writeHead(404);
    res.end();
  });
  _internals.wsUpgradeRateMap.clear();
  attachRealtimeWebSockets(server, {
    authenticateUpgrade: async () => ({ ok: true, deviceId: "dev-callee", userId: "user-callee" }),
    authorizeCallParticipant: async () => ({ ok: true }),
    queryPendingCall: async (uid) => ({
      id: "call-pending-99",
      callType: "video",
      status: "calling",
      callerId: "user-caller",
      calleeId: uid,
      callerName: "Alice",
      callerAvatar: null,
      callerPhone: "+15550001",
      startedAt: new Date().toISOString(),
    }),
  });

  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  const { port } = server.address();
  try {
    const ws = await rawWsHandshake(port, "/ws/notify?userId=user-callee", {
      Authorization: "Bearer dummy",
    });
    assert.equal(ws.statusCode, 101);
    const frameBuf = await new Promise((resolve, reject) => {
      if (ws.rest.length > 0) return resolve(ws.rest);
      const timer = setTimeout(() => reject(new Error("Timed out waiting for replayed call_incoming")), 2000);
      ws.socket.once("data", (chunk) => {
        clearTimeout(timer);
        resolve(chunk);
      });
    });
    ws.socket.destroy();
    const len = frameBuf[1] & 0x7f;
    const payloadStart = len === 126 ? 4 : 2;
    const json = JSON.parse(frameBuf.subarray(payloadStart).toString("utf8"));
    assert.equal(json.type, "call_incoming");
    assert.equal(json.call.id, "call-pending-99");
    assert.equal(json.call.callerName, "Alice");
  } finally {
    _internals.wsUpgradeRateMap.clear();
    await new Promise((r) => server.close(r));
  }
});

test("HTTP /api/call/* enforces deviceAuth, participant authorization, and call lifecycle against live DB", async () => {
  const runId = crypto.randomUUID().slice(0, 8);
  const devA = crypto.randomUUID();
  const devB = crypto.randomUUID();
  const devC = crypto.randomUUID();
  const devRevoked = crypto.randomUUID();

  const tokA = `p14_a_${crypto.randomBytes(16).toString("hex")}`;
  const tokB = `p14_b_${crypto.randomBytes(16).toString("hex")}`;
  const tokC = `p14_c_${crypto.randomBytes(16).toString("hex")}`;
  const tokRev = `p14_r_${crypto.randomBytes(16).toString("hex")}`;

  const hash = (t) => crypto.createHash("sha256").update(t).digest("hex");

  const userA = crypto.randomUUID();
  const userB = crypto.randomUUID();
  const userC = crypto.randomUUID();
  let createdCallId = null;

  await pool.query(
    `INSERT INTO public.devices (id, persistentid, androidid, token_hash, registration_status, device_name)
     VALUES ($1, $2, $3, $4, 'active', 'P14-A'),
            ($5, $6, $7, $8, 'active', 'P14-B'),
            ($9, $10, $11, $12, 'active', 'P14-C'),
            ($13, $14, $15, $16, 'revoked', 'P14-Revoked')`,
    [
      devA, `p14-pa-${runId}`, `p14-aa-${runId}`, hash(tokA),
      devB, `p14-pb-${runId}`, `p14-ab-${runId}`, hash(tokB),
      devC, `p14-pc-${runId}`, `p14-ac-${runId}`, hash(tokC),
      devRevoked, `p14-pr-${runId}`, `p14-ar-${runId}`, hash(tokRev),
    ]
  );

  await pool.query(
    `INSERT INTO public.chat_users (id, phone_number, name, device_id)
     VALUES ($1, $2, 'Phase14 A', $3),
            ($4, $5, 'Phase14 B', $6),
            ($7, $8, 'Phase14 C', $9)`,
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

  try {
    // 1. Missing & revoked auth -> 401
    const rUnauth = await fetch(`${base}/api/call/incoming`);
    assert.equal(rUnauth.status, 401);

    const rRevoked = await fetch(`${base}/api/call/incoming`, {
      headers: { Authorization: `Bearer ${tokRev}` },
    });
    assert.equal(rRevoked.status, 401);

    // 2. Spoofed callerId -> 403
    const rSpoof = await fetch(`${base}/api/call/initiate`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokA}`, "Content-Type": "application/json" },
      body: JSON.stringify({ callerId: userB, calleeId: userC, callType: "audio" }),
    });
    assert.equal(rSpoof.status, 403);

    // 3. Valid call initiation A -> B
    const rInit = await fetch(`${base}/api/call/initiate`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokA}`, "Content-Type": "application/json" },
      body: JSON.stringify({ calleeId: userB, callType: "audio" }),
    });
    assert.equal(rInit.status, 201);
    const initJson = await rInit.json();
    assert.equal(initJson.success, true);
    createdCallId = initJson.call.id;

    // 4. Callee B sees incoming call
    const rIncB = await fetch(`${base}/api/call/incoming`, {
      headers: { Authorization: `Bearer ${tokB}` },
    });
    assert.equal(rIncB.status, 200);
    const incBJson = await rIncB.json();
    assert.equal(incBJson.hasIncomingCall, true);
    assert.equal(incBJson.call.id, createdCallId);

    // 5. Caller A cannot accept own call -> 403
    const rCallerAccept = await fetch(`${base}/api/call/respond`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokA}`, "Content-Type": "application/json" },
      body: JSON.stringify({ callId: createdCallId, action: "accept" }),
    });
    assert.equal(rCallerAccept.status, 403);

    // 6. Third-party C cannot read status or end call -> 403
    const rStatusC = await fetch(`${base}/api/call/status?callId=${createdCallId}`, {
      headers: { Authorization: `Bearer ${tokC}` },
    });
    assert.equal(rStatusC.status, 403);

    const rEndC = await fetch(`${base}/api/call/end`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokC}`, "Content-Type": "application/json" },
      body: JSON.stringify({ callId: createdCallId }),
    });
    assert.equal(rEndC.status, 403);

    // 7. Callee B rings & accepts
    const rRingB = await fetch(`${base}/api/call/ringing`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokB}`, "Content-Type": "application/json" },
      body: JSON.stringify({ callId: createdCallId }),
    });
    assert.equal(rRingB.status, 200);

    const rAcceptB = await fetch(`${base}/api/call/respond`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokB}`, "Content-Type": "application/json" },
      body: JSON.stringify({ callId: createdCallId, action: "accept" }),
    });
    assert.equal(rAcceptB.status, 200);

    // 7b. Authorized ICE/SDP signaling A -> B and third-party signal injection blocked
    const rSigC = await fetch(`${base}/api/call/signal`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokC}`, "Content-Type": "application/json" },
      body: JSON.stringify({ callId: createdCallId, targetId: userB, signalType: "ice-candidate", payload: { candidate: "c" } }),
    });
    assert.equal(rSigC.status, 403);

    const rSigA = await fetch(`${base}/api/call/signal`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokA}`, "Content-Type": "application/json" },
      body: JSON.stringify({ callId: createdCallId, targetId: userB, signalType: "ice-candidate", payload: { candidate: "cand-1" } }),
    });
    assert.equal(rSigA.status, 200);

    const rSigsB = await fetch(`${base}/api/call/signals?callId=${createdCallId}`, {
      headers: { Authorization: `Bearer ${tokB}` },
    });
    assert.equal(rSigsB.status, 200);
    const sigsBJson = await rSigsB.json();
    assert.equal(sigsBJson.signals.length, 1);
    assert.equal(sigsBJson.signals[0].signalType, "ice-candidate");

    // 8. A ends call cleanly
    const rEndA = await fetch(`${base}/api/call/end`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokA}`, "Content-Type": "application/json" },
      body: JSON.stringify({ callId: createdCallId }),
    });
    assert.equal(rEndA.status, 200);
  } finally {
    await new Promise((r) => server.close(r));
    if (createdCallId) {
      await pool.query("DELETE FROM public.call_signals WHERE call_id = $1", [createdCallId]).catch(() => {});
      await pool.query("DELETE FROM public.chat_messages WHERE media_type = 'call_log' AND file_name = $1", [String(createdCallId)]).catch(() => {});
      await pool.query("DELETE FROM public.active_calls WHERE id = $1", [createdCallId]).catch(() => {});
    }
    await pool.query("DELETE FROM public.chat_conversations WHERE user1_id IN ($1,$2,$3) OR user2_id IN ($1,$2,$3)", [userA, userB, userC]).catch(() => {});
    await pool.query("DELETE FROM public.chat_users WHERE id IN ($1,$2,$3)", [userA, userB, userC]).catch(() => {});
    await pool.query("DELETE FROM public.devices WHERE id IN ($1,$2,$3,$4)", [devA, devB, devC, devRevoked]).catch(() => {});
    await pool.end().catch(() => {});
  }
});

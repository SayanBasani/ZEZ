const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");
const net = require("node:net");
const crypto = require("node:crypto");

const app = require("../src/server");
const { pool } = require("../src/db");
const { hashToken } = require("../src/middleware/webSessionAuth");
const { getStaticIceServers, getIceConfig, hasTurnEntry, resetIceConfigCache } = require("../src/services/iceConfigService");
const { attachRealtimeWebSockets, closeRealtimeWebSockets, _internals } = require("../src/services/callRelayWs");
const callEngine = require("../src/public/chat/callEngine");

function startTestServer() {
  return new Promise((resolve) => {
    const server = http.createServer(app);
    attachRealtimeWebSockets(server, {
      authenticateUpgrade: async (req) => {
        const auth = (req.headers && req.headers.authorization) || "";
        if (auth === "Bearer alice_tok") return { ok: true, deviceId: "dev-a", userId: "alice-id" };
        if (auth === "Bearer bob_tok") return { ok: true, deviceId: "dev-b", userId: "bob-id" };
        return { ok: false, status: 401, reason: "Unauthorized" };
      },
      authorizeCallParticipant: async () => ({ ok: true }),
      queryPendingCall: async () => null,
    });
    server.listen(0, "127.0.0.1", () => {
      const { port } = server.address();
      resolve({ server, port, baseUrl: `http://127.0.0.1:${port}` });
    });
  });
}

function connectWs(port, path, headers = {}) {
  return new Promise((resolve, reject) => {
    const socket = net.createConnection({ host: "127.0.0.1", port }, () => {
      const key = crypto.randomBytes(16).toString("base64");
      const lines = [
        `GET ${path} HTTP/1.1`,
        `Host: 127.0.0.1:${port}`,
        "Upgrade: websocket",
        "Connection: Upgrade",
        `Sec-WebSocket-Key: ${key}`,
        "Sec-WebSocket-Version: 13",
      ];
      for (const [k, v] of Object.entries(headers)) lines.push(`${k}: ${v}`);
      lines.push("\r\n");
      socket.write(lines.join("\r\n"));
    });

    let buf = Buffer.alloc(0);
    const messages = [];
    let resolved = false;

    const parseFrames = () => {
      while (buf.length >= 2) {
        const b0 = buf[0];
        const b1 = buf[1];
        const opcode = b0 & 0x0f;
        let len = b1 & 0x7f;
        let off = 2;
        if (len === 126) {
          if (buf.length < 4) return;
          len = buf.readUInt16BE(2);
          off = 4;
        }
        if (buf.length < off + len) return;
        const payload = buf.subarray(off, off + len);
        buf = buf.subarray(off + len);
        if (opcode === 0x01) {
          try { messages.push(JSON.parse(payload.toString("utf8"))); } catch {}
        }
      }
    };

    socket.on("data", (chunk) => {
      buf = Buffer.concat([buf, chunk]);
      if (!resolved) {
        const idx = buf.indexOf("\r\n\r\n");
        if (idx !== -1) {
          const head = buf.subarray(0, idx).toString("utf8");
          buf = buf.subarray(idx + 4);
          parseFrames();
          resolved = true;
          resolve({ socket, head, messages });
        }
      } else {
        parseFrames();
      }
    });
    socket.on("error", reject);
  });
}

test("Phase 28: Security headers allow camera/microphone on /chat while restricting /admin", async () => {
  const { server, baseUrl } = await startTestServer();
  try {
    const chatRes = await fetch(`${baseUrl}/chat/`);
    assert.equal(chatRes.status, 200);
    assert.equal(chatRes.headers.get("permissions-policy"), "camera=(self), microphone=(self), geolocation=()");
    const chatCsp = chatRes.headers.get("content-security-policy") || "";
    assert.ok(chatCsp.includes("https://fonts.googleapis.com"), "Expected /chat CSP to allow Google Fonts stylesheet");
    assert.ok(chatCsp.includes("https://fonts.gstatic.com"), "Expected /chat CSP to allow Google Fonts font files");

    const adminRes = await fetch(`${baseUrl}/admin/`);
    assert.equal(adminRes.status, 200);
    assert.equal(adminRes.headers.get("permissions-policy"), "camera=(), microphone=(), geolocation=()");
  } finally {
    server.closeAllConnections?.();
    await new Promise((r) => server.close(r));
  }
});

test("Phase 28: iceConfigService merges TURN credentials with STUN defaults safely", async () => {
  resetIceConfigCache();
  const staticDefault = getStaticIceServers({});
  assert.ok(staticDefault.length >= 2);
  assert.equal(hasTurnEntry(staticDefault), false);

  const withTurn = getStaticIceServers({
    TURN_URLS: "turn:turn.example.com:3478, turns:turn.example.com:5349, http://ignored.bad",
    TURN_USERNAME: "quacky-user",
    TURN_CREDENTIAL: "quacky-pass",
  });
  assert.equal(hasTurnEntry(withTurn), true);
  assert.deepEqual(withTurn[0].urls, ["turn:turn.example.com:3478", "turns:turn.example.com:5349"]);
  assert.equal(withTurn[0].username, "quacky-user");
  assert.equal(withTurn[0].credential, "quacky-pass");

  const fullCfg = await getIceConfig({ WEBRTC_ICE_TRANSPORT_POLICY: "relay" });
  assert.equal(fullCfg.iceTransportPolicy, "relay");
  assert.ok(Array.isArray(fullCfg.iceServers) && fullCfg.iceServers.length >= 2);

  // Browser callEngine exports preserve ADPCM + buildRtcIceServers helper
  const merged = callEngine.buildRtcIceServers([{ urls: "turn:custom.turn:3478" }]);
  assert.equal(merged[0].urls, "turn:custom.turn:3478");
  assert.ok(merged.length >= 3);
});

test("Phase 28: GET /api/call/ice-config + real-time /ws/notify signal/status push over /api/call/signal & /respond", async () => {
  const origQuery = pool.query.bind(pool);
  const prevSecret = process.env.ADMIN_SESSION_SECRET;
  process.env.ADMIN_SESSION_SECRET = "";
  const aliceId = "aaaaaaaa-1111-4111-8111-111111111111";
  const bobId = "bbbbbbbb-2222-4222-8222-222222222222";
  const devA = "dev-alice";
  const devB = "dev-bob";
  const callId = "cccccccc-3333-4333-8333-333333333333";
  const tokA = "p28_alice_token";
  const tokB = "p28_bob_token";
  const hash = (t) => crypto.createHash("sha256").update(t).digest("hex");
  const signalsStore = [];
  let nextSigId = 1;

  pool.query = async (sql, params = []) => {
    const q = String(sql).replace(/\s+/g, " ").trim();
    if (q.includes("FROM public.devices") && q.includes("token_hash")) {
      if (params[0] === hash(tokA)) return { rowCount: 1, rows: [{ id: devA }] };
      if (params[0] === hash(tokB)) return { rowCount: 1, rows: [{ id: devB }] };
      return { rowCount: 0, rows: [] };
    }
    if (q.startsWith("SELECT id FROM public.chat_users WHERE device_id")) {
      if (params[0] === devA) return { rowCount: 1, rows: [{ id: aliceId }] };
      if (params[0] === devB) return { rowCount: 1, rows: [{ id: bobId }] };
      return { rowCount: 0, rows: [] };
    }
    if (q.startsWith("SELECT caller_id, callee_id FROM public.active_calls")) {
      if (params[0] === callId) return { rowCount: 1, rows: [{ caller_id: aliceId, callee_id: bobId }] };
      return { rowCount: 0, rows: [] };
    }
    if (q.startsWith("UPDATE public.active_calls SET status = 'connected'")) {
      return {
        rowCount: 1,
        rows: [{
          id: callId,
          caller_id: aliceId,
          callee_id: bobId,
          call_type: "video",
          status: "connected",
          connected_at: new Date().toISOString(),
        }],
      };
    }
    if (q.startsWith("INSERT INTO public.call_signals")) {
      const row = {
        id: nextSigId++,
        call_id: params[0],
        sender_id: params[1],
        target_id: params[2],
        signal_type: params[3],
        payload: JSON.parse(params[4]),
        is_read: false,
        created_at: new Date().toISOString(),
      };
      signalsStore.push(row);
      return { rowCount: 1, rows: [{ id: row.id, created_at: row.created_at }] };
    }
    if (q.includes("FROM public.call_signals") && q.includes("is_read = FALSE")) {
      const rows = signalsStore.filter((r) => r.call_id === params[0] && r.target_id === params[1] && !r.is_read);
      return { rowCount: rows.length, rows };
    }
    if (q.startsWith("UPDATE public.call_signals SET is_read = TRUE")) {
      const idSet = new Set(params[0] || []);
      for (const r of signalsStore) {
        if (idSet.has(r.id)) r.is_read = true;
      }
      return { rowCount: idSet.size, rows: [] };
    }
    return { rowCount: 0, rows: [] };
  };

  _internals.wsUpgradeRateMap.clear();
  const { server, port, baseUrl } = await startTestServer();
  const serverCustom = {
    async run() {},
  };

  // Re-wire auth helper dynamically to match UUIDs on WS
  server.removeAllListeners("upgrade");
  delete server._quackyWsAttached;
  attachRealtimeWebSockets(server, {
    authenticateUpgrade: async (req) => {
      const auth = (req.headers && req.headers.authorization) || "";
      if (auth === `Bearer ${tokA}`) return { ok: true, deviceId: devA, userId: aliceId };
      if (auth === `Bearer ${tokB}`) return { ok: true, deviceId: devB, userId: bobId };
      return { ok: false, status: 401, reason: "Unauthorized" };
    },
    authorizeCallParticipant: async () => ({ ok: true }),
    queryPendingCall: async () => null,
  });

  const wsAlice = await connectWs(port, `/ws/notify?userId=${aliceId}`, { Authorization: `Bearer ${tokA}` });
  const wsBob = await connectWs(port, `/ws/notify?userId=${bobId}`, { Authorization: `Bearer ${tokB}` });

  try {
    // 1. Authenticated /api/call/ice-config works; unauthenticated rejected
    const unauthIce = await fetch(`${baseUrl}/api/call/ice-config`);
    assert.equal(unauthIce.status, 401);

    const iceRes = await fetch(`${baseUrl}/api/call/ice-config`, {
      headers: { Authorization: `Bearer ${tokA}` },
    });
    assert.equal(iceRes.status, 200);
    const iceJson = await iceRes.json();
    assert.equal(iceJson.success, true);
    assert.ok(Array.isArray(iceJson.iceServers) && iceJson.iceServers.length >= 2);

    // 2. Callee accepts -> Caller receives instant call_status=connected over /ws/notify + iceServers in accept payload
    const acceptRes = await fetch(`${baseUrl}/api/call/respond`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokB}`, "Content-Type": "application/json" },
      body: JSON.stringify({ callId, action: "accept" }),
    });
    assert.equal(acceptRes.status, 200);
    const acceptJson = await acceptRes.json();
    assert.equal(acceptJson.status, "connected");
    assert.ok(Array.isArray(acceptJson.iceServers) && acceptJson.iceServers.length >= 2);

    await new Promise((r) => setTimeout(r, 80));
    const statusPkt = wsAlice.messages.find((m) => m.type === "call_status" && m.status === "connected");
    assert.ok(statusPkt, "Expected caller to receive instant call_status connected push over /ws/notify");

    // 3. Caller sends WebRTC offer -> Callee receives instant call_signal over /ws/notify
    const sigRes = await fetch(`${baseUrl}/api/call/signal`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokA}`, "Content-Type": "application/json" },
      body: JSON.stringify({
        callId,
        targetId: bobId,
        signalType: "offer",
        payload: { type: "offer", sdp: "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\n" },
      }),
    });
    assert.equal(sigRes.status, 200);
    await new Promise((r) => setTimeout(r, 80));

    const sigPkt = wsBob.messages.find((m) => m.type === "call_signal" && m.signalType === "offer");
    assert.ok(sigPkt, "Expected callee to receive instant call_signal push over /ws/notify");
    assert.ok(sigPkt.payload.sdp.startsWith("v=0"));

    // 4. Polling /api/call/signals marks read and avoids redelivery
    const poll1 = await fetch(`${baseUrl}/api/call/signals?callId=${callId}`, {
      headers: { Authorization: `Bearer ${tokB}` },
    });
    assert.equal(poll1.status, 200);
    const poll1Json = await poll1.json();
    assert.equal(poll1Json.signals.length, 1);

    const poll2 = await fetch(`${baseUrl}/api/call/signals?callId=${callId}`, {
      headers: { Authorization: `Bearer ${tokB}` },
    });
    assert.equal(poll2.status, 200);
    const poll2Json = await poll2.json();
    assert.equal(poll2Json.signals.length, 0);
  } finally {
    process.env.ADMIN_SESSION_SECRET = prevSecret;
    pool.query = origQuery;
    closeRealtimeWebSockets();
    _internals.wsUpgradeRateMap.clear();
    wsAlice.socket.destroy();
    wsBob.socket.destroy();
    server.closeAllConnections?.();
    await new Promise((r) => server.close(r));
  }
});

const crypto = require("node:crypto");
const { URL } = require("node:url");
const { pool } = require("../db");
const realtimeEvents = require("./realtimeEvents");
const { isOriginAllowed } = require("../config/corsConfig");
const { resolveWebSession } = require("../middleware/webSessionAuth");

const WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

// Binary packet types shared with Android CallMediaEngine
const PKT_AUDIO = 0x01;
const PKT_VIDEO = 0x02;
const PKT_PING = 0x03;
const PKT_PONG = 0x04;
const PKT_CTRL = 0x05;

const VALID_CALL_PKT_TYPES = new Set([PKT_AUDIO, PKT_VIDEO, PKT_PING, PKT_CTRL]);
const MAX_CALL_FRAME_BYTES = 1024 * 1024; // 1 MB
const MAX_NOTIFY_FRAME_BYTES = 16 * 1024; // 16 KB
const MAX_NOTIFY_CONNS_PER_USER = 5;
const WS_UPGRADE_WINDOW_MS = 60 * 1000;
const WS_MAX_UPGRADES_PER_WINDOW = 30;
const MAX_CALL_PKTS_PER_SEC = 200;
const WS_IDLE_TIMEOUT_MS = 60 * 1000;

function isWsOriginAllowed(origin, req = null) {
  return isOriginAllowed(origin, process.env, req);
}

// Active call rooms: callId -> Map<userId, WebSocketClient>
const callRooms = new Map();
// Active notification subscribers: userId -> Set<WebSocketClient>
const notifySubscribers = new Map();
// Upgrade rate-limit tracker: ip -> { count, resetAt }
const wsUpgradeRateMap = new Map();

function rejectUpgrade(socket, statusCode, reason) {
  try {
    if (!socket.destroyed && socket.writable) {
      socket.write(
        `HTTP/1.1 ${statusCode} ${reason}\r\nConnection: close\r\nContent-Type: text/plain\r\n\r\n${reason}`
      );
    }
  } catch {}
  try {
    socket.destroy();
  } catch {}
}

function checkUpgradeRateLimit(ip) {
  const key = String(ip || "unknown");
  const now = Date.now();
  let entry = wsUpgradeRateMap.get(key);
  if (!entry || entry.resetAt <= now) {
    if (wsUpgradeRateMap.size >= 5000) {
      wsUpgradeRateMap.clear();
    }
    entry = { count: 0, resetAt: now + WS_UPGRADE_WINDOW_MS };
    wsUpgradeRateMap.set(key, entry);
  }
  entry.count += 1;
  return entry.count <= WS_MAX_UPGRADES_PER_WINDOW;
}

async function defaultAuthenticateUpgrade(req) {
  const authorization = (req.headers && req.headers.authorization) || "";
  const match = String(authorization).match(/^Bearer\s+(\S+)$/i);
  if (!match) {
    // Allow browser Web Chat sessions authenticated via HttpOnly session cookie
    try {
      const webSess = await resolveWebSession(req);
      if (webSess && webSess.userId) {
        return { ok: true, deviceId: webSess.phoneDeviceId, userId: String(webSess.userId), webSessionId: String(webSess.sessionId) };
      }
    } catch {}
    return { ok: false, status: 401, reason: "Unauthorized" };
  }

  const tokenHash = crypto.createHash("sha256").update(match[1]).digest("hex");
  const devRes = await pool.query(
    `SELECT id
     FROM public.devices
     WHERE (
       token_hash = $1
       OR device_details->'app_tokens'->>'quacky' = $1
       OR device_details->'app_tokens'->>'zez' = $1
     )
       AND registration_status = 'active'
     LIMIT 1`,
    [tokenHash]
  );
  if (devRes.rowCount !== 1) {
    return { ok: false, status: 401, reason: "Unauthorized" };
  }
  const deviceId = devRes.rows[0].id;
  const userRes = await pool.query(
    "SELECT id FROM public.chat_users WHERE device_id = $1 ORDER BY last_seen DESC LIMIT 1",
    [deviceId]
  );
  if (userRes.rowCount !== 1) {
    return { ok: false, status: 401, reason: "Unauthorized" };
  }
  return { ok: true, deviceId, userId: String(userRes.rows[0].id) };
}

async function defaultAuthorizeCallParticipant(callId, userId) {
  const res = await pool.query(
    `SELECT caller_id, callee_id, status
     FROM public.active_calls
     WHERE id = $1
     LIMIT 1`,
    [callId]
  );
  if (res.rowCount !== 1) return { ok: false, status: 404, reason: "Not Found" };
  const row = res.rows[0];
  const uid = String(userId);
  if (String(row.caller_id) !== uid && String(row.callee_id) !== uid) {
    return { ok: false, status: 403, reason: "Forbidden" };
  }
  if (row.status === "ended" || row.status === "rejected" || row.status === "missed" || row.status === "busy") {
    return { ok: false, status: 403, reason: "Forbidden" };
  }
  return { ok: true };
}

function encodeWsFrame(opcode, payloadBuf) {
  const payload = Buffer.isBuffer(payloadBuf) ? payloadBuf : Buffer.from(payloadBuf || "");
  const len = payload.length;
  let header;
  if (len < 126) {
    header = Buffer.alloc(2);
    header[0] = 0x80 | opcode;
    header[1] = len;
  } else if (len < 65536) {
    header = Buffer.alloc(4);
    header[0] = 0x80 | opcode;
    header[1] = 126;
    header.writeUInt16BE(len, 2);
  } else {
    header = Buffer.alloc(10);
    header[0] = 0x80 | opcode;
    header[1] = 127;
    header.writeBigUInt64BE(BigInt(len), 2);
  }
  return Buffer.concat([header, payload]);
}

function createWsClient(socket, maxFrameBytes = MAX_CALL_FRAME_BYTES) {
  let closed = false;
  let recvBuffer = Buffer.alloc(0);
  let fragmentedOpcode = 0;
  let fragmentedChunks = [];

  const client = {
    sendBinary(buf) {
      if (closed || socket.destroyed || !socket.writable) return false;
      try {
        // Prevent unbounded socket write backlog on very slow connections
        if (socket.writableLength > 512 * 1024) {
          return false;
        }
        socket.write(encodeWsFrame(0x02, buf));
        return true;
      } catch {
        return false;
      }
    },
    sendText(str) {
      if (closed || socket.destroyed || !socket.writable) return false;
      try {
        socket.write(encodeWsFrame(0x01, Buffer.from(String(str), "utf8")));
        return true;
      } catch {
        return false;
      }
    },
    sendPing() {
      if (closed || socket.destroyed || !socket.writable) return;
      try {
        socket.write(encodeWsFrame(0x09, Buffer.alloc(0)));
      } catch {}
    },
    close() {
      if (closed) return;
      closed = true;
      try {
        socket.write(encodeWsFrame(0x08, Buffer.alloc(0)));
      } catch {}
      try {
        socket.end();
      } catch {}
      if (typeof client.onClose === "function") client.onClose();
    },
    isClosed() {
      return closed || socket.destroyed;
    },
    writableLength() {
      return socket.writableLength || 0;
    },
    lastActivityAt: Date.now(),
    onMessage: null,
    onClose: null,
  };

  function handleCompleteFrame(opcode, payload) {
    if (opcode === 0x08) {
      client.close();
      return;
    }
    if (opcode === 0x09) {
      // Respond to Ping with Pong and mark connection active
      client.lastActivityAt = Date.now();
      if (!closed && !socket.destroyed && socket.writable) {
        try {
          socket.write(encodeWsFrame(0x0a, payload));
        } catch {}
      }
      return;
    }
    if (opcode === 0x0a) {
      client.lastActivityAt = Date.now();
      return;
    }
    client.lastActivityAt = Date.now();
    if (typeof client.onMessage === "function") {
      client.onMessage(opcode, payload);
    }
  }

  socket.on("data", (chunk) => {
    if (recvBuffer.length + chunk.length > maxFrameBytes + 4096) {
      client.close();
      return;
    }
    recvBuffer = Buffer.concat([recvBuffer, chunk]);
    while (recvBuffer.length >= 2) {
      const b0 = recvBuffer[0];
      const b1 = recvBuffer[1];
      const fin = (b0 & 0x80) !== 0;
      const opcode = b0 & 0x0f;
      const masked = (b1 & 0x80) !== 0;
      let payloadLen = b1 & 0x7f;
      let offset = 2;

      if (payloadLen === 126) {
        if (recvBuffer.length < 4) return;
        payloadLen = recvBuffer.readUInt16BE(2);
        offset = 4;
      } else if (payloadLen === 127) {
        if (recvBuffer.length < 10) return;
        const bigLen = recvBuffer.readBigUInt64BE(2);
        if (bigLen > BigInt(maxFrameBytes)) {
          client.close();
          return;
        }
        payloadLen = Number(bigLen);
        offset = 10;
      }

      if (payloadLen > maxFrameBytes) {
        client.close();
        return;
      }

      const maskLen = masked ? 4 : 0;
      const totalFrameLen = offset + maskLen + payloadLen;
      if (recvBuffer.length < totalFrameLen) return;

      let payload = Buffer.from(recvBuffer.subarray(offset + maskLen, totalFrameLen));
      if (masked) {
        const maskKey = recvBuffer.subarray(offset, offset + 4);
        for (let i = 0; i < payload.length; i++) {
          payload[i] ^= maskKey[i & 3];
        }
      }

      recvBuffer = recvBuffer.subarray(totalFrameLen);

      if (opcode === 0x08 || opcode === 0x09 || opcode === 0x0a) {
        handleCompleteFrame(opcode, payload);
        continue;
      }

      if (opcode !== 0x00) {
        if (fin) {
          handleCompleteFrame(opcode, payload);
        } else {
          fragmentedOpcode = opcode;
          fragmentedChunks = [payload];
        }
      } else if (fragmentedOpcode !== 0) {
        fragmentedChunks.push(payload);
        if (fin) {
          const combined = Buffer.concat(fragmentedChunks);
          const op = fragmentedOpcode;
          fragmentedOpcode = 0;
          fragmentedChunks = [];
          handleCompleteFrame(op, combined);
        }
      }
    }
  });

  const markClosed = () => {
    if (!closed) {
      closed = true;
      if (typeof client.onClose === "function") client.onClose();
    }
  };
  socket.on("close", markClosed);
  socket.on("error", markClosed);
  socket.setNoDelay(true);
  socket.setKeepAlive(true, 15000);

  return client;
}

function acceptUpgrade(req, socket, maxFrameBytes = MAX_CALL_FRAME_BYTES) {
  const key = req.headers["sec-websocket-key"];
  if (!key) return null;
  const accept = crypto
    .createHash("sha1")
    .update(key + WS_GUID)
    .digest("base64");

  socket.write(
    [
      "HTTP/1.1 101 Switching Protocols",
      "Upgrade: websocket",
      "Connection: Upgrade",
      `Sec-WebSocket-Accept: ${accept}`,
      "\r\n",
    ].join("\r\n")
  );
  return createWsClient(socket, maxFrameBytes);
}

function handleCallSocket(urlObj, client, authenticatedUserId) {
  const callId = urlObj.searchParams.get("callId");
  const userId = authenticatedUserId;
  if (!callId || !userId) {
    client.close();
    return;
  }

  let room = callRooms.get(callId);
  if (!room) {
    room = new Map();
    callRooms.set(callId, room);
  }
  const prev = room.get(userId);
  if (prev && prev !== client) {
    prev.close();
  }
  if (!prev && room.size >= 2) {
    client.close();
    return;
  }
  room.set(userId, client);

  const pingInterval = setInterval(() => {
    if (client.isClosed()) return;
    if (Date.now() - client.lastActivityAt > WS_IDLE_TIMEOUT_MS) {
      client.close();
      return;
    }
    client.sendPing();
  }, 15000);
  if (typeof pingInterval.unref === "function") pingInterval.unref();

  let pktWindowStart = Date.now();
  let pktCount = 0;

  client.onMessage = (opcode, payload) => {
    if (opcode !== 0x02 || !payload || payload.length < 1) {
      client.close();
      return;
    }
    const now = Date.now();
    if (now - pktWindowStart >= 1000) {
      pktWindowStart = now;
      pktCount = 0;
    }
    pktCount += 1;
    if (pktCount > MAX_CALL_PKTS_PER_SEC) {
      client.close();
      return;
    }

    const pktType = payload[0];
    if (!VALID_CALL_PKT_TYPES.has(pktType)) {
      client.close();
      return;
    }

    if (pktType === PKT_PING) {
      // Echo back Pong immediately with original client timestamp
      const pong = Buffer.alloc(payload.length);
      payload.copy(pong);
      pong[0] = PKT_PONG;
      client.sendBinary(pong);
      return;
    }

    const r = callRooms.get(callId);
    if (!r) return;

    for (const [peerId, peerClient] of r.entries()) {
      if (peerId === userId || peerClient.isClosed()) continue;
      // On slow links (backlog > 96 KB), drop non-essential video frames cleanly while always delivering audio/ctrl
      if (pktType === PKT_VIDEO && peerClient.writableLength() > 96 * 1024) {
        continue;
      }
      peerClient.sendBinary(payload);
    }
  };

  client.onClose = () => {
    clearInterval(pingInterval);
    const r = callRooms.get(callId);
    if (r && r.get(userId) === client) {
      r.delete(userId);
      if (r.size === 0) {
        callRooms.delete(callId);
      }
    }
  };
}

async function defaultQueryPendingIncomingCall(userId) {
  try {
    const res = await pool.query(
      `SELECT id, call_type, status, caller_id, callee_id, caller_name, caller_avatar, caller_phone, started_at
       FROM public.active_calls
       WHERE callee_id = $1
         AND status IN ('calling', 'ringing')
         AND started_at >= NOW() - INTERVAL '60 seconds'
       ORDER BY started_at DESC
       LIMIT 1`,
      [userId]
    );
    if (res.rowCount === 0) return null;
    const call = res.rows[0];
    return {
      id: call.id,
      callType: call.call_type,
      status: call.status,
      callerId: call.caller_id,
      calleeId: call.callee_id,
      callerName: call.caller_name,
      callerAvatar: call.caller_avatar,
      callerPhone: call.caller_phone,
      startedAt: call.started_at
    };
  } catch {
    return null;
  }
}

function handleNotifySocket(urlObj, client, authenticatedUserId, options = {}) {
  const userId = authenticatedUserId;
  if (!userId) {
    client.close();
    return;
  }

  let subs = notifySubscribers.get(userId);
  if (!subs) {
    subs = new Set();
    notifySubscribers.set(userId, subs);
  }
  if (subs.size >= MAX_NOTIFY_CONNS_PER_USER) {
    const oldest = subs.values().next().value;
    if (oldest) {
      subs.delete(oldest);
      oldest.close();
    }
  }
  subs.add(client);

  const onMessageEvent = (msg) => {
    client.sendText(JSON.stringify({ type: "message", message: msg }));
  };
  const onStatusEvent = (payload) => {
    client.sendText(JSON.stringify({ type: "chat_status", ...payload }));
  };
  const onTypingEvent = (payload) => {
    client.sendText(JSON.stringify({ type: "typing", ...payload }));
  };
  const onCallEvent = (call) => {
    client.sendText(JSON.stringify({ type: "call_incoming", call }));
  };
  const onCallStatusEvent = (payload) => {
    client.sendText(JSON.stringify({ type: "call_status", ...payload }));
  };
  const onCallSignalEvent = (payload) => {
    client.sendText(JSON.stringify({ type: "call_signal", ...payload }));
  };
  const onCallEndedEvent = (payload) => {
    client.sendText(JSON.stringify({ type: "call_ended", ...payload }));
  };
  const onWebSessionRevoked = (payload) => {
    client.sendText(JSON.stringify({ type: "web_session_revoked", ...payload }));
  };
  const onRoutingSync = (routing) => {
    client.sendText(JSON.stringify({ type: "routing_sync", routing }));
  };

  realtimeEvents.on(`message:${userId}`, onMessageEvent);
  realtimeEvents.on(`status:${userId}`, onStatusEvent);
  realtimeEvents.on(`typing:${userId}`, onTypingEvent);
  realtimeEvents.on(`call_incoming:${userId}`, onCallEvent);
  realtimeEvents.on(`call_status:${userId}`, onCallStatusEvent);
  realtimeEvents.on(`call_signal:${userId}`, onCallSignalEvent);
  realtimeEvents.on(`call_ended:${userId}`, onCallEndedEvent);
  realtimeEvents.on(`web_session_revoked:${userId}`, onWebSessionRevoked);
  realtimeEvents.on("routing_sync:all", onRoutingSync);

  const queryPendingCall = typeof options.queryPendingCall === "function"
    ? options.queryPendingCall
    : defaultQueryPendingIncomingCall;

  // Replay any currently ringing call immediately upon WebSocket connect/reconnect
  Promise.resolve(queryPendingCall(userId))
    .then((pendingCall) => {
      if (pendingCall && !client.isClosed()) {
        client.sendText(JSON.stringify({ type: "call_incoming", call: pendingCall }));
      }
    })
    .catch(() => {});

  const pingInterval = setInterval(() => {
    if (client.isClosed()) return;
    if (Date.now() - client.lastActivityAt > WS_IDLE_TIMEOUT_MS) {
      client.close();
      return;
    }
    client.sendPing();
  }, 20000);
  if (typeof pingInterval.unref === "function") pingInterval.unref();

  client.onMessage = (opcode, payload) => {
    if (opcode !== 0x01 || !payload || payload.length > 256) {
      client.close();
      return;
    }
    try {
      const txt = payload.toString("utf8").trim();
      if (txt === "ping") {
        client.sendText("pong");
        return;
      }
      const parsed = JSON.parse(txt);
      if (parsed && parsed.type === "ping") {
        client.sendText(JSON.stringify({ type: "pong" }));
      }
    } catch {
      client.close();
    }
  };

  client.onClose = () => {
    clearInterval(pingInterval);
    realtimeEvents.removeListener(`message:${userId}`, onMessageEvent);
    realtimeEvents.removeListener(`status:${userId}`, onStatusEvent);
    realtimeEvents.removeListener(`typing:${userId}`, onTypingEvent);
    realtimeEvents.removeListener(`call_incoming:${userId}`, onCallEvent);
    realtimeEvents.removeListener(`call_status:${userId}`, onCallStatusEvent);
    realtimeEvents.removeListener(`call_signal:${userId}`, onCallSignalEvent);
    realtimeEvents.removeListener(`call_ended:${userId}`, onCallEndedEvent);
    realtimeEvents.removeListener(`web_session_revoked:${userId}`, onWebSessionRevoked);
    realtimeEvents.removeListener("routing_sync:all", onRoutingSync);
    const set = notifySubscribers.get(userId);
    if (set) {
      set.delete(client);
      if (set.size === 0) notifySubscribers.delete(userId);
    }
  };
}

function notifyCallEnded(callId, status = "ended") {
  const room = callRooms.get(String(callId));
  if (!room) return;
  const ctrl = Buffer.concat([
    Buffer.from([PKT_CTRL]),
    Buffer.from(JSON.stringify({ type: status, callId: String(callId) }), "utf8"),
  ]);
  for (const peerClient of room.values()) {
    if (!peerClient.isClosed()) {
      peerClient.sendBinary(ctrl);
    }
  }
}

function attachRealtimeWebSockets(server, options = {}) {
  if (!server || server._quackyWsAttached) return;
  server._quackyWsAttached = true;

  const authenticateUpgrade = typeof options.authenticateUpgrade === "function"
    ? options.authenticateUpgrade
    : defaultAuthenticateUpgrade;
  const authorizeCallParticipant = typeof options.authorizeCallParticipant === "function"
    ? options.authorizeCallParticipant
    : defaultAuthorizeCallParticipant;
  const queryPendingCall = typeof options.queryPendingCall === "function"
    ? options.queryPendingCall
    : defaultQueryPendingIncomingCall;

  server.on("upgrade", async (req, socket) => {
    try {
      const clientIp = (req.headers["x-forwarded-for"] || "").split(",")[0].trim() || (req.socket && req.socket.remoteAddress) || "unknown";
      if (!checkUpgradeRateLimit(clientIp)) {
        rejectUpgrade(socket, 429, "Too Many Requests");
        return;
      }

      if (!isWsOriginAllowed(req.headers && req.headers.origin, req)) {
        rejectUpgrade(socket, 403, "Forbidden");
        return;
      }

      const urlObj = new URL(req.url || "/", `http://${req.headers.host || "localhost"}`);
      if (urlObj.pathname !== "/ws/call" && urlObj.pathname !== "/ws/notify") {
        rejectUpgrade(socket, 404, "Not Found");
        return;
      }

      const authRes = await authenticateUpgrade(req);
      if (!authRes || !authRes.ok || !authRes.userId) {
        rejectUpgrade(socket, (authRes && authRes.status) || 401, (authRes && authRes.reason) || "Unauthorized");
        return;
      }

      const claimedUserId = urlObj.searchParams.get("userId");
      if (claimedUserId && String(claimedUserId) !== String(authRes.userId)) {
        rejectUpgrade(socket, 403, "Forbidden");
        return;
      }

      if (urlObj.pathname === "/ws/call") {
        const callId = urlObj.searchParams.get("callId");
        if (!callId) {
          rejectUpgrade(socket, 400, "Bad Request");
          return;
        }
        const callAuth = await authorizeCallParticipant(callId, authRes.userId);
        if (!callAuth || !callAuth.ok) {
          rejectUpgrade(socket, (callAuth && callAuth.status) || 403, (callAuth && callAuth.reason) || "Forbidden");
          return;
        }
        if (socket.destroyed) return;
        const client = acceptUpgrade(req, socket, MAX_CALL_FRAME_BYTES);
        if (client) handleCallSocket(urlObj, client, authRes.userId);
        else socket.destroy();
      } else {
        if (socket.destroyed) return;
        const client = acceptUpgrade(req, socket, MAX_NOTIFY_FRAME_BYTES);
        if (client) handleNotifySocket(urlObj, client, authRes.userId, { queryPendingCall });
        else socket.destroy();
      }
    } catch {
      rejectUpgrade(socket, 500, "Internal Server Error");
    }
  });
}

function closeRealtimeWebSockets() {
  for (const room of callRooms.values()) {
    for (const client of room.values()) {
      try {
        if (!client.isClosed()) client.close();
      } catch (_) {}
    }
    room.clear();
  }
  callRooms.clear();

  for (const set of notifySubscribers.values()) {
    for (const client of set) {
      try {
        if (!client.isClosed()) client.close();
      } catch (_) {}
    }
    set.clear();
  }
  notifySubscribers.clear();
}

module.exports = {
  attachRealtimeWebSockets,
  closeRealtimeWebSockets,
  notifyCallEnded,
  _internals: {
    wsUpgradeRateMap,
    callRooms,
    notifySubscribers,
  },
};

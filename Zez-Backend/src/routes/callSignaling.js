const express = require("express");
const { pool } = require("../db");
const { deviceAuth } = require("../middleware/deviceAuth");
const { webSessionAuth } = require("../middleware/webSessionAuth");
const { notifyCallEnded } = require("../services/callRelayWs");
const { dispatchRealtimeEvent } = require("../services/routingService");
const { getIceConfig, getStaticIceServers } = require("../services/iceConfigService");

const router = express.Router();

const callParticipantsCache = new Map();
const MAX_PARTICIPANTS_CACHE = 500;
const MAX_MEDIA_CACHE = 500;

function cacheCallParticipants(callId, callerId, calleeId) {
  const key = String(callId);
  if (callParticipantsCache.size >= MAX_PARTICIPANTS_CACHE) {
    const oldest = callParticipantsCache.keys().next().value;
    if (oldest !== undefined) callParticipantsCache.delete(oldest);
  }
  callParticipantsCache.set(key, { callerId: String(callerId), calleeId: String(calleeId) });
}

async function getCallParticipants(callId) {
  const key = String(callId);
  const cached = callParticipantsCache.get(key);
  if (cached) return cached;
  const res = await pool.query("SELECT caller_id, callee_id FROM public.active_calls WHERE id = $1", [callId]);
  if (res.rowCount === 0) return null;
  const entry = { callerId: String(res.rows[0].caller_id), calleeId: String(res.rows[0].callee_id) };
  cacheCallParticipants(key, entry.callerId, entry.calleeId);
  return entry;
}

async function verifyCallParticipant(callId, userId) {
  const participants = await getCallParticipants(callId);
  if (!participants) return { found: false, authorized: false, participants: null };
  const uid = String(userId);
  const authorized = participants.callerId === uid || participants.calleeId === uid;
  return { found: true, authorized, participants };
}

function requireCallUserAuth(req, res, next) {
  const authHeader = req.get("authorization") || "";
  if (/^Bearer\s+\S+/i.test(authHeader)) {
    return deviceAuth(req, res, async (authErr) => {
      if (authErr) return next(authErr);
      try {
        const userRes = await pool.query(
          "SELECT id FROM public.chat_users WHERE device_id = $1 ORDER BY last_seen DESC LIMIT 1",
          [req.deviceId]
        );
        const resolvedUserId = userRes.rows[0] ? String(userRes.rows[0].id) : null;
        if (!resolvedUserId) {
          return res.status(401).json({
            success: false,
            code: "CHAT_PROFILE_NOT_LINKED",
            error: "Register your chat profile with device authentication first."
          });
        }
        const isPeerLookup = req.method === "GET" && (req.path === "/frame" || req.path === "/audio");
        const claimedIds = [
          req.header("X-User-Id"),
          req.body && (req.body.userId || req.body.callerId || (req.path !== "/frame" && req.path !== "/audio" ? req.body.senderId : null)),
          !isPeerLookup && req.query ? req.query.userId : null
        ].filter(Boolean);
        for (const claimed of claimedIds) {
          if (String(claimed) !== resolvedUserId) {
            return res.status(403).json({
              success: false,
              code: "FORBIDDEN",
              error: "Authenticated user identity mismatch."
            });
          }
        }
        req.authenticatedUserId = resolvedUserId;
        return next();
      } catch (err) {
        return next(err);
      }
    });
  }

  return webSessionAuth(req, res, (webErr) => {
    if (webErr) return next(webErr);
    const resolvedUserId = String(req.authenticatedChatUserId);
    const isPeerLookup = req.method === "GET" && (req.path === "/frame" || req.path === "/audio");
    const claimedIds = [
      req.header("X-User-Id"),
      req.body && (req.body.userId || req.body.callerId || (req.path !== "/frame" && req.path !== "/audio" ? req.body.senderId : null)),
      !isPeerLookup && req.query ? req.query.userId : null
    ].filter(Boolean);
    for (const claimed of claimedIds) {
      if (String(claimed) !== resolvedUserId) {
        return res.status(403).json({
          success: false,
          code: "FORBIDDEN",
          error: "Authenticated user identity mismatch."
        });
      }
    }
    req.authenticatedUserId = resolvedUserId;
    return next();
  });
}

router.use(requireCallUserAuth);

/**
 * POST /api/call/initiate
 * Caller initiates a call (audio or video) to a callee
 */
router.post("/initiate", async (req, res, next) => {
  try {
    const callerId = req.authenticatedUserId;
    const { calleeId, callType = "audio" } = req.body || {};
    if (!calleeId) {
      return res.status(400).json({ success: false, error: "calleeId is required." });
    }
    const cleanCallType = String(callType || "audio").toLowerCase();
    if (cleanCallType !== "audio" && cleanCallType !== "video") {
      return res.status(400).json({ success: false, error: "callType must be audio or video." });
    }

    if (callerId === String(calleeId)) {
      return res.status(400).json({ success: false, error: "Cannot call yourself." });
    }

    // Auto-expire stale calling/ringing calls older than 60 seconds
    await pool.query(
      `UPDATE public.active_calls 
       SET status = 'missed', ended_at = NOW() 
       WHERE status IN ('calling', 'ringing') AND started_at < NOW() - INTERVAL '60 seconds'`
    );

    // Fetch caller user info
    const callerRes = await pool.query("SELECT id, name, avatar_url, phone_number FROM public.chat_users WHERE id = $1", [callerId]);
    if (callerRes.rowCount === 0) {
      return res.status(404).json({ success: false, error: "Caller not found." });
    }
    const caller = callerRes.rows[0];

    // Fetch callee user info
    const calleeRes = await pool.query("SELECT id, name, avatar_url, phone_number FROM public.chat_users WHERE id = $1", [calleeId]);
    if (calleeRes.rowCount === 0) {
      return res.status(404).json({ success: false, error: "Callee not found." });
    }
    const callee = calleeRes.rows[0];

    // Check if callee is currently in another active call
    const busyCheck = await pool.query(
      `SELECT id FROM public.active_calls 
       WHERE (callee_id = $1 OR caller_id = $1) AND status = 'connected'`,
      [calleeId]
    );
    if (busyCheck.rowCount > 0) {
      return res.json({ success: false, isBusy: true, error: "User is busy on another call." });
    }

    // Insert active call in 'calling' state until callee device confirms receipt ('ringing')
    const insertRes = await pool.query(
      `INSERT INTO public.active_calls 
       (caller_id, callee_id, call_type, status, caller_name, caller_avatar, caller_phone, started_at)
       VALUES ($1, $2, $3, 'calling', $4, $5, $6, NOW())
       RETURNING *`,
      [callerId, calleeId, cleanCallType, caller.name, caller.avatar_url, caller.phone_number]
    );

    const call = insertRes.rows[0];
    cacheCallParticipants(call.id, call.caller_id, call.callee_id);
    const callPayload = {
      id: call.id,
      callType: call.call_type,
      status: call.status,
      callerId: call.caller_id,
      calleeId: call.callee_id,
      callerName: call.caller_name,
      callerAvatar: call.caller_avatar,
      callerPhone: call.caller_phone,
      calleeName: callee.name,
      calleeAvatar: callee.avatar_url,
      calleePhone: callee.phone_number,
      startedAt: call.started_at
    };

    dispatchRealtimeEvent(`call_incoming:${calleeId}`, callPayload, req);

    res.status(201).json({
      success: true,
      call: callPayload,
      iceServers: getStaticIceServers()
    });
  } catch (err) {
    next(err);
  }
});

/**
 * GET /api/call/ice-config
 * Returns configured STUN/TURN ICE servers for peer-to-peer WebRTC media.
 */
router.get("/ice-config", async (_req, res, next) => {
  try {
    const cfg = await getIceConfig();
    res.json({
      success: true,
      ...cfg
    });
  } catch (err) {
    next(err);
  }
});

/**
 * GET /api/call/incoming?userId=...
 * Callee checks if someone is calling them
 */
router.get("/incoming", async (req, res, next) => {
  try {
    const userId = req.authenticatedUserId;

    // Expire stale calling/ringing calls
    await pool.query(
      `UPDATE public.active_calls 
       SET status = 'missed', ended_at = NOW() 
       WHERE status IN ('calling', 'ringing') AND started_at < NOW() - INTERVAL '60 seconds'`
    );

    const result = await pool.query(
      `SELECT * FROM public.active_calls 
       WHERE callee_id = $1 AND status IN ('calling', 'ringing') 
       ORDER BY started_at DESC LIMIT 1`,
      [userId]
    );

    if (result.rowCount === 0) {
      return res.json({ success: true, hasIncomingCall: false });
    }

    const call = result.rows[0];
    res.json({
      success: true,
      hasIncomingCall: true,
      call: {
        id: call.id,
        callType: call.call_type,
        status: call.status,
        callerId: call.caller_id,
        calleeId: call.callee_id,
        callerName: call.caller_name,
        callerAvatar: call.caller_avatar,
        callerPhone: call.caller_phone,
        startedAt: call.started_at
      }
    });
  } catch (err) {
    next(err);
  }
});

// Helper to log call outcome directly as a chat message in the conversation
async function logCallToChat(call, finalStatus, durationSeconds, req = null) {
  try {
    const callerId = call.caller_id;
    const calleeId = call.callee_id;
    if (!callerId || !calleeId) return;

    const [u1, u2] = callerId < calleeId ? [callerId, calleeId] : [calleeId, callerId];
    let convRes = await pool.query(
      "SELECT id FROM public.chat_conversations WHERE user1_id = $1 AND user2_id = $2",
      [u1, u2]
    );
    let convId;
    if (convRes.rowCount > 0) {
      convId = convRes.rows[0].id;
    } else {
      const createRes = await pool.query(
        `INSERT INTO public.chat_conversations (user1_id, user2_id, last_message_text, last_message_time)
         VALUES ($1, $2, '', NOW())
         ON CONFLICT (user1_id, user2_id) DO UPDATE SET user1_id = EXCLUDED.user1_id
         RETURNING id`,
        [u1, u2]
      );
      convId = createRes.rows[0].id;
    }

    const isVideo = (call.call_type || "").toLowerCase() === "video";
    const duration = durationSeconds || call.duration_seconds || 0;
    
    let text;
    if (finalStatus === "ended" && duration > 0) {
      const mins = Math.floor(duration / 60);
      const secs = duration % 60;
      const durStr = `${mins > 0 ? mins + 'm ' : ''}${secs}s`;
      text = isVideo ? `📹 Video call (${durStr})` : `📞 Voice call (${durStr})`;
    } else if (finalStatus === "rejected" || finalStatus === "busy") {
      text = isVideo ? `📹 Declined video call` : `📞 Declined voice call`;
    } else {
      text = isVideo ? `📹 Missed video call` : `📞 Missed voice call`;
    }

    // Avoid duplicate insertions if call end is called multiple times
    const existing = await pool.query(
      `SELECT id FROM public.chat_messages 
       WHERE conversation_id = $1 AND media_type = 'call_log' AND file_name = $2`,
      [convId, String(call.id)]
    );
    if (existing.rowCount > 0) return;

    const insertedCallMsg = await pool.query(
      `INSERT INTO public.chat_messages 
       (conversation_id, sender_id, receiver_id, message_text, media_type, file_name, file_size, mode, status, created_at)
       VALUES ($1, $2, $3, $4, 'call_log', $5, $6, 'normal', 'sent', NOW())
       RETURNING id, conversation_id, sender_id, receiver_id, message_text, media_type, file_name, file_size, mode, status, created_at`,
      [convId, callerId, calleeId, text, String(call.id), duration]
    );

    await pool.query(
      `UPDATE public.chat_conversations
       SET last_message_text = $1, last_message_time = NOW()
       WHERE id = $2`,
      [text, convId]
    );

    if (insertedCallMsg.rows[0]) {
      const msgPayload = insertedCallMsg.rows[0];
      dispatchRealtimeEvent(`message:${calleeId}`, msgPayload, req);
      dispatchRealtimeEvent(`message:${callerId}`, msgPayload, req);
    }
  } catch (e) {
    console.error("logCallToChat error:", e.message);
  }
}

/**
 * POST /api/call/ringing
 * Callee device acknowledges receipt and is actively ringing
 */
router.post("/ringing", async (req, res, next) => {
  try {
    const userId = req.authenticatedUserId;
    const { callId } = req.body || {};
    if (!callId) {
      return res.status(400).json({ success: false, error: "callId is required." });
    }
    const check = await verifyCallParticipant(callId, userId);
    if (!check.found) {
      return res.status(404).json({ success: false, error: "Call not found." });
    }
    if (check.participants.calleeId !== userId) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Only the callee can acknowledge ringing." });
    }
    const updateRes = await pool.query(
      `UPDATE public.active_calls
       SET status = 'ringing'
       WHERE id = $1 AND callee_id = $2 AND status = 'calling'
       RETURNING *`,
      [callId, userId]
    );
    if (updateRes.rowCount > 0) {
      const call = updateRes.rows[0];
      dispatchRealtimeEvent(`call_status:${call.caller_id}`, { callId: call.id, status: "ringing" }, req);
      return res.json({ success: true, callId: call.id, status: call.status });
    }
    const existing = await pool.query("SELECT id, status FROM public.active_calls WHERE id = $1", [callId]);
    if (existing.rowCount === 0) {
      return res.status(404).json({ success: false, error: "Call not found." });
    }
    res.json({ success: true, callId: existing.rows[0].id, status: existing.rows[0].status });
  } catch (err) {
    next(err);
  }
});

/**
 * POST /api/call/respond
 * Callee accepts, rejects, or reports busy
 */
router.post("/respond", async (req, res, next) => {
  try {
    const userId = req.authenticatedUserId;
    const { callId, action } = req.body || {};
    if (!callId || !action) {
      return res.status(400).json({ success: false, error: "callId and action are required." });
    }
    if (action !== "accept" && action !== "reject" && action !== "busy") {
      return res.status(400).json({ success: false, error: "Invalid call response action." });
    }

    const check = await verifyCallParticipant(callId, userId);
    if (!check.found) {
      return res.status(404).json({ success: false, error: "Call not found or already ended." });
    }
    if (check.participants.calleeId !== userId) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Only the callee can respond to this call." });
    }

    let newStatus = "rejected";
    let isConnected = false;
    if (action === "accept") {
      newStatus = "connected";
      isConnected = true;
    } else if (action === "busy") {
      newStatus = "busy";
    }

    const query = isConnected
      ? `UPDATE public.active_calls 
         SET status = 'connected', connected_at = NOW() 
         WHERE id = $1 AND callee_id = $2 AND status IN ('calling', 'ringing') RETURNING *`
      : `UPDATE public.active_calls 
         SET status = $2, ended_at = NOW() 
         WHERE id = $1 AND callee_id = $3 AND status IN ('calling', 'ringing') RETURNING *`;

    const values = isConnected ? [callId, userId] : [callId, newStatus, userId];
    const updateRes = await pool.query(query, values);

    if (updateRes.rowCount === 0) {
      return res.status(404).json({ success: false, error: "Call not found or already ended." });
    }

    const call = updateRes.rows[0];
    
    // Clean up in-memory media frame cache if not connected
    if (!isConnected) {
      clearCallCaches(callId);
      notifyCallEnded(callId, newStatus);
      dispatchRealtimeEvent(`call_ended:${call.caller_id}`, { callId: call.id, status: newStatus }, req);
      dispatchRealtimeEvent(`call_ended:${call.callee_id}`, { callId: call.id, status: newStatus }, req);
      await logCallToChat(call, newStatus, 0, req);
    } else {
      dispatchRealtimeEvent(
        `call_status:${call.caller_id}`,
        { callId: call.id, status: call.status, connectedAt: call.connected_at, isWebRtcCapable: true },
        req
      );
    }

    res.json({
      success: true,
      callId: call.id,
      status: call.status,
      connectedAt: call.connected_at,
      iceServers: isConnected ? getStaticIceServers() : undefined
    });
  } catch (err) {
    next(err);
  }
});

/**
 * POST /api/call/signal
 * Send WebRTC signaling payload (webrtc_ready, offer, answer, ice-candidate, ice-batch, media-state)
 */
router.post("/signal", async (req, res, next) => {
  try {
    const senderId = req.authenticatedUserId;
    const { callId, senderId: claimedSenderId, targetId, signalType, payload } = req.body || {};
    if (!callId || !targetId || !signalType) {
      return res.status(400).json({ success: false, error: "callId, targetId, signalType required." });
    }
    const cleanSignalType = String(signalType).trim();
    if (!cleanSignalType || cleanSignalType.length > 32) {
      return res.status(400).json({ success: false, error: "Invalid signalType." });
    }
    if (claimedSenderId && String(claimedSenderId) !== senderId) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Authenticated user identity mismatch." });
    }
    const payloadJson = JSON.stringify(payload || {});
    if (payloadJson.length > 65536) {
      return res.status(413).json({ success: false, error: "Signal payload too large." });
    }
    const check = await verifyCallParticipant(callId, senderId);
    if (!check.found) {
      return res.status(404).json({ success: false, error: "Call not found." });
    }
    if (!check.authorized) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Not a participant in this call." });
    }
    const expectedPeer = check.participants.callerId === senderId ? check.participants.calleeId : check.participants.callerId;
    if (String(targetId) !== expectedPeer) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Invalid signal target for this call." });
    }

    const insertRes = await pool.query(
      `INSERT INTO public.call_signals (call_id, sender_id, target_id, signal_type, payload)
       VALUES ($1, $2, $3, $4, $5)
       RETURNING id, created_at`,
      [callId, senderId, targetId, cleanSignalType, payloadJson]
    );
    const row = insertRes.rows && insertRes.rows[0];
    dispatchRealtimeEvent(
      `call_signal:${targetId}`,
      {
        id: row ? row.id : undefined,
        callId: String(callId),
        senderId: String(senderId),
        targetId: String(targetId),
        signalType: cleanSignalType,
        payload: payload || {},
        createdAt: row ? row.created_at : new Date().toISOString()
      },
      req
    );

    res.json({ success: true, id: row ? row.id : undefined });
  } catch (err) {
    next(err);
  }
});

/**
 * GET /api/call/signals?callId=...&userId=...
 * Poll for unread signals intended for this user
 */
router.get("/signals", async (req, res, next) => {
  try {
    const userId = req.authenticatedUserId;
    const { callId } = req.query || {};
    if (!callId) {
      return res.status(400).json({ success: false, error: "callId query param required." });
    }
    const check = await verifyCallParticipant(callId, userId);
    if (!check.found) {
      return res.status(404).json({ success: false, error: "Call not found." });
    }
    if (!check.authorized) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Not a participant in this call." });
    }

    const signalsRes = await pool.query(
      `SELECT id, sender_id, signal_type, payload, created_at 
       FROM public.call_signals 
       WHERE call_id = $1 AND target_id = $2 AND is_read = FALSE 
       ORDER BY id ASC`,
      [callId, userId]
    );

    if (signalsRes.rowCount > 0) {
      const ids = signalsRes.rows.map(r => r.id);
      await pool.query("UPDATE public.call_signals SET is_read = TRUE WHERE id = ANY($1)", [ids]);
    }

    res.json({
      success: true,
      signals: signalsRes.rows.map(r => ({
        id: r.id,
        senderId: r.sender_id,
        signalType: r.signal_type,
        payload: r.payload,
        createdAt: r.created_at
      }))
    });
  } catch (err) {
    next(err);
  }
});

/**
 * POST /api/call/end
 * End an active or ringing call
 */
router.post("/end", async (req, res, next) => {
  try {
    const userId = req.authenticatedUserId;
    const { callId, reason = "normal" } = req.body || {};
    if (!callId) {
      return res.status(400).json({ success: false, error: "callId is required." });
    }

    const check = await verifyCallParticipant(callId, userId);
    if (!check.found) {
      return res.status(404).json({ success: false, error: "Call not found." });
    }
    if (!check.authorized) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Only call participants can end this call." });
    }

    const updateRes = await pool.query(
      `UPDATE public.active_calls 
       SET status = 'ended', 
           ended_at = NOW(),
           duration_seconds = GREATEST(0, EXTRACT(EPOCH FROM (NOW() - COALESCE(connected_at, NOW())))::int)
       WHERE id = $1 AND (caller_id = $2 OR callee_id = $2) AND status IN ('calling', 'ringing', 'connected')
       RETURNING *`,
      [callId, userId]
    );

    if (updateRes.rowCount === 0) {
      return res.json({ success: true, message: "Call was already ended." });
    }

    const call = updateRes.rows[0];

    // Clean up in-memory media frame cache
    clearCallCaches(callId);
    notifyCallEnded(callId, "ended");
    dispatchRealtimeEvent(`call_ended:${call.caller_id}`, { callId: call.id, status: "ended" }, req);
    dispatchRealtimeEvent(`call_ended:${call.callee_id}`, { callId: call.id, status: "ended" }, req);

    // Automatically record call log entry into chat conversation
    await logCallToChat(call, "ended", call.duration_seconds, req);

    res.json({
      success: true,
      callId: call.id,
      status: "ended",
      durationSeconds: call.duration_seconds
    });
  } catch (err) {
    next(err);
  }
});

/**
 * GET /api/call/history?userId=...
 * Returns in-app voice and video call history for the user
 */
router.get("/history", async (req, res, next) => {
  try {
    const userId = req.authenticatedUserId;

    const query = `
      SELECT c.id, c.call_type, c.status, c.caller_id, c.callee_id,
             c.caller_name, c.caller_avatar, c.caller_phone,
             u_callee.name AS callee_name, u_callee.avatar_url AS callee_avatar, u_callee.phone_number AS callee_phone,
             c.started_at, c.connected_at, c.ended_at, c.duration_seconds
      FROM public.active_calls c
      LEFT JOIN public.chat_users u_callee ON c.callee_id = u_callee.id
      WHERE c.caller_id = $1 OR c.callee_id = $1
      ORDER BY c.started_at DESC
      LIMIT 100
    `;

    const result = await pool.query(query, [userId]);
    const calls = result.rows.map(r => {
      const isCaller = r.caller_id === userId;
      const peerId = isCaller ? r.callee_id : r.caller_id;
      const peerName = isCaller ? (r.callee_name || "TWING Contact") : (r.caller_name || "TWING Contact");
      const peerAvatar = isCaller ? r.callee_avatar : r.caller_avatar;
      const peerPhone = isCaller ? r.callee_phone : r.caller_phone;

      let direction = "incoming";
      if (isCaller) {
        direction = "outgoing";
      } else if (r.status === "missed" || r.status === "rejected") {
        direction = "missed";
      }

      return {
        id: r.id,
        callType: r.call_type || "audio",
        status: r.status,
        direction: direction,
        peerId: peerId,
        peerName: peerName,
        peerPhone: peerPhone,
        peerAvatar: peerAvatar,
        startedAt: r.started_at,
        durationSeconds: r.duration_seconds || 0
      };
    });

    res.json({
      success: true,
      calls: calls
    });
  } catch (err) {
    next(err);
  }
});

/**
 * GET /api/call/status?callId=...
 * Query status of an ongoing call
 */
router.get("/status", async (req, res, next) => {
  try {
    const userId = req.authenticatedUserId;
    const callId = req.query.callId;
    if (!callId) {
      return res.status(400).json({ success: false, error: "callId is required." });
    }

    const result = await pool.query("SELECT * FROM public.active_calls WHERE id = $1", [callId]);
    if (result.rowCount === 0) {
      return res.status(404).json({ success: false, error: "Call not found." });
    }

    const call = result.rows[0];
    if (String(call.caller_id) !== userId && String(call.callee_id) !== userId) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Not a participant in this call." });
    }
    res.json({
      success: true,
      status: call.status,
      callType: call.call_type,
      startedAt: call.started_at,
      connectedAt: call.connected_at,
      endedAt: call.ended_at,
      durationSeconds: call.duration_seconds
    });
  } catch (err) {
    next(err);
  }
});

// In-memory low-latency media frame and audio relay (cleaned up on call end)
const callMediaCache = new Map();
const callAudioCache = new Map();

function clearCallCaches(callId) {
  const prefix = `${callId}_`;
  for (const k of callMediaCache.keys()) {
    if (k.startsWith(prefix)) callMediaCache.delete(k);
  }
  for (const k of callAudioCache.keys()) {
    if (k.startsWith(prefix)) callAudioCache.delete(k);
  }
}

/**
 * POST /api/call/frame
 * Send video camera frame (JPEG Base64) to peer
 */
router.post("/frame", async (req, res, next) => {
  try {
    const senderId = req.authenticatedUserId;
    const { callId, senderId: claimedSenderId, frameBase64 } = req.body || {};
    if (!callId || !frameBase64) {
      return res.status(400).json({ success: false, error: "callId and frameBase64 required." });
    }
    if (claimedSenderId && String(claimedSenderId) !== senderId) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Authenticated user identity mismatch." });
    }
    if (typeof frameBase64 !== "string" || frameBase64.length > 2 * 1024 * 1024) {
      return res.status(413).json({ success: false, error: "Frame payload exceeds maximum size." });
    }
    const check = await verifyCallParticipant(callId, senderId);
    if (!check.found) return res.status(404).json({ success: false, error: "Call not found." });
    if (!check.authorized) return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Not a participant in this call." });

    if (callMediaCache.size >= MAX_MEDIA_CACHE) {
      const oldest = callMediaCache.keys().next().value;
      if (oldest !== undefined) callMediaCache.delete(oldest);
    }
    const key = `${callId}_${senderId}`;
    callMediaCache.set(key, {
      frame: frameBase64,
      time: Date.now()
    });
    res.json({ success: true });
  } catch (err) {
    next(err);
  }
});

/**
 * GET /api/call/frame?callId=...&senderId=...
 * Fetch latest video frame sent by peer
 */
router.get("/frame", async (req, res, next) => {
  try {
    const { callId, senderId } = req.query || {};
    if (!callId || !senderId) {
      return res.status(400).json({ success: false, error: "callId and senderId required." });
    }
    const check = await verifyCallParticipant(callId, req.authenticatedUserId);
    if (!check.found) return res.status(404).json({ success: false, error: "Call not found." });
    if (!check.authorized) return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Not a participant in this call." });

    const key = `${callId}_${senderId}`;
    const item = callMediaCache.get(key);
    if (!item || (Date.now() - item.time > 8000)) {
      return res.json({ success: true, hasFrame: false });
    }
    res.json({ success: true, hasFrame: true, frame: item.frame, timestamp: item.time });
  } catch (err) {
    next(err);
  }
});

/**
 * POST /api/call/audio
 * Fallback HTTP audio relay ring buffer (when WebSocket /ws/call is unavailable)
 */
router.post("/audio", async (req, res, next) => {
  try {
    const senderId = req.authenticatedUserId;
    const { callId, senderId: claimedSenderId, chunkBase64 } = req.body || {};
    if (!callId || !chunkBase64) {
      return res.status(400).json({ success: false, error: "callId and chunkBase64 required." });
    }
    if (claimedSenderId && String(claimedSenderId) !== senderId) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Authenticated user identity mismatch." });
    }
    if (typeof chunkBase64 !== "string" || chunkBase64.length > 256 * 1024) {
      return res.status(413).json({ success: false, error: "Audio chunk exceeds maximum size." });
    }
    const check = await verifyCallParticipant(callId, senderId);
    if (!check.found) return res.status(404).json({ success: false, error: "Call not found." });
    if (!check.authorized) return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Not a participant in this call." });

    const key = `${callId}_${senderId}`;
    let entry = callAudioCache.get(key);
    if (!entry) {
      if (callAudioCache.size >= MAX_MEDIA_CACHE) {
        const oldest = callAudioCache.keys().next().value;
        if (oldest !== undefined) callAudioCache.delete(oldest);
      }
      entry = { seq: 0, items: [] };
      callAudioCache.set(key, entry);
    }
    entry.seq += 1;
    entry.items.push({ seq: entry.seq, data: chunkBase64, time: Date.now() });
    if (entry.items.length > 16) {
      entry.items.splice(0, entry.items.length - 16);
    }
    res.json({ success: true, seq: entry.seq });
  } catch (err) {
    next(err);
  }
});

/**
 * GET /api/call/audio?callId=...&senderId=...&afterSeq=...
 * Fetch recent fallback audio chunks sent by peer
 */
router.get("/audio", async (req, res, next) => {
  try {
    const { callId, senderId, afterSeq } = req.query || {};
    if (!callId || !senderId) {
      return res.status(400).json({ success: false, error: "callId and senderId required." });
    }
    const check = await verifyCallParticipant(callId, req.authenticatedUserId);
    if (!check.found) return res.status(404).json({ success: false, error: "Call not found." });
    if (!check.authorized) return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Not a participant in this call." });

    const after = Number(afterSeq || 0);
    const key = `${callId}_${senderId}`;
    const entry = callAudioCache.get(key);
    if (!entry || entry.items.length === 0) {
      return res.json({ success: true, lastSeq: after, chunks: [] });
    }
    const now = Date.now();
    const valid = entry.items.filter(x => x.seq > after && (now - x.time <= 3000));
    const lastSeq = valid.length > 0 ? valid[valid.length - 1].seq : entry.seq;
    res.json({
      success: true,
      lastSeq,
      chunks: valid.map(x => x.data)
    });
  } catch (err) {
    next(err);
  }
});

module.exports = router;

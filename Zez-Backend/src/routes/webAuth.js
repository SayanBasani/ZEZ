const express = require("express");
const crypto = require("node:crypto");
const { pool } = require("../db");
const { deviceAuth } = require("../middleware/deviceAuth");
const { getClientIp } = require("../middleware/security");
const chatEventEmitter = require("../services/realtimeEvents");
const { waitUntil } = require("../utils/requestContext");
const {
  WEB_SESSION_TTL_DAYS,
  hashToken,
  setWebSessionCookie,
  clearWebSessionCookie,
  summarizeUserAgent,
  verifyCookieCsrf,
  resolveWebSession,
  webSessionAuth,
} = require("../middleware/webSessionAuth");

const router = express.Router();
const QR_TTL_SECONDS = 60;
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

function normalizePhone(raw) {
  if (!raw) return "";
  let digits = String(raw).replace(/\D/g, "");
  if (digits.startsWith("0091")) digits = digits.substring(4);
  else if (digits.length === 12 && digits.startsWith("91")) digits = digits.substring(2);
  else if (digits.length === 11 && digits.startsWith("0")) digits = digits.substring(1);
  return digits;
}

function constantTimeHexMatch(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  try {
    return crypto.timingSafeEqual(Buffer.from(a, "utf8"), Buffer.from(b, "utf8"));
  } catch {
    return false;
  }
}

async function resolvePhoneOrWebChatAuth(req, res, next) {
  const authHdr = req.get("authorization") || "";
  if (/^Bearer\s+\S+/i.test(authHdr)) {
    return deviceAuth(req, res, async (authErr) => {
      if (authErr) return next(authErr);
      try {
        const userRes = await pool.query(
          "SELECT id FROM public.chat_users WHERE device_id = $1 ORDER BY last_seen DESC LIMIT 1",
          [req.deviceId]
        );
        const resolvedUserId = userRes.rows[0] ? userRes.rows[0].id : null;
        if (!resolvedUserId) {
          return res.status(401).json({
            success: false,
            code: "CHAT_PROFILE_NOT_LINKED",
            error: "Register your chat profile with device authentication first.",
          });
        }
        req.authenticatedChatUserId = resolvedUserId;
        return next();
      } catch (err) {
        return next(err);
      }
    });
  }
  return webSessionAuth(req, res, next);
}

// 1. Create a rotating 60s QR challenge
// POST /api/chat/web/qr/create
router.post("/qr/create", async (req, res, next) => {
  try {
    const nonce = crypto.randomBytes(16).toString("base64url");
    const pollToken = crypto.randomBytes(24).toString("base64url");
    const nonceHash = hashToken(nonce);
    const pollHash = hashToken(pollToken);
    const ua = String(req.get("user-agent") || "").slice(0, 500);
    const ip = String((typeof getClientIp === "function" ? getClientIp(req) : req.ip) || "").slice(0, 120);
    const expiresAt = new Date(Date.now() + QR_TTL_SECONDS * 1000);

    // Opportunistically clean up stale expired challenges older than 1 hour
    waitUntil(pool.query("DELETE FROM public.web_qr_challenges WHERE expires_at < NOW() - INTERVAL '1 hour'"));

    const ins = await pool.query(
      `INSERT INTO public.web_qr_challenges (nonce_hash, browser_poll_hash, status, user_agent, ip_address, expires_at)
       VALUES ($1, $2, 'pending', $3, $4, $5)
       RETURNING challenge_id, expires_at`,
      [nonceHash, pollHash, ua, ip, expiresAt]
    );

    const row = ins.rows[0];
    const qrPayload = `quacky://link?cid=${row.challenge_id}&n=${nonce}`;

    return res.json({
      success: true,
      challengeId: row.challenge_id,
      nonce,
      pollToken,
      qrPayload,
      ttlSeconds: QR_TTL_SECONDS,
      expiresAt: row.expires_at,
    });
  } catch (err) {
    return next(err);
  }
});

// 2. Poll QR challenge status from browser (and mint HttpOnly cookie once approved)
// GET /api/chat/web/qr/:challengeId/status
router.get("/qr/:challengeId/status", async (req, res, next) => {
  try {
    const challengeId = String(req.params.challengeId || "").trim();
    const pollToken = String(req.get("x-poll-token") || req.query.pt || "").trim();
    if (!UUID_RE.test(challengeId) || !pollToken) {
      return res.status(400).json({ success: false, error: "Invalid QR challenge parameters." });
    }

    const qRes = await pool.query(
      `SELECT challenge_id, browser_poll_hash, status, user_agent, ip_address,
              approved_user_id, approved_device_id, expires_at
       FROM public.web_qr_challenges
       WHERE challenge_id = $1
       LIMIT 1`,
      [challengeId]
    );

    if (qRes.rowCount !== 1) {
      return res.status(404).json({ success: false, status: "expired", error: "QR challenge not found." });
    }

    const row = qRes.rows[0];
    const incomingPollHash = hashToken(pollToken);
    if (!constantTimeHexMatch(incomingPollHash, row.browser_poll_hash)) {
      return res.status(403).json({ success: false, error: "Invalid poll token." });
    }

    const isExpired = row.expires_at && new Date(row.expires_at).getTime() <= Date.now();
    if (row.status === "expired" || row.status === "consumed" || (row.status === "pending" && isExpired)) {
      if (row.status === "pending" && isExpired) {
        await pool.query("UPDATE public.web_qr_challenges SET status = 'expired' WHERE challenge_id = $1", [challengeId]);
      }
      return res.json({ success: true, status: row.status === "consumed" ? "consumed" : "expired" });
    }

    if (row.status === "pending") {
      return res.json({
        success: true,
        status: "pending",
        expiresAt: row.expires_at,
        remainingSeconds: Math.max(0, Math.ceil((new Date(row.expires_at).getTime() - Date.now()) / 1000)),
      });
    }

    if (row.status === "approved") {
      if (isExpired || !row.approved_user_id || !row.approved_device_id) {
        await pool.query("UPDATE public.web_qr_challenges SET status = 'expired' WHERE challenge_id = $1", [challengeId]);
        return res.json({ success: true, status: "expired" });
      }

      // Atomically consume approval once so replay never mints duplicate sessions
      const consumeRes = await pool.query(
        `UPDATE public.web_qr_challenges
         SET status = 'consumed'
         WHERE challenge_id = $1 AND status = 'approved'
         RETURNING approved_user_id, approved_device_id, user_agent, ip_address`,
        [challengeId]
      );
      if (consumeRes.rowCount !== 1) {
        return res.json({ success: true, status: "consumed" });
      }

      const rawSessionToken = crypto.randomBytes(32).toString("base64url");
      const sessionTokenHash = hashToken(rawSessionToken);
      const browserLabel = summarizeUserAgent(row.user_agent || req.get("user-agent"));
      const sessionExpiresAt = new Date(Date.now() + WEB_SESSION_TTL_DAYS * 24 * 60 * 60 * 1000);

      const sessIns = await pool.query(
        `INSERT INTO public.web_chat_sessions (
           user_id, phone_device_id, token_hash, browser_label, user_agent, ip_address, expires_at
         ) VALUES ($1, $2, $3, $4, $5, $6, $7)
         RETURNING id, browser_label, created_at, last_active_at, expires_at`,
        [
          row.approved_user_id,
          row.approved_device_id,
          sessionTokenHash,
          browserLabel,
          row.user_agent || "",
          row.ip_address || "",
          sessionExpiresAt,
        ]
      );

      const createdSession = sessIns.rows[0];
      await pool.query("UPDATE public.web_qr_challenges SET session_id = $1 WHERE challenge_id = $2", [
        createdSession.id,
        challengeId,
      ]).catch(() => {});

      const userRes = await pool.query(
        "SELECT id, phone_number, name, avatar_url, status_message, last_seen FROM public.chat_users WHERE id = $1 LIMIT 1",
        [row.approved_user_id]
      );

      setWebSessionCookie(res, rawSessionToken, req);

      return res.json({
        success: true,
        status: "authenticated",
        user: userRes.rows[0] || null,
        session: {
          id: createdSession.id,
          browserLabel: createdSession.browser_label,
          createdAt: createdSession.created_at,
          expiresAt: createdSession.expires_at,
        },
      });
    }

    return res.json({ success: true, status: row.status });
  } catch (err) {
    return next(err);
  }
});

// 3. Approve a pending QR challenge from the authenticated Android phone
// POST /api/chat/web/qr/approve
router.post("/qr/approve", resolvePhoneOrWebChatAuth, async (req, res, next) => {
  try {
    const challengeId = String((req.body && req.body.challengeId) || "").trim();
    const nonce = String((req.body && req.body.nonce) || "").trim();
    if (!UUID_RE.test(challengeId) || !nonce) {
      return res.status(400).json({ success: false, error: "challengeId and nonce are required." });
    }

    const qRes = await pool.query(
      `SELECT challenge_id, nonce_hash, status, user_agent, expires_at
       FROM public.web_qr_challenges
       WHERE challenge_id = $1
       LIMIT 1`,
      [challengeId]
    );
    if (qRes.rowCount !== 1) {
      return res.status(404).json({ success: false, error: "QR code not found or already expired." });
    }

    const row = qRes.rows[0];
    if (row.status !== "pending") {
      return res.status(409).json({ success: false, error: "QR code was already used or expired." });
    }
    if (row.expires_at && new Date(row.expires_at).getTime() <= Date.now()) {
      await pool.query("UPDATE public.web_qr_challenges SET status = 'expired' WHERE challenge_id = $1", [challengeId]);
      return res.status(410).json({ success: false, error: "QR code expired. Generate a fresh code on the browser." });
    }

    const incomingNonceHash = hashToken(nonce);
    if (!constantTimeHexMatch(incomingNonceHash, row.nonce_hash)) {
      return res.status(403).json({ success: false, error: "Invalid QR verification token." });
    }

    const upd = await pool.query(
      `UPDATE public.web_qr_challenges
       SET status = 'approved',
           approved_user_id = $2,
           approved_device_id = $3,
           approved_at = NOW()
       WHERE challenge_id = $1 AND status = 'pending' AND expires_at > NOW()
       RETURNING challenge_id, user_agent`,
      [challengeId, req.authenticatedChatUserId, req.deviceId]
    );

    if (upd.rowCount !== 1) {
      return res.status(409).json({ success: false, error: "QR code expired before approval completed." });
    }

    const userRes = await pool.query(
      "SELECT id, phone_number, name FROM public.chat_users WHERE id = $1 LIMIT 1",
      [req.authenticatedChatUserId]
    );

    return res.json({
      success: true,
      message: "Web session approved.",
      browserLabel: summarizeUserAgent(row.user_agent),
      user: userRes.rows[0] || null,
    });
  } catch (err) {
    return next(err);
  }
});

// 4. Inspect active Web Chat session (from HttpOnly cookie)
// GET /api/chat/web/session
router.get("/session", async (req, res, next) => {
  try {
    const session = await resolveWebSession(req);
    if (!session) {
      return res.status(401).json({ success: false, authenticated: false });
    }
    return res.json({
      success: true,
      authenticated: true,
      user: session.user,
      session: {
        id: session.sessionId,
        browserLabel: session.browserLabel,
        createdAt: session.createdAt,
        lastActiveAt: session.lastActiveAt,
        expiresAt: session.expiresAt,
      },
    });
  } catch (err) {
    return next(err);
  }
});

// 5. Log out current browser session
// POST /api/chat/web/logout
router.post("/logout", async (req, res, next) => {
  try {
    const csrf = verifyCookieCsrf(req);
    if (!csrf.ok) {
      return res.status(403).json({ success: false, code: "CSRF_FORBIDDEN", error: csrf.reason });
    }
    const session = await resolveWebSession(req);
    if (session) {
      await pool.query("UPDATE public.web_chat_sessions SET is_revoked = TRUE WHERE id = $1", [session.sessionId]);
      chatEventEmitter.emit(`web_session_revoked:${session.userId}`, { sessionId: session.sessionId });
    }
    clearWebSessionCookie(res, req);
    return res.json({ success: true, message: "Logged out from Quacky Web." });
  } catch (err) {
    return next(err);
  }
});

// 6. List linked browser sessions for authenticated user (phone OR web)
// GET /api/chat/web/devices
router.get("/devices", resolvePhoneOrWebChatAuth, async (req, res, next) => {
  try {
    const currentSessionId = req.webSessionId || null;
    const rows = await pool.query(
      `SELECT id, browser_label, ip_address, created_at, last_active_at, expires_at
       FROM public.web_chat_sessions
       WHERE user_id = $1
         AND is_revoked = FALSE
         AND expires_at > NOW()
       ORDER BY last_active_at DESC NULLS LAST`,
      [req.authenticatedChatUserId]
    );
    return res.json({
      success: true,
      devices: rows.rows.map((r) => ({
        id: r.id,
        browserLabel: r.browser_label || "Web Browser",
        ipAddress: r.ip_address || "",
        createdAt: r.created_at,
        lastActiveAt: r.last_active_at,
        expiresAt: r.expires_at,
        isCurrent: Boolean(currentSessionId && String(r.id) === String(currentSessionId)),
      })),
    });
  } catch (err) {
    return next(err);
  }
});

// 7. Revoke a specific linked browser session
// POST /api/chat/web/devices/:sessionId/revoke
router.post("/devices/:sessionId/revoke", resolvePhoneOrWebChatAuth, async (req, res, next) => {
  try {
    const sessionId = String(req.params.sessionId || "").trim();
    if (!UUID_RE.test(sessionId)) {
      return res.status(400).json({ success: false, error: "Invalid session ID." });
    }
    const upd = await pool.query(
      `UPDATE public.web_chat_sessions
       SET is_revoked = TRUE
       WHERE id = $1 AND user_id = $2
       RETURNING id`,
      [sessionId, req.authenticatedChatUserId]
    );
    if (upd.rowCount !== 1) {
      return res.status(404).json({ success: false, error: "Linked device not found." });
    }
    chatEventEmitter.emit(`web_session_revoked:${req.authenticatedChatUserId}`, { sessionId });
    if (req.webSessionId && String(req.webSessionId) === sessionId) {
      clearWebSessionCookie(res, req);
    }
    return res.json({ success: true, revokedSessionId: sessionId });
  } catch (err) {
    return next(err);
  }
});

// 8. Revoke all linked browser sessions for this user
// POST /api/chat/web/devices/revoke-all
router.post("/devices/revoke-all", resolvePhoneOrWebChatAuth, async (req, res, next) => {
  try {
    const upd = await pool.query(
      `UPDATE public.web_chat_sessions
       SET is_revoked = TRUE
       WHERE user_id = $1 AND is_revoked = FALSE
       RETURNING id`,
      [req.authenticatedChatUserId]
    );
    for (const r of upd.rows) {
      chatEventEmitter.emit(`web_session_revoked:${req.authenticatedChatUserId}`, { sessionId: r.id });
    }
    if (req.webSessionId) {
      clearWebSessionCookie(res, req);
    }
    return res.json({ success: true, revokedCount: upd.rowCount });
  } catch (err) {
    return next(err);
  }
});

// 9. Start or find a chat peer by phone number from Web Chat
// POST /api/chat/web/start-chat
router.post("/start-chat", webSessionAuth, async (req, res, next) => {
  try {
    const cleanPhone = normalizePhone(req.body && (req.body.phoneNumber || req.body.phone_number));
    if (!cleanPhone || cleanPhone.length < 6) {
      return res.status(400).json({ success: false, error: "Enter a valid phone number." });
    }

    const peerRes = await pool.query(
      `SELECT id, phone_number, name, avatar_url, status_message, last_seen
       FROM public.chat_users
       WHERE phone_number = $1
          OR RIGHT(REGEXP_REPLACE(phone_number, '\\D', '', 'g'), 10) = RIGHT($1, 10)
       LIMIT 1`,
      [cleanPhone]
    );
    if (peerRes.rowCount !== 1) {
      return res.status(404).json({
        success: false,
        error: "No registered Quacky user found with that phone number.",
      });
    }
    const peer = peerRes.rows[0];
    const myId = String(req.authenticatedChatUserId);
    const peerId = String(peer.id);
    const [u1, u2] = myId < peerId ? [myId, peerId] : [peerId, myId];

    const convRes = await pool.query(
      `INSERT INTO public.chat_conversations (user1_id, user2_id, last_message_text, last_message_time)
       VALUES ($1, $2, '', NOW())
       ON CONFLICT (user1_id, user2_id) DO UPDATE SET user1_id = EXCLUDED.user1_id
       RETURNING id`,
      [u1, u2]
    );

    return res.json({
      success: true,
      conversationId: convRes.rows[0].id,
      peer,
    });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;

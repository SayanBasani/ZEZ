const crypto = require("node:crypto");
const { pool } = require("../db");
const { isOriginAllowed } = require("../config/corsConfig");
const { waitUntil } = require("../utils/requestContext");

const WEB_SESSION_COOKIE_NAME = "quacky_web_sid";
const WEB_SESSION_TTL_DAYS = 30;

function parseCookies(cookieHeader) {
  const out = {};
  if (!cookieHeader || typeof cookieHeader !== "string") return out;
  const parts = cookieHeader.split(";");
  for (const part of parts) {
    const idx = part.indexOf("=");
    if (idx <= 0) continue;
    const key = part.slice(0, idx).trim();
    const val = part.slice(idx + 1).trim();
    if (!key) continue;
    try {
      out[key] = decodeURIComponent(val);
    } catch {
      out[key] = val;
    }
  }
  return out;
}

function hashToken(raw) {
  return crypto.createHash("sha256").update(String(raw)).digest("hex");
}

function isSecureRequest(req) {
  if (!req) return false;
  if (req.secure) return true;
  const xfProto = String((req.headers && req.headers["x-forwarded-proto"]) || "").toLowerCase();
  if (xfProto.includes("https")) return true;
  const origin = String((req.headers && (req.headers.origin || req.headers.referer)) || "").toLowerCase();
  return origin.startsWith("https://");
}

function buildSessionCookieHeader(token, req, maxAgeSeconds) {
  const parts = [
    `${WEB_SESSION_COOKIE_NAME}=${encodeURIComponent(token)}`,
    "Path=/",
    "HttpOnly",
    "SameSite=Lax",
    `Max-Age=${Math.max(0, Math.floor(maxAgeSeconds))}`,
  ];
  if (isSecureRequest(req)) {
    parts.push("Secure");
  }
  return parts.join("; ");
}

function setWebSessionCookie(res, token, req) {
  const maxAgeSeconds = WEB_SESSION_TTL_DAYS * 24 * 60 * 60;
  res.append("Set-Cookie", buildSessionCookieHeader(token, req, maxAgeSeconds));
}

function clearWebSessionCookie(res, req) {
  res.append("Set-Cookie", buildSessionCookieHeader("", req, 0));
}

function summarizeUserAgent(ua) {
  const s = String(ua || "");
  if (!s) return "Web Browser";
  let browser = "Browser";
  if (s.includes("Edg/")) browser = "Edge";
  else if (s.includes("OPR/") || s.includes("Opera")) browser = "Opera";
  else if (s.includes("Chrome/") && !s.includes("Chromium")) browser = "Chrome";
  else if (s.includes("Firefox/")) browser = "Firefox";
  else if (s.includes("Safari/") && !s.includes("Chrome/")) browser = "Safari";

  let os = "";
  if (s.includes("Windows")) os = "Windows";
  else if (s.includes("Android")) os = "Android";
  else if (s.includes("iPhone") || s.includes("iPad")) os = "iOS";
  else if (s.includes("Mac OS X")) os = "macOS";
  else if (s.includes("Linux")) os = "Linux";

  return os ? `${browser} · ${os}` : browser;
}

async function resolveWebSession(req) {
  const cookies = parseCookies(req && req.headers ? req.headers.cookie : "");
  const rawToken = cookies[WEB_SESSION_COOKIE_NAME];
  if (!rawToken || rawToken.length < 16) return null;

  const tokenHash = hashToken(rawToken);
  const res = await pool.query(
    `SELECT s.id AS session_id,
            s.user_id,
            s.phone_device_id,
            s.browser_label,
            s.created_at AS session_created_at,
            s.last_active_at,
            s.expires_at,
            u.phone_number,
            u.name,
            u.avatar_url,
            u.status_message,
            u.last_seen
     FROM public.web_chat_sessions s
     JOIN public.chat_users u ON u.id = s.user_id
     JOIN public.devices d ON d.id = s.phone_device_id
     WHERE s.token_hash = $1
       AND s.is_revoked = FALSE
       AND s.expires_at > NOW()
       AND d.registration_status = 'active'
     LIMIT 1`,
    [tokenHash]
  );

  if (res.rowCount !== 1) return null;
  const row = res.rows[0];

  // Throttle DB write on active web session requests (~30s)
  const lastActiveMs = row.last_active_at ? new Date(row.last_active_at).getTime() : 0;
  if (!lastActiveMs || Date.now() - lastActiveMs > 30000) {
    waitUntil(pool.query("UPDATE public.web_chat_sessions SET last_active_at = NOW() WHERE id = $1", [row.session_id]));
  }

  return {
    sessionId: row.session_id,
    userId: row.user_id,
    phoneDeviceId: row.phone_device_id,
    browserLabel: row.browser_label || "Web Browser",
    createdAt: row.session_created_at,
    lastActiveAt: row.last_active_at,
    expiresAt: row.expires_at,
    user: {
      id: row.user_id,
      phone_number: row.phone_number,
      name: row.name,
      avatar_url: row.avatar_url,
      status_message: row.status_message,
      last_seen: row.last_seen,
    },
  };
}

function verifyCookieCsrf(req) {
  if (!req) return { ok: true };
  const method = String(req.method || "GET").toUpperCase();
  if (method === "GET" || method === "HEAD" || method === "OPTIONS") {
    return { ok: true };
  }
  const fetchSite = String((req.headers && req.headers["sec-fetch-site"]) || "").toLowerCase();
  if (fetchSite === "cross-site") {
    return { ok: false, reason: "Cross-site state change blocked (Sec-Fetch-Site)." };
  }
  const origin = req.headers && req.headers.origin;
  if (origin) {
    if (!isOriginAllowed(origin, process.env, req)) {
      return { ok: false, reason: "Cross-origin state change blocked." };
    }
    const host = String((req.headers && req.headers.host) || "").toLowerCase();
    try {
      const originHost = new URL(origin).host.toLowerCase();
      if (host && originHost !== host && !isOriginAllowed(origin, process.env, req)) {
        return { ok: false, reason: "Origin mismatch on cookie session." };
      }
    } catch {
      return { ok: false, reason: "Malformed Origin header." };
    }
  }
  return { ok: true };
}

async function webSessionAuth(req, res, next) {
  try {
    const csrf = verifyCookieCsrf(req);
    if (!csrf.ok) {
      return res.status(403).json({
        success: false,
        code: "CSRF_FORBIDDEN",
        error: csrf.reason,
      });
    }
    const session = await resolveWebSession(req);
    if (!session) {
      return res.status(401).json({
        success: false,
        code: "WEB_SESSION_INVALID",
        error: "Web chat session expired or logged out. Please scan the QR code again.",
      });
    }
    req.webSession = session;
    req.webSessionId = session.sessionId;
    req.deviceId = session.phoneDeviceId;
    req.authenticatedChatUserId = session.userId;
    return next();
  } catch (err) {
    return next(err);
  }
}

module.exports = {
  WEB_SESSION_COOKIE_NAME,
  WEB_SESSION_TTL_DAYS,
  parseCookies,
  hashToken,
  setWebSessionCookie,
  clearWebSessionCookie,
  summarizeUserAgent,
  verifyCookieCsrf,
  resolveWebSession,
  webSessionAuth,
};

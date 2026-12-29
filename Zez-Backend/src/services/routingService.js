const crypto = require("node:crypto");
const { pool } = require("../db");
const realtimeEvents = require("./realtimeEvents");
const { waitUntil } = require("../utils/requestContext");

const DEFAULT_BACKEND_ROUTES = [
  {
    url: "https://zez-backend.sayanbasani1.workers.dev",
    label: "Cloudflare Edge Worker",
    supportsWs: false,
    isActive: true,
    isPrimary: true,
    priority: 10,
  },
  {
    url: "https://zez-chat-backend.onrender.com",
    label: "Render Primary",
    supportsWs: true,
    isActive: true,
    isPrimary: false,
    priority: 20,
  },
  {
    url: "https://zez-chat-backend0-1.onrender.com",
    label: "Render Backup 1",
    supportsWs: true,
    isActive: true,
    isPrimary: false,
    priority: 30,
  },
  {
    url: "https://zez-chat-backend-87vv.onrender.com",
    label: "Render Backup 2",
    supportsWs: true,
    isActive: true,
    isPrimary: false,
    priority: 40,
  },
];

const ROUTE_CACHE_TTL_MS = 60_000;
let cachedSnapshot = null;
let cachedAtMs = 0;
let inFlightLoad = null;

function normalizeRouteUrl(url) {
  if (!url) return "";
  let clean = String(url).trim();
  while (clean.endsWith("/")) {
    clean = clean.slice(0, -1);
  }
  return clean;
}

function validateHttpsRouteUrl(rawUrl) {
  if (!rawUrl || typeof rawUrl !== "string") {
    return { valid: false, error: "Backend URL is required." };
  }
  const trimmed = rawUrl.trim();
  if (!trimmed || /\s/.test(trimmed)) {
    return { valid: false, error: "Backend URL must not be empty or contain spaces." };
  }
  let parsed;
  try {
    parsed = new URL(trimmed);
  } catch (_) {
    return { valid: false, error: "Invalid backend URL format." };
  }
  if (parsed.protocol !== "https:") {
    return { valid: false, error: "Backend URL must use https:// protocol." };
  }
  if (parsed.username || parsed.password) {
    return { valid: false, error: "Backend URL must not include embedded credentials." };
  }
  if (!parsed.hostname || !parsed.hostname.includes(".")) {
    return { valid: false, error: "Backend URL must include a valid public hostname." };
  }
  return { valid: true, url: normalizeRouteUrl(parsed.origin) };
}

function invalidateRoutingCache() {
  cachedSnapshot = null;
  cachedAtMs = 0;
}

function buildFallbackSnapshot() {
  const routes = DEFAULT_BACKEND_ROUTES.map((r, idx) => ({
    id: idx + 1,
    url: r.url,
    label: r.label,
    supportsWs: r.supportsWs,
    isActive: r.isActive,
    isPrimary: r.isPrimary,
    priority: r.priority,
  }));
  const primary = routes.find((r) => r.isPrimary) || routes[0];
  const primaryWs = (primary && primary.supportsWs)
    ? primary
    : (routes.find((r) => r.supportsWs) || primary);
  return {
    activeBackendUrl: primary ? primary.url : DEFAULT_BACKEND_ROUTES[0].url,
    activeWsUrl: primaryWs ? primaryWs.url : DEFAULT_BACKEND_ROUTES[1].url,
    version: "default",
    routes,
  };
}

function mapRowToRoute(row) {
  return {
    id: Number(row.id),
    url: normalizeRouteUrl(row.url),
    label: row.label || "",
    supportsWs: row.supports_ws !== false,
    isActive: row.is_active !== false,
    isPrimary: row.is_primary === true,
    priority: Number.isFinite(Number(row.priority)) ? Number(row.priority) : 100,
  };
}

async function getRoutingSnapshot(options = {}) {
  const forceRefresh = options.forceRefresh === true;
  const now = Date.now();
  if (!forceRefresh && cachedSnapshot && (now - cachedAtMs) < ROUTE_CACHE_TTL_MS) {
    return cachedSnapshot;
  }
  if (inFlightLoad && !forceRefresh) {
    return inFlightLoad;
  }

  inFlightLoad = (async () => {
    try {
      const res = await pool.query(
        `SELECT id, url, label, supports_ws, is_active, is_primary, priority, updated_at
           FROM public.backend_routes
          WHERE is_active = TRUE
          ORDER BY is_primary DESC, priority ASC, id ASC`
      );
      if (!res.rows || res.rows.length === 0) {
        cachedSnapshot = buildFallbackSnapshot();
        cachedAtMs = Date.now();
        return cachedSnapshot;
      }

      const routes = res.rows.map(mapRowToRoute).filter((r) => r.url);
      if (routes.length === 0) {
        cachedSnapshot = buildFallbackSnapshot();
        cachedAtMs = Date.now();
        return cachedSnapshot;
      }

      const primary = routes.find((r) => r.isPrimary) || routes[0];
      const primaryWs = primary.supportsWs
        ? primary
        : (routes.find((r) => r.supportsWs) || primary);

      let maxUpdatedMs = 0;
      for (const row of res.rows) {
        const ts = row.updated_at ? new Date(row.updated_at).getTime() : 0;
        if (Number.isFinite(ts) && ts > maxUpdatedMs) maxUpdatedMs = ts;
      }

      cachedSnapshot = {
        activeBackendUrl: primary.url,
        activeWsUrl: primaryWs.url,
        version: maxUpdatedMs > 0 ? String(maxUpdatedMs) : "1",
        routes,
      };
      cachedAtMs = Date.now();
      return cachedSnapshot;
    } catch (_) {
      const fallback = cachedSnapshot || buildFallbackSnapshot();
      cachedSnapshot = fallback;
      cachedAtMs = Date.now();
      return fallback;
    } finally {
      inFlightLoad = null;
    }
  })();

  return inFlightLoad;
}

function getRelaySecret() {
  if (process.env.INTERNAL_RELAY_SECRET && process.env.INTERNAL_RELAY_SECRET.trim().length >= 16) {
    return process.env.INTERNAL_RELAY_SECRET.trim();
  }
  if (process.env.ADMIN_SESSION_SECRET && process.env.ADMIN_SESSION_SECRET.trim().length >= 16) {
    return crypto.createHash("sha256").update(`zez-relay:${process.env.ADMIN_SESSION_SECRET.trim()}`).digest("hex");
  }
  if (process.env.ADMIN_PASSWORD && process.env.ADMIN_PASSWORD.trim().length >= 6) {
    return crypto.createHash("sha256").update(`zez-relay:${process.env.ADMIN_PASSWORD.trim()}`).digest("hex");
  }
  if (process.env.DATABASE_URL && process.env.DATABASE_URL.trim().length > 0) {
    return crypto.createHash("sha256").update(`zez-relay-db:${process.env.DATABASE_URL.trim()}`).digest("hex");
  }
  return null;
}

function computeRelaySignature(timestampStr, rawBody) {
  const secret = getRelaySecret();
  if (!secret) return null;
  return crypto
    .createHmac("sha256", secret)
    .update(`${timestampStr}.${rawBody}`)
    .digest("hex");
}

function verifyRelaySignature(timestampStr, rawBody, providedSig) {
  if (!timestampStr || !providedSig) return false;
  const ts = Number(timestampStr);
  if (!Number.isFinite(ts) || Math.abs(Date.now() - ts) > 120_000) {
    return false;
  }
  const expected = computeRelaySignature(String(timestampStr), rawBody);
  if (!expected) return false;
  const a = Buffer.from(expected, "utf8");
  const b = Buffer.from(String(providedSig).trim(), "utf8");
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

function resolveRequestOrigin(req) {
  if (!req) return "";
  try {
    const rawHost = (req.headers && (req.headers["x-forwarded-host"] || req.headers.host)) || "";
    const host = String(rawHost).split(",")[0].trim().toLowerCase();
    if (!host) return "";
    const rawProto = (req.headers && req.headers["x-forwarded-proto"]) || req.protocol || "https";
    const proto = String(rawProto).split(",")[0].trim().toLowerCase() || "https";
    return normalizeRouteUrl(`${proto}://${host}`);
  } catch (_) {
    return "";
  }
}

async function postRelayToHost(targetBaseUrl, rawBody, timestampStr, sig) {
  const controller = typeof AbortController !== "undefined" ? new AbortController() : null;
  const timer = controller ? setTimeout(() => controller.abort(), 3500) : null;
  if (timer && typeof timer.unref === "function") timer.unref();
  try {
    await fetch(`${targetBaseUrl}/api/internal/realtime-relay`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Zez-Relay-Ts": timestampStr,
        "X-Zez-Relay-Sig": sig,
        "X-Zez-Relay-Hop": "1",
      },
      body: rawBody,
      signal: controller ? controller.signal : undefined,
    });
  } catch (_) {
    // Best-effort non-blocking cross-host push relay
  } finally {
    if (timer) clearTimeout(timer);
  }
}

/**
 * Emits a real-time event locally AND forwards it non-blocking across active WebSocket-capable hosts
 * so Cloudflare Worker / multi-Render HTTP mutations immediately wake sockets on the active WS host.
 */
function dispatchRealtimeEvent(eventName, payload, req = null) {
  if (!eventName) return;
  realtimeEvents.emit(eventName, payload);

  const secret = getRelaySecret();
  if (!secret || typeof fetch !== "function") return;
  if (req && req.headers && req.headers["x-zez-relay-hop"]) return;

  const sourceOrigin = resolveRequestOrigin(req);
  const rawBody = JSON.stringify({ eventName, payload });
  const timestampStr = String(Date.now());
  const sig = computeRelaySignature(timestampStr, rawBody);
  if (!sig) return;

  const promise = (async () => {
    const snapshot = await getRoutingSnapshot();
    const targets = snapshot.routes
      .filter((r) => r.supportsWs && r.url && r.url.toLowerCase() !== sourceOrigin)
      .map((r) => r.url);
    if (targets.length === 0) return;
    // Prioritize primary WS host first; relay to all active WS hosts in parallel
    await Promise.allSettled(targets.map((url) => postRelayToHost(url, rawBody, timestampStr, sig)));
  })();

  waitUntil(promise);
}

module.exports = {
  DEFAULT_BACKEND_ROUTES,
  ROUTE_CACHE_TTL_MS,
  normalizeRouteUrl,
  validateHttpsRouteUrl,
  mapRowToRoute,
  invalidateRoutingCache,
  getRoutingSnapshot,
  computeRelaySignature,
  verifyRelaySignature,
  dispatchRealtimeEvent,
};

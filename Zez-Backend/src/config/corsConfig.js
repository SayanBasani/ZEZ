const DEFAULT_ALLOWED_ORIGINS = [
  "https://zez-backend.sayanbasani1.workers.dev",
  "https://zez-chat-backend0-1.onrender.com",
  "https://zez-chat-backend.onrender.com",
  "https://zez-chat-backend-87vv.onrender.com",
];

/**
 * Normalizes a single HTTP(S) origin string (trims whitespace, strips trailing slash,
 * lowercases scheme/host). Returns null for malformed or non-HTTP(S) values.
 */
function normalizeOrigin(raw) {
  if (typeof raw !== "string") return null;
  const trimmed = raw.trim();
  if (!trimmed) return null;
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol !== "http:" && parsed.protocol !== "https:") {
      return null;
    }
    if (parsed.username || parsed.password || parsed.search || parsed.hash) {
      return null;
    }
    if (parsed.pathname !== "/" && parsed.pathname !== "") {
      return null;
    }
    return parsed.origin.toLowerCase();
  } catch (_) {
    return null;
  }
}

/**
 * Computes the effective CORS allowlist from defaults, RENDER_EXTERNAL_URL,
 * and CORS_ALLOWED_ORIGINS without relying on stale module-load state.
 */
function getAllowedOrigins(env = process.env) {
  const allowed = new Set();
  for (const def of DEFAULT_ALLOWED_ORIGINS) {
    const norm = normalizeOrigin(def);
    if (norm) allowed.add(norm);
  }
  if (env && env.RENDER_EXTERNAL_URL) {
    const normRender = normalizeOrigin(env.RENDER_EXTERNAL_URL);
    if (normRender) allowed.add(normRender);
  }
  const rawEnv = env && typeof env.CORS_ALLOWED_ORIGINS === "string" ? env.CORS_ALLOWED_ORIGINS : "";
  for (const entry of rawEnv.split(",")) {
    const norm = normalizeOrigin(entry);
    if (norm) allowed.add(norm);
  }
  return allowed;
}

/**
 * Computes the effective request origin (scheme + host) from proxy/request headers
 * so same-origin browser requests on Render or custom domains are always recognized.
 */
function getRequestOrigin(req) {
  if (!req || !req.headers) return null;
  const rawHost = (req.headers["x-forwarded-host"] || req.headers.host || "").toString().split(",")[0].trim();
  if (!rawHost) return null;
  const rawProto = (req.headers["x-forwarded-proto"] || req.protocol || "https").toString().split(",")[0].trim().toLowerCase();
  const proto = rawProto === "http" || rawProto === "https" ? rawProto : "https";
  return normalizeOrigin(`${proto}://${rawHost}`);
}

/**
 * Evaluates whether an incoming Origin header is permitted.
 * Missing Origin headers remain allowed for native mobile clients and server-to-server requests.
 * Same-origin requests matching the request's own Host/X-Forwarded-Host are also permitted.
 */
function isOriginAllowed(origin, env = process.env, req = null) {
  if (origin === undefined || origin === null || origin === "") {
    return true;
  }
  const normalized = normalizeOrigin(origin);
  if (!normalized) {
    return false;
  }
  if (/^https?:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/i.test(normalized)) {
    return true;
  }
  const requestOrigin = getRequestOrigin(req);
  if (requestOrigin && normalized === requestOrigin) {
    return true;
  }
  return getAllowedOrigins(env).has(normalized);
}

module.exports = {
  DEFAULT_ALLOWED_ORIGINS,
  normalizeOrigin,
  getAllowedOrigins,
  getRequestOrigin,
  isOriginAllowed,
};

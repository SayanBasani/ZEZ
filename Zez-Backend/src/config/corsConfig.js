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
 * Evaluates whether an incoming Origin header is permitted.
 * Missing Origin headers remain allowed for native mobile clients and server-to-server requests.
 */
function isOriginAllowed(origin, env = process.env) {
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
  return getAllowedOrigins(env).has(normalized);
}

module.exports = {
  DEFAULT_ALLOWED_ORIGINS,
  normalizeOrigin,
  getAllowedOrigins,
  isOriginAllowed,
};

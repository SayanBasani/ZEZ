/**
 * WebRTC STUN / TURN ICE configuration provider.
 * Supports:
 * - Default reliable public STUN servers (Google + Cloudflare)
 * - WEBRTC_ICE_SERVERS_JSON env JSON array
 * - TURN_URLS (comma-separated) + TURN_USERNAME + TURN_CREDENTIAL
 * - Optional ephemeral Cloudflare Realtime TURN credentials (CLOUDFLARE_TURN_TOKEN_ID + CLOUDFLARE_TURN_API_TOKEN)
 */

const DEFAULT_STUN_SERVERS = Object.freeze([
  { urls: ["stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302"] },
  { urls: ["stun:stun.cloudflare.com:3478"] },
]);

let cfTurnCache = {
  expiresAt: 0,
  iceServers: null,
};

function sanitizeIceServerEntry(entry) {
  if (!entry || typeof entry !== "object") return null;
  const rawUrls = entry.urls ?? entry.url;
  let urls = [];
  if (Array.isArray(rawUrls)) {
    urls = rawUrls.map((u) => String(u || "").trim()).filter((u) => /^(stuns?|turns?):/i.test(u));
  } else if (typeof rawUrls === "string") {
    urls = rawUrls
      .split(",")
      .map((u) => u.trim())
      .filter((u) => /^(stuns?|turns?):/i.test(u));
  }
  if (urls.length === 0) return null;

  const out = { urls: urls.length === 1 ? urls[0] : urls };
  if (entry.username !== undefined && entry.username !== null && String(entry.username).trim() !== "") {
    out.username = String(entry.username);
  }
  if (entry.credential !== undefined && entry.credential !== null && String(entry.credential) !== "") {
    out.credential = String(entry.credential);
  }
  return out;
}

function getStaticIceServers(env = process.env) {
  const servers = [];
  const seenKey = new Set();

  const pushUnique = (entry) => {
    const clean = sanitizeIceServerEntry(entry);
    if (!clean) return;
    const key = JSON.stringify([].concat(clean.urls)) + "|" + (clean.username || "");
    if (seenKey.has(key)) return;
    seenKey.add(key);
    servers.push(clean);
  };

  if (env.WEBRTC_ICE_SERVERS_JSON) {
    try {
      const parsed = JSON.parse(String(env.WEBRTC_ICE_SERVERS_JSON));
      if (Array.isArray(parsed)) {
        for (const item of parsed) pushUnique(item);
      }
    } catch (_) {}
  }

  if (env.TURN_URLS) {
    const urls = String(env.TURN_URLS)
      .split(",")
      .map((s) => s.trim())
      .filter((s) => /^(stuns?|turns?):/i.test(s));
    if (urls.length > 0) {
      pushUnique({
        urls,
        username: env.TURN_USERNAME || undefined,
        credential: env.TURN_CREDENTIAL || undefined,
      });
    }
  }

  for (const stun of DEFAULT_STUN_SERVERS) {
    pushUnique(stun);
  }

  return servers;
}

function hasTurnEntry(iceServers) {
  if (!Array.isArray(iceServers)) return false;
  return iceServers.some((s) => {
    const list = Array.isArray(s && s.urls) ? s.urls : [s && s.urls];
    return list.some((u) => /^turns?:/i.test(String(u || "")));
  });
}

async function fetchCloudflareTurnServers(env = process.env) {
  const tokenId = String(env.CLOUDFLARE_TURN_TOKEN_ID || "").trim();
  const apiToken = String(env.CLOUDFLARE_TURN_API_TOKEN || "").trim();
  if (!tokenId || !apiToken || typeof fetch !== "function") return null;

  const now = Date.now();
  if (cfTurnCache.iceServers && cfTurnCache.expiresAt > now) {
    return cfTurnCache.iceServers;
  }

  const controller = typeof AbortController !== "undefined" ? new AbortController() : null;
  const timer = controller ? setTimeout(() => controller.abort(), 2500) : null;
  if (timer && typeof timer.unref === "function") timer.unref();

  try {
    const res = await fetch(
      `https://rtc.live.cloudflare.com/v1/turn/keys/${encodeURIComponent(tokenId)}/credentials/generate-ice-servers`,
      {
        method: "POST",
        headers: {
          Authorization: `Bearer ${apiToken}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ ttl: 14400 }),
        signal: controller ? controller.signal : undefined,
      }
    );
    if (!res.ok) return null;
    const data = await res.json();
    const rawList = Array.isArray(data && data.iceServers)
      ? data.iceServers
      : data && data.iceServers
        ? [data.iceServers]
        : [];
    const cleaned = rawList.map(sanitizeIceServerEntry).filter(Boolean);
    if (cleaned.length > 0) {
      cfTurnCache = {
        iceServers: cleaned,
        expiresAt: now + 5 * 60 * 1000,
      };
      return cleaned;
    }
  } catch (_) {
    // Fall back silently to static STUN/TURN configuration
  } finally {
    if (timer) clearTimeout(timer);
  }
  return null;
}

async function getIceConfig(env = process.env) {
  const baseServers = getStaticIceServers(env);
  const cfTurn = await fetchCloudflareTurnServers(env);
  const iceServers = cfTurn && cfTurn.length > 0 ? [...cfTurn, ...baseServers] : baseServers;
  return {
    iceServers,
    iceTransportPolicy: env.WEBRTC_ICE_TRANSPORT_POLICY === "relay" ? "relay" : "all",
    ttlSeconds: 3600,
    hasTurn: hasTurnEntry(iceServers),
  };
}

function resetIceConfigCache() {
  cfTurnCache = { expiresAt: 0, iceServers: null };
}

module.exports = {
  DEFAULT_STUN_SERVERS,
  sanitizeIceServerEntry,
  getStaticIceServers,
  getIceConfig,
  hasTurnEntry,
  resetIceConfigCache,
};

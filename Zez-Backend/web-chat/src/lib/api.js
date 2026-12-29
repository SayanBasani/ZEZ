let unauthorizedHandler = null;

export function setUnauthorizedHandler(fn) {
  unauthorizedHandler = fn;
}

export async function apiFetch(url, options = {}) {
  const isFormData = options.body instanceof FormData;
  const headers = {
    ...(isFormData ? {} : { "Content-Type": "application/json" }),
    ...(options.headers || {}),
  };

  const res = await fetch(url, {
    credentials: "include",
    ...options,
    headers,
  });

  const data = await res.json().catch(() => ({}));

  if (
    res.status === 401 &&
    !String(url).includes("/qr/") &&
    !String(url).includes("/session") &&
    typeof unauthorizedHandler === "function"
  ) {
    unauthorizedHandler("Your web session was logged out.");
  }

  return { res, data };
}

export function isSafeMediaUrl(url) {
  if (typeof url !== "string") return null;
  const clean = url.trim();
  if (!clean) return null;
  if (clean.startsWith("/") && !clean.startsWith("//")) return clean;
  if (/^https?:\/\//i.test(clean)) return clean;
  return null;
}

export function parseReplyEnvelope(rawText) {
  const s = String(rawText || "");
  if (!s.startsWith("[reply:")) return { quoted: null, body: s };
  const nl = s.indexOf("]\n");
  if (nl < 0) return { quoted: null, body: s };
  const inner = s.slice(7, nl);
  const parts = inner.split("|");
  return {
    quoted: {
      sender: parts[0] || "Reply",
      snippet: parts[1] || "",
      mediaUrl: parts[2] || "",
    },
    body: s.slice(nl + 2),
  };
}

export function summarizeMessageText(rawText) {
  const parsed = parseReplyEnvelope(rawText);
  const body = (parsed.body || "").trim();
  if (body.startsWith("[game:") && body.endsWith("]")) return "Game Invite";
  if (body.startsWith("[game_end:") && body.endsWith("]")) return "Game Result";
  if (body.startsWith("[contact|") && body.endsWith("]")) return "Contact Card";
  return body || "Message";
}

export function playChime(kind = "msg") {
  try {
    const AudioCtx = window.AudioContext || window.webkitAudioContext;
    if (!AudioCtx) return;
    const ctx = new AudioCtx();
    const now = ctx.currentTime;
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = "sine";
    if (kind === "call") {
      osc.frequency.setValueAtTime(660, now);
      osc.frequency.setValueAtTime(880, now + 0.14);
      gain.gain.setValueAtTime(0.06, now);
      gain.gain.exponentialRampToValueAtTime(0.0001, now + 0.35);
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(now);
      osc.stop(now + 0.36);
    } else {
      osc.frequency.setValueAtTime(784, now);
      gain.gain.setValueAtTime(0.04, now);
      gain.gain.exponentialRampToValueAtTime(0.0001, now + 0.18);
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(now);
      osc.stop(now + 0.2);
    }
    setTimeout(() => ctx.close().catch(() => {}), 500);
  } catch {
    // Audio playback blocked by browser autoplay policy
  }
}

export function formatTime(iso) {
  if (!iso) return "";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return "";
  return d.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
}

export function formatRelativeDate(iso) {
  if (!iso) return "";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return "";
  const now = new Date();
  if (d.toDateString() === now.toDateString()) return formatTime(iso);
  const yesterday = new Date(now);
  yesterday.setDate(now.getDate() - 1);
  if (d.toDateString() === yesterday.toDateString()) return "Yesterday";
  return d.toLocaleDateString([], { month: "short", day: "numeric" });
}

export function formatDuration(seconds) {
  const sec = Math.max(0, Math.floor(seconds || 0));
  const mm = String(Math.floor(sec / 60)).padStart(2, "0");
  const ss = String(sec % 60).padStart(2, "0");
  return `${mm}:${ss}`;
}

export function getInitials(name = "") {
  const parts = String(name || "?").trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return "?";
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
}

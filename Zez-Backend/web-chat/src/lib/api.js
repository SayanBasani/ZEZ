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

const THEME_KEY = "quacky_web_theme";
const MUTE_KEY = "quacky_web_muted";

export function getStoredTheme() {
  try {
    const saved = localStorage.getItem(THEME_KEY);
    if (saved === "light" || saved === "dark") return saved;
  } catch {
    // ignore storage errors
  }
  return "dark";
}

export function applyTheme(theme) {
  const next = theme === "light" ? "light" : "dark";
  try {
    localStorage.setItem(THEME_KEY, next);
  } catch {
    // ignore
  }
  if (typeof document !== "undefined") {
    document.documentElement.classList.toggle("dark", next === "dark");
    const meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.setAttribute("content", next === "dark" ? "#0f172a" : "#ffffff");
  }
  return next;
}

export function getStoredMute() {
  try {
    return localStorage.getItem(MUTE_KEY) === "1";
  } catch {
    return false;
  }
}

export function saveMute(muted) {
  const next = Boolean(muted);
  try {
    localStorage.setItem(MUTE_KEY, next ? "1" : "0");
  } catch {
    // ignore
  }
  return next;
}

export async function copyTextToClipboard(text) {
  const val = String(text || "");
  if (!val) return false;
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(val);
      return true;
    }
  } catch {
    // fallback below
  }
  try {
    const ta = document.createElement("textarea");
    ta.value = val;
    ta.setAttribute("readonly", "");
    ta.style.position = "fixed";
    ta.style.opacity = "0";
    document.body.appendChild(ta);
    ta.select();
    const ok = document.execCommand("copy");
    document.body.removeChild(ta);
    return Boolean(ok);
  } catch {
    return false;
  }
}

export function isAutoMediaPlaceholder(body, mediaUrl) {
  if (!mediaUrl) return false;
  const trimmed = String(body || "").trim();
  return (
    !trimmed ||
    trimmed === "📷 Photo" ||
    trimmed === "🎥 Video" ||
    trimmed === "🎵 Audio" ||
    trimmed === "📎 Attachment" ||
    trimmed.startsWith("📄 ")
  );
}

export function getDateDividerKey(iso) {
  if (!iso) return "";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return "";
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

export function formatDateDivider(iso) {
  if (!iso) return "";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return "";
  const now = new Date();
  if (d.toDateString() === now.toDateString()) return "Today";
  const yesterday = new Date(now);
  yesterday.setDate(now.getDate() - 1);
  if (d.toDateString() === yesterday.toDateString()) return "Yesterday";
  const opts =
    d.getFullYear() === now.getFullYear()
      ? { weekday: "short", month: "short", day: "numeric" }
      : { month: "short", day: "numeric", year: "numeric" };
  return d.toLocaleDateString([], opts);
}

export function formatBytes(bytes) {
  const n = Number(bytes || 0);
  if (!Number.isFinite(n) || n <= 0) return "";
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
  return `${(n / (1024 * 1024)).toFixed(2)} MB`;
}

export function playChime(kind = "msg") {
  if (getStoredMute()) return;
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

/**
 * Client-side WebP compression using <canvas>.
 * Skips non-images, animated GIFs, SVGs, and falls back to original file
 * if the browser lacks WebP encoding or compression increases byte size.
 */
export async function compressImageToWebp(file, maxDim = 1600, quality = 0.82) {
  if (!file || typeof file.type !== "string") return file;
  const type = file.type.toLowerCase();
  if (!type.startsWith("image/") || type === "image/gif" || type === "image/svg+xml") {
    return file;
  }
  if (type === "image/webp" && file.size <= 350 * 1024) {
    return file;
  }

  let bitmap = null;
  try {
    bitmap = await createImageBitmap(file);
    let { width, height } = bitmap;
    if (width <= 0 || height <= 0) return file;

    if (width > maxDim || height > maxDim) {
      const scale = Math.min(maxDim / width, maxDim / height);
      width = Math.max(1, Math.round(width * scale));
      height = Math.max(1, Math.round(height * scale));
    }

    const canvas = document.createElement("canvas");
    canvas.width = width;
    canvas.height = height;
    const ctx = canvas.getContext("2d");
    if (!ctx) return file;
    ctx.drawImage(bitmap, 0, 0, width, height);

    const blob = await new Promise((resolve) => canvas.toBlob(resolve, "image/webp", quality));
    if (!blob || blob.size === 0 || blob.type !== "image/webp") return file;
    if (type === "image/webp" && blob.size >= file.size) return file;
    if (blob.size >= file.size && width === bitmap.width && height === bitmap.height) return file;

    const baseName = String(file.name || "image").replace(/\.[^.]+$/, "");
    return new File([blob], `${baseName}.webp`, { type: "image/webp", lastModified: Date.now() });
  } catch {
    return file;
  } finally {
    if (bitmap && typeof bitmap.close === "function") {
      try {
        bitmap.close();
      } catch {
        // ignore
      }
    }
  }
}

const express = require("express");
const path = require("path");
const fs = require("fs");
const multer = require("multer");
const { pool } = require("../db");
const b2Storage = require("../services/b2StorageService");
const { saveToStorageCache } = require("./storage");
const chatEventEmitter = require("../services/realtimeEvents");
const { dispatchRealtimeEvent, getRoutingSnapshot } = require("../services/routingService");
const { deviceAuth } = require("../middleware/deviceAuth");
const { resolveWebSession, webSessionAuth } = require("../middleware/webSessionAuth");
const { mapChatGameLifecycle, recordGameFailure } = require("../services/gameLifecycle");
const { waitUntil } = require("../utils/requestContext");

const router = express.Router();

// Ensure local upload storage directories exist (when running on Node host)
const isCfWorker = Boolean(globalThis.__CF_WORKER__);
const chatBaseDir = typeof __dirname !== "undefined" ? __dirname : (process.cwd ? process.cwd() : ".");
const mediaUploadDir = path.join(chatBaseDir, "../public/uploads/chat_media");
const avatarUploadDir = path.join(chatBaseDir, "../public/uploads/avatars");
if (!isCfWorker && !fs.existsSync(mediaUploadDir)) { try { fs.mkdirSync(mediaUploadDir, { recursive: true }); } catch (_) {} }
if (!isCfWorker && !fs.existsSync(avatarUploadDir)) { try { fs.mkdirSync(avatarUploadDir, { recursive: true }); } catch (_) {} }

const mediaStorage = isCfWorker
  ? multer.memoryStorage()
  : multer.diskStorage({
      destination: (_req, _file, cb) => cb(null, mediaUploadDir),
      filename: (_req, file, cb) => {
        const ext = path.extname(file.originalname).toLowerCase();
        const cleanExt = ext || ".bin";
        const unique = `media-${Date.now()}-${Math.random().toString(36).substring(2, 8)}${cleanExt}`;
        cb(null, unique);
      }
    });

const avatarStorage = isCfWorker
  ? multer.memoryStorage()
  : multer.diskStorage({
      destination: (_req, _file, cb) => cb(null, avatarUploadDir),
      filename: (_req, file, cb) => {
        const ext = path.extname(file.originalname).toLowerCase();
        const cleanExt = ext || ".jpg";
        const unique = `avatar-${Date.now()}-${Math.random().toString(36).substring(2, 8)}${cleanExt}`;
        cb(null, unique);
      }
    });

const uploadMedia = multer({
  storage: mediaStorage,
  limits: { fileSize: 50 * 1024 * 1024 } // 50MB max upload
});

const uploadAvatar = multer({
  storage: avatarStorage,
  limits: { fileSize: 10 * 1024 * 1024 } // 10MB max avatar
});

// In-memory typing & peer caches (only used on long-lived Node hosts)
const typingUsers = new Map();
const conversationPeers = new Map();

function rememberConversationPeers(conversationId, userA, userB) {
  if (!conversationId || !userA || !userB) return;
  if (conversationPeers.size > 5000) conversationPeers.clear();
  conversationPeers.set(String(conversationId), [String(userA), String(userB)]);
}

// Periodic purge of expired typing states (every 10s on long-lived Node host)
if (!isCfWorker) {
  const typingCleanupTimer = setInterval(() => {
    const now = Date.now();
    for (const [key, expiry] of typingUsers.entries()) {
      if (expiry <= now) {
        typingUsers.delete(key);
      }
    }
  }, 10000);
  if (typeof typingCleanupTimer.unref === "function") typingCleanupTimer.unref();
}

function normalizePhone(raw) {
  if (!raw) return "";
  let digits = String(raw).replace(/\D/g, "");
  // Indian phone number normalization: handle +91, 0091, 91, and leading 0
  if (digits.startsWith("0091")) {
    digits = digits.substring(4);
  } else if (digits.length === 12 && digits.startsWith("91")) {
    digits = digits.substring(2);
  } else if (digits.length === 11 && digits.startsWith("0")) {
    digits = digits.substring(1);
  }
  return digits;
}

// Enforce verified device OR HttpOnly web-session authentication and prevent caller-supplied userId impersonation
function requireChatUserAuth(req, res, next) {
  const authHeader = req.get("authorization") || "";
  if (/^Bearer\s+\S+/i.test(authHeader)) {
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
            error: "Register your chat profile with device authentication first."
          });
        }
        const claimedIds = [
          req.header("X-User-Id"),
          req.body && (req.body.userId || req.body.senderId),
          req.query && req.query.userId
        ].filter(Boolean);
        for (const claimed of claimedIds) {
          if (String(claimed) !== String(resolvedUserId)) {
            return res.status(403).json({
              success: false,
              code: "FORBIDDEN",
              error: "Authenticated user identity mismatch."
            });
          }
        }
        req.authenticatedChatUserId = resolvedUserId;
        return next();
      } catch (err) {
        return next(err);
      }
    });
  }

  return webSessionAuth(req, res, (webErr) => {
    if (webErr) return next(webErr);
    const resolvedUserId = req.authenticatedChatUserId;
    const claimedIds = [
      req.header("X-User-Id"),
      req.body && (req.body.userId || req.body.senderId),
      req.query && req.query.userId
    ].filter(Boolean);
    for (const claimed of claimedIds) {
      if (String(claimed) !== String(resolvedUserId)) {
        return res.status(403).json({
          success: false,
          code: "FORBIDDEN",
          error: "Authenticated user identity mismatch."
        });
      }
    }
    return next();
  });
}

function deviceOrWebAuth(req, res, next) {
  const authHeader = req.get("authorization") || "";
  if (/^Bearer\s+\S+/i.test(authHeader)) {
    return deviceAuth(req, res, next);
  }
  return webSessionAuth(req, res, next);
}

// 1. Register or update chat user (requires authenticated device Bearer token)
// POST /api/chat/register
router.post("/register", deviceAuth, async (req, res) => {
  try {
    const rawPhone = req.body.phone_number || req.body.phoneNumber;
    const rawName = req.body.name || req.body.displayName;
    const rawAvatar = req.body.avatar_url || req.body.avatarUrl;
    const rawStatus = req.body.status_message || req.body.statusMessage;

    if (!rawPhone || !rawName) {
      return res.status(400).json({ success: false, error: "Phone number and name are required." });
    }

    const cleanPhone = normalizePhone(rawPhone);
    const displayName = String(rawName).trim();
    const avatar = rawAvatar || null;
    const status = rawStatus || "Hey there! I am using Zez.";
    const linkedDeviceId = req.deviceId || null;

    // Check if user already exists by exact phone or matching last 10 digits (to merge +91 vs 10-digit)
    const existing = await pool.query(
      `SELECT id FROM public.chat_users 
       WHERE phone_number = $1 
          OR RIGHT(REGEXP_REPLACE(phone_number, '\\D', '', 'g'), 10) = RIGHT($1, 10)
       LIMIT 1`,
      [cleanPhone]
    );

    let query;
    let params;
    if (existing.rows.length > 0) {
      query = `
        UPDATE public.chat_users 
        SET phone_number = $1,
            name = $2,
            avatar_url = COALESCE($3, avatar_url),
            status_message = COALESCE($4, status_message),
            device_id = COALESCE($6, device_id),
            last_seen = NOW()
        WHERE id = $5
        RETURNING id, phone_number, name, avatar_url, status_message, last_seen, created_at;
      `;
      params = [cleanPhone, displayName, avatar, status, existing.rows[0].id, linkedDeviceId];
    } else {
      query = `
        INSERT INTO public.chat_users (phone_number, name, avatar_url, status_message, device_id, last_seen)
        VALUES ($1, $2, $3, $4, $5, NOW())
        ON CONFLICT (phone_number) 
        DO UPDATE SET 
          name = EXCLUDED.name,
          avatar_url = COALESCE(EXCLUDED.avatar_url, chat_users.avatar_url),
          status_message = COALESCE(EXCLUDED.status_message, chat_users.status_message),
          device_id = COALESCE(EXCLUDED.device_id, chat_users.device_id),
          last_seen = NOW()
        RETURNING id, phone_number, name, avatar_url, status_message, last_seen, created_at;
      `;
      params = [cleanPhone, displayName, avatar, status, linkedDeviceId];
    }

    const result = await pool.query(query, params);
    return res.json({ success: true, user: result.rows[0] });
  } catch (err) {
    console.error("Error in /api/chat/register:", err);
    return res.status(500).json({ error: "Internal server error registering user." });
  }
});

// 2. Get user profile (authenticated)
// GET /api/chat/profile/:idOrPhone
router.get("/profile/:idOrPhone", deviceOrWebAuth, async (req, res) => {
  try {
    const { idOrPhone } = req.params;
    const isUuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(idOrPhone);

    const query = isUuid
      ? "SELECT id, phone_number, name, avatar_url, status_message, last_seen FROM public.chat_users WHERE id = $1"
      : "SELECT id, phone_number, name, avatar_url, status_message, last_seen FROM public.chat_users WHERE phone_number = $1";

    const result = await pool.query(query, [isUuid ? idOrPhone : normalizePhone(idOrPhone)]);
    if (result.rows.length === 0) {
      return res.status(404).json({ error: "User not found." });
    }

    return res.json({ success: true, user: result.rows[0] });
  } catch (err) {
    console.error("Error in /api/chat/profile:", err);
    return res.status(500).json({ error: "Internal server error fetching profile." });
  }
});

// 3. Update user profile
// POST /api/chat/profile
router.post("/profile", deviceOrWebAuth, async (req, res) => {
  try {
    const { id, name, avatar_url, status_message } = req.body;
    if (!id) {
      return res.status(400).json({ error: "User id is required." });
    }
    if (req.authenticatedChatUserId && String(id) !== String(req.authenticatedChatUserId)) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Not authorized to update this profile." });
    }
    const ownerCheck = await pool.query("SELECT device_id FROM public.chat_users WHERE id = $1", [id]);
    if (ownerCheck.rows.length === 0) {
      return res.status(404).json({ error: "User not found." });
    }
    if (ownerCheck.rows[0].device_id && ownerCheck.rows[0].device_id !== req.deviceId) {
      return res.status(403).json({ success: false, error: "Not authorized to update this profile." });
    }

    const updates = [];
    const values = [id];
    let idx = 2;

    if (name !== undefined) {
      updates.push(`name = $${idx++}`);
      values.push(name.trim());
    }
    if (avatar_url !== undefined) {
      updates.push(`avatar_url = $${idx++}`);
      values.push(avatar_url);
    }
    if (status_message !== undefined) {
      updates.push(`status_message = $${idx++}`);
      values.push(status_message.trim());
    }

    updates.push(`last_seen = NOW()`);

    if (updates.length === 1) {
      return res.status(400).json({ error: "No fields to update." });
    }

    const query = `
      UPDATE public.chat_users 
      SET ${updates.join(", ")}
      WHERE id = $1
      RETURNING id, phone_number, name, avatar_url, status_message, last_seen;
    `;

    const result = await pool.query(query, values);
    if (result.rows.length === 0) {
      return res.status(404).json({ error: "User not found." });
    }

    return res.json({ success: true, user: result.rows[0] });
  } catch (err) {
    console.error("Error updating profile:", err);
    return res.status(500).json({ error: "Internal server error updating profile." });
  }
});

// 3c. Delete Chat User Account & Associated Data (Google Play Policy Compliance)
// POST /api/chat/account/delete or /api/chat/delete-account
router.post(["/account/delete", "/delete-account"], deviceAuth, async (req, res) => {
  try {
    const userId = req.body.userId || req.body.id;
    if (!userId) {
      return res.status(400).json({ error: "User id is required to delete account." });
    }
    const ownerCheck = await pool.query("SELECT device_id FROM public.chat_users WHERE id = $1", [userId]);
    if (ownerCheck.rows.length === 0) {
      return res.json({ success: true, deleted: false, message: "Chat account not found." });
    }
    if (ownerCheck.rows[0].device_id && ownerCheck.rows[0].device_id !== req.deviceId) {
      return res.status(403).json({ success: false, error: "Not authorized to delete this chat account." });
    }

    const result = await pool.query(
      "DELETE FROM public.chat_users WHERE id = $1 RETURNING id",
      [userId]
    );

    return res.json({
      success: true,
      deleted: result.rowCount > 0,
      message: "Chat account and associated data deleted successfully."
    });
  } catch (err) {
    console.error("Error in /api/chat/account/delete:", err);
    return res.status(500).json({ error: "Failed to delete chat account." });
  }
});

const BLOCKED_UPLOAD_EXTENSIONS = new Set([
  ".html", ".htm", ".xhtml", ".svg", ".js", ".mjs", ".cjs", ".jsx", ".ts",
  ".exe", ".dll", ".bat", ".cmd", ".sh", ".ps1", ".vbs", ".jar", ".msi", ".php"
]);

function readFileHeaderBytes(file, len = 12) {
  if (file.buffer && Buffer.isBuffer(file.buffer)) {
    return file.buffer.subarray(0, len);
  }
  if (file.path && fs.existsSync(file.path)) {
    const fd = fs.openSync(file.path, "r");
    try {
      const buf = Buffer.alloc(len);
      const bytesRead = fs.readSync(fd, buf, 0, len, 0);
      return buf.subarray(0, bytesRead);
    } finally {
      fs.closeSync(fd);
    }
  }
  return Buffer.alloc(0);
}

function hasValidImageMagicBytes(buf) {
  if (!buf || buf.length < 4) return false;
  // JPEG: FF D8 FF
  if (buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff) return true;
  // PNG: 89 50 4E 47
  if (buf[0] === 0x89 && buf[1] === 0x50 && buf[2] === 0x4e && buf[3] === 0x47) return true;
  // GIF: 47 49 46 38
  if (buf[0] === 0x47 && buf[1] === 0x49 && buf[2] === 0x46 && buf[3] === 0x38) return true;
  // WebP: RIFF....WEBP
  if (buf.length >= 12 && buf.subarray(0, 4).toString("ascii") === "RIFF" && buf.subarray(8, 12).toString("ascii") === "WEBP") return true;
  return false;
}

function validateChatUpload(file, { imagesOnly = false } = {}) {
  if (!file) return { ok: false, error: "No file uploaded." };
  const safeName = path.basename(String(file.originalname || "file")).replace(/[\r\n\x00-\x1f"]/g, "_");
  const ext = path.extname(safeName).toLowerCase();
  if (BLOCKED_UPLOAD_EXTENSIONS.has(ext)) {
    return { ok: false, error: `File extension '${ext}' is not permitted.` };
  }
  const mime = String(file.mimetype || "").toLowerCase();
  if (mime.includes("svg") || mime.includes("html") || mime.includes("javascript")) {
    return { ok: false, error: `MIME type '${mime}' is not permitted.` };
  }
  if (imagesOnly || mime.startsWith("image/")) {
    const hdr = readFileHeaderBytes(file, 12);
    if (!hasValidImageMagicBytes(hdr)) {
      return { ok: false, error: "Uploaded image failed file signature validation." };
    }
  }
  file.originalname = safeName;
  return { ok: true, safeName };
}

// 3b. Upload Chat Media (Images, Videos, Files, Audio) - Backblaze B2 Object Storage
// POST /api/chat/upload
router.post("/upload", deviceOrWebAuth, uploadMedia.single("file"), async (req, res) => {
  try {
    if (!req.file) {
      return res.status(400).json({ error: "No file uploaded." });
    }
    const validation = validateChatUpload(req.file, { imagesOnly: false });
    if (!validation.ok) {
      if (!isCfWorker && req.file.path) { try { fs.unlinkSync(req.file.path); } catch (_) {} }
      return res.status(400).json({ success: false, error: validation.error });
    }

    const mime = req.file.mimetype || "";
    let mediaType = "file";
    if (mime.startsWith("image/")) {
      mediaType = "image";
    } else if (mime.startsWith("video/")) {
      mediaType = "video";
    } else if (mime.startsWith("audio/")) {
      mediaType = "audio";
    }

    let relativeUrl;
    let objectKey = null;
    let storageProvider = "local";

    try {
      const uploadResult = await b2Storage.uploadFile({
        buffer: req.file.buffer,
        filePath: req.file.path,
        mimeType: mime || "application/octet-stream",
        category: mediaType === "video" ? "videos" : (mediaType === "image" ? "chat-media" : "documents"),
        originalName: req.file.originalname
      });
      objectKey = uploadResult.objectKey;
      relativeUrl = `/api/storage/file/${uploadResult.objectKey}`;
      storageProvider = "backblaze_b2";

      // Record in public.media_files
      await pool.query(
        `INSERT INTO public.media_files (
           storage_provider, bucket_name, object_key, original_file_name,
           mime_type, file_size, file_category, uploaded_by, upload_status, metadata
         ) VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10)
         ON CONFLICT (object_key) DO NOTHING`,
        [
          "backblaze_b2",
          uploadResult.bucketName,
          uploadResult.objectKey,
          req.file.originalname,
          mime || "application/octet-stream",
          req.file.size,
          mediaType === "video" ? "videos" : "chat-media",
          "user",
          "completed",
          JSON.stringify({ etag: uploadResult.etag })
        ]
      );

      if (!isCfWorker && req.file.path) {
        saveToStorageCache(uploadResult.objectKey, req.file.path);
        try { if (fs.existsSync(req.file.path)) fs.unlinkSync(req.file.path); } catch (_) {}
      }
    } catch (b2Err) {
      console.warn("Backblaze B2 upload error:", b2Err.message);
      if (isCfWorker || !req.file.filename) {
        return res.status(500).json({ error: "Cloud storage upload failed: " + b2Err.message });
      }
      relativeUrl = `/uploads/chat_media/${req.file.filename}`;
    }

    return res.json({
      success: true,
      url: relativeUrl,
      objectKey,
      fileName: req.file.originalname,
      fileSize: req.file.size,
      mediaType,
      storage: storageProvider
    });
  } catch (err) {
    console.error("Error in /api/chat/upload:", err);
    return res.status(500).json({ error: "Failed to upload chat media." });
  }
});

// 3c. Upload Chat User Profile Picture - Backblaze B2 Object Storage
// POST /api/chat/upload-avatar
router.post("/upload-avatar", requireChatUserAuth, uploadAvatar.single("avatar"), async (req, res) => {
  try {
    if (!req.file) {
      return res.status(400).json({ error: "No avatar image provided." });
    }
    const validation = validateChatUpload(req.file, { imagesOnly: true });
    if (!validation.ok) {
      if (!isCfWorker && req.file.path) { try { fs.unlinkSync(req.file.path); } catch (_) {} }
      return res.status(400).json({ success: false, error: validation.error });
    }

    const targetUserId = (req.body && req.body.userId) || req.authenticatedUserId;
    let relativeUrl;
    let objectKey = null;
    let storageProvider = "local";

    try {
      const uploadResult = await b2Storage.uploadFile({
        buffer: req.file.buffer,
        filePath: req.file.path,
        mimeType: req.file.mimetype || "image/jpeg",
        category: "avatars",
        originalName: req.file.originalname
      });
      objectKey = uploadResult.objectKey;
      relativeUrl = `/api/storage/file/${uploadResult.objectKey}`;
      storageProvider = "backblaze_b2";

      // Record in public.media_files
      await pool.query(
        `INSERT INTO public.media_files (
           user_id, storage_provider, bucket_name, object_key, original_file_name,
           mime_type, file_size, file_category, uploaded_by, upload_status, metadata
         ) VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11)
         ON CONFLICT (object_key) DO NOTHING`,
        [
          targetUserId || null,
          "backblaze_b2",
          uploadResult.bucketName,
          uploadResult.objectKey,
          req.file.originalname,
          req.file.mimetype || "image/jpeg",
          req.file.size,
          "avatars",
          "user",
          "completed",
          JSON.stringify({ etag: uploadResult.etag })
        ]
      );

      if (!isCfWorker && req.file.path) {
        saveToStorageCache(uploadResult.objectKey, req.file.path);
        try { if (fs.existsSync(req.file.path)) fs.unlinkSync(req.file.path); } catch (_) {}
      }
    } catch (b2Err) {
      console.warn("Backblaze B2 avatar upload error:", b2Err.message);
      if (isCfWorker || !req.file.filename) {
        return res.status(500).json({ error: "Cloud avatar upload failed: " + b2Err.message });
      }
      relativeUrl = `/uploads/avatars/${req.file.filename}`;
    }

    if (targetUserId) {
      await pool.query(
        "UPDATE public.chat_users SET avatar_url = $1, last_seen = NOW() WHERE id = $2",
        [relativeUrl, targetUserId]
      );
    }

    return res.json({
      success: true,
      url: relativeUrl,
      avatar_url: relativeUrl,
      objectKey,
      storage: storageProvider
    });
  } catch (err) {
    console.error("Error in /api/chat/upload-avatar:", err);
    return res.status(500).json({ error: "Failed to upload avatar." });
  }
});

// 3d. Direct Contact lookup or placeholder creation
// POST /api/chat/direct-contact
router.post("/direct-contact", deviceOrWebAuth, async (req, res) => {
  try {
    const { phone_number, name } = req.body;
    if (!phone_number) {
      return res.status(400).json({ error: "phone_number is required." });
    }
    const cleanPhone = normalizePhone(phone_number);
    const displayName = (name && String(name).trim()) || cleanPhone;

    // Check if user already exists with this phone or last 10 digits
    const existing = await pool.query(
      `SELECT id, phone_number, name, avatar_url, status_message, last_seen 
       FROM public.chat_users 
       WHERE phone_number = $1 
          OR RIGHT(REGEXP_REPLACE(phone_number, '\\D', '', 'g'), 10) = RIGHT($1, 10)
       LIMIT 1`,
      [cleanPhone]
    );

    if (existing.rows.length > 0) {
      return res.json({ success: true, user: existing.rows[0] });
    }

    const query = `
      INSERT INTO public.chat_users (phone_number, name)
      VALUES ($1, $2)
      ON CONFLICT (phone_number)
      DO UPDATE SET
        name = CASE WHEN chat_users.name = chat_users.phone_number THEN EXCLUDED.name ELSE chat_users.name END
      RETURNING id, phone_number, name, avatar_url, status_message, last_seen;
    `;
    const result = await pool.query(query, [cleanPhone, displayName]);
    return res.json({ success: true, user: result.rows[0] });
  } catch (err) {
    console.error("Error in /api/chat/direct-contact:", err);
    return res.status(500).json({ error: "Failed to resolve contact." });
  }
});

// 4. Match / Sync Contacts
// POST /api/chat/sync-contacts
router.post("/sync-contacts", requireChatUserAuth, async (req, res) => {
  try {
    const { phone_numbers, current_user_id } = req.body;
    if (!Array.isArray(phone_numbers)) {
      return res.status(400).json({ error: "phone_numbers must be an array." });
    }

    // Clean and normalize incoming numbers
    const cleanNumbers = phone_numbers.map(normalizePhone).filter(Boolean);
    if (cleanNumbers.length === 0) {
      return res.json({ registered: [], not_registered: [] });
    }

    // Build suffix matches for phone matching (to match both +919876543210 and 9876543210)
    // We search chat_users where phone_number IN (cleanNumbers) OR right 10 digits match
    const result = await pool.query(
      `SELECT id, phone_number, name, avatar_url, status_message, last_seen
       FROM public.chat_users
       WHERE phone_number = ANY($1::text[])
          OR RIGHT(phone_number, 10) = ANY(
               SELECT RIGHT(x, 10) FROM unnest($1::text[]) AS x WHERE LENGTH(x) >= 10
             )`,
      [cleanNumbers]
    );

    const registeredMap = new Map();
    for (const user of result.rows) {
      // Exclude current user from contact list
      if (current_user_id && user.id === current_user_id) continue;
      registeredMap.set(user.phone_number, user);
      if (user.phone_number.length >= 10) {
        registeredMap.set(user.phone_number.slice(-10), user);
      }
    }

    const registered = [];
    const notRegistered = [];
    const seenRegisteredIds = new Set();

    for (const num of phone_numbers) {
      const clean = normalizePhone(num);
      const last10 = clean.length >= 10 ? clean.slice(-10) : clean;
      const matchedUser = registeredMap.get(clean) || (last10 ? registeredMap.get(last10) : null);

      if (matchedUser) {
        if (!seenRegisteredIds.has(matchedUser.id)) {
          seenRegisteredIds.add(matchedUser.id);
          registered.push({
            ...matchedUser,
            contact_source_number: num
          });
        }
      } else {
        notRegistered.push(num);
      }
    }

    return res.json({ registered, not_registered: notRegistered });
  } catch (err) {
    console.error("Error in /api/chat/sync-contacts:", err);
    return res.status(500).json({ error: "Internal server error syncing contacts." });
  }
});

// Helper to find or create conversation between 2 users
async function getOrCreateConversation(userA, userB) {
  // Sort UUIDs to enforce unique constraint
  const [u1, u2] = userA < userB ? [userA, userB] : [userB, userA];

  let res = await pool.query(
    "SELECT id, user1_id, user2_id, is_secret_mode, secret_session_id, last_message_text, last_message_time, created_at FROM public.chat_conversations WHERE user1_id = $1 AND user2_id = $2",
    [u1, u2]
  );

  if (res.rows.length === 0) {
    res = await pool.query(
      `INSERT INTO public.chat_conversations (user1_id, user2_id, last_message_text, last_message_time)
       VALUES ($1, $2, '', NOW())
       ON CONFLICT (user1_id, user2_id) DO UPDATE SET user1_id = EXCLUDED.user1_id
       RETURNING id, user1_id, user2_id, is_secret_mode, secret_session_id, last_message_text, last_message_time, created_at`,
      [u1, u2]
    );
  }

  return res.rows[0];
}

// 4b. Get conversation mode
// GET /api/chat/conversation/:id/mode
router.get(["/conversation/:id/mode", "/conversations/:id/mode"], requireChatUserAuth, async (req, res) => {
  try {
    const convId = req.params.id;
    const authUserId = req.authenticatedChatUserId;
    const result = await pool.query(
      "SELECT id, user1_id, user2_id, is_secret_mode, secret_session_id, secret_mode_updated_at, secret_mode_by FROM public.chat_conversations WHERE id = $1",
      [convId]
    );
    if (result.rows.length === 0) {
      return res.status(404).json({ error: "Conversation not found." });
    }
    const row = result.rows[0];
    if (String(row.user1_id) !== String(authUserId) && String(row.user2_id) !== String(authUserId)) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Access denied. You are not a participant in this conversation." });
    }
    return res.json({
      success: true,
      conversationId: row.id,
      isSecretMode: !!row.is_secret_mode,
      secretSessionId: row.secret_session_id,
      secretModeUpdatedAt: row.secret_mode_updated_at,
      secretModeBy: row.secret_mode_by
    });
  } catch (err) {
    console.error("Error in GET /conversation/:id/mode:", err);
    return res.status(500).json({ error: "Failed to retrieve conversation mode." });
  }
});

// 4c. Set / Toggle conversation mode (Normal <-> Secret Mode)
// POST /api/chat/conversation/:id/mode
router.post(["/conversation/:id/mode", "/conversations/:id/mode"], requireChatUserAuth, async (req, res) => {
  try {
    const convId = req.params.id;
    const authUserId = req.authenticatedChatUserId;
    const { isSecretMode } = req.body || {};
    const modeBool = !!isSecretMode;

    const ownerCheck = await pool.query(
      "SELECT id, user1_id, user2_id FROM public.chat_conversations WHERE id = $1",
      [convId]
    );
    if (ownerCheck.rows.length === 0) {
      return res.status(404).json({ error: "Conversation not found." });
    }
    const conv = ownerCheck.rows[0];
    if (String(conv.user1_id) !== String(authUserId) && String(conv.user2_id) !== String(authUserId)) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Access denied. You are not a participant in this conversation." });
    }

    let query;
    let values;
    if (modeBool) {
      // Turning Secret Mode ON: generate a new secret_session_id
      query = `
        UPDATE public.chat_conversations 
        SET is_secret_mode = true,
            secret_session_id = gen_random_uuid(),
            secret_mode_updated_at = NOW(),
            secret_mode_by = $2
        WHERE id = $1 AND (user1_id = $2 OR user2_id = $2)
        RETURNING id, is_secret_mode, secret_session_id, secret_mode_updated_at, secret_mode_by;
      `;
      values = [convId, authUserId];
    } else {
      // Turning Secret Mode OFF
      query = `
        UPDATE public.chat_conversations 
        SET is_secret_mode = false,
            secret_mode_updated_at = NOW(),
            secret_mode_by = $2
        WHERE id = $1 AND (user1_id = $2 OR user2_id = $2)
        RETURNING id, is_secret_mode, secret_session_id, secret_mode_updated_at, secret_mode_by;
      `;
      values = [convId, authUserId];
    }

    const result = await pool.query(query, values);
    if (result.rows.length === 0) {
      return res.status(404).json({ error: "Conversation not found." });
    }
    const row = result.rows[0];
    return res.json({
      success: true,
      conversationId: row.id,
      isSecretMode: !!row.is_secret_mode,
      secretSessionId: row.secret_session_id,
      secretModeUpdatedAt: row.secret_mode_updated_at,
      secretModeBy: row.secret_mode_by
    });
  } catch (err) {
    console.error("Error in POST /conversation/:id/mode:", err);
    return res.status(500).json({ error: "Failed to toggle conversation mode." });
  }
});

// 5. Get conversations for user
// GET /api/chat/conversations?userId=...
router.get("/conversations", requireChatUserAuth, async (req, res) => {
  try {
    const { userId } = req.query;
    if (!userId) {
      return res.status(400).json({ error: "userId parameter is required." });
    }

    // Update user's last_seen and mark pending sent messages as delivered (registered via waitUntil on CF Workers)
    waitUntil(pool.query("UPDATE public.chat_users SET last_seen = NOW() WHERE id = $1", [userId]));
    waitUntil(pool.query(
      "UPDATE public.chat_messages SET status = 'delivered', updated_at = NOW() WHERE receiver_id = $1 AND status = 'sent'",
      [userId]
    ));

    const query = `
      SELECT 
        c.id AS conversation_id,
        c.last_message_text,
        c.last_message_time,
        c.created_at,
        c.is_secret_mode,
        c.secret_session_id,
        c.secret_mode_updated_at,
        CASE WHEN c.user1_id = $1::uuid AND c.user2_id = $1::uuid THEN $1::uuid
             WHEN c.user1_id = $1::uuid THEN u2.id
             ELSE u1.id END AS other_user_id,
        CASE WHEN c.user1_id = $1::uuid AND c.user2_id = $1::uuid THEN 'You (Message yourself)'
             WHEN c.user1_id = $1::uuid THEN u2.name
             ELSE u1.name END AS other_user_name,
        CASE WHEN c.user1_id = $1::uuid AND c.user2_id = $1::uuid THEN u1.phone_number
             WHEN c.user1_id = $1::uuid THEN u2.phone_number
             ELSE u1.phone_number END AS other_user_phone,
        CASE WHEN c.user1_id = $1::uuid AND c.user2_id = $1::uuid THEN u1.avatar_url
             WHEN c.user1_id = $1::uuid THEN u2.avatar_url
             ELSE u1.avatar_url END AS other_user_avatar,
        CASE WHEN c.user1_id = $1::uuid AND c.user2_id = $1::uuid THEN u1.last_seen
             WHEN c.user1_id = $1::uuid THEN u2.last_seen
             ELSE u1.last_seen END AS other_user_last_seen,
        COALESCE((
          SELECT COUNT(*)::int 
          FROM public.chat_messages m 
          WHERE m.conversation_id = c.id 
            AND m.receiver_id = $1::uuid 
            AND m.sender_id != $1::uuid
            AND m.status != 'read'
        ), 0) AS unread_count,
        lm.sender_id AS last_message_sender_id,
        lm.status AS last_message_status
      FROM public.chat_conversations c
      JOIN public.chat_users u1 ON c.user1_id = u1.id
      JOIN public.chat_users u2 ON c.user2_id = u2.id
      LEFT JOIN LATERAL (
        SELECT m.sender_id, m.status
        FROM public.chat_messages m
        WHERE m.conversation_id = c.id
          AND COALESCE(m.mode, 'normal') = 'normal'
          AND NOT (COALESCE(m.deleted_for_users, '[]'::jsonb) ? $1::uuid::text)
        ORDER BY m.created_at DESC
        LIMIT 1
      ) lm ON TRUE
      WHERE (c.user1_id = $1::uuid OR c.user2_id = $1::uuid)
        AND NOT (COALESCE(c.deleted_for_users, '[]'::jsonb) ? $1::uuid::text)
      ORDER BY c.last_message_time DESC NULLS LAST;
    `;

    const result = await pool.query(query, [userId]);
    return res.json({ success: true, conversations: result.rows });
  } catch (err) {
    console.error("Error in /api/chat/conversations:", err);
    return res.status(500).json({ error: "Internal server error fetching conversations." });
  }
});

// 6. Get messages for conversation
// GET /api/chat/messages?conversationId=...&userId=...&limit=50&before=...&mode=normal|secret&secretSessionId=...
router.get("/messages", requireChatUserAuth, async (req, res) => {
  try {
    const { conversationId, userId, otherUserId, limit = 50, before, mode = "normal", secretSessionId } = req.query;

    let convId = conversationId;
    let convRow = null;
    if (!convId && userId && otherUserId) {
      convRow = await getOrCreateConversation(userId, otherUserId);
      convId = convRow.id;
    } else if (convId) {
      const cRes = await pool.query(
        "SELECT id, is_secret_mode, secret_session_id, secret_mode_updated_at, user1_id, user2_id FROM public.chat_conversations WHERE id = $1",
        [convId]
      );
      if (cRes.rows.length > 0) {
        convRow = cRes.rows[0];
      } else {
        return res.status(404).json({ error: "Conversation not found." });
      }
    }

    if (!convId || !convRow) {
      return res.status(400).json({ error: "conversationId or (userId and otherUserId) required." });
    }

    // IDOR participant validation:
    // Requester must supply their userId and be a participant in this conversation.
    if (!userId) {
      return res.status(401).json({ error: "userId parameter is required to access messages." });
    }
    const cleanUid = String(userId).trim();
    if (convRow.user1_id !== cleanUid && convRow.user2_id !== cleanUid) {
      return res.status(403).json({ error: "Access denied. You are not a participant in this conversation." });
    }

    // Ephemeral Secret Mode rule:
    // If client requests secret mode without a secretSessionId (fresh launch / re-entry),
    // they get an empty message list (fresh blank screen as requested)
    if (mode === "secret" && !secretSessionId) {
      return res.json({
        success: true,
        conversation_id: convId,
        isSecretMode: convRow ? !!convRow.is_secret_mode : false,
        secretSessionId: convRow ? convRow.secret_session_id : null,
        messages: []
      });
    }

    const safeLimit = Math.min(Math.max(parseInt(limit, 10) || 50, 1), 200);
    const queryParams = [convId, safeLimit + 1];

    let userDeleteClause = "";
    if (userId) {
      queryParams.push(userId);
      userDeleteClause = `AND NOT (COALESCE(m.deleted_for_users, '[]'::jsonb) ? $${queryParams.length}::text)`;
    }

    let modeClause = "";
    if (mode === "secret") {
      queryParams.push(secretSessionId);
      modeClause = `AND m.mode = 'secret' AND m.secret_session_id = $${queryParams.length}`;
    } else {
      modeClause = `AND COALESCE(m.mode, 'normal') = 'normal'`;
    }

    let beforeClause = "";
    if (before) {
      queryParams.push(before);
      beforeClause = `AND m.created_at < $${queryParams.length}`;
    }

    const query = `
      SELECT 
        m.id,
        m.conversation_id,
        m.sender_id,
        m.receiver_id,
        CASE WHEN m.is_deleted_for_everyone THEN '🚫 This message was deleted' ELSE m.message_text END AS message_text,
        CASE WHEN m.is_deleted_for_everyone THEN NULL ELSE m.media_url END AS media_url,
        m.media_type,
        m.file_name,
        m.file_size,
        m.mode,
        m.secret_session_id,
        m.status,
        CASE WHEN m.is_deleted_for_everyone THEN NULL ELSE m.reaction END AS reaction,
        m.reply_to_id,
        m.is_deleted_for_everyone,
        m.created_at
      FROM public.chat_messages m
      WHERE m.conversation_id = $1
        ${userDeleteClause}
        ${modeClause}
        ${beforeClause}
      ORDER BY m.created_at DESC
      LIMIT $2;
    `;

    const targetPeerId = otherUserId || (convRow ? (String(convRow.user1_id) === cleanUid ? convRow.user2_id : convRow.user1_id) : null);
    const shouldLookupPeer = Boolean(targetPeerId && String(targetPeerId) !== cleanUid);

    const [result, peerRes] = await Promise.all([
      pool.query(query, queryParams),
      shouldLookupPeer
        ? pool.query("SELECT id, last_seen, name FROM public.chat_users WHERE id = $1", [targetPeerId])
        : Promise.resolve({ rows: [] }),
    ]);

    const hasMore = result.rows.length > safeLimit;
    const pageRows = hasMore ? result.rows.slice(0, safeLimit) : result.rows;

    // Auto mark received unread messages as 'read' only when unread rows actually exist in the fetched slice
    const hasUnread = pageRows.some(
      (m) => String(m.receiver_id) === cleanUid && m.status !== "read"
    );
    if (hasUnread) {
      await pool.query(
        `UPDATE public.chat_messages 
         SET status = 'read', updated_at = NOW() 
         WHERE conversation_id = $1 
           AND receiver_id = $2 
           AND status != 'read'`,
        [convId, userId]
      );
    }

    // Return in ascending chronological order for chat view
    const messages = pageRows.reverse();

    // Query peer status for accurate online / last seen indicator
    let peerStatus = null;
    if (peerRes.rows.length > 0) {
      const pRow = peerRes.rows[0];
      const isOnline = pRow.last_seen && (Date.now() - new Date(pRow.last_seen).getTime() < 12000);
      peerStatus = {
        userId: pRow.id,
        isOnline: !!isOnline,
        lastSeen: pRow.last_seen
      };
    }

    return res.json({
      success: true,
      timestamp: new Date().toISOString(),
      conversation_id: convId,
      isSecretMode: convRow ? !!convRow.is_secret_mode : false,
      secretSessionId: convRow ? convRow.secret_session_id : null,
      peer_status: peerStatus,
      has_more: hasMore,
      messages
    });
  } catch (err) {
    console.error("Error in /api/chat/messages:", err);
    return res.status(500).json({ error: "Internal server error fetching messages." });
  }
});

// 7. Send message
// POST /api/chat/messages/send or /api/chat/messages
router.post(["/messages/send", "/messages"], requireChatUserAuth, async (req, res) => {
  try {
    const sender_id = req.body.sender_id || req.body.senderId;
    const receiver_id = req.body.receiver_id || req.body.receiverId;
    const message_text = req.body.message_text ?? req.body.messageText;
    const media_url = req.body.media_url ?? req.body.mediaUrl;
    const media_type = req.body.media_type ?? req.body.mediaType;
    const file_name = req.body.file_name ?? req.body.fileName;
    const file_size = req.body.file_size ?? req.body.fileSize;
    const mode = req.body.mode || "normal";
    const secret_session_id = req.body.secret_session_id || req.body.secretSessionId;
    const rawReplyToId = req.body.reply_to_id ?? req.body.replyToId;
    const reply_to_id = rawReplyToId && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(String(rawReplyToId).trim())
      ? String(rawReplyToId).trim()
      : null;

    if (!sender_id || !receiver_id) {
      return res.status(400).json({ error: "sender_id and receiver_id are required." });
    }
    if (media_url !== undefined && media_url !== null && String(media_url).trim() !== "") {
      const mUrl = String(media_url).trim();
      if (!mUrl.startsWith("/") && !/^https?:\/\//i.test(mUrl)) {
        return res.status(400).json({ success: false, error: "Unsafe media URL scheme." });
      }
    }

    let finalMessageText = message_text ? String(message_text).trim() : "";
    if (!finalMessageText && media_url) {
      if (media_type === "image") finalMessageText = "📷 Photo";
      else if (media_type === "video") finalMessageText = "🎥 Video";
      else if (media_type === "audio") finalMessageText = "🎵 Audio";
      else finalMessageText = file_name ? `📄 ${file_name}` : "📎 Attachment";
    }

    if (!finalMessageText) {
      return res.status(400).json({ error: "message_text or media_url is required." });
    }

    // Get or create conversation
    const conversation = await getOrCreateConversation(sender_id, receiver_id);

    const isSecret = mode === "secret" || conversation.is_secret_mode;
    const finalMode = isSecret ? "secret" : "normal";
    const sessionUuid = isSecret ? (secret_session_id || conversation.secret_session_id) : null;
    const initialStatus = (sender_id === receiver_id) ? 'read' : 'sent';

    // Insert message
    const msgQuery = `
      INSERT INTO public.chat_messages (
        conversation_id, sender_id, receiver_id, message_text,
        media_url, media_type, file_name, file_size, mode, secret_session_id, status, reply_to_id
      )
      VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12)
      RETURNING id, conversation_id, sender_id, receiver_id, message_text,
                media_url, media_type, file_name, file_size, mode, secret_session_id, status, reply_to_id, created_at;
    `;

    const msgRes = await pool.query(msgQuery, [
      conversation.id,
      sender_id,
      receiver_id,
      finalMessageText,
      media_url || null,
      media_type || null,
      file_name || null,
      file_size ? parseInt(file_size, 10) : null,
      finalMode,
      sessionUuid,
      initialStatus,
      reply_to_id
    ]);

    const sentMessage = msgRes.rows[0];
    rememberConversationPeers(conversation.id, sender_id, receiver_id);

    // Parallelize conversation snippet update + sender info lookup to minimize DB round-trips
    const convUpdatePromise = (finalMode === "normal")
      ? pool.query(
          `UPDATE public.chat_conversations 
           SET last_message_text = $1, last_message_time = $2,
               deleted_for_users = '[]'::jsonb
           WHERE id = $3`,
          [sentMessage.message_text, sentMessage.created_at, conversation.id]
        )
      : Promise.resolve();

    const senderLookupPromise = pool.query(
      "SELECT name, phone_number FROM public.chat_users WHERE id = $1",
      [sender_id]
    ).catch(() => ({ rows: [] }));

    // Update sender last_seen non-blocking
    waitUntil(pool.query("UPDATE public.chat_users SET last_seen = NOW() WHERE id = $1", [sender_id]));

    const [, senderRes] = await Promise.all([convUpdatePromise, senderLookupPromise]);
    let enrichedMessage = { ...sentMessage };
    if (senderRes && senderRes.rows && senderRes.rows.length > 0) {
      enrichedMessage.sender_name = senderRes.rows[0].name;
      enrichedMessage.sender_phone = senderRes.rows[0].phone_number;
    }

    // Immediately dispatch real-time event across hosts to wake receiver's live socket (<100ms)
    dispatchRealtimeEvent(`message:${receiver_id}`, enrichedMessage, req);

    return res.json({ success: true, message: sentMessage });
  } catch (err) {
    console.error("Error in /api/chat/messages/send:", err);
    return res.status(500).json({ error: "Internal server error sending message." });
  }
});

/**
 * GET /api/chat/live-updates?userId=...&since=...
 * Real-time event-driven endpoint:
 * - Only returns unpushed messages (status = 'sent', or created_at > since), ordered ASC
 * - Marks fetched 'sent' messages as 'delivered' so it NEVER returns the same backlog in a spin loop
 * - Otherwise holds connection open up to 25s for sub-second push wake-up.
 */
router.get("/live-updates", requireChatUserAuth, async (req, res) => {
  try {
    const { userId, since } = req.query;
    if (!userId) {
      return res.status(400).json({ success: false, error: "userId query parameter is required." });
    }

    // 1. Check only truly unpushed incoming messages (status = 'sent' or newer than client's since cursor)
    try {
      let sinceDate = null;
      if (since) {
        const parsed = new Date(since);
        if (!isNaN(parsed.getTime()) && parsed.getTime() <= Date.now() + 2000) {
          sinceDate = parsed;
        }
      }

      const query = sinceDate
        ? `SELECT m.id, m.conversation_id, m.sender_id, m.receiver_id, m.message_text,
                  m.media_url, m.media_type, m.file_name, m.file_size, m.mode, m.secret_session_id,
                  m.status, m.reply_to_id, m.created_at, u.name AS sender_name, u.phone_number AS sender_phone
           FROM public.chat_messages m
           JOIN public.chat_users u ON m.sender_id = u.id
           WHERE m.receiver_id = $1 AND m.sender_id != $1
             AND (m.status = 'sent' OR (m.status != 'read' AND m.created_at > $2))
           ORDER BY m.created_at ASC
           LIMIT 20`
        : `SELECT m.id, m.conversation_id, m.sender_id, m.receiver_id, m.message_text,
                  m.media_url, m.media_type, m.file_name, m.file_size, m.mode, m.secret_session_id,
                  m.status, m.reply_to_id, m.created_at, u.name AS sender_name, u.phone_number AS sender_phone
           FROM public.chat_messages m
           JOIN public.chat_users u ON m.sender_id = u.id
           WHERE m.receiver_id = $1 AND m.sender_id != $1 AND m.status = 'sent'
           ORDER BY m.created_at ASC
           LIMIT 20`;

      const params = sinceDate ? [userId, sinceDate] : [userId];
      const unreadCheck = await pool.query(query, params);

      if (unreadCheck.rows.length > 0) {
        const ids = unreadCheck.rows.map(r => r.id);
        pool.query(
          "UPDATE public.chat_messages SET status = 'delivered', updated_at = NOW() WHERE id = ANY($1::uuid[]) AND status = 'sent'",
          [ids]
        ).catch(() => {});
        return res.json({ success: true, hasNew: true, messages: unreadCheck.rows });
      }
    } catch (dbErr) {
      console.warn("Error in unreadCheck for live-updates:", dbErr.message);
    }

    // 2. Check if there is an active ringing incoming call right now
    let activeCallPayload = null;
    try {
      const callRes = await pool.query(
        `SELECT id, call_type, status, caller_id, callee_id, caller_name, caller_avatar, caller_phone, started_at
         FROM public.active_calls
         WHERE callee_id = $1 AND status = 'ringing' AND started_at > NOW() - INTERVAL '60 seconds'
         ORDER BY started_at DESC LIMIT 1`,
        [userId]
      );
      if (callRes.rowCount > 0) {
        const c = callRes.rows[0];
        activeCallPayload = {
          id: c.id,
          callType: c.call_type,
          status: c.status,
          callerId: c.caller_id,
          calleeId: c.callee_id,
          callerName: c.caller_name,
          callerAvatar: c.caller_avatar,
          callerPhone: c.caller_phone,
          startedAt: c.started_at
        };
        return res.json({ success: true, hasNew: false, hasIncomingCall: true, incomingCall: activeCallPayload });
      }
    } catch (_) {}

    // 3. No unpushed messages or calls: hold connection and await instant push event (short wait on CF Worker)
    if (isCfWorker) {
      return res.json({ success: true, hasNew: false, timeout: true });
    }

    let finished = false;
    let timeoutId = null;

    const cleanupListeners = () => {
      if (timeoutId) clearTimeout(timeoutId);
      chatEventEmitter.removeListener(`message:${userId}`, onNewMessage);
      chatEventEmitter.removeListener(`call_incoming:${userId}`, onIncomingCall);
    };

    const onNewMessage = (msg) => {
      if (finished) return;
      finished = true;
      cleanupListeners();
      if (msg && msg.id && msg.status === "sent") {
        pool.query(
          "UPDATE public.chat_messages SET status = 'delivered', updated_at = NOW() WHERE id = $1 AND status = 'sent'",
          [msg.id]
        ).catch(() => {});
      }
      res.json({ success: true, hasNew: true, messages: [msg] });
    };

    const onIncomingCall = (callPayload) => {
      if (finished) return;
      finished = true;
      cleanupListeners();
      res.json({ success: true, hasNew: false, hasIncomingCall: true, incomingCall: callPayload });
    };

    chatEventEmitter.once(`message:${userId}`, onNewMessage);
    chatEventEmitter.once(`call_incoming:${userId}`, onIncomingCall);

    timeoutId = setTimeout(() => {
      if (finished) return;
      finished = true;
      cleanupListeners();
      res.json({ success: true, hasNew: false, timeout: true });
    }, 25000);

    req.on("close", () => {
      if (!finished) {
        finished = true;
        cleanupListeners();
      }
    });
  } catch (err) {
    console.error("Error in /api/chat/live-updates:", err);
    return res.status(500).json({ error: "Internal server error in live-updates." });
  }
});

// 7a-bis. Unified 3-in-1 lightweight delta pulse for fallback mode (chat + call + alarms + shared backend route)
// GET /api/chat/pulse?userId=...&since=...
router.get("/pulse", requireChatUserAuth, async (req, res) => {
  try {
    const userId = req.authenticatedUserId;
    const deviceId = req.deviceId || null;
    const since = req.query.since;

    let sinceDate = null;
    if (since) {
      const parsed = new Date(since);
      if (!isNaN(parsed.getTime()) && parsed.getTime() <= Date.now() + 2000) {
        sinceDate = parsed;
      }
    }

    const msgPromise = sinceDate
      ? pool.query(
          `SELECT 1 FROM public.chat_messages
           WHERE receiver_id = $1 AND sender_id != $1
             AND (status = 'sent' OR (status != 'read' AND created_at > $2))
           LIMIT 1`,
          [userId, sinceDate]
        ).catch(() => ({ rowCount: 0 }))
      : pool.query(
          `SELECT 1 FROM public.chat_messages
           WHERE receiver_id = $1 AND sender_id != $1 AND status = 'sent'
           LIMIT 1`,
          [userId]
        ).catch(() => ({ rowCount: 0 }));

    const callPromise = pool.query(
      `SELECT id FROM public.active_calls
       WHERE callee_id = $1 AND status IN ('calling', 'ringing')
         AND started_at > NOW() - INTERVAL '60 seconds'
       ORDER BY started_at DESC LIMIT 1`,
      [userId]
    ).catch(() => ({ rowCount: 0, rows: [] }));

    const alarmPromise = deviceId
      ? pool.query(
          `SELECT COUNT(*)::int AS cnt,
                  COALESCE(FLOOR(EXTRACT(EPOCH FROM MAX(updated_at)))::bigint, 0) AS max_ts
             FROM public.device_alarms
            WHERE device_id = $1`,
          [deviceId]
        ).catch(() => ({ rows: [{ cnt: 0, max_ts: 0 }] }))
      : Promise.resolve({ rows: [{ cnt: 0, max_ts: 0 }] });

    const [msgRes, callRes, alarmRes, routing] = await Promise.all([
      msgPromise,
      callPromise,
      alarmPromise,
      getRoutingSnapshot().catch(() => null),
    ]);

    const aRow = alarmRes.rows && alarmRes.rows[0] ? alarmRes.rows[0] : { cnt: 0, max_ts: 0 };
    const alarmsVersion = `${aRow.cnt || 0}:${aRow.max_ts || 0}`;

    return res.json({
      success: true,
      hasNewMessages: msgRes.rowCount > 0,
      hasIncomingCall: callRes.rowCount > 0,
      incomingCallId: callRes.rowCount > 0 ? callRes.rows[0].id : null,
      alarmsVersion,
      routing,
    });
  } catch (err) {
    console.error("Error in /api/chat/pulse:", err);
    return res.status(500).json({ success: false, error: "Internal server error in pulse." });
  }
});

// 7b. Update typing indicator status
// POST /api/chat/typing
// Body: { conversationId, userId, isTyping }
router.post("/typing", requireChatUserAuth, async (req, res) => {
  try {
    const conversationId = req.body.conversationId || req.body.conversation_id;
    const userId = req.body.userId || req.body.user_id || req.authenticatedUserId;
    const isTyping = req.body.isTyping !== undefined ? Boolean(req.body.isTyping) : true;
    if (!conversationId || !userId) {
      return res.status(400).json({ error: "conversationId and userId are required." });
    }
    const key = `${conversationId}:${userId}`;
    if (isTyping) {
      typingUsers.set(key, Date.now() + 4000); // active for 4 seconds
    } else {
      typingUsers.delete(key);
    }
    let peers = conversationPeers.get(String(conversationId));
    if (!peers) {
      const convRow = await pool.query(
        "SELECT user1_id, user2_id FROM public.chat_conversations WHERE id = $1 LIMIT 1",
        [conversationId]
      ).catch(() => ({ rows: [] }));
      if (convRow.rows && convRow.rows.length > 0) {
        rememberConversationPeers(conversationId, convRow.rows[0].user1_id, convRow.rows[0].user2_id);
        peers = conversationPeers.get(String(conversationId));
      }
    }
    if (peers) {
      for (const pId of peers) {
        if (String(pId) !== String(userId)) {
          dispatchRealtimeEvent(`typing:${pId}`, {
            conversation_id: String(conversationId),
            sender_id: String(userId),
            is_typing: isTyping,
          }, req);
        }
      }
    }
    return res.json({ success: true, isTyping });
  } catch (err) {
    console.error("Error in /api/chat/typing:", err);
    return res.status(500).json({ error: "Failed to update typing status." });
  }
});

// 8. Poll for new messages / status updates
// GET /api/chat/poll?userId=...&since=...&conversationId=...
router.get("/poll", requireChatUserAuth, async (req, res) => {
  try {
    const { userId, since, conversationId } = req.query;
    if (!userId) {
      return res.status(400).json({ error: "userId is required." });
    }

    let sinceDate;
    if (since) {
      const parsed = new Date(since);
      // Guard against client clock skew: if client time is > 2 seconds into the future, fallback to last 30s
      if (isNaN(parsed.getTime()) || parsed.getTime() > (Date.now() + 2000)) {
        sinceDate = new Date(Date.now() - 30000);
      } else {
        // Apply a 5-second overlap safety buffer so clock drifts or same-millisecond messages aren't skipped
        sinceDate = new Date(parsed.getTime() - 5000);
      }
    } else {
      sinceDate = new Date(Date.now() - 30000);
    }

    // Update last_seen non-blocking via waitUntil on CF Workers
    waitUntil(pool.query("UPDATE public.chat_users SET last_seen = NOW() WHERE id = $1", [userId]));

    // Build parallelized queries (merges conversation_mode + peer_status into a single JOIN query)
    const incomingPromise = pool.query(
      `SELECT id, conversation_id, sender_id, receiver_id, 
              CASE WHEN is_deleted_for_everyone THEN '🚫 This message was deleted' ELSE message_text END AS message_text,
              CASE WHEN is_deleted_for_everyone THEN NULL ELSE media_url END AS media_url,
              media_type, file_name, file_size, mode, secret_session_id, status,
              CASE WHEN is_deleted_for_everyone THEN NULL ELSE reaction END AS reaction,
              reply_to_id,
              is_deleted_for_everyone,
              created_at
       FROM public.chat_messages
       WHERE receiver_id = $1 
         AND NOT (COALESCE(deleted_for_users, '[]'::jsonb) ? $1::text)
         AND (created_at >= $2 OR updated_at >= $2)
       ORDER BY created_at ASC`,
      [userId, sinceDate]
    );

    const statusQuery = conversationId
      ? `
        SELECT id, conversation_id, status, reaction, is_deleted_for_everyone,
               CASE WHEN is_deleted_for_everyone THEN '🚫 This message was deleted' ELSE message_text END AS message_text
        FROM public.chat_messages
        WHERE conversation_id = $1 
          AND (sender_id = $2 OR receiver_id = $2) 
          AND (COALESCE(updated_at, created_at) >= $3 OR created_at >= $3)
        ORDER BY created_at DESC
        LIMIT 100
      `
      : `
        SELECT id, conversation_id, status, reaction, is_deleted_for_everyone,
               CASE WHEN is_deleted_for_everyone THEN '🚫 This message was deleted' ELSE message_text END AS message_text
        FROM public.chat_messages
        WHERE (sender_id = $1 OR receiver_id = $1) AND (COALESCE(updated_at, created_at) > $2 OR created_at > $2)
      `;
    const statusParams = conversationId ? [conversationId, userId, sinceDate] : [userId, sinceDate];
    const statusPromise = pool.query(statusQuery, statusParams);

    const convAndPeerPromise = conversationId
      ? pool.query(
          `SELECT c.id, c.is_secret_mode, c.secret_session_id, c.secret_mode_updated_at, c.secret_mode_by,
                  u.id AS peer_id, u.last_seen AS peer_last_seen, u.name AS peer_name, u.avatar_url AS peer_avatar_url
           FROM public.chat_conversations c
           LEFT JOIN public.chat_users u
             ON u.id = (CASE WHEN c.user1_id = $2::uuid THEN c.user2_id ELSE c.user1_id END)
            AND u.id != $2::uuid
           WHERE c.id = $1::uuid
           LIMIT 1`,
          [conversationId, userId]
        )
      : Promise.resolve({ rows: [] });

    const callPromise = pool.query(
      `SELECT id, call_type, status, caller_id, caller_name, caller_avatar, caller_phone, started_at
       FROM public.active_calls 
       WHERE callee_id = $1 AND status = 'ringing' AND started_at > NOW() - INTERVAL '60 seconds'
       ORDER BY started_at DESC LIMIT 1`,
      [userId]
    ).catch(() => ({ rowCount: 0, rows: [] }));

    const [incomingRes, statusRes, convAndPeerRes, callRes] = await Promise.all([
      incomingPromise,
      statusPromise,
      convAndPeerPromise,
      callPromise,
    ]);

    // Conditional status transitions (zero UPDATE writes on idle polls)
    if (incomingRes.rows.length > 0) {
      const readIds = [];
      const deliveredIds = [];
      for (const m of incomingRes.rows) {
        if (conversationId && String(m.conversation_id) === String(conversationId)) {
          if (m.status !== "read") readIds.push(m.id);
        } else if (m.status === "sent") {
          deliveredIds.push(m.id);
        }
      }
      const statusUpdates = [];
      if (readIds.length > 0) {
        statusUpdates.push(
          pool.query(
            `UPDATE public.chat_messages SET status = 'read', updated_at = NOW() WHERE id = ANY($1::uuid[]) AND status != 'read'`,
            [readIds]
          )
        );
      }
      if (deliveredIds.length > 0) {
        statusUpdates.push(
          pool.query(
            `UPDATE public.chat_messages SET status = 'delivered', updated_at = NOW() WHERE id = ANY($1::uuid[]) AND status = 'sent'`,
            [deliveredIds]
          )
        );
      }
      if (statusUpdates.length > 0) {
        await Promise.all(statusUpdates);
      }
    }

    let conversationMode = null;
    let peerStatus = null;
    if (conversationId && convAndPeerRes.rows.length > 0) {
      const row = convAndPeerRes.rows[0];
      conversationMode = {
        conversationId: row.id,
        isSecretMode: !!row.is_secret_mode,
        secretSessionId: row.secret_session_id,
        secretModeUpdatedAt: row.secret_mode_updated_at,
        secretModeBy: row.secret_mode_by
      };
      if (row.peer_id) {
        const isOnline = row.peer_last_seen && (Date.now() - new Date(row.peer_last_seen).getTime() < 12000);
        const peerTypingKey = `${conversationId}:${row.peer_id}`;
        const isTyping = (typingUsers.get(peerTypingKey) || 0) > Date.now();
        peerStatus = {
          userId: row.peer_id,
          isOnline: !!isOnline,
          isTyping: !!isTyping,
          lastSeen: row.peer_last_seen,
          avatarUrl: row.peer_avatar_url,
          name: row.peer_name
        };
      }
    }

    // Check for active ringing incoming call
    let incomingCall = null;
    if (callRes && callRes.rowCount > 0) {
      const c = callRes.rows[0];
      incomingCall = {
        id: c.id,
        callType: c.call_type,
        callerId: c.caller_id,
        callerName: c.caller_name,
        callerAvatar: c.caller_avatar,
        callerPhone: c.caller_phone,
        startedAt: c.started_at
      };
    }

    return res.json({
      success: true,
      timestamp: new Date().toISOString(),
      incoming: incomingRes.rows,
      status_updates: statusRes.rows,
      conversation_mode: conversationMode,
      peer_status: peerStatus,
      incoming_call: incomingCall
    });
  } catch (err) {
    console.error("Error in /api/chat/poll:", err);
    return res.status(500).json({ error: "Internal server error polling chat." });
  }
});

// 9. Update message status (e.g. when user opens a chat screen)
// POST /api/chat/messages/status
router.post("/messages/status", requireChatUserAuth, async (req, res) => {
  try {
    const authUserId = req.authenticatedChatUserId;
    const { conversation_id, receiver_id, status = "read" } = req.body || {};
    const targetReceiver = receiver_id || authUserId;
    if (!conversation_id || !targetReceiver) {
      return res.status(400).json({ error: "conversation_id and receiver_id required." });
    }
    if (String(targetReceiver) !== String(authUserId)) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Cannot update message read status for another user." });
    }
    if (status !== "delivered" && status !== "read") {
      return res.status(400).json({ error: "Invalid message status value." });
    }

    const updRes = await pool.query(
      `UPDATE public.chat_messages 
       SET status = $1, updated_at = NOW() 
       WHERE conversation_id = $2 AND receiver_id = $3 AND status != $1
       RETURNING id, conversation_id, sender_id, status`,
      [status, conversation_id, authUserId]
    );

    if (updRes.rows.length > 0) {
      const senderIds = new Set();
      for (const row of updRes.rows) {
        if (row.sender_id && String(row.sender_id) !== String(receiver_id)) {
          senderIds.add(String(row.sender_id));
        }
      }
      const messageIds = updRes.rows.map(r => r.id);
      for (const sid of senderIds) {
        rememberConversationPeers(conversation_id, sid, receiver_id);
        dispatchRealtimeEvent(`status:${sid}`, {
          conversation_id: String(conversation_id),
          status,
          messageIds,
        }, req);
      }
    }

    return res.json({ success: true });
  } catch (err) {
    console.error("Error updating message status:", err);
    return res.status(500).json({ error: "Internal server error." });
  }
});

// 10. React with emoji to a message
// POST /api/chat/messages/:id/react
router.post("/messages/:id/react", requireChatUserAuth, async (req, res) => {
  try {
    const messageId = req.params.id;
    const authUserId = req.authenticatedChatUserId;
    const { reaction } = req.body || {};
    const cleanReaction = reaction ? String(reaction).trim().slice(0, 128) : null;

    const result = await pool.query(
      `UPDATE public.chat_messages 
       SET reaction = $1, updated_at = NOW() 
       WHERE id = $2 AND (sender_id = $3 OR receiver_id = $3)
       RETURNING id, conversation_id, sender_id, receiver_id, reaction, updated_at`,
      [cleanReaction, messageId, authUserId]
    );

    if (result.rows.length === 0) {
      const exists = await pool.query("SELECT id FROM public.chat_messages WHERE id = $1", [messageId]);
      if (exists.rowCount > 0) {
        return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Access denied. You are not a participant in this message." });
      }
      return res.status(404).json({ error: "Message not found." });
    }

    const updated = result.rows[0];
    const targetId = String(updated.sender_id) === String(authUserId) ? updated.receiver_id : updated.sender_id;
    if (targetId) {
      dispatchRealtimeEvent(`status:${targetId}`, {
        id: updated.id,
        conversation_id: updated.conversation_id,
        reaction: updated.reaction,
      }, req);
    }

    return res.json({ success: true, message: updated });
  } catch (err) {
    console.error("Error in /api/chat/messages/:id/react:", err);
    return res.status(500).json({ error: "Failed to set reaction." });
  }
});

// 11. Delete message (Delete for me / Delete for everyone)
// POST /api/chat/messages/:id/delete
router.post("/messages/:id/delete", requireChatUserAuth, async (req, res) => {
  try {
    const messageId = req.params.id;
    const authUserId = req.authenticatedChatUserId;
    const { type } = req.body || {}; // type: "for_everyone" or "for_me"
    const userId = authUserId;

    const checkRes = await pool.query("SELECT id, sender_id, receiver_id, conversation_id FROM public.chat_messages WHERE id = $1", [messageId]);
    if (checkRes.rows.length === 0) {
      return res.status(404).json({ error: "Message not found." });
    }
    const msg = checkRes.rows[0];
    if (msg.sender_id !== userId && msg.receiver_id !== userId) {
      return res.status(403).json({ error: "Access denied. You are not a participant in this message." });
    }

    if (type === "for_everyone") {
      // Only sender can delete for everyone
      if (msg.sender_id !== userId) {
        return res.status(403).json({ error: "Only the sender can delete a message for everyone." });
      }
      await pool.query(
        `UPDATE public.chat_messages 
         SET is_deleted_for_everyone = TRUE, 
             message_text = '🚫 This message was deleted', 
             media_url = NULL, 
             reaction = NULL, 
             updated_at = NOW() 
         WHERE id = $1`,
        [messageId]
      );
      if (msg.receiver_id) {
        dispatchRealtimeEvent(`status:${msg.receiver_id}`, {
          id: messageId,
          conversation_id: msg.conversation_id,
          is_deleted_for_everyone: true,
        }, req);
      }
      return res.json({ success: true, type: "for_everyone", id: messageId });
    } else {
      // Delete for me
      await pool.query(
        `UPDATE public.chat_messages 
         SET deleted_for_users = COALESCE(deleted_for_users, '[]'::jsonb) || jsonb_build_array($1::text),
             updated_at = NOW()
         WHERE id = $2`,
        [userId, messageId]
      );
      return res.json({ success: true, type: "for_me", id: messageId });
    }
  } catch (err) {
    console.error("Error in /api/chat/messages/:id/delete:", err);
    return res.status(500).json({ error: "Failed to delete message." });
  }
});

// 12. Delete / hide conversation(s) for user
// POST /api/chat/conversations/delete
router.post(["/conversations/delete", "/conversations/batch-delete"], requireChatUserAuth, async (req, res) => {
  try {
    const authUserId = req.authenticatedChatUserId;
    const { conversationIds, conversationId } = req.body || {};
    const ids = Array.isArray(conversationIds) 
      ? conversationIds.filter(Boolean)
      : (conversationId ? [conversationId] : []);

    if (ids.length === 0) {
      return res.status(400).json({ error: "conversationIds array or conversationId required." });
    }

    // 1. Mark conversations as deleted for this user (only where user is a participant)
    await pool.query(
      `UPDATE public.chat_conversations
       SET deleted_for_users = CASE 
         WHEN COALESCE(deleted_for_users, '[]'::jsonb) ? $1::text THEN deleted_for_users
         ELSE COALESCE(deleted_for_users, '[]'::jsonb) || jsonb_build_array($1::text)
       END
       WHERE id = ANY($2::uuid[])
         AND (user1_id = $1 OR user2_id = $1)`,
      [authUserId, ids]
    );

    // 2. Also mark existing messages ONLY in conversations where this user participates as deleted for this user
    await pool.query(
      `UPDATE public.chat_messages
       SET deleted_for_users = CASE 
         WHEN COALESCE(deleted_for_users, '[]'::jsonb) ? $1::text THEN deleted_for_users
         ELSE COALESCE(deleted_for_users, '[]'::jsonb) || jsonb_build_array($1::text)
       END
       WHERE conversation_id = ANY($2::uuid[])
         AND conversation_id IN (
           SELECT id FROM public.chat_conversations
           WHERE id = ANY($2::uuid[]) AND (user1_id = $1 OR user2_id = $1)
         )`,
      [authUserId, ids]
    );

    return res.json({ success: true, count: ids.length, deletedIds: ids });
  } catch (err) {
    console.error("Error in /api/chat/conversations/delete:", err);
    return res.status(500).json({ error: "Failed to delete conversation(s)." });
  }
});

// 13. Clear conversation messages for user
// POST /api/chat/conversations/:id/clear
router.post(["/conversations/:id/clear", "/conversation/:id/clear"], requireChatUserAuth, async (req, res) => {
  try {
    const conversationId = req.params.id;
    const authUserId = req.authenticatedChatUserId;
    if (!conversationId) {
      return res.status(400).json({ error: "conversationId required." });
    }

    const partCheck = await pool.query(
      "SELECT id FROM public.chat_conversations WHERE id = $1 AND (user1_id = $2 OR user2_id = $2)",
      [conversationId, authUserId]
    );
    if (partCheck.rowCount === 0) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Access denied. You are not a participant in this conversation." });
    }

    await pool.query(
      `UPDATE public.chat_messages
       SET deleted_for_users = CASE 
         WHEN COALESCE(deleted_for_users, '[]'::jsonb) ? $1::text THEN deleted_for_users
         ELSE COALESCE(deleted_for_users, '[]'::jsonb) || jsonb_build_array($1::text)
       END
       WHERE conversation_id = $2`,
      [authUserId, conversationId]
    );

    return res.json({ success: true, message: "Chat messages cleared." });
  } catch (err) {
    console.error("Error clearing conversation messages:", err);
    return res.status(500).json({ error: "Failed to clear conversation messages." });
  }
});

// =========================================================================
// 14. Two-Player In-Chat Games (Tic Tac Toe Live Sync Engine)
// =========================================================================

const TTT_WIN_LINES = [
  [0, 1, 2], [3, 4, 5], [6, 7, 8],
  [0, 3, 6], [1, 4, 7], [2, 5, 8],
  [0, 4, 8], [2, 4, 6]
];

const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

function normalizeGameUuid(rawId) {
  if (!rawId || typeof rawId !== "string") return null;
  const trimmed = rawId.trim();
  if (!trimmed) return null;
  if (UUID_REGEX.test(trimmed)) return trimmed.toLowerCase();
  const hash = require("node:crypto").createHash("sha256").update(`chat_game:${trimmed}`).digest("hex");
  return `${hash.slice(0, 8)}-${hash.slice(8, 12)}-4${hash.slice(13, 16)}-8${hash.slice(17, 20)}-${hash.slice(20, 32)}`;
}

function checkTicTacToeWinner(board) {
  for (const line of TTT_WIN_LINES) {
    const [a, b, c] = line;
    if (board[a] && board[a] === board[b] && board[a] === board[c]) {
      return { symbol: board[a], line };
    }
  }
  return null;
}

function serializeGame(row) {
  if (!row) return null;
  let board = row.board;
  if (typeof board === "string") {
    try { board = JSON.parse(board); } catch (_) { board = ["","","","","","","","",""]; }
  }
  let winLine = row.winning_line;
  if (typeof winLine === "string") {
    try { winLine = JSON.parse(winLine); } catch (_) { winLine = null; }
  }
  return {
    id: row.id,
    conversationId: row.conversation_id,
    gameType: row.game_type || "tictactoe",
    hostId: row.host_id,
    guestId: row.guest_id,
    hostName: row.host_name || "Player X",
    guestName: row.guest_name || "Player O",
    board: Array.isArray(board) ? board : ["","","","","","","","",""],
    currentTurn: row.current_turn,
    winnerId: row.winner_id || null,
    winningLine: Array.isArray(winLine) ? winLine : null,
    isDraw: !!row.is_draw,
    status: row.status,
    lifecycleState: mapChatGameLifecycle(row),
    hostScore: Number(row.host_score || 0),
    guestScore: Number(row.guest_score || 0),
    drawsCount: Number(row.draws_count || 0),
    roundNumber: Number(row.round_number || 1),
    guestJoined: !!row.guest_joined,
    version: Number(row.version || 1),
    endedBy: row.ended_by || null,
    updatedAt: row.updated_at
  };
}

// POST /api/chat/game/create
router.post("/game/create", requireChatUserAuth, async (req, res) => {
  try {
    const { gameId: rawGameId, conversationId, hostId, guestId, hostName, guestName, gameType = "tictactoe" } = req.body || {};
    const gameId = normalizeGameUuid(rawGameId);
    if (!gameId || !hostId || !guestId) {
      return res.status(400).json({ success: false, error: "gameId, hostId, and guestId are required." });
    }
    if (String(hostId) !== String(req.authenticatedChatUserId)) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Cannot create a game for another host." });
    }

    let convId = conversationId || null;
    if (!convId) {
      try {
        const conv = await getOrCreateConversation(hostId, guestId);
        convId = conv.id;
      } catch (_) {}
    }

    const existing = await pool.query("SELECT * FROM public.chat_games WHERE id = $1", [gameId]);
    if (existing.rows.length > 0) {
      return res.json({ success: true, game: serializeGame(existing.rows[0]) });
    }

    const insertRes = await pool.query(
      `INSERT INTO public.chat_games (
         id, conversation_id, game_type, host_id, guest_id, host_name, guest_name,
         board, current_turn, status, guest_joined, version
       ) VALUES ($1, $2, $3, $4, $5, $6, $7, $8::jsonb, $4, 'waiting', $9, 1)
       ON CONFLICT (id) DO NOTHING
       RETURNING *`,
      [
        gameId,
        convId,
        gameType,
        hostId,
        guestId,
        hostName || "Player X",
        guestName || "Player O",
        JSON.stringify(["","","","","","","","",""]),
        hostId === guestId
      ]
    );

    let row = insertRes.rows[0];
    if (!row) {
      const refetch = await pool.query("SELECT * FROM public.chat_games WHERE id = $1", [gameId]);
      row = refetch.rows[0];
    }

    const game = serializeGame(row);
    chatEventEmitter.emit(`game:${gameId}`, game);
    return res.json({ success: true, game });
  } catch (err) {
    console.error("Error in /api/chat/game/create:", err);
    return res.status(500).json({ success: false, error: "Failed to create game session." });
  }
});

// POST /api/chat/game/:gameId/join
router.post("/game/:gameId/join", requireChatUserAuth, async (req, res) => {
  try {
    const gameId = normalizeGameUuid(req.params.gameId);
    const { userId } = req.body || {};
    if (!gameId || !userId) return res.status(400).json({ success: false, error: "gameId and userId are required." });

    const existingRes = await pool.query("SELECT * FROM public.chat_games WHERE id = $1", [gameId]);
    if (existingRes.rows.length === 0) {
      return res.status(404).json({ success: false, error: "Game session not found." });
    }
    const row = existingRes.rows[0];
    if (row.host_id !== userId && row.guest_id !== userId) {
      return res.status(403).json({ success: false, error: "Not a participant in this game." });
    }
    if (row.status === "ended" || row.status === "expired") {
      return res.status(409).json({ success: false, error: "Game session has ended.", game: serializeGame(row) });
    }

    let updatedRow = row;
    if (row.guest_id === userId && (!row.guest_joined || row.status === "waiting")) {
      const nextStatus = row.status === "waiting" ? "playing" : row.status;
      const upd = await pool.query(
        `UPDATE public.chat_games
         SET guest_joined = TRUE,
             status = $2,
             version = version + 1,
             updated_at = NOW()
         WHERE id = $1
         RETURNING *`,
        [gameId, nextStatus]
      );
      updatedRow = upd.rows[0];
      chatEventEmitter.emit(`game:${gameId}`, serializeGame(updatedRow));
    }

    return res.json({ success: true, game: serializeGame(updatedRow) });
  } catch (err) {
    console.error("Error in /api/chat/game/:gameId/join:", err);
    return res.status(500).json({ success: false, error: "Failed to join game." });
  }
});

// GET /api/chat/game/:gameId
router.get("/game/:gameId", requireChatUserAuth, async (req, res) => {
  try {
    res.set("Cache-Control", "no-store, no-cache, must-revalidate");
    const gameId = normalizeGameUuid(req.params.gameId);
    if (!gameId) return res.status(400).json({ success: false, error: "Invalid gameId." });
    const result = await pool.query("SELECT * FROM public.chat_games WHERE id = $1", [gameId]);
    if (result.rows.length === 0) {
      return res.status(404).json({ success: false, error: "Game not found." });
    }
    const row = result.rows[0];
    if (String(row.host_id) !== String(req.authenticatedChatUserId) && String(row.guest_id) !== String(req.authenticatedChatUserId)) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Not a participant in this game." });
    }
    return res.json({ success: true, game: serializeGame(row) });
  } catch (err) {
    console.error("Error in GET /api/chat/game/:gameId:", err);
    return res.status(500).json({ success: false, error: "Failed to load game state." });
  }
});

// GET /api/chat/game/:gameId/events?sinceVersion=...
router.get("/game/:gameId/events", requireChatUserAuth, async (req, res) => {
  try {
    res.set("Cache-Control", "no-store, no-cache, must-revalidate");
    const gameId = normalizeGameUuid(req.params.gameId);
    if (!gameId) return res.status(400).json({ success: false, error: "Invalid gameId." });
    const sinceVersion = parseInt(req.query.sinceVersion || "0", 10);

    const result = await pool.query("SELECT * FROM public.chat_games WHERE id = $1", [gameId]);
    if (result.rows.length === 0) {
      return res.status(404).json({ success: false, error: "Game not found." });
    }
    const row = result.rows[0];
    if (String(row.host_id) !== String(req.authenticatedChatUserId) && String(row.guest_id) !== String(req.authenticatedChatUserId)) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Not a participant in this game." });
    }
    const current = serializeGame(row);
    if (current.version > sinceVersion || current.status === "ended") {
      return res.json({ success: true, changed: true, game: current });
    }

    if (isCfWorker) {
      return res.json({ success: true, changed: false, timeout: true, game: current });
    }

    let finished = false;
    const onGameUpdate = (game) => {
      if (finished) return;
      finished = true;
      clearTimeout(timeoutId);
      res.json({ success: true, changed: true, game });
    };

    chatEventEmitter.once(`game:${gameId}`, onGameUpdate);

    const timeoutId = setTimeout(() => {
      if (finished) return;
      finished = true;
      chatEventEmitter.removeListener(`game:${gameId}`, onGameUpdate);
      res.json({ success: true, changed: false, timeout: true, game: current });
    }, 20000);

    req.on("close", () => {
      if (!finished) {
        finished = true;
        clearTimeout(timeoutId);
        chatEventEmitter.removeListener(`game:${gameId}`, onGameUpdate);
      }
    });
  } catch (err) {
    console.error("Error in GET /api/chat/game/:gameId/events:", err);
    return res.status(500).json({ success: false, error: "Failed to stream game updates." });
  }
});

// POST /api/chat/game/:gameId/move
router.post("/game/:gameId/move", requireChatUserAuth, async (req, res) => {
  try {
    const gameId = normalizeGameUuid(req.params.gameId);
    const { userId, cellIndex } = req.body || {};
    const idx = parseInt(cellIndex, 10);

    if (!gameId || !userId || isNaN(idx) || idx < 0 || idx > 8) {
      return res.status(400).json({ success: false, error: "Valid gameId, userId and cellIndex (0-8) required." });
    }

    const resGame = await pool.query("SELECT * FROM public.chat_games WHERE id = $1", [gameId]);
    if (resGame.rows.length === 0) {
      return res.status(404).json({ success: false, error: "Game not found." });
    }

    const row = resGame.rows[0];
    if (String(row.host_id) !== String(req.authenticatedChatUserId) && String(row.guest_id) !== String(req.authenticatedChatUserId)) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Not a participant in this game." });
    }
    if (row.status === "ended" || row.status === "won" || row.status === "draw" || row.status === "expired") {
      return res.status(409).json({ success: false, error: "Round already finished.", game: serializeGame(row) });
    }

    const isSelfPlay = row.host_id === row.guest_id;
    let board = typeof row.board === "string" ? JSON.parse(row.board) : [...row.board];
    if (!Array.isArray(board) || board.length !== 9) board = ["","","","","","","","",""];

    if (!isSelfPlay && row.current_turn !== userId) {
      return res.status(409).json({ success: false, error: "Not your turn yet.", game: serializeGame(row) });
    }
    if (board[idx] && board[idx] !== "") {
      return res.status(409).json({ success: false, error: "Cell already taken.", game: serializeGame(row) });
    }

    // Determine symbol ('X' for host, 'O' for guest)
    let symbol;
    if (isSelfPlay) {
      const xCount = board.filter(c => c === "X").length;
      const oCount = board.filter(c => c === "O").length;
      symbol = xCount <= oCount ? "X" : "O";
    } else {
      symbol = row.host_id === userId ? "X" : "O";
    }
    board[idx] = symbol;

    const winInfo = checkTicTacToeWinner(board);
    const isBoardFull = board.every(c => c === "X" || c === "O");

    let newStatus = "playing";
    let winnerId = null;
    let winningLine = null;
    let isDraw = false;
    let hostScore = Number(row.host_score || 0);
    let guestScore = Number(row.guest_score || 0);
    let drawsCount = Number(row.draws_count || 0);
    let nextTurn = (row.current_turn === row.host_id) ? row.guest_id : row.host_id;

    if (winInfo) {
      newStatus = "won";
      winningLine = winInfo.line;
      if (winInfo.symbol === "X") {
        winnerId = row.host_id;
        hostScore += 1;
      } else {
        winnerId = row.guest_id;
        guestScore += 1;
      }
    } else if (isBoardFull) {
      newStatus = "draw";
      isDraw = true;
      drawsCount += 1;
    }

    const upd = await pool.query(
      `UPDATE public.chat_games
       SET board = $2::jsonb,
           current_turn = $3,
           winner_id = $4,
           winning_line = $5::jsonb,
           is_draw = $6,
           status = $7,
           host_score = $8,
           guest_score = $9,
           draws_count = $10,
           version = version + 1,
           updated_at = NOW()
       WHERE id = $1
         AND version = $11
         AND status IN ('waiting', 'playing')
       RETURNING *`,
      [
        gameId,
        JSON.stringify(board),
        nextTurn,
        winnerId,
        winningLine ? JSON.stringify(winningLine) : null,
        isDraw,
        newStatus,
        hostScore,
        guestScore,
        drawsCount,
        Number(row.version || 1)
      ]
    );

    if (upd.rows.length === 0) {
      const latest = await pool.query("SELECT * FROM public.chat_games WHERE id = $1", [gameId]);
      return res.status(409).json({
        success: false,
        error: "Concurrent move detected; state refreshed.",
        game: latest.rows[0] ? serializeGame(latest.rows[0]) : null
      });
    }

    const game = serializeGame(upd.rows[0]);
    chatEventEmitter.emit(`game:${gameId}`, game);
    return res.json({ success: true, game });
  } catch (err) {
    recordGameFailure("tictactoe", "move", err);
    console.error("Error in POST /api/chat/game/:gameId/move:", err);
    return res.status(500).json({ success: false, error: "Failed to make move." });
  }
});

// POST /api/chat/game/:gameId/rematch
router.post("/game/:gameId/rematch", requireChatUserAuth, async (req, res) => {
  try {
    const gameId = normalizeGameUuid(req.params.gameId);
    const { userId } = req.body || {};
    if (!gameId) return res.status(400).json({ success: false, error: "Invalid gameId." });

    const resGame = await pool.query("SELECT * FROM public.chat_games WHERE id = $1", [gameId]);
    if (resGame.rows.length === 0) {
      return res.status(404).json({ success: false, error: "Game not found." });
    }
    const row = resGame.rows[0];
    if (String(row.host_id) !== String(req.authenticatedChatUserId) && String(row.guest_id) !== String(req.authenticatedChatUserId)) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Not authorized." });
    }
    if (row.status === "ended" || row.status === "expired") {
      return res.status(409).json({ success: false, error: "Game session has already ended.", game: serializeGame(row) });
    }
    if (row.status === "playing") {
      return res.json({ success: true, game: serializeGame(row), idempotent: true });
    }

    const nextRound = Number(row.round_number || 1) + 1;
    const nextStarter = (nextRound % 2 === 1) ? row.host_id : row.guest_id;

    const upd = await pool.query(
      `UPDATE public.chat_games
       SET board = $2::jsonb,
           current_turn = $3,
           winner_id = NULL,
           winning_line = NULL,
           is_draw = FALSE,
           status = 'playing',
           round_number = $4,
           ended_by = NULL,
           version = version + 1,
           updated_at = NOW()
       WHERE id = $1
         AND version = $5
         AND status IN ('won', 'draw')
       RETURNING *`,
      [gameId, JSON.stringify(["","","","","","","","",""]), nextStarter, nextRound, Number(row.version || 1)]
    );

    if (upd.rows.length === 0) {
      const latest = await pool.query("SELECT * FROM public.chat_games WHERE id = $1", [gameId]);
      return res.json({
        success: true,
        game: latest.rows[0] ? serializeGame(latest.rows[0]) : serializeGame(row),
        idempotent: true
      });
    }

    const game = serializeGame(upd.rows[0]);
    chatEventEmitter.emit(`game:${gameId}`, game);
    return res.json({ success: true, game });
  } catch (err) {
    recordGameFailure("tictactoe", "rematch", err);
    console.error("Error in POST /api/chat/game/:gameId/rematch:", err);
    return res.status(500).json({ success: false, error: "Failed to start next round." });
  }
});

// POST /api/chat/game/:gameId/end
router.post("/game/:gameId/end", requireChatUserAuth, async (req, res) => {
  try {
    const gameId = normalizeGameUuid(req.params.gameId);
    const { userId } = req.body || {};
    if (!gameId) return res.status(400).json({ success: false, error: "Invalid gameId." });

    const existingRes = await pool.query("SELECT * FROM public.chat_games WHERE id = $1", [gameId]);
    if (existingRes.rows.length === 0) {
      return res.status(404).json({ success: false, error: "Game not found." });
    }
    const existingRow = existingRes.rows[0];
    if (String(existingRow.host_id) !== String(req.authenticatedChatUserId) && String(existingRow.guest_id) !== String(req.authenticatedChatUserId)) {
      return res.status(403).json({ success: false, code: "FORBIDDEN", error: "Not a participant in this game." });
    }
    if (existingRow.status === "ended") {
      return res.json({ success: true, game: serializeGame(existingRow), idempotent: true });
    }

    const upd = await pool.query(
      `UPDATE public.chat_games
       SET status = 'ended',
           ended_by = $2,
           version = version + 1,
           updated_at = NOW()
       WHERE id = $1 AND status <> 'ended'
       RETURNING *`,
      [gameId, req.authenticatedChatUserId || userId || null]
    );

    const finalRow = upd.rows[0] || (await pool.query("SELECT * FROM public.chat_games WHERE id = $1", [gameId])).rows[0];
    const game = serializeGame(finalRow);
    if (upd.rows.length > 0) {
      chatEventEmitter.emit(`game:${gameId}`, game);
    }
    return res.json({ success: true, game });
  } catch (err) {
    recordGameFailure("tictactoe", "end", err);
    console.error("Error in POST /api/chat/game/:gameId/end:", err);
    return res.status(500).json({ success: false, error: "Failed to end game." });
  }
});

module.exports = router;

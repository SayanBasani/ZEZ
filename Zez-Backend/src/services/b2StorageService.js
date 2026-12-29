const crypto = require("node:crypto");
const path = require("node:path");
const fs = require("node:fs");
const { Readable } = require("node:stream");

/**
 * Validates and returns the Backblaze B2 configuration from environment variables.
 */
function getB2Config() {
  const keyId = process.env.B2_KEY_ID;
  const applicationKey = process.env.B2_APPLICATION_KEY;
  const bucketName = process.env.B2_BUCKET_NAME;
  const bucketId = process.env.B2_BUCKET_ID;
  const endpoint = process.env.B2_ENDPOINT;
  const region = process.env.B2_REGION || "us-east-005";
  const keyName = process.env.B2_KEY_NAME || "";

  const isConfigured = Boolean(keyId && applicationKey && bucketName && endpoint);

  let formattedEndpoint = endpoint || "";
  if (formattedEndpoint && !formattedEndpoint.startsWith("http://") && !formattedEndpoint.startsWith("https://")) {
    formattedEndpoint = `https://${formattedEndpoint}`;
  }
  formattedEndpoint = formattedEndpoint.replace(/\/+$/, "");

  return {
    isConfigured,
    keyId,
    applicationKey,
    keyName,
    bucketName,
    bucketId,
    endpoint: formattedEndpoint,
    region
  };
}

function getS3Client() {
  const config = getB2Config();
  if (!config.isConfigured) {
    throw new Error("Backblaze B2 is not configured. Missing required environment variables (B2_KEY_ID, B2_APPLICATION_KEY, B2_BUCKET_NAME, B2_ENDPOINT).");
  }
  return { config };
}

/**
 * Allowed MIME types and size limits per category
 */
const CATEGORY_LIMITS = {
  avatars: {
    allowedMimes: ["image/jpeg", "image/png", "image/webp", "image/gif"],
    maxSizeBytes: 10 * 1024 * 1024 // 10MB
  },
  "chat-media": {
    allowedMimes: [
      "image/jpeg", "image/png", "image/webp", "image/gif", "image/svg+xml", "image/bmp",
      "video/mp4", "video/webm", "video/quicktime", "video/3gpp", "video/x-matroska",
      "audio/mpeg", "audio/mp4", "audio/ogg", "audio/wav", "audio/aac", "audio/webm", "audio/3gpp",
      "application/pdf", "text/plain", "application/zip", "application/x-zip-compressed",
      "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
      "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    ],
    maxSizeBytes: 100 * 1024 * 1024 // 100MB
  },
  documents: {
    allowedMimes: [
      "application/pdf", "text/plain", "application/zip",
      "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
      "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    ],
    maxSizeBytes: 50 * 1024 * 1024 // 50MB
  },
  videos: {
    allowedMimes: ["video/mp4", "video/webm", "video/quicktime", "video/3gpp", "video/x-matroska"],
    maxSizeBytes: 150 * 1024 * 1024 // 150MB
  },
  uploads: {
    allowedMimes: null,
    maxSizeBytes: 100 * 1024 * 1024 // 100MB
  },
  releases: {
    allowedMimes: [
      "application/vnd.android.package-archive",
      "application/octet-stream",
      "application/x-zip-compressed",
      "application/zip"
    ],
    maxSizeBytes: 200 * 1024 * 1024 // 200MB
  }
};

function sanitizeKey(rawKey) {
  if (!rawKey || typeof rawKey !== "string") {
    throw new Error("Invalid object key.");
  }
  let clean = rawKey;
  try {
    clean = decodeURIComponent(clean);
  } catch (_) {}

  if (clean.includes("\0")) {
    throw new Error("Null byte injection detected.");
  }

  clean = clean.trim().replace(/\\/g, "/");
  clean = clean.replace(/\/+/g, "/");
  if (clean.split("/").some((seg) => seg === "..") || clean.includes("..")) {
    throw new Error("Path traversal detected.");
  }
  clean = clean.replace(/^\/+/, "").replace(/\/+$/, "");
  if (!clean || clean === "." || clean.startsWith("/")) {
    throw new Error("Sanitized object key is empty.");
  }
  return clean;
}

function generateObjectKey(category = "uploads", originalName = "") {
  const ext = originalName ? path.extname(originalName).toLowerCase() : "";
  const safeExt = ext && ext.length <= 10 && /^[a-z0-9.]+$/.test(ext) ? ext : ".bin";
  const uniqueId = `${Date.now()}-${crypto.randomBytes(6).toString("hex")}`;
  const prefix = category.trim().replace(/\/+$/, "");
  return `${prefix}/${uniqueId}${safeExt}`;
}

function validateFile(category, mimeType, sizeBytes) {
  const limits = CATEGORY_LIMITS[category] || CATEGORY_LIMITS.uploads;

  if (sizeBytes > limits.maxSizeBytes) {
    const maxMb = Math.round(limits.maxSizeBytes / (1024 * 1024));
    throw new Error(`File size (${(sizeBytes / (1024 * 1024)).toFixed(2)} MB) exceeds maximum allowed limit of ${maxMb} MB for ${category}.`);
  }

  if (limits.allowedMimes && limits.allowedMimes.length > 0) {
    const isAllowed = limits.allowedMimes.some(m => m.toLowerCase() === (mimeType || "").toLowerCase());
    if (!isAllowed) {
      throw new Error(`MIME type '${mimeType}' is not permitted for category '${category}'. Allowed types: ${limits.allowedMimes.join(", ")}`);
    }
  }

  return true;
}

function formatBytes(bytes) {
  if (bytes === 0 || !bytes) return "0 B";
  const k = 1024;
  const sizes = ["B", "KB", "MB", "GB", "TB"];
  const i = Math.floor(Math.log(bytes) / Math.log(k));
  return parseFloat((bytes / Math.pow(k, i)).toFixed(2)) + " " + sizes[i];
}

// ============================================================================
// Pure AWS Signature V4 + Native Fetch S3 Engine (Works on Node 20+ & CF Workers)
// ============================================================================

function rfc3986Encode(str) {
  return encodeURIComponent(str).replace(/[!'()*]/g, (c) => "%" + c.charCodeAt(0).toString(16).toUpperCase());
}

function encodeS3Path(bucketName, objectKey = "") {
  const segments = [bucketName];
  if (objectKey) {
    for (const seg of objectKey.split("/")) {
      segments.push(seg);
    }
  }
  return "/" + segments.map(rfc3986Encode).join("/");
}

function sha256Hex(data) {
  return crypto.createHash("sha256").update(data || "").digest("hex");
}

function hmacSha256(key, data) {
  return crypto.createHmac("sha256", key).update(data).digest();
}

function getSigningKey(secretKey, dateStamp, region, service = "s3") {
  const kDate = hmacSha256("AWS4" + secretKey, dateStamp);
  const kRegion = hmacSha256(kDate, region);
  const kService = hmacSha256(kRegion, service);
  return hmacSha256(kService, "aws4_request");
}

function getAmzDate(now = new Date()) {
  const iso = now.toISOString().replace(/[:-]|\.\d{3}/g, "");
  return {
    amzDate: iso,
    dateStamp: iso.slice(0, 8)
  };
}

function buildCanonicalQuery(queryParams = {}) {
  const entries = Object.entries(queryParams)
    .filter(([, v]) => v !== undefined && v !== null)
    .map(([k, v]) => [rfc3986Encode(String(k)), rfc3986Encode(String(v))])
    .sort((a, b) => (a[0] === b[0] ? (a[1] < b[1] ? -1 : a[1] > b[1] ? 1 : 0) : a[0] < b[0] ? -1 : 1));
  return entries.map(([k, v]) => `${k}=${v}`).join("&");
}

async function signedS3Fetch({ method, objectKey = "", query = {}, headers = {}, body = null }) {
  const config = getB2Config();
  if (!config.isConfigured) {
    throw new Error("Backblaze B2 is not configured. Missing required environment variables.");
  }

  const endpointUrl = new URL(config.endpoint);
  const host = endpointUrl.host;
  const canonicalUri = encodeS3Path(config.bucketName, objectKey);
  const canonicalQuery = buildCanonicalQuery(query);
  const { amzDate, dateStamp } = getAmzDate();

  let payloadHash = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
  if (body !== null && body !== undefined) {
    if (Buffer.isBuffer(body) || typeof body === "string" || body instanceof Uint8Array) {
      payloadHash = sha256Hex(body);
    } else {
      payloadHash = "UNSIGNED-PAYLOAD";
    }
  }

  const signHeaders = {
    host,
    "x-amz-content-sha256": payloadHash,
    "x-amz-date": amzDate
  };

  for (const [k, v] of Object.entries(headers)) {
    if (v !== undefined && v !== null) {
      signHeaders[k.toLowerCase()] = String(v).trim();
    }
  }

  const sortedHeaderKeys = Object.keys(signHeaders).sort();
  const canonicalHeaders = sortedHeaderKeys.map((k) => `${k}:${signHeaders[k]}\n`).join("");
  const signedHeaders = sortedHeaderKeys.join(";");

  const canonicalRequest = [
    method.toUpperCase(),
    canonicalUri,
    canonicalQuery,
    canonicalHeaders,
    signedHeaders,
    payloadHash
  ].join("\n");

  const credentialScope = `${dateStamp}/${config.region}/s3/aws4_request`;
  const stringToSign = [
    "AWS4-HMAC-SHA256",
    amzDate,
    credentialScope,
    sha256Hex(canonicalRequest)
  ].join("\n");

  const signingKey = getSigningKey(config.applicationKey, dateStamp, config.region, "s3");
  const signature = crypto.createHmac("sha256", signingKey).update(stringToSign).digest("hex");

  const authorization = `AWS4-HMAC-SHA256 Credential=${config.keyId}/${credentialScope}, SignedHeaders=${signedHeaders}, Signature=${signature}`;

  const fetchHeaders = {};
  for (const k of sortedHeaderKeys) {
    if (k !== "host") {
      fetchHeaders[k] = signHeaders[k];
    }
  }
  fetchHeaders["authorization"] = authorization;

  const fullUrl = `${config.endpoint}${canonicalUri}${canonicalQuery ? "?" + canonicalQuery : ""}`;

  const fetchOpts = {
    method: method.toUpperCase(),
    headers: fetchHeaders
  };
  if (body !== null && body !== undefined && method.toUpperCase() !== "GET" && method.toUpperCase() !== "HEAD") {
    fetchOpts.body = body;
  }

  return fetch(fullUrl, fetchOpts);
}

function buildPresignedS3Url({ method, objectKey, expiresInSeconds = 3600, extraQuery = {}, extraHeaders = {} }) {
  const config = getB2Config();
  if (!config.isConfigured) {
    throw new Error("Backblaze B2 is not configured.");
  }

  const endpointUrl = new URL(config.endpoint);
  const host = endpointUrl.host;
  const canonicalUri = encodeS3Path(config.bucketName, objectKey);
  const { amzDate, dateStamp } = getAmzDate();
  const credentialScope = `${dateStamp}/${config.region}/s3/aws4_request`;

  const signHeaders = { host };
  for (const [k, v] of Object.entries(extraHeaders)) {
    if (v !== undefined && v !== null) {
      signHeaders[k.toLowerCase()] = String(v).trim();
    }
  }
  const sortedHeaderKeys = Object.keys(signHeaders).sort();
  const canonicalHeaders = sortedHeaderKeys.map((k) => `${k}:${signHeaders[k]}\n`).join("");
  const signedHeaders = sortedHeaderKeys.join(";");

  const queryParams = {
    ...extraQuery,
    "X-Amz-Algorithm": "AWS4-HMAC-SHA256",
    "X-Amz-Credential": `${config.keyId}/${credentialScope}`,
    "X-Amz-Date": amzDate,
    "X-Amz-Expires": String(expiresInSeconds),
    "X-Amz-SignedHeaders": signedHeaders
  };

  const canonicalQuery = buildCanonicalQuery(queryParams);
  const canonicalRequest = [
    method.toUpperCase(),
    canonicalUri,
    canonicalQuery,
    canonicalHeaders,
    signedHeaders,
    "UNSIGNED-PAYLOAD"
  ].join("\n");

  const stringToSign = [
    "AWS4-HMAC-SHA256",
    amzDate,
    credentialScope,
    sha256Hex(canonicalRequest)
  ].join("\n");

  const signingKey = getSigningKey(config.applicationKey, dateStamp, config.region, "s3");
  const signature = crypto.createHmac("sha256", signingKey).update(stringToSign).digest("hex");

  return `${config.endpoint}${canonicalUri}?${canonicalQuery}&X-Amz-Signature=${signature}`;
}

function extractCustomMetadata(headersObj) {
  const meta = {};
  if (!headersObj) return meta;
  headersObj.forEach((value, key) => {
    const lk = key.toLowerCase();
    if (lk.startsWith("x-amz-meta-")) {
      meta[lk.substring(11)] = value;
    }
  });
  return meta;
}

function decodeXmlEntities(str) {
  return String(str || "")
    .replace(/&amp;/g, "&")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&quot;/g, '"')
    .replace(/&#39;/g, "'");
}

function parseListObjectsXml(xmlText) {
  const objects = [];
  const contentsRegex = /<Contents>([\s\S]*?)<\/Contents>/g;
  let m;
  while ((m = contentsRegex.exec(xmlText)) !== null) {
    const block = m[1];
    const keyMatch = block.match(/<Key>([\s\S]*?)<\/Key>/);
    const sizeMatch = block.match(/<Size>(\d+)<\/Size>/);
    const modMatch = block.match(/<LastModified>([\s\S]*?)<\/LastModified>/);
    const etagMatch = block.match(/<ETag>([\s\S]*?)<\/ETag>/);
    if (keyMatch) {
      const size = sizeMatch ? Number(sizeMatch[1]) : 0;
      objects.push({
        key: decodeXmlEntities(keyMatch[1]),
        size,
        formattedSize: formatBytes(size),
        lastModified: modMatch ? modMatch[1] : null,
        etag: etagMatch ? decodeXmlEntities(etagMatch[1]) : ""
      });
    }
  }

  const truncatedMatch = xmlText.match(/<IsTruncated>(true|false)<\/IsTruncated>/i);
  const tokenMatch = xmlText.match(/<NextContinuationToken>([\s\S]*?)<\/NextContinuationToken>/);
  const countMatch = xmlText.match(/<KeyCount>(\d+)<\/KeyCount>/);

  return {
    objects,
    keyCount: countMatch ? Number(countMatch[1]) : objects.length,
    isTruncated: truncatedMatch ? truncatedMatch[1].toLowerCase() === "true" : false,
    nextContinuationToken: tokenMatch ? decodeXmlEntities(tokenMatch[1]) : null
  };
}

async function streamToBuffer(bodyOrStream) {
  if (!bodyOrStream) return Buffer.alloc(0);
  if (Buffer.isBuffer(bodyOrStream)) return bodyOrStream;
  if (typeof bodyOrStream.getReader === "function") {
    const reader = bodyOrStream.getReader();
    const chunks = [];
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      if (value) chunks.push(Buffer.from(value));
    }
    return Buffer.concat(chunks);
  }
  const chunks = [];
  for await (const chunk of bodyOrStream) {
    chunks.push(typeof chunk === "string" ? Buffer.from(chunk) : Buffer.from(chunk));
  }
  return Buffer.concat(chunks);
}

/**
 * Uploads a file buffer or stream to Backblaze B2.
 */
async function uploadFile({
  buffer,
  stream,
  filePath,
  key,
  mimeType = "application/octet-stream",
  category = "uploads",
  originalName = "",
  metadata = {}
}) {
  const config = getB2Config();

  let bodyData;
  if (buffer) {
    bodyData = Buffer.isBuffer(buffer) ? buffer : Buffer.from(buffer);
  } else if (filePath && fs.existsSync(filePath)) {
    bodyData = fs.readFileSync(filePath);
  } else if (stream) {
    bodyData = await streamToBuffer(stream);
  } else {
    throw new Error("No file content provided for upload (buffer, stream, or filePath required).");
  }

  const fileLength = bodyData.length;
  if (fileLength > 0) {
    validateFile(category, mimeType, fileLength);
  }

  const finalKey = sanitizeKey(key || generateObjectKey(category, originalName));

  const putHeaders = {
    "content-type": mimeType,
    "content-length": String(fileLength),
    "x-amz-meta-originalname": encodeURIComponent(originalName || ""),
    "x-amz-meta-category": category,
    "x-amz-meta-uploadedat": new Date().toISOString()
  };

  for (const [mk, mv] of Object.entries(metadata || {})) {
    if (mv !== undefined && mv !== null) {
      putHeaders[`x-amz-meta-${mk.toLowerCase()}`] = String(mv);
    }
  }

  const res = await signedS3Fetch({
    method: "PUT",
    objectKey: finalKey,
    headers: putHeaders,
    body: bodyData
  });

  if (!res.ok) {
    const errText = await res.text().catch(() => "");
    throw new Error(`Backblaze B2 PUT failed (HTTP ${res.status}): ${errText.slice(0, 200)}`);
  }

  invalidateStorageStatsCache();

  return {
    success: true,
    objectKey: finalKey,
    bucketName: config.bucketName,
    fileSize: fileLength,
    mimeType,
    etag: res.headers.get("etag") || "",
    category,
    publicUrl: `${config.endpoint}/${config.bucketName}/${finalKey}`
  };
}

/**
 * Retrieves a file as a Buffer from Backblaze B2.
 */
async function getFile(key) {
  const safeKey = sanitizeKey(key);
  const res = await signedS3Fetch({ method: "GET", objectKey: safeKey });

  if (res.status === 404) {
    const err = new Error("NoSuchKey");
    err.name = "NoSuchKey";
    err.$metadata = { httpStatusCode: 404 };
    throw err;
  }
  if (!res.ok) {
    const errText = await res.text().catch(() => "");
    throw new Error(`B2 GET failed (HTTP ${res.status}): ${errText.slice(0, 200)}`);
  }

  const arrayBuf = await res.arrayBuffer();
  const buffer = Buffer.from(arrayBuf);
  const cl = res.headers.get("content-length");

  return {
    body: buffer,
    contentType: res.headers.get("content-type") || "application/octet-stream",
    contentLength: cl ? Number(cl) : buffer.length,
    lastModified: res.headers.get("last-modified") || null,
    etag: res.headers.get("etag") || null,
    metadata: extractCustomMetadata(res.headers)
  };
}

/**
 * Returns a readable Node stream from Backblaze B2 with optional HTTP Range support.
 */
async function getFileStream(key, rangeHeader = null) {
  const safeKey = sanitizeKey(key);
  const extraHeaders = {};
  if (rangeHeader) {
    extraHeaders["range"] = rangeHeader;
  }

  const res = await signedS3Fetch({
    method: "GET",
    objectKey: safeKey,
    headers: extraHeaders
  });

  if (res.status === 404) {
    const err = new Error("NoSuchKey");
    err.name = "NoSuchKey";
    err.$metadata = { httpStatusCode: 404 };
    throw err;
  }
  if (!res.ok) {
    const errText = await res.text().catch(() => "");
    throw new Error(`B2 GET stream failed (HTTP ${res.status}): ${errText.slice(0, 200)}`);
  }

  let nodeStream;
  if (res.body && typeof Readable.fromWeb === "function") {
    nodeStream = Readable.fromWeb(res.body);
  } else {
    const buf = Buffer.from(await res.arrayBuffer());
    nodeStream = Readable.from(buf);
  }

  const cl = res.headers.get("content-length");
  const cr = res.headers.get("content-range");

  return {
    stream: nodeStream,
    contentType: res.headers.get("content-type") || "application/octet-stream",
    contentLength: cl !== null ? Number(cl) : undefined,
    contentRange: cr || undefined,
    acceptRanges: res.headers.get("accept-ranges") || "bytes",
    lastModified: res.headers.get("last-modified") || undefined,
    etag: res.headers.get("etag") || undefined,
    statusCode: cr || res.status === 206 ? 206 : 200,
    metadata: extractCustomMetadata(res.headers)
  };
}

/**
 * Returns file metadata without downloading the object body.
 */
async function getFileMetadata(key) {
  const safeKey = sanitizeKey(key);
  const res = await signedS3Fetch({ method: "HEAD", objectKey: safeKey });

  if (res.status === 404) {
    return { exists: false };
  }
  if (!res.ok) {
    throw new Error(`B2 HEAD failed (HTTP ${res.status})`);
  }

  const cl = res.headers.get("content-length");
  return {
    exists: true,
    contentType: res.headers.get("content-type") || undefined,
    contentLength: cl !== null ? Number(cl) : undefined,
    lastModified: res.headers.get("last-modified") || undefined,
    etag: res.headers.get("etag") || undefined,
    metadata: extractCustomMetadata(res.headers)
  };
}

async function fileExists(key) {
  const meta = await getFileMetadata(key);
  return meta.exists;
}

async function deleteFile(key) {
  const safeKey = sanitizeKey(key);
  const res = await signedS3Fetch({ method: "DELETE", objectKey: safeKey });
  if (!res.ok && res.status !== 204 && res.status !== 404) {
    const errText = await res.text().catch(() => "");
    throw new Error(`B2 DELETE failed (HTTP ${res.status}): ${errText.slice(0, 200)}`);
  }
  invalidateStorageStatsCache();
  return { success: true, key: safeKey };
}

async function generateUploadUrl(key, mimeType = "application/octet-stream", expiresInSeconds = 900) {
  const config = getB2Config();
  const safeKey = sanitizeKey(key);
  const uploadUrl = buildPresignedS3Url({
    method: "PUT",
    objectKey: safeKey,
    expiresInSeconds,
    extraHeaders: { "content-type": mimeType }
  });

  return {
    uploadUrl,
    objectKey: safeKey,
    bucketName: config.bucketName,
    expiresInSeconds,
    method: "PUT"
  };
}

async function generateDownloadUrl(key, expiresInSeconds = 3600, downloadFilename = null) {
  const safeKey = sanitizeKey(key);
  const extraQuery = {};
  if (downloadFilename) {
    const encoded = encodeURIComponent(downloadFilename);
    extraQuery["response-content-disposition"] = `attachment; filename="${encoded}"`;
  }

  const downloadUrl = buildPresignedS3Url({
    method: "GET",
    objectKey: safeKey,
    expiresInSeconds,
    extraQuery
  });

  return {
    downloadUrl,
    objectKey: safeKey,
    expiresInSeconds
  };
}

async function listFiles({ prefix = "", maxKeys = 100, continuationToken = undefined } = {}) {
  const query = {
    "list-type": "2",
    "max-keys": String(Math.min(maxKeys, 1000))
  };
  if (prefix) query["prefix"] = sanitizeKey(prefix);
  if (continuationToken) query["continuation-token"] = continuationToken;

  const res = await signedS3Fetch({
    method: "GET",
    objectKey: "",
    query
  });

  if (!res.ok) {
    const errText = await res.text().catch(() => "");
    throw new Error(`B2 ListObjectsV2 failed (HTTP ${res.status}): ${errText.slice(0, 200)}`);
  }

  const xml = await res.text();
  return parseListObjectsXml(xml);
}

const STATS_CACHE_TTL_MS = 60_000;
let storageStatsCache = null;
let storageStatsInFlight = null;

function invalidateStorageStatsCache() {
  storageStatsCache = null;
}

async function computeStorageStats() {
  const config = getB2Config();
  if (!config.isConfigured) {
    return {
      isConfigured: false,
      status: "unconfigured"
    };
  }

  let totalObjects = 0;
  let totalBytes = 0;
  const categories = {
    avatars: { count: 0, bytes: 0, formatted: "0 B" },
    chatMedia: { count: 0, bytes: 0, formatted: "0 B" },
    documents: { count: 0, bytes: 0, formatted: "0 B" },
    videos: { count: 0, bytes: 0, formatted: "0 B" },
    uploads: { count: 0, bytes: 0, formatted: "0 B" },
    releases: { count: 0, bytes: 0, formatted: "0 B" },
    other: { count: 0, bytes: 0, formatted: "0 B" }
  };

  let continuationToken = undefined;
  const recentFiles = [];

  do {
    const listRes = await listFiles({ maxKeys: 1000, continuationToken });
    const contents = listRes.objects || [];

    for (const item of contents) {
      const size = Number(item.size || 0);
      totalObjects++;
      totalBytes += size;

      const key = item.key || "";
      if (key.startsWith("avatars/")) {
        categories.avatars.count++;
        categories.avatars.bytes += size;
      } else if (key.startsWith("chat-media/")) {
        categories.chatMedia.count++;
        categories.chatMedia.bytes += size;
      } else if (key.startsWith("documents/")) {
        categories.documents.count++;
        categories.documents.bytes += size;
      } else if (key.startsWith("videos/")) {
        categories.videos.count++;
        categories.videos.bytes += size;
      } else if (key.startsWith("uploads/")) {
        categories.uploads.count++;
        categories.uploads.bytes += size;
      } else if (key.startsWith("releases/")) {
        categories.releases.count++;
        categories.releases.bytes += size;
      } else {
        categories.other.count++;
        categories.other.bytes += size;
      }

      if (recentFiles.length < 50) {
        recentFiles.push(item);
      }
    }

    continuationToken = listRes.isTruncated ? listRes.nextContinuationToken : undefined;
  } while (continuationToken);

  for (const cat of Object.values(categories)) {
    cat.formatted = formatBytes(cat.bytes);
  }

  const freeTierBytes = 10 * 1024 * 1024 * 1024;
  const remainingBytes = Math.max(0, freeTierBytes - totalBytes);
  const usedPercentage = freeTierBytes > 0 ? parseFloat(((totalBytes / freeTierBytes) * 100).toFixed(2)) : 0;

  return {
    isConfigured: true,
    status: "connected",
    bucketName: config.bucketName,
    bucketId: config.bucketId,
    region: config.region,
    endpoint: config.endpoint,
    totalObjects,
    totalBytes,
    totalFormatted: formatBytes(totalBytes),
    freeTierBytes,
    freeTierFormatted: formatBytes(freeTierBytes),
    remainingBytes,
    remainingFormatted: formatBytes(remainingBytes),
    usedPercentage,
    categories,
    recentFiles: recentFiles.sort((a, b) => new Date(b.lastModified) - new Date(a.lastModified))
  };
}

async function getStorageStats({ forceRefresh = false } = {}) {
  const now = Date.now();
  if (!forceRefresh && storageStatsCache && storageStatsCache.expiresAt > now) {
    return storageStatsCache.data;
  }
  if (!forceRefresh && storageStatsInFlight) {
    return storageStatsInFlight;
  }
  storageStatsInFlight = computeStorageStats()
    .then((data) => {
      if (data && data.isConfigured) {
        storageStatsCache = { data, expiresAt: Date.now() + STATS_CACHE_TTL_MS };
      }
      return data;
    })
    .finally(() => {
      storageStatsInFlight = null;
    });
  return storageStatsInFlight;
}

module.exports = {
  getB2Config,
  getS3Client,
  uploadFile,
  getFile,
  getFileStream,
  getFileMetadata,
  fileExists,
  deleteFile,
  generateUploadUrl,
  generateDownloadUrl,
  listFiles,
  getStorageStats,
  invalidateStorageStatsCache,
  sanitizeKey,
  generateObjectKey,
  validateFile,
  formatBytes,
  CATEGORY_LIMITS
};

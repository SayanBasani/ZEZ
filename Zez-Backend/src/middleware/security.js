// In-memory sliding window rate limiter & brute force protection
const loginAttempts = new Map(); // ip -> { count, firstAttempt, blockedUntil }
const apiRequests = new Map(); // ip -> { count, windowStart }

const LOGIN_MAX_ATTEMPTS = 5;
const LOGIN_WINDOW_MS = 60 * 1000; // 1 minute window
const LOGIN_BLOCK_MS = 15 * 60 * 1000; // 15 minute lockout

const API_MAX_REQUESTS = 300;
const CALL_RELAY_MAX_REQUESTS = 2400; // supports 120ms HTTP fallback audio + video polling during calls
const API_WINDOW_MS = 60 * 1000; // 1 minute window

function getClientIp(req) {
  const cfIp = req.headers['cf-connecting-ip'];
  if (cfIp) {
    return String(cfIp).trim();
  }
  const forwarded = req.headers['x-forwarded-for'];
  if (forwarded) {
    return String(forwarded).split(',')[0].trim();
  }
  return req.ip || req.connection?.remoteAddress || '127.0.0.1';
}

function adminLoginRateLimiter(req, res, next) {
  const ip = getClientIp(req);
  const now = Date.now();
  const entry = loginAttempts.get(ip) || { count: 0, firstAttempt: now, blockedUntil: 0 };

  if (entry.blockedUntil > now) {
    const remainingSecs = Math.ceil((entry.blockedUntil - now) / 1000);
    return res.status(429).json({
      success: false,
      error: `Too many failed login attempts. Please try again in ${remainingSecs} seconds.`,
      code: 'TOO_MANY_ATTEMPTS',
      retryAfterSeconds: remainingSecs
    });
  }

  // Reset window if expired
  if (now - entry.firstAttempt > LOGIN_WINDOW_MS && entry.blockedUntil === 0) {
    entry.count = 0;
    entry.firstAttempt = now;
  }

  // Intercept response to record failures
  const originalJson = res.json.bind(res);
  res.json = (body) => {
    if (res.statusCode === 401 || (body && body.success === false && body.error && body.error.toLowerCase().includes('invalid'))) {
      entry.count += 1;
      if (entry.count >= LOGIN_MAX_ATTEMPTS) {
        entry.blockedUntil = Date.now() + LOGIN_BLOCK_MS;
        console.warn(`[Security Alert] IP ${ip} temporarily locked out for ${LOGIN_BLOCK_MS / 1000}s after ${entry.count} failed login attempts.`);
      }
      loginAttempts.set(ip, entry);
    } else if (res.statusCode === 200 && body && body.success === true) {
      // Successful login resets attempts
      loginAttempts.delete(ip);
    }
    return originalJson(body);
  };

  next();
}

const callRelayRequests = new Map();

function globalApiRateLimiter(req, res, next) {
  const path = req.path || '';
  const pathLower = path.toLowerCase();

  // Exempt static assets, health probes, local downloads, and web UI shells (preserve /api/* throttling)
  if (
    path === '/' ||
    path === '/health' ||
    path === '/ready' ||
    path === '/api/internal/realtime-relay' ||
    path.startsWith('/home') ||
    path.startsWith('/chat') ||
    path === '/admin' ||
    path.startsWith('/admin/') ||
    path.startsWith('/downloads') ||
    path.startsWith('/uploads') ||
    /\.(?:apk|js|mjs|css|png|jpe?g|webp|gif|svg|ico|woff2?|ttf|map)$/.test(pathLower)
  ) {
    return next();
  }

  const isCallRelayRoute =
    path.startsWith('/api/call/audio') ||
    path.startsWith('/api/call/frame') ||
    path.startsWith('/api/call/status') ||
    path.startsWith('/api/call/signal');

  const bucketMap = isCallRelayRoute ? callRelayRequests : apiRequests;
  const maxRequests = isCallRelayRoute ? CALL_RELAY_MAX_REQUESTS : API_MAX_REQUESTS;

  const ip = getClientIp(req);
  const now = Date.now();
  const entry = bucketMap.get(ip) || { count: 0, windowStart: now };

  if (now - entry.windowStart > API_WINDOW_MS) {
    entry.count = 1;
    entry.windowStart = now;
  } else {
    entry.count += 1;
  }
  bucketMap.set(ip, entry);

  if (bucketMap.size > 10000) {
    for (const [k, v] of bucketMap.entries()) {
      if (now - v.windowStart > API_WINDOW_MS) bucketMap.delete(k);
    }
  }

  if (entry.count > maxRequests) {
    return res.status(429).json({
      success: false,
      error: 'Rate limit exceeded. Please throttle your requests.',
      code: 'RATE_LIMIT_EXCEEDED'
    });
  }

  next();
}

function securityHeaders(req, res, next) {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('X-Frame-Options', 'SAMEORIGIN');
  res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin');

  const proto = String(req.headers['x-forwarded-proto'] || '').split(',')[0].trim().toLowerCase();
  if (req.secure || proto === 'https' || process.env.NODE_ENV === 'production') {
    res.setHeader('Strict-Transport-Security', 'max-age=31536000; includeSubDomains');
  }

  const reqPath = String(req.path || '');
  if (reqPath === '/chat' || reqPath.startsWith('/chat/')) {
    res.setHeader('Permissions-Policy', 'camera=(self), microphone=(self), geolocation=()');
    res.setHeader(
      'Content-Security-Policy',
      "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; font-src 'self' https://fonts.gstatic.com data:; img-src 'self' data: blob: https:; media-src 'self' data: blob: https:; connect-src 'self' https: wss: ws:; frame-ancestors 'self'; object-src 'none'; base-uri 'self'"
    );
  } else {
    res.setHeader('Permissions-Policy', 'camera=(), microphone=(), geolocation=()');
    if (reqPath === '/admin' || reqPath.startsWith('/admin/')) {
      res.setHeader(
        'Content-Security-Policy',
        "default-src 'self'; script-src 'self' https://unpkg.com; style-src 'self' 'unsafe-inline' https://unpkg.com https://fonts.googleapis.com; font-src 'self' https://fonts.gstatic.com data:; img-src 'self' data: blob: https:; connect-src 'self' https: wss: ws:; frame-ancestors 'self'; object-src 'none'; base-uri 'self'"
      );
    }
  }
  next();
}

function sanitizePrototypePollution(req, res, next) {
  if (req.body && typeof req.body === 'object') {
    delete req.body.__proto__;
    delete req.body.constructor;
    delete req.body.prototype;
  }
  next();
}

// Clean up memory maps every 10 minutes on persistent Node servers
if (!globalThis.__CF_WORKER__) {
  const cleanupTimer = setInterval(() => {
    const now = Date.now();
    for (const [ip, entry] of loginAttempts.entries()) {
      if (entry.blockedUntil < now && now - entry.firstAttempt > LOGIN_WINDOW_MS) {
        loginAttempts.delete(ip);
      }
    }
    for (const [ip, entry] of apiRequests.entries()) {
      if (now - entry.windowStart > API_WINDOW_MS) {
        apiRequests.delete(ip);
      }
    }
  }, 10 * 60 * 1000);
  if (typeof cleanupTimer.unref === 'function') cleanupTimer.unref();
}

module.exports = {
  getClientIp,
  adminLoginRateLimiter,
  globalApiRateLimiter,
  securityHeaders,
  sanitizePrototypePollution
};

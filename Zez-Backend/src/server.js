const express = require('express');
const cors = require('cors');
const { initializeDatabase, closeDatabase, pool } = require('./db');
const { startLifecycleCleanupScheduler, stopLifecycleCleanupScheduler } = require('./services/gameLifecycle');
require("dotenv").config();
const { globalApiRateLimiter, securityHeaders, sanitizePrototypePollution } = require('./middleware/security');
const deviceRouter = require('./routes/devices');
const callSyncRouter = require("./routes/callSync");
const callReadRouter = require("./routes/callRead");
const adminRouter = require("./routes/admin");
const appReleaseRouter = require("./routes/appRelease");
const webAuthRouter = require("./routes/webAuth");
const chatRouter = require("./routes/chat");
const storageRouter = require("./routes/storage");
const callSignalingRouter = require("./routes/callSignaling");
let musicRouter = null;
function getMusicRouter() {
  if (!musicRouter) {
    musicRouter = require("./routes/music");
  }
  return musicRouter;
}
const snakesLaddersModule = require("../games/snakes-and-ladders");
const triangleChainModule = require("../games/triangle-chain");
const locationRouter = require("./routes/location");
const { attachRealtimeWebSockets, closeRealtimeWebSockets } = require("./services/callRelayWs");
const realtimeEvents = require("./services/realtimeEvents");
const { getRoutingSnapshot, verifyRelaySignature } = require("./services/routingService");
const { redactSensitiveText, validateRuntimeConfig } = require("./config/runtimeConfig");
const { isOriginAllowed } = require("./config/corsConfig");
const path = require('path');
const fs = require('fs');

const app = express();
const port = Number(process.env.PORT || 3000);
const host = '0.0.0.0';
app.set('trust proxy', 1);
app.disable('x-powered-by');
app.use(securityHeaders);
if (!globalThis.__CF_WORKER__) {
  const compression = require('compression');
  app.use(compression({ threshold: 1024 }));
}

// Evaluate CORS before rate limiting so 429/error responses still carry valid CORS headers,
// and pass `req` so same-origin Render/custom-domain requests are always recognized.
app.use(cors((req, callback) => {
  const origin = req.headers && req.headers.origin;
  if (isOriginAllowed(origin, process.env, req)) {
    return callback(null, {
      origin: true,
      methods: ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'OPTIONS'],
      allowedHeaders: ['Content-Type', 'Authorization', 'X-User-Id', 'Cache-Control'],
      credentials: true,
      maxAge: 86400,
    });
  }
  console.warn(`[CORS] Rejected origin: ${redactSensitiveText(origin)}`);
  const err = new Error('Origin not allowed by CORS policy.');
  err.statusCode = 403;
  err.code = 'CORS_FORBIDDEN';
  return callback(err);
}));
app.use(globalApiRateLimiter);
app.use(express.json({
  limit: '10mb',
  verify: (req, _res, buf) => {
    if (req.originalUrl === '/api/internal/realtime-relay') {
      req.rawBody = buf.toString('utf8');
    }
  }
}));
app.use(sanitizePrototypePollution);

app.use((req, res, next) => {
  const timestamp = new Date().toISOString();
  // Log path only (omit query strings to prevent accidental token/PII leakage)
  console.log(`[${timestamp}] ${req.method} ${req.path}`);
  next();
});

let isShuttingDown = false;

app.get('/health', (_req, res) => {
  if (isShuttingDown) {
    return res.status(503).json({
      success: false,
      service: 'zez-backend',
      status: 'shutting_down'
    });
  }
  return res.json({
    success: true,
    service: 'zez-backend',
    status: 'ok',
    uptimeSeconds: Math.floor(process.uptime())
  });
});

async function handleReadinessCheck(_req, res) {
  if (isShuttingDown) {
    return res.status(503).json({
      success: false,
      service: 'zez-backend',
      status: 'shutting_down',
      database: 'closing'
    });
  }
  try {
    await require('./db').pool.query('SELECT 1');
    return res.json({
      success: true,
      service: 'zez-backend',
      status: 'ready',
      database: 'connected'
    });
  } catch (error) {
    console.error('Readiness check failed:', redactSensitiveText(error));
    return res.status(503).json({
      success: false,
      service: 'zez-backend',
      status: 'not_ready',
      database: 'unavailable'
    });
  }
}

app.get('/ready', handleReadinessCheck);
app.get('/health/ready', handleReadinessCheck);

app.post('/api/ping', async (req, res) => {
  const { source, event, timestamp, appId, appName, appVersion, androidId, persistentId } = req.body || {};
  const authHeader = req.headers['authorization'];
  let token = null;
  if (authHeader && authHeader.startsWith('Bearer ')) {
    token = authHeader.substring(7).trim();
  }

  try {
    const { pool } = require('./db');
    const crypto = require('node:crypto');
    let device = null;

    if (token) {
      const tokenHash = crypto.createHash('sha256').update(token).digest('hex');
      const dRes = await pool.query(`SELECT id, device_details FROM public.devices WHERE token_hash = $1`, [tokenHash]);
      if (dRes.rows.length > 0) device = dRes.rows[0];
    }

    if (!device && (androidId || persistentId)) {
      const dRes = await pool.query(
        `SELECT id, device_details FROM public.devices WHERE ($1::text IS NOT NULL AND androidid = $1) OR ($2::text IS NOT NULL AND persistentid = $2)`,
        [androidId || null, persistentId || null]
      );
      if (dRes.rows.length > 0) device = dRes.rows[0];
    }

    if (device) {
      const appKey = (appId === 'com.zez.app' || appName === 'Quacky') ? 'quacky' : ((appId === 'app.z.manager' || appName === 'ZEZ') ? 'zez' : null);
      let details = device.device_details || {};
      if (typeof details === 'string') {
        try { details = JSON.parse(details); } catch (e) { details = {}; }
      }
      if (!details.apps) details.apps = {};

      if (appKey) {
        details.apps[appKey] = {
          package: appId || (appKey === 'quacky' ? 'com.zez.app' : 'app.z.manager'),
          name: appName || (appKey === 'quacky' ? 'Quacky' : 'ZEZ'),
          version: appVersion || (appKey === 'quacky' ? '1.0.65' : '1.0.6'),
          installed: true,
          last_seen: new Date().toISOString()
        };
      }

      await pool.query(
        `UPDATE public.devices
         SET last_seen_at = NOW(),
             device_details = $2::jsonb,
             app_version = COALESCE($3, app_version),
             updated_at = NOW()
         WHERE id = $1`,
        [device.id, JSON.stringify(details), appVersion || null]
      );
    }
  } catch (err) {
    console.warn('[Ping] Device update warning:', err.message);
  }

  const routing = await getRoutingSnapshot().catch(() => null);
  res.json({ success: true, status: 'acknowledged', serverTime: new Date().toISOString(), routing });
});

// Public active backend route discovery (for client convergence)
app.get('/api/app/routes', async (_req, res) => {
  const routing = await getRoutingSnapshot();
  return res.json({ success: true, ...routing });
});

// Cross-host real-time push relay (CF Worker / replica -> active WebSocket Node host)
app.post('/api/internal/realtime-relay', (req, res) => {
  const rawBody = typeof req.rawBody === 'string' ? req.rawBody : JSON.stringify(req.body || {});
  const ts = req.header('x-zez-relay-ts');
  const sig = req.header('x-zez-relay-sig');
  if (!verifyRelaySignature(ts, rawBody, sig)) {
    return res.status(401).json({ success: false, error: 'Unauthorized relay signature.' });
  }
  const { eventName, payload } = req.body || {};
  if (!eventName || typeof eventName !== 'string') {
    return res.status(400).json({ success: false, error: 'eventName is required.' });
  }
  realtimeEvents.emit(eventName, payload);
  return res.json({ success: true });
});

const serverBaseDir = typeof __dirname !== "undefined" ? __dirname : (process.cwd ? process.cwd() : ".");

// Public Quacky Home & Web Chat Entry (Static UI)
const staticHtmlAndImageCache = {
  setHeaders(res, filePath) {
    if (/\.(?:png|jpe?g|webp|gif|svg|ico)$/i.test(filePath)) {
      res.setHeader('Cache-Control', 'public, max-age=604800');
    } else if (/\.html$/i.test(filePath)) {
      res.setHeader('Cache-Control', 'no-cache');
    }
  }
};
app.use('/home', express.static(path.join(serverBaseDir, 'public/home'), staticHtmlAndImageCache));
app.use('/chat/assets', express.static(path.join(serverBaseDir, 'public/chat/assets'), {
  maxAge: '365d',
  immutable: true,
}));
app.use('/chat', express.static(path.join(serverBaseDir, 'public/chat'), staticHtmlAndImageCache));

// Admin Web Portal (Static UI)
app.use('/admin', express.static(path.join(serverBaseDir, 'public/admin'), staticHtmlAndImageCache));

// Always resolve app-release-latest.apk to the active DB release before static files
app.get('/downloads/:filename', async (req, res, next) => {
  const reqFile = req.params.filename;
  if (!reqFile.endsWith('.apk')) return next();

  const localRequested = path.join(serverBaseDir, 'public/downloads', reqFile);
  if (reqFile !== 'app-release-latest.apk' && fs.existsSync(localRequested)) {
    return res.sendFile(localRequested);
  }

  try {
    const { pool } = require('./db');
    let result;
    if (reqFile === 'app-release-latest.apk') {
      result = await pool.query(
        `SELECT id, file_name, download_url FROM public.app_releases WHERE is_active = TRUE ORDER BY version_code DESC, id DESC LIMIT 1`
      );
    } else {
      result = await pool.query(
        `SELECT id, file_name, download_url FROM public.app_releases WHERE file_name = $1 OR download_url LIKE $2 ORDER BY id DESC LIMIT 1`,
        [reqFile, `%${reqFile}%`]
      );
    }
    if (result && result.rows.length > 0) {
      const row = result.rows[0];
      const activeFile = row.file_name;
      const activePath = path.join(serverBaseDir, 'public/downloads', activeFile);
      if (fs.existsSync(activePath)) {
        return res.sendFile(activePath);
      }
      return res.redirect(`/api/app/download/${row.id}`);
    }
  } catch (err) {
    console.error('Downloads fallback error:', err.message);
  }
  next();
});

if (globalThis.__CF_WORKER__) {
  app.use('/downloads', (_req, res) => res.status(404).json({ success: false, error: 'Download file not found.' }));
  app.use('/uploads', (_req, res) => res.status(404).json({ success: false, error: 'Legacy local upload not found.' }));
} else {
  app.use('/downloads', express.static(path.join(serverBaseDir, 'public/downloads')));
  app.use('/uploads', express.static(path.join(serverBaseDir, 'public/uploads')));
}
app.get('/', (_req, res) => res.redirect('/home'));

// API Routes
app.use('/api/admin', adminRouter);
app.use('/api/app', appReleaseRouter);
app.use('/api/devices', deviceRouter);
app.use('/api/calls', callSyncRouter);
app.use("/api/calls/read", callReadRouter);
app.use("/api/chat/web", webAuthRouter);
app.use("/api/chat", chatRouter);
app.use("/api/storage", storageRouter);
app.use("/api/call", callSignalingRouter);
app.use("/api/music", (req, res, next) => getMusicRouter()(req, res, next));
app.use("/api/games/snakes-and-ladders", snakesLaddersModule.router);
app.use("/api/games/triangle-chain", triangleChainModule.router);
app.use("/api/location", locationRouter);

app.use((error, _req, res, _next) => {
  if (error?.type === 'entity.too.large') {
    return res.status(413).json({
      success: false,
      error: 'Request body exceeds the limit.',
      code: 'BODY_TOO_LARGE'
    });
  }

  if (error instanceof SyntaxError && 'body' in error) {
    return res.status(400).json({
      success: false,
      error: 'Request body must contain valid JSON.',
      code: 'INVALID_JSON'
    });
  }

  console.error('Unhandled request error:', redactSensitiveText(error));
  const statusCode = error && Number.isInteger(error.statusCode) ? error.statusCode : 500;
  const isClientError = statusCode >= 400 && statusCode < 500;
  const msg = isClientError && error && typeof error.message === 'string'
    ? error.message
    : 'Unexpected server error.';
  return res.status(statusCode).json({
    success: false,
    error: msg,
    code: (error && error.code) || 'INTERNAL_ERROR'
  });
});

async function startServer() {
  const cfgCheck = validateRuntimeConfig(process.env);
  for (const warnMsg of cfgCheck.warnings) {
    console.warn(`[Config Warning] ${warnMsg}`);
  }
  if (!cfgCheck.ok) {
    throw new Error(`Invalid runtime configuration: ${cfgCheck.errors.join(' ')}`);
  }

  await initializeDatabase();
  await require("../games/snakes-and-ladders").initializeSnakesLaddersSchema();
  await require("../games/triangle-chain").initializeTriangleChainSchema();

  const server = app.listen(port, host, () => {
    console.log(`Zez API listening on port ${port}`);
    console.log('Server started at http://localhost:' + port);
    console.log('GET  /health');
    console.log('GET  /ready');
    console.log('POST /api/ping');
    console.log('POST /api/devices/register');
    console.log('POST /api/calls/sync');
  });

  attachRealtimeWebSockets(server);
  startLifecycleCleanupScheduler(pool);

  const shutdown = () => {
    if (isShuttingDown) return;
    isShuttingDown = true;
    stopLifecycleCleanupScheduler();
    closeRealtimeWebSockets();
    const forceTimer = setTimeout(() => {
      console.error('Graceful shutdown timed out; forcing exit.');
      process.exit(1);
    }, 10000);
    if (typeof forceTimer.unref === 'function') forceTimer.unref();

    server.close(async () => {
      clearTimeout(forceTimer);
      try {
        await closeDatabase();
        process.exit(0);
      } catch (error) {
        console.error('Error while closing database:', redactSensitiveText(error));
        process.exit(1);
      }
    });
  };

  process.on('SIGTERM', shutdown);
  process.on('SIGINT', shutdown);
}

process.on('unhandledRejection', (reason) => {
  console.error('[Unhandled Rejection]', redactSensitiveText(reason));
});
process.on('uncaughtException', (err) => {
  console.error('[Uncaught Exception]', redactSensitiveText(err));
});

if (require.main === module) {
  startServer().catch(async (error) => {
    console.error('Could not initialize PostgreSQL:', error);
    process.exit(1);
  });
}

module.exports = app;

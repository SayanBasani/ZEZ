// Cloudflare Worker Entry Point for Zez Backend
// Bridges Cloudflare Worker fetch requests to the Express.js application

globalThis.__CF_WORKER__ = true;

// Polyfill Node globals in ES module bundle if missing
if (typeof globalThis.__dirname === 'undefined') {
  globalThis.__dirname = '/var/task';
}
if (typeof globalThis.__filename === 'undefined') {
  globalThis.__filename = '/var/task/worker.js';
}

const { runWithRequestContext } = require('./utils/requestContext');

let cachedApp = null;

function injectEnv(env) {
  if (env && typeof env === 'object') {
    for (const [key, val] of Object.entries(env)) {
      if (typeof val === 'string' && val.length > 0 && !process.env[key]) {
        process.env[key] = val;
      }
    }
  }
}

function getApp(env) {
  injectEnv(env);
  if (cachedApp) return cachedApp;

  try {
    cachedApp = require('./server');
    return cachedApp;
  } catch (err) {
    console.error('[CF Worker Init Error]', err && err.message ? err.message : String(err));
    throw err;
  }
}

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);

    // Diagnostic route disabled for unauthenticated callers in production
    if (url.pathname === '/api/cf-diagnostics') {
      const auth = request.headers.get('authorization') || '';
      if (!auth.startsWith('Bearer ')) {
        return new Response(JSON.stringify({ success: false, error: 'Unauthorized' }), {
          status: 401,
          headers: { 'Content-Type': 'application/json' }
        });
      }
      return new Response(JSON.stringify({
        status: 'ok',
        time: new Date().toISOString(),
        processEnvDb: Boolean(process.env.DATABASE_URL),
        hasFallbackDb: Boolean(process.env.DATABASE_URL_FALLBACK),
        hasCachedApp: Boolean(cachedApp)
      }), {
        headers: { 'Content-Type': 'application/json' }
      });
    }

    // If request is for static assets and not an API/dynamic route, let Cloudflare Assets handle it
    const pathname = url.pathname;
    const isDynamicRoute =
      pathname === '/' ||
      pathname === '/health' ||
      pathname === '/ready' ||
      pathname === '/api' ||
      pathname.startsWith('/api/') ||
      pathname.startsWith('/downloads/');

    if (!isDynamicRoute && env.ASSETS && typeof env.ASSETS.fetch === 'function') {
      try {
        const assetResp = await env.ASSETS.fetch(request);
        if (assetResp.status !== 404) {
          return assetResp;
        }
      } catch (_) {}
    }

    let app;
    try {
      app = getApp(env);
    } catch (err) {
      const msg = String((err && err.message) || '');
      const code = msg.includes('DATABASE_URL is not configured')
        ? 'MISSING_DATABASE_URL'
        : 'INIT_FAILED';
      return new Response(JSON.stringify({
        success: false,
        error: 'Backend initialization failed.',
        code
      }), {
        status: 500,
        headers: { 'Content-Type': 'application/json' }
      });
    }

    try {
      // Bridge incoming Request to Express
      const http = require('http');
      const net = require('net');

      const socket = new net.Socket();
      const req = new http.IncomingMessage(socket);
      req.method = request.method;
      req.url = url.pathname + url.search;

      const headers = {};
      for (const [k, v] of request.headers.entries()) {
        headers[k.toLowerCase()] = v;
      }

      let bodyBuffer = null;
      if (request.body && request.method !== 'GET' && request.method !== 'HEAD') {
        try {
          const arrayBuf = await request.arrayBuffer();
          bodyBuffer = Buffer.from(arrayBuf);
          headers['content-length'] = String(bodyBuffer.length);
        } catch (_) {}
      }

      req.headers = headers;
      req.socket = {
        remoteAddress: headers['cf-connecting-ip'] || headers['x-forwarded-for'] || '127.0.0.1',
        remotePort: 443,
        destroy() {},
        encrypted: true
      };
      req.connection = req.socket;

      // Pre-parse JSON body so express routers receive ready req.body
      if (bodyBuffer && (headers['content-type'] || '').includes('application/json')) {
        try {
          req.body = JSON.parse(bodyBuffer.toString('utf8'));
        } catch (_) {}
      }

      const res = new http.ServerResponse(req);
      res.assignSocket(socket);

      // Capture headers passed via res.writeHead(...) so res.getHeaders() includes them
      const explicitWriteHeadHeaders = {};
      const origWriteHead = res.writeHead.bind(res);
      res.writeHead = function (statusCode, statusMessage, headersObj) {
        let hdrs = headersObj;
        let reason = statusMessage;
        if (typeof statusMessage === 'object' && statusMessage !== null) {
          hdrs = statusMessage;
          reason = undefined;
        }
        res.statusCode = statusCode;
        if (reason) res.statusMessage = reason;
        if (hdrs && typeof hdrs === 'object') {
          for (const [hk, hv] of Object.entries(hdrs)) {
            if (hv !== undefined) {
              explicitWriteHeadHeaders[hk.toLowerCase()] = hv;
              try { res.setHeader(hk, hv); } catch (_) {}
            }
          }
        }
        try { return origWriteHead(statusCode, statusMessage, headersObj); } catch (_) { return res; }
      };

      const chunks = [];
      let resolved = false;
      const responsePromise = new Promise((resolve) => {
        const finishResponse = () => {
          if (resolved) return;
          resolved = true;

          const respHeaders = new Headers();
          const rawHeaders = res.getHeaders ? res.getHeaders() : {};
          for (const [k, v] of Object.entries(rawHeaders)) {
            if (Array.isArray(v)) {
              for (const item of v) respHeaders.append(k, String(item));
            } else if (v !== undefined) {
              respHeaders.set(k, String(v));
            }
          }
          for (const [k, v] of Object.entries(explicitWriteHeadHeaders)) {
            if (Array.isArray(v)) {
              respHeaders.delete(k);
              for (const item of v) respHeaders.append(k, String(item));
            } else if (v !== undefined) {
              respHeaders.set(k, String(v));
            }
          }

          const bodyBuf = (request.method === 'HEAD' || res.statusCode === 204 || res.statusCode === 304)
            ? null
            : Buffer.concat(chunks);

          resolve(new Response(bodyBuf, {
            status: res.statusCode || 200,
            statusText: res.statusMessage || 'OK',
            headers: respHeaders
          }));
        };

        res.write = function (chunk, encoding, cb) {
          if (chunk !== undefined && chunk !== null) {
            if (Buffer.isBuffer(chunk)) chunks.push(chunk);
            else if (chunk instanceof Uint8Array) chunks.push(Buffer.from(chunk));
            else chunks.push(Buffer.from(String(chunk), typeof encoding === 'string' ? encoding : 'utf8'));
          }
          if (typeof encoding === 'function') encoding();
          else if (typeof cb === 'function') cb();
          return true;
        };

        res.end = function (chunk, encoding, cb) {
          if (chunk !== undefined && chunk !== null) {
            if (Buffer.isBuffer(chunk)) chunks.push(chunk);
            else if (chunk instanceof Uint8Array) chunks.push(Buffer.from(chunk));
            else chunks.push(Buffer.from(String(chunk), typeof encoding === 'string' ? encoding : 'utf8'));
          }
          if (typeof encoding === 'function') encoding();
          else if (typeof cb === 'function') cb();
          finishResponse();
        };
      });

      runWithRequestContext(ctx, () => {
        app(req, res);

        if (bodyBuffer && bodyBuffer.length > 0) {
          req.push(bodyBuffer);
        }
        req.push(null);
      });

      return await responsePromise;
    } catch (err) {
      return new Response(JSON.stringify({
        success: false,
        error: 'Unhandled worker error: ' + err.message,
        stack: err.stack
      }), {
        status: 500,
        headers: { 'Content-Type': 'application/json' }
      });
    }
  }
};

// Cloudflare Worker Entry Point for Zez Backend
// Bridges Cloudflare Worker fetch requests to the Express.js application

// Polyfill Node globals in ES module bundle if missing
if (typeof globalThis.__dirname === 'undefined') {
  globalThis.__dirname = '/var/task';
}
if (typeof globalThis.__filename === 'undefined') {
  globalThis.__filename = '/var/task/worker.js';
}

let cachedApp = null;
let initError = null;

function getApp(env) {
  if (initError) throw initError;
  if (cachedApp) return cachedApp;

  try {
    // Inject Cloudflare env variables into process.env if available
    if (env && typeof env === 'object') {
      for (const [key, val] of Object.entries(env)) {
        if (typeof val === 'string' && !process.env[key]) {
          process.env[key] = val;
        }
      }
    }

    cachedApp = require('./server');
    return cachedApp;
  } catch (err) {
    initError = err;
    throw err;
  }
}

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);

    // Diagnostic route to inspect worker state & env keys safely
    if (url.pathname === '/api/cf-diagnostics') {
      return new Response(JSON.stringify({
        status: 'ok',
        time: new Date().toISOString(),
        hasEnv: Boolean(env),
        envKeys: env ? Object.keys(env).filter(k => k !== 'ASSETS') : [],
        processEnvDb: Boolean(process.env.DATABASE_URL),
        initError: initError ? (initError.message + '\n' + initError.stack) : null
      }), {
        headers: { 'Content-Type': 'application/json' }
      });
    }

    // If request is for static assets and not an API/dynamic route, let Cloudflare Assets handle it
    const pathname = url.pathname;
    const isApiRoute = pathname.startsWith('/api/') || pathname === '/health';

    if (!isApiRoute && env.ASSETS && typeof env.ASSETS.fetch === 'function') {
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
      return new Response(JSON.stringify({
        success: false,
        error: 'Failed to initialize backend on Cloudflare Worker: ' + err.message,
        stack: err.stack,
        hint: !process.env.DATABASE_URL ? 'DATABASE_URL secret is not set in Cloudflare Workers settings.' : undefined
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

      const chunks = [];
      const responsePromise = new Promise((resolve) => {
        res.write = function (chunk, encoding, cb) {
          if (chunk) chunks.push(Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk, encoding));
          if (typeof encoding === 'function') encoding();
          else if (typeof cb === 'function') cb();
          return true;
        };

        res.end = function (chunk, encoding, cb) {
          if (chunk) chunks.push(Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk, encoding));
          if (typeof encoding === 'function') encoding();
          else if (typeof cb === 'function') cb();

          const respHeaders = new Headers();
          const rawHeaders = res.getHeaders ? res.getHeaders() : {};
          for (const [k, v] of Object.entries(rawHeaders)) {
            if (Array.isArray(v)) {
              for (const item of v) respHeaders.append(k, item);
            } else if (v !== undefined) {
              respHeaders.set(k, String(v));
            }
          }

          const bodyBuf = Buffer.concat(chunks);
          resolve(new Response(bodyBuf, {
            status: res.statusCode || 200,
            statusText: res.statusMessage || 'OK',
            headers: respHeaders
          }));
        };
      });

      app(req, res);

      if (bodyBuffer && bodyBuffer.length > 0) {
        req.push(bodyBuffer);
      }
      req.push(null);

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

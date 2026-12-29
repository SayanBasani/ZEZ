const { AsyncLocalStorage } = require("node:async_hooks");

const requestContextStorage = new AsyncLocalStorage();

function runWithRequestContext(cfCtx, fn) {
  return requestContextStorage.run({ cfCtx: cfCtx || null }, fn);
}

/**
 * Registers background promises with Cloudflare Worker ctx.waitUntil() when active,
 * falling back to safe detached execution on Node.js.
 */
function waitUntil(promise) {
  if (!promise || typeof promise.then !== "function") return promise;
  const wrapped = Promise.resolve(promise).catch(() => {});
  const store = requestContextStorage.getStore();
  if (store && store.cfCtx && typeof store.cfCtx.waitUntil === "function") {
    try {
      store.cfCtx.waitUntil(wrapped);
    } catch (_) {}
  }
  return wrapped;
}

module.exports = {
  runWithRequestContext,
  waitUntil,
};

const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");
const fs = require("node:fs");
const path = require("node:path");

const app = require("../src/server");
const { pool } = require("../src/db");
const { createAdminToken } = require("../src/middleware/adminAuth");
const realtimeEvents = require("../src/services/realtimeEvents");
const { invalidateRoutingCache } = require("../src/services/routingService");

function startTestServer() {
  return new Promise((resolve) => {
    const srv = http.createServer(app);
    srv.listen(0, "127.0.0.1", () => {
      const addr = srv.address();
      resolve({ server: srv, baseUrl: `http://127.0.0.1:${addr.port}` });
    });
  });
}

function createInMemoryRoutesPoolMock(initialRows) {
  let rows = initialRows.map((r) => ({ ...r }));
  let nextId = Math.max(0, ...rows.map((r) => Number(r.id))) + 1;

  async function execSql(sql, params = []) {
    const q = String(sql).replace(/\s+/g, " ").trim();
    if (q.includes("FROM public.backend_routes WHERE is_active = TRUE")) {
      const active = rows
        .filter((r) => r.is_active)
        .sort((a, b) => (Number(b.is_primary) - Number(a.is_primary)) || (a.priority - b.priority) || (a.id - b.id));
      return { rowCount: active.length, rows: active.map((r) => ({ ...r })) };
    }
    if (q.includes("FROM public.backend_routes ORDER BY")) {
      const sorted = [...rows].sort((a, b) => (Number(b.is_primary) - Number(a.is_primary)) || (a.priority - b.priority) || (a.id - b.id));
      return { rowCount: sorted.length, rows: sorted.map((r) => ({ ...r })) };
    }
    if (q.includes("SELECT id FROM public.backend_routes WHERE LOWER(url) = LOWER($1)")) {
      const hit = rows.filter((r) => r.url.toLowerCase() === String(params[0]).toLowerCase());
      return { rowCount: hit.length, rows: hit.map((r) => ({ id: r.id })) };
    }
    if (q.includes("SELECT id, url, label FROM public.backend_routes WHERE id = $1")) {
      const hit = rows.filter((r) => Number(r.id) === Number(params[0]));
      return { rowCount: hit.length, rows: hit.map((r) => ({ id: r.id, url: r.url, label: r.label })) };
    }
    if (q.includes("UPDATE public.backend_routes SET is_primary = FALSE")) {
      for (const r of rows) {
        if (params.length === 0 || Number(r.id) !== Number(params[0])) {
          r.is_primary = false;
          r.updated_at = new Date().toISOString();
        }
      }
      return { rowCount: 1, rows: [] };
    }
    if (q.includes("UPDATE public.backend_routes SET is_primary = TRUE")) {
      const hit = rows.find((r) => Number(r.id) === Number(params[0]));
      if (hit) {
        hit.is_primary = true;
        hit.updated_at = new Date().toISOString();
      }
      return { rowCount: hit ? 1 : 0, rows: [] };
    }
    if (q.startsWith("INSERT INTO public.backend_routes")) {
      const isPrimaryInsert = q.includes("VALUES ($1, $2, $3, $4, TRUE, $5");
      const newRow = {
        id: nextId++,
        url: params[0],
        label: params[1],
        supports_ws: params[2],
        is_active: params[3],
        is_primary: isPrimaryInsert,
        priority: params[4],
        updated_at: new Date().toISOString(),
      };
      rows.push(newRow);
      return { rowCount: 1, rows: [{ ...newRow }] };
    }
    if (q.startsWith("UPDATE public.backend_routes SET url = $2")) {
      const hit = rows.find((r) => Number(r.id) === Number(params[0]));
      if (!hit) return { rowCount: 0, rows: [] };
      hit.url = params[1];
      hit.label = params[2];
      hit.supports_ws = params[3];
      hit.is_active = params[4];
      hit.is_primary = params[5];
      hit.priority = params[6];
      hit.updated_at = new Date().toISOString();
      return { rowCount: 1, rows: [{ ...hit }] };
    }
    if (q.startsWith("DELETE FROM public.backend_routes WHERE id = $1")) {
      const idx = rows.findIndex((r) => Number(r.id) === Number(params[0]));
      if (idx < 0) return { rowCount: 0, rows: [] };
      const [removed] = rows.splice(idx, 1);
      return { rowCount: 1, rows: [{ id: removed.id }] };
    }
    return { rowCount: 0, rows: [] };
  }

  return {
    getRows: () => rows,
    query: async (sql, params) => execSql(sql, params),
    runTransaction: async (queries) => {
      const out = [];
      for (const q of queries) {
        out.push(await execSql(q.text, q.params));
      }
      return out;
    },
  };
}

test("Phase 31: Admin Backend Routes CRUD, HTTPS validation, last-active guard, probe, and Admin UI integrity", async () => {
  const adminDir = path.join(__dirname, "..", "src", "public", "admin");
  const adminHtml = fs.readFileSync(path.join(adminDir, "index.html"), "utf8");
  const adminJs = fs.readFileSync(path.join(adminDir, "admin.js"), "utf8");
  assert.equal(adminHtml.includes("id=\"backendRoutesCard\""), true);
  assert.equal(adminHtml.includes("id=\"addBackendRouteForm\""), true);
  assert.equal(adminHtml.includes("id=\"backendRoutesTableBody\""), true);
  assert.equal(adminJs.includes("data-route-action="), true);

  const origQuery = pool.query.bind(pool);
  const origRunTx = pool.runTransaction.bind(pool);
  const adminToken = createAdminToken("route-admin");

  const { server: probeTargetSrv, baseUrl: probeTargetBase } = await startTestServer();
  const mock = createInMemoryRoutesPoolMock([
    {
      id: 1,
      url: "https://zez-backend.sayanbasani1.workers.dev",
      label: "Cloudflare Edge",
      supports_ws: false,
      is_active: true,
      is_primary: true,
      priority: 10,
      updated_at: "2026-12-29T16:00:00.000Z",
    },
    {
      id: 2,
      url: probeTargetBase,
      label: "Local Probe Target",
      supports_ws: true,
      is_active: true,
      is_primary: false,
      priority: 20,
      updated_at: "2026-12-29T16:00:00.000Z",
    },
  ]);

  pool.query = mock.query;
  pool.runTransaction = mock.runTransaction;
  invalidateRoutingCache();

  const { server, baseUrl } = await startTestServer();
  const headers = {
    "Content-Type": "application/json",
    Authorization: `Bearer ${adminToken}`,
  };

  try {
    // 1. Auth required
    const unauth = await fetch(`${baseUrl}/api/admin/backend-routes`);
    assert.equal(unauth.status, 401);

    // 2. List initial routes
    const listRes = await fetch(`${baseUrl}/api/admin/backend-routes`, { headers });
    assert.equal(listRes.status, 200);
    const listJson = await listRes.json();
    assert.equal(listJson.routes.length, 2);
    assert.equal(listJson.summary.activeCount, 2);

    // 3. Reject non-HTTPS URLs and duplicate URLs
    const badHttp = await fetch(`${baseUrl}/api/admin/backend-routes`, {
      method: "POST",
      headers,
      body: JSON.stringify({ url: "http://insecure.example.com", label: "Bad" }),
    });
    assert.equal(badHttp.status, 400);
    const badHttpJson = await badHttp.json();
    assert.equal(badHttpJson.code, "INVALID_ROUTE_URL");

    const dupRes = await fetch(`${baseUrl}/api/admin/backend-routes`, {
      method: "POST",
      headers,
      body: JSON.stringify({ url: "https://zez-backend.sayanbasani1.workers.dev/extra/path", label: "Dup" }),
    });
    assert.equal(dupRes.status, 409);

    // 4. Add a new valid HTTPS primary route and verify realtime broadcast
    let broadcastRouting = null;
    realtimeEvents.once("routing_sync:all", (r) => { broadcastRouting = r; });
    const addRes = await fetch(`${baseUrl}/api/admin/backend-routes`, {
      method: "POST",
      headers,
      body: JSON.stringify({
        url: "https://new-node.onrender.com/",
        label: "New Render Node",
        supportsWs: true,
        isPrimary: true,
        priority: 15,
      }),
    });
    assert.equal(addRes.status, 201);
    const addJson = await addRes.json();
    assert.equal(addJson.route.url, "https://new-node.onrender.com");
    assert.equal(addJson.route.isPrimary, true);
    assert.equal(addJson.routing.activeBackendUrl, "https://new-node.onrender.com");
    assert.equal(broadcastRouting?.activeBackendUrl, "https://new-node.onrender.com");

    // 5. Probe route #2 against local server /health
    const probeRes = await fetch(`${baseUrl}/api/admin/backend-routes/2/probe`, {
      method: "POST",
      headers,
    });
    assert.equal(probeRes.status, 200);
    const probeJson = await probeRes.json();
    assert.equal(probeJson.reachable, true);
    assert.equal(probeJson.httpStatus, 200);
    assert.ok(probeJson.latencyMs >= 1);

    // 6. Disable #1 and #2, then verify disabling/removing the last active route (#3) is blocked
    await fetch(`${baseUrl}/api/admin/backend-routes/1`, {
      method: "PATCH",
      headers,
      body: JSON.stringify({ isActive: false }),
    });
    await fetch(`${baseUrl}/api/admin/backend-routes/2`, {
      method: "PATCH",
      headers,
      body: JSON.stringify({ isActive: false }),
    });

    const lockDisable = await fetch(`${baseUrl}/api/admin/backend-routes/3`, {
      method: "PATCH",
      headers,
      body: JSON.stringify({ isActive: false }),
    });
    assert.equal(lockDisable.status, 400);
    assert.equal((await lockDisable.json()).code, "LAST_ACTIVE_ROUTE");

    const lockDelete = await fetch(`${baseUrl}/api/admin/backend-routes/3`, {
      method: "DELETE",
      headers,
    });
    assert.equal(lockDelete.status, 400);
    assert.equal((await lockDelete.json()).code, "LAST_ACTIVE_ROUTE");

    // 7. Re-enable #1 so #3 can be deleted cleanly, promoting #1 back to primary
    const enableRes = await fetch(`${baseUrl}/api/admin/backend-routes/1`, {
      method: "PATCH",
      headers,
      body: JSON.stringify({ isActive: true }),
    });
    assert.equal(enableRes.status, 200);

    const delRes = await fetch(`${baseUrl}/api/admin/backend-routes/3`, {
      method: "DELETE",
      headers,
    });
    assert.equal(delRes.status, 200);
    const delJson = await delRes.json();
    assert.equal(delJson.routing.activeBackendUrl, "https://zez-backend.sayanbasani1.workers.dev");
  } finally {
    realtimeEvents.removeAllListeners("routing_sync:all");
    pool.query = origQuery;
    pool.runTransaction = origRunTx;
    invalidateRoutingCache();
    server.close();
    probeTargetSrv.close();
  }
});

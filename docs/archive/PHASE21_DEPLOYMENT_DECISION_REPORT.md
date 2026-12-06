# PHASE 21 — STAGING & PRODUCTION HOSTING DEPLOYMENT DECISION REPORT

**Date:** 2026-12-06  
**Status:** **AWAITING EXPLICIT USER APPROVAL (STAGE 2 GATE)**  
**Scope:** Hosting architecture decision for `Zez-Backend` (Express REST API, `/ws/call` & `/ws/notify` stateful WebSocket relay, 5-minute `gameLifecycle` cleanup, and `src/public` static Admin Dashboard).

---

## 1. Current Architecture Constraints

1. **Stateful WebSockets (`callRelayWs.js`):** `/ws/call` and `/ws/notify` bind to Node.js `http.Server` `'upgrade'` events and maintain in-memory `Map`s (`callRooms`, `notifySubscribers`, `wsUpgradeRateMap`).
2. **Background Scheduler (`gameLifecycle.js`):** `startLifecycleCleanupScheduler` runs a 5-minute `setInterval` inside the Node.js process with an in-memory `cleanupInFlight` overlap guard.
3. **Database (`db.js`):** Connects to Neon PostgreSQL with `sslmode=verify-full` (`pg.Pool` on Node.js; `@neondatabase/serverless` HTTP driver on Cloudflare Workers).
4. **Object Storage & Admin Dashboard:** Backblaze B2 S3 API for media/APKs; static Admin Dashboard served from `Zez-Backend/src/public`.

---

## 2. Hosting Provider Comparison

| Criterion | **Render Starter** | **Railway Hobby** | **Fly.io (`shared-cpu-1x`)** | **Cloudflare Workers + Durable Objects** |
|---|---|---|---|---|
| **Pricing** | **\$7 / month** flat per service (billed pro-rata/sec; Hobby workspace \$0/mo) | **\$5 / month** base (includes \$5 usage credit; excess billed: CPU \$20/vCPU-mo, RAM \$10/GB-mo, egress \$0.05/GB) | Usage-based (~**\$3.69 / month** for 512 MB RAM always-on; ~**\$2.19 / mo** for 256 MB; egress \$0.02/GB NA/EU) | **\$5 / month** Workers Paid base + DO usage (\$0.15/M req, \$12.50/M GB-sec, SQLite storage \$0.20/GB-mo) |
| **Resource Limits** | 0.5 vCPU, 512 MB RAM, 100 GB bandwidth | Up to Hobby usage limits; 5 GB volume cap; 7-day log history | 1 shared vCPU, 256–512+ MB RAM configurable | 128 MB isolate memory; DO per-object compute/storage limits |
| **Persistent WebSockets (`/ws/call`, `/ws/notify`)** | **Native, always-on** (no fixed WS idle timeout; closes only on deploy/restart) | **Native, always-on** (continuous execution) | **Native, always-on** (if `min_machines_running = 1` / auto-stop disabled) | **Requires refactor** of `callRelayWs.js` into Durable Objects (`CallRoomDO`, `NotifyUserDO`) using Hibernatable WebSockets |
| **Background Jobs (`gameLifecycle.js`)** | **Runs natively in-process** (zero code changes) | **Runs natively in-process** (zero code changes) | **Runs natively in-process** (zero code changes) | **Requires refactor** to Cloudflare Cron Triggers (`[triggers] crons = ["*/5 * * * *"]`) |
| **Cold Starts / Availability** | **Zero spin-down** (always-on) | **Zero spin-down** (always-on) | **Zero spin-down** when auto-stop is disabled | Near-zero isolate cold starts, but stateful DO migration required |
| **Deployment & Rollback** | Native `render.yaml` Blueprint (already created) + 1-click UI deploy rollback | Git/Docker deploy + dashboard deployment rollback | `Dockerfile` (already created) + `fly.toml` + `fly releases rollback` | `wrangler deploy` / `wrangler rollback` (high migration effort for DO) |
| **Operational Complexity** | **Lowest** — runs current `Zez-Backend` as-is | **Low** — runs current `Zez-Backend` as-is | **Medium** — requires `fly.toml` + `auto_stop_machines = 'off'` tuning | **High** — requires rewriting `callRelayWs.js` & `gameLifecycle` scheduling |

---

## 3. Recommendation (Requires Explicit Approval)

- **Recommended Option:** **Render Starter (\$7/month)** (single always-on Node.js Web Service using [render.yaml](file:///d:/Call%20Log%20Mannager/Zez-Backend/render.yaml)), or **Railway Hobby (\$5/month)** if lower initial staging cost is preferred.
- **Rationale:** Both run the verified `Zez-Backend` codebase **without architectural modification**, preserve in-memory `callRooms` and `notifySubscribers`, support `/ws/call` & `/ws/notify` and `/ready`, and avoid the medium-high risk of rewriting `callRelayWs.js` for Cloudflare Durable Objects before staging validation.
- **Approval Required:** **No hosting provider or paid tier has been approved yet.** Per Phase 21 Section 2, deployment is **STOPPED** at this gate until you explicitly approve the target hosting provider and staging environment provisioning.

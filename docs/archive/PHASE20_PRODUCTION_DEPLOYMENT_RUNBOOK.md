# PHASE 20 — PRODUCTION DEPLOYMENT & ROLLBACK RUNBOOK

**Target System:** `Zez-Backend`, `QuackyAndroid` (`com.zez.app`), `Zez` (`com.zez.manager`)  
**Recommended Hosting:** Persistent Node.js Web Service (**Render Starter** via [render.yaml](file:///d:/Call%20Log%20Mannager/Zez-Backend/render.yaml), or container via [Dockerfile](file:///d:/Call%20Log%20Mannager/Zez-Backend/Dockerfile)) + **Neon PostgreSQL** + **Backblaze B2**

---

## 1. Required Infrastructure

1. **Application Server:** Persistent Node.js 20+ host (Render Web Service `starter` plan, Railway, or Fly.io) running `node src/server.js` with persistent WebSocket support (`/ws/call`, `/ws/notify`) and in-process 5-minute `gameLifecycle` cleanup.
2. **Database:** Neon PostgreSQL (`sslmode=verify-full` enforced automatically by [db.js](file:///d:/Call%20Log%20Mannager/Zez-Backend/src/db.js)).
3. **Object Storage:** Backblaze B2 bucket with S3-compatible API credentials.
4. **Static Admin Dashboard:** Served directly by `Zez-Backend/src/public` on the same origin (no separate Next.js host required).
5. **Android Release Signing:** Operator-managed JKS/PKCS12 production keystore (stored outside Git).

---

## 2. Environment-Variable Checklist

Configure these in the hosting provider's encrypted secret store (see [Zez-Backend/.env.example](file:///d:/Call%20Log%20Mannager/Zez-Backend/.env.example)):

| Variable | Required | Notes |
|---|---|---|
| `NODE_ENV` | Yes | Set to `production` |
| `HOST` | Yes | `0.0.0.0` |
| `PORT` | Yes | `3000` (or platform-injected `PORT`) |
| `DATABASE_URL` | Yes | Neon PostgreSQL connection string (`-pooler` recommended, `sslmode=verify-full`) |
| `ADMIN_SESSION_SECRET` | Yes (Prod) | Random secret >= 16 chars (32+ bytes hex/base64 recommended); startup fails in `production` if missing/short |
| `ADMIN_USERNAME` | Yes | Admin dashboard username |
| `ADMIN_PASSWORD` | Yes | Strong admin dashboard password |
| `ADMIN_API_PASSWORD` | Yes | Strong admin API password |
| `CORS_ALLOWED_ORIGINS` | Recommended | Comma-separated production browser origins (e.g. `https://your-service.onrender.com`) |
| `B2_KEY_ID` | Yes | Backblaze B2 key ID |
| `B2_APPLICATION_KEY` | Yes | Backblaze B2 application key |
| `B2_KEY_NAME` | Yes | Backblaze B2 key name |
| `B2_BUCKET_NAME` | Yes | Backblaze B2 bucket name |
| `B2_BUCKET_ID` | Yes | Backblaze B2 bucket ID |
| `B2_ENDPOINT` | Yes | Backblaze B2 S3 endpoint URL |

---

## 3. Hosting Architecture & Rationale

- **Recommended:** Persistent Node.js (`Zez-Backend/src/server.js` on **Render Starter** at \$7/mo, or **Railway** / **Fly.io**).
- **Why not Free Tier or Stateless Cloudflare Workers for WS:**
  - Render Free spins down after 15 minutes of inactivity, dropping `/ws/notify` listeners and causing cold-start delays on incoming calls.
  - Cloudflare Workers isolates cannot share `callRelayWs.js` in-memory `callRooms` and `notifySubscribers` Maps without migrating to Cloudflare Durable Objects + Cron Triggers.

---

## 4. Database Connectivity Requirements

- `DATABASE_URL` must point to Neon PostgreSQL with TLS (`sslmode=verify-full` is enforced in [db.js](file:///d:/Call%20Log%20Mannager/Zez-Backend/src/db.js)).
- Normal server startup runs idempotent `CREATE TABLE IF NOT EXISTS` / `CREATE INDEX IF NOT EXISTS` checks only (no destructive `DROP` or `TRUNCATE`).
- Use `/ready` (or `/health/ready`) to verify live Neon connectivity (`SELECT 1`).

---

## 5. WebSocket Verification Procedure

After deploying to the persistent Node.js host, verify `/ws/notify` and `/ws/call` upgrade handling:
1. Obtain a valid active device Bearer token (`<DEVICE_TOKEN>`).
2. Test `/ws/notify` upgrade with `wscat` (or Node `net`/`tls` client):
   ```bash
   npx wscat -c "wss://<PRODUCTION_HOST>/ws/notify" -H "Authorization: Bearer <DEVICE_TOKEN>"
   ```
   Expected: `101 Switching Protocols` and connection remains open (heartbeat pings every 15s, 60s idle timeout).
3. Verify unauthorized upgrade returns `401 Unauthorized`:
   ```bash
   curl -i -N -H "Connection: Upgrade" -H "Upgrade: websocket" -H "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==" -H "Sec-WebSocket-Version: 13" "https://<PRODUCTION_HOST>/ws/notify"
   ```

---

## 6. Android Release Signing Procedure

**Never commit keystores or passwords to Git.** Both `QuackyAndroid/app/build.gradle` and `Zez/app/build.gradle` block `assembleRelease` if production signing credentials are absent.

### Required Environment Variables
- `ZEZ_KEYSTORE_FILE` — absolute path to the `.jks` / `.keystore` file
- `ZEZ_KEYSTORE_PASSWORD` — keystore password
- `ZEZ_KEY_ALIAS` — signing key alias
- `ZEZ_KEY_PASSWORD` — key password

### Option A — Local Signed Build (PowerShell)
```powershell
$env:ZEZ_KEYSTORE_FILE = "D:\secure\zez-release.jks"
$env:ZEZ_KEYSTORE_PASSWORD = "<prompted-secret>"
$env:ZEZ_KEY_ALIAS = "zez-release"
$env:ZEZ_KEY_PASSWORD = "<prompted-secret>"

Set-Location "d:\Call Log Mannager\QuackyAndroid"
.\gradlew.bat assembleRelease --no-daemon

Set-Location "d:\Call Log Mannager\Zez"
.\gradlew.bat assembleRelease --no-daemon
```
*(Alternatively, place a gitignored `keystore.properties` in each Android project root.)*

### Option B — GitHub Actions CI/CD ([android-release.yml](file:///d:/Call%20Log%20Mannager/.github/workflows/android-release.yml))
1. Add repository secrets: `ZEZ_KEYSTORE_BASE64`, `ZEZ_KEYSTORE_PASSWORD`, `ZEZ_KEY_ALIAS`, `ZEZ_KEY_PASSWORD`.
2. Trigger **Actions -> Android Build & Controlled Release -> Run workflow (`build_release: true`)**.
3. Download the signed APKs from the `zez-signed-release-apks` artifact.

---

## 7. Deployment Sequence

1. **Pre-flight:** Confirm all 35+ backend tests and Android Debug/Unit/Release-guard checks pass on the release commit.
2. **Provision Secrets:** Populate all variables from Section 2 in Render (or target container host).
3. **Deploy Backend:** Create/update the Render Web Service from [Zez-Backend/render.yaml](file:///d:/Call%20Log%20Mannager/Zez-Backend/render.yaml) (note `autoDeploy: false` for controlled manual deploys) or build & push [Zez-Backend/Dockerfile](file:///d:/Call%20Log%20Mannager/Zez-Backend/Dockerfile).
4. **Verify Probes:** Confirm `GET /health` returns `200` and `GET /ready` returns `200` (`"database":"connected"`).
5. **Verify Failover List:** Confirm primary URL in `BackendFailoverManager.java` resolves to the live persistent Node.js host before building signed APKs.
6. **Build & Distribute Signed APKs:** Run Section 6 and distribute/upload via OTA (`/api/app/upload`) or Play Console.

---

## 8. Post-Deployment Smoke Tests

```bash
# 1. Process liveness
curl -fsS https://<PRODUCTION_HOST>/health

# 2. Neon PostgreSQL readiness
curl -fsS https://<PRODUCTION_HOST>/ready

# 3. Unauthenticated admin boundary (must return 401)
curl -i https://<PRODUCTION_HOST>/api/admin/devices

# 4. Admin login & game monitoring
curl -fsS -X POST https://<PRODUCTION_HOST>/api/admin/login \
  -H "Content-Type: application/json" \
  -d '{"username":"<ADMIN_USERNAME>","password":"<ADMIN_PASSWORD>"}'
```
Then verify two physical/emulator devices end-to-end: device registration, chat message delivery, Snakes & Ladders / Triangle Chain / Tic-Tac-Toe round, and voice/video call setup over `/ws/notify` + `/ws/call`.

---

## 9. Rollback Procedure

1. **Backend (Render):** In Render Dashboard -> Service `zez-backend` -> **Events / Deploys** -> select the previous healthy deploy -> **Rollback to this deploy** (note `graceful shutdown` drains `/ws/*` via `closeRealtimeWebSockets()` and closes `pg.Pool` on `SIGTERM`).
2. **Backend (Container):** Re-deploy the previous immutable image tag (`docker pull <registry>/zez-backend:<prev-tag>`).
3. **Android OTA Rollback:** Enable rollback or publish the prior stable release via `POST /api/app/settings/rollback` / `POST /api/app/releases/:id/publish` (requires `adminAuth` Bearer JWT).

---

## 10. Incident Response & Log Inspection

- **Render Logs:** View live stdout/stderr in Render Dashboard -> **Logs** (or `render logs -r <service-id>`).
- **Redaction:** [runtimeConfig.js](file:///d:/Call%20Log%20Mannager/Zez-Backend/src/config/runtimeConfig.js) (`redactSensitiveText`) strips Bearer tokens, DB URL passwords, and secret assignments from uncaught/unhandled/readiness logs.
- **Database Outage:** `/health` remains `200` (preventing restart loops) while `/ready` returns `503` (`"database":"unavailable"`). Check Neon Console status and connection pooler limits.

---

## 11. Expected Costs & Provider Limitations

| Provider | Tier / Plan | Monthly Cost (Est.) | Persistent WS & Scheduler | Notes / Limitations |
|---|---|---|---|---|
| **Render** | Starter (Recommended) | ~\$7 / mo | Yes (always-on) | Zero spin-down; 512 MB RAM, 0.5 CPU; supports `render.yaml` |
| **Railway** | Hobby | \$5 / mo + usage | Yes (always-on) | Usage-based RAM/CPU over \$5 credit |
| **Fly.io** | shared-cpu-1x (512 MB) | ~\$3–6 / mo | Yes (if `min_machines_running = 1`) | Requires `Dockerfile` + `fly.toml`; auto-stop must be disabled for `/ws/notify` |
| **Neon PostgreSQL** | Free / Launch | \$0 (Free) / \$19+ | N/A (Managed DB) | Free tier has compute/storage limits and auto-suspend after 5m idle (first query ~1-2s wake) |
| **Backblaze B2** | Pay-as-you-go | \$0–1 / mo (low volume) | N/A (Object Storage) | First 10 GB storage free; egress fees apply beyond daily free cap |
| **Cloudflare Workers** | Free / \$5 Paid | \$0 / \$5 | **No** (without Durable Objects) | Stateless isolates cannot share `callRelayWs.js` Maps |

---

## 12. Actions Requiring Explicit Human Approval

1. Provisioning production secrets (`DATABASE_URL`, `ADMIN_SESSION_SECRET`, `ADMIN_PASSWORD`, `B2_*`).
2. Creating or uploading the production Android release keystore (`ZEZ_KEYSTORE_*`).
3. Selecting and authorizing paid hosting (Render Starter / Railway / Fly.io).
4. Executing any live production deployment (`render` / `docker` / `wrangler deploy`).
5. Publishing signed release APKs to users or Google Play.

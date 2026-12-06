# PHASE 19 — COMPREHENSIVE SECURITY AUDIT PLAN

## 1. Audit Scope
- **Android Clients**: `QuackyAndroid` (`com.zez.app`) and `Zez` (`com.zez.manager`) — token storage, SQLite, SharedPreferences, `AndroidManifest.xml` exported components/permissions, deep links, WebViews, R8, release signing.
- **Backend (`Zez-Backend`)**: All Express routes (`admin.js`, `appRelease.js`, `callRead.js`, `callSignaling.js`, `callSync.js`, `chat.js`, `devices.js`, `location.js`, `music.js`, `storage.js`), WebSocket relay (`callRelayWs.js`), game engines (`snakes-and-ladders`, `triangle-chain`, `chat_games` Tic-Tac-Toe), database (`db.js`), Admin UI (`src/public/admin/index.html`), and Cloudflare Worker (`worker.js`, `wrangler.toml`).

## 2. Security Boundaries & Trust Zones
1. **Untrusted Public Internet** → Cloudflare Edge / Node.js HTTP & WebSocket endpoints.
2. **Authenticated Device Boundary** → `deviceAuth` (`Authorization: Bearer` SHA-256 `token_hash` lookup in `public.devices`) + server-side `chat_users.device_id` resolution.
3. **Administrator Boundary** → `adminAuth` (HMAC-SHA256 JWT + `adminLoginRateLimiter`).
4. **Data & Storage Boundary** → Neon PostgreSQL (`sslmode=verify-full`) & Backblaze B2 object storage.

## 3. Test Methodology
- Static source-code audit across every backend route, middleware, WebSocket handler, Android manifest, and local SQLite/SharedPreferences class.
- Dependency vulnerability scan (`npm audit`).
- Automated penetration & regression testing against live Neon PostgreSQL and local HTTP/WebSocket servers using isolated test accounts.
- Android Debug/Release/Unit-test verification for both `QuackyAndroid` and `Zez`.

## 4. Known Limitations
- No destructive testing or scanning against production Cloudflare/Neon data.
- Production Android release keystore is not provisioned in this environment.
- Headless emulators cannot verify physical microphone/speaker acoustics.

# PHASE 17 — IMPLEMENTATION & VERIFICATION CHECKLIST

1. **Repository & Configuration Audit**
   - [x] Verify Phase 13–16 reports and git working tree.
   - [ ] Check release signing env vars (`ZEZ_KEYSTORE_*`) and `keystore.properties` presence without exposing secrets.
   - [ ] Inspect `wrangler.toml`, `worker.js`, `server.js`, and `callRelayWs.js` for Cloudflare vs Node.js state ownership.
2. **Production Release Signing & Artifact Audit**
   - [ ] Verify `applicationId`, `versionCode`, `versionName`, `minifyEnabled`, `shrinkResources`, `allowBackup`, and `usesCleartextTraffic` for `QuackyAndroid` and `Zez`.
   - [ ] Inspect built APK signing certificates (`keytool`/`apksigner`) and confirm whether production signing is configured or blocked.
3. **Two-Emulator Real Workflow E2E (`emulator-5556` & `emulator-5554`)**
   - [ ] Install latest `QuackyAndroid` Debug APK (with `SecureTokenStore`) on both emulators.
   - [ ] A. Authentication: independent identities, `SecureTokenStore` `enc_v1:` migration, restart persistence.
   - [ ] B. Chat: bidirectional text messaging & delivery verification.
   - [ ] C. Calls: initiate, incoming ring, accept, WebSocket `/ws/call`, end call.
   - [ ] D. Games: multiplayer invitation, join/play/finish, no stale active sessions.
   - [ ] E. Lifecycle: background/foreground & process restart.
4. **Backend, Database & Cloudflare Readiness**
   - [ ] Evaluate Option A (Persistent Node.js WebSocket + CF HTTP) vs Option B (Cloudflare Durable Objects).
   - [ ] Document deployment checklist, health checks, and rollback plan (no automatic production deploy).
5. **Full Regression & Final Report**
   - [ ] Run all 33 backend tests sequentially + `QuackyAndroid` & `Zez` Debug/Release/Unit tests.
   - [ ] Update Graphify and deliver `PHASE17_FINAL_REPORT.md`.

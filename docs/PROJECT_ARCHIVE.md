# Project Documentation & Historical Archive

> All historical phase reports, UI audits, release logs, and companion specs from earlier milestones have been consolidated here to keep the repository clean. Full verbatim historical reports remain preserved in Git history (snapshot commit `0fcc38e`).

---

## 1. Ecosystem Summary

- **Quacky (`./QuackyAndroid`, `com.zez.app`):** Primary Android app (Java 17, `compileSdk 34`, `targetSdk 34`, `minSdk 26`, Gradle 9.6.0) featuring encrypted 1-on-1 chat (Normal & Secret modes), in-app VoIP voice/video calling, background call-log sync (`WorkManager`), alarms, gallery & recycle bin, YMusic player, multiplayer mini-games (Triangle Chain, Tic-Tac-Toe, Snakes & Ladders), hardware diagnostics, and in-app OTA updates.
- **Zez (`./Zez`, `com.zez.manager`):** Companion Android app sharing the backend API, B2 storage, failover routing, local SQLite call-log buffering (`CallLogDbHelper`), music, alarms, gallery recovery, and isolated OTA channel (`appId=zez`).
- **Backend (`./Zez-Backend`):** Node.js (`>= 20`) / Express 5 server with Neon PostgreSQL, Backblaze B2 (`@aws-sdk/client-s3`), WebSocket relays (`/ws/call`, `/ws/notify`), `/admin` portal, and OTA APK distribution.

---

## 2. Signing, Release & OTA Reference

- **Shared Release Key:** Both Android apps use the production PKCS12 signing key (alias `zez-release`, SHA-256 `DF:7D:AE:98:8D:EE:45:63:DC:45:74:20:5D:96:3C:BB:DA:E6:FC:E0:A0:6D:B6:2F:B9:2D:3D:EB:68:87:67:CA`). Never commit `.p12`, `.keystore`, `keystore.properties`, or `.env` files.
- **Local Signing Setup:** Run `./scripts/setup-local-signing.ps1` from the repository root to generate gitignored `keystore.properties` files.
- **OTA Publishing:** `./Zez-Backend/scripts/publish_release.js --app quacky|zez` stages the signed release APK, uploads it to Backblaze B2, and records `versionCode`, `versionName`, `packageName`, and `sha256_checksum` in `public.app_releases`. In-app `AppUpdateHelper` verifies SHA-256, package ID, and signing certificate before installation.
- **Latest Baseline Versions:**
  - **Quacky (`com.zez.app`):** `1.0.78` (`versionCode 79`)
  - **Zez (`com.zez.manager`):** `1.0.16` (`versionCode 17`)

---

## 3. Hosting, Database & Testing

- **Hosts:** Render (`zez-chat-backend0-1.onrender.com`, `zez-chat-backend.onrender.com`, `zez-chat-backend-87vv.onrender.com`) and Cloudflare Workers (`zez-backend.sayanbasani1.workers.dev`), backed by Neon PostgreSQL and Backblaze B2.
- **Backend Checks:** `npm run type-check`, `node -c src/server.js`, and `node --test` suites under `./Zez-Backend/tests/` and `./Zez-Backend/games/`.
- **Android Unit Tests:** `./gradlew testDebugUnitTest --no-daemon` inside `./QuackyAndroid` and `./Zez`.

---

## 4. Consolidated Milestone History

- **Phases 13–30 (Core Backend, Security, Call Sync & OTA):** Hardened auth/encryption, PostgreSQL schema, Backblaze B2 media/OTA pipeline, WebSocket call signaling, and physical-device release validation.
- **Phases UI-1 through UI-2Q (Quacky UI & Mini-Games):** Rebuilt Triangle Chain (with pixel-reference visual fidelity, token flight, audio/combo feedback, and Easy/Medium/High AI bots), unified `GameSetupActivity`, added Tic-Tac-Toe & Snakes and Ladders local bots, and verified two-device gameplay.
- **Zez Assistant & Cleanup:** Evaluated and prototyped local AI/ASR/recovery modules, then cleanly removed the discontinued Assistant feature while preserving Gallery, Alarms, Music, and adding offline-first `CallLogDbHelper` (`zez_call_logs.db`) sync.

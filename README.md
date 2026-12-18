# Quacky & Zez (`Call Log Mannager`)

A native Java Android ecosystem consisting of two Android applications (**Quacky** and **Zez**) backed by a shared **Node.js / Express 5** API, **Neon PostgreSQL**, **Backblaze B2** object storage, WebSocket signaling, and an in-app **OTA release system**.

---

## 1. Applications & Backend Overview

- **Quacky (`QuackyAndroid` — `com.zez.app`):** Primary Android client with encrypted 1-on-1 chat (Normal & Secret modes), in-app VoIP voice/video calling, background call-log synchronization (`WorkManager`), alarms, gallery & recycle bin, YMusic player, multiplayer mini-games (Tic Tac Toe, Snakes & Ladders), hardware telemetry, and in-app OTA updates.
- **Zez (`Zez` — `com.zez.manager`):** Companion Android client sharing the backend API, storage, failover routing, and isolated OTA release channel (`appId=zez`).
- **Backend (`Zez-Backend`):** Express 5 (`^5.1.0`) server (`Node >= 20`) providing REST endpoints, stateful WebSocket relays (`/ws/call`, `/ws/notify`), `/admin` web portal, Backblaze B2 storage, and OTA APK distribution.

---

## 2. Repository Structure

```text
D:\Call Log Mannager\
├── README.md                          # Central project manual & navigation
├── FINAL_RELEASE_EXECUTION_REPORT.md  # Latest verified release & OTA publication report
├── PROJECT_DOCUMENTATION.md           # Detailed API, 20-table DB schema & architecture reference
├── QuackyAndroid/                     # Quacky Android app (com.zez.app, Gradle 9.6.0)
├── Zez/                               # Zez companion Android app (com.zez.manager, Gradle 9.6.0)
├── Zez-Backend/                       # Node.js / Express 5 backend, Render & Worker configs
├── Companion-App-Spec/                # Companion app module design specifications
├── scripts/                           # Setup & signing helpers (setup-local-signing.ps1, etc.)
└── docs/                              # Organized guides & archived historical reports
    ├── PROJECT_OVERVIEW.md
    ├── DEVELOPMENT_GUIDE.md
    ├── ANDROID_SIGNING_AND_RELEASE_GUIDE.md
    ├── BACKEND_GUIDE.md
    ├── DEPLOYMENT_AND_HOSTING.md
    ├── TESTING_GUIDE.md
    ├── SECURITY_GUIDE.md
    ├── RELEASE_HISTORY.md
    ├── DOCUMENTATION_INVENTORY_AND_CLEANUP_REPORT.md
    └── archive/                       # Historical Phase 13–28 reports & checklists
```

---

## 3. Technology Stack & Prerequisites

- **Android:** Java 17, `compileSdk 34`, `targetSdk 34`, `minSdk 26`, Gradle Wrapper `9.6.0`
- **Backend:** Node.js `>= 20`, Express `5.1.0`, PostgreSQL (`pg` / Neon), Backblaze B2 (`@aws-sdk/client-s3`)
- **Required Local Tools:** JDK 17, Android SDK (or Android Studio), Node.js `>= 20`, `adb` (for device/emulator installs)

---

## 4. Initial Setup & Running Locally (Windows PowerShell)

### Backend Setup (One-Time)
```powershell
# Run from: D:\Call Log Mannager\Zez-Backend
cd "D:\Call Log Mannager\Zez-Backend"
npm install
Copy-Item .env.example .env
```
Edit `Zez-Backend/.env` (gitignored) and fill in `DATABASE_URL`, `ENCRYPTION_KEY`, `PORTABLE_ENCRYPTION_KEY`, `ADMIN_USERNAME`, `ADMIN_PASSWORD`, `ADMIN_API_PASSWORD`, `ADMIN_SESSION_SECRET`, `CORS_ALLOWED_ORIGINS`, and `B2_*`. Never commit `.env`.

### Run Backend Daily
```powershell
# Run from: D:\Call Log Mannager\Zez-Backend
cd "D:\Call Log Mannager\Zez-Backend"
npm run dev     # auto-reloads on changes (node --watch src/server.js)
# or: npm start # production-style start (node src/server.js)
```
Expected result: Server listens on `http://localhost:3000` (`GET /health`, `GET /ready`, `GET /admin`).

### Run Android Apps (Android Studio or Debug APK)
- **Android Studio:** Open `D:\Call Log Mannager\QuackyAndroid` or `D:\Call Log Mannager\Zez` and run the `app` (`debug`) configuration.
- **Debug Build & Install (`QuackyAndroid`):**
  ```powershell
  # Run from: D:\Call Log Mannager\QuackyAndroid
  cd "D:\Call Log Mannager\QuackyAndroid"
  .\gradlew.bat assembleDebug --no-daemon
  adb install -r "D:\Call Log Mannager\QuackyAndroid\app\build\outputs\apk\debug\app-debug.apk"
  ```
- **Debug Build & Install (`Zez`):**
  ```powershell
  # Run from: D:\Call Log Mannager\Zez
  cd "D:\Call Log Mannager\Zez"
  .\gradlew.bat assembleDebug --no-daemon
  adb install -r "D:\Call Log Mannager\Zez\app\build\outputs\apk\debug\app-debug.apk"
  ```

---

## 5. Running Tests

```powershell
# Backend type-check & syntax check (from D:\Call Log Mannager\Zez-Backend)
cd "D:\Call Log Mannager\Zez-Backend"
npm run type-check
node -c src/server.js

# Backend offline unit/security suites
node --test tests/phase12_security.test.js
node --test games/triangle-chain/tests/*.test.js
node --test games/snakes-and-ladders/tests/*.test.js
node --test tests/phase20_infrastructure.test.js

# Backend live Neon DB OTA compatibility test (requires .env DATABASE_URL)
node tests/phase21_ota_compatibility.test.js

# Android unit tests
cd "D:\Call Log Mannager\QuackyAndroid"; .\gradlew.bat testDebugUnitTest --no-daemon
cd "D:\Call Log Mannager\Zez"; .\gradlew.bat testDebugUnitTest --no-daemon
```
See [docs/TESTING_GUIDE.md](docs/TESTING_GUIDE.md) for the full sequential Neon DB integration suite list.

---

## 6. Signed Release Builds & OTA Update System

Both apps share one permanent PKCS12 keystore (`D:\AndroidSigning\zez-production.p12`, alias `zez-release`, SHA-256 `DF:7D:AE:98:8D:EE:45:63:DC:45:74:20:5D:96:3C:BB:DA:E6:FC:E0:A0:6D:B6:2F:B9:2D:3D:EB:68:87:67:CA`).

1. **One-time local signing setup** (masked input, writes gitignored `keystore.properties`):
   ```powershell
   powershell -ExecutionPolicy Bypass -File "D:\Call Log Mannager\scripts\setup-local-signing.ps1"
   ```
2. **Build signed Release APKs:**
   ```powershell
   cd "D:\Call Log Mannager\QuackyAndroid"; .\gradlew.bat assembleRelease --no-daemon
   cd "D:\Call Log Mannager\Zez"; .\gradlew.bat assembleRelease --no-daemon
   ```
3. **How OTA Works:** `Zez-Backend/scripts/publish_release.js --app quacky|zez` stages the APK, uploads it to Backblaze B2, and records `versionCode`, `versionName`, `packageName`, and `sha256_checksum` in `public.app_releases`. In-app `AppUpdateHelper` verifies SHA-256, package ID, and signing certificate before Android installer handoff.
   See **[docs/ANDROID_SIGNING_AND_RELEASE_GUIDE.md](docs/ANDROID_SIGNING_AND_RELEASE_GUIDE.md)** before cutting any future release.

---

## 7. Current Release Status & Known Limitations

| App | Package ID | Published Version | Release Signing | Render OTA & B2 SHA-256 | In-App OTA Install |
|---|---|---|---|---|---|
| **Quacky** | `com.zez.app` | `1.0.76` (`77`) | `zez-production.p12` (`zez-release`) | **PASS** (`2,960,451` bytes) | **In-place OTA ready (`76 -> 77`)** |
| **Zez** | `com.zez.manager` | `1.0.15` (`16`) | `zez-production.p12` (`zez-release`) | **PASS** (`2,592,681` bytes) | **NOT TESTED** |

- **One-Time User Migration:** Devices still running older `Android Debug`-signed builds (`Quacky <= 1.0.74`, `Zez <= 1.0.14`) must back up/sync local data, uninstall the old debug build, and clean-install the new production-signed APK.
- **Cloudflare Worker vs. Render:** `zez-backend.sayanbasani1.workers.dev` returned `500 Backend initialization failed.` on `/api/app/latest`; Android `BackendFailoverManager` automatically fails over to the Render hosts, which served the new releases cleanly.
- **Open Operational Items:** Confirming the single always-on primary Render WebSocket host (`zez-chat-backend0-1.onrender.com`, `zez-chat-backend.onrender.com`, or `zez-chat-backend-87vv.onrender.com`) and executing the two-phone physical audio/video call checklist remain pending.

---

## 8. Documentation Navigation

| Guide | Purpose |
|---|---|
| [docs/PROJECT_OVERVIEW.md](docs/PROJECT_OVERVIEW.md) | High-level summary of Quacky, Zez, and Zez-Backend |
| [docs/DEVELOPMENT_GUIDE.md](docs/DEVELOPMENT_GUIDE.md) | Prerequisites, local setup, and daily run commands |
| [docs/ANDROID_SIGNING_AND_RELEASE_GUIDE.md](docs/ANDROID_SIGNING_AND_RELEASE_GUIDE.md) | **Standalone permanent signing, CI/CD, OTA release, backup & troubleshooting manual** |
| [docs/BACKEND_GUIDE.md](docs/BACKEND_GUIDE.md) | Backend entry points, `.env` variables, and OTA isolation |
| [docs/DEPLOYMENT_AND_HOSTING.md](docs/DEPLOYMENT_AND_HOSTING.md) | Render, Cloudflare Worker, Neon DB & Backblaze B2 status |
| [docs/TESTING_GUIDE.md](docs/TESTING_GUIDE.md) | Offline, Neon DB, and Android unit test commands |
| [docs/SECURITY_GUIDE.md](docs/SECURITY_GUIDE.md) | Keystore/Git hygiene, auth, crypto, and OTA security controls |
| [docs/RELEASE_HISTORY.md](docs/RELEASE_HISTORY.md) | Published release table, migration guide, and archive index |
| [FINAL_RELEASE_EXECUTION_REPORT.md](FINAL_RELEASE_EXECUTION_REPORT.md) | Latest verified release execution & checksum audit |
| [PROJECT_DOCUMENTATION.md](PROJECT_DOCUMENTATION.md) | Detailed legacy API & 20-table PostgreSQL reference |
| [Companion-App-Spec/README.md](Companion-App-Spec/README.md) | Zez companion module design specifications |
| [docs/DOCUMENTATION_INVENTORY_AND_CLEANUP_REPORT.md](docs/DOCUMENTATION_INVENTORY_AND_CLEANUP_REPORT.md) | Full Markdown audit, archiving summary & link verification |
| [docs/ZEZ_ASSISTANT_REMOVAL_REPORT.md](docs/ZEZ_ASSISTANT_REMOVAL_REPORT.md) | Complete ZEZ Assistant feature removal & verification report |
| [docs/archive/assistant/](docs/archive/assistant/) | Archived historical Assistant specs & Phases 3–16 reports (discontinued feature) |
| [docs/ZEZ_BACKUP_MANIFEST.md](docs/ZEZ_BACKUP_MANIFEST.md) | Verified local ZEZ backup inventory & restoration guide |
| [docs/PHASE_1_CORS_REPOSITORY_AND_ARCHITECTURE_REPORT.md](docs/PHASE_1_CORS_REPOSITORY_AND_ARCHITECTURE_REPORT.md) | Phase 1 Render CORS fix, web routes & repository audit |
| [docs/PHASE_2_REPOSITORY_CLEANUP_REPORT.md](docs/PHASE_2_REPOSITORY_CLEANUP_REPORT.md) | Phase 2 ZEZ backup, cleanup & assistant preparation report |
| [docs/archive/](docs/archive/) | Retained historical Phase 13–28 reports & checklists |

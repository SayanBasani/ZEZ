# Quacky & Zez

A native Android ecosystem consisting of two Android applications (**Quacky** and **Zez**) backed by a shared **Node.js / Express 5** API, **Neon PostgreSQL**, **Backblaze B2** object storage, WebSocket signaling, and an in-app **OTA release system**.

---

## 1. Applications & Backend Overview

- **Quacky (`./QuackyAndroid` — `com.zez.app`):** Primary Android client with encrypted 1-on-1 chat (Normal & Secret modes), in-app VoIP voice/video calling, background call-log synchronization (`WorkManager`), alarms, gallery & recycle bin, YMusic player, multiplayer mini-games (Triangle Chain, Tic-Tac-Toe, Snakes & Ladders), hardware telemetry, and in-app OTA updates.
- **Zez (`./Zez` — `com.zez.manager`):** Companion Android client sharing the backend API, storage, failover routing, local SQLite call-log buffering (`CallLogDbHelper`), music, alarms, gallery, and isolated OTA release channel (`appId=zez`).
- **Backend (`./Zez-Backend`):** Express 5 (`^5.1.0`) server (`Node >= 20`) providing REST endpoints, stateful WebSocket relays (`/ws/call`, `/ws/notify`), `/admin` web portal, Backblaze B2 storage, and OTA APK distribution.

---

## 2. Repository Structure

```text
.
├── README.md                    # Project overview & setup guide
├── QuackyAndroid/               # Quacky Android app (com.zez.app, Gradle 9.6.0)
├── Zez/                         # Zez companion Android app (com.zez.manager, Gradle 9.6.0)
├── Zez-Backend/                 # Node.js / Express 5 backend, Render & Worker configs
├── scripts/                     # Setup & signing helpers
└── docs/
    └── PROJECT_ARCHIVE.md       # Consolidated architecture, signing & milestone archive
```

---

## 3. Technology Stack & Prerequisites

- **Android:** Java 17, `compileSdk 34`, `targetSdk 34`, `minSdk 26`, Gradle Wrapper `9.6.0`
- **Backend:** Node.js `>= 20`, Express `5.1.0`, PostgreSQL (`pg` / Neon), Backblaze B2 (`@aws-sdk/client-s3`)
- **Required Tools:** JDK 17, Android SDK (or Android Studio), Node.js `>= 20`, `adb`

---

## 4. Initial Setup & Running Locally

> Run all commands from the repository root unless noted otherwise.

### Backend Setup (One-Time)
```powershell
cd ./Zez-Backend
npm install
Copy-Item .env.example .env
```
Edit `./Zez-Backend/.env` (gitignored) and fill in `DATABASE_URL`, `ENCRYPTION_KEY`, `PORTABLE_ENCRYPTION_KEY`, `ADMIN_USERNAME`, `ADMIN_PASSWORD`, `ADMIN_API_PASSWORD`, `ADMIN_SESSION_SECRET`, `CORS_ALLOWED_ORIGINS`, and `B2_*`. Never commit `.env`.

### Run Backend
```powershell
cd ./Zez-Backend
npm run dev     # auto-reloads on changes (node --watch src/server.js)
# or: npm start # production-style start (node src/server.js)
```
Expected result: Server listens on `http://localhost:3000` (`GET /health`, `GET /ready`, `GET /admin`).

### Run Android Apps (Android Studio or Debug APK)
- **Android Studio:** Open `./QuackyAndroid` or `./Zez` and run the `app` (`debug`) configuration.
- **Debug Build & Install (`QuackyAndroid`):**
  ```powershell
  cd ./QuackyAndroid
  .\gradlew.bat assembleDebug --no-daemon
  adb install -r ./app/build/outputs/apk/debug/app-debug.apk
  ```
- **Debug Build & Install (`Zez`):**
  ```powershell
  cd ./Zez
  .\gradlew.bat assembleDebug --no-daemon
  adb install -r ./app/build/outputs/apk/debug/app-debug.apk
  ```

---

## 5. Running Tests

```powershell
# Backend type-check, syntax check & offline suites
cd ./Zez-Backend
npm run type-check
node -c src/server.js
node --test tests/phase12_security.test.js
node --test games/triangle-chain/tests/*.test.js
node --test games/snakes-and-ladders/tests/*.test.js
node --test tests/phase20_infrastructure.test.js

# Android unit tests (run inside ./QuackyAndroid or ./Zez)
.\gradlew.bat testDebugUnitTest --no-daemon
```

---

## 6. Signed Release Builds & OTA System

1. **One-time local signing setup** (writes gitignored `keystore.properties`):
   ```powershell
   powershell -ExecutionPolicy Bypass -File ./scripts/setup-local-signing.ps1
   ```
2. **Build signed Release APKs** (inside `./QuackyAndroid` and `./Zez`):
   ```powershell
   .\gradlew.bat assembleRelease --no-daemon
   ```
3. **OTA Publishing:** `./Zez-Backend/scripts/publish_release.js --app quacky|zez` uploads the signed APK to Backblaze B2 and registers its metadata and SHA-256 checksum in `public.app_releases`.

---

## 7. Documentation

- **[docs/PROJECT_ARCHIVE.md](docs/PROJECT_ARCHIVE.md)** — Consolidated signing/OTA details, hosting reference, and historical milestone archive.

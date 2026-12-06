# Development Guide

All commands below use Windows PowerShell syntax and verified workspace paths.

---

## Prerequisites

- **Node.js:** `>= 20` (tested on Node `v24.18.1`)
- **Java JDK:** JDK 17 (used by both Android projects)
- **Android SDK:** `compileSdk 34` / `targetSdk 34` / `minSdk 26`
- **Gradle Wrapper:** `9.6.0` (`.\gradlew.bat` included in both `QuackyAndroid` and `Zez`)
- **Database & Storage (for backend):** Neon / PostgreSQL connection string (`DATABASE_URL`) and Backblaze B2 credentials (`B2_*`)

---

## 1. Backend Setup & Daily Run (`Zez-Backend`)

1. **Install dependencies** (run once or after `package.json` updates):
   ```powershell
   cd "D:\Call Log Mannager\Zez-Backend"
   npm install
   ```
2. **Configure environment variables:** Copy `Zez-Backend/.env.example` to `Zez-Backend/.env` (gitignored) and populate `DATABASE_URL`, `ENCRYPTION_KEY`, `PORTABLE_ENCRYPTION_KEY`, `ADMIN_USERNAME`, `ADMIN_PASSWORD`, `ADMIN_API_PASSWORD`, `ADMIN_SESSION_SECRET`, `CORS_ALLOWED_ORIGINS`, and `B2_*`.
3. **Run the development server** (auto-reloads on file changes):
   ```powershell
   cd "D:\Call Log Mannager\Zez-Backend"
   npm run dev
   ```
   Or start normally (also available via `scripts\run-backend.ps1`):
   ```powershell
   cd "D:\Call Log Mannager\Zez-Backend"
   npm start
   ```
   Expected result: Server listens on `http://localhost:3000` (`GET /health`, `GET /ready`, `GET /admin`).

---

## 2. Building & Running `QuackyAndroid` (`com.zez.app`)

### Android Studio
Open `D:\Call Log Mannager\QuackyAndroid` as a Gradle project and select the `app` run configuration (`debug` variant).

### Command Line (Debug Build & Install)
```powershell
cd "D:\Call Log Mannager\QuackyAndroid"
.\gradlew.bat assembleDebug --no-daemon
adb install -r "D:\Call Log Mannager\QuackyAndroid\app\build\outputs\apk\debug\app-debug.apk"
```

---

## 3. Building & Running `Zez` (`com.zez.manager`)

### Android Studio
Open `D:\Call Log Mannager\Zez` as a Gradle project and select the `app` run configuration (`debug` variant).

### Command Line (Debug Build & Install)
```powershell
cd "D:\Call Log Mannager\Zez"
.\gradlew.bat assembleDebug --no-daemon
adb install -r "D:\Call Log Mannager\Zez\app\build\outputs\apk\debug\app-debug.apk"
```

> [!NOTE]
> The legacy helper `scripts\run-android.ps1` still references `ZezAndroid/` from an older layout. Use the `QuackyAndroid\` and `Zez\` Gradle commands above.

---

## 4. Building Signed Release APKs

Release signing requires local gitignored `keystore.properties` (configured once via `scripts\setup-local-signing.ps1`) or `ZEZ_KEYSTORE_*` environment variables. See [ANDROID_SIGNING_AND_RELEASE_GUIDE.md](ANDROID_SIGNING_AND_RELEASE_GUIDE.md) for the complete setup and verification workflow.

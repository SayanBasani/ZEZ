# Final Quacky Release Report — Version 1.0.78 (Build 79)

**Repository:** `https://github.com/SayanBasani/ZEZ.git`  
**Branch:** `main`  
**Target Application:** QuackyAndroid (`com.zez.app`)

---

## 1. Release Identity & Artifact

- **Version Name:** `1.0.78`
- **Version Code:** `79`
- **Package ID:** `com.zez.app`
- **Local Release APK Path:** `QuackyAndroid/app/build/outputs/apk/release/app-release.apk` (kept local, not committed to Git)
- **APK File Size:** `3,473,639` bytes
- **APK SHA-256:** `061C570CD6B03608C39EAF542B45D138A6E291F05A28427574D306DDB1490F56`

---

## 2. Signing Certificate Verification — `PASS`

- **Keystore Used:** `D:\AndroidSigning\zez-production.p12` (PKCS12, alias `zez-release`, configured via local `QuackyAndroid/keystore.properties`, no credentials exposed).
- **Verified Signer #1 Certificate (`apksigner verify --print-certs`):**
  - DN: `CN=Sayan Basani, OU=Zez, O=Zez, L=Bankura, ST=West Bengal, C=91`
  - **SHA-256:** `df7dae988dee4563dc4574205d963cbbdae6fce0a06db62fb92d3deb688767ca` (exact match to permanent release certificate)
- **Badging (`aapt2 dump badging`):** `package: name='com.zez.app' versionCode='79' versionName='1.0.78'`.

---

## 3. Automated Tests & Build Results — `PASS`

Executed in `D:\Call Log Mannager\QuackyAndroid`:

| Check | Status | Details |
| :--- | :--- | :--- |
| `.\gradlew.bat testDebugUnitTest --no-daemon` | **PASS** | `BUILD SUCCESSFUL` (54 / 54 unit tests across 16 suites; 0 failures, 0 errors, 0 skipped). |
| `.\gradlew.bat assembleDebug --no-daemon` | **PASS** | `BUILD SUCCESSFUL`. |
| `.\gradlew.bat assembleRelease --no-daemon` | **PASS** | `BUILD SUCCESSFUL` (`2m 37s` total combined Gradle run). |

---

## 4. Physical-Device Installation (`10BE5P093A000F9`) — `NOT TESTED`

- **Status:** **`NOT TESTED`** for `1.0.78` (`79`) because physical device `10BE5P093A000F9` (`vivo V2338`) was disconnected from ADB during this release execution (`adb devices -l` listed only `emulator-5556`).
- **Prior Release-Signed Candidate Verification:** `1.0.77` (`versionCode 78`) with the same permanent signing certificate (`df7dae98...67ca`) was verified in-place on `10BE5P093A000F9` at commit `5786092`.

---

## 5. OTA Publication & Metadata Verification — `PASS`

Published via existing script `Zez-Backend/scripts/publish_release.js`:

- **OTA Release ID:** `99`
- **App ID:** `quacky`
- **Storage Upload:** Backblaze B2 (`/api/storage/file/releases/quacky/quacky-release-1.0.78-1796741803986.apk`)
- **Direct Download Endpoint:** `https://zez-chat-backend0-1.onrender.com/api/app/download/99`
- **Release Notes:** `Quacky v1.0.78 (Build 79): Unified game setup, Triangle Chain audio/token flight/bot pacing, Tic-Tac-Toe AI Bot (Easy/Medium/High) & winning-line animation, and Snakes & Ladders AI Bot mode.`

---

## 6. Downloaded APK & 3-Way Checksum Comparison — `PASS`

Downloaded `https://zez-chat-backend0-1.onrender.com/api/app/download/99` and verified:

| Source | SHA-256 | File Size | Status |
| :--- | :--- | :--- | :--- |
| **Local Release APK** | `061C570CD6B03608C39EAF542B45D138A6E291F05A28427574D306DDB1490F56` | `3,473,639` | Match |
| **Published Metadata (`releaseId=99`)** | `061C570CD6B03608C39EAF542B45D138A6E291F05A28427574D306DDB1490F56` | `3,473,639` | Match |
| **Downloaded APK (`/api/app/download/99`)** | `061C570CD6B03608C39EAF542B45D138A6E291F05A28427574D306DDB1490F56` | `3,473,639` | Match |

- **Downloaded APK Certificate & Package Check:** Verified via `apksigner` (`df7dae98...67ca`) and `aapt2` (`com.zez.app`, `versionCode=79`, `versionName=1.0.78`).

---

## 7. Endpoint & In-App Update Mechanism Results

| Check | Status | Details |
| :--- | :--- | :--- |
| **Render `/api/app/latest?appId=quacky&currentVersionCode=78`** | **PASS** | `200 OK`; `versionCode=79`, `versionName="1.0.78"`, `releaseId=99`, `updateAvailable=true`. |
| **Cloudflare Worker `/api/app/latest?appId=quacky&currentVersionCode=78`** | **PASS** | `200 OK`; `versionCode=79`, `releaseId=99`, `updateAvailable=true`. |
| **Metadata Detection (`AppUpdateHelper` / `currentVersionCode=78`)** | **PASS** | `updateAvailable=true` verified for `versionCode=78` clients. |
| **APK Download & SHA-256 Match** | **PASS** | Verified end-to-end against `/api/app/download/99`. |
| **In-App Prompt & Android In-Place OTA Install on Device** | **NOT TESTED** | Not executed on physical device (`10BE5P093A000F9` disconnected); `AppUpdateHelper` `FileProvider` install path verified by code inspection only. |

---

## 8. GitHub Synchronization & Remaining Limitations

- **GitHub Commit Hash:** Recorded on `origin/main` in the commit pushing this report and `QuackyAndroid/app/build.gradle`.
- **Remaining Limitations:**
  1. Physical device `10BE5P093A000F9` was disconnected, so in-app OTA prompt/install of `1.0.78` (`79`) on-device remains `NOT TESTED` (will trigger automatically on launch of `v1.0.77` / `78`).
  2. Live 2-device Snakes & Ladders join/roll sync remains `NOT TESTED` (per `FINAL_QUACKY_RELEASE_READINESS_REPORT.md`).

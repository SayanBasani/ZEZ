# PHASE 30 — PHYSICAL DEVICE MIGRATION, OTA INSTALLATION & PRODUCTION VERIFICATION REPORT

**Date:** 2026-12-07  
**Workspace:** `D:\Call Log Mannager` (`QuackyAndroid`, `Zez`, `Zez-Backend`)  
**Expected Permanent Certificate SHA-256:** `DF:7D:AE:98:8D:EE:45:63:DC:45:74:20:5D:96:3C:BB:DA:E6:FC:E0:A0:6D:B6:2F:B9:2D:3D:EB:68:87:67:CA`

---

## 1. Executive Summary

- **Published Release State & Render Consistency:** **`PASS`** — All three Render hosts (`zez-chat-backend0-1.onrender.com`, `zez-chat-backend.onrender.com`, `zez-chat-backend-87vv.onrender.com`) return identical active metadata for `quacky` (`1.0.75` / `76`) and `zez` (`1.0.15` / `16`), and both downloaded APKs match the published SHA-256 checksums and permanent signing certificate (`DF:7D:AE:98:...`).
- **Automated Regression Tests:** **`PASS`** — `phase21_ota_compatibility.test.js` (`1/1`), `QuackyAndroid` `testDebugUnitTest`, and `Zez` `testDebugUnitTest` all passed.
- **Physical Devices & In-App OTA Install:** **`NOT TESTED`** — Zero physical Android phones are connected via ADB (only `emulator-5556` is attached). `emulator-5556` runs `com.zez.app` `1.0.74`/`75` signed with `Android Debug` (`94cdb423...`) and holds local user data (`zez_chat_local.db`, `shared_prefs/*.xml`), so it was preserved untouched pending explicit migration approval.
- **WebSocket Primary Host & GitHub Actions CI Signing:** **`BLOCKED`** — Single always-on Render WebSocket host remains unconfirmed; GitHub Actions secrets cannot be queried (`gh` CLI not installed) and no signed CI workflow run has completed yet.

---

## 2. Device Inventory (ADB)

| ADB Serial | Type | Model | Android / API | `com.zez.app` (Quacky) | `com.zez.manager` (Zez) |
|---|---|---|---|---|---|
| `emulator-5556` | Emulator | `sdk_gphone64_x86_64` | Android `17` (API `37`) | Installed (`1.0.74` / `versionCode 75`) | Not installed |
| Physical Phone #1 | Physical | — | — | **`NOT TESTED`** (not connected) | **`NOT TESTED`** (not connected) |
| Physical Phone #2 | Physical | — | — | **`NOT TESTED`** (not connected) | **`NOT TESTED`** (not connected) |

---

## 3. App Versions & Signing Certificate Results

| Target | Version / Code | Signer DN | Certificate SHA-256 | Classification | Status |
|---|---|---|---|---|---|
| Published `quacky` APK (Render/B2) | `1.0.75` / `76` | `CN=Sayan Basani, OU=Zez, O=Zez, L=Bankura, ST=West Bengal, C=91` | `DF:7D:AE:98:8D:EE:45:63:DC:45:74:20:5D:96:3C:BB:DA:E6:FC:E0:A0:6D:B6:2F:B9:2D:3D:EB:68:87:67:CA` | Permanent production cert | **`PASS`** |
| Published `zez` APK (Render/B2) | `1.0.15` / `16` | `CN=Sayan Basani, OU=Zez, O=Zez, L=Bankura, ST=West Bengal, C=91` | `DF:7D:AE:98:8D:EE:45:63:DC:45:74:20:5D:96:3C:BB:DA:E6:FC:E0:A0:6D:B6:2F:B9:2D:3D:EB:68:87:67:CA` | Permanent production cert | **`PASS`** |
| `emulator-5556` `com.zez.app` | `1.0.74` / `75` | `CN=Android Debug, O=Android, C=US` | `94:CD:B4:23:38:BA:13:F0:79:B9:4A:B8:7D:8A:8F:19:59:AF:45:1C:D5:10:82:9A:51:45:2D:CA:87:30:91:8D` | Previous debug cert | **`PASS`** (inspected; migration needed) |

---

## 4. Migration Status for Each App / Device

- **`emulator-5556` — `QuackyAndroid` (`com.zez.app`):** **`BLOCKED`** (awaiting explicit user approval).
  - **Signature Mismatch:** Installed build uses `CN=Android Debug` (`94cdb423...`); published `1.0.75`/`76` uses `zez-production.p12` (`DF:7D:AE:98:...`). Android forbids in-place upgrade across different certificates (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`).
  - **Existing Local Data Detected (`run-as com.zez.app`):** `databases/zez_chat_local.db` (`40,960` bytes) and `shared_prefs/` (`backend_failover_prefs.xml`, `zez_alarms_pref.xml`, `zez_chat_notif_dedup.xml`, `zez_chat_prefs.xml`, `zez_prefs.xml`, `zez_wallpaper_prefs.xml`). Uninstalling will delete this local state; back up/sync before migrating.
- **`emulator-5556` — `Zez` (`com.zez.manager`):** Not installed (no migration required on `emulator-5556`; clean install can proceed directly when desired).
- **Physical Devices (`com.zez.app`, `com.zez.manager`):** **`NOT TESTED`** (not connected).

---

## 5. OTA Verification Results (A–G)

*(Automated backend/code verification vs. physical-device verification kept strictly separate.)*

| Step | Verification Scope | Method | Status | Notes |
|---|---|---|---|---|
| **A. Release metadata retrieval** | Backend HTTP | Live Render `GET /api/app/latest?appId=quacky\|zez&versionCode=1` on all 3 Render hosts | **`PASS`** | All 3 Render hosts match (`quacky` `1.0.75`/`76`, `zez` `1.0.15`/`16`). *(Cloudflare Worker `zez-backend.sayanbasani1.workers.dev` previously returned `500 Backend initialization failed.`, handled by client failover.)* |
| **B. APK download** | Backend / B2 | Live Render -> Backblaze B2 download of both APKs | **`PASS`** | `quacky`: `2,958,362` bytes; `zez`: `2,592,681` bytes. |
| **C. Checksum verification** | Automated | `Get-FileHash -Algorithm SHA256` vs. `sha256Checksum` | **`PASS`** | `quacky` (`60609159...`) & `zez` (`80464649...`) `shaMatch=True`. |
| **D. Certificate/signature verification** | Automated + Code Review | `keytool -printcert -jarfile` + `AppUpdateHelper.java` | **`PASS`** | Both APKs carry `DF:7D:AE:98:...`; both `AppUpdateHelper.java` implementations compare `getApkContentsSigners()[0]`. |
| **E. Installer handoff** | Device UI | In-app `AppUpdateHelper` installer intent | **`NOT TESTED`** | Current published builds (`76`, `16`) are already the latest; no fake version was created. |
| **F. Actual Android installation** | Device OS | In-place OTA upgrade of an older permanent-signed install | **`NOT TESTED`** | No older permanent-signed installation exists yet; `emulator-5556` is debug-signed and untouched. |
| **G. App startup after installation** | Device OS | Post-OTA launch & session check | **`NOT TESTED`** | Depends on Step F. |

---

## 6. Real-Time Calling Test Results (Physical Devices)

- **Status:** **`NOT TESTED`** — Zero physical Android phones were connected during Phase 30.
- Untested items: startup/registration/discovery on two physical phones, call initiation, incoming call UI/notification, accept/reject, two-way audio, call termination, and mid-call network reconnection.

---

## 7. Actual WebSocket Host Findings

- **Status:** **`BLOCKED`**
- **Evidence:** All three Render candidates in `BackendFailoverManager.java` (`zez-chat-backend0-1.onrender.com`, `zez-chat-backend.onrender.com`, `zez-chat-backend-87vv.onrender.com`) respond to HTTP `/api/app/latest`. However, `callRelayWs.js` keeps `callRooms` and `notifySubscribers` in **process memory**, and repository configuration (`render.yaml` defines one `zez-backend` service) does not establish which single Render host serves shared production `/ws/call` and `/ws/notify` connections.

---

## 8. GitHub Actions Signing Configuration Status

- **Status:** **`BLOCKED`**
- **Workflow Inspected:** [.github/workflows/android-release.yml](.github/workflows/android-release.yml) requires four secrets in **GitHub Repository -> Settings -> Secrets and variables -> Actions**:
  - `ZEZ_KEYSTORE_BASE64`
  - `ZEZ_KEYSTORE_PASSWORD`
  - `ZEZ_KEY_ALIAS` (expected value: `zez-release`)
  - `ZEZ_KEY_PASSWORD`
- **Verification Gap:** `gh` CLI is not installed locally (`GH_CLI_NOT_INSTALLED`), and no `workflow_dispatch` (`build_release: true`) signed build has completed yet.

---

## 9. Tests Executed & Results (Phase 30)

| Check / Suite | Scope | Status | Details |
|---|---|---|---|
| `Zez-Backend/tests/phase21_ota_compatibility.test.js` | Automated (Neon DB) | **`PASS`** | `1/1` passed (`appId` isolation, `packageName`, `/rollback`) |
| `QuackyAndroid` `.\gradlew.bat testDebugUnitTest --no-daemon` | Automated (Android) | **`PASS`** | `Q_UNIT=0` |
| `Zez` `.\gradlew.bat testDebugUnitTest --no-daemon` | Automated (Android) | **`PASS`** | `Z_UNIT=0` |
| Render 3-host `/api/app/latest` + B2 APK download + `keytool -printcert` | Automated (Live HTTP/B2) | **`PASS`** | Both apps consistent across all 3 Render hosts; `shaMatch=True`; cert `DF:7D:AE:98:...` |
| `emulator-5556` `apksigner verify --print-certs` + `run-as` data check | Device Inspection (ADB) | **`PASS`** | Confirmed `Android Debug` (`94cdb423...`) + active local DB/prefs |

---

## 10. Remaining Blockers & Exact User Actions Required

1. **Connect Physical Android Phones & Approve One-Time Migration:**
   - Back up/sync local data on any debug-signed device (including `emulator-5556` if you want to keep its test DB), explicitly approve uninstalling the old debug build, clean-install `quacky-release-1.0.75.apk` / `zez-release-1.0.15.apk`, and verify startup + login.
2. **Run Two-Phone Physical Calling Verification:** Execute the real-time voice/video call checklist on two physical Android devices.
3. **Confirm Primary Render WebSocket Host:** Identify which single URL (`zez-chat-backend0-1.onrender.com`, `zez-chat-backend.onrender.com`, or `zez-chat-backend-87vv.onrender.com`) is your active always-on WebSocket host.
4. **Configure & Verify GitHub Actions Secrets:** Add `ZEZ_KEYSTORE_BASE64`, `ZEZ_KEYSTORE_PASSWORD`, `ZEZ_KEY_ALIAS` (`zez-release`), and `ZEZ_KEY_PASSWORD` in GitHub **Settings -> Secrets and variables -> Actions**, then run a manual `workflow_dispatch` (`build_release: true`) test when ready.
5. **True In-Place OTA Upgrade Test:** Will become testable on the next version bump (`Quacky > 76`, `Zez > 16`) once devices are running the `zez-production.p12`-signed `1.0.75` / `1.0.15` builds.

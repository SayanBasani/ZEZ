# PHASE 28 — FINAL RELEASE AUTHORIZATION REPORT

**Date:** 2026-12-06  
**Workspace:** `D:\Call Log Mannager` (`QuackyAndroid`, `Zez`, `Zez-Backend`)  
**Baseline:** Phases 25, 26, and 27 (no code changes since commit `6ed23cc`)  
**Overall Release Authorization Status:** **`BLOCKED — USER ACTION REQUIRED`**

---

## 1. Signing Identity Verification

- **Keystore File:** `D:\Call Log Mannager\signing.keystore` exists (`2,666` bytes, valid PKCS12 format), unmodified.
- **Credential Status:** `ZEZ_KEYSTORE_FILE`, `ZEZ_KEYSTORE_PASSWORD`, `ZEZ_KEYSTORE_ALIAS`, `ZEZ_KEY_ALIAS`, and `ZEZ_KEY_PASSWORD` are all unset (`False`). No `keystore.properties` exists.
- **Signing Status:** **`BLOCKED`** (`KEYSTORE PASSWORD REQUIRED` — public certificate SHA-256 fingerprint of `signing.keystore` has not been authenticated or compared against historical debug APKs: Group A `A6:91:1F:41:CC:BB:8E:7F:36:0F:18:14:F7:D9:9F:85:5B:C1:A3:C1:A5:81:B9:9E:D6:15:A1:C2:D1:D9:68:30`, Group B `94:CD:B4:23:38:BA:13:F0:79:B9:4A:B8:7D:8A:8F:19:59:AF:45:1C:D5:10:82:9A:51:45:2D:CA:87:30:91:8D`).
- **Exact Local Masked Verification Command (Run Locally in PowerShell):**
  ```powershell
  keytool -list -v -keystore "D:\Call Log Mannager\signing.keystore" | Select-String -Pattern "Alias name:|Owner:|Issuer:|Valid from:|SHA256:|Signature algorithm name:"
  ```
- **Gradle & GitHub Actions Configuration:**
  - [QuackyAndroid/app/build.gradle](file:///d:/Call%20Log%20Mannager/QuackyAndroid/app/build.gradle) and [Zez/app/build.gradle](file:///d:/Call%20Log%20Mannager/Zez/app/build.gradle) enforce the `gradle.taskGraph.whenReady` signing guard and read `ZEZ_KEYSTORE_FILE`, `ZEZ_KEYSTORE_PASSWORD`, `ZEZ_KEYSTORE_ALIAS` / `ZEZ_KEY_ALIAS`, `ZEZ_KEY_PASSWORD` (or gitignored `keystore.properties`).
  - [android-release.yml](file:///d:/Call%20Log%20Mannager/.github/workflows/android-release.yml) expects GitHub Secrets: `ZEZ_KEYSTORE_BASE64`, `ZEZ_KEYSTORE_PASSWORD`, `ZEZ_KEY_ALIAS`, `ZEZ_KEY_PASSWORD`.

---

## 2. WebSocket Primary Service

- **Repository Evidence:**
  - [render.yaml](file:///d:/Call%20Log%20Mannager/Zez-Backend/render.yaml) defines one Render web service (`name: zez-backend`, `plan: starter`, `region: singapore`, `healthCheckPath: /ready`).
  - [BackendFailoverManager.java](file:///d:/Call%20Log%20Mannager/QuackyAndroid/app/src/main/java/com/zez/app/util/BackendFailoverManager.java#L44-L49) lists `https://zez-backend.sayanbasani1.workers.dev` followed by three Render candidate URLs:
    - `https://zez-chat-backend0-1.onrender.com`
    - `https://zez-chat-backend.onrender.com`
    - `https://zez-chat-backend-87vv.onrender.com`
- **Status:** **`USER CONFIRMATION REQUIRED`** — Repository files do not establish whether these three Render URLs share a single process or which one is your active always-on primary WebSocket host for `/ws/call` and `/ws/notify`. All URLs and hosting configurations remain unchanged.
- **Question for User:** *Which one of `zez-chat-backend0-1.onrender.com`, `zez-chat-backend.onrender.com`, or `zez-chat-backend-87vv.onrender.com` is your intended primary always-on WebSocket host?*

---

## 3. Physical-Device Testing (`NOT TESTED`)

All 8 checks in [RELEASE_EXECUTION_CHECKLIST.md](file:///d:/Call%20Log%20Mannager/RELEASE_EXECUTION_CHECKLIST.md) Section 5 require **two physical Android phones** and remain **`NOT TESTED`**:

| # | Test Case (Two Physical Phones Required) | Result (`PASS`/`FAIL`) | Device Pair / OS | Notes |
|---|---|---|---|---|
| 1 | Incoming call while receiving phone is locked | | | |
| 2 | Microphone and camera permissions | | | |
| 3 | Bidirectional voice call | | | |
| 4 | Bidirectional video call | | | |
| 5 | Speaker and earpiece switching | | | |
| 6 | Wi-Fi / mobile-data switching mid-call | | | |
| 7 | Background / foreground behavior | | | |
| 8 | Call termination and resource cleanup | | | |

---

## 4. Release Preparation & GitHub Status

- **Release Workflow Verified:**
  - `QuackyAndroid`: `com.zez.app`, currently `1.0.74` / `versionCode 75` (must bump `> 75` before release).
  - `Zez`: `com.zez.manager`, currently `1.0.14` / `versionCode 15` (must bump `> 15` before release).
  - SHA-256 verification, package and certificate verification (`AppUpdateHelper.java`), OTA `appId` isolation (`appRelease.js` / `publish_release.js`), and existing in-app update flow remain enabled and unchanged.
- **Git / GitHub Status:** Branch `main` matches `origin/main` at `6ed23cc` (`6ed23cc6a1e2d853187bb8e9bf2e8ef3ce94ba0e`). Working tree has no modified tracked code files (only untracked `PHASE*.md` and `RELEASE_EXECUTION_CHECKLIST.md`).

---

## 5. Per-Application Readiness Assessment

### A. `QuackyAndroid` (`com.zez.app`, `1.0.74` / Build `75`)
- **Code readiness:** Ready (no code changes since Phase 27; `versionCode` must be bumped `> 75` upon release authorization).
- **Automated test status:** Phase 27 baseline valid — Backend `42/42` PASS (`25/25` non-DB + `17/17` sequential live Neon DB); `QuackyAndroid` `assembleDebug testDebugUnitTest --no-daemon` PASS; `assembleRelease` signing guard `RELEASE_GUARD_EXIT=1` PASS.
- **Signing identity status:** **`BLOCKED`** — `D:\Call Log Mannager\signing.keystore` exists, but password/alias verification (`KEYSTORE PASSWORD REQUIRED`) and signing credentials (`ZEZ_KEYSTORE_*` / `keystore.properties` or GitHub Secrets) are not provisioned.
- **OTA readiness:** Code-verified (`com.zez.app` / `quacky` isolation, SHA-256, package & signing-cert verification intact); live production-signed OTA install blocked on signing credentials.
- **WebSocket dependency status:** **`USER CONFIRMATION REQUIRED`** — Confirm the single primary always-on Render WebSocket host among the 3 URLs in `BackendFailoverManager.java`.
- **Physical-device verification status:** **`NOT TESTED`** — Requires 8-point two-phone physical test execution.
- **Exact remaining blockers:**
  1. Authenticate `D:\Call Log Mannager\signing.keystore` locally via `keytool` and provision signing credentials.
  2. Confirm the single primary always-on Render WebSocket host.
  3. Complete the 8-point two-phone physical-device test sheet.
- **Decision:** **`BLOCKED — USER ACTION REQUIRED`**

### B. `Zez` (`com.zez.manager`, `1.0.14` / Build `15`)
- **Code readiness:** Ready (no code changes since Phase 27; `versionCode` must be bumped `> 15` upon release authorization).
- **Automated test status:** Phase 27 baseline valid — Backend `42/42` PASS (`25/25` non-DB + `17/17` sequential live Neon DB); `Zez` `assembleDebug testDebugUnitTest --no-daemon` PASS; `assembleRelease` signing guard `RELEASE_GUARD_EXIT=1` PASS.
- **Signing identity status:** **`BLOCKED`** — `D:\Call Log Mannager\signing.keystore` exists, but password/alias verification (`KEYSTORE PASSWORD REQUIRED`) and signing credentials (`ZEZ_KEYSTORE_*` / `keystore.properties` or GitHub Secrets) are not provisioned.
- **OTA readiness:** Code-verified (`com.zez.manager` / `zez` isolation, SHA-256, package & signing-cert verification intact); live production-signed OTA install blocked on signing credentials.
- **WebSocket dependency status:** **`USER CONFIRMATION REQUIRED`** (shared `BackendFailoverManager.java` Render URL list if/when companion WebSocket features are used).
- **Physical-device verification status:** **`NOT TESTED`** (two-phone call/media suite primarily exercises `QuackyAndroid`; `Zez` companion pairing/notification flows should also be smoke-checked on physical devices alongside production-signed OTA).
- **Exact remaining blockers:**
  1. Authenticate `D:\Call Log Mannager\signing.keystore` locally via `keytool` and provision signing credentials.
  2. Confirm the single primary always-on Render WebSocket host.
- **Decision:** **`BLOCKED — USER ACTION REQUIRED`**

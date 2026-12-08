# Phase UI-2I — Quacky & Zez Release-Candidate Verification Report

**Workspace:** `D:\Call Log Mannager`  
**Repository:** `https://github.com/SayanBasani/ZEZ.git`  
**Branch:** `main`  
**Verified Baseline Commit:** `062fa0a` (`Phase UI-2H: Triangle Chain verification, 37-peg fix & report`)  
**Expected Production Certificate SHA-256:** `DF:7D:AE:98:8D:EE:45:63:DC:45:74:20:5D:96:3C:BB:DA:E6:FC:E0:A0:6D:B6:2F:B9:2D:3D:EB:68:87:67:CA`

---

## 1. Repository & Working-Tree State

- **Branch & Remote Sync:** `main` matches `origin/main` at `062fa0a` (`062fa0ae590922a231ab3c89d958229fb53bb2b8`) — **PASS**.
- **Working Tree:** Clean prior to creating this report — **PASS**.
- **Version & Signing Guardrails:** Neither app's `versionName`, `versionCode`, signing config, backend schema, nor OTA release state was altered — **PASS**.

---

## 2. Android Unit Tests, Release Builds & Signature Verification

### A. Quacky (`QuackyAndroid` — `com.zez.app`)
- **Unit Tests (`.\gradlew.bat testDebugUnitTest --no-daemon`):** **PASS** — **23/23 tests passed, 0 skipped, 0 failed, 0 errors** (`SnakesLaddersAnimationTest`: 5/5, `TriangleChainBoardConfigTest`: 2/2, `TriangleChainFeedbackEngineTest`: 4/4, `MusicRecommendationEngineTest`: 1/1, `ColorStudioTest`: 2/2, `SecureTokenStoreTest`: 1/1, `TypographyPreferencesTest`: 3/3, `ChatWallpaperThemeTest`: 5/5).
- **Release Build (`.\gradlew.bat assembleRelease --no-daemon`):** **PASS** (`BUILD SUCCESSFUL in 2m 20s`).
- **APK Metadata (`QuackyAndroid/app/build/outputs/apk/release/output-metadata.json`):**
  - `applicationId`: `com.zez.app`
  - `versionName`: `1.0.76`
  - `versionCode`: `77`
- **Signature Verification (`apksigner verify --verbose` + `keytool -printcert`):** **PASS**
  - `Verifies` (`APK Signature Scheme v2: true`)
  - Owner/Issuer: `CN=Sayan Basani, OU=Zez, O=Zez, L=Bankura, ST=West Bengal, C=91` (`SHA384withRSA`)
  - SHA-256 Fingerprint: `DF:7D:AE:98:8D:EE:45:63:DC:45:74:20:5D:96:3C:BB:DA:E6:FC:E0:A0:6D:B6:2F:B9:2D:3D:EB:68:87:67:CA` (exact match; no debug key used).

### B. Zez (`Zez` — `com.zez.manager`)
- **Unit Tests (`.\gradlew.bat testDebugUnitTest --no-daemon`):** **PASS** — **5/5 tests passed, 0 skipped, 0 failed, 0 errors** (`AppCallDetectorTest`: 3/3, `CallLogModelTest`: 1/1, `SecureTokenStoreTest`: 1/1).
- **Release Build (`.\gradlew.bat assembleRelease --no-daemon`):** **PASS** (`BUILD SUCCESSFUL in 20s`).
- **APK Metadata (`Zez/app/build/outputs/apk/release/output-metadata.json`):**
  - `applicationId`: `com.zez.manager`
  - `versionName`: `1.0.15`
  - `versionCode`: `16`
- **Signature Verification (`apksigner verify --verbose` + `keytool -printcert`):** **PASS**
  - `Verifies` (`APK Signature Scheme v2: true`)
  - Owner/Issuer: `CN=Sayan Basani, OU=Zez, O=Zez, L=Bankura, ST=West Bengal, C=91` (`SHA384withRSA`)
  - SHA-256 Fingerprint: `DF:7D:AE:98:8D:EE:45:63:DC:45:74:20:5D:96:3C:BB:DA:E6:FC:E0:A0:6D:B6:2F:B9:2D:3D:EB:68:87:67:CA` (exact match; no debug key used).

---

## 3. Phase UI-2H Fix & Backend / OTA Compatibility

- **Phase UI-2H Fix (`TriangleChainBoardView.setBoardSize` + `TriangleChainActivity.bindViews`):** **PASS** — `37 PEGS` (`COMPACT_37`) and `61 PEGS` (`STANDARD_61`) configurations both verified; `TriangleChainBoardConfigTest` (`2/2`) and `TriangleChainFeedbackEngineTest` (`4/4`) passed.
- **Triangle Chain Backend Tests (`node --test games/triangle-chain/tests/*.test.js`):** **PASS** — **7/7 passed, 0 failed, 0 skipped**.
- **OTA Compatibility Test (`node tests/phase21_ota_compatibility.test.js`):** **PASS** — **1/1 passed** (`GET /api/app/latest` and `/rollback` enforce `appId` isolation and return valid metadata for `quacky` and `zez`). No new OTA release was published.

---

## 4. Emulator Installation & Launch Checks

- **Zez (`com.zez.manager`) Release APK on `emulator-5556`:** **PASS**
  - Installed `Zez/app/build/outputs/apk/release/app-release.apk` (`Performing Streamed Install -> Success`, `versionCode=16`, `versionName=1.0.15`, `pkgFlags=[ HAS_CODE ALLOW_CLEAR_USER_DATA ]`).
  - Launched `com.zez.manager/.MainActivity` cleanly (`pid=31363`, runtime permission prompt shown, zero startup crash).
- **Quacky (`com.zez.app`) Release APK on `emulator-5556` & `emulator-5554`:** **BLOCKED (Signing Conflict)**
  - Both emulators currently have a **debug-signed** `com.zez.app` (`versionCode=77`, `pkgFlags=[ DEBUGGABLE ... ]`, `signatures:[8616a4af]`) installed.
  - Installing the production-signed release APK over a debug-signed package would fail with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`; per Phase UI-2I rules, existing apps were NOT uninstalled and user data was NOT erased.

---

## 5. Summary Matrix (PASS / FAIL / NOT TESTED / BLOCKED)

| Item | Status | Notes |
|---|---|---|
| `QuackyAndroid` unit tests (`23/23`) & `assembleRelease` | **PASS** | `com.zez.app`, `1.0.76` (`77`), production cert SHA-256 verified via `apksigner` & `keytool`. |
| `Zez` unit tests (`5/5`) & `assembleRelease` | **PASS** | `com.zez.manager`, `1.0.15` (`16`), production cert SHA-256 verified via `apksigner` & `keytool`. |
| Backend Triangle Chain (`7/7`) & OTA compatibility (`1/1`) | **PASS** | No schema, rule, or OTA publication changes made. |
| `Zez` release APK install & launch on `emulator-5556` | **PASS** | Clean install and launch (`pid=31363`), no startup crash. |
| `Quacky` release APK install on `emulator-5556` / `emulator-5554` | **BLOCKED** | Signing conflict with existing debug-signed `com.zez.app` (`DEBUGGABLE`); not uninstalled per policy. |
| Live two-device Triangle Chain multiplayer (UI-2G-R / UI-2H build) | **NOT TESTED** | Recorded as blocked in `PHASE_UI_2H_LIVE_GAMEPLAY_VERIFICATION_REPORT.md` (no second non-cloned device attached). |
| Physical-device OTA in-place upgrade test | **NOT TESTED** | No new OTA release published and no physical device attached. |

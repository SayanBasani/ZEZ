# PHASE 24 — PRODUCTION SIGNING, OTA PIPELINE & WEBSOCKET READINESS REPORT

**Date:** 2026-12-06  
**Workspace:** `D:\Call Log Mannager` (`QuackyAndroid`, `Zez`, `Zez-Backend`)  
**Final Release Readiness Verdict:** **BLOCKED** *(Code & CI/CD pipeline ready; production signing credentials and physical-device media verification remain)*

---

## 1. Signing Credential Availability

| Credential / File | `QuackyAndroid` (`com.zez.app`) | `Zez` (`com.zez.manager`) |
|---|---|---|
| `keystore.properties` (local untracked file) | **MISSING** | **MISSING** |
| `ZEZ_KEYSTORE_FILE` (env var) | **MISSING** | **MISSING** |
| `ZEZ_KEYSTORE_PASSWORD` (env var) | **MISSING** | **MISSING** |
| `ZEZ_KEYSTORE_ALIAS` / `ZEZ_KEY_ALIAS` (env var) | **MISSING** | **MISSING** |
| `ZEZ_KEY_PASSWORD` (env var) | **MISSING** | **MISSING** |
| GitHub Actions Secrets (`ZEZ_KEYSTORE_BASE64`, `ZEZ_KEYSTORE_PASSWORD`, `ZEZ_KEY_ALIAS`, `ZEZ_KEY_PASSWORD`) | **UNVERIFIED** (referenced in workflow; remote repo secret values cannot be read locally) | **UNVERIFIED** |

### Secure Setup Guide (Without Exposing Secrets)
1. **Local Signed Builds:** Create an untracked `keystore.properties` in `QuackyAndroid/` and `Zez/` (already gitignored) **or** export `ZEZ_KEYSTORE_FILE`, `ZEZ_KEYSTORE_PASSWORD`, `ZEZ_KEYSTORE_ALIAS` (or `ZEZ_KEY_ALIAS`), and `ZEZ_KEY_PASSWORD` in your local shell session before running `.\gradlew.bat assembleRelease --no-daemon`.
2. **GitHub Actions Signed Builds:** Add `ZEZ_KEYSTORE_BASE64`, `ZEZ_KEYSTORE_PASSWORD`, `ZEZ_KEY_ALIAS`, and `ZEZ_KEY_PASSWORD` in **GitHub Repository -> Settings -> Secrets and variables -> Actions**, then trigger **Android Build & Controlled Release** (`workflow_dispatch`, `build_release: true`).

---

## 2. Existing Signing Identity Verification

- Inspected public certificates of previously staged APKs in `Zez-Backend/src/public/downloads/` (`quacky-release-1.0.71.apk` and `zez-release-1.0.11.apk`) via `keytool -printcert -jarfile`:
  - **Both apps share the same certificate:** `Owner: CN=Android Debug, O=Android, C=US` (`SHA256: 94:CD:B4:23:38:BA:13:F0:79:B9:4A:B8:7D:8A:8F:19:59:AF:45:1C:D5:10:82:9A:51:45:2D:CA:87:30:91:8D`).
- **Status:** **PASS (Identity Identified)** — One keystore can sign both `QuackyAndroid` and `Zez`.
- **Upgrade Compatibility Warning:** Because prior staged APKs were signed with `CN=Android Debug`, transitioning users to a *new* dedicated production release keystore will cause Android's package installer to reject in-place OTA upgrades (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`) on devices currently running debug-signed builds; those devices will require a one-time clean reinstall to adopt the production signing key.

---

## 3. GitHub Actions Release Workflow Audit

Audited [android-release.yml](file:///d:/Call%20Log%20Mannager/.github/workflows/android-release.yml):
- **Independent Builds & Guard Enforcement:** **PASS** — `QuackyAndroid` and `Zez` are built in separate steps; `android-debug-and-tests` fails if `assembleRelease` succeeds without credentials.
- **Defect Discovered & Fixed (`FIXED AND VERIFIED`):**
  1. `android-release.yml` previously passed `ZEZ_KEY_ALIAS` while both `app/build.gradle` files read `ZEZ_KEYSTORE_ALIAS`. Updated `android-release.yml` to pass both `ZEZ_KEYSTORE_ALIAS` and `ZEZ_KEY_ALIAS`, and updated [QuackyAndroid/app/build.gradle](file:///d:/Call%20Log%20Mannager/QuackyAndroid/app/build.gradle) and [Zez/app/build.gradle](file:///d:/Call%20Log%20Mannager/Zez/app/build.gradle) to accept `ZEZ_KEYSTORE_ALIAS ?: ZEZ_KEY_ALIAS`.
  2. Both projects output `app/build/outputs/apk/release/app-release.apk`. Updated `android-release.yml` to stage distinct `quacky-release.apk` and `zez-release.apk` files and generate `SHA256SUMS.txt` (`sha256sum`) before `upload-artifact`.
- **No Auto-Publish:** Workflow only uploads build artifacts; OTA publication remains an explicit controlled step via `publish_release.js` / Admin Panel.

---

## 4. OTA Pipeline Verification Matrix

| Pipeline Step | `QuackyAndroid` (`quacky` / `com.zez.app`) | `Zez` (`zez` / `com.zez.manager`) |
|---|---|---|
| `appId` & `packageName` isolation (`appRelease.js`) | **PASS** (`phase21_ota_compatibility.test.js`) | **PASS** (`phase21_ota_compatibility.test.js`) |
| Version-code comparison (`75` / `15`) | **PASS** | **PASS** |
| `/api/app/latest` & `/api/app/rollback` | **PASS** | **PASS** |
| Download URL & B2 storage headers (`storage.js`, `appRelease.js`) | **PASS** | **PASS** |
| SHA-256 & package/cert validation (`AppUpdateHelper.java`) | **PASS (Code Audited)** | **PASS (Code Audited)** |
| `FileProvider` authority (`${applicationId}.provider`) | **PASS** | **PASS** |
| End-to-end production-signed APK install & upgrade | **BLOCKED** (missing production signing credentials) | **BLOCKED** (missing production signing credentials) |

---

## 5. WebSocket Hosting & Routing Findings

- **HTTP API Routing (`BackendFailoverManager.java`):** `BACKEND_URLS` lists `https://zez-backend.sayanbasani1.workers.dev` first, followed by 3 Render URLs (`zez-chat-backend0-1.onrender.com`, `zez-chat-backend.onrender.com`, `zez-chat-backend-87vv.onrender.com`).
- **WebSocket Routing (`CallMediaEngine.java:245`, `ChatNotificationManager.java:116`):** Both call `BackendFailoverManager.getWebSocketCandidateUrls(appContext)`, which explicitly **skips `.workers.dev`** and routes `/ws/call` and `/ws/notify` to the Render Node.js URLs (`wss://...`).
- **Live Production Connectivity:** **UNVERIFIED** (per Phase 24 rules, no live production probes/deployments were executed).
- **Critical Multi-Instance Architecture Note:** `callRelayWs.js` stores `callRooms` and `notifySubscribers` **in memory**. Because `getWebSocketCandidateUrls` can fail over/rotate across **3 distinct Render URLs**, both callers must connect to the **same** active Render instance for `/ws/call` media relay to pair them in `callRooms` (unless sticky/single primary WS host or shared Redis/DO state is used).

---

## 6. Physical-Device Testing Checklist (Required Before Public Launch)

- [ ] **Microphone Permission:** Grant `RECORD_AUDIO` on both physical devices; verify no crash when denied/re-prompted.
- [ ] **Camera Permission:** Grant `CAMERA` on both physical devices; verify local preview & toggle mute/camera.
- [ ] **Two-Way Voice Call Audio:** Initiate audio call `Quacky A -> Quacky B`; verify clear bidirectional audio with speakerphone/earpiece toggle.
- [ ] **Two-Way Video Call Media:** Initiate video call; verify bidirectional video frames + audio sync.
- [ ] **Call Reconnection:** Toggle Wi-Fi/cellular mid-call; verify `/ws/call` reconnects and media resumes.
- [ ] **Background/Foreground Transitions:** Press Home during active call & chat; verify foreground service/notification keeps call alive and returns cleanly.
- [ ] **Incoming Call Notification:** Screen locked / app killed -> verify `/ws/notify` / poller surfaces `IncomingCallActivity` with Accept/Reject actions.
- [ ] **Call Termination & Cleanup:** End/reject from either side -> verify both devices exit `CallActivity` and release mic/camera.

---

## 7. Changes Made & Regression Results

- **Changes Made:**
  - [android-release.yml](file:///d:/Call%20Log%20Mannager/.github/workflows/android-release.yml): Fixed `ZEZ_KEYSTORE_ALIAS` env var, staged distinct `quacky-release.apk` / `zez-release.apk`, and added `SHA256SUMS.txt`.
  - [QuackyAndroid/app/build.gradle](file:///d:/Call%20Log%20Mannager/QuackyAndroid/app/build.gradle) & [Zez/app/build.gradle](file:///d:/Call%20Log%20Mannager/Zez/app/build.gradle): Accept `ZEZ_KEYSTORE_ALIAS ?: ZEZ_KEY_ALIAS`.
- **Regression Results (After Final Edit):**
  - **Backend:** **`42 / 42` PASS** (`25/25` non-DB unit/game/security/infra tests including `phase20_infrastructure` with mocked DB/WS auth; `17/17` sequential live Neon DB tests `phase13`–`phase22`).
  - **Android:** `QuackyAndroid` & `Zez` `assembleDebug testDebugUnitTest --no-daemon` — **PASS**; `assembleRelease` signing guard blocked unsigned builds (`RELEASE_GUARD_EXIT=1`) — **PASS**.

---

## 8. Remaining Blockers & Exact Steps to Resolve

1. **Production Android Signing Credentials (`BLOCKED`):** Provision a dedicated release keystore and configure `ZEZ_KEYSTORE_*` / `keystore.properties` (or GitHub Secrets) so signed APKs can be built and OTA-tested. *(Note: existing `CN=Android Debug` installs will require a one-time reinstall to transition to a new production key.)*
2. **Physical-Device Audio/Video Verification (`NOT TESTED`):** Execute the Section 6 checklist on two physical Android devices.
3. **Production WebSocket Routing Verification (`UNVERIFIED`):** Confirm a single primary always-on Render (or persistent Node.js) host is active for `/ws/call` and `/ws/notify` so both peers land on the same `callRooms` instance.

# PHASE 25 — SIGNING CONTINUITY, WEBSOCKET ROUTING & RELEASE DECISION

**Date:** 2026-12-06  
**Workspace:** `D:\Call Log Mannager` (`QuackyAndroid`, `Zez`, `Zez-Backend`)  
**Signing Continuity Status:** **`ONLY DEBUG SIGNING IDENTITY FOUND`**

---

## 1. Signing-Key Investigation & Certificate Fingerprints

1. **Workspace Keystore Search:**
   - Found untracked file `D:\Call Log Mannager\signing.keystore` (excluded by `.gitignore` `*.keystore`; its password and private key contents were **not** probed or exposed).
   - No `keystore.properties`, `*.jks`, or signing password files exist in `QuackyAndroid/` or `Zez/`.
   - Local environment variables `ZEZ_KEYSTORE_FILE`, `ZEZ_KEYSTORE_PASSWORD`, `ZEZ_KEYSTORE_ALIAS`, `ZEZ_KEY_ALIAS`, and `ZEZ_KEY_PASSWORD` are unset (`MISSING`).
2. **All Historical APKs in `Zez-Backend/src/public/downloads/` (`keytool -printcert -jarfile`):**
   - **Group A — Older APKs (`app-release-1.0.34`–`1.0.61`, `app-release-latest.apk`, `quacky-release-1.0.62`–`1.0.66`, `zez-release-1.0.0`–`1.0.6`, `zdg-release-1.0.0`–`1.0.1`, `zdg-release-latest.apk`):**
     - `Owner: C=US, O=Android, CN=Android Debug`
     - `SHA256: A6:91:1F:41:CC:BB:8E:7F:36:0F:18:14:F7:D9:9F:85:5B:C1:A3:C1:A5:81:B9:9E:D6:15:A1:C2:D1:D9:68:30`
   - **Group B — Newer APKs (`quacky-release-1.0.67`–`1.0.71`, `zez-release-1.0.7`–`1.0.11`):**
     - `Owner: CN=Android Debug, O=Android, C=US`
     - `SHA256: 94:CD:B4:23:38:BA:13:F0:79:B9:4A:B8:7D:8A:8F:19:59:AF:45:1C:D5:10:82:9A:51:45:2D:CA:87:30:91:8D`

---

## 2. Whether a Recoverable Production Key Exists

- **Status:** **`ONLY DEBUG SIGNING IDENTITY FOUND`**
- **Finding:** Every staged APK in `Zez-Backend/src/public/downloads/` carries an `Android Debug` certificate (`A6:91:1F:41:...` or `94:CD:B4:23:...`). No verified production release certificate exists in any historical APK artifact. Whether `D:\Call Log Mannager\signing.keystore` holds a separate unused key or a debug key is **UNVERIFIED** without your local password.

---

## 3. Existing-Installation Upgrade Compatibility

- **Existing Debug-Signed Installs (`94:CD:B4:23:...`):** Can ONLY update in place if the new APK is signed with that exact same debug keystore (which is **not** acceptable for production release).
- **Transitioning to a Production Keystore:** Android enforces strict signing-key equality on upgrades. Any device with an existing `CN=Android Debug` APK installed **will require a one-time clean uninstall + reinstall** to move onto the production signing identity (`INSTALL_FAILED_UPDATE_INCOMPATIBLE` otherwise).
- **Sharing One Key:** `QuackyAndroid` (`com.zez.app`) and `Zez` (`com.zez.manager`) have different `applicationId`s and **can** safely share one dedicated production keystore (or use two separate keys, as long as each app's key is preserved permanently).

---

## 4. Recommended Signing Migration Strategy

1. **Decision Required:** Confirm whether `D:\Call Log Mannager\signing.keystore` is your intended production keystore (and supply its alias/passwords via environment variables or GitHub Secrets) **or** generate a dedicated production RSA/ECDSA keystore offline outside the repository.
2. **Backup & Preservation:** Store the production keystore and its passwords in at least two offline encrypted backups (password manager + encrypted hardware/cloud vault) and never commit them to Git.
3. **Future Releases:** Always sign `QuackyAndroid` (`versionCode > 75`) and `Zez` (`versionCode > 15`) with that same preserved keystore so all future OTA updates install seamlessly in place.

---

## 5. WebSocket Architecture & Routing Findings

- **Configuration Audited:** `BackendFailoverManager.java` (both apps), `CallMediaEngine.java`, `ChatNotificationManager.java`, `callRelayWs.js`, `render.yaml`.
- **Current Behavior:**
  - `BACKEND_URLS` lists `https://zez-backend.sayanbasani1.workers.dev` first, followed by three Render URLs (`zez-chat-backend0-1.onrender.com`, `zez-chat-backend.onrender.com`, `zez-chat-backend-87vv.onrender.com`).
  - `getWebSocketCandidateUrls` skips `.workers.dev` and iterates across the **3 Render URLs**.
  - `callRelayWs.js` keeps `callRooms` and `notifySubscribers` in **process memory** (no Redis or shared pub/sub).
- **Evidence Gap (`UNVERIFIED`):** Repo files do **not** prove whether those 3 Render subdomains route to a single shared process (they appear to be 3 separate Render services). Per Phase 25 rules, production URLs were **left unchanged**.
- **Required Information from You:** Confirm which **single** always-on Render (or persistent Node.js) URL is your active primary WebSocket relay so both peers always connect to the same `callRooms` process.

---

## 6. OTA Compatibility Matrix

| Installed Build | New Build | `AppUpdateHelper` Package/Cert Check | Android OS Install Result | Action Required |
|---|---|---|---|---|
| `CN=Android Debug` (`94:CD:B4:23:...`) | Production Key (`NEW_PROD_KEY`) | Rejects mismatched cert before install (or OS rejects `INSTALL_FAILED_UPDATE_INCOMPATIBLE`) | **BLOCKED** for in-place OTA | One-time clean uninstall + fresh install of production-signed APK |
| Production Key (`NEW_PROD_KEY`, `v1.0.74`/`75`) | Production Key (`NEW_PROD_KEY`, `v1.0.75`/`76+`) | **PASS** (SHA-256 + package + cert match) | **PASS** (in-place upgrade preserves data) | Standard OTA flow |
| Production Key (`NEW_PROD_KEY`, `v1.0.75`/`76`) | Rollback (`NEW_PROD_KEY`, `v1.0.74`/`75`) | **PASS** | Android forbids downgrade in place; `AppUpdateHelper` guides manual rollback | Expected Android OS behavior |

---

## 7. Physical-Device Verification Status

- **Status:** **`NOT TESTED`** (physical Android devices with live mic/camera/cellular switching are not connected to Antigravity).
- **Execution Checklist for You (Two Physical Devices):**
  1. Grant Microphone (`RECORD_AUDIO`) and Camera (`CAMERA`) permissions on both devices.
  2. Verify incoming call notification & `IncomingCallActivity` when Device B is locked/backgrounded.
  3. Complete a **Voice Call** and verify clear bidirectional audio + speaker/earpiece toggle.
  4. Complete a **Video Call** and verify bidirectional video + audio sync.
  5. Switch Wi-Fi <-> Mobile Data mid-call and verify `/ws/call` reconnection.
  6. Press Home (background -> foreground) during an active call and verify call continuity.
  7. Terminate call from each side and verify mic/camera release & cleanup.

---

## 8. Changes & Regression Results (After Final Edit)

- **Changes Committed (`3` files):** `.github/workflows/android-release.yml`, `QuackyAndroid/app/build.gradle`, `Zez/app/build.gradle` (aligned `ZEZ_KEYSTORE_ALIAS` / `ZEZ_KEY_ALIAS`, distinct artifact staging, `SHA256SUMS.txt`).
- **Backend Regressions:** **`42 / 42` PASS** (`25/25` non-DB unit/game/security/infra tests including `phase20_infrastructure` with mocked DB/WS auth; `17/17` sequential live Neon DB suites `phase13`–`phase22`).
- **Android Builds & Unit Tests:** `QuackyAndroid` & `Zez` `assembleDebug testDebugUnitTest --no-daemon` — **PASS**; `assembleRelease` signing guard blocked unsigned builds (`RELEASE_GUARD_EXIT=1`) — **PASS**.

---

## 9. GitHub Synchronization Status

- **Status:** **PASS** — Pushed to `https://github.com/SayanBasani/ZEZ.git` (`main`).

---

## 10. Remaining User Actions

1. Decide on the production signing keystore (`D:\Call Log Mannager\signing.keystore` or a new offline production keystore) and configure `ZEZ_KEYSTORE_*` / `keystore.properties` or GitHub Secrets.
2. Confirm the single primary always-on Render WebSocket host URL for `/ws/call` and `/ws/notify`.
3. Run the physical-device audio/video checklist (Section 7) on two physical phones.

---

## 11. Final Release Decision (Per Application)

- **`QuackyAndroid` (`com.zez.app`, `1.0.74` / Build `75`):** **`BLOCKED`** — Code, security, DB, and Debug/Unit checks **PASS**; blocked on production signing credentials, physical-device audio/video verification, and primary WebSocket host confirmation.
- **`Zez` (`com.zez.manager`, `1.0.14` / Build `15`):** **`BLOCKED`** — Code, security, DB, and Debug/Unit checks **PASS**; blocked on production signing credentials.
- **`Zez-Backend`:** **`PARTIAL`** — All `42/42` automated backend/DB/security tests **PASS**; live production WebSocket multi-instance routing remains **`UNVERIFIED`**.

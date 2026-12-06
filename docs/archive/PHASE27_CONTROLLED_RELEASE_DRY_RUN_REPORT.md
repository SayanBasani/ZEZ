# PHASE 27 — CONTROLLED RELEASE DRY-RUN REPORT

**Date:** 2026-12-06  
**Workspace:** `D:\Call Log Mannager` (`QuackyAndroid`, `Zez`, `Zez-Backend`)  
**Mode:** **DRY-RUN ONLY** — Zero releases published, zero APKs uploaded, zero OTA metadata modified, zero hosting changes.

---

## 1. Verified Facts

- **Keystore Presence:** `D:\Call Log Mannager\signing.keystore` exists (`2,666` bytes, PKCS12 format `30 82 0A 66`).
- **Signing Guard & CI/CD:** Both [QuackyAndroid/app/build.gradle](file:///d:/Call%20Log%20Mannager/QuackyAndroid/app/build.gradle) and [Zez/app/build.gradle](file:///d:/Call%20Log%20Mannager/Zez/app/build.gradle) enforce the `gradle.taskGraph.whenReady` release signing guard, accept `ZEZ_KEYSTORE_FILE`, `ZEZ_KEYSTORE_PASSWORD`, `ZEZ_KEYSTORE_ALIAS` / `ZEZ_KEY_ALIAS`, `ZEZ_KEY_PASSWORD` (or gitignored `keystore.properties`), and prevent silent debug-signed production releases. [android-release.yml](file:///d:/Call%20Log%20Mannager/.github/workflows/android-release.yml) stages distinct `quacky-release.apk` and `zez-release.apk` artifacts, generates `SHA256SUMS.txt`, and does not print secrets.
- **Current Audited Versions & OTA Script:**
  - `QuackyAndroid` (`com.zez.app`): `versionName "1.0.74"`, `versionCode 75` -> next release must have `versionCode > 75`.
  - `Zez` (`com.zez.manager`): `versionName "1.0.14"`, `versionCode 15` -> next release must have `versionCode > 15`.
  - [publish_release.js](file:///d:/Call%20Log%20Mannager/Zez-Backend/scripts/publish_release.js) has **no `--dry-run` flag** (it writes to Backblaze B2 and `public.app_releases` immediately), so it was **not** invoked.
- **Git Repository:** Branch `main`, remote `origin` (`https://github.com/SayanBasani/ZEZ.git`), latest commit `6ed23cc`, working tree clean of code edits (only untracked `PHASE*.md` and [RELEASE_EXECUTION_CHECKLIST.md](file:///d:/Call%20Log%20Mannager/RELEASE_EXECUTION_CHECKLIST.md)).

---

## 2. Checks Completed (Dry-Run Safe)

- **Backend Non-DB Suites:** **`25 / 25` PASS** (`phase12_security`, `triangle-chain/*`, `snakes-and-ladders/*`, `phase20_infrastructure` using mocked DB & mocked WS auth on `127.0.0.1`).
- **Backend Sequential Live Neon DB Suites (`phase13`–`phase22`):** **`17 / 17` PASS** (including `phase21_ota_compatibility.test.js` verifying `appId` isolation, `packageName`, and `/rollback`, and `phase22_devices_and_e2e.test.js` verifying device isolation).
- **Total Backend:** **`42 / 42` PASS**, `0` failures.
- **Android (`QuackyAndroid` & `Zez`):**
  - `assembleDebug testDebugUnitTest --no-daemon`: **PASS** for both apps.
  - `assembleRelease --no-daemon` (without credentials): **Blocked cleanly by signing guard** (`RELEASE_GUARD_EXIT=1`) for both apps.

---

## 3. Checks Blocked by Missing Credentials

- Interactive authentication & public certificate extraction of `D:\Call Log Mannager\signing.keystore` (`KEYSTORE PASSWORD REQUIRED` — see [RELEASE_EXECUTION_CHECKLIST.md](file:///d:/Call%20Log%20Mannager/RELEASE_EXECUTION_CHECKLIST.md) Section 1 for the masked local `keytool` command).
- Building production-signed `quacky-release.apk` and `zez-release.apk`.
- Verifying production APK certificate fingerprints and SHA-256 checksums on signed release artifacts.
- End-to-end live OTA upgrade installation of a production-signed APK.

---

## 4. Checks Requiring User Confirmation

- **Primary WebSocket Host:** Among the 3 Render URLs in `BackendFailoverManager.java` (`zez-chat-backend0-1.onrender.com`, `zez-chat-backend.onrender.com`, `zez-chat-backend-87vv.onrender.com`), repository evidence does not establish which **single** always-on Render service is your intended primary host for `/ws/call` and `/ws/notify`.
  - **Question for User:** *Which one of `zez-chat-backend0-1.onrender.com`, `zez-chat-backend.onrender.com`, or `zez-chat-backend-87vv.onrender.com` is your intended primary always-on WebSocket host?*

---

## 5. Checks Requiring Physical Devices

- The 8-point two-phone physical test sheet in [RELEASE_EXECUTION_CHECKLIST.md](file:///d:/Call%20Log%20Mannager/RELEASE_EXECUTION_CHECKLIST.md) Section 5 (locked-screen incoming call, mic/camera permissions, bidirectional voice/video, speaker/earpiece switching, Wi-Fi/mobile-data switching, background/foreground, call termination & cleanup) remains **`NOT TESTED`**.

---

## 6. Actions Waiting for Explicit Production Release Authorization

1. Local keystore verification and credential provisioning (`ZEZ_KEYSTORE_*` / `keystore.properties` or GitHub Secrets).
2. Version-code bump (`QuackyAndroid > 75`, `Zez > 15`) and signed APK generation.
3. Publishing via `publish_release.js` / Admin Panel or activating OTA release records.

---

## 7. Separate Readiness Decisions

- **`QuackyAndroid` (`com.zez.app`, `1.0.74` / Build `75`):** **`BLOCKED`** — Code, OTA pipeline, and Debug/Unit/Guard checks pass; blocked on production keystore verification/credentials, primary WebSocket host confirmation, and physical-device audio/video checklist.
- **`Zez` (`com.zez.manager`, `1.0.14` / Build `15`):** **`BLOCKED`** — Code, OTA pipeline, and Debug/Unit/Guard checks pass; blocked on production keystore verification/credentials.

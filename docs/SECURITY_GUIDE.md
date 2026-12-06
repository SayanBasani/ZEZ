# Security Guide

This document consolidates the security controls implemented and audited across Phases 12–28.

---

## 1. Keystore, Secrets & Git Hygiene

- **Excluded by [.gitignore](../.gitignore):** `*.p12`, `*.pfx`, `*.jks`, `*.keystore`, `keystore.properties`, `**/keystore.properties`, `.env`, `.env.*`, `.dev.vars`, `*credentials*.json`, `*secret*.json`, and `*.apk`.
- **Android Release Signing Guard:** Both `QuackyAndroid/app/build.gradle` and `Zez/app/build.gradle` enforce `gradle.taskGraph.whenReady`, failing any release build if `keystore.properties` or `ZEZ_KEYSTORE_*` credentials are missing or incomplete.
- **No Debug Cleartext in Release:** Both apps set `usesCleartextTraffic: "false"` in `release` `manifestPlaceholders` (enabled only in `debug`).

---

## 2. Authentication, Crypto & Storage Controls

- **Device & Admin Auth:** Backend routes enforce device authentication (`deviceAuth.js`) and HMAC-SHA256 admin session cookies (`adminAuth.js`).
- **At-Rest & Portable Encryption:** `Zez-Backend/src/crypto.js` provides AES-256-GCM and `@noble/ciphers` helpers (`ENCRYPTION_KEY`, `PORTABLE_ENCRYPTION_KEY`).
- **CORS & WebSocket Origin Checks:** Controlled via `CORS_ALLOWED_ORIGINS` (`phase13_security_and_cors.test.js`, `phase14_call_and_ws_security.test.js`).
- **OTA Integrity & Anti-Spoofing (`AppUpdateHelper.java` + `appRelease.js`):**
  - Strict `appId` isolation (`quacky` <-> `com.zez.app`, `zez` <-> `com.zez.manager`).
  - SHA-256 checksum verification before installer handoff.
  - Signing certificate equality check (`getApkContentsSigners()[0]`) rejecting mismatched signers.
  - PKZIP (`PK`) header validation on upload and download.

---

## 3. Historical Security Audit Reports

- [Phase 15 Security Report](archive/PHASE15_FINAL_SECURITY_REPORT.md)
- [Phase 19 Final Security Audit Report](archive/PHASE19_FINAL_SECURITY_AUDIT_REPORT.md)
- [Phase 25 Signing Continuity & Release Decision](archive/PHASE25_SIGNING_CONTINUITY_AND_RELEASE_DECISION.md)

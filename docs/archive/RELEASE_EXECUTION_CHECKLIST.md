# RELEASE EXECUTION CHECKLIST (QUACKY & ZEZ)

**Scope:** Controlled dry-run & execution checklist for `QuackyAndroid` (`com.zez.app`) and `Zez` (`com.zez.manager`).  
**Constraint:** Do not publish or upload APKs until all prerequisite gates are satisfied and explicitly authorized.

---

## 1. Secure Local Keystore Verification (Interactive, Non-Echoing)

Run this locally in PowerShell (`keytool` prompts via masked console input; never pass passwords on the command line or in env vars):

```powershell
keytool -list -v -keystore "D:\Call Log Mannager\signing.keystore" | Select-String -Pattern "Alias name:|Owner:|Issuer:|Valid from:|SHA256:|Signature algorithm name:"
```

Compare the printed `SHA256:` fingerprint against the two historical debug groups:
- Group A (older debug): `A6:91:1F:41:CC:BB:8E:7F:36:0F:18:14:F7:D9:9F:85:5B:C1:A3:C1:A5:81:B9:9E:D6:15:A1:C2:D1:D9:68:30`
- Group B (local debug): `94:CD:B4:23:38:BA:13:F0:79:B9:4A:B8:7D:8A:8F:19:59:AF:45:1C:D5:10:82:9A:51:45:2D:CA:87:30:91:8D`

- [ ] Confirmed `signing.keystore` is a dedicated non-debug production certificate (or generated a new offline production keystore).
- [ ] Recorded public SHA-256 fingerprint for release verification (without exposing passwords/private keys).

---

## 2. Signing Configuration Provisioning (Local or GitHub Secrets)

### Required Variables (Both `QuackyAndroid` and `Zez`)
- `ZEZ_KEYSTORE_FILE` (or `storeFile` in gitignored `keystore.properties`)
- `ZEZ_KEYSTORE_PASSWORD` (or `storePassword`)
- `ZEZ_KEYSTORE_ALIAS` / `ZEZ_KEY_ALIAS` (or `keyAlias`)
- `ZEZ_KEY_PASSWORD` (or `keyPassword`)

### GitHub Actions Secrets (`.github/workflows/android-release.yml`)
- `ZEZ_KEYSTORE_BASE64`
- `ZEZ_KEYSTORE_PASSWORD`
- `ZEZ_KEY_ALIAS`
- `ZEZ_KEY_PASSWORD`

- [ ] Verified missing credentials still fail `assembleRelease` cleanly (`GradleException`).
- [ ] Confirmed production credentials are provisioned securely outside Git.

---

## 3. Version Progression & Non-Publishing Dry-Run Checks

Current audited active versions (from `build.gradle` & `public.app_releases`):
- **`QuackyAndroid` (`com.zez.app`):** currently `versionName "1.0.74"`, `versionCode 75` -> **next release `versionCode` must be `> 75` (e.g., `76`)**.
- **`Zez` (`com.zez.manager`):** currently `versionName "1.0.14"`, `versionCode 15` -> **next release `versionCode` must be `> 15` (e.g., `16`)**.

*(Note: `Zez-Backend/scripts/publish_release.js` has **no `--dry-run` flag** — do not invoke it until ready to publish to Neon DB and Backblaze B2.)*

- [ ] Bump `versionCode` and `versionName` in `QuackyAndroid/app/build.gradle` (`> 75`) and `Zez/app/build.gradle` (`> 15`).
- [ ] Build signed APKs (`./gradlew assembleRelease --no-daemon` or `workflow_dispatch` with `build_release: true`).
- [ ] Verify APK package IDs & signing certificate fingerprints with `keytool -printcert -jarfile`.
- [ ] Generate and verify SHA-256 checksums (`SHA256SUMS.txt` or `Get-FileHash -Algorithm SHA256`).
- [ ] Confirm `publish_release.js --app quacky` and `--app zez` are **not** run until explicit release authorization.

---

## 4. WebSocket Primary Host Confirmation

Confirm which **single** always-on Render service is the intended primary WebSocket relay for `/ws/call` and `/ws/notify`:
- `zez-chat-backend0-1.onrender.com`
- `zez-chat-backend.onrender.com`
- `zez-chat-backend-87vv.onrender.com`

- [ ] Primary always-on WebSocket host confirmed by owner.

---

## 5. Physical-Device Two-Phone Test Sheet (`NOT TESTED` Until Executed)

| # | Test Case | Expected Result | Status (`PASS` / `FAIL`) | Notes |
|---|---|---|---|---|
| 1 | Incoming call while receiving phone is locked | Heads-up notification & `IncomingCallActivity` appear over lock screen with Accept/Reject actions | | |
| 2 | Microphone and camera permissions | Prompted cleanly on first call; audio/video work when granted; graceful error if denied | | |
| 3 | Bidirectional voice call | Both phones hear clear real-time audio with no echo loop or one-way mute | | |
| 4 | Bidirectional video call | Both phones render live remote video + local preview with synced audio | | |
| 5 | Speaker and earpiece switching | Toggling speaker/earpiece routes audio cleanly on both devices | | |
| 6 | Wi-Fi / mobile-data switching mid-call | `/ws/call` reconnects automatically and media resumes without crash | | |
| 7 | Background / foreground behavior | Pressing Home keeps call alive via foreground service; tapping notification restores `CallActivity` | | |
| 8 | Call termination and resource cleanup | Hanging up from either phone ends call on both sides and releases mic & camera | | |

---

## 6. Final Release Authorization Gate

- [ ] All 42 backend tests + Android Debug/Unit/Release builds pass on release commit.
- [ ] Physical-device test sheet completed (`8/8 PASS`).
- [ ] Explicit user authorization given to publish `QuackyAndroid` and/or `Zez` via `publish_release.js` / Admin Panel.

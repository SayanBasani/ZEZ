# Android Signing and Release Guide (Quacky & Zez)

This guide covers the permanent production signing setup, GitHub Actions CI/CD release builds, APK verification, OTA publication, and existing-user migration for **Quacky** (`com.zez.app`) and **Zez** (`com.zez.manager`).

---

## 1. Keystore Location & Alias

- **Permanent Production Keystore Path (Local):** `D:\AndroidSigning\zez-production.p12`
- **Store Type:** `PKCS12`
- **Key Alias:** `zez-release`
- **Shared Signing Identity:** Both `QuackyAndroid` (`com.zez.app`) and `Zez` (`com.zez.manager`) use this exact keystore and certificate for release builds, while retaining their separate `applicationId`s.

### What the Alias Means
A PKCS12 keystore can contain one or more named key entries. The **alias** (`zez-release`) identifies the specific private key and X.509 certificate pair inside `zez-production.p12` that Android's `apksigner` / Gradle uses to sign release APKs.

---

## 2. How Gradle Uses the Keystore

Both [QuackyAndroid/app/build.gradle](file:///d:/Call%20Log%20Mannager/QuackyAndroid/app/build.gradle) and [Zez/app/build.gradle](file:///d:/Call%20Log%20Mannager/Zez/app/build.gradle) read `signingConfigs.release` in this order:

1. **Local `keystore.properties` (gitignored):** `QuackyAndroid/keystore.properties` and `Zez/keystore.properties` (`storeFile`, `storeType`, `storePassword`, `keyAlias`, `keyPassword`).
2. **Environment Variables (CI/CD or shell):**
   - `ZEZ_KEYSTORE_FILE`
   - `ZEZ_KEYSTORE_TYPE` (auto-detected as `PKCS12` for `.p12`/`.pfx` files)
   - `ZEZ_KEYSTORE_PASSWORD`
   - `ZEZ_KEYSTORE_ALIAS` or `ZEZ_KEY_ALIAS`
   - `ZEZ_KEY_PASSWORD`
3. **Release Signing Guard:** If credentials or the keystore file are missing, `gradle.taskGraph.whenReady` throws a `GradleException` on any `*Release*` task so a debug-signed APK can never accidentally ship as a production release. Debug builds (`assembleDebug`) continue to work independently.

---

## 3. Local Development & Signing Setup

Never commit `*.p12`, `*.jks`, `*.keystore`, or `keystore.properties` (all excluded in [.gitignore](file:///d:/Call%20Log%20Mannager/.gitignore)).

Run the interactive local setup script in PowerShell (prompts with masked input, never echoes passwords, verifies the alias with `keytool`, and writes gitignored `keystore.properties` files):

```powershell
powershell -ExecutionPolicy Bypass -File "D:\Call Log Mannager\scripts\setup-local-signing.ps1"
```

---

## 4. GitHub Actions Secrets

In GitHub repository **Settings -> Secrets and variables -> Actions**, configure these four secrets for [.github/workflows/android-release.yml](file:///d:/Call%20Log%20Mannager/.github/workflows/android-release.yml):

| Secret Name | Value |
|---|---|
| `ZEZ_KEYSTORE_BASE64` | Base64-encoded contents of `D:\AndroidSigning\zez-production.p12` |
| `ZEZ_KEYSTORE_PASSWORD` | Keystore password |
| `ZEZ_KEY_ALIAS` | `zez-release` |
| `ZEZ_KEY_PASSWORD` | Key password for `zez-release` |

Generate the Base64 string locally without printing passwords (copies straight to clipboard on Windows):
```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("D:\AndroidSigning\zez-production.p12")) | Set-Clipboard
```

---

## 5. Building & Verifying Signed Release APKs

### Local Build
```powershell
cd "D:\Call Log Mannager\QuackyAndroid"
.\gradlew.bat assembleRelease --no-daemon

cd "D:\Call Log Mannager\Zez"
.\gradlew.bat assembleRelease --no-daemon
```

Outputs:
- `D:\Call Log Mannager\QuackyAndroid\app\build\outputs\apk\release\app-release.apk`
- `D:\Call Log Mannager\Zez\app\build\outputs\apk\release\app-release.apk`

### Verify Signing Certificate & SHA-256 Checksum
```powershell
keytool -printcert -jarfile "D:\Call Log Mannager\QuackyAndroid\app\build\outputs\apk\release\app-release.apk"
keytool -printcert -jarfile "D:\Call Log Mannager\Zez\app\build\outputs\apk\release\app-release.apk"
Get-FileHash "D:\Call Log Mannager\QuackyAndroid\app\build\outputs\apk\release\app-release.apk" -Algorithm SHA256
Get-FileHash "D:\Call Log Mannager\Zez\app\build\outputs\apk\release\app-release.apk" -Algorithm SHA256
```
Confirm both APKs print the exact same `SHA256:` signing certificate fingerprint.

---

## 6. Keystore Backup, Permanence & Rotation

### Safe Backup
- Keep `D:\AndroidSigning\zez-production.p12` backed up in **at least two** encrypted offline locations (e.g., encrypted password manager vault + encrypted USB/cloud backup) alongside its passwords and alias (`zez-release`).
- Never store the keystore or passwords inside the Git repo or `Zez-Backend/src/public/`.

### Why the Same Key Must Be Used Forever
Android enforces strict signing-certificate equality across app updates. Every future `QuackyAndroid` (`com.zez.app`) and `Zez` (`com.zez.manager`) release must be signed with `zez-release` so OTA updates install in place without data loss (`AppUpdateHelper` also blocks certificate mismatches prior to installer handoff).

### What Happens If the Keystore Is Lost or Leaked
- **Lost:** You can never issue in-place updates to existing users; users must uninstall and reinstall with a new key.
- **Leaked:** Anyone holding the keystore and passwords can sign malicious APKs impersonating your apps and pass Android's update signature check.

### How to Rotate a Signing Identity
Because these apps are distributed directly via OTA (not Google Play App Signing):
1. Generate a new PKCS12 keystore offline.
2. Update local `keystore.properties` and GitHub Secrets (`ZEZ_KEYSTORE_*`).
3. Bump `versionCode` and publish the newly signed APKs.
4. Instruct existing users to back up/sync data, uninstall the old build, and clean-install the newly signed APK (in-place OTA will reject the certificate change by design).

---

## 7. Publishing via the Existing OTA System

Use [publish_release.js](file:///d:/Call%20Log%20Mannager/Zez-Backend/scripts/publish_release.js) (note: it has **no `--dry-run` flag** — only run after signed APKs pass certificate and package verification):

```powershell
cd "D:\Call Log Mannager\Zez-Backend"
node scripts/publish_release.js --app quacky
node scripts/publish_release.js --app zez
```

Verify both endpoints return the expected `versionCode`, `packageName`, `sha256Checksum`, and `downloadUrl`:
- `GET /api/app/latest?appId=quacky`
- `GET /api/app/latest?appId=zez`

---

## 8. Migrating Existing Debug-Signed Installations

Previous builds (`Quacky <= 1.0.74` / Build `75`, `Zez <= 1.0.14` / Build `15`) were signed with `Android Debug` certificates. Android **cannot** upgrade a debug-signed installation in place to the new `zez-production.p12` certificate.

Required one-time user migration:
1. Back up important local data and sync pending records.
2. Uninstall the old debug-signed app (`com.zez.app` / `com.zez.manager`).
3. Install the new production-signed APK (`1.0.75` / Build `76` for Quacky, `1.0.15` / Build `16` for Zez).
4. All subsequent releases signed with `zez-production.p12` (`zez-release`) will update cleanly in place via OTA.

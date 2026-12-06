# Android Signing and Release Manual (`Quacky` & `Zez`)

This standalone manual explains how Android application signing works in this repository, documents the permanent production signing identity, and provides copy/paste-ready Windows PowerShell procedures for local builds, GitHub Actions CI/CD, OTA publication, backups, key rotation, and troubleshooting.

---

## A. Why Android Signing Exists

- **What an APK Signing Certificate Is:** Every Android APK is cryptographically signed with a private key and accompanied by a public X.509 certificate. Together they form the app's digital identity.
- **Why Android Requires Signed Applications:** Android refuses to install any unsigned APK. The signature proves two things:
  1. **Authenticity:** The APK was created by the holder of the matching private key.
  2. **Integrity:** The APK bytes have not been modified or tampered with since signing.
- **Debug Signing vs. Permanent Release Signing:**
  - **Debug signing** uses an auto-generated local `~/.android/debug.keystore` (`androiddebugkey`) intended only for local testing. Different machines generate different debug keys, and debug keys are not safe for production distribution.
  - **Permanent release signing** uses a dedicated, backed-up PKCS12 keystore (`zez-production.p12`) with strong passwords so every future release carries the exact same cryptographic identity.
- **Why Android Checks Signing Identity During Updates:** When updating an installed app (`com.zez.app` or `com.zez.manager`), Android verifies that the new APK's signing certificate matches the installed app's certificate. If it does not match, Android rejects the update (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`), and `AppUpdateHelper.java` also blocks mismatched certificates before launching the installer.
- **Why Both Apps Share One Signing Key:** `QuackyAndroid` (`com.zez.app`) and `Zez` (`com.zez.manager`) have different `applicationId`s. Sharing one production certificate (`zez-release`) is fully supported on Android and simplifies key backup while keeping both packages isolated.

---

## B. Current Signing Configuration

| Setting | Verified Value |
|---|---|
| **Keystore Path** | `D:\AndroidSigning\zez-production.p12` |
| **Keystore Type** | `PKCS12` |
| **Key Alias** | `zez-release` |
| **Certificate Owner / Issuer** | `CN=Sayan Basani, OU=Zez, O=Zez, L=Bankura, ST=West Bengal, C=91` |
| **Signature Algorithm** | `SHA384withRSA` |
| **Validity Period** | `Sun Dec 06 23:26:27 IST 2026` to `Thu Apr 23 23:26:27 IST 2054` |
| **Certificate SHA-256 Fingerprint** | `DF:7D:AE:98:8D:EE:45:63:DC:45:74:20:5D:96:3C:BB:DA:E6:FC:E0:A0:6D:B6:2F:B9:2D:3D:EB:68:87:67:CA` |
| **Quacky Package & Current Release** | `com.zez.app` — `1.0.75` (`versionCode 76`) |
| **Zez Package & Current Release** | `com.zez.manager` — `1.0.15` (`versionCode 16`) |

> [!CAUTION]
> The actual keystore password and private key are **never** stored in this guide, Gradle source files, or Git. Keep them only in your password manager and gitignored local `keystore.properties` / encrypted GitHub Secrets.

---

## C. Generating a New Key in the Future (Only for Intentional Rotation)

> [!WARNING]
> **Do NOT generate a new key for normal feature development, bug fixes, or routine releases.** Changing the signing key breaks in-place updates for every existing installation unless users perform a clean uninstall + reinstall.

If you ever need to create a brand-new PKCS12 keystore intentionally (e.g., new product or planned key rotation), run this in Windows PowerShell:

```powershell
New-Item -ItemType Directory -Path "D:\AndroidSigning" -Force | Out-Null
keytool -genkeypair `
  -v `
  -keystore "D:\AndroidSigning\new-release.p12" `
  -storetype PKCS12 `
  -alias "zez-release" `
  -keyalg RSA `
  -keysize 4096 `
  -validity 10000 `
  -dname "CN=Your Name, OU=Zez, O=Zez, L=City, ST=State, C=IN"
```

Parameter explanation:
- `-keystore`: Output path outside the Git repository (`D:\AndroidSigning\...`).
- `-storetype PKCS12`: Standard industry keystore format recommended by Java/Android.
- `-alias`: Entry name inside the keystore (`zez-release`).
- `-keyalg RSA` & `-keysize 4096`: 4096-bit RSA keypair.
- `-validity 10000`: Certificate validity in days (~27.4 years).
- `-dname`: Certificate X.509 identity fields (`CN`, `OU`, `O`, `L`, `ST`, `C`).
- `keytool` prompts interactively for the keystore password and key password (masked input).

---

## D. Verifying the Existing Keystore and Built APKs

Run these copy/paste-ready Windows PowerShell commands (`keytool` prompts via masked input for the keystore):

```powershell
# 1. List entries and inspect the certificate + SHA-256 fingerprint in the keystore
keytool -list -v -keystore "D:\AndroidSigning\zez-production.p12" -storetype PKCS12 -alias zez-release |
  Select-String -Pattern "Alias name:|Owner:|Issuer:|Valid from:|SHA256:|Signature algorithm"

# 2. Verify the certificate inside the built Quacky release APK
keytool -printcert -jarfile "D:\Call Log Mannager\QuackyAndroid\app\build\outputs\apk\release\app-release.apk" |
  Select-String -Pattern "Owner:|Issuer:|SHA256:|Signature algorithm"

# 3. Verify the certificate inside the built Zez release APK
keytool -printcert -jarfile "D:\Call Log Mannager\Zez\app\build\outputs\apk\release\app-release.apk" |
  Select-String -Pattern "Owner:|Issuer:|SHA256:|Signature algorithm"
```

Confirm all three print the exact same `SHA256:` fingerprint:
`DF:7D:AE:98:8D:EE:45:63:DC:45:74:20:5D:96:3C:BB:DA:E6:FC:E0:A0:6D:B6:2F:B9:2D:3D:EB:68:87:67:CA`.

---

## E. Configuring Local Development

- **Role of `keystore.properties`:** Both `QuackyAndroid` and `Zez` are separate Gradle root projects (`QuackyAndroid/app/build.gradle` and `Zez/app/build.gradle`), so each has its own local gitignored `keystore.properties` file (`QuackyAndroid/keystore.properties` and `Zez/keystore.properties`).
- **How Gradle Reads Credentials:**
  1. Checks `rootProject.file("keystore.properties")` for `storeFile`, `storeType`, `storePassword`, `keyAlias`, `keyPassword`.
  2. Falls back to environment variables: `ZEZ_KEYSTORE_FILE`, `ZEZ_KEYSTORE_TYPE` (auto-detected as `PKCS12` for `.p12`/`.pfx`), `ZEZ_KEYSTORE_PASSWORD`, `ZEZ_KEYSTORE_ALIAS` / `ZEZ_KEY_ALIAS`, `ZEZ_KEY_PASSWORD`.
  3. Enforces a `gradle.taskGraph.whenReady` guard on any `*Release*` task: if credentials or the keystore file are missing, Gradle throws a `GradleException` rather than silently signing a release APK with `debug.keystore`.
  4. Debug builds (`assembleDebug`) work independently without release credentials.
- **Recommended Local Setup Command:**
  Run [scripts/setup-local-signing.ps1](../scripts/setup-local-signing.ps1) from PowerShell (uses masked `Read-Host -AsSecureString`, verifies the keystore with `keytool`, and writes both gitignored `keystore.properties` files):

  ```powershell
  powershell -ExecutionPolicy Bypass -File "D:\Call Log Mannager\scripts\setup-local-signing.ps1"
  ```

- **Why `keystore.properties` Must Stay Gitignored:** Both `.gitignore` rules (`*.p12`, `*.pfx`, `*.jks`, `*.keystore`, `keystore.properties`, `**/keystore.properties`) ensure private keys and passwords are never committed.

---

## F. GitHub Actions CI/CD Signing

Workflow file: [.github/workflows/android-release.yml](../.github/workflows/android-release.yml)

### Required Repository Secrets
Configure these four secrets in GitHub **Settings -> Secrets and variables -> Actions**:

| Secret Name | Purpose |
|---|---|
| `ZEZ_KEYSTORE_BASE64` | Base64-encoded contents of `D:\AndroidSigning\zez-production.p12` |
| `ZEZ_KEYSTORE_PASSWORD` | PKCS12 keystore password |
| `ZEZ_KEY_ALIAS` | `zez-release` |
| `ZEZ_KEY_PASSWORD` | Key password for `zez-release` |

Encode the keystore locally straight to the Windows clipboard (never print or commit it):

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("D:\AndroidSigning\zez-production.p12")) | Set-Clipboard
```

### How CI Uses the Secrets
1. `workflow_dispatch` with `build_release: true` runs `android-signed-release`.
2. CI decodes `ZEZ_KEYSTORE_BASE64` into `${{ runner.temp }}/zez-release.p12`.
3. Builds `QuackyAndroid` and `Zez` with `ZEZ_KEYSTORE_TYPE=PKCS12` and the four secrets.
4. Stages distinct `quacky-release.apk` and `zez-release.apk` artifacts, prints public certificate metadata via `keytool -printcert`, generates `SHA256SUMS.txt`, and deletes the temporary `.p12` file in an `if: always()` cleanup step.
5. **Rotating Credentials Without Changing Certificate:** To change only the keystore/key password without rotating the signing certificate, update the password inside `zez-production.p12` using `keytool -storepasswd` / `keytool -keypasswd`, re-encode to `ZEZ_KEYSTORE_BASE64`, and update `ZEZ_KEYSTORE_PASSWORD` / `ZEZ_KEY_PASSWORD` in GitHub Secrets and local `keystore.properties`.

---

## G. Future Release Process (Step-by-Step)

> [!NOTE]
> Pushing source code to GitHub (`git push origin main`) updates source control only. Publishing an OTA update requires running `publish_release.js` (which uploads APKs to Backblaze B2 and inserts active rows into Neon PostgreSQL `public.app_releases`).

1. **Update source code** and verify `git status`.
2. **Increment `versionCode` and `versionName`** in `QuackyAndroid/app/build.gradle` (must be `> 76`) and/or `Zez/app/build.gradle` (must be `> 16`). Never reuse an existing `versionCode`.
3. **Run unit tests and backend OTA checks:**
   ```powershell
   cd "D:\Call Log Mannager\QuackyAndroid"; .\gradlew.bat testDebugUnitTest --no-daemon
   cd "D:\Call Log Mannager\Zez"; .\gradlew.bat testDebugUnitTest --no-daemon
   cd "D:\Call Log Mannager\Zez-Backend"; node tests/phase21_ota_compatibility.test.js
   ```
4. **Build Quacky signed release APK:**
   ```powershell
   cd "D:\Call Log Mannager\QuackyAndroid"
   .\gradlew.bat assembleRelease --no-daemon
   ```
5. **Build Zez signed release APK:**
   ```powershell
   cd "D:\Call Log Mannager\Zez"
   .\gradlew.bat assembleRelease --no-daemon
   ```
6. **Verify package IDs, versions, and signing certificates:**
   ```powershell
   Get-Content "D:\Call Log Mannager\QuackyAndroid\app\build\outputs\apk\release\output-metadata.json"
   Get-Content "D:\Call Log Mannager\Zez\app\build\outputs\apk\release\output-metadata.json"
   keytool -printcert -jarfile "D:\Call Log Mannager\QuackyAndroid\app\build\outputs\apk\release\app-release.apk" | Select-String "Owner:|SHA256:"
   keytool -printcert -jarfile "D:\Call Log Mannager\Zez\app\build\outputs\apk\release\app-release.apk" | Select-String "Owner:|SHA256:"
   ```
7. **Calculate SHA-256 checksums:**
   ```powershell
   Get-FileHash "D:\Call Log Mannager\QuackyAndroid\app\build\outputs\apk\release\app-release.apk" -Algorithm SHA256
   Get-FileHash "D:\Call Log Mannager\Zez\app\build\outputs\apk\release\app-release.apk" -Algorithm SHA256
   ```
8. **Publish through the existing OTA publisher** (`Zez-Backend/scripts/publish_release.js` — note: **no `--dry-run` flag**):
   ```powershell
   cd "D:\Call Log Mannager\Zez-Backend"
   node scripts/publish_release.js --app quacky
   node scripts/publish_release.js --app zez
   ```
   Optional flags supported by `publish_release.js`: `--min-version <code_int>`, `--mandatory`, `--notes "<release notes>"`, `--apk "<path>"`.
9. **Verify backend release metadata and APK download:**
   ```powershell
   Invoke-RestMethod "https://zez-chat-backend0-1.onrender.com/api/app/latest?appId=quacky&versionCode=1"
   Invoke-RestMethod "https://zez-chat-backend0-1.onrender.com/api/app/latest?appId=zez&versionCode=1"
   ```
10. **Test the in-app OTA update flow** on a device running an earlier build signed with `zez-production.p12`.

---

## H. Backup, Loss, and Compromise

- **Secure Backup:** Keep `D:\AndroidSigning\zez-production.p12` in **at least two** encrypted offline backups (e.g., encrypted USB drive + password-manager vault attachment). Store the passwords separately from the file where practical, and **never** upload the keystore to GitHub or public cloud storage.
- **If the Keystore Is Lost:** You can never publish an in-place OTA update for existing installations again. All users would have to uninstall and clean-install an APK signed with a new keystore.
- **If the Password Is Lost:** Same impact as losing the keystore — the private key cannot be unlocked to sign future releases.
- **If the Keystore and Password Are Leaked:** Anyone holding them can sign malicious APKs that Android would accept as valid updates to `com.zez.app` / `com.zez.manager`. Immediately revoke distribution, generate a new keystore (Section C), bump `versionCode`, publish a clean-install migration notice, and rotate all GitHub Secrets.
- **One-Time Migration for Existing Debug-Signed Devices:**
  Builds prior to Quacky `1.0.75` (`76`) and Zez `1.0.15` (`16`) were signed with `Android Debug` certificates. Android forbids upgrading across different signing certificates:
  1. Back up important local data and sync pending records.
  2. Uninstall the old debug-signed app.
  3. Install `quacky-release-1.0.75.apk` / `zez-release-1.0.15.apk`.
  4. All future releases signed with `zez-production.p12` will update smoothly in place.

---

## I. Common Errors and Troubleshooting

| Error / Symptom | Cause | Safe Diagnostic / Solution |
|---|---|---|
| `keystore was tampered with, or password was incorrect` | Wrong `storePassword` or `keyPassword` | Re-run `scripts\setup-local-signing.ps1` and verify password via `keytool -list`. |
| `No key with alias '...' found in keystore` | `keyAlias` mismatch | List aliases: `keytool -list -keystore "D:\AndroidSigning\zez-production.p12" -storetype PKCS12`. Ensure `keyAlias=zez-release`. |
| `Invalid keystore format` (PKCS12 vs JKS) | Tool expected `JKS` for a `.p12` file | Pass `-storetype PKCS12` to `keytool` and ensure `storeType=PKCS12` in `keystore.properties`. |
| `Production release signing credentials are missing` | No `keystore.properties` or `ZEZ_KEYSTORE_*` env vars | Expected guard! Run `scripts\setup-local-signing.ps1` locally or set `ZEZ_KEYSTORE_*` env vars. |
| `Missing secrets.ZEZ_KEYSTORE_BASE64` in CI | GitHub Actions secrets not populated | Add `ZEZ_KEYSTORE_BASE64`, `ZEZ_KEYSTORE_PASSWORD`, `ZEZ_KEY_ALIAS`, `ZEZ_KEY_PASSWORD` in GitHub Repo Settings. |
| `Update APK signing certificate does not match installed app` | Installed build uses a different cert (e.g., `Android Debug`) | Perform one-time clean uninstall + reinstall (Section H). |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Same as above during `adb install` or Android installer | Uninstall the old debug-signed package first (`adb uninstall com.zez.app` or via device Settings). |
| `OTA checksum mismatch` in `AppUpdateHelper` | Corrupt download or stale `sha256_checksum` in DB | Re-check `Get-FileHash` vs `/api/app/latest` `sha256Checksum` and re-publish if needed. |
| Version downgrade rejection | Installed `versionCode` >= APK `versionCode` | Always increment `versionCode` for releases; Android blocks downgrades in place (use admin rollback flow only for manual reinstall). |

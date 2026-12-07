# Release History & Migration Notes

---

## Current Published Production Releases (2026-12-06)

Both applications are published through `Zez-Backend` (`public.app_releases` + Backblaze B2) and signed with the permanent PKCS12 keystore `D:\AndroidSigning\zez-production.p12` (alias `zez-release`, certificate SHA-256 `DF:7D:AE:98:8D:EE:45:63:DC:45:74:20:5D:96:3C:BB:DA:E6:FC:E0:A0:6D:B6:2F:B9:2D:3D:EB:68:87:67:CA`).

| App | Package ID | Version Name | Version Code | DB Row ID | APK SHA-256 | File Size | Status |
|---|---|---|---|---|---|---|---|
| **Quacky** (`quacky`) | `com.zez.app` | `1.0.76` | `77` | `98` | `239cc0e0c512765f0c788d331b0b676ed8eacc3fd9652102f88b2341962f89cc` | `2,960,451` bytes | Published & B2 download verified (`shaMatch=True`); fixes Triangle Chain device-link auth & Snakes & Ladders token animation |
| **Zez** (`zez`) | `com.zez.manager` | `1.0.15` | `16` | `97` | `80464649ad4a0613197f211fda4f03696297a3a49deb29919a8e9bbddd183171` | `2,592,681` bytes | Published & B2 download verified (`shaMatch=True`); in-app install `NOT TESTED` |

Full verification record: [FINAL_RELEASE_EXECUTION_REPORT.md](../FINAL_RELEASE_EXECUTION_REPORT.md).

---

## Previous Debug-Signed Releases & Required One-Time Migration

Prior releases (`Quacky <= 1.0.74` / Build `75`, `Zez <= 1.0.14` / Build `15`) were signed with `Android Debug` certificates (`A6:91:1F:41:...` and `94:CD:B4:23:...`).

- **Android Rule:** In-place updates across different signing certificates are rejected by both Android OS (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`) and `AppUpdateHelper`.
- **One-Time Migration Steps for Existing Devices:**
  1. Back up important local data and sync pending records.
  2. Uninstall the old debug-signed `Quacky` / `Zez` application.
  3. Install `quacky-release-1.0.75.apk` / `zez-release-1.0.15.apk`.
  4. All future releases signed with `zez-production.p12` (`zez-release`) will update in place via OTA.

---

## Archived Phase Reports (`docs/archive/`)

All phase reports from Phases 13–28 are preserved in [docs/archive/](archive/).

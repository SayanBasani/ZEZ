# ZEZ Phase 12.1 — Android Storage Compatibility & Recovery Integrity Audit Report

**Workspace:** `D:\Call Log Mannager`  
**Target Application:** Zez (`Zez/` — `com.zez.manager`, `minSdk 26`, `targetSdk 34`, Java 17)  
**Branch:** `main`  
**Baseline Commit:** `22e0f76`  
**Emulator Environment:** `emulator-5554` (`sdk_gphone64_x86_64`, Android API 37 / Android 17)  
**Isolation Guarantee:** `QuackyAndroid/` and `Zez-Backend/` were not modified, moved, built, or touched.

---

## 1. Targeted Hardening Fixes Applied

1. **Metadata Crash-Consistency (`JsonFileTrashRepository.java`):**
   - Added `.bak` backup rotation on every save and `.corrupt` preservation if `recently_deleted_meta.json` fails JSON parsing, preventing silent data loss or overwriting recovery records after an interrupted write.
2. **Insufficient Vault Storage Guard (`RecoveryStorageBridge.java`, `AndroidRecoveryStorageBridge.java`, `RecoveryManager.java`):**
   - Added `hasSufficientVaultSpace(requiredBytes)` check before copying into `files/assistant/recently_deleted/`, returning `STORAGE_UNAVAILABLE` and preserving the original file.
3. **SAF Permission Validation & Picker Cancellation (`AndroidRecoveryStorageBridge.java`, `RecentlyDeletedActivity.java`):**
   - Updated `hasStorageAccess` for `content://` URIs to verify `DocumentFile.fromTreeUri().canWrite()` or `openInputStream` instead of blindly returning `true`.
   - Cleared `pendingSafRestoreItemId` when the user cancels `OpenDocumentTree` (`uri == null`), without retaining unnecessary persistable URI permissions.
4. **Gallery Bin Integration (`GalleryViewController.java`):**
   - Updated `moveSelectedToBin()` to copy selected Gallery items into `RecoveryManager` on a background thread while maintaining `RecycleBinHelper` compatibility.

---

## 2. Unit-Test & Build Evidence

Executed in `Zez/`:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```

- **Build Result:** `BUILD SUCCESSFUL` (exit code `0`)
- **Unit Tests (48/48 passed, 0 failed, 0 skipped):**
  - `RecoveryManagerTest`: 5 passed (trash, restore, `photo_restored_1.jpg` collision protection, failed copy/checksum mismatch partial-failure rollback, metadata `.corrupt`/`.bak` recovery, insufficient storage, missing vault content, restore checksum mismatch, permission denial, unavailable destination, permanent delete confirmation, bulk reconfirmation, no automatic expiry).
  - All 43 existing ZEZ & Assistant tests passed.

---

## 3. Emulator, Backup & Uninstall Evidence (`emulator-5554`)

- **Verified on `emulator-5554` (API 37):**
  - App-private vault (`files/assistant/recently_deleted/`) and metadata (`files/assistant/recently_deleted_meta.json`, 1117 bytes) persisted across `am force-stop com.zez.manager` and app relaunch (`p12_1_persisted.png`).
  - `AndroidManifest.xml` (`android:allowBackup="false"`) and `res/xml/assistant_data_extraction_rules.xml` (`<exclude domain="file" path="assistant" />`) exclude both vault files and metadata from cloud backup and D2D transfer, while Android package uninstall removes `files/assistant/` without touching shared user files (verified in Phase 5).
- **Not Tested Live on Emulator:**
  - Live interactive SAF `OpenDocumentTree` folder picker grant/cancel/revocation on external storage.
  - Live MediaStore `READ_MEDIA_IMAGES` photo import, delete, and restore across Android 13–17 scoped storage (no pre-seeded MediaStore photos on emulator; covered by `RecoveryManagerTest` and `AndroidRecoveryStorageBridge` code audit).

---

## 4. Known Limitations

- On Android 11+ (API 30+), `ContentResolver.delete()` on MediaStore items not owned by ZEZ may be rejected by Android scoped-storage security unless `MediaStore.createDeleteRequest()` system consent is invoked; `RecoveryManager` handles this safely by returning failure/permission status without corrupting metadata.
- Orphaned `.tmp` or unindexed vault files are not automatically deleted during audit.

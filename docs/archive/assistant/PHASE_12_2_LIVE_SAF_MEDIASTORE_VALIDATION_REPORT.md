# ZEZ Phase 12.2 — Live SAF & MediaStore Recovery Validation Report

## 1. Completion Gate

**`PARTIAL — SOME ANDROID WORKFLOWS REMAIN UNTESTED`**

- **Live SAF (`OpenDocumentTree`) Restore, Cancel, Checksum, Collision & URI Grant Cleanup**: **PASS** on `emulator-5554` (Android 17 / API 37).
- **Live MediaStore & Scoped-Storage Validation**: **PARTIAL** — permission-denied UI, permission grant, Gallery load, and vault copy succeeded, but deleting a non-owned MediaStore image on Android 11+ (API 30–37) failed with `RecoverableSecurityException` because `MediaStore.createDeleteRequest()` system consent is not yet implemented. Original MediaStore file remained intact (zero data loss).
- **Mid-Operation Interruption / Process Death**: **NOT TESTED** live on-device for SAF/MediaStore (covered by existing unit tests only).

---

## 2. Baseline Environment

- **Git Branch**: `main`
- **HEAD Commit**: `9413d46 fix(recovery): harden Android storage operations`
- **Working Tree**: Clean of source-code modifications (`git status -s` shows only pre-existing untracked `QuackyAndroid/phase-ui-2k-regression-evidence/*.png`; no files modified in `QuackyAndroid/` or `Zez-Backend/`).
- **Emulator**: `emulator-5554` (`sdk_gphone64_x86_64`), Android `17`, SDK `37`
- **Installed Package**: `com.zez.manager`, `versionCode=16`, `versionName=1.0.15`, `minSdk=26`, `targetSdk=34`
- **Pre-Test Vault State**:
  - `files/assistant/recently_deleted_meta.json` (`1117` bytes)
  - `files/assistant/recently_deleted/trash_e7ef848a-cca0-42d6-b37f-a2639c3d93ea_synthetic_sample.txt` (`41` bytes)
- **Test Data Policy**: Only synthetic test files (`synthetic_sample.txt`, 1x1 `zez_ms_test.png`) were used; no personal photos, documents, or user data were touched.

---

## 3. Live SAF (`OpenDocumentTree`) Validation (`emulator-5554`)

1. **Setup**: Removed `files/debug_synthetic_src` so the original restore destination was unavailable; created `/sdcard/Download/zez_saf_test`.
2. **Unavailable Original Destination Prompt**:
   - Tapped `RESTORE` on `synthetic_sample.txt` in `RecentlyDeletedActivity`.
   - `"Original Location Unavailable"` dialog appeared with `CHOOSE FOLDER` (`p12_2_unavail.png`).
3. **System Folder Picker & Cancellation**:
   - Tapped `CHOOSE FOLDER` → real `com.google.android.documentsui` SAF `OpenDocumentTree` picker launched (`p12_2_saf_picker.png`).
   - Pressed Back to cancel → item remained safely in the Recently Deleted vault (`p12_2_saf_cancelled.png`), with no corrupted state.
4. **SAF Approval, Restore & SHA-256 Verification**:
   - Re-opened SAF picker, selected `Download/zez_saf_test`, tapped `USE THIS FOLDER` → `ALLOW`.
   - Observed toast `"Restored safely."` (`p12_2_saf_restored.png`).
   - Verified `/sdcard/Download/zez_saf_test/synthetic_sample.txt` (`41` bytes, content `ZEZ Phase 12 synthetic recovery test file`).
   - Verified SHA-256: `4a0a00177b1769fd3579dd49abb49b00016a744dc3a2f2c26c5c868e7db14068`.
   - Verified vault entry and metadata were cleared after successful restore.
   - Verified `dumpsys uri_grants com.zez.manager` showed **zero** persisted SAF URI grants retained.
5. **Filename Collision Protection**:
   - Seeded a second synthetic item with the same filename `synthetic_sample.txt` and repeated the SAF restore into `Download/zez_saf_test`.
   - Verified **both** `synthetic_sample.txt` (`41` bytes) and `synthetic_sample_restored_1.txt` (`41` bytes) exist in `/sdcard/Download/zez_saf_test/` with identical SHA-256 `4a0a00177b1769fd3579dd49abb49b00016a744dc3a2f2c26c5c868e7db14068`. Zero overwrite occurred.

---

## 4. Live MediaStore & Scoped-Storage Validation (`emulator-5554`, API 37)

1. **Synthetic MediaStore Item**: Seeded 1x1 synthetic PNG `/sdcard/Pictures/zez_ms_test.png` (`68` bytes) and indexed via `content call --uri content://media/external/file --method scan_volume --arg external_primary` (`_id=222`).
2. **Permission Denial Flow**:
   - Confirmed `READ_MEDIA_IMAGES` and `READ_MEDIA_VIDEO` were initially `granted=false` (`USER_SENSITIVE_WHEN_GRANTED|USER_SENSITIVE_WHEN_DENIED`).
   - Gallery displayed `"Storage permission is required to view your photos and videos."` with `"GRANT STORAGE PERMISSION"` (`p12_2_gal_denied.png`).
3. **Permission Grant & Gallery Refresh**:
   - Granted `READ_MEDIA_IMAGES` and `READ_MEDIA_VIDEO` via `adb shell pm grant`, refreshed Gallery (`p12_2_gal_loaded.png`, `p12_2_gal_scanned.png`).
4. **Delete-to-Trash on Non-Owned MediaStore Item**:
   - Selected an indexed image in Gallery and tapped `btn_gallery_bin`.
   - Vault copy succeeded (`trash_3149eff9-1c5d-43a8-ae62-e72de183cd33_p12_2_saf_picker.png`, `56764` bytes).
   - Logcat recorded:
     `12-14 07:23:41.006  1666  3555 E DatabaseUtils: android.app.RecoverableSecurityException: com.zez.manager has no access to content://media/external/images/media/213`
   - **Finding**: On Android 11+ (API 30–37), deleting MediaStore items not created by the calling app requires launching a system confirmation flow via `MediaStore.createDeleteRequest()` (not yet implemented in ZEZ).
   - **Data Safety**: Original `/sdcard/Pictures/zez_ms_test.png` (`68` bytes) remained intact; no data loss occurred.

---

## 5. Untested Items & Cleanup

- **Not Tested**:
  - `MediaStore.createDeleteRequest()` system delete-consent flow (not implemented).
  - Live mid-operation process death / interruption during SAF or MediaStore I/O.
  - Physical device or multi-API-level emulator matrix beyond `emulator-5554` (API 37).
- **Cleanup Completed**:
  - Removed `/sdcard/Download/zez_saf_test`, `/sdcard/Pictures/zez_ms_test.png`, `/sdcard/p12_2_*.png`, `/sdcard/ui_*.xml`, and `files/assistant/recently_deleted*` on `emulator-5554`, followed by `external_primary` media rescan.
  - Zero source code changes were made during Phase 12.2.

---

## 6. Unit Tests & Debug Build

Executed `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` in `d:\Call Log Mannager\Zez`:
- **Result**: `BUILD SUCCESSFUL in 17s` (exit code `0`, `40 actionable tasks: 40 up-to-date`).
- **Unit Test Suites (48 tests, 0 failures, 0 errors, 0 skipped)**:
  - `com.zez.manager.AppCallDetectorTest`: 3/3 passed
  - `com.zez.manager.assistant.actions.ActionExecutionTest`: 6/6 passed
  - `com.zez.manager.assistant.api.AssistantModuleTest`: 1/1 passed
  - `com.zez.manager.assistant.history.AssistantHistoryStoreTest`: 3/3 passed
  - `com.zez.manager.assistant.orchestration.AssistantOrchestratorTest`: 5/5 passed
  - `com.zez.manager.assistant.reasoning.StructuredResponseValidatorTest`: 5/5 passed
  - `com.zez.manager.assistant.recovery.RecoveryManagerTest`: 5/5 passed
  - `com.zez.manager.assistant.screen.ScreenUnderstandingTest`: 4/4 passed
  - `com.zez.manager.assistant.storage.AssistantStoragePathsTest`: 2/2 passed
  - `com.zez.manager.assistant.storage.ModelStoragePreflightManagerTest`: 7/7 passed
  - `com.zez.manager.assistant.ui.AssistantChatControllerTest`: 5/5 passed
  - `com.zez.manager.CallLogModelTest`: 1/1 passed
  - `com.zez.manager.util.SecureTokenStoreTest`: 1/1 passed

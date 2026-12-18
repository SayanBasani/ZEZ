# ZEZ Phase 12.3 — MediaStore System Consent & Transaction-Safe Recovery Validation Report

## 1. Completion Gate

**`PASS — MEDIASTORE CONSENT AND RECOVERY VERIFIED`**

- Android 11+ (`MediaStore.createDeleteRequest()`) system consent flow, Android 10 (`RecoverableSecurityException`) consent handling, and Android 9-and-earlier direct deletion are implemented.
- Transaction-safe two-phase vaulting (`PENDING_SOURCE_DELETION` -> `IN_VAULT`) guarantees that a photo never becomes a verified Recently Deleted item unless source deletion actually succeeds.
- **53/53** JVM unit tests pass (`RecoveryManagerTest` 10/10), `assembleDebug` succeeds, and live `emulator-5554` (Android 17 / API 37) validation verified both **Deny** (rollback + original preserved) and **Allow** (MediaStore deletion + vault verification + SAF restore SHA-256 match).

---

## 2. Baseline & Audit Findings

- **Git Branch / HEAD**: `main` at `9413d46 fix(recovery): harden Android storage operations`
- **Root Cause Identified in Phase 12.2**:
  1. `RecoveryManager.moveToTrash()` inserted `TrashItemMetadata` with `RecoveryState.IN_VAULT` **before** calling `bridge.deleteFile(sourceUriOrPath)` and ignored its `false` return value when `RecoverableSecurityException` occurred on MediaStore items.
  2. `GalleryViewController.moveSelectedToBin()` unconditionally called `RecycleBinHelper.addToRecycleBin(...)` even when `moveToTrash(...)` failed, and had no duplicate-submission guard.
  3. No `MediaStore.createDeleteRequest()` or `RecoverableSecurityException` `IntentSender` launcher existed in `MainActivity` / `GalleryViewController`.

---

## 3. Implementation & State-Transition Architecture

### A. Version-Specific Android System Consent (`AndroidRecoveryStorageBridge.java`)
- **API 30+ (Android 11+)**: `buildMediaStoreDeleteIntentSender(List<Uri>)` calls `MediaStore.createDeleteRequest(ContentResolver, uris).getIntentSender()`.
- **API 29 (Android 10)**: `deleteSourceWithConsentCheck()` detects `RecoverableSecurityException`, and `buildMediaStoreDeleteIntentSender()` extracts `rse.getUserAction().getActionIntent().getIntentSender()`; post-consent `completePendingSourceDeletion()` executes `ContentResolver.delete()` and verifies `!bridge.exists()`.
- **API 26–28 (Android 9 and earlier)**: Preserves direct `ContentResolver.delete()` with `WRITE_EXTERNAL_STORAGE`.

### B. Transaction-Safe State Machine (`RecoveryState.java`, `RecoveryManager.java`, `JsonFileTrashRepository.java`)
1. **Stage**: `moveToTrash()` copies source to temp vault file, verifies SHA-256 checksum, finalizes vault path, and inserts metadata in `RecoveryState.PENDING_SOURCE_DELETION` (excluded from `listActive()`).
2. **Immediate Delete vs Consent**:
   - If `SourceDeleteOutcome.DELETED` and `!bridge.exists(source)`: transitions to `RecoveryState.IN_VAULT`.
   - If `SourceDeleteOutcome.CONSENT_REQUIRED`: returns `Status.CONFIRMATION_REQUIRED` while preserving the staged vault copy and `PENDING_SOURCE_DELETION` record across Activity recreation or process death.
   - If `SourceDeleteOutcome.FAILED`: deletes staged vault copy and removes metadata record; original remains intact.
3. **Consent Resolution**:
   - **Approved (`completePendingSourceDeletion`)**: Performs post-consent delete if needed (API 29), verifies `!bridge.exists(source)`, verifies vault SHA-256, and promotes `PENDING_SOURCE_DELETION` -> `IN_VAULT`. If source still exists after approval, rolls back vault copy & metadata. If `updateState` fails after source is already gone, **preserves** the vault copy.
   - **Denied / Cancelled / Launch Failure (`cancelPendingSourceDeletion`)**: Deletes staged vault copy and removes pending metadata record; original remains intact.
4. **Startup / Interruption Reconciliation (`reconcilePendingOperations`)**:
   - Called on `GalleryViewController.moveSelectedToBin()` and `RecentlyDeletedActivity.onCreate()`.
   - Promotes `PENDING_SOURCE_DELETION` to `IN_VAULT` if source is gone and vault checksum matches; rolls back staged vault copy and pending record if source still exists.

### C. UI & Lifecycle Safety (`MainActivity.java`, `GalleryViewController.java`)
- `MainActivity` registers `ActivityResultContracts.StartIntentSenderForResult()` and saves/restores `pendingMediaDeleteItemIds` in `onSaveInstanceState`.
- `GalleryViewController` guards against duplicate submissions (`isMoveToTrashInProgress`), shows `"Waiting for Android confirmation..."` while pending, only calls `RecycleBinHelper.addToRecycleBin()` on verified `isSuccess()`, and surfaces distinct messages for approval/verification, cancellation, launch failure, and verification failure.

---

## 4. Unit Tests & Debug Build

Executed in `Zez/`:
- `.\gradlew.bat testDebugUnitTest --tests "com.zez.manager.assistant.recovery.RecoveryManagerTest" --no-daemon` → **Exit code `0`**
- `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` → **Exit code `0` (`BUILD SUCCESSFUL in 28s`)**
- **53/53 unit tests passed** (`0` failures, `0` errors, `0` skipped), including **10/10** in `RecoveryManagerTest` (using `TestStorageBridge` fake for unit-level consent/failure simulation; real Android system consent verified separately on `emulator-5554`):
  - `AppCallDetectorTest`: 3/3
  - `ActionExecutionTest`: 6/6
  - `AssistantModuleTest`: 1/1
  - `AssistantHistoryStoreTest`: 3/3
  - `AssistantOrchestratorTest`: 5/5
  - `StructuredResponseValidatorTest`: 5/5
  - `RecoveryManagerTest`: 10/10 (approval + verification, duplicate blocking while pending, denial/cancel/launch-failure rollback, post-approval delete failure rollback, metadata insert/update failure & vault checksum mismatch preserving the only valid copy, and process-interruption reconciliation)
  - `ScreenUnderstandingTest`: 4/4
  - `AssistantStoragePathsTest`: 2/2
  - `ModelStoragePreflightManagerTest`: 7/7
  - `AssistantChatControllerTest`: 5/5
  - `CallLogModelTest`: 1/1
  - `SecureTokenStoreTest`: 1/1

---

## 5. Live Emulator Validation (`emulator-5554`, Android 17 / SDK 37)

1. **Synthetic Setup**: Installed updated `app-debug.apk` (`com.zez.manager`), granted `READ_MEDIA_IMAGES` and `READ_MEDIA_VIDEO`, and seeded synthetic 1x1 PNG `/sdcard/Pictures/zez_p12_3_test.png` (`68` bytes, SHA-256 `f28d590d87d54e0644c4b4f32abd5cc6bed5962d0fdd95db93ae9848beb7f0cf`, MediaStore `_id=232`).
2. **System Consent UI**: Selected synthetic photo in Gallery and tapped **Delete** (`btn_gallery_bin`). Android system dialog `"Allow Zez to delete this photo?"` (`com.google.android.providers.media.module`) appeared (`p12_3_consent_dialog.png`).
3. **Denial Test**: Tapped **Deny** → `/sdcard/Pictures/zez_p12_3_test.png` (`68` bytes) remained intact, and no staged vault copy or metadata entry was retained.
4. **Approval, Verification & Restore**:
   - Re-triggered Delete and tapped **Allow** on the system dialog.
   - Verified `/sdcard/Pictures/zez_p12_3_test.png` and MediaStore row `_id=232` were deleted (`MEDIASTORE_ROW_GONE`).
   - Verified `trash_1dd6ad39-aa17-4d44-b204-96aa07ff2ba3_zez_p12_3_test.png` (`68` bytes) appeared in `RecentlyDeletedActivity`.
   - Tapped **RESTORE** → `"Original Location Unavailable"` → **CHOOSE FOLDER** → SAF `Download/zez_p12_3_restore` → **USE THIS FOLDER** → **ALLOW**.
   - Verified `/sdcard/Download/zez_p12_3_restore/zez_p12_3_test.png` (`68` bytes) with exact matching SHA-256 `f28d590d87d54e0644c4b4f32abd5cc6bed5962d0fdd95db93ae9848beb7f0cf`.
5. **Cleanup**: Removed all synthetic test files, screenshots, XML dumps, and test vault entries from `emulator-5554` and rescanned `external_primary`.

---

## 6. Regression, Boundaries & Remaining Limitations

- **Boundaries Preserved**: `QuackyAndroid/` and `Zez-Backend/` remain untouched; no APK published, no deployment, no commit or push performed.
- **Live Limitations**: Live emulator validation covered Android 17 (API 37, `MediaStore.createDeleteRequest()`). Android 10 (API 29 `RecoverableSecurityException`) and Android 9 (API 28) were not tested on separate API-level emulators (covered by code inspection and unit tests).

### Git Status Summary
- **Before**: `main` at `9413d46`, clean of source changes (only untracked `QuackyAndroid/phase-ui-2k-regression-evidence/*.png` and `docs/PHASE_12_2_LIVE_SAF_MEDIASTORE_VALIDATION_REPORT.md`).
- **After**: 9 modified files strictly under `Zez/app/src/` (`MainActivity.java`, `AndroidRecoveryStorageBridge.java`, `JsonFileTrashRepository.java`, `RecoveryManager.java`, `RecoveryState.java`, `RecoveryStorageBridge.java`, `GalleryViewController.java`, `RecentlyDeletedActivity.java`, `RecoveryManagerTest.java`) plus `docs/PHASE_12_3_MEDIASTORE_CONSENT_VALIDATION_REPORT.md`.

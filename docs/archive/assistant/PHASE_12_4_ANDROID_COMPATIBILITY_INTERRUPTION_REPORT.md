# ZEZ Phase 12.4 — Android Compatibility & Interrupted-Recovery Validation Report

## 1. Completion Gate

**`PARTIAL — SOME API LEVELS OR INTERRUPTION CASES UNTESTED`**

- **Live Android 17 (API 37) `MediaStore.createDeleteRequest()` & Process-Death Interruption**: **PASS**
- **Live Activity Recreation (`always_finish_activities=1`) During Pending Consent**: **PASS**
- **Unit-Test Transaction, Interruption, Stale/Replay & Orphaned-Temp Regression Suite**: **PASS (54/54 tests, 11/11 in `RecoveryManagerTest`)**
- **Live Android 10 (API 29) `RecoverableSecurityException` Validation**: **`NOT TESTED`** (no API 29 emulator/device available)
- **Live Android 8–9 (API 26–28) Direct MediaStore Deletion Validation**: **`NOT TESTED`** (no API 26–28 emulator/device available)

---

## 2. Baseline & Environment

- **Git Branch**: `main`
- **HEAD Commit**: `9413d46 fix(recovery): harden Android storage operations`
- **Available Devices / AVDs**:
  - `emulator-5554` (`sdk_gphone64_x86_64`, Android `17`, SDK `37`)
  - Local AVDs `Pixel_6` and `Pixel_8` (both `system-images\android-37.0\google_apis\x86_64\`)
- **Installed Package**: `com.zez.manager`, `versionCode=16`, `versionName=1.0.15`, `minSdk=26`, `targetSdk=34`

---

## 3. Scenario Matrix (PASS / FAIL / NOT TESTED)

| Scenario | Evidence Type | Result | Notes |
|---|---|---|---|
| **Android 10 (API 29) live `RecoverableSecurityException` consent** | Live device/emulator | **`NOT TESTED`** | Only API 37 AVDs/emulator available; code path verified by inspection (`AndroidRecoveryStorageBridge.buildMediaStoreDeleteIntentSender`). |
| **Android 8–9 (API 26–28) live direct MediaStore deletion** | Live device/emulator | **`NOT TESTED`** | Only API 37 AVDs/emulator available; code path verified by inspection (`ContentResolver.delete` with `WRITE_EXTERNAL_STORAGE`). |
| **Boundary 1: Interrupt after vault `.tmp` copy, before metadata save** | Unit test (`RecoveryManagerTest`) | **PASS** | `staleOrReplayedConsentAndOrphanedTempCopySafety()` confirms orphaned `trash_orphan.tmp` never surfaces in `listActiveTrashItems()`; original preserved. |
| **Boundary 2: Interrupt after `PENDING_SOURCE_DELETION` saved, before consent launch** | Unit test (`RecoveryManagerTest`) | **PASS** | `processInterruptionReconciliationPromotesOrRollsBackSafely()` verifies `reconcilePendingOperations()` rolls back staged vault copy & pending record when source still exists. |
| **Boundary 3: Live `am force-stop` while Android consent dialog is pending** | **Real process-death test** (`emulator-5554`, API 37) | **PASS** | Pre-kill: `PermissionActivity` open, `zez_p12_4_int.png` (`68` B) intact, `recently_deleted_meta.json` had `state: "PENDING_SOURCE_DELETION"`, vault copy `trash_3be82ba0-979b-419a-8017-9d0cb6036179_zez_p12_4_int.png` (`68` B). After `am force-stop com.zez.manager`, relaunch, and opening `RecentlyDeletedActivity`: vault empty, metadata `[]`, original `/sdcard/Pictures/zez_p12_4_int.png` (`68` B, SHA-256 `f28d590d87d54e0644c4b4f32abd5cc6bed5962d0fdd95db93ae9848beb7f0cf`) intact. |
| **Boundary 4 & 5: Interrupt after source deletion, before final metadata `IN_VAULT` transition** | Unit test (`RecoveryManagerTest`) | **PASS** | `processInterruptionReconciliationPromotesOrRollsBackSafely()` + `metadataFailureAndVaultChecksumMismatchPreserveOnlyValidCopy()` verify `reconcilePendingOperations()` promotes to `IN_VAULT` when source is gone and vault SHA-256 matches, and `updateState` failure never deletes the only remaining vault copy. |
| **Boundary 6: Interrupt after `IN_VAULT` transition, before UI refresh** | Live (`emulator-5554`) + Phase 12.1 | **PASS** | Persisted `IN_VAULT` in `recently_deleted_meta.json` survives `am force-stop`; MediaStore no longer lists deleted item on relaunch. |
| **Activity recreation while Android consent is pending** | **Real Android system UI test** (`emulator-5554`, `always_finish_activities=1`) | **PASS** | `MainActivity` destroyed while `PermissionActivity` was in foreground; tapped **Allow**; `MainActivity` recreated from `savedInstanceState`, restored `pendingMediaDeleteItemIds`, verified `/sdcard/Pictures/zez_p12_4_int.png` deleted, and promoted `trash_b4b86e14-1547-42a2-956c-4cb11592181e_zez_p12_4_int.png` (`68` B, SHA-256 `f28d590d87d54e0644c4b4f32abd5cc6bed5962d0fdd95db93ae9848beb7f0cf`) to `IN_VAULT`. Reset `always_finish_activities=0`. |
| **Duplicate submission, stale consent ID & replay protection** | Unit test (`RecoveryManagerTest`) + Code audit | **PASS** | `GalleryViewController.isMoveToTrashInProgress` blocks duplicate taps; `RecoveryManager` returns `DUPLICATE_BLOCKED` on concurrent pending or replayed `IN_VAULT` IDs and `SOURCE_NOT_FOUND` on stale/unknown IDs. |

---

## 4. Regression Tests & Debug Build

Executed in `Zez/`:
1. `.\gradlew.bat testDebugUnitTest --tests "com.zez.manager.assistant.recovery.RecoveryManagerTest" --no-daemon` → **Exit code `0`** (**11/11** passed)
2. `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` → **Exit code `0`** (`BUILD SUCCESSFUL in 18s`)
3. **Full `testDebugUnitTest` Breakdown (54 tests, 0 failures, 0 errors, 0 skipped)**:
   - `AppCallDetectorTest`: 3/3
   - `ActionExecutionTest`: 6/6
   - `AssistantModuleTest`: 1/1
   - `AssistantHistoryStoreTest`: 3/3
   - `AssistantOrchestratorTest`: 5/5
   - `StructuredResponseValidatorTest`: 5/5
   - `RecoveryManagerTest`: 11/11 (added `staleOrReplayedConsentAndOrphanedTempCopySafety()`)
   - `ScreenUnderstandingTest`: 4/4
   - `AssistantStoragePathsTest`: 2/2
   - `ModelStoragePreflightManagerTest`: 7/7
   - `AssistantChatControllerTest`: 5/5
   - `CallLogModelTest`: 1/1
   - `SecureTokenStoreTest`: 1/1

---

## 5. Files Changed, Boundaries & Cleanup

- **Files Changed (strictly within `Zez/`)**:
  - Phase 12.3 production files: `MainActivity.java`, `AndroidRecoveryStorageBridge.java`, `JsonFileTrashRepository.java`, `RecoveryManager.java`, `RecoveryState.java`, `RecoveryStorageBridge.java`, `GalleryViewController.java`, `RecentlyDeletedActivity.java`.
  - Phase 12.4 test addition: `Zez/app/src/test/java/com/zez/manager/assistant/recovery/RecoveryManagerTest.java` (added `staleOrReplayedConsentAndOrphanedTempCopySafety()`).
- **Boundaries Preserved**: `QuackyAndroid/` and `Zez-Backend/` remain untouched; no deployment, APK publication, commit, or push occurred.
- **Synthetic Artifact Cleanup Confirmed**: Removed `/sdcard/Pictures/zez_p12_4_*.png`, `/sdcard/ui_*.xml`, `files/assistant/recently_deleted/*`, and `files/assistant/recently_deleted_meta.json*` on `emulator-5554`, and rescanned `external_primary`. No user-owned media was used or modified.
- **Git Status**: Branch `main`, HEAD `9413d46`, 9 modified files under `Zez/app/src/` plus untracked Phase 12.2/12.3/12.4 reports under `docs/` and pre-existing untracked `QuackyAndroid/phase-ui-2k-regression-evidence/*.png`.

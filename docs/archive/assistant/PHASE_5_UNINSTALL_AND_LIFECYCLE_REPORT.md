# ZEZ Phase 5 — App Lifecycle, Automatic Uninstall Cleanup & Data-Safety Verification Report

**Workspace:** `D:\Call Log Mannager`  
**Target Application:** Zez (`Zez/` — `com.zez.manager`)  
**Branch:** `main`  
**Baseline Commit:** `3f9c448`  
**Isolation Guarantee:** `QuackyAndroid/` (`com.zez.app`) was not modified, moved, built, or touched.

---

## 1. Storage Ownership Table

All assistant-owned resources are confined to ZEZ-owned application-private storage (or app-specific external storage for large model packages), managed via `AssistantStoragePaths.java`.

| Resource | Exact Directory / File | Owner | Purpose | Uninstall Behavior |
| :--- | :--- | :--- | :--- | :--- |
| AI model files | `files/assistant/models/` | ZEZ App (internal) | Verified local AI/STT/wake-word models | Automatically deleted by Android |
| Large model packages (optional) | `getExternalFilesDir("assistant_models")` | ZEZ App (app-specific external) | Large model binaries if internal storage is tight | Automatically deleted by Android |
| Downloaded / staging packages | `files/assistant/downloads_tmp/` | ZEZ App (internal) | Temporary archives & extraction staging | Automatically deleted by Android |
| Model runtime data | `files/assistant/runtime/` | ZEZ App (internal) | Runtime state & tokenizers | Automatically deleted by Android |
| Native runtime libraries | Packaged in APK (`jniLibs` / AAR) | ZEZ App (APK) | Future native inference (no companion app) | Automatically deleted by Android |
| Conversation database | `databases/zez_assistant_history.db` | ZEZ App (internal) | 30-day local conversation & message history | Automatically deleted by Android |
| Indexes and caches | `cache/assistant/` | ZEZ App (internal) | Temporary indexes & disposable cache | Automatically deleted by OS / uninstall |
| Assistant settings | `shared_prefs/assistant_prefs.xml` | ZEZ App (internal) | Assistant preferences & opt-in flags | Automatically deleted by Android |
| Assistant logs | `files/assistant/logs/` | ZEZ App (internal) | Redacted diagnostic logs (no PII/transcripts) | Automatically deleted by Android |

---

## 2. Exact Assistant Storage Directories

Defined in `Zez/app/src/main/java/com/zez/manager/assistant/storage/AssistantStoragePaths.java`:
- `getAssistantRootDir(context)` -> `context.getFilesDir()/assistant`
- `getModelsDir(context)` -> `context.getFilesDir()/assistant/models`
- `getTempDownloadsDir(context)` -> `context.getFilesDir()/assistant/downloads_tmp`
- `getRuntimeDataDir(context)` -> `context.getFilesDir()/assistant/runtime`
- `getLogsDir(context)` -> `context.getFilesDir()/assistant/logs`
- `getAssistantCacheDir(context)` -> `context.getCacheDir()/assistant`
- `getAppSpecificExternalModelsDir(context)` -> `context.getExternalFilesDir("assistant_models")`

No shared public folders (`Downloads`, `Documents`, `Music`, `Pictures`) or companion runtime apps are used for assistant storage.

---

## 3. Automatic Android Uninstall Behavior

- ZEZ relies exclusively on Android's normal package-sandbox uninstall cleanup (no `onUninstall()` callback, no uninstall-time cleanup service, no shared-storage deletion).
- When `com.zez.manager` is uninstalled, Android removes internal `/data/data/com.zez.manager/` (files, databases, shared_prefs, cache) and app-specific external `/sdcard/Android/data/com.zez.manager/`.

---

## 4. Backup and Restore Configuration

- `Zez/app/src/main/AndroidManifest.xml` already sets `android:allowBackup="false"`, disabling cloud Auto Backup on Android 6+.
- Added `android:dataExtractionRules="@xml/assistant_data_extraction_rules"` pointing to `Zez/app/src/main/res/xml/assistant_data_extraction_rules.xml`:
  - `<cloud-backup>` preserves `allowBackup="false"` by excluding all domains (`root`, `file`, `database`, `sharedpref`, `external`).
  - `<device-transfer>` explicitly excludes `file:assistant`, `database:zez_assistant_history.db` (plus `-journal`, `-wal`, `-shm`), `sharedpref:assistant_prefs.xml`, and `external:assistant_models` from Android 12+ Device-to-Device (D2D) transfers.
- Existing ZEZ backup behavior for unrelated features is unchanged.

---

## 5. Upgrade Behavior

- Verified via `adb -s emulator-5554 install -r Zez/app/build/outputs/apk/debug/app-debug.apk`:
  - In-place upgrade succeeded (`Success`).
  - Existing `databases/zez_assistant_history.db` and `files/assistant/models/dummy_model.gguf` were preserved across the upgrade.

---

## 6. Interrupted-Operation Behavior

- `AssistantStoragePaths.cleanupIncompleteTempFiles(File tempDir)` cleans only `files/assistant/downloads_tmp/` staging files/directories and never touches `files/assistant/models/` or user files.
- Verified in `AssistantStoragePathsTest`.
- Phase 4 audit fix: Replaced `catch (Throwable t)` with `catch (Exception e)` in `AssistantModule.java`, `AssistantHistoryStore.java`, and `SqliteAssistantHistoryBackend.java` so fatal VM `Error`s (`OutOfMemoryError`, `VirtualMachineError`) are never silently swallowed.

---

## 7. Uninstall Test Procedure & Actual Results (`emulator-5554`)

1. **Install debug APK & launch:** `adb install app-debug.apk` -> `Success`; `am start -n com.zez.manager/.MainActivity` -> PID `6448`; `logcat` confirmed `ZezAssistantModule: Assistant foundation initialized cleanly`.
2. **Create disposable test artifacts:** Created `files/assistant/models/dummy_model.gguf`, `files/assistant/downloads_tmp/partial.part`, `files/assistant/runtime/runtime.bin`, `files/assistant/logs/asst.log`, `cache/assistant/idx.cache`, `shared_prefs/assistant_prefs.xml`, `/sdcard/Android/data/com.zez.manager/files/assistant_models/dummy_ext_model.gguf`, and observed `databases/zez_assistant_history.db` (36864 bytes). Created shared user file `/sdcard/Download/zez_phase5_shared_user_file.txt` (`user-owned`).
3. **In-place upgrade (`install -r`):** `Success`; dummy model and `zez_assistant_history.db` remained intact.
4. **Uninstall (`adb uninstall com.zez.manager`):** `Success`.
5. **Post-uninstall checks:**
   - `pm list packages com.zez.manager` -> empty.
   - `ls -la /sdcard/Android/data/com.zez.manager` -> `No such file or directory`.
   - `run-as com.zez.manager ls files` -> `run-as: unknown package: com.zez.manager`.
   - `/sdcard/Download/zez_phase5_shared_user_file.txt` -> intact (`11` bytes, `user-owned`). (Cleaned up test file afterward.)
6. **Fresh reinstall:** `adb install app-debug.apk` -> `Success`; `run-as com.zez.manager ls -la files/assistant` -> `No such file or directory` (no stale assistant files reused).

---

## 8. Unit Test & Build Results

Executed in `Zez/`:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```

- **Build:** `BUILD SUCCESSFUL` (exit code `0`)
- **Unit Tests (18/18 passed, 0 failed, 0 skipped):**
  - `AppCallDetectorTest`: 3 passed
  - `AssistantModuleTest`: 1 passed
  - `AssistantHistoryStoreTest`: 3 passed
  - `AssistantStoragePathsTest`: 2 passed
  - `ModelStoragePreflightManagerTest`: 7 passed
  - `CallLogModelTest`: 1 passed
  - `SecureTokenStoreTest`: 1 passed

---

## 9. Shared-Storage Exceptions (Existing ZEZ Features)

Existing ZEZ features (`ZezStorageHelper.java`, `MusicDownloadHelper.java`, `ImageEditActivity.java`, `AppUpdateHelper.java`) intentionally save user-owned media (music, edited images, PDFs, OTA APKs) to shared storage (`Music/Zez`, `Pictures`, `Downloads`) via `MediaStore` / public directories. These are preserved and never touched by assistant cleanup.

---

## 10. Known Limitations & Remaining Risks

- **Non-root internal inspection limitation:** On non-rooted Android emulators/devices, `/data/data/com.zez.manager/` cannot be directly `ls`'d after uninstall (`run-as` rejects uninstalled packages); removal was verified via package removal, `run-as` rejection, external app-dir removal, and clean fresh-reinstall state.
- **Physical device:** Uninstall test was executed on `emulator-5554` to avoid touching user data on any physical device.

---

## 11. Removal-Guide Updates

Updated `docs/ASSISTANT_REMOVAL_GUIDE.md` and `docs/ZEZ_ASSISTANT_ARCHITECTURE.md` to include `AssistantStoragePaths.java` and `res/xml/assistant_data_extraction_rules.xml`.

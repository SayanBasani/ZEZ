# ZEZ Phase 4 — Isolated Assistant Foundation, Storage Preflight & Conversation History Report

**Workspace:** `D:\Call Log Mannager`  
**Target Application:** Zez (`Zez/` — `com.zez.manager`)  
**Branch:** `main`  
**Baseline Commit:** `7e6610c`  
**Isolation Guarantee:** `QuackyAndroid/` (`com.zez.app`) was not modified, moved, built, or touched.

---

## 1. Packages & Files Created

All new production code is strictly isolated under `Zez/app/src/main/java/com/zez/manager/assistant/`:

### `com.zez.manager.assistant.config`
- `AssistantConfig.java` — Immutable configuration constants (`RETENTION_DAYS = 30`, `DEFAULT_SAFETY_RESERVE_BYTES`, database name `zez_assistant_history.db`).

### `com.zez.manager.assistant.api`
- `AssistantEntryPoint.java` — Public entry-point interface for optional future host UI integration (`isAvailable()`, `getStatusSummary()`).
- `NoOpAssistantEntryPoint.java` — Safe fallback implementation returning `isAvailable() == false`.
- `AssistantEngine.java` — Future AI engine integration interface (no model or network dependency in Phase 4).
- `AssistantModule.java` — Failure-tolerant module initializer (`init(Context)` catches `Throwable` and falls back to `NoOpAssistantEntryPoint`), exposes `getEntryPoint()`, `getHistoryStore()`, and package-private `resetForTesting()`.

### `com.zez.manager.assistant.storage`
- `ModelStoragePreflightManager.java` — Pure, testable storage preflight evaluator calculating `installedSize + tempOverheadBytes + safetyReserve` (plus download/existing-model accounting) with overflow-safe arithmetic, itemized shortage reporting, recheck/staleness support, and strict guarantees that it never deletes user files or other installed models.
- `AndroidStatFsStorageProvider.java` — `StatFs`-backed storage provider querying `context.getFilesDir()` available bytes on Android.

### `com.zez.manager.assistant.history`
- `AssistantConversation.java` — Immutable conversation metadata model (`id`, `title`, `createdAtMs`, `lastActivityAtMs`).
- `AssistantMessage.java` — Immutable message model (`id`, `conversationId`, `role`, `content`, `timestampMs`).
- `HistoryStorageBackend.java` — Persistence abstraction separating business/retention logic from Android SQLite.
- `SqliteAssistantHistoryBackend.java` — `SQLiteOpenHelper` implementation managing `zez_assistant_history.db` (completely isolated from `zez_offline_locations.db`).
- `AssistantHistoryStore.java` — Thread-safe history store enforcing conversation/message CRUD, chronological message ordering, 30-day `lastActivityAtMs` retention pruning, idempotent prune calls, and DB error isolation.

### Unit Tests Created (`Zez/app/src/test/java/com/zez/manager/assistant/`)
- `api/AssistantModuleTest.java` (1 test)
- `storage/ModelStoragePreflightManagerTest.java` (7 tests)
- `history/AssistantHistoryStoreTest.java` (3 tests)

---

## 2. Shared Files Modified

| File | Change | Reason |
| :--- | :--- | :--- |
| `Zez/app/src/main/java/com/zez/manager/ZezManagerApplication.java` | Added `com.zez.manager.assistant.api.AssistantModule.init(this);` after `LocationModule.init(this);` | Initializes the isolated assistant module at app startup with `Throwable` isolation so Zez startup never fails if the assistant is unavailable. |

No other shared application files, `AndroidManifest.xml`, `build.gradle`, layouts, or `MainActivity.java` were modified in Phase 4.

---

## 3. Initialization & Failure Isolation

- `AssistantModule.init(Context)` wraps initialization in a `try/catch (Throwable)` block.
- If `context` is `null` or initialization throws, `AssistantModule` falls back to `NoOpAssistantEntryPoint` (`isAvailable() == false`) instead of crashing `ZezManagerApplication`.
- Existing Zez packages (`music`, `alarm`, `gallery`, `location`, `controller`, `service`, `observer`, `receiver`, `util`, `theme`) do not import any `com.zez.manager.assistant.*` implementation classes.

---

## 4. Model Storage Preflight Calculation

`ModelStoragePreflightManager` evaluates storage requirements before any future model download or activation:
1. Computes total required bytes with overflow-safe addition (`installedSize + tempOverheadBytes + safetyReserve`), accounting for download size and existing installed models.
2. Compares against live available internal storage from `StorageProvider` (`AndroidStatFsStorageProvider` via `StatFs` on `context.getFilesDir()`).
3. Hard-blocks installation (`Installation blocked`) when available storage is insufficient and returns an itemized breakdown.
4. Supports re-checking (`recheck`) / staleness detection before final extraction/activation.
5. Never deletes personal files, media, vault items, or other installed models.

---

## 5. History Schema & 30-Day Retention Policy

- **Database:** `zez_assistant_history.db` via `SqliteAssistantHistoryBackend` (`SQLiteOpenHelper`), isolated from all existing Zez databases.
- **Tables:**
  - `assistant_conversations`: `id`, `title`, `created_at_ms`, `last_activity_at_ms`
  - `assistant_messages`: `id`, `conversation_id`, `role`, `content`, `timestamp_ms`
- **Retention Policy:** Conversations whose `lastActivityAtMs` is older than 30 days (`30L * 24 * 60 * 60 * 1000` ms) are automatically pruned along with their messages. Pruning is idempotent and isolates backend SQLite exceptions so failures do not crash the caller.

---

## 6. Privacy & Safety Behavior

- Strictly local-only storage; zero automatic cloud uploads or telemetry.
- Zero new Android permissions, foreground services, or boot receivers added.
- No AI model downloads, voice recognition, wake-word detection, TTS, LLM inference, accessibility actions, screen capture, calling, or messaging implemented in Phase 4.

---

## 7. Verification & Unit Test Results

Executed in `Zez/`:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```

- **Build Result:** `BUILD SUCCESSFUL` (exit code `0`)
- **Unit Test Results (from `Zez/app/build/test-results/testDebugUnitTest/*.xml`):**
  - `com.zez.manager.AppCallDetectorTest`: 3 tests, 0 failures, 0 errors, 0 skipped
  - `com.zez.manager.assistant.api.AssistantModuleTest`: 1 test, 0 failures, 0 errors, 0 skipped
  - `com.zez.manager.assistant.history.AssistantHistoryStoreTest`: 3 tests, 0 failures, 0 errors, 0 skipped
  - `com.zez.manager.assistant.storage.ModelStoragePreflightManagerTest`: 7 tests, 0 failures, 0 errors, 0 skipped
  - `com.zez.manager.CallLogModelTest`: 1 test, 0 failures, 0 errors, 0 skipped
  - `com.zez.manager.util.SecureTokenStoreTest`: 1 test, 0 failures, 0 errors, 0 skipped
  - **Total:** 16 tests run, 16 passed, 0 failed, 0 skipped.

---

## 8. Removal Requirements

Clean removal requires only:
1. Deleting `Zez/app/src/main/java/com/zez/manager/assistant/` and `Zez/app/src/test/java/com/zez/manager/assistant/`.
2. Removing the single `com.zez.manager.assistant.api.AssistantModule.init(this);` line from `Zez/app/src/main/java/com/zez/manager/ZezManagerApplication.java`.
3. Optionally deleting `zez_assistant_history.db` on-device.

See `docs/ASSISTANT_REMOVAL_GUIDE.md` for the full checklist.

---

## 9. Known Limitations & Deferred Decisions

- No local AI runtime/GGUF/ONNX engine is selected or bundled in Phase 4; `AssistantEngine` is an interface boundary only.
- Voice/wake-word/multilingual STT & TTS, Accessibility/MediaProjection context, and `RecentlyDeletedManager` remain deferred to subsequent phases per `docs/PHASE_3_ANDROID_FEASIBILITY_REPORT.md`.

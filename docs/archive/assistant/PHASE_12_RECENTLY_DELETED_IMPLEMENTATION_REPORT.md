# ZEZ Phase 12 — Recently Deleted & Safe File Recovery Report

**Workspace:** `D:\Call Log Mannager`  
**Target Application:** Zez (`Zez/` — `com.zez.manager`, `minSdk 26`, `targetSdk 34`, Java 17)  
**Branch:** `main`  
**Baseline Commit:** `4ec07cb`  
**Isolation Guarantee:** `QuackyAndroid/` (`com.zez.app`) and `Zez-Backend/` were not modified, moved, built, or touched.

---

## 1. Recovery Architecture (`com.zez.manager.assistant.recovery`)

- **`RecoveryState` & `TrashItemMetadata`:** Tracks `itemId`, `originalFileName`, `originalUriOrPath`, `vaultFilePath`, `mimeType`, `fileSizeBytes`, `deletedAtMs`, `originalLocationLabel`, `sha256Checksum`, and `state` (`IN_VAULT`, `RESTORED`, `PERMANENTLY_DELETED`, `FAILED`).
- **`TrashRepository` & `JsonFileTrashRepository`:** Stores metadata separately from binary vault files in `files/assistant/recently_deleted_meta.json`, preventing duplicate active entries and preserving metadata on failures without creating another SQLite database. **No automatic trash expiry** is enabled in Phase 12.
- **`RecoveryStorageBridge` & `AndroidRecoveryStorageBridge`:** Supports ZEZ app-private files, authorized local files, MediaStore content URIs, and SAF `DocumentFile` trees. Vault files reside in `files/assistant/recently_deleted/` (`AssistantStoragePaths.getRecentlyDeletedDir`).
- **`RecoveryManager`:**
  - **Trash:** Validates source & permissions -> computes source SHA-256 -> copies to `.tmp` -> verifies vault SHA-256 -> finalizes vault file -> saves metadata -> deletes original only after verification. On copy/checksum failure, cleans up `.tmp` only and preserves original.
  - **Restore:** Verifies vault SHA-256 -> resolves non-overwriting destination (`base_restored_N.ext` on filename collision) -> copies -> verifies restored SHA-256 -> updates state -> removes vault copy. Returns `DESTINATION_UNAVAILABLE` if destination is unreachable so UI can launch SAF `OpenDocumentTree`.
  - **Permanent Delete:** Requires `explicitUserConfirmed == true` (and `bulkReconfirmed == true` for bulk); preserves metadata if deletion fails.

---

## 2. Supported & Unsupported Recovery Cases

- **Supported:** Files explicitly moved into ZEZ's recovery vault (`files/assistant/recently_deleted/`) by ZEZ Gallery or authorized SAF/app-private operations.
- **Unsupported (Documented in UI & Docs):** Files permanently deleted by other gallery apps or Android outside ZEZ, files in other apps' private `/data/data/`, reclaimed storage, disconnected removable storage, or unauthorized cloud files.

---

## 3. Gallery UI & Assistant Integration

- **Gallery (`RecentlyDeletedActivity`, `RecentlyDeletedAdapter`, `view_gallery.xml`, `GalleryViewController`):** Added `"Recently Deleted"` chip in Gallery (`chip_recently_deleted`) and routed `openRecycleBinDialog()` to `RecentlyDeletedActivity`, supporting empty state, boundary notice, preview dialog, metadata display, single/bulk restore with SAF fallback, and confirmation-gated permanent deletion.
- **Assistant Actions (`ActionType`, `ActionRegistry`, `ActionValidator`, `ActionExecutor`, `AndroidActionPlatformBridge`):** Added `VIEW_RECENTLY_DELETED` (`LOW_IMPACT_SAFE`), `RESTORE_TRASH_ITEM`, and `PERMANENTLY_DELETE_TRASH_ITEM` (`SENSITIVE_EXPLICIT_CONFIRM`), preventing LLM-supplied arbitrary filesystem paths.

---

## 4. Unit Test & Build Results

Executed in `Zez/`:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```

- **Build Result:** `BUILD SUCCESSFUL` (exit code `0`)
- **Unit Tests (47/47 passed, 0 failed, 0 skipped):**
  - `RecoveryManagerTest`: 4 passed (trash, restore, `photo_restored_1.jpg` collision protection, failed copy/checksum mismatch partial-failure rollback, permission denial, unavailable destination, permanent delete confirmation, bulk reconfirmation, reload persistence, no automatic expiry).
  - All 43 existing ZEZ & Assistant tests passed.

---

## 5. Emulator Validation (`emulator-5554`)

- **Verified on `emulator-5554`:**
  - Opened Gallery -> tapped `Recently Deleted` chip -> verified empty state (`0 item(s) in ZEZ recovery vault`) and boundary notice.
  - Created synthetic test item (`synthetic_sample.txt`, 41 B) -> verified metadata card (`text/plain · 41 B`, `ZEZ Debug Sandbox`, `RESTORE`, `DELETE`).
  - Tapped `RESTORE` -> verified `files/debug_synthetic_src/synthetic_sample.txt` (41 B) restored and vault copy removed.
  - Created 2nd synthetic item -> tapped `DELETE` -> verified `"Delete Permanently? ... This action cannot be undone."` dialog.
- **Unverified on-device:** Live SAF `OpenDocumentTree` destination picker on unavailable external storage, live MediaStore photo delete/restore across Android 13+ scoped storage, and live Assistant voice/text trigger for `VIEW_RECENTLY_DELETED` (tested in unit tests).

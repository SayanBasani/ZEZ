# ZEZ Assistant Removal Guide

**Target Application:** Zez (`Zez/` — `com.zez.manager`)  
**Status:** Updated for Phase 4 isolated foundation (must be tested on a disposable project copy when removing).

---

## 1. Assistant-Owned Component Inventory

All future ZEZ Assistant code must be strictly confined to these assistant-owned boundaries so removal is mechanical and isolated:

| # | Category | Assistant-Owned Targets | Shared File Edits Required? |
| :-: | :--- | :--- | :--- |
| 1 | **Source Packages** | `Zez/app/src/main/java/com/zez/manager/assistant/**` (`api/`, `config/`, `storage/`, `history/`) | Delete directory; remove single `AssistantModule.init(this)` call in `ZezManagerApplication.java`. |
| 2 | **Gradle Dependencies** | Marked `// BEGIN ZEZ ASSISTANT` … `// END ZEZ ASSISTANT` block in `Zez/app/build.gradle` (none added in Phase 4) | Remove only that marked dependency block if added in later phases. |
| 3 | **Resources** | `res/layout/assistant_*.xml`, `res/drawable/ic_assistant_*`, `res/xml/assistant_*.xml`, `res/values/assistant_strings.xml` (none added in Phase 4) | Delete assistant-prefixed files only. |
| 4 | **Services** | `AssistantWakeWordService`, `AssistantAccessibilityService` (none added in Phase 4) | Remove `<service>` entries inside marked `AndroidManifest.xml` block. |
| 5 | **Receivers** | `AssistantBootReceiver` (none added in Phase 4) | Remove `<receiver>` entry inside marked `AndroidManifest.xml` block. |
| 6 | **Permissions** | `RECORD_AUDIO`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_MEDIA_PROJECTION` (if screen capture enabled), `BIND_ACCESSIBILITY_SERVICE`, `CALL_PHONE` (optional; `ACTION_DIAL` needs none) (currently **not** present in `Zez/app/src/main/AndroidManifest.xml`) | Remove only assistant-added `<uses-permission>` lines; keep all existing Zez permissions (`READ_CALL_LOG`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, etc.). |
| 7 | **Manifest Declarations** | `android:dataExtractionRules="@xml/assistant_data_extraction_rules"` in `Zez/app/src/main/AndroidManifest.xml` (and `res/xml/assistant_data_extraction_rules.xml`) | Remove `android:dataExtractionRules` attribute and delete `res/xml/assistant_data_extraction_rules.xml` (`android:allowBackup="false"` remains intact). |
| 8 | **Database / Storage** | Local `zez_assistant_history.db` (created by `SqliteAssistantHistoryBackend`), `files/assistant/`, `cache/assistant/`, `getExternalFilesDir("assistant_models")` | Uninstalled automatically with app or cleared via `context.deleteDatabase("zez_assistant_history.db")`. |
| 9 | **Navigation & Init Entries** | Single `com.zez.manager.assistant.api.AssistantModule.init(this);` hook in `ZezManagerApplication.java` (no `MainActivity.java` UI hook in Phase 4) | Remove single hook (or bind `NoOpAssistantEntryPoint`). |
| 10 | **Settings** | `assistant_prefs` (`SharedPreferences`) & assistant settings fragment/dialog | Delete assistant settings class/layout; leave `Zez` settings intact. |
| 11 | **Model Files** | Downloaded GGUF/ONNX/wake-word binaries in `context.getFilesDir()/assistant_models/` | Never bundled in APK; removed on uninstall or directory delete. |
| 12 | **Background Jobs** | `AssistantHistoryCleanupWorker` (`WorkManager` unique tag `assistant_cleanup`) | Cancel unique work tag and delete worker class. |
| 13 | **Notification Channels** | `assistant_wakeword`, `assistant_downloads` | Delete channel registration inside `assistant/` package. |
| 14 | **Tests** | `Zez/app/src/test/java/com/zez/manager/assistant/**` | Delete directory. |
| 15 | **Documentation** | `docs/ZEZ_ASSISTANT_ARCHITECTURE.md`, `docs/ASSISTANT_REMOVAL_GUIDE.md` | Delete or archive docs. |

---

## 2. Protected ZEZ Systems (Must Remain Untouched)

Removing the assistant **must not** modify or weaken:
- `com.zez.manager.music.*` (YMusic player & `MusicPlayerService`)
- `com.zez.manager.alarm.*` (`AlarmRingingService`, `AlarmReceiver`, `AlarmFiringActivity`)
- `com.zez.manager.gallery.*` (`ImageViewerActivity`, `ImageEditActivity`, `PdfGeneratorActivity`, `AlbumDetailActivity`)
- `com.zez.manager.location.*`
- `com.zez.manager.service.*`, `receiver.*`, `observer.*` (`NotificationCaptureService`, `BootReceiver`, `CallStateReceiver`)
- `com.zez.manager.controller.*`, `adapter.*`, `model.*`, `theme.*`, `util.*`
- `Zez-Backend/` APIs, sync, and existing notifications.

---

## 3. Removal Verification Checklist

1. Create a disposable copy of `Zez/`.
2. Delete all assistant-owned packages, resources, tests, and marked `AndroidManifest.xml` / `build.gradle` / `MainActivity.java` hooks.
3. Run `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` and verify 0 compilation/resource errors.
4. Install on an emulator/device and verify YMusic playback, Alarms, Gallery, Call-Log sync, Settings, and existing notifications all operate normally.

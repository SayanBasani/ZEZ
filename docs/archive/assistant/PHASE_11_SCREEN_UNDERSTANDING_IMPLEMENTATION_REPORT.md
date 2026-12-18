# ZEZ Phase 11 — Consent-Based Screen Understanding & Accessibility Foundation Report

**Workspace:** `D:\Call Log Mannager`  
**Target Application:** Zez (`Zez/` — `com.zez.manager`, `minSdk 26`, `targetSdk 34`, Java 17)  
**Branch:** `main`  
**Baseline Commit:** `22cd0c6`  
**Isolation Guarantee:** `QuackyAndroid/` (`com.zez.app`) was not modified, moved, built, or touched. Zero backend, signing, or model/runtime changes were introduced.

---

## 1. Architecture & Files Created / Modified

- **Privacy Layer (`com.zez.manager.assistant.privacy`):**
  - `ScreenPrivacyFilter.java` — Fail-closed filter excluding `isPassword`, `isSensitiveInput`, OTP/PIN/CVV/card/token keywords, `FLAG_SECURE` / protected windows, and `com.android.systemui` / `com.android.keyguard` notification content.
  - `ScreenContextSession.java` — Ephemeral in-memory-only container with 60s TTL and explicit `dispose()` wiping text references (never stored in SQLite or shared storage).
- **Screen Capture Layer (`com.zez.manager.assistant.screen`):**
  - `ScreenCaptureState.java`, `ScreenCaptureResult.java`, `ScreenCaptureBridge.java`, `ScreenCaptureCoordinator.java` — State machine enforcing explicit consent, duplicate-request blocking, `onStop()` revocation handling, and lifecycle disposal.
  - `AndroidScreenCaptureBridge.java` & `AssistantScreenCaptureService.java` — Android 14+ compliant `mediaProjection` foreground service (`FOREGROUND_SERVICE_MEDIA_PROJECTION`) that captures at most one in-memory frame on consent, discards raw frame bytes without writing to disk, registers `MediaProjection.Callback.onStop()`, and immediately stops itself.
- **Optional Accessibility Interface (`com.zez.manager.assistant.accessibility`):**
  - `AccessibilityState.java`, `ScreenNodeInfo.java`, `AccessibilityContextProvider.java`, `DefaultAccessibilityContextProvider.java` — Inspects `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` without programmatic enablement and opens `Settings.ACTION_ACCESSIBILITY_SETTINGS` only on user request. No background `AccessibilityService` is declared in this phase.
- **UI & Wiring:**
  - Updated `AndroidManifest.xml`, `AssistantModule.java`, `AssistantOrchestrator.java`, `AssistantChatController.java`, `AssistantActivity.java`, `activity_assistant.xml`.
  - Added debug-only (`ApplicationInfo.FLAG_DEBUGGABLE`) synthetic confirmation test trigger on title long-press, routing through the real `ActionConfirmationManager`.

---

## 2. Permission & Privacy Behavior

- Added `android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION` and non-exported `AssistantScreenCaptureService` (`android:foregroundServiceType="mediaProjection"`).
- Capture never starts without explicit user dialog consent + Android system `MediaProjectionManager.createScreenCaptureIntent()` approval.
- No screenshots are saved to disk, no screen content is logged or uploaded, and no `RECORD_AUDIO` or `BIND_ACCESSIBILITY_SERVICE` permissions were added.

---

## 3. Unit Test & Build Results

Executed in `Zez/`:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```

- **Build Result:** `BUILD SUCCESSFUL` (exit code `0`)
- **Unit Tests (43/43 passed, 0 failed, 0 skipped):**
  - `ScreenUnderstandingTest`: 4 passed *(uses `FakeScreenCaptureBridge`; real MediaProjection requires device/emulator)*
  - `AssistantChatControllerTest`: 5 passed *(includes synthetic confirmation card verification)*
  - `ActionExecutionTest`: 6 passed
  - `AssistantOrchestratorTest`: 5 passed
  - `StructuredResponseValidatorTest`: 5 passed
  - `ModelStoragePreflightManagerTest`: 7 passed
  - `AssistantHistoryStoreTest`: 3 passed
  - `AssistantStoragePathsTest`: 2 passed
  - `AssistantModuleTest`: 1 passed
  - Existing ZEZ tests (`AppCallDetectorTest`: 3, `CallLogModelTest`: 1, `SecureTokenStoreTest`: 1): 5 passed.

---

## 4. Emulator Validation & Visual Evidence (`emulator-5554`)

- **Verified on `emulator-5554`:**
  - **Phase 10 Synthetic Confirmation Card:** Long-pressing `ZEZ Assistant` (debug-only) rendered `SENSITIVE_EXPLICIT_CONFIRM · ZEZ_NAVIGATE` (`Target: Alarms (Debug Synthetic Test)`), `CANCEL`, and `CONFIRM`; tapping `CONFIRM` executed `AssistantOrchestrator.confirmAndExecuteAction(...)` and navigated cleanly to `Alarms`.
  - **Screen Understanding Strip & Consent Dialog:** Tapping `SCREEN` opened the explanation dialog showing `Optional Accessibility status: DISABLED`, `CONTINUE`, `CANCEL`, and `ACCESSIBILITY SETTINGS`.
  - **System MediaProjection Dialog & Denial:** Tapping `CONTINUE` launched Android's `"Share your screen with Zez?"` dialog; cancelling transitioned cleanly to `CAPTURE_DENIED · Screen capture permission was denied.`
- **Unverified on-device:** Live approved single-frame `MediaProjection` capture completion (`CAPTURE_COMPLETED`), live `MediaProjection.Callback.onStop()` revocation, and live Accessibility Settings toggle flow (screen capture consent was denied in the emulator check above; state transitions are verified in `ScreenUnderstandingTest`).

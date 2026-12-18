# ZEZ Phase 13 — Offline Voice Input Foundation Report

## 1. Completion Gate

**`PARTIAL — VOICE FOUNDATION IMPLEMENTED, REAL ASR NOT VERIFIED`**

- Modular push-to-talk voice pipeline (`AssistantAudioRecorder`, `AndroidAudioRecorder`, `AssistantSpeechRecognizer`, `UnavailableOfflineSpeechRecognizer`, `AssistantRecordingController`, `SpeechRecognitionResult`, `SpeechRecognitionState`) is implemented, unit-tested, and live-verified on `emulator-5554` (UI, runtime `RECORD_AUDIO` permission, `AudioRecord` capture, Cancel, Stop, Silence/No-Speech, and cleanup).
- Real offline transcription is **not yet verified** because no offline ASR model or `sherpa-onnx` AAR was downloaded or bundled (per Phase 13 policy). `UnavailableOfflineSpeechRecognizer` honestly reports `MODEL_UNAVAILABLE` without cloud fallback.

---

## 2. Architecture & Data Flow

1. **Package `com.zez.manager.assistant.voice` (decoupled from `AssistantOrchestrator`)**:
   - `AssistantAudioRecorder` / `AndroidAudioRecorder`: Foreground-only 16 kHz mono 16-bit PCM capture via `AudioRecord`, requesting transient `AudioFocusRequest` (`AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE` on API 26+) and releasing `AudioRecord` + audio focus in `finally`. Caps buffer duration by `DeviceProfile` (`30s` on `LOW_4GB`, `60s` on `ENTRY_6GB`/`MID_8GB`).
   - `AssistantSpeechRecognizer` / `UnavailableOfflineSpeechRecognizer`: Offline ASR boundary supporting `ENGLISH`, `HINDI`, and `BENGALI` (`supportsAutoLanguageDetection() == false`).
   - `AssistantRecordingController`: State machine (`IDLE -> RECORDING -> PROCESSING -> SUCCESS / NO_SPEECH / ERROR`), duplicate-session prevention, incompatible-operation guard (chat/screen capture busy), RMS silence detection (`NO_SPEECH`), immediate zeroing of raw PCM buffers after transcription, and cancellation preserving typed drafts.
2. **Push-to-Talk UI (`AssistantActivity.java`, `activity_assistant.xml`)**:
   - Enabled `btn_assistant_mic` (`Mic` / `Stop`), added `layout_voice_bar` (`tv_voice_status`, `btn_voice_lang` cycling `EN` / `HI` / `BN`, `btn_voice_cancel`), and `insertRecognizedTextForReview()` which populates `et_assistant_input` **without auto-submitting** so the user can review/edit and explicitly tap `Send`.

---

## 3. Runtime, Licensing & Model Policy Verification

- **Selected Runtime (`sherpa-onnx`, `k2-fsa/sherpa-onnx`)**:
  - **License**: Apache-2.0 (model licenses vary per model card).
  - **ABI / API Compatibility**: `arm64-v8a`, `armeabi-v7a`, `x86_64`, `minSdk 21+` (compatible with ZEZ `minSdk 26`, `targetSdk 34`, Java 17).
  - **Integration Status / Blocker**: `Zez/settings.gradle` configures only `google()` and `mavenCentral()` (no `sherpa-onnx` AAR or offline ASR model files are present, and downloading models/dependencies is prohibited in Phase 13). Therefore, the tested `AssistantSpeechRecognizer` interface and `UnavailableOfflineSpeechRecognizer` are wired, with **zero** cloud fallback (`SpeechRecognizer` is not used) and **zero** fake transcription.
  - **Estimated Model Requirements (from Phase 7)**:
    - Storage: ~50–90 MB (INT8 Zipformer/CTC) or ~75–145 MB (Whisper `tiny`/`base` ONNX).
    - RAM & Device Profiles: ~150–400 MB runtime RAM; sequential ASR → LLM execution required on `LOW_4GB` and `ENTRY_6GB`, concurrent feasible on `MID_8GB`.

---

## 4. Permissions & Lifecycle Behavior

- Declared `<uses-permission android:name="android.permission.RECORD_AUDIO" />` in `AndroidManifest.xml` (no `FOREGROUND_SERVICE_MICROPHONE`, no background/wake-word service).
- `RECORD_AUDIO` is requested via `ActivityResultContracts.RequestPermission` **only** when the user taps `Mic`.
- Handles transient denial (`ERROR · Microphone permission denied...`) and permanent denial (`showMicPermissionSettingsDialog()` → `Settings.ACTION_APPLICATION_DETAILS_SETTINGS`).
- `AssistantActivity.onDestroy()` calls `recordingController.onDestroy()`, cancelling and releasing `AudioRecord` on exit or recreation.

---

## 5. Unit Tests & Build Results

Executed in `Zez/`:
1. `.\gradlew.bat testDebugUnitTest --tests "com.zez.manager.assistant.voice.AssistantRecordingControllerTest" --tests "com.zez.manager.assistant.ui.AssistantChatControllerTest" --no-daemon` → **Exit code `0`**
2. `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` → **Exit code `0`** (`BUILD SUCCESSFUL in 27s`, `40 actionable tasks: 4 executed, 36 up-to-date`)
3. **Full `testDebugUnitTest` (59/59 passed, 0 failures, 0 errors, 0 skipped)**:
   - `AssistantRecordingControllerTest`: **5/5** (simulated via `FakeAudioRecorder` & `FakeSpeechRecognizer` for state transitions, duplicate blocking, cancel + draft preservation, permission denial, recorder init failure, silent audio `NO_SPEECH`, EN/HI/BN selection, `UnavailableOfflineSpeechRecognizer` `MODEL_UNAVAILABLE`, `onDestroy()` cleanup, `usedCloudFallback == false`, `uploadedAudio == false`, PCM zeroing).
   - `AssistantChatControllerTest`: **5/5**
   - All other 11 ZEZ test suites: **49/49**

---

## 6. Live Emulator Verification (`emulator-5554`, Android 17 / SDK 37)

- Installed `app-debug.apk` and opened `AssistantActivity`.
- Cycled `btn_voice_lang` (`EN` → `HI` → `BN` → `EN`).
- Tapped `MIC` → Android `"Allow Zez to record audio?"` runtime permission dialog appeared.
- Tapped **Don't allow** → `tv_voice_status` showed `ERROR · Microphone permission denied. Tap Mic again to grant access.`
- Tapped `MIC` → **While using the app** → Android green mic indicator activated; `tv_voice_status` showed `● RECORDING · Listening (EN)... Tap Stop when done.`, `CANCEL` appeared, `MIC` changed to `STOP`.
- Tapped `CANCEL` → transitioned to `IDLE · Recording cancelled; existing text preserved.`
- Tapped `MIC` → `STOP` → transitioned cleanly to `NO_SPEECH · No speech detected. Try speaking closer to the mic.`

---

## 7. Files Changed, Git Status & Boundaries

- **Modified**: `Zez/app/src/main/AndroidManifest.xml`, `Zez/app/src/main/res/layout/activity_assistant.xml`, `Zez/app/src/main/java/com/zez/manager/assistant/ui/AssistantActivity.java`
- **Added**: `SpeechRecognitionState.java`, `SpeechRecognitionResult.java`, `AssistantAudioRecorder.java`, `AndroidAudioRecorder.java`, `AssistantSpeechRecognizer.java`, `UnavailableOfflineSpeechRecognizer.java`, `AssistantRecordingController.java`, `AssistantRecordingControllerTest.java`
- **Git**: Branch `main`, HEAD `9413d46`. `QuackyAndroid/`, `Zez-Backend/`, `MusicPlayerService`, `AlarmRingingService`, and existing text chat/action flows remain untouched and unaffected. No model downloads, cloud calls, audio uploads, commits, or pushes occurred.

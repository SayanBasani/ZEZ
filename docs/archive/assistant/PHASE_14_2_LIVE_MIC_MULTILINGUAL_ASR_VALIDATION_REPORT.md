# ZEZ Phase 14.2 — Live Microphone, Multilingual ASR & Performance Validation Report

## 1. Completion Gate

**`PARTIAL — LIVE ASR WORKS, MULTILINGUAL OR DEVICE VALIDATION INCOMPLETE`**

- **Live `AudioRecord` + Lifecycle + Background `onStop()` Fix**: **PASS** on `emulator-5554` (Android 17 / SDK 37).
- **Real `sherpa-onnx` JNI English Offline Inference + Latency/RSS Measurement**: **PASS** on `emulator-5554` using `0.wav` (`1,386 ms` init, `1,010 ms` decode for `6.625 s` audio, native release verified).
- **Live Spoken Microphone Speech (non-silent), Hindi & Bengali Speech Accuracy (WER)**: **`NOT VALIDATED`** (emulator virtual microphone has no live human speaker in this CLI environment, and no native Hindi/Bengali speech recordings are present).
- **Physical 4 GB / 6 GB / 8 GB Device Profiles**: **`NOT VALIDATED`** on physical hardware.

---

## 2. Baseline & Defect Fixed

- **Git Baseline**: `main` at `9413d46 fix(recovery): harden Android storage operations`.
- **Installed Runtime & Model**: `sherpa-onnx-1.13.8.aar` + `sherpa-onnx-whisper-tiny` INT8 (`103,609,903` bytes in `files/assistant/models/asr_active/`).
- **Reliability/Privacy Defect Found & Fixed**:
  - `AssistantActivity` previously cancelled recording only in `onDestroy()`, allowing `AudioRecord` to continue if the user backgrounded ZEZ via Home (`onStop()`).
  - **Fix (`AssistantActivity.java`)**: Added `onStop()` override to immediately cancel active `RECORDING` (`recordingController.cancelRecording("Recording stopped when app moved to background.")`) and refresh UI state.

---

## 3. Live Microphone & Lifecycle Results (`emulator-5554`, Android 17 / SDK 37)

- **Live `Mic -> Stop` (Silent Emulator Mic)**: Entered `● RECORDING · Listening (EN)...`, captured PCM via `AudioRecord`, detected silence (`RMS < 120.0`), transitioned cleanly to `NO_SPEECH · No speech detected. Try speaking closer to the mic.`
- **Backgrounding (`Mic -> KEYCODE_HOME -> Resume`)**: `onStop()` immediately cancelled active `AudioRecord` without leaving background microphone capture running.
- **Permission Denial, Cancellation & Persistence (Phases 13 & 14.1)**: Verified `RECORD_AUDIO` denial (`ERROR`), `CANCEL` preserving typed input, `force-stop` + relaunch preserving `files/assistant/models/asr_active/`, and transcript insertion into `et_assistant_input` without auto-submission.
- **Limitation**: Live spoken English, Hindi, and Bengali speech via physical microphone was not tested because `emulator-5554` has no live human speaker.

---

## 4. English, Hindi & Bengali ASR & WER Results

| Language | Audio Source | Reference Transcript | Model Output | WER | Status |
|---|---|---|---|---|---|
| **English (`en`)** | `sherpa-onnx-whisper-tiny/test_wavs/0.wav` (`106,000` samples, `6.625 s`, 16 kHz mono) | *"After early nightfall, the yellow lamps would light up here and there the squalid quarter of the brothels."* (from `0.wav` speech) | `"After early nightfall, the yellow lamps would light up here and there the squalid quarter of the brothels."` | `0.00` (0/18 words; case/punctuation preserved) | **PASS** (prerecorded WAV via JNI; live spoken mic `NOT VALIDATED`) |
| **Hindi (`hi`)** | None available | — | — | — | **`NOT VALIDATED`** (no reliable native Hindi recording available) |
| **Bengali (`bn`)** | None available | — | — | — | **`NOT VALIDATED`** (no reliable native Bengali recording available) |

*(Normalization note: English comparison checked exact case and punctuation without silent normalization. Hindi/Bengali Devanagari/Bengali Unicode normalization and nukta/candrabindu/virama rules were not scored because no native HI/BN speech samples were available.)*

---

## 5. Performance & Resource Measurements (`emulator-5554`, `x86_64`)

Measured via `ZezSherpaAsr` logcat timestamps and `adb shell dumpsys meminfo com.zez.manager`:

- **Runtime Initialization + Model Load (`threads=2`, `lang=en`)**: **`1,386 ms`**
- **Decode Time (`106,000` samples / `6.625 s`)**: **`1,010 ms`** (RTF ≈ `0.152` on `x86_64` emulator)
- **Native Release (`OfflineRecognizer.release()`)**: **`24 ms`** (released immediately after turn on `LOW_4GB`)
- **Memory (`com.zez.manager`)**:
  - Pre-init baseline: `TOTAL PSS: 81,660 KB` (~79.7 MB), `TOTAL RSS: 230,476 KB` (~225.1 MB)
  - Post-decode / post-release: `TOTAL PSS: 125,564 KB` (~122.6 MB), `TOTAL RSS: 274,844 KB` (~268.4 MB) (+43.9 MB PSS delta from mapped ONNX/native `.so` pages)
- **Profile Status**: `LOW_4GB`, `ENTRY_6GB`, and `MID_8GB` thermal, battery, and ARM64 CPU/RSS behavior remain **`NOT VALIDATED`** on physical hardware.

---

## 6. Privacy & Offline Verification

- **Source & Runtime Guarantees**: `OfflineAsrSpeechRecognizer` and `SherpaOnnxAsrRuntimeBridge` use zero network APIs (`usedCloudFallback = false`, `uploadedAudio = false`), never invoke `android.speech.SpeechRecognizer`, zero out `short[]` PCM buffers in `finally`, and never auto-submit `et_assistant_input`.

---

## 7. Unit Tests, Build & Scope Confirmation

- `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` → **Exit code `0`** (`BUILD SUCCESSFUL in 28s`).
- **65/65** unit tests passed (`0` failures, `0` errors, `0` skipped):
  - `AssistantRecordingControllerTest`: **6/6** (added `repeatedSessionsAndRecognizerFailureDoNotLeakOrCrash()`)
  - `OfflineAsrSpeechRecognizerTest`: **5/5** (fake `AsrRuntimeBridge` + `SherpaOnnxAsrRuntimeBridge` boundary checks)
  - All other 12 ZEZ test suites: **54/54**
- **Files Changed in Phase 14.2**: `AssistantActivity.java` (`onStop()` background-recording fix), `SherpaOnnxAsrRuntimeBridge.java` (latency/lifecycle `Log.i` diagnostics), `AssistantRecordingControllerTest.java` (repeated-session/failure/background regression test).
- **Boundaries**: `QuackyAndroid/` and `Zez-Backend/` remain completely untouched; no deployment, APK publication, commit, or push occurred.

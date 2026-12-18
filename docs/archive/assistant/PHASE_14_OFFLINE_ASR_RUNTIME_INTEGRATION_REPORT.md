# ZEZ Phase 14 — Offline ASR Runtime Integration Report

## 1. Completion Gate

**`PARTIAL — RUNTIME INTEGRATED, MODEL OR REAL INFERENCE NOT VALIDATED`**

- The production offline ASR adapter (`OfflineAsrSpeechRecognizer`), native runtime bridge (`AsrRuntimeBridge` + `UnavailableAsrRuntimeBridge`), model catalog (`AsrModelCatalog`, `AsrModelDescriptor`), and app-private model lifecycle/integrity/preflight manager (`AsrModelManager`) are implemented, wired into `AssistantModule` and `AssistantActivity`, and verified by **63/63** unit tests (`OfflineAsrSpeechRecognizerTest` 4/4, `AssistantRecordingControllerTest` 5/5) + `assembleDebug` + `emulator-5554` launch.
- Real `sherpa-onnx` native transcription is **not yet validated** because no `sherpa-onnx` AAR/JNI binary or ASR model was downloaded or bundled in Phase 14 (per Phase 14 boundary rules).

---

## 2. Runtime, Dependency & Licensing Verification

- **Evaluated Runtime**: `k2-fsa/sherpa-onnx` Android (`OfflineRecognizer` + JNI `libsherpa-onnx-jni.so` / `libonnxruntime.so`).
- **License**: **Apache-2.0** (runtime and Android bindings; individual model licenses vary per model card).
- **Compatibility**:
  - `minSdk 21+` (compatible with ZEZ `minSdk 26`, `targetSdk 34`, Java 17).
  - ABIs: `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`.
- **Distribution & Why No Speculative Gradle Dependency Was Added**:
  - Verified that `k2-fsa/sherpa-onnx` is **not** published as an official Android AAR on `google()` or `mavenCentral()` (`Zez/settings.gradle` configures only `google()` and `mavenCentral()`). Official Android integration uses GitHub Releases AAR / `jniLibs` (`com.k2fsa.sherpa.onnx`) or JitPack (`com.github.k2-fsa.sherpa-onnx`).
  - Rather than adding an unverified Maven coordinate or downloading binaries/models in Phase 14, `AsrRuntimeBridge` isolates the JNI boundary cleanly so the verified `sherpa-onnx` AAR can be dropped into `Zez/app/libs/` in the model-delivery phase without modifying `AssistantRecordingController` or `AssistantActivity`.

---

## 3. Model Candidate Comparison (EN / HI / BN)

Verified from `k2-fsa/sherpa-onnx` pretrained Whisper model specs (`csukuangfj/sherpa-onnx-whisper-*`):

| Model Candidate | Languages | Auto Lang ID | Architecture & Format | License | Approx. Download Size | Expected Installed Size | Approx. RAM |
|---|---|---|---|---|---|---|---|
| **`sherpa-onnx-whisper-tiny-int8`** | EN, HI, BN | Yes | Whisper Tiny Encoder-Decoder (`int8` ONNX + `tokens.txt`) | MIT (Whisper) / Apache-2.0 (`sherpa-onnx`) | ~98 MB (~12 MB enc + ~86 MB dec + ~800 KB tokens) | ~105 MB | ~250 MB |
| **`sherpa-onnx-whisper-base-int8`** | EN, HI, BN | Yes | Whisper Base Encoder-Decoder (`int8` ONNX + `tokens.txt`) | MIT (Whisper) / Apache-2.0 (`sherpa-onnx`) | ~190 MB (~25 MB enc + ~165 MB dec + ~800 KB tokens) | ~205 MB | ~400 MB |

*(Accuracy note: `tiny` is faster/lighter on 4 GB devices but can confuse Indic scripts on accented or noisy speech compared to `base`.)*

---

## 4. Storage, Preflight & Device Resource Profiles

- **App-Private Storage Only (`AsrModelManager`)**:
  - Active model: `files/assistant/models/asr_active/` (via `AssistantStoragePaths.getModelsDir()`).
  - Staging/temp: `files/assistant/downloads_tmp/`. Never touches shared `Downloads` or `Pictures`.
  - **Preflight**: Uses `ModelStoragePreflightManager` (`downloadSize + expectedInstalledSize + 32 MB temp extraction + 128 MB safety margin`), transitioning to `AsrModelStatus.LOW_STORAGE` on rejection.
  - **Integrity & Safe Replacement**: `activateVerifiedModel()` verifies SHA-256 checksums of all expected model files before replacing `asr_active/`, backing up the previous valid model to `asr_previous_backup/` and rolling back on failure.
  - **Interrupted Install Recovery**: `AssistantModule.init()` calls `asrModelManager.recoverInterruptedInstallations()`, cleaning `downloads_tmp/` and restoring `asr_previous_backup/` if `asr_active/` is missing.
- **Device Profiles**:
  - **4 GB RAM / 64 GB**: `LOW_4GB` — 2 inference threads, max 30s audio buffer (~960 KB PCM16), releases native runtime after every turn (`finally { runtimeBridge.release(); }`) to avoid starving LLM memory.
  - **6 GB RAM / 64–128 GB**: `ENTRY_6GB` — 4 inference threads, max 60s audio buffer (~1.92 MB PCM16).
  - **8 GB RAM / 128 GB**: `MID_8GB` — 4 inference threads, max 60s audio buffer (~1.92 MB PCM16).
  - Real-time RTF and thermal behavior on target devices are **not promised** without on-device benchmarking with an installed model.

---

## 5. Unit Tests, Build & Emulator Verification

- **Unit Tests (Fake `AsrRuntimeBridge` — NOT real ASR inference)**:
  - `.\gradlew.bat testDebugUnitTest --tests "com.zez.manager.assistant.voice.*" --no-daemon` → **Exit code `0`** (**9/9** voice tests passed: **4/4** in `OfflineAsrSpeechRecognizerTest` + **5/5** in `AssistantRecordingControllerTest`).
  - `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` → **Exit code `0`** (`BUILD SUCCESSFUL in 32s`, **63/63** unit tests passed, `0` failures, `0` errors, `0` skipped).
- **Emulator (`emulator-5554`, Android 17 / SDK 37)**:
  - Installed `app-debug.apk`, launched `AssistantActivity`, verified `files/assistant/` has no populated model directories, and confirmed `tv_voice_status` (`IDLE · Tap Mic to speak (offline only).`) and `btn_assistant_mic` (`MIC`) render cleanly.

---

## 6. Files Changed, Git Status & Confirmations

- **Added**: `AsrModelStatus.java`, `AsrModelDescriptor.java`, `AsrModelCatalog.java`, `AsrRuntimeBridge.java`, `UnavailableAsrRuntimeBridge.java`, `AsrModelManager.java`, `OfflineAsrSpeechRecognizer.java`, `OfflineAsrSpeechRecognizerTest.java`.
- **Modified**: `AssistantModule.java`, `AssistantActivity.java`.
- **Git**: Branch `main`, HEAD `9413d46`. `QuackyAndroid/` and `Zez-Backend/` remain untouched.
- **Confirmations**: No ASR model was downloaded, no model directory was populated, no cloud speech service was used, and no commit, push, or deployment occurred.

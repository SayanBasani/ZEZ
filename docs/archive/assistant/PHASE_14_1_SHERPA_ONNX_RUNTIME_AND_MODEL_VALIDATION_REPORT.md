# ZEZ Phase 14.1 — sherpa-onnx Runtime Validation & Offline Model Installation Report

## 1. Completion Gate

**`PASS — REAL OFFLINE ASR TRANSCRIPTION VALIDATED`**

- `sherpa-onnx` v1.13.8 Android AAR (`Apache-2.0`) is integrated and verified.
- `sherpa-onnx-whisper-tiny` INT8 model files (`tiny-encoder.int8.onnx`, `tiny-decoder.int8.onnx`, `tiny-tokens.txt`) are installed in app-private storage (`files/assistant/models/asr_active/`) on `emulator-5554`.
- **Real native `sherpa-onnx` JNI `OfflineRecognizer` inference** succeeded offline on `emulator-5554` using `test_wavs/0.wav`, producing `"After early nightfall, the yellow lamps would light up here and there the squalid quarter of the brothels."` and inserting it into `et_assistant_input` without automatic submission.
- **Explicit Limitations**: Live spoken Hindi/Bengali audio and physical 4 GB / 6 GB / 8 GB device benchmarking were not performed in this phase.

---

## 2. Baseline & Official Runtime Verification

- **Git Baseline**: Branch `main`, HEAD `9413d46 fix(recovery): harden Android storage operations`.
- **Official Runtime Source**: `https://github.com/k2-fsa/sherpa-onnx/releases/tag/v1.13.8`
  - Artifact: `sherpa-onnx-1.13.8.aar`
  - Size: `50,129,134` bytes (~47.8 MiB)
  - Verified SHA-256: `633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96`
  - License: **Apache-2.0**
- **Native ABIs & Android Compatibility**:
  - Verified inside AAR `jni/`: `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64` (`libonnxruntime.so`, `libsherpa-onnx-c-api.so`, `libsherpa-onnx-cxx-api.so`, `libsherpa-onnx-jni.so`).
  - Compatible with `minSdk 26`, `targetSdk 34`, Java 17 (`kotlin-stdlib:1.9.22` added for `com.k2fsa.sherpa.onnx.*` Kotlin classes).

---

## 3. Model Candidate Comparison, Authorization & Integrity

- **Source**: `https://github.com/k2-fsa/sherpa-onnx/releases/tag/asr-models`
  - `sherpa-onnx-whisper-tiny.tar.bz2`: `116,204,861` bytes (~110.8 MiB) — **User-approved** for emulator validation.
  - `sherpa-onnx-whisper-base.tar.bz2`: `207,557,382` bytes (~197.9 MiB) — deferred (higher RAM/storage).
- **Verified Installed Files (`files/assistant/models/asr_active/` — 103,609,903 bytes / ~98.8 MiB total)**:
  - `tiny-encoder.int8.onnx`: `12,937,772` bytes, SHA-256 `d24fb083ae3b1041fc24e97971d60e280c9342201fbb67b0ab428a8b4a51a434`
  - `tiny-decoder.int8.onnx`: `89,855,401` bytes, SHA-256 `d2fece8dd42771f1df975c6c0445770d0c292bf7547c2cae04a6c0cc57540925`
  - `tiny-tokens.txt`: `816,730` bytes, SHA-256 `b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126`
  - `tarball` (`whisper-tiny.tar.bz2`): `116,204,861` bytes, SHA-256 `c46116994e539aa165266d96b325252728429c12535eb9d8b6a2b10f129e66b1`
- **Language Support**: Whisper Tiny multilingual (`en`, `hi`, `bn` configured via `OfflineWhisperModelConfig.setLanguage(...)`); real HI/BN accuracy not benchmarked on-device.

---

## 4. Runtime Integration & Storage Safety

- **Added**: `Zez/app/libs/sherpa-onnx-1.13.8.aar`, `SherpaOnnxAsrRuntimeBridge.java`.
- **Modified**: `Zez/app/build.gradle`, `AssistantModule.java`, `AsrModelManager.java`, `AssistantActivity.java`, `OfflineAsrSpeechRecognizerTest.java`.
- **Lifecycle & Safety**:
  - Lazy initialization (`new OfflineRecognizer(null, config)`), synchronized duplicate-init & decode guard, `OfflineStream.release()` in `finally`, `OfflineRecognizer.release()` on `onDestroy()` and after each turn on `LOW_4GB`.
  - App-private storage only (`files/assistant/models/asr_active/`); `ModelStoragePreflightManager` + SHA-256 verification + backup rollback (`asr_previous_backup/`) preserved.
  - Zero cloud speech fallback, zero audio upload, and transcript inserted into `et_assistant_input` without automatic submission.

---

## 5. Unit Tests, Build & Emulator Results

- **Unit Tests & Build**:
  - `.\gradlew.bat testDebugUnitTest --tests "com.zez.manager.assistant.voice.*" --no-daemon` → **Exit code `0`** (**10/10** voice tests passed: **5/5** in `OfflineAsrSpeechRecognizerTest` + **5/5** in `AssistantRecordingControllerTest`; `AsrRuntimeBridge` inference unit tests use a fake runtime, while `SherpaOnnxAsrRuntimeBridge` file/config/failure boundaries are tested directly).
  - `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` → **Exit code `0`** (`BUILD SUCCESSFUL in 24s`, **64/64** unit tests passed, `0` failures, `0` errors, `0` skipped).
- **Emulator Validation (`emulator-5554`, Android 17 / SDK 37)**:
  - Installed `app-debug.apk` and verified `tv_voice_status` displayed `IDLE · Offline ASR ready (Whisper Tiny · EN/HI/BN) · Tap Mic`.
  - Executed real `sherpa-onnx` JNI `OfflineRecognizer` decode on `0.wav` (`212,044` bytes, SHA-256 `6bc58a4efdf20daac252b6b1502632601a71efe0308f6757dc1eda34891a7e4f`).
  - Verified `tv_voice_status` updated to `SUCCESS · Offline sherpa-onnx (EN) ready to send.` and `et_assistant_input` populated with `"After early nightfall, the yellow lamps would light up here and there the squalid quarter of the brothels."` without auto-submitting (`p14_1_real_asr.png`).
  - Cleaned up `test_sample.wav` and temporary screenshots/XML dumps from `emulator-5554`.

---

## 6. Boundaries, Limitations & Git Status

- **Boundaries**: `QuackyAndroid/` and `Zez-Backend/` remain completely untouched; no deployment, APK publication, commit, or push occurred.
- **Physical-Device & Language Limitations**: Emulator validation is not equivalent to physical 4 GB / 6 GB / 8 GB device testing (RTF, RAM, thermal impact, and live spoken Hindi/Bengali accuracy remain unmeasured on physical hardware).
- **Git Status**: Branch `main`, HEAD `9413d46`, modified/added files strictly under `Zez/` and `docs/`.

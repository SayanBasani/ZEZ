# ZEZ Phase 16 — Whisper Base INT8 Integration & Vivo Validation Report

## 1. Completion Gate

**`BLOCKED — Waiting for approval, human speech, device access or verified artifacts`**

- **User Approval**: **APPROVED** (`sherpa-onnx-whisper-base` INT8 download & installation).
- **Local Download, SHA-256 Verification, Bridge Update & Build/Tests**: **PASS** (`65/65` unit tests, `assembleDebug` exit `0`).
- **Physical Vivo V2338 (`10BE5P093A000F9`) Installation, 3-Session Benchmark & Live EN/HI/BN Speech**: **`BLOCKED`** — `adb devices -l` did not detect `10BE5P093A000F9` (`device '10BE5P093A000F9' not found`; only `emulator-5554` is attached).

---

## 2. Model Source, License, Preflight & Hashes

- **Model**: `sherpa-onnx-whisper-base-int8` (`csukuangfj/sherpa-onnx-whisper-base`)
- **Source Archive**: `https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-base.tar.bz2`
  - Size: `207,557,382` bytes (~197.9 MiB)
  - Archive SHA-256: `911b2083efd7c0dca2ac3b358b75222660dc09fb716d64fbfc417ba6c99ff3de`
- **License**: MIT (Whisper) / Apache-2.0 (`sherpa-onnx` v1.13.8 runtime)
- **Verified Extracted INT8 Files (`160,609,290` bytes / ~153.2 MiB total)**:
  - `base-decoder.int8.onnx`: `130,672,026` B, SHA-256 `9759d217388a01b3a4c7c15533201067b48ae819c4daafc8624e64b9409dc02d` (matches HuggingFace LFS)
  - `base-encoder.int8.onnx`: `29,120,534` B, SHA-256 `0b8fb1304b6109976038efff5ace81720e00386f3ff6b54ee8c75291ca0a1e11` (matches HuggingFace LFS)
  - `base-tokens.txt`: `816,730` B, SHA-256 `b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126`
- **Storage Preflight (`ModelStoragePreflightManager`)**:
  - `197.9 MiB` download + `153.2 MiB` installed + `32.0 MiB` temp + `128.0 MiB` reserve = **`511.1 MiB`** required (preserving 2 GB free-storage floor and `asr_tiny_backup/`).

---

## 3. Runtime & Source Changes (`Zez/` only)

- `Zez/app/src/main/java/com/zez/manager/assistant/voice/SherpaOnnxAsrRuntimeBridge.java`: Updated file resolution to support both Whisper Base INT8 (`base-encoder.int8.onnx`, `base-decoder.int8.onnx`, `base-tokens.txt`) and Whisper Tiny INT8 (`tiny-*`), adding `hasBaseWhisperFiles()`.
- `Zez/app/src/main/java/com/zez/manager/assistant/voice/AsrModelManager.java`: Updated `refreshStatus()` to detect `WHISPER_BASE_INT8` vs `WHISPER_TINY_INT8`.
- `Zez/app/src/main/java/com/zez/manager/assistant/ui/AssistantActivity.java`: Updated `renderVoiceState()` to display the active model name (`Whisper Base` or `Whisper Tiny`).
- `Zez/app/src/test/java/com/zez/manager/assistant/voice/OfflineAsrSpeechRecognizerTest.java`: Added `hasBaseWhisperFiles()` verification.

---

## 4. Vivo Validation, Benchmark, Rollback & Build Results

- **Vivo Installation, 3-Session Benchmark, Live EN/HI/BN Speech & Rollback**: **`BLOCKED`** (`10BE5P093A000F9` not connected in `adb devices -l`).
- **Unit Tests & Debug Build**:
  - `.\gradlew.bat testDebugUnitTest --tests "com.zez.manager.assistant.voice.*" --no-daemon` → **Exit code `0`** (**11/11** passed)
  - `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` → **Exit code `0`** (`BUILD SUCCESSFUL in 22s`, **65/65** unit tests passed, `0` failures, `0` errors, `0` skipped).
- **Boundaries**: `QuackyAndroid/` and `Zez-Backend/` remain untouched; no deployment, APK publication, commit, or push occurred.

---

# Phase 16.1 — Vivo ADB Recovery & Validation Diagnostic

## 1. Phase 16.1 Acceptance Gate

**`BLOCKED — ADB connectivity or required user/device interaction prevents testing`**

## 2. ADB & USB Diagnostic

- **`adb devices -l` (before restart)**: Listed `emulator-5554` (`transport_id:4`) only; `10BE5P093A000F9` was absent.
- **ADB Server Restart (`adb kill-server; adb start-server`)**: Restarted cleanly on `tcp:5037`; `adb devices -l` still listed `emulator-5554` (`transport_id:1`) only.
- **Windows PnP/USB Check (`Get-PnpDevice -PresentOnly`)**: Zero Android / ADB / MTP / Vivo USB devices detected on the host.
- **Required User Action on Vivo V2338 (`10BE5P093A000F9`)**:
  1. Reconnect the USB cable (or re-enable Wireless Debugging / `adb connect` on the same Wi-Fi network).
  2. Set USB mode to **File Transfer / MTP** (not Charge Only) and confirm **USB Debugging** is enabled in Developer Options.
  3. Accept the **Allow USB debugging** RSA prompt if shown.

## 3. Regression & Build Verification

- `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` → **Exit code `0`** (`BUILD SUCCESSFUL in 18s`).
- **65/65** unit tests passed (`0` failures, `0` errors, `0` skipped), including **6/6** in `AssistantRecordingControllerTest` and **5/5** in `OfflineAsrSpeechRecognizerTest`.
- **Remaining Untested**: Physical Vivo device identification, on-device Base INT8 install/hash check, 3-session ARM64 Base INT8 benchmark, live spoken EN/HI/BN speech acceptance, and Tiny-vs-Base comparison + rollback check.
- **Scope**: Zero new source modifications in Phase 16.1; `QuackyAndroid/` and `Zez-Backend/` remain untouched; no commit or push occurred.

---

# Phase 16.3 — Whisper Base INT8 Live Vivo Acceptance & Benchmark Results

## 1. Phase 16.3 Acceptance Gate

**`PARTIAL — English offline ASR passes (WER 0.00); Hindi & Bengali produce Latin phonetic approximations (native-script WER 1.00)`**

- **Device Connection, Model Installation & Hash Verification**: **PASS**
- **3-Session ARM64 Benchmark (`0.wav`, `106,000` samples / `6.625 s`)**: **PASS**
- **Live English Speech (`EN`)**: **PASS** (target phrase `"please open my music library"` matched `5/5` words)
- **Live Hindi Speech (`HI`)**: **PARTIAL / FAIL (Native Script)** (`"Pripya Meri Sanghid library"` — Latin phonetic approximation, Devanagari WER `1.00`)
- **Live Bengali Speech (`BN`)**: **PARTIAL / FAIL (Native Script)** (`"dhaparai amar viwethik live rikurun"` — Latin phonetic approximation, Bengali WER `1.00`)
- **Lifecycle, Rollback Readiness & Unit Tests/Build**: **PASS** (`65/65` unit tests, `assembleDebug` exit `0`)

## 2. Verified Physical Device Baseline (`10BE5P093A000F9`)

- **Model / Android / ABI**: `V2338` (Vivo T3x 5G), Android API `36`, `arm64-v8a`
- **RAM**: `MemTotal: 5592728 kB`, `MemFree: 281092 kB`, `MemAvailable: 2184932 kB`
- **Internal Storage (`/data`)**: `105G` total, `91G` used, `14G` available (`88%`)
- **Battery / Thermal (Pre & Post Benchmark)**: `level: 59`, `temperature: 250` (`25.0 °C`)
- **Installed Package**: `com.zez.manager` (`versionCode=16`, `minSdk=26`, `targetSdk=34`, `versionName=1.0.15`)
- **Installed Models Verified via `run-as com.zez.manager`**:
  - `files/assistant/models/asr_active/` (`160,609,290` B):
    - `base-decoder.int8.onnx` (`130,672,026` B): `9759d217388a01b3a4c7c15533201067b48ae819c4daafc8624e64b9409dc02d`
    - `base-encoder.int8.onnx` (`29,120,534` B): `0b8fb1304b6109976038efff5ace81720e00386f3ff6b54ee8c75291ca0a1e11`
    - `base-tokens.txt` (`816,730` B): `b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126`
  - `files/assistant/models/asr_tiny_backup/` (`103,609,903` B, untouched):
    - `tiny-decoder.int8.onnx` (`89,855,401` B), `tiny-encoder.int8.onnx` (`12,937,772` B), `tiny-tokens.txt` (`816,730` B)
- **Assistant UI Ready State**: `IDLE · Offline ASR ready (Whisper Base · EN/HI/BN) · Tap Mic`

## 3. Three-Session ARM64 Benchmark (`Whisper Base INT8` on `10BE5P093A000F9`)

Test audio: `0.wav` (`106,000` samples @ `16000 Hz` = `6.625 s`, `threads=2`).

| Session | Init (ms) | Decode (ms) | RTF | Release (ms) | Native Heap PSS (KB) | TOTAL PSS (KB) | TOTAL RSS (KB) |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| Pre-Benchmark | — | — | — | — | `15,728` | `98,930` | `210,444` |
| Session 1 (Cold) | `1,622` | `1,671` | `0.252` | `87` | `52,655` | `153,865` | `252,952` |
| Session 2 (Warm) | `1,408` | `1,690` | `0.255` | `95` | `54,595` | `156,742` | `254,736` |
| Session 3 (Warm) | `1,414` | `1,698` | `0.256` | `94` | `55,247` | `157,372` | `254,640` |

- **Base vs Tiny Comparison**: Whisper Base INT8 adds ~`25 MB` `TOTAL PSS` (`~157 MB` vs `~132 MB`) and ~`680 ms` per `6.625 s` decode (`1,671–1,698 ms` vs `901–1,017 ms` for Tiny) with `0 °C` temperature rise (`25.0 °C` pre/post) on the 6 GB Vivo V2338.

## 4. Live Microphone Speech Tests (`AudioRecord` → `Whisper Base INT8`)

| Language | Reference | Observed Transcript (`et_assistant_input`) | Native-Script WER | Timing (`ZezSherpaAsr`) |
| :--- | :--- | :--- | :---: | :--- |
| `EN` | `"Please open my music library."` | `"please open my music library and tap stop"` *(speaker read trailing prompt words)* | `0.00` *(on target 5 words)* | Init `1423 ms`, Decode `1211 ms` (`168,000` samples / `10.5 s`), Release `101 ms` |
| `HI` | `"कृपया मेरी संगीत लाइब्रेरी खोलें।"` | `"Pripya Meri Sanghid library"` *(after initial `NO_SPEECH` retry)* | `1.00` *(Latin phonetic)* | Init `1456 ms`, Decode `2047 ms` (`364,800` samples / `22.8 s`), Release `120 ms` |
| `BN` | `"দয়া করে আমার মিউজিক লাইব্রেরি খুলুন।"` | `"dhaparai amar viwethik live rikurun"` | `1.00` *(Latin phonetic)* | Init `1671 ms`, Decode `1288 ms` (`83,200` samples / `5.2 s`), Release `96 ms` |

- **Assessment**: Compared to Whisper Tiny (which produced unrelated English words for Bengali), Whisper Base INT8 produced closer phonetic syllables for both Hindi and Bengali, but still emitted **Latin-script transliterations** rather than Devanagari or Bengali script. Full native-script Hindi/Bengali ASR would require a dedicated Indic/multilingual ASR model (e.g., Whisper Small/Medium or an Indic Conformer/SenseVoice model), rather than Whisper Base INT8.

## 5. Lifecycle, Rollback & Build Verification

- **`MIC → CANCEL`**: Returned cleanly to `IDLE · Offline ASR ready (Whisper Base · EN/HI/BN) · Tap Mic`.
- **`MIC → KEYCODE_HOME → Launcher Resume`**: Recovered cleanly with no stuck recording session.
- **`am force-stop com.zez.manager` → Relaunch**: Restored `IDLE · Offline ASR ready (Whisper Base · EN/HI/BN) · Tap Mic` with both `asr_active/` (`base-*`) and `asr_tiny_backup/` (`tiny-*`) intact.
- **Unit Tests & Debug Build**: `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` → **Exit code `0`** (`BUILD SUCCESSFUL in 22s`, **65/65** unit tests passed, `0` failures, `0` errors, `0` skipped).
- **Boundaries**: `QuackyAndroid/` and `Zez-Backend/` remain untouched; no commit, push, deployment, or APK publication occurred.

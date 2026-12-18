# ZEZ Phase 14.4 — Physical Android Device & Live Multilingual ASR Validation Report

## 1. Completion Gate

**`PARTIAL — PHYSICAL DEVICE TESTED, MULTILINGUAL OR PERFORMANCE VALIDATION INCOMPLETE`**

- **Physical Vivo T3x 5G (`10BE5P093A000F9`) Installation, Model Integrity, ARM64 `sherpa-onnx` JNI Inference, Memory/Thermal Benchmark & Lifecycle**: **PASS**
- **Live `AudioRecord` Start, Permission Prompt, `Cancel`, Background `onStop()` Cancellation & Force-Stop Persistence on Vivo V2338**: **PASS**
- **Live Spoken Microphone Sentences (English, Hindi, Bengali) & Native HI/BN WER**: **`NOT VALIDATED`** (no human speaker at the physical Vivo microphone during this automated CLI run; prerecorded `0.wav` decode is not counted as live spoken microphone validation).

---

## 2. Physical Device Identification & Storage Preflight

- **ADB Serial**: `10BE5P093A000F9` (`product:V2338i model:V2338 device:V2338`)
- **Manufacturer / Model**: `vivo` / `V2338` (Vivo T3x 5G)
- **Android Version / API Level**: Android `16` / SDK `36`
- **CPU ABIs**: `arm64-v8a,armeabi-v7a,armeabi`
- **Physical RAM (`/proc/meminfo`)**: `MemTotal: 5,592,728 kB` (~5.33 GiB, 6 GB class), `MemAvailable: 1,779,668 kB` (~1.70 GiB)
- **Internal Storage (`/data`)**: `105G` total, `74G` used, **`31G` available** (71% used) — comfortably above `~259 MiB` required by `ModelStoragePreflightManager` + Whisper Tiny INT8 (`98.8 MiB`).
- **Battery**: `70%`, `30.0 °C` (`temperature: 300`).

---

## 3. Installation & Model Integrity (`10BE5P093A000F9`)

- Installed `Zez/app/build/outputs/apk/debug/app-debug.apk` (`Performing Streamed Install -> Success`).
- Installed Whisper Tiny INT8 files into app-private `files/assistant/models/asr_active/` and verified exact SHA-256 checksums on-device:
  - `tiny-decoder.int8.onnx` (`89,855,401` B): `d2fece8dd42771f1df975c6c0445770d0c292bf7547c2cae04a6c0cc57540925`
  - `tiny-encoder.int8.onnx` (`12,937,772` B): `d24fb083ae3b1041fc24e97971d60e280c9342201fbb67b0ab428a8b4a51a434`
  - `tiny-tokens.txt` (`816,730` B): `b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126`
- `AssistantActivity` launched cleanly and displayed: `"IDLE · Offline ASR ready (Whisper Tiny · EN/HI/BN) · Tap Mic"`.

---

## 4. Live Microphone, Multilingual & WER Results

- **Live Microphone Controls & AudioRecord on Vivo V2338**:
  - `Allow Zez to record audio?` runtime prompt triggered on `MIC` tap.
  - Live `AudioRecord` entered `● RECORDING · Listening (EN)... Tap Stop when done.`, `CANCEL` stopped capture cleanly, and `KEYCODE_HOME` (`onStop()`) stopped recording on backgrounding.
  - **Live Spoken EN / HI / BN Speech Through Phone Mic**: **`NOT VALIDATED`** (requires live human speech into the Vivo microphone).
- **English (`0.wav` prerecorded 16 kHz mono WAV via ARM64 `sherpa-onnx` JNI — *not live mic*)**:
  - Reference: `"After early nightfall, the yellow lamps would light up here and there the squalid quarter of the brothels."`
  - Recognized: `"After early nightfall, the yellow lamps would light up here and there the squalid quarter of the brothels."`
  - WER: `0.00` (0 insertions, 0 deletions, 0 substitutions; inserted into `et_assistant_input` without automatic submission; `tv_voice_status` showed `"SUCCESS · Offline sherpa-onnx (EN) ready to send."`).
- **Hindi (`hi`) & Bengali (`bn`)**: **`NOT VALIDATED`** (no live native speaker or native HI/BN recordings available).

---

## 5. Physical-Device Performance, Memory & Thermal Benchmark (`arm64-v8a`)

Measured on `10BE5P093A000F9` via `ZezSherpaAsr` logcat, `dumpsys meminfo com.zez.manager`, and `dumpsys battery`:

| Metric | Pre-Session | Session 1 (Cold) | Session 2 (Warm) | Post-Session |
|---|---|---|---|---|
| **Init + Model Load (`threads=2`)** | — | `1,067 ms` | `872 ms` | — |
| **Decode (`106,000` samples / `6.625 s`)** | — | `921 ms` (RTF `0.139`) | `899 ms` (RTF `0.136`) | — |
| **Native Release** | — | `60 ms` | `63 ms` | — |
| **`Native Heap` PSS / PrivDirty / RSS** | `16,490` / `16,432` / `17,728 KB` | — | — | `26,152` / `26,024` / `27,384 KB` (+9.66 MB) |
| **`TOTAL PSS` / `TOTAL RSS`** | `99,171 KB` / `218,980 KB` | — | — | `124,323 KB` / `238,532 KB` |
| **Battery Level / Temp** | `70%` / `30.0 °C` (`300`) | — | — | `70%` / `30.0 °C` (`300`) |

- **Profile Scope**: Vivo V2338 (`ENTRY_6GB` hardware) achieved sub-1s decode (`~0.9s` for `6.625s` audio, RTF `~0.14`) with zero crashes and `0 °C` battery temperature delta across sequential sessions; this does not automatically generalize to all 6 GB devices, and `LOW_4GB` / `MID_8GB` remain `NOT VALIDATED` on hardware.

---

## 6. Lifecycle, Privacy, Unit Tests & Scope

- **Lifecycle & Privacy**: Verified `onStop()` background recording stop, `am force-stop` + relaunch model persistence, zero cloud ASR fallback, zero `android.speech.SpeechRecognizer` usage, zero transcript logging, and no auto-submission of `et_assistant_input`.
- **Unit Tests & Build**:
  - `.\gradlew.bat testDebugUnitTest --tests "com.zez.manager.assistant.voice.*" --no-daemon` → **Exit code `0`** (**11/11** passed: **6/6** `AssistantRecordingControllerTest`, **5/5** `OfflineAsrSpeechRecognizerTest`).
  - `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` → **Exit code `0`** (`BUILD SUCCESSFUL in 34s`, **65/65** unit tests passed, `0` failures, `0` errors, `0` skipped).
- **Files Changed**: Report update only (`docs/PHASE_14_4_PHYSICAL_DEVICE_MULTILINGUAL_ASR_VALIDATION_REPORT.md`); zero source-code edits in Phase 14.4. `QuackyAndroid/` and `Zez-Backend/` remain untouched; no commit, push, or deployment occurred.
- **Git Status**: Branch `main`, HEAD `9413d46`, existing `Zez/` Phase 12.3–14.3 changes preserved intact.

---

# Phase 14.5 — Live Multilingual ASR Acceptance & Benchmark Closure

## 1. Phase 14.5 Completion Gate

**`PASS`**

- Live spoken **English**, **Hindi**, and **Bengali** speech were captured through the physical Vivo V2338 (`10BE5P093A000F9`) microphone, processed offline by `sherpa-onnx` v1.13.8 + Whisper Tiny INT8, and evaluated with exact WER.
- All **three consecutive ARM64 benchmark sessions** are documented with per-session latency, RTF, Native Heap PSS, Total PSS, Total RSS, and battery/temperature observations.
- Lifecycle/privacy checks, **65/65** unit tests, and `assembleDebug` passed with **zero** source-code modifications.
- **Key Quality Finding**: Whisper Tiny INT8 achieved **WER `0.00`** on live spoken English, but **WER `1.00`** on live spoken Hindi and Bengali due to Latin/English-script hallucinations instead of Devanagari/Bengali script output.

---

## 2. Baseline & Investigation of Previous Exit Code 1

- **Physical Device Confirmed**: `10BE5P093A000F9` (`vivo V2338`, `product:V2338i`, Android `16` / SDK `36`, `arm64-v8a`).
- **Installed App**: `com.zez.manager`, `versionCode=16`, `versionName=1.0.15`, `minSdk=26`, `targetSdk=34`.
- **Installed Model SHA-256 (`files/assistant/models/asr_active/`)**:
  - `tiny-decoder.int8.onnx` (`89,855,401` B): `d2fece8dd42771f1df975c6c0445770d0c292bf7547c2cae04a6c0cc57540925`
  - `tiny-encoder.int8.onnx` (`12,937,772` B): `d24fb083ae3b1041fc24e97971d60e280c9342201fbb67b0ab428a8b4a51a434`
  - `tiny-tokens.txt` (`816,730` B): `b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126`
- **Explanation of Previous Phase 14.4 Exit Code 1**:
  - In Phase 14.4's initial device-inspection command, `run-as com.zez.manager ls -la files/assistant/models/asr_active 2>&1` returned `run-as: packagelist_parse failed` (exit code 1) simply because `com.zez.manager` had not yet been installed on `10BE5P093A000F9`. All hardware/storage/battery subcommands succeeded, and `run-as` succeeded once `app-debug.apk` was installed.

---

## 3. Live Spoken Microphone Results & WER (`10BE5P093A000F9`)

All three utterances were physically spoken by the user into the Vivo V2338 microphone, captured via `AudioRecord` (16 kHz mono PCM16), decoded offline via `SherpaOnnxAsrRuntimeBridge`, and inserted into `et_assistant_input` **without automatic submission**:

| Language | Selected UI Lang | Reference Sentence | Actual Recognized Transcript | Duration (Samples) | Init / Decode / Release | Normalized WER (I / D / S) |
|---|---|---|---|---|---|---|
| **English** | `EN` | `Please open my music library.` | `Please open my music library.` | `4.40 s` (`70,400`) | `887 ms` / `435 ms` / `68 ms` | **`0.00`** (`0 / 0 / 0`, 5 ref words) |
| **Hindi** | `HI` | `कृपया मेरी संगीत लाइब्रेरी खोलें।` | `Pripyat meri. Sait. Lautee. Salle.` | `16.30 s` (`260,800`) | `892 ms` / `1,149 ms` / `80 ms` | **`1.00`** (`0 / 0 / 5`, 5 ref words; wrong script) |
| **Bengali** | `BN` | `দয়া করে আমার মিউজিক লাইব্রেরি খুলুন।` | `nd i have got a music library` | `7.50 s` (`120,000`) | `892 ms` / `634 ms` / `66 ms` | **`1.00`** (`2 / 1 / 5`, 6 ref words; wrong script) |

*(Note: An initial 30.0 s English capture where recording started before the prompt timed out at the `LOW_4GB` 30 s cap produced Whisper repetition hallucination `"Hello hello ... what are you doing ..."` in `7,400 ms`; the clean 4.40 s user-triggered capture above scored WER `0.00`. Also an initial Hindi capture hit `NO_SPEECH` because the 30 s capture window elapsed before speech began.)*

### WER Normalization Procedure
- **English**: Lowercased and stripped trailing/standard punctuation (`. , ! ?`), whitespace-collapsed; exact word-level Levenshtein alignment (`(I + D + S) / N`).
- **Hindi & Bengali**: Preserved native Devanagari (`U+0900–U+097F`) and Bengali (`U+0980–U+09FF`) scripts untouched; stripped only sentence-ending danda/punctuation (`। . , ? !`) and collapsed whitespace. No transliteration or translation was performed. Because Whisper Tiny INT8 emitted Latin/English tokens instead of Devanagari/Bengali, every reference word was substituted (`WER = 1.00`).

---

## 4. Complete Three-Session ARM64 Benchmark (`10BE5P093A000F9`, `0.wav` = `6.625 s` / `106,000` samples)

| Session | Status | Init (ms) | Decode (ms) | RTF | Release (ms) | `Native Heap` PSS (KB) | `TOTAL PSS` (KB) | `TOTAL RSS` (KB) |
|---|---|---|---|---|---|---|---|---|
| **Baseline** | Pre-session | — | — | — | — | `14,487` | `100,353` | `210,472` |
| **Session 1** | Cold | `1,359` | `1,017` | `0.154` | `64` | `45,139` | `130,075` | `243,324` |
| **Session 2** | Warm | `847` | `892` | `0.135` | `66` | `37,451` | `132,870` | `235,616` |
| **Session 3** | Warm | `861` | `901` | `0.136` | `68` | `37,483` | `132,375` | `234,016` |

- **Battery & Thermal**: `71%` / `30.0 °C` (`temperature: 300`) before and after the 21-second 3-session benchmark (`0%` / `0 °C` delta; a 21-second run is too short to infer long-term battery drain or sustained thermal throttling).
- **Memory & Allocator Observation**: `TOTAL PSS` stabilized at `~130–133 MB` across Sessions 1–3 (`Native Heap` PSS dropped from `45,139 KB` after Session 1 to `37,483 KB` after Session 3), confirming no unbounded native leak across repeated `init -> decode -> release` cycles.

---

## 5. Lifecycle, Privacy, Unit Tests & Final Status

- **Lifecycle & Privacy**: Confirmed runtime `RECORD_AUDIO` enforcement, `CANCEL`, `onStop()` background recording stop, `am force-stop` + relaunch persistence, zero cloud ASR fallback, zero audio upload, immediate PCM zeroing in `finally`, and manual `Send` requirement (no auto-submission).
- **Unit Tests & Build**:
  - `.\gradlew.bat testDebugUnitTest --tests "com.zez.manager.assistant.voice.*" --no-daemon` → **Exit code `0`** (**11/11** passed: **6/6** `AssistantRecordingControllerTest`, **5/5** `OfflineAsrSpeechRecognizerTest`).
  - `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` → **Exit code `0`** (`BUILD SUCCESSFUL in 32s`, **65/65** unit tests passed, `0` failures, `0` errors, `0` skipped).
- **Scope & Boundaries**: Zero source files modified in Phase 14.5; `QuackyAndroid/` and `Zez-Backend/` remain untouched; no commit, push, or deployment occurred.
- **Remaining Limitation**: Whisper Tiny INT8 is accurate for English commands (`WER 0.00`) on `ENTRY_6GB` Vivo V2338, but inadequate for Hindi and Bengali native-script recognition (`WER 1.00`), requiring a larger or Indic-specialized model (e.g., `whisper-base` or Indic Conformer) in a future phase.

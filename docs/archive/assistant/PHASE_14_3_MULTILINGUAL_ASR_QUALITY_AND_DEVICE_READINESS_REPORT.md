# ZEZ Phase 14.3 — Multilingual ASR Quality & Physical-Device Readiness Report

## 1. Completion Gate

**`PARTIAL — ASR WORKS, LANGUAGE OR PHYSICAL-DEVICE VALIDATION INCOMPLETE`**

- **Offline `sherpa-onnx` JNI Pipeline & Repeated-Session Reliability**: **PASS** on `emulator-5554` (`x86_64`, Android 17 / SDK 37).
- **Live Spoken Microphone Speech (`AudioRecord` with real human/spoken EN, HI, BN audio)**: **`NOT VALIDATED`** (emulator virtual mic has silence only in this CLI environment; prerecorded WAV decode is not counted as live mic validation).
- **Hindi & Bengali Speech Accuracy (WER)**: **`NOT VALIDATED`** (no reliable native Hindi or Bengali speech recordings available).
- **Physical 4 GB / 6 GB / 8 GB Device Profiles**: **`NOT VALIDATED`** (no physical Android device connected).

---

## 2. Git Baseline & Installed Model Configuration

- **Git Baseline**: Branch `main`, HEAD `9413d46 fix(recovery): harden Android storage operations`.
- **Runtime**: `sherpa-onnx-1.13.8.aar` (Apache-2.0, `com.k2fsa.sherpa.onnx.OfflineRecognizer`).
- **Verified Model Files on `emulator-5554` (`files/assistant/models/asr_active/`)**:
  - `tiny-decoder.int8.onnx`: `89,855,401` B, SHA-256 `d2fece8dd42771f1df975c6c0445770d0c292bf7547c2cae04a6c0cc57540925`
  - `tiny-encoder.int8.onnx`: `12,937,772` B, SHA-256 `d24fb083ae3b1041fc24e97971d60e280c9342201fbb67b0ab428a8b4a51a434`
  - `tiny-tokens.txt`: `816,730` B, SHA-256 `b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126`

---

## 3. Live Microphone & Multilingual Evaluation

- **Live Microphone (`AudioRecord`)**:
  - Silent emulator mic (`Mic -> Stop`) and background cancellation (`Mic -> KEYCODE_HOME -> onStop()`) verified.
  - **Live spoken EN, HI, BN speech through `AudioRecord`**: **`NOT VALIDATED`** (blocker: no live human speaker or host audio-loopback injection on `emulator-5554`).
- **Multilingual WER Summary**:
  - **English** (`0.wav`, `6.625 s`, prerecorded WAV via JNI — *preliminary single-sample check, NOT live mic*):
    - Reference: `"After early nightfall, the yellow lamps would light up here and there the squalid quarter of the brothels."`
    - Output: `"After early nightfall, the yellow lamps would light up here and there the squalid quarter of the brothels."`
    - WER: `0.00` (0 insertions, 0 deletions, 0 substitutions; exact case & punctuation).
  - **Hindi (`hi`)**: **`NOT VALIDATED`** (no reliable native Hindi speech recording available).
  - **Bengali (`bn`)**: **`NOT VALIDATED`** (no reliable native Bengali speech recording available).

---

## 4. Repeated-Session Latency & Memory Analysis (`emulator-5554`, `x86_64`)

Measured across consecutive `init -> decode (106,000 samples / 6.625 s) -> release` sessions via `ZezSherpaAsr` logcat and `dumpsys meminfo com.zez.manager`:

| Phase | `Native Heap` PSS / Private Dirty / RSS | `TOTAL PSS` | `TOTAL RSS` | Timing |
|---|---|---|---|---|
| **Pre-Session** | `18,377 KB` / `18,320 KB` / `22,116 KB` | `102,438 KB` (~100.0 MB) | `245,360 KB` (~239.6 MB) | — |
| **Session 1** | — | — | — | Init `796 ms`, Decode `631 ms`, Release `21 ms` |
| **Session 2** | — | — | — | Init `425 ms` (warm page cache), Decode `656 ms`, Release `24 ms` |
| **Post-Session 2** | `41,259 KB` / `41,212 KB` / `44,968 KB` | `121,461 KB` (~118.6 MB) | `268,092 KB` (~261.8 MB) | — |

- **Allocator Behavior**: `OfflineRecognizer.release()` frees C++ objects (`21–24 ms`) without leaking active recognizer instances across repeated sessions, but Android's native allocator (scudo/jemalloc) retains ~`22.9 MB` of freed `Native Heap` arena pages in process RSS/PSS until OS memory pressure rather than immediately returning all pages to the kernel. Therefore, emulator numbers do **not** guarantee `LOW_4GB` stability without physical-device testing.

---

## 5. Physical-Device Readiness & Manual Test Procedure

No physical Android device is connected (`adb devices -l` lists `emulator-5554` only). When physical `LOW_4GB` (4 GB/64 GB), `ENTRY_6GB` (6 GB/64–128 GB), and `MID_8GB` (8 GB/128 GB) ARM64 devices are connected:
1. Install debug APK (`adb install -r`) and push the verified `tiny-*.int8.onnx` + `tiny-tokens.txt` into `files/assistant/models/asr_active/`.
2. Record 5 short and 5 long spoken utterances per language (`EN`, `HI`, `BN`) via `Mic -> Stop`, verifying transcript accuracy (WER), `et_assistant_input` editability, and manual `Send`.
3. Capture `ZezSherpaAsr` init/decode latencies, `dumpsys meminfo com.zez.manager` across 5 consecutive sessions, thermal throttling (`dumpsys thermalservice`), and backgrounding (`KEYCODE_HOME`).

---

## 6. Reliability, Privacy, Unit Tests & Scope

- **Reliability & Privacy**: Confirmed no cloud ASR fallback, no `android.speech.SpeechRecognizer`, no audio upload, immediate PCM zeroing in `finally`, `onStop()` background recording cancellation, and zero transcript logging.
- **Unit Tests & Build**:
  - `.\gradlew.bat testDebugUnitTest --tests "com.zez.manager.assistant.voice.*" --no-daemon` → **Exit code `0`** (**11/11** passed: **6/6** `AssistantRecordingControllerTest`, **5/5** `OfflineAsrSpeechRecognizerTest`).
  - `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` → **Exit code `0`** (`BUILD SUCCESSFUL in 33s`, **65/65** unit tests passed, `0` failures, `0` errors, `0` skipped).
- **Files Changed**: Zero new source changes in Phase 14.3 (documentation report only). `QuackyAndroid/` and `Zez-Backend/` remain untouched; no commit or push occurred.

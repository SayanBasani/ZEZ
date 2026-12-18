# ZEZ Phase 7 — Offline ASR, Wake-Word Detection & Voice Pipeline Evaluation

**Workspace:** `D:\Call Log Mannager`  
**Target Application:** Zez (`Zez/` — `com.zez.manager`, `minSdk 26`, `targetSdk 34`, Java 17)  
**Branch:** `main`  
**Baseline Commit:** `05075bc`  
**Research Date:** 2026-12-13  
**Phase Type:** Research & Documentation Only (no source code, Gradle dependencies, manifest changes, or model downloads).  
**Isolation Guarantee:** `QuackyAndroid/` (`com.zez.app`) was not modified, moved, built, or touched.

---

## 1. Existing Implementation Audit

Verified by inspecting `Zez/app/src/main/`:
- **Assistant Subsystem (`com.zez.manager.assistant.*`):** Contains only `api/`, `config/`, `storage/`, and `history/` (Phases 4–5). **Zero** ASR, VAD, wake-word, or TTS code exists.
- **Manifest & Permissions (`Zez/app/src/main/AndroidManifest.xml`):** `RECORD_AUDIO` and `FOREGROUND_SERVICE_MICROPHONE` are **not** declared.
- **Existing Audio Code (Protected ZEZ Features):**
  - `Zez/app/src/main/java/com/zez/manager/music/service/MusicPlayerService.java` — uses `AudioManager`, `AudioFocusRequest`, `ACTION_AUDIO_BECOMING_NOISY`, and `STREAM_MUSIC`.
  - `Zez/app/src/main/java/com/zez/manager/alarm/service/AlarmRingingService.java` — uses `AudioManager.STREAM_ALARM`.
- **Conclusion:** Any future assistant voice pipeline must coordinate `AudioFocus` cleanly with `MusicPlayerService` and `AlarmRingingService` without altering their existing behavior.

---

## 2. Offline ASR Engine Comparison

| Criterion | `sherpa-onnx` (`k2-fsa/sherpa-onnx`) | `Vosk` (`alphacephei/vosk-android`) | `whisper.cpp` (`ggml-org/whisper.cpp`) |
| :--- | :--- | :--- | :--- |
| **License** | **Apache-2.0** (model licenses vary per model card) | **Apache-2.0** (official small models Apache-2.0) | **MIT** |
| **Android & Java Support** | Official Android AAR + Java wrappers (`OnlineRecognizer`, `OfflineRecognizer`), `arm64-v8a` | Official `vosk-android` AAR + Java API, `arm64-v8a` | Android NDK JNI (`libwhisper.so`), `arm64-v8a` |
| **Streaming vs Offline** | Both: true streaming (`OnlineRecognizer`) & batch (`OfflineRecognizer`) | True streaming | Chunked/windowed only (30s encoder-decoder; simulated streaming) |
| **Model Sizes (Verified Approx.)** | INT8 Zipformer/CTC: **~50–90 MB**; Whisper `tiny`/`base` ONNX: **~75–145 MB** | Small mobile models (`hi`, `bn`): **~40–60 MB** compressed (~300 MB runtime RAM) | `ggml-tiny` Q5: **~31–39 MB**; `ggml-base` Q5: **~57–78 MB**; `ggml-small` Q5: **~182–190 MB** |
| **English / Hindi / Bengali** | EN strong; HI/BN via Indic Conformer ONNX or Whisper `tiny`/`base` | Separate small models for `hi` (~40–50 MB) and `bn` (~40–60 MB) | Multilingual `ggml-small` good for HI/BN; `tiny`/`base` can confuse scripts |
| **Auto Language Detection** | Only with multilingual offline models (e.g., Whisper/SenseVoice); streaming Zipformer is language-specific | **No** (requires loading separate per-language model) | **Yes** (built-in language ID, though adds latency vs fixed `params.language`) |
| **Multi-Capability Reuse** | Runs **ASR + Silero VAD + KWS + Piper TTS** in one ONNX Runtime AAR | ASR only | ASR only |
| **Peak RAM / RTF** | **UNKNOWN** on target 4/6/8 GB devices (requires benchmarking) | ~300 MB RAM reported for small models; RTF **UNKNOWN** on target devices | `small` Q5 ~400–700+ MB est.; RTF **UNKNOWN** on target devices |

---

## 3. Wake-Word Detection Comparison

| Criterion | `sherpa-onnx` `KeywordSpotter` | `openWakeWord` (via ONNX Runtime) |
| :--- | :--- | :--- |
| **Approach** | Open-vocabulary Zipformer transducer (~3M params) + `keywords.txt` | Binary classifier `.onnx` models per wake phrase |
| **Custom Wake Word** | **Yes** (text-defined in `keywords.txt` with boost/threshold, no retraining) | Requires training/exporting a custom `.onnx` classifier per phrase |
| **Enrollment Needed?** | Recommended (3–5 local samples to verify threshold per user/accent) | Model-dependent |
| **EN / HI / BN Strategy** | A single universal multilingual wake word is **unproven**; language-specific phonetic entries or short distinct phrases are more dependable | Primarily English-trained ecosystem; HI/BN requires custom training |
| **Runtime & License** | Shares `sherpa-onnx` AAR (**Apache-2.0**); zero extra native binary | Requires ORT Android AAR (**Apache-2.0** / **MIT**) |
| **Continuous Mic Cost** | **Never zero-power**; requires `microphone` FGS + `RECORD_AUDIO` | **Never zero-power**; requires `microphone` FGS + `RECORD_AUDIO` |
| **FAR / FRR & Battery** | **UNKNOWN** on target devices (requires real-device testing) | **UNKNOWN** on target devices |

---

## 4. VAD Comparison

| Criterion | `Silero VAD` (via `sherpa-onnx`) | `WebRTC VAD` |
| :--- | :--- | :--- |
| **Type & Size** | Neural ONNX (~630 KB optimized in `sherpa-onnx`) | Traditional DSP/GMM (< 50 KB) |
| **CPU & RAM** | ~0.2–1 ms per 32 ms chunk; ~10–20 MB RAM | Near 0% CPU; < 1 MB RAM |
| **Noise Resilience** | **High** (filters fans, music, traffic far better than energy thresholds) | **Poor** (triggers on background noise/music) |
| **Recommendation** | **Selected** — eliminates wasted ASR/LLM cycles and shares `sherpa-onnx` runtime | Not recommended for noisy mobile environments |

---

## 5. Offline Text-to-Speech (TTS) Comparison

| Criterion | Android Built-in `TextToSpeech` | `sherpa-onnx` Piper VITS |
| :--- | :--- | :--- |
| **Storage Impact** | **0 MB** in ZEZ APK/data (managed by OS/Google Speech Services) | **~30–60 MB** per voice + **~10 MB** shared `espeak-ng-data` |
| **EN / HI / BN Offline Availability** | EN/HI usually available; **BN offline availability & M/F voices vary by OEM** | Deterministic offline `en_US`, `hi_IN`, `bn_IN` `.onnx` models |
| **Quality & Determinism** | Varies from modern neural (Pixel) to robotic (legacy OEMs) | Consistent neural VITS quality across all devices |
| **License & API** | Standard Android `android.speech.tts.TextToSpeech` (Java) | Apache-2.0 (`sherpa-onnx`); Piper voice licenses vary per voice |
| **Recommendation** | **Primary** (zero storage cost; check `Voice.isNetworkConnectionRequired() == false`) | **Optional downloadable fallback** when device lacks offline `hi`/`bn` voices |

---

## 6. Android 12–14+ Microphone & FGS Restrictions (`targetSdk 34`, `minSdk 26`)

- **Runtime Permission:** `RECORD_AUDIO` is a *while-in-use* dangerous permission.
- **Android 14+ `microphone` FGS:** Requires `FOREGROUND_SERVICE_MICROPHONE` + `android:foregroundServiceType="microphone"` + visible ongoing notification. Starting a `microphone` FGS from the background throws `SecurityException` (API 34) / `ForegroundServiceStartNotAllowedException` (API 35+).
- **Boot Behavior:** `BOOT_COMPLETED` **cannot** silently launch a `microphone` FGS. If opt-in continuous listening was enabled, ZEZ must post a notification ("Tap to resume Assistant listening") or start listening only when ZEZ enters the foreground.
- **Privacy & Interruptions:** Android's green microphone indicator is always shown when active; ZEZ must yield immediately on phone/VoIP calls, `AudioManager.AUDIOFOCUS_LOSS`, or permission revocation.

---

## 7. Device-Specific Recommendations

| Profile | Wake-Word Strategy | VAD | ASR Engine & Model | TTS Strategy | Concurrency & Memory Rule |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **4 GB RAM / 64 GB** | **Push-to-Talk default**; KWS opt-in only | Silero VAD (`~630 KB`) | `sherpa-onnx` streaming INT8 (~50–90 MB) or Whisper `tiny` (~75 MB) | Android `TextToSpeech` (0 MB) | **Strict sequential execution:** unload ASR before loading `Qwen2.5-0.5B` (`llama.cpp`), unload LLM after turn |
| **6 GB RAM / 64–128 GB** | `sherpa-onnx` `KeywordSpotter` (opt-in, pause/mute toggle) | Silero VAD (`~630 KB`) | `sherpa-onnx` (Indic/Whisper `base` ~145 MB or streaming Zipformer) | Android `TextToSpeech` + optional Piper VITS | Sequential ASR -> LLM preferred; 60–120s LLM idle unload |
| **8 GB RAM / 128 GB** | `sherpa-onnx` `KeywordSpotter` | Silero VAD (`~630 KB`) | `sherpa-onnx` Whisper `base`/`small` or Indic Conformer | Android `TextToSpeech` + optional Piper VITS | Concurrent VAD/KWS + ASR feasible; unload LLM on `onTrimMemory` or thermal `MODERATE+` |

---

## 8. Proposed Voice Pipeline Architecture

1. **Always-Listening Path (Opt-in, 6–8 GB / Foreground 4 GB):** `AudioRecord` (16 kHz mono PCM) -> `Silero VAD` -> `sherpa-onnx KeywordSpotter` -> wake chime -> capture utterance until VAD end-of-speech -> `ASR` (manual language override `en`/`hi`/`bn` or multilingual ID) -> *(unload ASR on 4–6 GB)* -> `llama.cpp` (`Qwen2.5`) -> `TTS` (`AudioFocus` duck/request).
2. **Push-to-Talk Path (Default on 4 GB, Zero Standby Cost):** User taps mic button -> `AudioRecord` + `Silero VAD` -> `ASR` -> `llama.cpp` -> `TTS`.

---

## 9. Storage & Uninstall Implications

- All future voice models (`.onnx`, `tokens.txt`, `espeak-ng-data`, Piper voices) must reside in `AssistantStoragePaths.getModelsDir(context)` (with staging in `downloads_tmp/`), pass `ModelStoragePreflightManager` + SHA-256 verification, and be excluded from D2D transfer in `assistant_data_extraction_rules.xml`.
- Native `.so` libraries (`sherpa-onnx` AAR) package inside ZEZ's APK and are removed automatically on uninstall.

---

## 10. Official Sources (Verified 2026-12-13)

- `sherpa-onnx` (Apache-2.0): `https://github.com/k2-fsa/sherpa-onnx`
- `Vosk` (Apache-2.0): `https://alphacephei.com/vosk/models`
- `whisper.cpp` (MIT): `https://github.com/ggml-org/whisper.cpp`
- Android 14 FGS Microphone & Boot Restrictions: `https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start`

---

## 11. Unknowns & Real-Device Test Plan

**Unknowns requiring physical-device benchmarking:**
- Real-time factor (RTF), peak RSS, and battery drain per hour for `Silero VAD` + `KeywordSpotter` on 4/6/8 GB devices.
- Bengali and Hindi WER for `sherpa-onnx` Whisper `tiny`/`base` vs `Vosk` small `hi`/`bn` vs `whisper.cpp` `ggml-small` Q5.
- OEM offline `bn_IN` `TextToSpeech` voice availability across Samsung/vivo/Pixel devices.

---

## 12. Final Recommendations

- **Primary ASR + VAD + Wake-Word Runtime:** **`sherpa-onnx` (Apache-2.0)** — consolidates streaming/offline ASR, Silero VAD, and open-vocabulary KeywordSpotter into a single `arm64-v8a` AAR.
- **TTS Strategy:** **Android `TextToSpeech`** primary (0 MB) with optional downloadable **`sherpa-onnx` Piper VITS** fallback for missing offline Hindi/Bengali voices.
- **Language Strategy:** Support manual `English` / `Hindi` / `Bengali` selection as a reliable default alongside multilingual auto-detection where a multilingual model (e.g., Whisper) is active.

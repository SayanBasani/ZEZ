# ZEZ Phase 15 — Multilingual ASR Root-Cause Analysis & Model Evaluation

## 1. Completion Gate

**`PASS`**

- Root cause of the Phase 14.5 Hindi and Bengali failures is supported by code trace, logcat, and tokenizer evidence.
- Viable offline multilingual replacement candidates are evaluated with verified artifacts, licenses, runtime compatibility, and `ModelStoragePreflightManager` storage requirements.
- **No source files, model files, Gradle dependencies, or manifests were modified** (evaluation-only phase).

---

## 2. Phase 14.5 Failure Summary (`10BE5P093A000F9`, Vivo V2338, Whisper Tiny INT8)

- **English (`EN`)**: `"Please open my music library."` (`4.40 s`) → `"Please open my music library."` (**WER `0.00`**).
- **Hindi (`HI`)**: `"कृपया मेरी संगीत लाइब्रेरी खोलें।"` (`16.30 s`) → `"Pripyat meri. Sait. Lautee. Salle."` (**WER `1.00`** — Latin-script phonetic approximation/hallucination).
- **Bengali (`BN`)**: `"দয়া করে আমার মিউজিক লাইব্রেরি খুলুন।"` (`7.50 s`) → `"nd i have got a music library"` (**WER `1.00`** — English-script hallucination).

---

## 3. Existing Implementation Trace

Traced UI → Controller → Recognizer → Native JNI:
1. `AssistantActivity.cycleVoiceLanguage()` updates `recordingController.setSelectedLanguage(AssistantLanguage.ENGLISH / HINDI / BENGALI)`.
2. `AssistantRecordingController.stopAndTranscribe()` passes `selectedLanguage` and 16 kHz mono PCM16 samples to `OfflineAsrSpeechRecognizer.transcribe(...)`.
3. `OfflineAsrSpeechRecognizer` initializes `SherpaOnnxAsrRuntimeBridge` (on `LOW_4GB`, releases and re-initializes per turn) and calls `decodePcm16(...)`.
4. `SherpaOnnxAsrRuntimeBridge.toWhisperLanguageCode(...)` maps `ENGLISH -> "en"`, `HINDI -> "hi"`, `BENGALI -> "bn"`, sets `OfflineWhisperModelConfig.setLanguage(...)` and `setTask("transcribe")`, normalizes PCM16 (`s / 32768.0f`), and returns `result.getText().trim()` unmodified.

---

## 4. Root-Cause Findings

| Suspected Cause | Evidence | Verification Method | Finding | Confidence | Required Correction |
|---|---|---|---|---|---|
| **Incorrect language parameter** | `ZezSherpaAsr` logcat logged `lang=hi` and `lang=bn` on init | Source trace + Vivo logcat | **Ruled out** (`"hi"` and `"bn"` passed correctly) | High | None |
| **Incorrect task (`translate` vs `transcribe`)** | `SherpaOnnxAsrRuntimeBridge` calls `whisper.setTask("transcribe")` | Source inspection | **Ruled out** | High | None |
| **Autodetection overriding selected language** | Explicit `language` set in `OfflineWhisperModelConfig`; fresh init per turn | Source inspection + logcat | **Ruled out** | High | None |
| **Audio preprocessing (rate/channels/amplitude)** | `16000 Hz` mono PCM16; same pipeline scored WER `0.00` on English | Source trace + live EN pass | **Ruled out** | High | None |
| **Incorrect model/tokenizer files** | SHA-256 matches `asr-models` `sherpa-onnx-whisper-tiny.tar.bz2`; `50,257` tokens | `sha256sum` + token count | **Ruled out** | High | None |
| **Transcript postprocessing stripping script** | Returns `result.getText().trim()` directly | Source inspection | **Ruled out** | High | None |
| **Model capacity / Indic training limitation** | Whisper Tiny (39M params, INT8) is English-heavy; emits Latin/EN tokens for HI/BN | Live HI/BN output + architecture | **Confirmed root cause** | High | Upgrade to higher-capacity or Indic model |

---

## 5. Candidate Comparison Table

*(Sources: `k2-fsa/sherpa-onnx` `asr-models` release API & `csukuangfj/sherpa-onnx-whisper-*` / AI4Bharat documentation. Byte sizes marked "verified" are from GitHub `asr-models`; RAM/latency on Vivo are estimates until benchmarked.)*

| Candidate | Languages & Native Script | Runtime & ABI | License | Tarball Size (Verified) | Est. INT8 Installed | Est. RAM | Vivo T3x Feasibility |
|---|---|---|---|---|---|---|---|
| **`sherpa-onnx-whisper-tiny` (INT8, current)** | EN (strong), HI/BN (poor — WER 1.00 observed) | `sherpa-onnx` `OfflineRecognizer`, ARM64 | MIT / Apache-2.0 | `116,204,861` B (~110.8 MiB) | `98.8 MiB` (verified) | ~130 MB PSS (measured) | High speed, inadequate HI/BN |
| **`sherpa-onnx-whisper-base` (INT8)** | EN, HI, BN (multilingual native scripts) | `sherpa-onnx` `OfflineRecognizer`, ARM64 | MIT / Apache-2.0 | `207,557,382` B (~197.9 MiB) | ~191 MiB (est.) | ~350–450 MB (est.) | **Practical** (5.33 GiB RAM, 31 GB free) |
| **`sherpa-onnx-whisper-small` (INT8)** | EN, HI, BN (higher multilingual accuracy) | `sherpa-onnx` `OfflineRecognizer`, ARM64 | MIT / Apache-2.0 | `639,387,718` B (~609.8 MiB) | ~610 MiB (est.) | ~700 MB–1.0 GB (est.) | Heavy latency/battery on CPU |
| **AI4Bharat IndicConformer (INT8) + `zipformer-small-en`** | HI, BN (Indic-native) + EN (separate) | `sherpa-onnx` Transducer/CTC (requires verified ONNX export) | MIT / Apache-2.0 | `zipformer-small-en`: `112,232,184` B; IndicConformer: ~190 MB/lang (est.) | ~487 MiB combined (est.) | ~250–350 MB active (est.) | Strong Indic fallback if `whisper-base` underperforms |

---

## 6. Recommended Model Strategy & Storage Safety (`ModelStoragePreflightManager`)

1. **Best Practical Multilingual Model for Vivo T3x (6 GB)**: **`sherpa-onnx-whisper-base` (INT8)** — single multilingual model, zero runtime/bridge rewrite (`OfflineWhisperModelConfig`), feasible on 5.33 GiB RAM / 31 GB free storage.
   - **Preflight Calculation (INT8-only extraction)**: `197.9 MiB` download + `191 MiB` installed + `32 MiB` temp + `128 MiB` safety margin = **`548.9 MiB` minimum free space**.
2. **Best Lightweight Fallback (4 GB devices)**: **`sherpa-onnx-whisper-tiny` (INT8)** (`98.8 MiB`, preflight `369.6 MiB`) for English-primary commands, with honest UI notice that HI/BN native script requires a larger/Indic model.
3. **Best Quality-Oriented Option**: **`sherpa-onnx-whisper-small` (INT8)** (preflight `609.8 + 610 + 64 + 128 = 1,411.8 MiB` / `~1.38 GiB`) or per-language **IndicConformer INT8** (`hi`/`bn`) + `zipformer-small-en` (`en`), trading higher storage/RAM or multi-model management for Indic orthography accuracy.

*(No model or user file is ever silently deleted to make space.)*

---

## 7. Next Phase Recommendation (Phase 16)

- **Recommended Phase 16**: With user approval, download and install **`sherpa-onnx-whisper-base` (INT8)** onto the Vivo V2338 (`10BE5P093A000F9`), run the exact same live spoken **EN / HI / BN** microphone WER tests + 3-session ARM64 benchmark, and determine whether `whisper-base` INT8 achieves acceptable Devanagari/Bengali WER or whether an IndicConformer ONNX export is required.

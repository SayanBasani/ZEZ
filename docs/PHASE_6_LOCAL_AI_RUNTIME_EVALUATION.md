# ZEZ Phase 6 — Local AI Runtime Evaluation, Model Catalog & Technical Selection

**Workspace:** `D:\Call Log Mannager`  
**Target Application:** Zez (`Zez/` — `com.zez.manager`, `minSdk 26`, `targetSdk 34`, Java 17)  
**Branch:** `main`  
**Baseline Commit:** `35be64a`  
**Phase Type:** Evaluation & Technical Selection Only (no source code, Gradle dependencies, model downloads, or manifest changes).  
**Isolation Guarantee:** `QuackyAndroid/` (`com.zez.app`) was not modified, moved, built, or touched.

---

## 1. Phase 5 Verification Findings

1. **Repository & Backup Baseline:** Verified `main` at `35be64a`, `D:\Call Log Mannager\ZEZ backup\backup-manifest.md` present, and `Zez/app/build.gradle` configured with `compileSdk 34`, `minSdk 26`, `targetSdk 34`, Java 17 (`JavaVersion.VERSION_17`), and `junit:junit:4.13.2`.
2. **Exit Code 1 Discrepancy Investigation:**
   - The Phase 5 emulator verification command chained multiple semicolon-separated PowerShell commands ending with:
     `adb -s emulator-5554 shell "run-as com.zez.manager ls -la files/assistant /sdcard/Android/data/com.zez.manager/files/assistant_models 2>&1"`
   - That final `ls -la` command exited with code `1` **because** `files/assistant` did not exist (`ls: files/assistant: No such file or directory`) after fresh reinstall and `/sdcard/Android/data/com.zez.manager/files/assistant_models` returned `Permission denied` under `run-as`.
   - Every preceding lifecycle assertion succeeded: `adb uninstall com.zez.manager` (`Success`), `pm list packages com.zez.manager` (empty), `/sdcard/Android/data/com.zez.manager` (`No such file or directory`), `run-as com.zez.manager ls files` (`unknown package: com.zez.manager`), `/sdcard/Download/zez_phase5_shared_user_file.txt` preserved (`11` bytes, `user-owned`), in-place `install -r` preserved dummy model + `zez_assistant_history.db`, and fresh reinstall had no stale `files/assistant/` directory.
   - **Conclusion:** Confirmed as an expected non-zero `ls` exit code verifying clean removal, not a Phase 5 safety defect.

---

## 2. Runtime Comparison Matrix

| Criterion | `llama.cpp` + Android JNI | MediaPipe LLM Inference (`tasks-genai`) | ONNX Runtime GenAI (`onnxruntime-genai-android`) |
| :--- | :--- | :--- | :--- |
| **Maintenance & Activity** | Active upstream (`ggml-org/llama.cpp`, official `examples/llama.android`) | Active Google AI Edge (`com.google.mediapipe:tasks-genai:0.10.29`, transitioning toward LiteRT-LM) | Active Microsoft (`microsoft/onnxruntime-genai`) |
| **License** | **MIT** | **Apache-2.0** (model weights licensed separately) | **MIT** (model weights licensed separately) |
| **Android `minSdk`** | Compatible with **`minSdk 26`** (NDK C++ / JNI) | **`minSdk 28`** (Android 9.0+) — conflicts with ZEZ's `minSdk 26` | Android NDK / AAR build; compatible with `minSdk 26+` |
| **Java 17 Integration** | Thin Java JNI bridge (`System.loadLibrary("llama-android")`) | Java-callable (`LlmInference`, `LlmInferenceSession`), requires Java 17 | Java API (`ai.onnxruntime.genai.*`), typically requires building `.aar`/`.so` from source (`--build_java --android`) |
| **Native Packaging & Uninstall** | `arm64-v8a` `.so` inside APK `jniLibs`; removed on ZEZ uninstall | AAR with `.so` inside APK; removed on ZEZ uninstall | AAR with `.so` inside APK; removed on ZEZ uninstall |
| **CPU & ARM64 Support** | Runtime detection of ARM NEON, DotProd, KleidiAI; optional Vulkan GPU | CPU & GPU/NPU delegates | CPU (ARM64) & NNAPI/QNN |
| **Model Format & Quantization** | `.gguf` (`Q4_K_M`, `Q4_0`, `Q5_K_M`, `Q8_0`, etc.) | `.bin` / `.task` / `.litertlm` (INT4/INT8) | `.onnx` + `tokenizer.json` / `config.json` (INT4) |
| **Thread & Memory Control** | Explicit `n_threads`, `n_ctx`, `mmap`, explicit `llama_free` unload | Session-based options; less granular KV-cache control | Config-based; heavier build/packaging footprint |
| **Offline Operation** | 100% offline | 100% offline | 100% offline |
| **APK Size Impact (Estimate)** | ~5–15 MB (`arm64-v8a` `.so` only; models downloaded to app storage) | ~15–30+ MB (native deps) | ~20–40+ MB (ORT + GenAI `.so`) |

---

## 3. Official References

- `llama.cpp` & `examples/llama.android`: `https://github.com/ggml-org/llama.cpp`
- MediaPipe LLM Inference (`tasks-genai`): `https://ai.google.dev/edge/mediapipe/solutions/genai/llm_inference/android`
- ONNX Runtime GenAI: `https://github.com/microsoft/onnxruntime-genai`

---

## 4. Candidate Model Catalog (GGUF `Q4_K_M` Focus)

| Model Name | Publisher | Official Source (Hugging Face) | License | Format / Quant | Params | Verified Download Size (approx.) | Expected Installed Size | Native Context | English / Hindi / Bengali | Tool Calling | Min Profile |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `Qwen2.5-0.5B-Instruct-GGUF` | Qwen / Alibaba | `Qwen/Qwen2.5-0.5B-Instruct-GGUF` | **Apache-2.0** | GGUF `Q4_K_M` | 0.5B | ~491 MB | ~491 MB | 32K (cap at 2K on 4 GB) | **Yes** (29+ langs incl. EN, HI, BN) | Basic structured output (needs prompt/schema validation) | 4 GB RAM / 64 GB |
| `SmolLM2-360M-Instruct-GGUF` | HuggingFaceTB | `HuggingFaceTB/SmolLM2-360M-Instruct-GGUF` | **Apache-2.0** | GGUF `Q4_K_M` | 360M | ~271 MB | ~271 MB | 8,192 | **English only** (HI/BN unsupported) | Limited | 4 GB RAM / 64 GB (EN-only fallback) |
| `Qwen2.5-1.5B-Instruct-GGUF` | Qwen / Alibaba | `Qwen/Qwen2.5-1.5B-Instruct-GGUF` | **Apache-2.0** | GGUF `Q4_K_M` | 1.5B | ~0.99 GB | ~1.0 GB | 32K (cap at 2K–4K) | **Yes** (EN, HI, BN) | Supported with structured prompt/validator | 6 GB RAM / 64–128 GB |
| `gemma-3-1b-it-GGUF` | Google | `google/gemma-3-1b-it-qat-q4_0-gguf` / community Q4_K_M | **Gemma License** | GGUF `Q4_K_M` | 1B | ~0.75–0.85 GB | ~0.85 GB | 32,768 | Multilingual (EN strong; HI/BN quality **UNKNOWN** on 1B) | Limited | 6 GB RAM |
| `Llama-3.2-1B-Instruct-GGUF` | Meta | `meta-llama/Llama-3.2-1B-Instruct` (GGUF conversions) | **Llama 3.2 Community** | GGUF `Q4_K_M` | 1B | ~0.75–0.81 GB | ~0.81 GB | 128K (cap at 2K–4K) | EN primary; HI/BN not official core | Basic | 6 GB RAM |
| `Qwen2.5-3B-Instruct-GGUF` | Qwen / Alibaba | `Qwen/Qwen2.5-3B-Instruct-GGUF` | **Apache-2.0** | GGUF `Q4_K_M` | 3B | ~1.93 GB | ~1.93 GB | 32K (cap at 4K) | **Yes** (EN, HI, BN) | Strong structured JSON / tool calling | 8 GB RAM / 128 GB |
| `Llama-3.2-3B-Instruct-GGUF` | Meta | `meta-llama/Llama-3.2-3B-Instruct` (GGUF conversions) | **Llama 3.2 Community** | GGUF `Q4_K_M` | 3B | ~1.88–2.02 GB | ~2.02 GB | 128K (cap at 4K) | EN strong; HI/BN weaker than Qwen2.5 | Supported | 8 GB RAM / 128 GB |

*Note: Token generation speed (`tok/s`), TTFT, and exact Hindi/Bengali output accuracy at `Q4_K_M` are marked **UNKNOWN** until real-device benchmarking.*

---

## 5. Device Compatibility Matrix & RAM/Storage Estimates

| Profile | RAM / Storage | OS + ZEZ Baseline Overhead (Est.) | Recommended Model (`Q4_K_M`) | Est. Runtime RAM (Weights + KV Cache + Scratch at `n_ctx=2048–4096`) | Preflight Storage Required (`Download + Installed + Temp + 2 GiB Safety`) | Unload Policy | Simultaneous ASR + LLM? |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Low-end** | 4 GB / 64 GB | ~1.8–2.4 GB | `Qwen2.5-0.5B-Instruct` (~491 MB) | ~0.70–0.85 GB (`n_ctx=2048`) | ~3.5 GiB free required (`491M + 491M + 256M + 2 GiB`) | **Immediate unload** after turn / `onTrimMemory` | **No** — sequential load/unload required |
| **Entry-level** | 6 GB / 64–128 GB | ~2.2–2.8 GB | `Qwen2.5-1.5B-Instruct` (~1.0 GB) | ~1.35–1.65 GB (`n_ctx=2048–4096`) | ~4.5 GiB free required | Unload after 60–120s idle or `onTrimMemory` | **Not recommended** — sequential preferred |
| **Mid-range** | 8 GB / 128 GB | ~2.6–3.2 GB | `Qwen2.5-1.5B-Instruct` (fast) or `Qwen2.5-3B-Instruct` (~1.93 GB) | ~2.4–2.8 GB for 3B (`n_ctx=4096`) | ~6.4 GiB free required for 3B | Unload on idle timeout or thermal `MODERATE+` | Possible for 0.5B/1.5B; **not** recommended with 3B |

- **Thermal & Battery:** Sustained CPU inference heats mobile SoCs; `PowerManager.getCurrentThermalStatus()` (API 29+) must throttle thread count or fall back/unload under `THERMAL_STATUS_MODERATE+`.

---

## 6. Language Capability Evidence

- **Qwen2.5 (0.5B / 1.5B / 3B):** Official documentation confirms support for **29+ languages**, explicitly including **English, Hindi, and Bengali**.
- **SmolLM2 (360M / 1.7B):** Documented as **English-primary**; unsuitable for ZEZ's Hindi/Bengali requirement.
- **Gemma 3 1B / Llama 3.2 1B/3B:** Strong English; Hindi/Bengali instruction-following quality on 1B–3B `Q4_K_M` is **UNKNOWN** and must be benchmarked against Qwen2.5.

---

## 7. Licensing & Redistribution Considerations

- **`llama.cpp` + `Qwen2.5`:** Both are **MIT / Apache-2.0**, allowing commercial and private distribution with standard copyright/license notices in ZEZ's About/Notices screen and zero user-count caps.
- **Gemma / Llama 3.2:** Carry custom terms (Gemma Terms of Use / Llama Community License) requiring specific attribution and acceptable-use compliance.

---

## 8. Uninstall, Storage & Security/Privacy Compliance

- **Storage Isolation:** Native `.so` libraries package inside ZEZ's APK (`jniLibs`); downloaded `.gguf` models reside strictly in `AssistantStoragePaths.getModelsDir(context)` (or `getExternalFilesDir("assistant_models")`); staging downloads use `downloads_tmp/`. Zero companion apps, zero shared `Downloads` folder usage, 100% removed on ZEZ uninstall.
- **Preflight Gate:** Every future download must pass `ModelStoragePreflightManager` (`Download + Installed + Temp + 2 GiB Safety Margin`), never deleting user files or existing models.
- **Security & Privacy:** 100% offline inference; zero external API requests or telemetry; mandatory SHA-256 verification in `downloads_tmp/` before atomic move to `models/`; corrupted files fail safely and preserve any previously valid model; zero conversation content in logs.

---

## 9. Final Recommendations

1. **Recommended Primary Runtime:** **`llama.cpp` with Android JNI (`arm64-v8a`)** — MIT-licensed, compatible with ZEZ's `minSdk 26` and Java 17, granular thread/context/unload control, and native GGUF support for multilingual Apache-2.0 models.
2. **Recommended Fallback Runtime:** **MediaPipe LLM Inference (`com.google.mediapipe:tasks-genai`, Apache-2.0)** — gated to API 28+ devices only if GPU-accelerated `.task`/`.litertlm` execution is later needed.
3. **Recommended Initial Models per Profile:**
   - **4 GB RAM:** `Qwen2.5-0.5B-Instruct-GGUF` (`Q4_K_M`, ~491 MB)
   - **6 GB RAM:** `Qwen2.5-1.5B-Instruct-GGUF` (`Q4_K_M`, ~0.99 GB)
   - **8 GB RAM:** `Qwen2.5-1.5B-Instruct-GGUF` (`Q4_K_M`, fast default) / `Qwen2.5-3B-Instruct-GGUF` (`Q4_K_M`, ~1.93 GB, higher quality)

---

## 10. Unknowns & Future Prototype Acceptance Tests

**Unknowns requiring real-device benchmarking:**
- Actual `tok/s`, TTFT, peak RSS, and thermal throttling on real 4 GB / 6 GB / 8 GB `arm64-v8a` phones.
- Real-world Hindi and Bengali prompt-adherence and structured JSON accuracy for `Qwen2.5-0.5B` vs `1.5B` `Q4_K_M`.

**Prototype Acceptance Tests (for future Phase 7+):**
1. Cold-load and first-token latency test on 4 GB / 6 GB / 8 GB devices within RSS limits.
2. Context-cap (`n_ctx=2048`) and explicit `unload()` memory-release verification (`onTrimMemory`).
3. SHA-256 mismatch rejection test (corrupted `.gguf` rejected before moving from `downloads_tmp/`).
4. English, Hindi, and Bengali offline prompt-response smoke test with airplane mode enabled.
5. Zero network egress verification (no outbound connections during model load or inference).

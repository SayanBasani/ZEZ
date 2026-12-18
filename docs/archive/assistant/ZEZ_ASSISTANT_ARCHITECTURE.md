# ZEZ Assistant Architecture Specification

**Target Application:** Zez (`Zez/` — `com.zez.manager`)  
**Scope:** Architecture & Phase 4 isolated foundation specification (no AI models, voice, wake-word, or action execution in Phase 4).  
**Isolation Guarantee:** `QuackyAndroid` (`com.zez.app`) is untouched; all existing Zez features remain independent and fully functional without the assistant.

---

## 1. Approved Product Decisions

- **Exclusive Host App:** Built exclusively inside `Zez` (`com.zez.manager`, native Android Java, `compileSdk 34`, `targetSdk 34`, `minSdk 26`).
- **API-Level Compatibility Gate:** App `minSdk` remains `26`; advanced assistant capabilities (Accessibility context + MediaProjection screen capture, modern scoped-storage Recently Deleted trash, low-latency audio/wake-word foreground service types) gate cleanly at **Android 10 / API 29+** with graceful feature degradation on API 26–28.
- **Wake-Word & Custom Identity:** Continuous wake-word listening (foreground service with explicit microphone indicator) supporting a custom user-defined assistant name, voice enrollment, and compatibility test.
- **Multilingual Voice I/O:** Supports **English**, **Hindi**, and **Bengali** with automatic language detection, responding in the user's detected language, and selectable male/female offline TTS voices where available on-device.
- **Offline-First Execution:** Core NLU/inference, TTS, STT, and local device actions run offline-first. Any online operation requires **explicit per-operation user authorization** before network egress.
- **Selected Local AI Runtime (Phase 6 Evaluation):** **`llama.cpp` with Android JNI (`arm64-v8a`, MIT)** is the recommended primary runtime (compatible with `minSdk 26`, Java 17, and GGUF `Q4_K_M` models), with **MediaPipe LLM Inference (`tasks-genai`, Apache-2.0, API 28+)** as a gated fallback. Initial target models: `Qwen2.5-0.5B-Instruct` (4 GB RAM), `Qwen2.5-1.5B-Instruct` (6 GB RAM), and `Qwen2.5-1.5B/3B-Instruct` (8 GB RAM) for Apache-2.0 English/Hindi/Bengali support (see `docs/PHASE_6_LOCAL_AI_RUNTIME_EVALUATION.md`).
- **Selected Offline Voice Pipeline (Phases 7, 13–15):** **`sherpa-onnx` v1.13.8 (Apache-2.0)** is the active offline ASR runtime (`SherpaOnnxAsrRuntimeBridge`, `OfflineRecognizer`, 16 kHz mono PCM16). Phase 14.5 live Vivo V2338 testing confirmed **Whisper Tiny INT8 (`98.8 MiB`)** achieves **WER `0.00`** on English commands (`435 ms` decode) but **WER `1.00`** on Hindi and Bengali due to model-capacity Latin/English-script hallucinations. Phase 15 recommends **`sherpa-onnx-whisper-base` (INT8, ~197.9 MiB)** as the next practical multilingual test candidate for 6 GB devices (with **AI4Bharat IndicConformer INT8** as the Indic-specialized fallback if needed). **TTS** uses Android's built-in `TextToSpeech` (0 MB) primarily (see `docs/PHASE_7_OFFLINE_VOICE_PIPELINE_EVALUATION.md` and `docs/PHASE_15_MULTILINGUAL_ASR_ROOT_CAUSE_AND_MODEL_EVALUATION.md`).
- **Screen Understanding:** Combines Accessibility node-tree context and opt-in screen capture (subject to Android `AccessibilityService` and `MediaProjection` consent rules).
- **Risk-Tiered Confirmation:** Sensitive or destructive actions require explicit confirmation proportional to risk; ambiguous requests require clarification.
- **History & Broad Recently Deleted:**
  - Assistant conversation history retained locally for **30 days** (auto-pruned).
  - Broad **Recently Deleted** recovery vault covering photos, videos, documents, and user-selected folders (where Android storage permissions permit).
- **Independent Removability:** Packaged under an isolated boundary so the entire assistant can be removed cleanly without affecting existing Zez features.

---

## 2. Mandatory Model Storage Preflight Specification

Before downloading or installing any local AI/STT/wake-word model package, `ModelStoragePreflightManager` **must** execute this 15-step gate:

1. Identify exact model ID, variant, and version.
2. Display compressed download size.
3. Display expected unpacked/installed size.
4. Calculate temporary extraction/verification overhead (`tempOverheadBytes`).
5. Calculate total required free internal storage: `installedSize + tempOverheadBytes + safetyReserve`.
6. Query live available internal storage via `StatFs` on `context.getFilesDir()`.
7. Account for all other model files already installed in the assistant model directory.
8. Account for existing app data and user media/vault data.
9. **Hard-block** download/installation if `availableBytes < totalRequiredBytes`.
10. Present a clear, itemized storage-shortage explanation in the UI:
    - Model name & version
    - Download size
    - Expected installed size
    - Temporary installation requirement
    - Total estimated free-space requirement
    - Currently available internal storage
    - Result: `Installation blocked` (or `Ready to install`)
11. **Never** silently delete personal files, media, or Recently Deleted items to create space.
12. **Never** automatically delete another installed model to make room.
13. Verify downloaded archive SHA-256 checksum before extraction/activation.
14. Handle interrupted/cancelled downloads atomically in a staging folder and clean up incomplete temp files safely.
15. Re-run the `StatFs` storage check immediately before final extraction/activation.

- **Low-Storage Devices (64 GB / 128 GB):** Enforce a non-negotiable system safety floor (e.g., preserve at least 2 GB free internal storage post-install) and warn early when device storage is tight.

---

## 3. Resource Management & Lifecycle

- **Honest Standby Power Disclosure:** Continuous wake-word listening consumes measurable battery and CPU; the assistant **never** claims zero-power standby.
- **Wake-Word vs. Heavy Inference Separation:**
  - *Standby:* Lightweight wake-word detector only (~small fixed audio ring buffer, no LLM loaded in RAM).
  - *Active Turn:* Load STT/LLM only on wake/invocation; unload or demote on inactivity timeout (`onTrimMemory` / thermal warning / idle timer).
- **RAM, CPU & Device Tier Controls (4 GB / 6 GB / 8 GB RAM):**
  - **4 GB RAM devices:** Only lightweight wake-word + compact quantized models allowed; aggressive unload immediately after each turn or on `TRIM_MEMORY_RUNNING_LOW`; concurrent media/camera/heavy apps pause inference cleanly.
  - **6 GB RAM devices:** Standard quantized offline model with short idle unload timeout (e.g., 60–120s).
  - **8 GB+ RAM devices:** Full supported offline model tier with thermal/memory guardrails.
  - Monitor `PowerManager.getCurrentThermalStatus()` (API 29+) and `ActivityManager.MemoryInfo`; throttle or fall back to lighter/compact responses under `THERMAL_STATUS_MODERATE+` or low-memory pressure.
- **Storage Pressure (64 GB / 128 GB Storage):** Enforce the 15-step `ModelStoragePreflightManager` gate before any download, preserve a non-negotiable free-space floor, and auto-evict only expired 30-day assistant cache (never user media or other models) under OS storage pressure.
- **Background, Reboot & Concurrent App Usage:** Foreground service with `microphone` type (and `mediaProjection` only during active screen-capture turns), user-visible pause/mute toggle, Doze/battery-optimization guidance, audio-focus ducking/yield when YMusic or phone/VoIP calls become active, and `BOOT_COMPLETED` opt-in restoration only if continuous listening was explicitly enabled by the user.

---

## 4. Security & Privacy Architecture

- **No Arbitrary Execution:** Zero `Runtime.exec`, shell invocation, reflection-based arbitrary Java calls, or dynamic code loading from model output.
- **Validated Structured Action Schema:** Model output must parse into a strict allowlisted `AssistantAction` (`type`, typed parameters, `riskTier`), validated against permissions and bounds before execution.
- **Confirmation & Clarification:** High-risk actions (deletes, sending messages/calls, modifying alarms/settings, online requests) require explicit UI/voice confirmation; ambiguous targets trigger clarification.
- **Recoverable Deletion:** File deletions route through the local Recently Deleted vault where Android Scoped Storage / SAF permits, never silent permanent wipes.
- **Zero Automatic Upload:** Microphone audio, screen captures, contacts, and files remain strictly local by default; no background telemetry or cloud upload.
- **Log Redaction:** Diagnostic logs strip PII, transcripts, file paths, and tokens.
- **Verifiable Receipts:** Every executed action returns a structured result receipt (`success`, `affectedItems`, `undoAvailable`).

---

## 5. Independent Module Design & Removal Strategy

### Package & Dependency Direction

```text
com.zez.manager.ZezManagerApplication  ──▶  AssistantModule.init(this)
                                                 │
com.zez.manager.assistant.*  (self-contained)    ▼
  ├── api/           (AssistantEntryPoint, NoOpAssistantEntryPoint, AssistantEngine, AssistantModule, AssistantNavigationRouter)
  ├── config/        (AssistantConfig)
  ├── storage/       (ModelStoragePreflightManager, AndroidStatFsStorageProvider, AssistantStoragePaths)
  ├── history/       (AssistantHistoryStore, HistoryStorageBackend, SqliteAssistantHistoryBackend,
  │                   AssistantConversation, AssistantMessage — zez_assistant_history.db, 30-day retention)
  ├── runtime/       (LocalLlmRuntime, UnavailableLocalLlmRuntime, InferenceConfig, DeviceProfile, ModelDescriptor)
  ├── reasoning/     (AssistantReasoningEngine, StructuredResponseValidator, PromptBuilder, AssistantResponse, ActionProposal)
  ├── orchestration/ (AssistantOrchestrator — conversation, context-window, and fallback coordination)
  ├── actions/       (ActionRegistry, ActionValidator, ActionConfirmationManager, ActionExecutor,
  │                   ContactResolver, AndroidActionPlatformBridge, ActionAuditLog)
  ├── ui/            (AssistantActivity, AssistantChatController, AssistantChatAdapter)
  ├── screen/        (ScreenCaptureCoordinator, AndroidScreenCaptureBridge, AssistantScreenCaptureService, ScreenCaptureState)
  ├── privacy/       (ScreenPrivacyFilter, ScreenContextSession — ephemeral fail-closed context)
  ├── accessibility/ (AccessibilityContextProvider, DefaultAccessibilityContextProvider, ScreenNodeInfo)
  ├── recovery/      (RecoveryManager, TrashRepository, JsonFileTrashRepository, AndroidRecoveryStorageBridge)
  └── voice/         (Implemented Phases 13–14.5: AndroidAudioRecorder, AssistantRecordingController,
                     OfflineAsrSpeechRecognizer, SherpaOnnxAsrRuntimeBridge, AsrModelManager, AsrModelCatalog)
```

- **Strict Dependency Rule:** Existing packages (`music`, `alarm`, `gallery`, `location`, `controller`, `service`, `observer`, `receiver`, `util`, `theme`) **must never** import `com.zez.manager.assistant.*`. All integration happens through a thin adapter/interface (`AssistantEntryPoint` / `AssistantModule.init(this)`) registered in `ZezManagerApplication` (and future `MainActivity` when UI is added).

### Complete Removal Strategy

To remove the assistant cleanly in the future without touching existing Zez functionality:
1. Delete `Zez/app/src/main/java/com/zez/manager/assistant/`.
2. Remove assistant XML layouts/strings (`res/layout/assistant_*`, `res/xml/assistant_accessibility_config.xml`) and assistant `<service>` / `<activity>` entries from `Zez/app/src/main/AndroidManifest.xml`.
3. Swap `AssistantEntryPoint` binding in `MainActivity` / `ZezManagerApplication` to `NoOpAssistantEntryPoint` (or remove the single menu/button hook).
4. Remove assistant-only Gradle dependencies (if any were added in future phases).
- **Guarantee:** `music`, `alarm`, `gallery`, `location`, `contacts`, `call-log`, `backend sync`, existing navigation, and existing notifications continue compiling and running with zero behavioral impact.

# ZEZ Phase 3 — Assistant Architecture, Android Feasibility & Technical Validation Report

**Repository:** `https://github.com/SayanBasani/ZEZ.git`  
**Branch:** `main`  
**Baseline Commit:** `316495d`  
**Target Application:** Zez (`Zez/` — `com.zez.manager`, `minSdk 26`, `targetSdk 34`, `compileSdk 34`, Java 17)  
**Scope:** Feasibility audit & implementation plan only (no assistant code, permissions, dependencies, or models added).

---

## 1. Executive Summary

The ZEZ Assistant can be built cleanly as an isolated, independently removable subsystem (`com.zez.manager.assistant`) inside `Zez/` without modifying `QuackyAndroid/` or weakening existing Zez features (`Music`, `Alarms`, `Gallery`, `Call-Log Sync`, `Notifications`, `Location`). However, Android 10–16 platform restrictions impose hard boundaries on continuous background microphone listening, screen capture, WhatsApp automation, and cross-app file recovery that must be respected by design.

---

## 2. Platform Feasibility Table

| Domain / Capability | Feasible? | Min API | FGS / Special Consent | Works in Other Apps? | Screen-Off? | Implementation Approach & Fallback |
| :--- | :---: | :---: | :--- | :---: | :---: | :--- |
| **A. Continuous Wake-Word** | **Yes (with FGS)** | API 26 (29+ full) | `microphone` FGS + runtime `RECORD_AUDIO` + visible mic notification | **Yes** (while FGS active & not OEM-killed) | **Restricted** (Doze/OEMs may throttle; audio-focus yield during calls) | Lightweight wake-word detector in FGS with pause/mute toggle; fallback: tap-to-talk button in Zez. |
| **A. Wake-Word Enrollment** | **Yes** | API 26 | `RECORD_AUDIO` | N/A (in-app) | No | Record 3–5 sample phrases locally, compute acoustic template/threshold, test match score before enabling. |
| **A. Offline STT & Lang Detect (EN/HI/BN)** | **Partial / Engine-Dependent** | API 26 (29+ preferred) | `RECORD_AUDIO` | Yes (via FGS) | No | On-device ASR (e.g., Sherpa-ONNX / Whisper-tiny/small multilingual) + script/phoneme lang-ID. Android `SpeechRecognizer` offline packs vary by OEM/device; fallback: explicit language selector. |
| **A. Offline TTS (EN/HI/BN, M/F)** | **Yes (OEM-Dependent)** | API 26 | None | Yes | Yes (audio) | Android `TextToSpeech` `Voice` enumeration (`isNetworkConnectionRequired() == false`, gender/locale filter); fallback: default locale offline voice or text-only response. |
| **B. Local AI Models & Inference** | **Yes (Tiered)** | API 29+ (64-bit ARMv8) | Optional `dataSync` FGS during model download | Yes (on invoke) | N/A | Quantized GGUF/ONNX small SLM loaded on demand, unloaded on idle/memory/thermal pressure. Mandatory 15-step `ModelStoragePreflightManager` gate. |
| **C. Accessibility Screen Context** | **Yes (Strict Disclosure)** | API 26 (29+ preferred) | User must manually enable `AccessibilityService` in System Settings | **Yes** | No | Read `AccessibilityNodeInfo` text/hierarchy on demand only; **cannot** read `FLAG_SECURE` banking/DRM windows or custom Canvas/WebView without semantics. |
| **C. MediaProjection Screen Capture** | **Yes (Per-Session Consent)** | API 29+ (API 34+ strict) | `mediaProjection` FGS + OS consent dialog per session (API 34+ invalidates reused tokens) | **Yes** | No | Capture single frame on explicit command, run local OCR/vision, discard frame immediately; fallback: Accessibility text only. |
| **D. App Launch / Calls / Alarms / Zez Nav / Media** | **Yes** | API 26 | `CALL_PHONE` (if direct call) or none (`ACTION_DIAL`); `READ_CONTACTS` | **Yes** | Partial | PackageManager query + `Intent`; Zez internal tabs/alarms/music via thin controller bridge; ambiguous targets trigger clarification. |
| **D. Messages & WhatsApp** | **Partial (Intent-Only)** | API 26 | None (`ACTION_SENDTO` / `ACTION_VIEW` `wa.me`) | Opens external app | No | Zez has no internal chat UI. Can pre-fill recipient & text via Intent and open SMS/WhatsApp; **user must tap Send** (silent WhatsApp send without Accessibility automation is unsupported/fragile). |
| **E. Recently Deleted & Recovery** | **Partial (Scoped)** | API 29+ (`MediaStore` / SAF) | Media permissions / SAF folder grant | N/A | N/A | **Can recover:** files deleted by Zez or moved into Zez's `recently_deleted` vault (photos, videos, docs, SAF-granted folders) with 30-day auto-expiry. **Cannot recover:** files permanently deleted by third-party apps or inside other apps' private `/data/data/` directories. |
| **F. Reboot Resume & Background** | **Partial (OEM-Dependent)** | API 26 (34+ FGS rules) | `RECEIVE_BOOT_COMPLETED` (user opt-in only) | Yes | Partial | Android 14+ restricts starting `microphone` FGS directly from `BOOT_COMPLETED` without prior user exemption/notification; show opt-in "Tap to resume listening" notification if OS blocks direct FGS start. |

---

## 3. Android API & Permission Matrix

| Permission / Capability | Min API | Grant Type | Current `Zez` Status | Required For |
| :--- | :---: | :--- | :--- | :--- |
| `RECORD_AUDIO` | 26 | Runtime Dangerous | Not declared | Wake-word & voice input |
| `FOREGROUND_SERVICE_MICROPHONE` | 34 | Manifest + `RECORD_AUDIO` + active FGS | Not declared | Continuous mic listening in FGS |
| `FOREGROUND_SERVICE_MEDIA_PROJECTION` | 34 | Manifest + `MediaProjection` consent | Not declared | On-demand screen capture |
| `BIND_ACCESSIBILITY_SERVICE` | 26 | Special System Settings Toggle | Not declared | Screen UI node reading |
| `CALL_PHONE` (or `ACTION_DIAL` w/o perm) | 26 | Runtime (`CALL_PHONE`) / None (`ACTION_DIAL`) | Not declared | Direct call vs dialer prefill |
| `READ_CONTACTS` | 26 | Runtime Dangerous | **Already declared** | Contact name disambiguation |
| `RECEIVE_BOOT_COMPLETED` | 26 | Normal | **Already declared** | Opt-in post-reboot restore |
| `READ_MEDIA_IMAGES/VIDEO/AUDIO` | 33 | Runtime Dangerous | **Already declared** | Gallery & Recently Deleted |

---

## 4. Device Compatibility Matrix *(Engineering Estimates — Physical Benchmarking Required)*

| Device Profile | RAM | Storage | Recommended Model Tier | Est. Free RAM (After OS) | Wake-Word & STT | Local LLM Reasoning | Concurrent App & Thermal Risk | Features Reduced / Disabled |
| :--- | :---: | :---: | :--- | :---: | :--- | :--- | :--- | :--- |
| **Low-end** | **4 GB** | **64 GB** | Ultra-compact `<= 0.5B–1B` Q4 (`~400–800 MB` disk) | `~1.0–1.4 GB` | Feasible (unload LLM during standby) | Tight; short context (`<= 512–1024` tokens), single-turn unload | **High:** OS LMK may kill background apps/FGS; rapid thermal throttling | Disable concurrent LLM + screen capture; disable auto-keep-warm in RAM |
| **Entry-level** | **6 GB** | **64 / 128 GB** | Compact `1B–1.7B` Q4 (`~0.8–1.3 GB` disk) | `~2.0–2.6 GB` | Feasible | Feasible (`1024–2048` context), 60s idle unload | **Medium:** 64 GB storage tight with user media; moderate heat on long sessions | Enforce strict storage floor on 64 GB; throttle on `THERMAL_STATUS_MODERATE` |
| **Mid-range** | **8 GB** | **128 GB** | Standard `1.5B–3B` Q4 (`~1.1–2.0 GB` disk) | `~3.2–4.2 GB` | Feasible | Smooth (`2048+` context), 120s idle unload | **Low–Medium:** Good multitasking; sustained inference still warms device | Auto-unload on `TRIM_MEMORY_RUNNING_LOW` or thermal warning |

---

## 5. Model Storage Preflight Design

Enforced by `ModelStoragePreflightManager` before **any** model download or extraction:
1. Read verified manifest metadata (`modelId`, `version`, `downloadBytes`, `installedBytes`, `tempExtractBytes`, `sha256`).
2. Compute `totalRequired = installedBytes + tempExtractBytes + safetyMarginBytes` (e.g., `2 GB` OS safety floor).
3. Query `StatFs(context.getFilesDir().getAbsolutePath()).getAvailableBytes()`, plus sum already-installed models and Zez app/vault usage.
4. **Hard-block** download if `availableBytes < totalRequired`, displaying the itemized breakdown (`Download size`, `Expected installed size`, `Temporary requirement`, `Total required`, `Available storage`, `Result: Installation blocked`).
5. Never silently delete user files or other models; verify SHA-256 post-download; clean up staging temp files on failure; re-check `StatFs` immediately before final activation.

---

## 6. Resource & Performance Risks

- **Battery & Wake-Word Standby:** Continuous microphone DSP/CPU sampling is **never** zero-power; must expose a clear standby power notice, pause/mute toggle, and automatic pause during active phone/VoIP calls or YMusic recording conflicts.
- **OEM Background Killers (vivo, Xiaomi, Oppo, Samsung):** Aggressive battery managers may kill FGS/boot receivers regardless of manifest flags; provide non-intrusive battery optimization guidance and graceful recovery on next open.
- **Thermal Throttling:** Prolonged LLM decoding heats mid/low-end SoCs; monitor `PowerManager.getCurrentThermalStatus()` (API 29+) and cap token generation / unload model on thermal pressure.

---

## 7. Security & Privacy Decisions

- **No Arbitrary Execution:** Zero `Runtime.exec`, reflection-based arbitrary Java calls, or dynamic code loading from model output. All model outputs map to a strict allowlisted `AssistantAction` schema validated before execution.
- **Sensitive Action Confirmation & Clarification:** Destructive file actions, calls, messages, alarm deletions, and online requests require explicit confirmation; ambiguous contacts/files trigger clarification.
- **Online Processing:** Strictly **off by default**; every online request requires **explicit per-request user authorization** with clear UI notice of what leaves the device.
- **Local Conversation Storage:** Stored locally with **30-day automatic expiry** + instant user delete-all control.
- **Permission Revocation:** Handle revoked `RECORD_AUDIO`, `Accessibility`, `MediaProjection`, or storage permissions gracefully without crashing (stop affected service and surface re-enable prompt).

---

## 8. Assistant Isolation Assessment

- **Package Boundary:** `com.zez.manager.assistant.*` with `AssistantEntryPoint` interface (and `NoOpAssistantEntryPoint`). Existing Zez modules (`music`, `alarm`, `gallery`, `location`, `service`, `controller`, `util`, `theme`) **never** import `assistant.*`.
- **Shared Files Requiring Thin Hooks Only:**
  1. `Zez/app/build.gradle` — marked `BEGIN/END ZEZ ASSISTANT` dependency block (none added yet).
  2. `Zez/app/src/main/AndroidManifest.xml` — marked `BEGIN/END ZEZ ASSISTANT` permissions/services/receivers block.
  3. `Zez/app/src/main/java/com/zez/manager/ZezManagerApplication.java` — single `AssistantModule.init(this)` line (same pattern as `LocationModule.init(this)`).
  4. `Zez/app/src/main/java/com/zez/manager/MainActivity.java` — single `AssistantEntryPoint` UI trigger.
- **Removal Completeness:** `docs/ASSISTANT_REMOVAL_GUIDE.md` updated with `ZezManagerApplication.java`, `FOREGROUND_SERVICE_MEDIA_PROJECTION`, and `CALL_PHONE` entries. True removability will be verified on a disposable copy once Phase 4+ code exists.

---

## 9. Unresolved Questions (Require Decision Before Phase 4 / Model Integration)

1. **Local LLM Runtime:** Choice of native JNI inference library (`llama.cpp` AAR vs MediaPipe LLM Inference vs ONNX Runtime GenAI) and exact verified model catalog URLs/checksums.
2. **Wake-Word & Offline Multilingual ASR Engine:** Choice of offline wake-word + EN/HI/BN STT library (e.g., Sherpa-ONNX / Vosk vs Picovoice Porcupine licensing) — note Android's built-in offline `SpeechRecognizer` does not reliably ship Bengali/Hindi packs across all devices.
3. **Call Action Mode:** `ACTION_DIAL` (zero extra permission, user taps Call) vs `CALL_PHONE` (direct call with runtime permission + confirmation).
4. **WhatsApp Action Scope:** Prefilled `Intent` handoff (safe, reliable) vs Accessibility-assisted send (fragile across WhatsApp UI updates — not recommended).

---

## 10. Recommended Implementation Sequence

| Phase | Objective | Key Deliverables & Prerequisites | Acceptance Criteria |
| :---: | :--- | :--- | :--- |
| **Phase 4** | **Isolated Assistant Shell & Storage Preflight** | `com.zez.manager.assistant.api`, `NoOpAssistantEntryPoint`, `ModelStoragePreflightManager`, `AssistantHistoryStore` (30-day retention), `AssistantSettings`, unit tests | Preflight blocks insufficient storage (`StatFs`), 30-day retention prunes expired rows, existing Zez tests/features 100% unaffected |
| **Phase 5** | **Voice I/O & Wake-Word Pipeline** | Offline TTS (EN/HI/BN voice selector), STT + language detection, wake-word enrollment & FGS with pause/mute & call-ducking *(Prereq: Phase 4 + Question #2 resolved)* | Wake-word + voice turn works in EN/HI/BN with visible mic indicator and clean FGS stop |
| **Phase 6** | **Local Model Manager & Action Router** | Verified model download/SHA-256/cleanup, inference runtime, `StructuredActionValidator`, Zez Music/Alarm/Gallery/Call/App actions + confirmation *(Prereq: Phase 4 + Question #1 & #3 resolved)* | Corrupted downloads rejected, thermal/RAM unload works, zero arbitrary execution |
| **Phase 7** | **Screen Context & Broad Recently Deleted** | `AssistantAccessibilityService` + on-demand `MediaProjection` OCR (API 29+), `RecentlyDeletedManager` (30-day vault + restore) *(Prereq: Phase 6)* | Explicit consent enforced, `FLAG_SECURE` respected, scoped-storage restore verified |
| **Phase 8** | **Disposable-Copy Removal & Physical Device Matrix** | Test removal checklist on disposable copy + benchmark 4 GB / 6 GB / 8 GB devices | Removal leaves Zez building & passing all tests cleanly |

---

## 11. Phase 4 Entry Criteria

1. User review and explicit approval of this Phase 3 report and `docs/ZEZ_ASSISTANT_ARCHITECTURE.md`.
2. Confirmation on `ACTION_DIAL` vs `CALL_PHONE` and prefilled-Intent messaging (Questions #3 & #4).
3. *(Optional for Phase 4, mandatory before Phase 5/6)* Selection of native inference & multilingual ASR/wake-word libraries (Questions #1 & #2).

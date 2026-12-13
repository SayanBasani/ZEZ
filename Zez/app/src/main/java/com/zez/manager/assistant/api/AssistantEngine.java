package com.zez.manager.assistant.api;

/**
 * Future local AI inference engine boundary.
 * Runtime selection (e.g., llama.cpp / MediaPipe / ONNX) is intentionally deferred beyond Phase 4.
 */
public interface AssistantEngine {
    boolean isEngineReady();
    String getEngineId();
}

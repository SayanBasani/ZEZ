package com.zez.manager.assistant.runtime;

import com.zez.manager.assistant.history.AssistantMessage;

import java.util.List;

/**
 * Honest default runtime used until native llama.cpp JNI binaries and a verified
 * local model are integrated in a subsequent phase.
 */
public final class UnavailableLocalLlmRuntime implements LocalLlmRuntime {
    private static final String ENGINE_ID = "unavailable-no-native-runtime";

    @Override
    public boolean isEngineReady() {
        return false;
    }

    @Override
    public String getEngineId() {
        return ENGINE_ID;
    }

    @Override
    public RuntimeStatus getStatus() {
        return RuntimeStatus.UNAVAILABLE_NO_RUNTIME;
    }

    @Override
    public boolean isModelAvailable(ModelDescriptor model) {
        return false;
    }

    @Override
    public boolean loadModel(ModelDescriptor model, InferenceConfig config) {
        return false;
    }

    @Override
    public RuntimeInferenceResult generate(
            String systemPrompt,
            List<AssistantMessage> contextMessages,
            String userPrompt,
            InferenceConfig config,
            CancellationToken cancellationToken,
            LlmInferenceListener streamListener) {
        if (cancellationToken != null && cancellationToken.isCancelled()) {
            return RuntimeInferenceResult.cancelled();
        }
        return RuntimeInferenceResult.failure(
                RuntimeStatus.UNAVAILABLE_NO_RUNTIME,
                "No local AI runtime is installed yet.");
    }

    @Override
    public void unloadModel() {
        // Nothing loaded
    }

    @Override
    public void onMemoryPressure(int trimLevel) {
        // Nothing loaded
    }
}

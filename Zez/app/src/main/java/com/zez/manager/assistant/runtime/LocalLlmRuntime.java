package com.zez.manager.assistant.runtime;

import com.zez.manager.assistant.api.AssistantEngine;
import com.zez.manager.assistant.history.AssistantMessage;

import java.util.List;

/**
 * Runtime abstraction isolating assistant reasoning from specific native LLM engines
 * (e.g., future llama.cpp Android JNI integration).
 */
public interface LocalLlmRuntime extends AssistantEngine {
    RuntimeStatus getStatus();

    boolean isModelAvailable(ModelDescriptor model);

    boolean loadModel(ModelDescriptor model, InferenceConfig config);

    RuntimeInferenceResult generate(
            String systemPrompt,
            List<AssistantMessage> contextMessages,
            String userPrompt,
            InferenceConfig config,
            CancellationToken cancellationToken,
            LlmInferenceListener streamListener);

    void unloadModel();

    void onMemoryPressure(int trimLevel);
}

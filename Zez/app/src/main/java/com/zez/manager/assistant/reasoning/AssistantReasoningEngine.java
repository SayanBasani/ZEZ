package com.zez.manager.assistant.reasoning;

import com.zez.manager.assistant.history.AssistantMessage;
import com.zez.manager.assistant.runtime.CancellationToken;
import com.zez.manager.assistant.runtime.InferenceConfig;
import com.zez.manager.assistant.runtime.LlmInferenceListener;
import com.zez.manager.assistant.runtime.LocalLlmRuntime;
import com.zez.manager.assistant.runtime.ModelDescriptor;
import com.zez.manager.assistant.runtime.RuntimeInferenceResult;
import com.zez.manager.assistant.runtime.RuntimeStatus;

import java.util.List;

/**
 * Coordinates prompt construction, runtime invocation, structured response validation,
 * and device-profile post-turn unloading.
 */
public final class AssistantReasoningEngine {
    private final LocalLlmRuntime runtime;

    public AssistantReasoningEngine(LocalLlmRuntime runtime) {
        this.runtime = runtime;
    }

    public AssistantResponse reason(
            String userText,
            AssistantLanguage resolvedLanguage,
            List<AssistantMessage> contextMessages,
            ModelDescriptor activeModel,
            InferenceConfig config,
            CancellationToken cancellationToken,
            LlmInferenceListener streamListener) {
        AssistantLanguage lang = resolvedLanguage != null ? resolvedLanguage : AssistantLanguage.UNKNOWN;

        if (cancellationToken != null && cancellationToken.isCancelled()) {
            return AssistantResponse.cancelled(lang);
        }
        if (runtime == null) {
            return AssistantResponse.runtimeUnavailable("Local AI runtime is not configured.", lang);
        }

        RuntimeStatus status = runtime.getStatus();
        if (status == RuntimeStatus.UNAVAILABLE_NO_RUNTIME) {
            return AssistantResponse.runtimeUnavailable("No local AI runtime is installed yet.", lang);
        }
        if (status == RuntimeStatus.UNAVAILABLE_NO_MODEL || activeModel == null || !runtime.isModelAvailable(activeModel)) {
            return AssistantResponse.runtimeUnavailable("No offline AI model is installed.", lang);
        }
        if (!activeModel.compatible || status == RuntimeStatus.INCOMPATIBLE_MODEL) {
            return AssistantResponse.runtimeUnavailable("Selected local model is incompatible with this device.", lang);
        }

        InferenceConfig effectiveConfig = config != null ? config : InferenceConfig.forDeviceProfile(null);

        try {
            if (status != RuntimeStatus.READY) {
                boolean loaded = runtime.loadModel(activeModel, effectiveConfig);
                if (!loaded) {
                    return AssistantResponse.recoverableError("Failed to load local AI model.", lang);
                }
            }

            if (cancellationToken != null && cancellationToken.isCancelled()) {
                return AssistantResponse.cancelled(lang);
            }

            String systemPrompt = PromptBuilder.buildSystemPrompt(lang);
            RuntimeInferenceResult inferenceResult = runtime.generate(
                    systemPrompt,
                    contextMessages,
                    userText,
                    effectiveConfig,
                    cancellationToken,
                    streamListener);

            if (inferenceResult == null) {
                return AssistantResponse.recoverableError("Runtime returned null inference result.", lang);
            }
            if (inferenceResult.cancelled) {
                return AssistantResponse.cancelled(lang);
            }
            if (!inferenceResult.success) {
                if (inferenceResult.runtimeStatus == RuntimeStatus.UNAVAILABLE_NO_RUNTIME
                        || inferenceResult.runtimeStatus == RuntimeStatus.UNAVAILABLE_NO_MODEL
                        || inferenceResult.runtimeStatus == RuntimeStatus.INCOMPATIBLE_MODEL) {
                    return AssistantResponse.runtimeUnavailable(inferenceResult.errorMessage, lang);
                }
                return AssistantResponse.recoverableError(
                        inferenceResult.errorMessage != null ? inferenceResult.errorMessage : "Inference failed.",
                        lang);
            }

            return StructuredResponseValidator.parseAndValidate(inferenceResult.rawOutput, lang);
        } catch (Exception ex) {
            return AssistantResponse.recoverableError("Assistant reasoning error: " + ex.getClass().getSimpleName(), lang);
        } finally {
            if (effectiveConfig.unloadAfterTurn) {
                try {
                    runtime.unloadModel();
                } catch (Exception ignored) {
                    // Best-effort unload
                }
            }
        }
    }

    public void onMemoryPressure(int trimLevel) {
        if (runtime != null) {
            runtime.onMemoryPressure(trimLevel);
        }
    }

    public void unload() {
        if (runtime != null) {
            runtime.unloadModel();
        }
    }
}

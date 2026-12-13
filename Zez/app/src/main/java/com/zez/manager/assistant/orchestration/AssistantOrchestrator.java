package com.zez.manager.assistant.orchestration;

import com.zez.manager.assistant.history.AssistantConversation;
import com.zez.manager.assistant.history.AssistantHistoryStore;
import com.zez.manager.assistant.history.AssistantMessage;
import com.zez.manager.assistant.reasoning.AssistantLanguage;
import com.zez.manager.assistant.reasoning.AssistantReasoningEngine;
import com.zez.manager.assistant.reasoning.AssistantResponse;
import com.zez.manager.assistant.reasoning.PromptBuilder;
import com.zez.manager.assistant.reasoning.ResponseStatus;
import com.zez.manager.assistant.runtime.CancellationToken;
import com.zez.manager.assistant.runtime.InferenceConfig;
import com.zez.manager.assistant.runtime.LlmInferenceListener;
import com.zez.manager.assistant.runtime.ModelDescriptor;

import java.util.List;

/**
 * Isolated top-level conversation orchestrator for the ZEZ Assistant.
 * Coordinates history persistence, 30-day pruning, context-window preparation,
 * multilingual resolution, and reasoning without executing Android actions.
 */
public final class AssistantOrchestrator {
    private final AssistantHistoryStore historyStore;
    private final AssistantReasoningEngine reasoningEngine;
    private volatile ModelDescriptor activeModel;
    private volatile InferenceConfig inferenceConfig;

    public AssistantOrchestrator(
            AssistantHistoryStore historyStore,
            AssistantReasoningEngine reasoningEngine,
            InferenceConfig inferenceConfig) {
        this.historyStore = historyStore;
        this.reasoningEngine = reasoningEngine;
        this.inferenceConfig = inferenceConfig != null ? inferenceConfig : InferenceConfig.forDeviceProfile(null);
    }

    public void setActiveModel(ModelDescriptor activeModel) {
        this.activeModel = activeModel;
    }

    public void setInferenceConfig(InferenceConfig inferenceConfig) {
        if (inferenceConfig != null) {
            this.inferenceConfig = inferenceConfig;
        }
    }

    public synchronized AssistantResponse processUserMessage(
            String conversationId,
            String rawUserText,
            AssistantLanguage explicitLanguageOverride,
            long nowMs,
            CancellationToken cancellationToken,
            LlmInferenceListener streamListener) {
        AssistantLanguage resolvedLang = AssistantLanguage.detect(rawUserText, explicitLanguageOverride);

        if (cancellationToken != null && cancellationToken.isCancelled()) {
            return AssistantResponse.cancelled(resolvedLang);
        }
        if (rawUserText == null || rawUserText.trim().isEmpty()) {
            return AssistantResponse.recoverableError("Message cannot be empty.", resolvedLang);
        }
        if (conversationId == null || conversationId.trim().isEmpty()) {
            return AssistantResponse.recoverableError("Conversation ID is required.", resolvedLang);
        }

        // Preserve original user text untouched
        String originalText = rawUserText;

        List<AssistantMessage> historyBeforeTurn = java.util.Collections.emptyList();
        if (historyStore != null) {
            historyStore.pruneExpired(nowMs);
            AssistantConversation conv = historyStore.getConversation(conversationId);
            if (conv == null) {
                return AssistantResponse.recoverableError("Conversation not found.", resolvedLang);
            }
            historyBeforeTurn = historyStore.getMessages(conversationId);
            if (!isDuplicateTrailingUserMessage(historyBeforeTurn, originalText)) {
                historyStore.addMessage(
                        conversationId,
                        AssistantMessage.ROLE_USER,
                        originalText,
                        resolvedLang.tag,
                        nowMs);
            }
        }

        List<AssistantMessage> contextWindow = PromptBuilder.selectContextWindow(historyBeforeTurn, inferenceConfig);

        if (reasoningEngine == null) {
            return AssistantResponse.runtimeUnavailable("Assistant reasoning engine is unavailable.", resolvedLang);
        }

        AssistantResponse response = reasoningEngine.reason(
                originalText,
                resolvedLang,
                contextWindow,
                activeModel,
                inferenceConfig,
                cancellationToken,
                streamListener);

        if (historyStore != null && shouldPersistReply(response)) {
            historyStore.addMessage(
                    conversationId,
                    AssistantMessage.ROLE_ASSISTANT,
                    response.replyText,
                    response.language.tag,
                    nowMs + 1L);
        }

        return response;
    }

    public void onMemoryPressure(int trimLevel) {
        if (reasoningEngine != null) {
            reasoningEngine.onMemoryPressure(trimLevel);
        }
    }

    public void shutdown() {
        if (reasoningEngine != null) {
            reasoningEngine.unload();
        }
    }

    private static boolean isDuplicateTrailingUserMessage(List<AssistantMessage> history, String userText) {
        if (history == null || history.isEmpty()) return false;
        AssistantMessage last = history.get(history.size() - 1);
        return last != null
                && AssistantMessage.ROLE_USER.equals(last.role)
                && userText.equals(last.content);
    }

    private static boolean shouldPersistReply(AssistantResponse response) {
        if (response == null || response.replyText.trim().isEmpty()) {
            return false;
        }
        return response.status == ResponseStatus.CONVERSATION
                || response.status == ResponseStatus.CLARIFICATION
                || response.status == ResponseStatus.SAFE_REFUSAL
                || response.status == ResponseStatus.PROPOSED_ACTION;
    }
}

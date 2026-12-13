package com.zez.manager.assistant.orchestration;

import com.zez.manager.assistant.actions.ActionConfirmationManager;
import com.zez.manager.assistant.actions.ActionExecutionResult;
import com.zez.manager.assistant.actions.ActionExecutor;
import com.zez.manager.assistant.actions.ActionValidator;
import com.zez.manager.assistant.actions.ValidatedAction;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Isolated top-level conversation orchestrator for the ZEZ Assistant.
 * Coordinates history persistence, 30-day pruning, context-window preparation,
 * multilingual resolution, reasoning, and safe action validation/execution.
 */
public final class AssistantOrchestrator {
    private final AssistantHistoryStore historyStore;
    private final AssistantReasoningEngine reasoningEngine;
    private final ActionValidator actionValidator;
    private final ActionConfirmationManager confirmationManager;
    private final ActionExecutor actionExecutor;
    private final Map<String, ValidatedAction> pendingValidatedActions = new HashMap<>();
    private volatile ModelDescriptor activeModel;
    private volatile InferenceConfig inferenceConfig;

    public AssistantOrchestrator(
            AssistantHistoryStore historyStore,
            AssistantReasoningEngine reasoningEngine,
            InferenceConfig inferenceConfig) {
        this(historyStore, reasoningEngine, inferenceConfig, null, null, null);
    }

    public AssistantOrchestrator(
            AssistantHistoryStore historyStore,
            AssistantReasoningEngine reasoningEngine,
            InferenceConfig inferenceConfig,
            ActionValidator actionValidator,
            ActionConfirmationManager confirmationManager,
            ActionExecutor actionExecutor) {
        this.historyStore = historyStore;
        this.reasoningEngine = reasoningEngine;
        this.inferenceConfig = inferenceConfig != null ? inferenceConfig : InferenceConfig.forDeviceProfile(null);
        this.actionValidator = actionValidator;
        this.confirmationManager = confirmationManager;
        this.actionExecutor = actionExecutor;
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

        if (response != null
                && response.status == ResponseStatus.PROPOSED_ACTION
                && response.proposal != null
                && actionValidator != null
                && actionExecutor != null) {
            response = handleProposedAction(response, nowMs);
        }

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

    public synchronized ActionExecutionResult confirmAndExecuteAction(String actionHash, long nowMs) {
        ValidatedAction action = pendingValidatedActions.get(actionHash);
        if (action == null || confirmationManager == null || actionExecutor == null) {
            return ActionExecutionResult.failure(
                    ActionExecutionResult.Outcome.STALE_OR_MODIFIED, null, "Pending action not found.");
        }
        if (!confirmationManager.confirm(actionHash, nowMs)) {
            return ActionExecutionResult.failure(
                    ActionExecutionResult.Outcome.STALE_OR_MODIFIED, action.actionType, "Confirmation expired or invalid.");
        }
        return actionExecutor.execute(action, nowMs);
    }

    public synchronized boolean cancelPendingAction(String actionHash) {
        if (confirmationManager == null || actionHash == null) return false;
        return confirmationManager.cancel(actionHash);
    }

    /**
     * Registers a synthetic {@link ValidatedAction} through the real {@link ActionConfirmationManager}
     * for debug-only UI confirmation verification. Does not bypass confirmation or auto-execute.
     */
    public synchronized void registerPendingActionForDebugVerification(ValidatedAction action) {
        if (action == null || confirmationManager == null) return;
        confirmationManager.registerPending(action);
        pendingValidatedActions.put(action.actionHash, action);
    }

    private AssistantResponse handleProposedAction(AssistantResponse response, long nowMs) {
        ActionValidator.ValidationResult validation = actionValidator.validate(response.proposal, nowMs);
        if (validation.status == ActionValidator.ValidationResult.Status.NEEDS_CLARIFICATION) {
            return AssistantResponse.clarification(validation.message, response.language, response.proposal);
        }
        if (validation.status == ActionValidator.ValidationResult.Status.PERMISSION_DENIED
                || validation.status == ActionValidator.ValidationResult.Status.UNSUPPORTED
                || validation.status == ActionValidator.ValidationResult.Status.INVALID) {
            return AssistantResponse.safeRefusal(validation.message, response.language);
        }
        ValidatedAction validated = validation.validatedAction;
        if (validated.requiresConfirmation()) {
            if (confirmationManager != null) {
                confirmationManager.registerPending(validated);
            }
            pendingValidatedActions.put(validated.actionHash, validated);
            return response.withActionState(
                    validated,
                    ActionExecutionResult.failure(
                            ActionExecutionResult.Outcome.CONFIRMATION_REQUIRED,
                            validated.actionType,
                            "User confirmation required."));
        }
        ActionExecutionResult execResult = actionExecutor.execute(validated, nowMs);
        return response.withActionState(validated, execResult);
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

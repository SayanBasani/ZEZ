package com.zez.manager.assistant.ui;

import com.zez.manager.assistant.actions.ActionExecutionResult;
import com.zez.manager.assistant.actions.ValidatedAction;
import com.zez.manager.assistant.api.AssistantEntryPoint;
import com.zez.manager.assistant.history.AssistantConversation;
import com.zez.manager.assistant.history.AssistantHistoryStore;
import com.zez.manager.assistant.history.AssistantMessage;
import com.zez.manager.assistant.orchestration.AssistantOrchestrator;
import com.zez.manager.assistant.reasoning.AssistantLanguage;
import com.zez.manager.assistant.reasoning.AssistantResponse;
import com.zez.manager.assistant.reasoning.ResponseStatus;
import com.zez.manager.assistant.runtime.CancellationToken;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java UI state controller for {@link AssistantActivity}.
 * Handles conversation switching, duplicate-submission prevention, runtime status,
 * and binding confirmations strictly to {@link ValidatedAction#actionHash}.
 */
public final class AssistantChatController {
    public static final class ChatUiMessage {
        public final String role;
        public final String text;
        public final boolean isStatusNotice;

        public ChatUiMessage(String role, String text, boolean isStatusNotice) {
            this.role = role;
            this.text = text != null ? text : "";
            this.isStatusNotice = isStatusNotice;
        }
    }

    private final AssistantEntryPoint entryPoint;
    private final AssistantHistoryStore historyStore;
    private final AssistantOrchestrator orchestrator;

    private String currentConversationId;
    private boolean processing;
    private CancellationToken activeCancellationToken;
    private ValidatedAction pendingAction;
    private ActionExecutionResult lastExecutionResult;
    private String lastSubmittedText;
    private final List<ChatUiMessage> visibleMessages = new ArrayList<>();

    public AssistantChatController(
            AssistantEntryPoint entryPoint,
            AssistantHistoryStore historyStore,
            AssistantOrchestrator orchestrator) {
        this.entryPoint = entryPoint;
        this.historyStore = historyStore;
        this.orchestrator = orchestrator;
    }

    public synchronized void restoreOrCreateConversation(String savedConversationId, long nowMs) {
        if (historyStore != null && savedConversationId != null && !savedConversationId.trim().isEmpty()) {
            AssistantConversation existing = historyStore.getConversation(savedConversationId);
            if (existing != null) {
                loadConversation(existing.conversationId);
                return;
            }
        }
        if (historyStore != null) {
            List<AssistantConversation> existingList = historyStore.listConversations();
            if (!existingList.isEmpty()) {
                loadConversation(existingList.get(0).conversationId);
                return;
            }
            AssistantConversation created = historyStore.createConversation("Assistant Chat", nowMs);
            if (created != null) {
                currentConversationId = created.conversationId;
                visibleMessages.clear();
            }
        }
    }

    public synchronized String startNewConversation(long nowMs) {
        cancelActiveRequest();
        pendingAction = null;
        lastExecutionResult = null;
        lastSubmittedText = null;
        visibleMessages.clear();
        if (historyStore != null) {
            AssistantConversation created = historyStore.createConversation("New Chat", nowMs);
            if (created != null) {
                currentConversationId = created.conversationId;
            }
        }
        return currentConversationId;
    }

    public synchronized void loadConversation(String conversationId) {
        if (conversationId == null || historyStore == null) return;
        AssistantConversation conv = historyStore.getConversation(conversationId);
        if (conv == null) return;
        currentConversationId = conversationId;
        pendingAction = null;
        lastExecutionResult = null;
        lastSubmittedText = null;
        visibleMessages.clear();
        List<AssistantMessage> stored = historyStore.getMessages(conversationId);
        for (AssistantMessage m : stored) {
            visibleMessages.add(new ChatUiMessage(m.role, m.content, false));
        }
    }

    public synchronized List<AssistantConversation> listConversations() {
        if (historyStore == null) return Collections.emptyList();
        return historyStore.listConversations();
    }

    public synchronized String getCurrentConversationId() {
        return currentConversationId;
    }

    public synchronized List<ChatUiMessage> getVisibleMessages() {
        return Collections.unmodifiableList(new ArrayList<>(visibleMessages));
    }

    public synchronized boolean isProcessing() {
        return processing;
    }

    public synchronized ValidatedAction getPendingAction() {
        return pendingAction;
    }

    public synchronized ActionExecutionResult getLastExecutionResult() {
        return lastExecutionResult;
    }

    public String getRuntimeStatusBannerText() {
        if (entryPoint == null || !entryPoint.isAvailable()) {
            return "Assistant unavailable (initialization fallback)";
        }
        if (processing) {
            return "Processing locally...";
        }
        return entryPoint.getStatusSummary();
    }

    public synchronized boolean canSubmit(String inputText) {
        if (processing || inputText == null || inputText.trim().isEmpty()) {
            return false;
        }
        String trimmed = inputText.trim();
        return !trimmed.equals(lastSubmittedText);
    }

    public synchronized AssistantResponse submitMessage(
            String rawInput,
            AssistantLanguage languageOverride,
            long nowMs) {
        if (processing || rawInput == null || rawInput.trim().isEmpty()) {
            return null;
        }
        String trimmed = rawInput.trim();
        if (trimmed.equals(lastSubmittedText)) {
            return null;
        }
        if (currentConversationId == null) {
            restoreOrCreateConversation(null, nowMs);
        }

        processing = true;
        lastSubmittedText = trimmed;
        pendingAction = null;
        lastExecutionResult = null;
        activeCancellationToken = new CancellationToken();
        visibleMessages.add(new ChatUiMessage(AssistantMessage.ROLE_USER, trimmed, false));

        try {
            if (orchestrator == null) {
                AssistantResponse unavailable = AssistantResponse.runtimeUnavailable(
                        "Assistant orchestrator is unavailable.", AssistantLanguage.ENGLISH);
                visibleMessages.add(new ChatUiMessage(
                        AssistantMessage.ROLE_ASSISTANT, unavailable.replyText, true));
                return unavailable;
            }

            AssistantResponse response = orchestrator.processUserMessage(
                    currentConversationId,
                    trimmed,
                    languageOverride,
                    nowMs,
                    activeCancellationToken,
                    null);

            if (response != null) {
                if (response.status == ResponseStatus.PROPOSED_ACTION && response.validatedAction != null) {
                    if (response.executionResult != null && response.executionResult.executed) {
                        lastExecutionResult = response.executionResult;
                    } else {
                        pendingAction = response.validatedAction;
                        lastExecutionResult = response.executionResult;
                    }
                }
                String display = !response.replyText.trim().isEmpty()
                        ? response.replyText
                        : (response.errorMessage != null ? response.errorMessage : response.status.name());
                boolean isNotice = response.fromFallback
                        || response.status == ResponseStatus.RUNTIME_UNAVAILABLE
                        || response.status == ResponseStatus.INVALID_MODEL_OUTPUT
                        || response.status == ResponseStatus.RECOVERABLE_ERROR
                        || response.status == ResponseStatus.CANCELLED;
                visibleMessages.add(new ChatUiMessage(AssistantMessage.ROLE_ASSISTANT, display, isNotice));
            }
            return response;
        } finally {
            processing = false;
            activeCancellationToken = null;
            // Allow future distinct submissions; duplicate consecutive identical submit remains guarded until next reply or edit
            lastSubmittedText = null;
        }
    }

    public synchronized void cancelActiveRequest() {
        if (activeCancellationToken != null) {
            activeCancellationToken.cancel();
        }
        processing = false;
    }

    public synchronized ActionExecutionResult confirmPendingAction(long nowMs) {
        if (pendingAction == null || orchestrator == null) {
            return ActionExecutionResult.failure(
                    ActionExecutionResult.Outcome.STALE_OR_MODIFIED, null, "No pending action to confirm.");
        }
        String hash = pendingAction.actionHash;
        ActionExecutionResult result = orchestrator.confirmAndExecuteAction(hash, nowMs);
        lastExecutionResult = result;
        pendingAction = null;
        return result;
    }

    public synchronized boolean cancelPendingAction() {
        if (pendingAction == null || orchestrator == null) {
            pendingAction = null;
            return false;
        }
        String hash = pendingAction.actionHash;
        boolean cancelled = orchestrator.cancelPendingAction(hash);
        pendingAction = null;
        lastExecutionResult = ActionExecutionResult.failure(
                ActionExecutionResult.Outcome.CANCELLED, null, "Action cancelled by user.");
        return cancelled;
    }

    public synchronized void presentSyntheticPendingActionForDebug(ValidatedAction action) {
        if (action == null || orchestrator == null) return;
        orchestrator.registerPendingActionForDebugVerification(action);
        pendingAction = action;
        lastExecutionResult = ActionExecutionResult.failure(
                ActionExecutionResult.Outcome.CONFIRMATION_REQUIRED,
                action.actionType,
                "User confirmation required.");
    }
}

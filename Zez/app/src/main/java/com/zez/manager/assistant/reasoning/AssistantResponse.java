package com.zez.manager.assistant.reasoning;

import com.zez.manager.assistant.actions.ActionExecutionResult;
import com.zez.manager.assistant.actions.ValidatedAction;

/**
 * Immutable structured response returned by the ZEZ Assistant reasoning layer.
 */
public final class AssistantResponse {
    public final ResponseStatus status;
    public final String replyText;
    public final AssistantLanguage language;
    public final ActionProposal proposal;
    public final ValidatedAction validatedAction;
    public final ActionExecutionResult executionResult;
    public final String errorMessage;
    public final boolean fromFallback;

    public AssistantResponse(
            ResponseStatus status,
            String replyText,
            AssistantLanguage language,
            ActionProposal proposal,
            String errorMessage,
            boolean fromFallback) {
        this(status, replyText, language, proposal, null, null, errorMessage, fromFallback);
    }

    public AssistantResponse(
            ResponseStatus status,
            String replyText,
            AssistantLanguage language,
            ActionProposal proposal,
            ValidatedAction validatedAction,
            ActionExecutionResult executionResult,
            String errorMessage,
            boolean fromFallback) {
        this.status = status != null ? status : ResponseStatus.RECOVERABLE_ERROR;
        this.replyText = replyText != null ? replyText : "";
        this.language = language != null ? language : AssistantLanguage.UNKNOWN;
        this.proposal = proposal;
        this.validatedAction = validatedAction;
        this.executionResult = executionResult;
        this.errorMessage = errorMessage;
        this.fromFallback = fromFallback;
    }

    public AssistantResponse withActionState(ValidatedAction validatedAction, ActionExecutionResult executionResult) {
        return new AssistantResponse(
                status, replyText, language, proposal, validatedAction, executionResult, errorMessage, fromFallback);
    }

    public static AssistantResponse conversation(String replyText, AssistantLanguage language) {
        return new AssistantResponse(ResponseStatus.CONVERSATION, replyText, language, null, null, false);
    }

    public static AssistantResponse clarification(String replyText, AssistantLanguage language, ActionProposal proposal) {
        return new AssistantResponse(ResponseStatus.CLARIFICATION, replyText, language, proposal, null, false);
    }

    public static AssistantResponse safeRefusal(String replyText, AssistantLanguage language) {
        return new AssistantResponse(ResponseStatus.SAFE_REFUSAL, replyText, language, null, null, false);
    }

    public static AssistantResponse proposedAction(String replyText, AssistantLanguage language, ActionProposal proposal) {
        return new AssistantResponse(ResponseStatus.PROPOSED_ACTION, replyText, language, proposal, null, false);
    }

    public static AssistantResponse runtimeUnavailable(String message, AssistantLanguage language) {
        return new AssistantResponse(ResponseStatus.RUNTIME_UNAVAILABLE, message, language, null, message, true);
    }

    public static AssistantResponse invalidModelOutput(String message, AssistantLanguage language) {
        return new AssistantResponse(ResponseStatus.INVALID_MODEL_OUTPUT, "", language, null, message, true);
    }

    public static AssistantResponse cancelled(AssistantLanguage language) {
        return new AssistantResponse(ResponseStatus.CANCELLED, "", language, null, "Cancelled", true);
    }

    public static AssistantResponse recoverableError(String message, AssistantLanguage language) {
        return new AssistantResponse(ResponseStatus.RECOVERABLE_ERROR, "", language, null, message, true);
    }
}

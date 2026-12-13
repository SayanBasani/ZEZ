package com.zez.manager.assistant.reasoning;

/**
 * Immutable structured response returned by the ZEZ Assistant reasoning layer.
 */
public final class AssistantResponse {
    public final ResponseStatus status;
    public final String replyText;
    public final AssistantLanguage language;
    public final ActionProposal proposal;
    public final String errorMessage;
    public final boolean fromFallback;

    public AssistantResponse(
            ResponseStatus status,
            String replyText,
            AssistantLanguage language,
            ActionProposal proposal,
            String errorMessage,
            boolean fromFallback) {
        this.status = status != null ? status : ResponseStatus.RECOVERABLE_ERROR;
        this.replyText = replyText != null ? replyText : "";
        this.language = language != null ? language : AssistantLanguage.UNKNOWN;
        this.proposal = proposal;
        this.errorMessage = errorMessage;
        this.fromFallback = fromFallback;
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

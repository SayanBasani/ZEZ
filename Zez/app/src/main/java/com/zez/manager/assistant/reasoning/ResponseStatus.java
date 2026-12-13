package com.zez.manager.assistant.reasoning;

/**
 * Predictable response status contract exposed to host UI.
 */
public enum ResponseStatus {
    CONVERSATION,
    CLARIFICATION,
    SAFE_REFUSAL,
    PROPOSED_ACTION,
    RUNTIME_UNAVAILABLE,
    INVALID_MODEL_OUTPUT,
    CANCELLED,
    RECOVERABLE_ERROR
}

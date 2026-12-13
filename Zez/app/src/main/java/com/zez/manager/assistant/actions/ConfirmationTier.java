package com.zez.manager.assistant.actions;

/**
 * Risk and confirmation classification for validated actions.
 */
public enum ConfirmationTier {
    LOW_IMPACT_SAFE,
    EXTERNAL_HANDOFF_REVIEW,
    SENSITIVE_EXPLICIT_CONFIRM,
    DESTRUCTIVE_OR_UNSUPPORTED
}

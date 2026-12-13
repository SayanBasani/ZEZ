package com.zez.manager.assistant.actions;

/**
 * Structured outcome returned by {@link ActionExecutor}.
 */
public final class ActionExecutionResult {
    public enum Outcome {
        SUCCESS,
        CONFIRMATION_REQUIRED,
        CANCELLED,
        STALE_OR_MODIFIED,
        DUPLICATE_BLOCKED,
        MISSING_APP,
        PERMISSION_DENIED,
        UNSUPPORTED,
        FAILED
    }

    public final Outcome outcome;
    public final ActionType actionType;
    public final String message;
    public final boolean executed;

    public ActionExecutionResult(Outcome outcome, ActionType actionType, String message, boolean executed) {
        this.outcome = outcome;
        this.actionType = actionType;
        this.message = message != null ? message : "";
        this.executed = executed;
    }

    public static ActionExecutionResult success(ActionType type, String msg) {
        return new ActionExecutionResult(Outcome.SUCCESS, type, msg, true);
    }

    public static ActionExecutionResult failure(Outcome outcome, ActionType type, String msg) {
        return new ActionExecutionResult(outcome, type, msg, false);
    }
}

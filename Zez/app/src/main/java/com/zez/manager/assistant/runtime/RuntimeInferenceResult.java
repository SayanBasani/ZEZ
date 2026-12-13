package com.zez.manager.assistant.runtime;

/**
 * Result returned by {@link LocalLlmRuntime#generate}.
 */
public final class RuntimeInferenceResult {
    public final boolean success;
    public final boolean cancelled;
    public final RuntimeStatus runtimeStatus;
    public final String rawOutput;
    public final String errorMessage;

    private RuntimeInferenceResult(
            boolean success,
            boolean cancelled,
            RuntimeStatus runtimeStatus,
            String rawOutput,
            String errorMessage) {
        this.success = success;
        this.cancelled = cancelled;
        this.runtimeStatus = runtimeStatus;
        this.rawOutput = rawOutput;
        this.errorMessage = errorMessage;
    }

    public static RuntimeInferenceResult ok(String rawOutput) {
        return new RuntimeInferenceResult(true, false, RuntimeStatus.READY, rawOutput, null);
    }

    public static RuntimeInferenceResult cancelled() {
        return new RuntimeInferenceResult(false, true, RuntimeStatus.READY, null, "Request cancelled.");
    }

    public static RuntimeInferenceResult failure(RuntimeStatus status, String errorMessage) {
        return new RuntimeInferenceResult(false, false, status, null, errorMessage);
    }
}

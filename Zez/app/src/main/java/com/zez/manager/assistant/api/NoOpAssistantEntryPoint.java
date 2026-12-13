package com.zez.manager.assistant.api;

import com.zez.manager.assistant.config.AssistantConfig;

/**
 * Safe fallback entry point used when the assistant subsystem is disabled, unavailable, or fails initialization.
 */
public final class NoOpAssistantEntryPoint implements AssistantEntryPoint {
    private final String reason;

    public NoOpAssistantEntryPoint(String reason) {
        this.reason = reason != null ? reason : "unavailable";
    }

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public String getStatusSummary() {
        return "Assistant disabled (" + reason + ")";
    }

    @Override
    public AssistantConfig getConfig() {
        return new AssistantConfig(false, AssistantConfig.DEFAULT_RETENTION_MS, AssistantConfig.DEFAULT_SAFETY_MARGIN_BYTES);
    }
}

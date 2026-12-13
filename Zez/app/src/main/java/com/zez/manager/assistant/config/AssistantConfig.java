package com.zez.manager.assistant.config;

/**
 * Immutable configuration for the isolated ZEZ Assistant foundation.
 */
public final class AssistantConfig {
    public static final long DEFAULT_RETENTION_DAYS = 30L;
    public static final long DEFAULT_RETENTION_MS = DEFAULT_RETENTION_DAYS * 24L * 60L * 60L * 1000L;
    public static final long DEFAULT_SAFETY_MARGIN_BYTES = 2L * 1024L * 1024L * 1024L; // 2 GiB OS safety floor
    public static final long DEFAULT_PREFLIGHT_MAX_AGE_MS = 60_000L; // 60 seconds before re-check required

    private final boolean assistantEnabled;
    private final long retentionPeriodMs;
    private final long defaultSafetyMarginBytes;

    public AssistantConfig(boolean assistantEnabled, long retentionPeriodMs, long defaultSafetyMarginBytes) {
        this.assistantEnabled = assistantEnabled;
        this.retentionPeriodMs = retentionPeriodMs > 0 ? retentionPeriodMs : DEFAULT_RETENTION_MS;
        this.defaultSafetyMarginBytes = Math.max(0L, defaultSafetyMarginBytes);
    }

    public static AssistantConfig defaults() {
        return new AssistantConfig(true, DEFAULT_RETENTION_MS, DEFAULT_SAFETY_MARGIN_BYTES);
    }

    public boolean isAssistantEnabled() {
        return assistantEnabled;
    }

    public long getRetentionPeriodMs() {
        return retentionPeriodMs;
    }

    public long getDefaultSafetyMarginBytes() {
        return defaultSafetyMarginBytes;
    }
}

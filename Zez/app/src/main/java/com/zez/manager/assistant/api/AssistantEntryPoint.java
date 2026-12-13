package com.zez.manager.assistant.api;

import com.zez.manager.assistant.config.AssistantConfig;

/**
 * Public entry point boundary for the isolated ZEZ Assistant subsystem.
 * Existing ZEZ features may depend only on this interface, never on internal assistant classes.
 */
public interface AssistantEntryPoint {
    boolean isAvailable();
    String getStatusSummary();
    AssistantConfig getConfig();
}

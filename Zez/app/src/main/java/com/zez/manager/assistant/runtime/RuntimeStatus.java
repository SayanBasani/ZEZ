package com.zez.manager.assistant.runtime;

/**
 * Lifecycle state of the local LLM runtime.
 */
public enum RuntimeStatus {
    UNAVAILABLE_NO_RUNTIME,
    UNAVAILABLE_NO_MODEL,
    INCOMPATIBLE_MODEL,
    UNLOADED,
    LOADING,
    READY,
    BUSY,
    ERROR
}

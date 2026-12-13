package com.zez.manager.assistant.runtime;

/**
 * Optional callback for streaming generated tokens from a local LLM runtime.
 */
public interface LlmInferenceListener {
    void onToken(String token);
}

package com.zez.manager.assistant.history;

/**
 * Local assistant conversation metadata record.
 */
public final class AssistantConversation {
    public final String conversationId;
    public final String title;
    public final long createdAtMs;
    public final long lastActivityAtMs;

    public AssistantConversation(String conversationId, String title, long createdAtMs, long lastActivityAtMs) {
        this.conversationId = conversationId;
        this.title = title != null ? title : "";
        this.createdAtMs = createdAtMs;
        this.lastActivityAtMs = lastActivityAtMs;
    }
}

package com.zez.manager.assistant.history;

/**
 * Local assistant conversation message record.
 */
public final class AssistantMessage {
    public static final String ROLE_USER = "USER";
    public static final String ROLE_ASSISTANT = "ASSISTANT";
    public static final String ROLE_SYSTEM = "SYSTEM";

    public final String messageId;
    public final String conversationId;
    public final String role;
    public final String content;
    public final String languageTag;
    public final long createdAtMs;
    public final long sequenceNumber;

    public AssistantMessage(
            String messageId,
            String conversationId,
            String role,
            String content,
            String languageTag,
            long createdAtMs,
            long sequenceNumber) {
        this.messageId = messageId;
        this.conversationId = conversationId;
        this.role = role;
        this.content = content != null ? content : "";
        this.languageTag = languageTag != null ? languageTag : "und";
        this.createdAtMs = createdAtMs;
        this.sequenceNumber = sequenceNumber;
    }
}

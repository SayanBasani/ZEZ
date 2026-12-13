package com.zez.manager.assistant.history;

import java.util.List;

/**
 * Persistence abstraction for {@link AssistantHistoryStore}, allowing SQLite persistence on Android
 * and deterministic in-memory / fault-injection testing on the JVM.
 */
public interface HistoryStorageBackend {
    boolean insertConversation(AssistantConversation conversation);
    AssistantConversation getConversation(String conversationId);
    List<AssistantConversation> listConversations();
    boolean updateConversationLastActivity(String conversationId, long lastActivityAtMs);
    boolean deleteConversation(String conversationId);

    long nextSequenceNumber(String conversationId);
    boolean insertMessage(AssistantMessage message);
    List<AssistantMessage> getMessages(String conversationId);
    boolean deleteMessage(String messageId);

    /**
     * Deletes conversations whose {@code lastActivityAtMs < cutoffMs} (cascading messages)
     * and any orphaned messages whose {@code createdAtMs < cutoffMs}.
     *
     * @return count of pruned conversations.
     */
    int pruneBefore(long cutoffMs);
}

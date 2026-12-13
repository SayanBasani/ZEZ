package com.zez.manager.assistant.history;

import com.zez.manager.assistant.config.AssistantConfig;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Local-only conversation history store with a 30-day retention policy.
 *
 * <p>Retention policy: Conversations expire when {@code nowMs - lastActivityAtMs > retentionPeriodMs}
 * (default 30 days). Adding a message refreshes {@code lastActivityAtMs} so active conversations stay
 * intact while inactive conversations and orphaned messages are pruned idempotently.
 */
public final class AssistantHistoryStore {
    private final HistoryStorageBackend backend;
    private final long retentionPeriodMs;

    public AssistantHistoryStore(HistoryStorageBackend backend) {
        this(backend, AssistantConfig.DEFAULT_RETENTION_MS);
    }

    public AssistantHistoryStore(HistoryStorageBackend backend, long retentionPeriodMs) {
        this.backend = backend;
        this.retentionPeriodMs = retentionPeriodMs > 0L ? retentionPeriodMs : AssistantConfig.DEFAULT_RETENTION_MS;
    }

    public AssistantConversation createConversation(String title, long nowMs) {
        if (backend == null || nowMs < 0L) return null;
        try {
            String id = "conv_" + UUID.randomUUID().toString();
            String safeTitle = (title != null && !title.trim().isEmpty()) ? title.trim() : "New Conversation";
            AssistantConversation conv = new AssistantConversation(id, safeTitle, nowMs, nowMs);
            return backend.insertConversation(conv) ? conv : null;
        } catch (Exception e) {
            return null;
        }
    }

    public AssistantMessage addMessage(
            String conversationId,
            String role,
            String content,
            String languageTag,
            long nowMs) {
        if (backend == null || conversationId == null || conversationId.trim().isEmpty()) return null;
        if (!isValidRole(role) || content == null || nowMs < 0L) return null;
        try {
            AssistantConversation existing = backend.getConversation(conversationId);
            if (existing == null) return null;

            long seq = backend.nextSequenceNumber(conversationId);
            String msgId = "msg_" + UUID.randomUUID().toString();
            AssistantMessage msg = new AssistantMessage(
                    msgId,
                    conversationId,
                    role,
                    content,
                    (languageTag != null && !languageTag.trim().isEmpty()) ? languageTag.trim() : "und",
                    nowMs,
                    seq);
            if (!backend.insertMessage(msg)) {
                return null;
            }
            long updatedActivity = Math.max(existing.lastActivityAtMs, nowMs);
            backend.updateConversationLastActivity(conversationId, updatedActivity);
            return msg;
        } catch (Exception e) {
            return null;
        }
    }

    public AssistantConversation getConversation(String conversationId) {
        if (backend == null || conversationId == null) return null;
        try {
            return backend.getConversation(conversationId);
        } catch (Exception e) {
            return null;
        }
    }

    public List<AssistantConversation> listConversations() {
        if (backend == null) return Collections.emptyList();
        try {
            List<AssistantConversation> list = backend.listConversations();
            return list != null ? list : Collections.emptyList();
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    public List<AssistantMessage> getMessages(String conversationId) {
        if (backend == null || conversationId == null) return Collections.emptyList();
        try {
            List<AssistantMessage> msgs = backend.getMessages(conversationId);
            return msgs != null ? msgs : Collections.emptyList();
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    public boolean deleteConversation(String conversationId) {
        if (backend == null || conversationId == null) return false;
        try {
            return backend.deleteConversation(conversationId);
        } catch (Exception e) {
            return false;
        }
    }

    public boolean deleteMessage(String messageId) {
        if (backend == null || messageId == null) return false;
        try {
            return backend.deleteMessage(messageId);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Prunes conversations inactive for longer than {@code retentionPeriodMs} (30 days).
     * Idempotent and safe against negative/invalid timestamps or backend failures.
     */
    public int pruneExpired(long nowMs) {
        if (backend == null || nowMs <= retentionPeriodMs) return 0;
        try {
            long cutoffMs = nowMs - retentionPeriodMs;
            return backend.pruneBefore(cutoffMs);
        } catch (Exception e) {
            return 0;
        }
    }

    private static boolean isValidRole(String role) {
        return AssistantMessage.ROLE_USER.equals(role)
                || AssistantMessage.ROLE_ASSISTANT.equals(role)
                || AssistantMessage.ROLE_SYSTEM.equals(role);
    }
}

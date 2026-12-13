package com.zez.manager.assistant.history;

import com.zez.manager.assistant.config.AssistantConfig;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AssistantHistoryStoreTest {

    private static final long DAY_MS = 24L * 60L * 60L * 1000L;

    private static final class InMemoryBackend implements HistoryStorageBackend {
        final Map<String, AssistantConversation> convs = new HashMap<>();
        final Map<String, AssistantMessage> msgs = new HashMap<>();
        long seqCounter = 0L;

        @Override
        public boolean insertConversation(AssistantConversation c) {
            convs.put(c.conversationId, c);
            return true;
        }

        @Override
        public AssistantConversation getConversation(String id) {
            return convs.get(id);
        }

        @Override
        public List<AssistantConversation> listConversations() {
            List<AssistantConversation> list = new ArrayList<>(convs.values());
            list.sort((a, b) -> Long.compare(b.lastActivityAtMs, a.lastActivityAtMs));
            return list;
        }

        @Override
        public boolean updateConversationLastActivity(String id, long lastActivityAtMs) {
            AssistantConversation c = convs.get(id);
            if (c == null) return false;
            convs.put(id, new AssistantConversation(c.conversationId, c.title, c.createdAtMs, lastActivityAtMs));
            return true;
        }

        @Override
        public boolean deleteConversation(String id) {
            if (convs.remove(id) == null) return false;
            msgs.values().removeIf(m -> id.equals(m.conversationId));
            return true;
        }

        @Override
        public long nextSequenceNumber(String conversationId) {
            return ++seqCounter;
        }

        @Override
        public boolean insertMessage(AssistantMessage m) {
            msgs.put(m.messageId, m);
            return true;
        }

        @Override
        public List<AssistantMessage> getMessages(String conversationId) {
            List<AssistantMessage> out = new ArrayList<>();
            for (AssistantMessage m : msgs.values()) {
                if (conversationId.equals(m.conversationId)) out.add(m);
            }
            out.sort(Comparator.comparingLong((AssistantMessage m) -> m.sequenceNumber)
                    .thenComparingLong(m -> m.createdAtMs));
            return out;
        }

        @Override
        public boolean deleteMessage(String messageId) {
            return msgs.remove(messageId) != null;
        }

        @Override
        public int pruneBefore(long cutoffMs) {
            int pruned = 0;
            Iterator<Map.Entry<String, AssistantConversation>> it = convs.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, AssistantConversation> e = it.next();
                if (e.getValue().lastActivityAtMs < cutoffMs) {
                    String cid = e.getKey();
                    it.remove();
                    msgs.values().removeIf(m -> cid.equals(m.conversationId));
                    pruned++;
                }
            }
            return pruned;
        }
    }

    @Test
    public void createStoreRetrieveOrderAndDelete_workCorrectly() {
        InMemoryBackend backend = new InMemoryBackend();
        AssistantHistoryStore store = new AssistantHistoryStore(backend);

        AssistantConversation conv = store.createConversation("Morning briefing", 1000L);
        assertNotNull(conv);

        AssistantMessage m1 = store.addMessage(conv.conversationId, AssistantMessage.ROLE_USER, "Set alarm", "en", 1010L);
        AssistantMessage m2 = store.addMessage(conv.conversationId, AssistantMessage.ROLE_ASSISTANT, "Alarm set", "en", 1020L);
        assertNotNull(m1);
        assertNotNull(m2);

        List<AssistantMessage> history = store.getMessages(conv.conversationId);
        assertEquals(2, history.size());
        assertEquals("Set alarm", history.get(0).content);
        assertEquals("Alarm set", history.get(1).content);

        // Delete individual message
        assertTrue(store.deleteMessage(m1.messageId));
        assertEquals(1, store.getMessages(conv.conversationId).size());

        // Delete conversation cascades remaining messages
        assertTrue(store.deleteConversation(conv.conversationId));
        assertNull(store.getConversation(conv.conversationId));
        assertTrue(store.getMessages(conv.conversationId).isEmpty());
    }

    @Test
    public void retentionPolicy_prunesExpiredAndPreservesActiveIdempotently() {
        InMemoryBackend backend = new InMemoryBackend();
        AssistantHistoryStore store = new AssistantHistoryStore(backend, AssistantConfig.DEFAULT_RETENTION_MS);

        long day0 = 1_000_000_000_000L;
        AssistantConversation oldConv = store.createConversation("Old", day0);
        store.addMessage(oldConv.conversationId, AssistantMessage.ROLE_USER, "old", "en", day0 + 100L);

        AssistantConversation freshConv = store.createConversation("Fresh", day0 + 5 * DAY_MS);
        store.addMessage(freshConv.conversationId, AssistantMessage.ROLE_USER, "fresh", "hi", day0 + 25 * DAY_MS);

        long now = day0 + 31 * DAY_MS; // oldConv inactive 31 days; freshConv inactive 6 days
        assertEquals(1, store.pruneExpired(now));
        assertNull(store.getConversation(oldConv.conversationId));
        assertNotNull(store.getConversation(freshConv.conversationId));

        // Idempotent second run
        assertEquals(0, store.pruneExpired(now));
        assertNotNull(store.getConversation(freshConv.conversationId));
    }

    @Test
    public void invalidInputsAndBackendExceptions_doNotCrashApp() {
        HistoryStorageBackend failingBackend = new HistoryStorageBackend() {
            @Override public boolean insertConversation(AssistantConversation c) { throw new RuntimeException("db err"); }
            @Override public AssistantConversation getConversation(String id) { throw new RuntimeException("db err"); }
            @Override public List<AssistantConversation> listConversations() { throw new RuntimeException("db err"); }
            @Override public boolean updateConversationLastActivity(String id, long t) { throw new RuntimeException("db err"); }
            @Override public boolean deleteConversation(String id) { throw new RuntimeException("db err"); }
            @Override public long nextSequenceNumber(String id) { throw new RuntimeException("db err"); }
            @Override public boolean insertMessage(AssistantMessage m) { throw new RuntimeException("db err"); }
            @Override public List<AssistantMessage> getMessages(String id) { throw new RuntimeException("db err"); }
            @Override public boolean deleteMessage(String id) { throw new RuntimeException("db err"); }
            @Override public int pruneBefore(long cutoffMs) { throw new RuntimeException("db err"); }
        };

        AssistantHistoryStore store = new AssistantHistoryStore(failingBackend);
        assertNull(store.createConversation("Test", 1000L));
        assertNull(store.addMessage("c1", AssistantMessage.ROLE_USER, "hi", "en", 1000L));
        assertTrue(store.listConversations().isEmpty());
        assertTrue(store.getMessages("c1").isEmpty());
        assertFalse(store.deleteConversation("c1"));
        assertFalse(store.deleteMessage("m1"));
        assertEquals(0, store.pruneExpired(100_000_000_000L));

        // Null/invalid role rejected cleanly
        InMemoryBackend ok = new InMemoryBackend();
        AssistantHistoryStore okStore = new AssistantHistoryStore(ok);
        AssistantConversation c = okStore.createConversation("ok", 1000L);
        assertNull(okStore.addMessage(c.conversationId, "INVALID_ROLE", "hi", "en", 1001L));
    }
}

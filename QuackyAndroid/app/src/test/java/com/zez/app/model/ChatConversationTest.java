package com.zez.app.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class ChatConversationTest {

    @Test
    public void fullConstructorAndAccessors_preserveLastMessageTickMetadata() {
        ChatConversation conv = new ChatConversation(
                "conv-1",
                "user-2",
                "Alice",
                "9876543210",
                "/avatar.jpg",
                "2026-12-20T00:00:00Z",
                "Hey!",
                "2026-12-20T00:01:00Z",
                0,
                "user-1",
                "read"
        );
        assertEquals("conv-1", conv.getConversationId());
        assertEquals("user-1", conv.getLastMessageSenderId());
        assertEquals("read", conv.getLastMessageStatus());

        conv.setLastMessageStatus("delivered");
        assertEquals("delivered", conv.getLastMessageStatus());
    }

    @Test
    public void legacyConstructor_defaultsTickFieldsToNull() {
        ChatConversation conv = new ChatConversation(
                "conv-2", "user-3", "Bob", "9123456789",
                null, null, "Hello", "2026-12-20T00:02:00Z", 2
        );
        assertNull(conv.getLastMessageSenderId());
        assertNull(conv.getLastMessageStatus());
        assertEquals(2, conv.getUnreadCount());
    }
}

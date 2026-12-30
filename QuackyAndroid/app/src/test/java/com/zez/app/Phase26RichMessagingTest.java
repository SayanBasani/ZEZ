package com.zez.app;

import com.zez.app.adapter.AppCallAdapter;
import com.zez.app.model.AppCallItem;
import com.zez.app.model.ChatConversation;
import com.zez.app.model.ChatMessage;
import com.zez.app.util.VoiceNotePlayer;

import org.junit.Test;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class Phase26RichMessagingTest {

    @Test
    public void multiEmojiReactionToggleAndFormatting() {
        String r1 = ChatMessage.toggleReactionEmoji(null, "👍");
        assertEquals("👍", r1);
        assertEquals("👍", ChatMessage.formatReactionPill(r1));

        String r2 = ChatMessage.toggleReactionEmoji(r1, "❤️");
        assertEquals("👍,❤️", r2);
        assertEquals("👍 ❤️ 2", ChatMessage.formatReactionPill(r2));

        String r3 = ChatMessage.toggleReactionEmoji(r2, "👍");
        assertEquals("❤️", r3);

        assertNull(ChatMessage.toggleReactionEmoji(r3, "❤️"));

        // Max 4 distinct emojis
        String capped = ChatMessage.toggleReactionEmoji("👍,❤️,😂,😮", "🔥");
        assertEquals(4, ChatMessage.parseReactionEmojis(capped).size());
        assertFalse(capped.contains("👍"));
        assertTrue(capped.contains("🔥"));
    }

    @Test
    public void audioMessageDetection() {
        ChatMessage m1 = new ChatMessage();
        m1.setMediaType("audio");
        assertTrue(m1.isAudioMessage());

        ChatMessage m2 = new ChatMessage();
        m2.setMediaUrl("https://cdn.example.com/voice_123.m4a");
        assertTrue(m2.isAudioMessage());

        ChatMessage m3 = new ChatMessage();
        m3.setMediaType("image");
        m3.setMediaUrl("https://cdn.example.com/photo.jpg");
        assertFalse(m3.isAudioMessage());
    }

    @Test
    public void conversationOnlineThreshold() {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));

        ChatConversation online = new ChatConversation();
        online.setOtherUserLastSeen(fmt.format(new Date(System.currentTimeMillis() - 15_000L)));
        assertTrue(online.isOnline());

        ChatConversation offline = new ChatConversation();
        offline.setOtherUserLastSeen(fmt.format(new Date(System.currentTimeMillis() - 5 * 60_000L)));
        assertFalse(offline.isOnline());

        ChatConversation empty = new ChatConversation();
        assertFalse(empty.isOnline());
    }

    @Test
    public void consecutiveCallGrouping() {
        AppCallItem c1 = new AppCallItem("1", "audio", "missed", "missed", "p1", "Alice", "111", null, "2026-12-30T10:05:00Z", 0);
        AppCallItem c2 = new AppCallItem("2", "audio", "missed", "missed", "p1", "Alice", "111", null, "2026-12-30T10:03:00Z", 0);
        AppCallItem c3 = new AppCallItem("3", "video", "outgoing", "connected", "p1", "Alice", "111", null, "2026-12-30T09:50:00Z", 42);
        AppCallItem c4 = new AppCallItem("4", "audio", "missed", "missed", "p2", "Bob", "222", null, "2026-12-30T09:40:00Z", 0);

        List<AppCallAdapter.GroupedCall> grouped = AppCallAdapter.groupConsecutiveCalls(Arrays.asList(c1, c2, c3, c4));
        assertEquals(3, grouped.size());
        assertEquals("1", grouped.get(0).latest.getId());
        assertEquals(2, grouped.get(0).count);
        assertEquals("3", grouped.get(1).latest.getId());
        assertEquals(1, grouped.get(1).count);
        assertEquals("Bob", grouped.get(2).latest.getPeerName());
        assertEquals(1, grouped.get(2).count);
    }

    @Test
    public void voicePlayerFormatting() {
        assertEquals("0:00", VoiceNotePlayer.formatMs(0));
        assertEquals("1:05", VoiceNotePlayer.formatMs(65_000));
        assertEquals("1x", VoiceNotePlayer.formatSpeedLabel(1.0f));
        assertEquals("1.5x", VoiceNotePlayer.formatSpeedLabel(1.5f));
        assertEquals("2x", VoiceNotePlayer.formatSpeedLabel(2.0f));
    }
}

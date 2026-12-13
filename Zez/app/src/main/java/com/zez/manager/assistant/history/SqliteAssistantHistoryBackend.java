package com.zez.manager.assistant.history;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Self-contained SQLite persistence for local ZEZ Assistant conversation history.
 * Follows Zez's {@code LocationDbHelper} convention, strictly isolated from existing ZEZ tables.
 * Never logs message content.
 */
public final class SqliteAssistantHistoryBackend extends SQLiteOpenHelper implements HistoryStorageBackend {
    private static final String TAG = "ZezAssistantDb";
    private static final String DB_NAME = "zez_assistant_history.db";
    private static final int DB_VERSION = 1;

    private static final String TABLE_CONVERSATIONS = "assistant_conversations";
    private static final String TABLE_MESSAGES = "assistant_messages";

    private static volatile SqliteAssistantHistoryBackend instance;

    public static SqliteAssistantHistoryBackend getInstance(Context context) {
        if (instance == null) {
            synchronized (SqliteAssistantHistoryBackend.class) {
                if (instance == null) {
                    instance = new SqliteAssistantHistoryBackend(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private SqliteAssistantHistoryBackend(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_CONVERSATIONS + " ("
                + "conversation_id TEXT PRIMARY KEY,"
                + "title TEXT NOT NULL,"
                + "created_at_ms INTEGER NOT NULL,"
                + "last_activity_at_ms INTEGER NOT NULL"
                + ")");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_asst_conv_activity ON "
                + TABLE_CONVERSATIONS + "(last_activity_at_ms DESC)");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_MESSAGES + " ("
                + "message_id TEXT PRIMARY KEY,"
                + "conversation_id TEXT NOT NULL,"
                + "role TEXT NOT NULL,"
                + "content TEXT NOT NULL,"
                + "language_tag TEXT NOT NULL,"
                + "created_at_ms INTEGER NOT NULL,"
                + "sequence_number INTEGER NOT NULL,"
                + "FOREIGN KEY(conversation_id) REFERENCES " + TABLE_CONVERSATIONS + "(conversation_id) ON DELETE CASCADE"
                + ")");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_asst_msg_conv_seq ON "
                + TABLE_MESSAGES + "(conversation_id, sequence_number ASC, created_at_ms ASC)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        onCreate(db);
    }

    @Override
    public synchronized boolean insertConversation(AssistantConversation conversation) {
        try {
            ContentValues cv = new ContentValues();
            cv.put("conversation_id", conversation.conversationId);
            cv.put("title", conversation.title);
            cv.put("created_at_ms", conversation.createdAtMs);
            cv.put("last_activity_at_ms", conversation.lastActivityAtMs);
            return getWritableDatabase().insertOrThrow(TABLE_CONVERSATIONS, null, cv) != -1;
        } catch (Exception e) {
            Log.w(TAG, "insertConversation failed: " + e.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public synchronized AssistantConversation getConversation(String conversationId) {
        if (conversationId == null) return null;
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT conversation_id, title, created_at_ms, last_activity_at_ms FROM "
                        + TABLE_CONVERSATIONS + " WHERE conversation_id = ?",
                new String[]{conversationId})) {
            if (c.moveToFirst()) {
                return new AssistantConversation(
                        c.getString(0), c.getString(1), c.getLong(2), c.getLong(3));
            }
        } catch (Exception e) {
            Log.w(TAG, "getConversation failed: " + e.getClass().getSimpleName());
        }
        return null;
    }

    @Override
    public synchronized List<AssistantConversation> listConversations() {
        List<AssistantConversation> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT conversation_id, title, created_at_ms, last_activity_at_ms FROM "
                        + TABLE_CONVERSATIONS + " ORDER BY last_activity_at_ms DESC, created_at_ms DESC",
                null)) {
            while (c.moveToNext()) {
                out.add(new AssistantConversation(
                        c.getString(0), c.getString(1), c.getLong(2), c.getLong(3)));
            }
        } catch (Exception e) {
            Log.w(TAG, "listConversations failed: " + e.getClass().getSimpleName());
        }
        return out;
    }

    @Override
    public synchronized boolean updateConversationLastActivity(String conversationId, long lastActivityAtMs) {
        try {
            ContentValues cv = new ContentValues();
            cv.put("last_activity_at_ms", lastActivityAtMs);
            int rows = getWritableDatabase().update(
                    TABLE_CONVERSATIONS, cv, "conversation_id = ?", new String[]{conversationId});
            return rows > 0;
        } catch (Exception e) {
            Log.w(TAG, "updateConversationLastActivity failed: " + e.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public synchronized boolean deleteConversation(String conversationId) {
        if (conversationId == null) return false;
        try {
            int rows = getWritableDatabase().delete(
                    TABLE_CONVERSATIONS, "conversation_id = ?", new String[]{conversationId});
            return rows > 0;
        } catch (Exception e) {
            Log.w(TAG, "deleteConversation failed: " + e.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public synchronized long nextSequenceNumber(String conversationId) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT COALESCE(MAX(sequence_number), 0) + 1 FROM " + TABLE_MESSAGES + " WHERE conversation_id = ?",
                new String[]{conversationId})) {
            if (c.moveToFirst()) {
                return Math.max(1L, c.getLong(0));
            }
        } catch (Exception e) {
            Log.w(TAG, "nextSequenceNumber failed: " + e.getClass().getSimpleName());
        }
        return 1L;
    }

    @Override
    public synchronized boolean insertMessage(AssistantMessage message) {
        try {
            ContentValues cv = new ContentValues();
            cv.put("message_id", message.messageId);
            cv.put("conversation_id", message.conversationId);
            cv.put("role", message.role);
            cv.put("content", message.content);
            cv.put("language_tag", message.languageTag);
            cv.put("created_at_ms", message.createdAtMs);
            cv.put("sequence_number", message.sequenceNumber);
            return getWritableDatabase().insertOrThrow(TABLE_MESSAGES, null, cv) != -1;
        } catch (Exception e) {
            Log.w(TAG, "insertMessage failed: " + e.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public synchronized List<AssistantMessage> getMessages(String conversationId) {
        List<AssistantMessage> out = new ArrayList<>();
        if (conversationId == null) return out;
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT message_id, conversation_id, role, content, language_tag, created_at_ms, sequence_number FROM "
                        + TABLE_MESSAGES + " WHERE conversation_id = ? ORDER BY sequence_number ASC, created_at_ms ASC",
                new String[]{conversationId})) {
            while (c.moveToNext()) {
                out.add(new AssistantMessage(
                        c.getString(0), c.getString(1), c.getString(2),
                        c.getString(3), c.getString(4), c.getLong(5), c.getLong(6)));
            }
        } catch (Exception e) {
            Log.w(TAG, "getMessages failed: " + e.getClass().getSimpleName());
        }
        return out;
    }

    @Override
    public synchronized boolean deleteMessage(String messageId) {
        if (messageId == null) return false;
        try {
            int rows = getWritableDatabase().delete(
                    TABLE_MESSAGES, "message_id = ?", new String[]{messageId});
            return rows > 0;
        } catch (Exception e) {
            Log.w(TAG, "deleteMessage failed: " + e.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public synchronized int pruneBefore(long cutoffMs) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            int prunedConvs = db.delete(
                    TABLE_CONVERSATIONS, "last_activity_at_ms < ?", new String[]{String.valueOf(cutoffMs)});
            db.delete(TABLE_MESSAGES, "created_at_ms < ? AND conversation_id NOT IN (SELECT conversation_id FROM "
                    + TABLE_CONVERSATIONS + ")", new String[]{String.valueOf(cutoffMs)});
            return prunedConvs;
        } catch (Exception e) {
            Log.w(TAG, "pruneBefore failed: " + e.getClass().getSimpleName());
            return 0;
        }
    }
}

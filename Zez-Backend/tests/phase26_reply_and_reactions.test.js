const test = require("node:test");
const assert = require("node:assert/strict");
const http = require("node:http");
const crypto = require("node:crypto");

process.env.DATABASE_URL = process.env.DATABASE_URL || "postgresql://user:pass@localhost:5432/testdb";
process.env.ENCRYPTION_KEY = process.env.ENCRYPTION_KEY || "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

const { pool } = require("../src/db");
const app = require("../src/server");

test("Phase 26: reply_to_id FK persistence and multi-emoji reaction column width", async () => {
  const userId = "11111111-1111-4111-8111-111111111111";
  const peerId = "22222222-2222-4222-8222-222222222222";
  const convId = "33333333-3333-4333-8333-333333333333";
  const originalMsgId = "44444444-4444-4444-8444-444444444444";
  const tokenHash = crypto.createHash("sha256").update("phase26-test-token").digest("hex");

  const stored = [];
  const origQuery = pool.query.bind(pool);
  pool.query = async (sql, params = []) => {
    const q = String(sql).trim();
    if (q.includes("FROM public.devices") && q.includes("token_hash")) {
      return { rowCount: 1, rows: [{ id: "dev-26", token_hash: tokenHash }] };
    }
    if (q.includes("FROM public.chat_users") && q.includes("device_id")) {
      return { rowCount: 1, rows: [{ id: userId, phone_number: "9000000001", name: "Alice" }] };
    }
    if (q.includes("FROM public.chat_users WHERE id = $1")) {
      return { rowCount: 1, rows: [{ id: userId, name: "Alice", phone_number: "9000000001" }] };
    }
    if (q.includes("FROM public.chat_conversations")) {
      return { rowCount: 1, rows: [{ id: convId, user1_id: userId, user2_id: peerId, is_secret_mode: false, secret_session_id: null }] };
    }
    if (q.startsWith("INSERT INTO public.chat_messages")) {
      const msg = {
        id: crypto.randomUUID(),
        conversation_id: params[0],
        sender_id: params[1],
        receiver_id: params[2],
        message_text: params[3],
        media_url: params[4],
        media_type: params[5],
        file_name: params[6],
        file_size: params[7],
        mode: params[8],
        secret_session_id: params[9],
        status: params[10],
        reply_to_id: params[11],
        created_at: new Date().toISOString(),
      };
      stored.push(msg);
      return { rowCount: 1, rows: [msg] };
    }
    if (q.startsWith("UPDATE public.chat_messages") && q.includes("SET reaction = $1")) {
      const updated = {
        id: params[1],
        conversation_id: convId,
        sender_id: userId,
        receiver_id: peerId,
        reaction: params[0],
        updated_at: new Date().toISOString(),
      };
      return { rowCount: 1, rows: [updated] };
    }
    return { rowCount: 0, rows: [] };
  };

  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const { port } = server.address();
  const baseUrl = `http://127.0.0.1:${port}`;

  try {
    // 1. Valid UUID reply_to_id is stored & echoed
    const sendRes = await fetch(`${baseUrl}/api/chat/messages/send`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: "Bearer phase26-test-token" },
      body: JSON.stringify({
        sender_id: userId,
        receiver_id: peerId,
        message_text: "[reply:Alice|Hello]\nReply body",
        reply_to_id: originalMsgId,
      }),
    });
    assert.equal(sendRes.status, 200);
    const sendBody = await sendRes.json();
    assert.equal(sendBody.message.reply_to_id, originalMsgId);

    // 2. Non-UUID reply_to_id is safely normalized to null
    const badReplyRes = await fetch(`${baseUrl}/api/chat/messages/send`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: "Bearer phase26-test-token" },
      body: JSON.stringify({
        sender_id: userId,
        receiver_id: peerId,
        message_text: "Test",
        reply_to_id: "not-a-uuid",
      }),
    });
    assert.equal(badReplyRes.status, 200);
    const badReplyBody = await badReplyRes.json();
    assert.equal(badReplyBody.message.reply_to_id, null);

    // 3. Multi-emoji reaction string (>16 bytes) is preserved intact
    const multiReact = "👍,❤️,😂,🔥";
    const reactRes = await fetch(`${baseUrl}/api/chat/messages/${originalMsgId}/react`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: "Bearer phase26-test-token" },
      body: JSON.stringify({ reaction: multiReact }),
    });
    assert.equal(reactRes.status, 200);
    const reactBody = await reactRes.json();
    assert.equal(reactBody.message.reaction, multiReact);
  } finally {
    pool.query = origQuery;
    server.close();
  }
});

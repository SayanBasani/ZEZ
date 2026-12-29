const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");
const crypto = require("node:crypto");

const { pool } = require("../src/db");
const app = require("../src/server");
const { hashToken } = require("../src/middleware/webSessionAuth");

function startTestServer() {
  return new Promise((resolve) => {
    const srv = http.createServer(app);
    srv.listen(0, "127.0.0.1", () => {
      const addr = srv.address();
      resolve({ server: srv, baseUrl: `http://127.0.0.1:${addr.port}` });
    });
  });
}

test("Phase 25: PWA manifest, icons, and /chat/ HTML shell serve cleanly", async () => {
  const { server, baseUrl } = await startTestServer();
  try {
    const htmlRes = await fetch(`${baseUrl}/chat/`);
    assert.equal(htmlRes.status, 200);
    const html = await htmlRes.text();
    assert.ok(html.includes('href="/chat/manifest.json"'), "Expected manifest link in /chat/ HTML");
    assert.ok(html.includes('href="/chat/icon-192.png"'), "Expected 192 icon link in /chat/ HTML");

    const mfRes = await fetch(`${baseUrl}/chat/manifest.json`);
    assert.equal(mfRes.status, 200);
    const mf = await mfRes.json();
    assert.equal(mf.name, "Quacky Web Chat");
    assert.equal(mf.start_url, "/chat/");
    assert.equal(mf.display, "standalone");
    assert.ok(Array.isArray(mf.icons) && mf.icons.length >= 2);

    for (const iconPath of ["/chat/icon-192.png", "/chat/icon-512.png"]) {
      const iconRes = await fetch(`${baseUrl}${iconPath}`);
      assert.equal(iconRes.status, 200);
      const buf = Buffer.from(await iconRes.arrayBuffer());
      assert.equal(buf[0], 0x89);
      assert.equal(buf[1], 0x50);
      assert.equal(buf[2], 0x4e);
      assert.equal(buf[3], 0x47);
    }
  } finally {
    await new Promise((r) => server.close(r));
  }
});

test("Phase 25: GET /api/chat/messages before= cursor returns accurate has_more flag and slices cleanly", async () => {
  const origQuery = pool.query.bind(pool);
  const aliceId = "11111111-1111-4111-8111-111111111111";
  const bobId = "22222222-2222-4222-8222-222222222222";
  const convId = "33333333-3333-4333-8333-333333333333";
  const rawSid = "p25_web_session_token_001";
  const sidHash = hashToken(rawSid);

  const sampleRowsDesc = [
    {
      id: "m3",
      conversation_id: convId,
      sender_id: bobId,
      receiver_id: aliceId,
      message_text: "Newest msg",
      media_url: null,
      media_type: null,
      file_name: null,
      file_size: null,
      mode: "normal",
      secret_session_id: null,
      status: "sent",
      reaction: null,
      is_deleted_for_everyone: false,
      created_at: "2026-12-29T10:03:00.000Z",
    },
    {
      id: "m2",
      conversation_id: convId,
      sender_id: aliceId,
      receiver_id: bobId,
      message_text: "Middle msg",
      media_url: null,
      media_type: null,
      file_name: null,
      file_size: null,
      mode: "normal",
      secret_session_id: null,
      status: "read",
      reaction: null,
      is_deleted_for_everyone: false,
      created_at: "2026-12-29T10:02:00.000Z",
    },
    {
      id: "m1",
      conversation_id: convId,
      sender_id: bobId,
      receiver_id: aliceId,
      message_text: "Oldest msg",
      media_url: null,
      media_type: null,
      file_name: null,
      file_size: null,
      mode: "normal",
      secret_session_id: null,
      status: "read",
      reaction: null,
      is_deleted_for_everyone: false,
      created_at: "2026-12-29T10:01:00.000Z",
    },
  ];

  let seenSqlLimit = null;
  pool.query = async (sql, params = []) => {
    const q = String(sql).replace(/\s+/g, " ").trim();
    if (q.includes("FROM public.web_chat_sessions")) {
      if (params[0] === sidHash) {
        return {
          rowCount: 1,
          rows: [{
            session_id: "ws-1",
            user_id: aliceId,
            phone_device_id: "dev-1",
            browser_label: "Chrome",
            session_created_at: new Date().toISOString(),
            last_active_at: new Date().toISOString(),
            expires_at: new Date(Date.now() + 3600_000).toISOString(),
            phone_number: "9876543210",
            name: "Alice",
            avatar_url: null,
            status_message: "Online",
            last_seen: new Date().toISOString(),
          }],
        };
      }
      return { rowCount: 0, rows: [] };
    }
    if (q.startsWith("UPDATE public.web_chat_sessions SET last_active_at")) {
      return { rowCount: 1, rows: [] };
    }
    if (q.includes("FROM public.chat_conversations WHERE id = $1")) {
      return {
        rowCount: 1,
        rows: [{
          id: convId,
          is_secret_mode: false,
          secret_session_id: null,
          user1_id: aliceId,
          user2_id: bobId,
        }],
      };
    }
    if (q.includes("FROM public.chat_messages m")) {
      seenSqlLimit = params[1];
      const before = params.find((p) => typeof p === "string" && p.startsWith("2026-12-29"));
      const filtered = before
        ? sampleRowsDesc.filter((r) => r.created_at < before)
        : sampleRowsDesc;
      return { rowCount: Math.min(filtered.length, seenSqlLimit), rows: filtered.slice(0, seenSqlLimit) };
    }
    if (q.startsWith("SELECT id, last_seen, name FROM public.chat_users")) {
      return { rowCount: 1, rows: [{ id: bobId, last_seen: new Date().toISOString(), name: "Bob" }] };
    }
    if (q.startsWith("UPDATE public.chat_messages SET status = 'read'")) {
      return { rowCount: 1, rows: [] };
    }
    return { rowCount: 0, rows: [] };
  };

  const { server, baseUrl } = await startTestServer();
  try {
    const res1 = await fetch(
      `${baseUrl}/api/chat/messages?conversationId=${convId}&userId=${aliceId}&limit=2`,
      { headers: { Cookie: `quacky_web_sid=${rawSid}` } }
    );
    assert.equal(res1.status, 200);
    const data1 = await res1.json();
    assert.equal(seenSqlLimit, 3);
    assert.equal(data1.has_more, true);
    assert.deepEqual(data1.messages.map((m) => m.id), ["m2", "m3"]);

    const res2 = await fetch(
      `${baseUrl}/api/chat/messages?conversationId=${convId}&userId=${aliceId}&limit=2&before=${encodeURIComponent(data1.messages[0].created_at)}`,
      { headers: { Cookie: `quacky_web_sid=${rawSid}` } }
    );
    assert.equal(res2.status, 200);
    const data2 = await res2.json();
    assert.equal(data2.has_more, false);
    assert.deepEqual(data2.messages.map((m) => m.id), ["m1"]);
  } finally {
    pool.query = origQuery;
    await new Promise((r) => server.close(r));
  }
});

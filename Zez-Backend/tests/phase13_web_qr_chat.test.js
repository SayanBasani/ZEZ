const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");
const crypto = require("node:crypto");

const { pool } = require("../src/db");
const app = require("../src/server");
const { summarizeUserAgent, hashToken } = require("../src/middleware/webSessionAuth");
const qrGen = require("../src/public/chat/qr");

test("summarizeUserAgent formats desktop and mobile browser labels cleanly", () => {
  assert.equal(
    summarizeUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/126.0.0.0 Safari/537.36"),
    "Chrome · Windows"
  );
  assert.equal(
    summarizeUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36"),
    "Chrome · Android"
  );
  assert.equal(
    summarizeUserAgent("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 Version/17.0 Safari/605.1.15"),
    "Safari · macOS"
  );
});

test("Pure-JS QR encoder produces valid Version 5+ SVG matrix for Quacky pairing URIs", () => {
  const payload = "quacky://link?cid=550e8400-e29b-41d4-a716-446655440000&n=AbCdEfGhIjKlMnOpQrStUv";
  const res = qrGen.encodeMatrix(payload);
  assert.ok(res.version >= 4 && res.version <= 10);
  assert.equal(res.size, res.version * 4 + 17);
  // Check top-left 7x7 finder outer border
  for (let i = 0; i < 7; i++) {
    assert.equal(res.matrix[0][i], 1);
    assert.equal(res.matrix[6][i], 1);
    assert.equal(res.matrix[i][0], 1);
    assert.equal(res.matrix[i][6], 1);
  }
  const svg = qrGen.toSvg(payload);
  assert.ok(svg.startsWith("<svg "));
  assert.ok(svg.includes("</svg>"));
});

test("Full Rotating QR Web Login -> HttpOnly Cookie Chat Auth -> Linked Devices Revocation lifecycle", async () => {
  const origQuery = pool.query.bind(pool);
  const fakeDeviceId = "11111111-1111-4111-8111-111111111111";
  const fakeUserId = "22222222-2222-4222-8222-222222222222";
  const fakePeerId = "33333333-3333-4333-8333-333333333333";
  const fakeConvId = "44444444-4444-4444-8444-444444444444";
  const rawPhoneToken = "test_phone_device_token_123456";
  const phoneTokenHash = hashToken(rawPhoneToken);

  const challenges = new Map();
  const sessions = new Map();
  const messages = [];

  pool.query = async (sql, params = []) => {
    const q = String(sql).replace(/\s+/g, " ").trim();

    if (q.startsWith("DELETE FROM public.web_qr_challenges")) {
      return { rowCount: 0, rows: [] };
    }
    if (q.includes("FROM public.devices") && q.includes("token_hash")) {
      if (params[0] === phoneTokenHash) {
        return { rowCount: 1, rows: [{ id: fakeDeviceId }] };
      }
      return { rowCount: 0, rows: [] };
    }
    if (q.startsWith("SELECT id FROM public.chat_users WHERE device_id = $1")) {
      if (params[0] === fakeDeviceId) return { rowCount: 1, rows: [{ id: fakeUserId }] };
      return { rowCount: 0, rows: [] };
    }
    if (q.startsWith("SELECT id, phone_number, name FROM public.chat_users WHERE id = $1") ||
        q.startsWith("SELECT id, phone_number, name, avatar_url, status_message, last_seen FROM public.chat_users WHERE id = $1")) {
      return {
        rowCount: 1,
        rows: [{
          id: fakeUserId,
          phone_number: "9876543210",
          name: "Test Alice",
          avatar_url: null,
          status_message: "Available",
          last_seen: new Date().toISOString(),
        }],
      };
    }
    if (q.startsWith("INSERT INTO public.web_qr_challenges")) {
      const id = crypto.randomUUID();
      const row = {
        challenge_id: id,
        nonce_hash: params[0],
        browser_poll_hash: params[1],
        status: "pending",
        user_agent: params[2],
        ip_address: params[3],
        expires_at: params[4],
        approved_user_id: null,
        approved_device_id: null,
        session_id: null,
      };
      challenges.set(id, row);
      return { rowCount: 1, rows: [{ challenge_id: id, expires_at: row.expires_at }] };
    }
    if (q.includes("FROM public.web_qr_challenges") && q.includes("WHERE challenge_id = $1")) {
      const row = challenges.get(params[0]);
      return row ? { rowCount: 1, rows: [row] } : { rowCount: 0, rows: [] };
    }
    if (q.startsWith("UPDATE public.web_qr_challenges SET status = 'expired'")) {
      const row = challenges.get(params[0]);
      if (row) row.status = "expired";
      return { rowCount: row ? 1 : 0, rows: [] };
    }
    if (q.startsWith("UPDATE public.web_qr_challenges SET status = 'approved'")) {
      const row = challenges.get(params[0]);
      if (row && row.status === "pending" && new Date(row.expires_at).getTime() > Date.now()) {
        row.status = "approved";
        row.approved_user_id = params[1];
        row.approved_device_id = params[2];
        row.approved_at = new Date();
        return { rowCount: 1, rows: [{ challenge_id: row.challenge_id, user_agent: row.user_agent }] };
      }
      return { rowCount: 0, rows: [] };
    }
    if (q.startsWith("UPDATE public.web_qr_challenges SET status = 'consumed'")) {
      const row = challenges.get(params[0]);
      if (row && row.status === "approved") {
        row.status = "consumed";
        return {
          rowCount: 1,
          rows: [{
            approved_user_id: row.approved_user_id,
            approved_device_id: row.approved_device_id,
            user_agent: row.user_agent,
            ip_address: row.ip_address,
          }],
        };
      }
      return { rowCount: 0, rows: [] };
    }
    if (q.startsWith("UPDATE public.web_qr_challenges SET session_id")) {
      const row = challenges.get(params[1]);
      if (row) row.session_id = params[0];
      return { rowCount: 1, rows: [] };
    }
    if (q.startsWith("INSERT INTO public.web_chat_sessions")) {
      const sid = crypto.randomUUID();
      const s = {
        id: sid,
        user_id: params[0],
        phone_device_id: params[1],
        token_hash: params[2],
        browser_label: params[3],
        user_agent: params[4],
        ip_address: params[5],
        is_revoked: false,
        created_at: new Date(),
        last_active_at: new Date(),
        expires_at: params[6],
      };
      sessions.set(sid, s);
      return {
        rowCount: 1,
        rows: [{
          id: s.id,
          browser_label: s.browser_label,
          created_at: s.created_at,
          last_active_at: s.last_active_at,
          expires_at: s.expires_at,
        }],
      };
    }
    if (q.includes("FROM public.web_chat_sessions s") && q.includes("WHERE s.token_hash = $1")) {
      for (const s of sessions.values()) {
        if (s.token_hash === params[0] && !s.is_revoked && new Date(s.expires_at).getTime() > Date.now()) {
          return {
            rowCount: 1,
            rows: [{
              session_id: s.id,
              user_id: s.user_id,
              phone_device_id: s.phone_device_id,
              browser_label: s.browser_label,
              session_created_at: s.created_at,
              last_active_at: s.last_active_at,
              expires_at: s.expires_at,
              phone_number: "9876543210",
              name: "Test Alice",
              avatar_url: null,
              status_message: "Available",
              last_seen: new Date().toISOString(),
            }],
          };
        }
      }
      return { rowCount: 0, rows: [] };
    }
    if (q.startsWith("UPDATE public.web_chat_sessions SET last_active_at")) {
      return { rowCount: 1, rows: [] };
    }
    if (q.includes("FROM public.web_chat_sessions") && q.includes("WHERE user_id = $1") && q.includes("is_revoked = FALSE")) {
      const list = Array.from(sessions.values()).filter((s) => s.user_id === params[0] && !s.is_revoked);
      return { rowCount: list.length, rows: list };
    }
    if (q.startsWith("UPDATE public.web_chat_sessions SET is_revoked = TRUE WHERE id = $1 AND user_id = $2")) {
      const s = sessions.get(params[0]);
      if (s && s.user_id === params[1]) {
        s.is_revoked = true;
        return { rowCount: 1, rows: [{ id: s.id }] };
      }
      return { rowCount: 0, rows: [] };
    }
    if (q.includes("FROM public.chat_conversations c") && q.includes("WHERE (c.user1_id = $1::uuid OR c.user2_id = $1::uuid)")) {
      return {
        rowCount: 1,
        rows: [{
          conversation_id: fakeConvId,
          last_message_text: "Hello from phone",
          last_message_time: new Date().toISOString(),
          created_at: new Date().toISOString(),
          is_secret_mode: false,
          secret_session_id: null,
          secret_mode_updated_at: null,
          other_user_id: fakePeerId,
          other_user_name: "Bob",
          other_user_phone: "9123456789",
          other_user_avatar: null,
          other_user_last_seen: new Date().toISOString(),
          unread_count: 0,
          last_message_sender_id: fakeUserId,
          last_message_status: "read",
        }],
      };
    }
    if (q.includes("FROM public.chat_conversations WHERE user1_id = $1 AND user2_id = $2")) {
      return {
        rowCount: 1,
        rows: [{ id: fakeConvId, user1_id: fakeUserId, user2_id: fakePeerId, is_secret_mode: false, secret_session_id: null }],
      };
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
        created_at: new Date().toISOString(),
      };
      messages.push(msg);
      return { rowCount: 1, rows: [msg] };
    }
    return { rowCount: 0, rows: [] };
  };

  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const { port } = server.address();
  const baseUrl = `http://127.0.0.1:${port}`;

  try {
    // 1. Unauthenticated /api/chat/web/session returns 401
    const unauth = await fetch(`${baseUrl}/api/chat/web/session`);
    assert.equal(unauth.status, 401);

    // 2. Create rotating 60s QR challenge
    const qrRes = await fetch(`${baseUrl}/api/chat/web/qr/create`, {
      method: "POST",
      headers: { "User-Agent": "Mozilla/5.0 (Windows NT 10.0) Chrome/126.0.0.0" },
    });
    assert.equal(qrRes.status, 200);
    const qr = await qrRes.json();
    assert.equal(qr.success, true);
    assert.equal(qr.ttlSeconds, 60);
    assert.ok(qr.qrPayload.startsWith(`quacky://link?cid=${qr.challengeId}&n=${qr.nonce}`));

    // 3. Wrong poll token rejected with 403
    const badPoll = await fetch(`${baseUrl}/api/chat/web/qr/${qr.challengeId}/status`, {
      headers: { "X-Poll-Token": "wrong_poll_token" },
    });
    assert.equal(badPoll.status, 403);

    // 4. Phone approval with wrong nonce rejected with 403
    const badApprove = await fetch(`${baseUrl}/api/chat/web/qr/approve`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${rawPhoneToken}`,
      },
      body: JSON.stringify({ challengeId: qr.challengeId, nonce: "invalid_nonce" }),
    });
    assert.equal(badApprove.status, 403);

    // 5. Phone approves QR challenge with Bearer auth
    const approveRes = await fetch(`${baseUrl}/api/chat/web/qr/approve`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${rawPhoneToken}`,
      },
      body: JSON.stringify({ challengeId: qr.challengeId, nonce: qr.nonce }),
    });
    assert.equal(approveRes.status, 200);
    const approveJson = await approveRes.json();
    assert.equal(approveJson.browserLabel, "Chrome · Windows");

    // 6. Browser polls status -> receives HttpOnly cookie + authenticated status
    const pollOk = await fetch(`${baseUrl}/api/chat/web/qr/${qr.challengeId}/status`, {
      headers: { "X-Poll-Token": qr.pollToken },
    });
    assert.equal(pollOk.status, 200);
    const setCookie = pollOk.headers.get("set-cookie") || "";
    assert.ok(setCookie.includes("quacky_web_sid="));
    assert.ok(setCookie.includes("HttpOnly"));
    assert.ok(setCookie.includes("SameSite=Lax"));
    const cookiePair = setCookie.split(";")[0];
    const pollBody = await pollOk.json();
    assert.equal(pollBody.status, "authenticated");
    assert.equal(pollBody.user.id, fakeUserId);

    // 7. Replay poll cannot mint second session
    const replay = await fetch(`${baseUrl}/api/chat/web/qr/${qr.challengeId}/status`, {
      headers: { "X-Poll-Token": qr.pollToken },
    });
    const replayBody = await replay.json();
    assert.equal(replayBody.status, "consumed");

    // 8. Browser session can read /api/chat/conversations and send /api/chat/messages/send via HttpOnly cookie
    const convRes = await fetch(`${baseUrl}/api/chat/conversations?userId=${fakeUserId}`, {
      headers: { Cookie: cookiePair },
    });
    assert.equal(convRes.status, 200);
    const convData = await convRes.json();
    assert.equal(convData.conversations.length, 1);
    assert.equal(convData.conversations[0].last_message_sender_id, fakeUserId);
    assert.equal(convData.conversations[0].last_message_status, "read");

    const sendRes = await fetch(`${baseUrl}/api/chat/messages/send`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Cookie: cookiePair },
      body: JSON.stringify({
        sender_id: fakeUserId,
        receiver_id: fakePeerId,
        message_text: "Hello from Quacky Web!",
      }),
    });
    assert.equal(sendRes.status, 200);
    const sendData = await sendRes.json();
    assert.equal(sendData.message.message_text, "Hello from Quacky Web!");

    // 9. Phone inspects Linked Devices and revokes the browser session
    const devRes = await fetch(`${baseUrl}/api/chat/web/devices`, {
      headers: { Authorization: `Bearer ${rawPhoneToken}` },
    });
    assert.equal(devRes.status, 200);
    const devData = await devRes.json();
    assert.equal(devData.devices.length, 1);
    const linkedId = devData.devices[0].id;

    const revRes = await fetch(`${baseUrl}/api/chat/web/devices/${linkedId}/revoke`, {
      method: "POST",
      headers: { Authorization: `Bearer ${rawPhoneToken}` },
    });
    assert.equal(revRes.status, 200);

    // 10. Revoked browser cookie is immediately rejected with 401
    const afterRevoke = await fetch(`${baseUrl}/api/chat/web/session`, {
      headers: { Cookie: cookiePair },
    });
    assert.equal(afterRevoke.status, 401);
  } finally {
    pool.query = origQuery;
    await new Promise((r) => server.close(r));
  }
});

test("GET /api/chat/conversations SQL selects last_message_sender_id and last_message_status", async () => {
  const origQuery = pool.query.bind(pool);
  const fakeUserId = "22222222-2222-4222-8222-222222222222";
  const fakeDeviceId = "11111111-1111-4111-8111-111111111111";
  const rawToken = "tick_sql_check_token_123456";
  const tokenHash = hashToken(rawToken);
  let capturedSql = "";

  pool.query = async (sql) => {
    const q = String(sql).replace(/\s+/g, " ").trim();
    if (q.includes("FROM public.devices") && q.includes("token_hash")) {
      return { rowCount: 1, rows: [{ id: fakeDeviceId }] };
    }
    if (q.startsWith("SELECT id FROM public.chat_users WHERE device_id = $1")) {
      return { rowCount: 1, rows: [{ id: fakeUserId }] };
    }
    if (q.includes("FROM public.chat_conversations c")) {
      capturedSql = q;
      return {
        rowCount: 1,
        rows: [{
          conversation_id: "44444444-4444-4444-8444-444444444444",
          last_message_text: "Ping",
          last_message_time: new Date().toISOString(),
          unread_count: 0,
          last_message_sender_id: fakeUserId,
          last_message_status: "delivered",
        }],
      };
    }
    return { rowCount: 0, rows: [] };
  };

  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const { port } = server.address();
  try {
    const res = await fetch(`http://127.0.0.1:${port}/api/chat/conversations?userId=${fakeUserId}`, {
      headers: { Authorization: `Bearer ${rawToken}` },
    });
    assert.equal(res.status, 200);
    const json = await res.json();
    assert.equal(json.conversations[0].last_message_sender_id, fakeUserId);
    assert.equal(json.conversations[0].last_message_status, "delivered");
    assert.ok(capturedSql.includes("lm.sender_id AS last_message_sender_id"));
    assert.ok(capturedSql.includes("lm.status AS last_message_status"));
    assert.ok(capturedSql.includes("LEFT JOIN LATERAL"));
  } finally {
    pool.query = origQuery;
    await new Promise((r) => server.close(r));
  }
});

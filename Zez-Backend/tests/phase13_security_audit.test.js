const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");
const crypto = require("node:crypto");

const { pool } = require("../src/db");
const app = require("../src/server");
const { hashToken } = require("../src/middleware/webSessionAuth");
const callEngine = require("../src/public/chat/callEngine");

function startTestServer() {
  return new Promise((resolve) => {
    const srv = http.createServer(app);
    srv.listen(0, "127.0.0.1", () => {
      const addr = srv.address();
      resolve({ server: srv, baseUrl: `http://127.0.0.1:${addr.port}` });
    });
  });
}

test("IMA-ADPCM codec in callEngine.js preserves 640-sample length and sine waveform", () => {
  const pcm = new Int16Array(640);
  for (let i = 0; i < 640; i++) {
    pcm[i] = Math.round(Math.sin((2 * Math.PI * 440 * i) / 16000) * 14000);
  }
  const encoded = callEngine.encodeAdpcmFrame(pcm);
  assert.equal(encoded[0], 1); // 16kHz rate code
  assert.equal(encoded.length, 4 + 320);

  const decoded = callEngine.decodeAdpcmFrame(encoded, 0);
  assert.ok(decoded instanceof Int16Array);
  assert.equal(decoded.length, 640);

  let dot = 0;
  let normA = 0;
  let normB = 0;
  for (let i = 0; i < 640; i++) {
    dot += pcm[i] * decoded[i];
    normA += pcm[i] * pcm[i];
    normB += decoded[i] * decoded[i];
  }
  const cosine = dot / (Math.sqrt(normA) * Math.sqrt(normB));
  assert.ok(cosine > 0.9, `Expected high waveform correlation, got ${cosine}`);
});

test("Security Audit: Cookie CSRF, Cross-User IDOR, Unsafe media_url, and CallHijack are blocked", async () => {
  const origQuery = pool.query.bind(pool);

  const aliceId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
  const bobId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
  const malloryId = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";
  const convAliceBob = "10101010-1010-4010-8010-101010101010";
  const msgAliceBob = "20202020-2020-4020-8020-202020202020";
  const callAliceBob = "30303030-3030-4030-8030-303030303030";

  const aliceSessionRaw = "alice_web_sid_secret_0001";
  const mallorySessionRaw = "mallory_web_sid_secret_0002";
  const alicePhoneTokenRaw = "alice_phone_bearer_secret_0001";
  const alicePhoneDeviceId = "40404040-4040-4040-8040-404040404040";

  const challenges = new Map();
  let deletedConvAudit = [];

  pool.query = async (sql, params = []) => {
    const q = String(sql).replace(/\s+/g, " ").trim();

    if (q.includes("FROM public.web_chat_sessions") && q.includes("token_hash")) {
      const h = params[0];
      if (h === hashToken(aliceSessionRaw)) {
        return {
          rowCount: 1,
          rows: [{
            id: "50505050-5050-4050-8050-505050505051",
            user_id: aliceId,
            browser_label: "Chrome · Windows",
            expires_at: new Date(Date.now() + 3600_000).toISOString(),
            revoked_at: null,
          }],
        };
      }
      if (h === hashToken(mallorySessionRaw)) {
        return {
          rowCount: 1,
          rows: [{
            id: "50505050-5050-4050-8050-505050505052",
            user_id: malloryId,
            browser_label: "Firefox · Linux",
            expires_at: new Date(Date.now() + 3600_000).toISOString(),
            revoked_at: null,
          }],
        };
      }
      return { rowCount: 0, rows: [] };
    }

    if (q.startsWith("UPDATE public.web_chat_sessions SET last_active_at")) {
      return { rowCount: 1, rows: [] };
    }

    if (q.includes("FROM public.devices") && q.includes("token_hash")) {
      if (params[0] === hashToken(alicePhoneTokenRaw)) {
        return { rowCount: 1, rows: [{ id: alicePhoneDeviceId }] };
      }
      return { rowCount: 0, rows: [] };
    }

    if (q.startsWith("SELECT id FROM public.chat_users WHERE device_id = $1")) {
      if (params[0] === alicePhoneDeviceId) return { rowCount: 1, rows: [{ id: aliceId }] };
      return { rowCount: 0, rows: [] };
    }

    if (q.includes("FROM public.chat_conversations") && (q.includes("user1_id = $2 OR user2_id = $2") || q.includes("WHERE id = $1"))) {
      const [cid, uid] = params;
      if (cid === convAliceBob && (!uid || uid === aliceId || uid === bobId)) {
        return {
          rowCount: 1,
          rows: [{ id: convAliceBob, user1_id: aliceId, user2_id: bobId, is_secret_mode: false, secret_session_id: null }],
        };
      }
      return { rowCount: 0, rows: [] };
    }

    if (q.includes("UPDATE public.chat_messages SET reaction = $1")) {
      const [reaction, mid, uid] = params;
      if (mid === msgAliceBob && (uid === aliceId || uid === bobId)) {
        return { rowCount: 1, rows: [{ id: mid, reaction, conversation_id: convAliceBob }] };
      }
      return { rowCount: 0, rows: [] };
    }

    if (q.startsWith("SELECT id FROM public.chat_messages WHERE id = $1")) {
      return params[0] === msgAliceBob ? { rowCount: 1, rows: [{ id: msgAliceBob }] } : { rowCount: 0, rows: [] };
    }

    if (q.includes("UPDATE public.chat_conversations SET deleted_for_users") && q.includes("AND (user1_id = $1 OR user2_id = $1)")) {
      deletedConvAudit.push({ sql: q, params });
      return { rowCount: 0, rows: [] };
    }

    if (q.includes("UPDATE public.active_calls") && q.includes("SET status = 'missed'")) {
      return { rowCount: 0, rows: [] };
    }

    if (q.includes("FROM public.active_calls") && q.includes("status = 'connected'")) {
      return { rowCount: 0, rows: [] };
    }

    if (q.includes("INSERT INTO public.active_calls")) {
      return {
        rowCount: 1,
        rows: [{
          id: callAliceBob,
          caller_id: aliceId,
          callee_id: bobId,
          call_type: "audio",
          status: "calling",
          caller_name: "Alice",
          caller_avatar: null,
          caller_phone: "9000000001",
          started_at: new Date().toISOString(),
        }],
      };
    }

    if (q.includes("SELECT id, name, avatar_url, phone_number FROM public.chat_users WHERE id = $1")) {
      const uid = params[0];
      return {
        rowCount: 1,
        rows: [{
          id: uid,
          name: uid === bobId ? "Bob" : "Alice",
          avatar_url: null,
          phone_number: uid === bobId ? "9000000002" : "9000000001",
        }],
      };
    }

    if (q.startsWith("SELECT * FROM public.active_calls WHERE id = $1")) {
      if (params[0] === callAliceBob) {
        return {
          rowCount: 1,
          rows: [{
            id: callAliceBob,
            caller_id: aliceId,
            callee_id: bobId,
            call_type: "audio",
            status: "calling",
            started_at: new Date().toISOString(),
          }],
        };
      }
      return { rowCount: 0, rows: [] };
    }

    if (q.startsWith("INSERT INTO public.web_qr_challenges")) {
      const id = crypto.randomUUID();
      challenges.set(id, {
        challenge_id: id,
        nonce_hash: params[0],
        browser_poll_hash: params[1],
        status: "pending",
        expires_at: params[4],
      });
      return { rowCount: 1, rows: [{ challenge_id: id, status: "pending", expires_at: params[4] }] };
    }

    if (q.startsWith("DELETE FROM public.web_qr_challenges")) {
      return { rowCount: 0, rows: [] };
    }

    if (q.includes("FROM public.web_qr_challenges") && q.includes("WHERE challenge_id = $1")) {
      const c = challenges.get(params[0]);
      return c ? { rowCount: 1, rows: [c] } : { rowCount: 0, rows: [] };
    }

    return { rowCount: 0, rows: [] };
  };

  const { server, baseUrl } = await startTestServer();
  try {
    // 1. CSRF cookie checks
    const csrfCrossSite = await fetch(`${baseUrl}/api/chat/web/logout`, {
      method: "POST",
      headers: { Cookie: `quacky_web_sid=${aliceSessionRaw}`, "Sec-Fetch-Site": "cross-site" },
    });
    assert.equal(csrfCrossSite.status, 403);

    const csrfBadOrigin = await fetch(`${baseUrl}/api/chat/messages/send`, {
      method: "POST",
      headers: {
        Cookie: `quacky_web_sid=${aliceSessionRaw}`,
        Origin: "https://evil-attacker.invalid",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ sender_id: aliceId, receiver_id: bobId, message_text: "hi" }),
    });
    assert.equal(csrfBadOrigin.status, 403);

    // 2. IDOR checks as Mallory
    const idorProfile = await fetch(`${baseUrl}/api/chat/profile`, {
      method: "POST",
      headers: {
        Cookie: `quacky_web_sid=${mallorySessionRaw}`,
        Origin: baseUrl,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ id: aliceId, phone_number: "9999999999", name: "Hacked Alice" }),
    });
    assert.equal(idorProfile.status, 403);

    const idorSecretGet = await fetch(`${baseUrl}/api/chat/conversation/${convAliceBob}/mode`, {
      headers: { Cookie: `quacky_web_sid=${mallorySessionRaw}` },
    });
    assert.equal(idorSecretGet.status, 403);

    const idorSecretPost = await fetch(`${baseUrl}/api/chat/conversation/${convAliceBob}/mode`, {
      method: "POST",
      headers: { Cookie: `quacky_web_sid=${mallorySessionRaw}`, Origin: baseUrl, "Content-Type": "application/json" },
      body: JSON.stringify({ userId: malloryId, isSecretMode: true }),
    });
    assert.equal(idorSecretPost.status, 403);

    const idorClear = await fetch(`${baseUrl}/api/chat/conversations/${convAliceBob}/clear`, {
      method: "POST",
      headers: { Cookie: `quacky_web_sid=${mallorySessionRaw}`, Origin: baseUrl, "Content-Type": "application/json" },
      body: JSON.stringify({ userId: malloryId }),
    });
    assert.equal(idorClear.status, 403);

    const idorReact = await fetch(`${baseUrl}/api/chat/messages/${msgAliceBob}/react`, {
      method: "POST",
      headers: { Cookie: `quacky_web_sid=${mallorySessionRaw}`, Origin: baseUrl, "Content-Type": "application/json" },
      body: JSON.stringify({ userId: malloryId, reaction: "👍" }),
    });
    assert.equal(idorReact.status, 403);

    const idorStatus = await fetch(`${baseUrl}/api/chat/messages/status`, {
      method: "POST",
      headers: { Cookie: `quacky_web_sid=${mallorySessionRaw}`, Origin: baseUrl, "Content-Type": "application/json" },
      body: JSON.stringify({ userId: aliceId, messageIds: [msgAliceBob], status: "read" }),
    });
    assert.equal(idorStatus.status, 403);

    await fetch(`${baseUrl}/api/chat/conversations/delete`, {
      method: "POST",
      headers: { Cookie: `quacky_web_sid=${mallorySessionRaw}`, Origin: baseUrl, "Content-Type": "application/json" },
      body: JSON.stringify({ userId: malloryId, conversationIds: [convAliceBob] }),
    });
    assert.ok(deletedConvAudit.some((x) => x.sql.includes("user1_id = $1 OR user2_id = $1") && x.params[0] === malloryId));

    // 3. Unsafe URL scheme check
    const unsafeMediaRes = await fetch(`${baseUrl}/api/chat/messages/send`, {
      method: "POST",
      headers: { Cookie: `quacky_web_sid=${aliceSessionRaw}`, Origin: baseUrl, "Content-Type": "application/json" },
      body: JSON.stringify({
        sender_id: aliceId,
        receiver_id: bobId,
        message_text: "Click me",
        media_url: "javascript:alert(document.cookie)",
        media_type: "file",
      }),
    });
    assert.equal(unsafeMediaRes.status, 400);

    // 4. Call cookie auth & non-participant hijack check
    const aliceCallInit = await fetch(`${baseUrl}/api/call/initiate`, {
      method: "POST",
      headers: { Cookie: `quacky_web_sid=${aliceSessionRaw}`, Origin: baseUrl, "Content-Type": "application/json" },
      body: JSON.stringify({ calleeId: bobId, callType: "audio" }),
    });
    assert.equal(aliceCallInit.status, 201);

    const malloryCallStatus = await fetch(`${baseUrl}/api/call/status?callId=${callAliceBob}`, {
      headers: { Cookie: `quacky_web_sid=${mallorySessionRaw}` },
    });
    assert.equal(malloryCallStatus.status, 403);

    const malloryCallEnd = await fetch(`${baseUrl}/api/call/end`, {
      method: "POST",
      headers: { Cookie: `quacky_web_sid=${mallorySessionRaw}`, Origin: baseUrl, "Content-Type": "application/json" },
      body: JSON.stringify({ callId: callAliceBob, reason: "ended" }),
    });
    assert.equal(malloryCallEnd.status, 403);

    // 5. QR challenge tampering (wrong poll token & wrong nonce)
    const qrCreate = await fetch(`${baseUrl}/api/chat/web/qr/create`, { method: "POST" });
    assert.equal(qrCreate.status, 200);
    const qrData = await qrCreate.json();

    const wrongPoll = await fetch(`${baseUrl}/api/chat/web/qr/${qrData.challengeId}/status`, {
      headers: { "X-Poll-Token": "forged_poll_token_value_123456" },
    });
    assert.equal(wrongPoll.status, 403);

    const wrongNonce = await fetch(`${baseUrl}/api/chat/web/qr/approve`, {
      method: "POST",
      headers: { Authorization: `Bearer ${alicePhoneTokenRaw}`, "Content-Type": "application/json" },
      body: JSON.stringify({ challengeId: qrData.challengeId, nonce: "forged_nonce_value_123456" }),
    });
    assert.ok(wrongNonce.status === 400 || wrongNonce.status === 403);
  } finally {
    pool.query = origQuery;
    server.close();
  }
});

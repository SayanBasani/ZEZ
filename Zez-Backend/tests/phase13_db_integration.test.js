const test = require("node:test");
const assert = require("node:assert/strict");
const crypto = require("node:crypto");

const { pool, initializeDatabase } = require("../src/db");
const { deviceAuth } = require("../src/middleware/deviceAuth");
const { TriangleChainRepository } = require("../games/triangle-chain/repository");
const { TriangleChainService } = require("../games/triangle-chain/service");
const { SnakesLaddersRepository } = require("../games/snakes-and-ladders/repository");
const { SnakesLaddersService } = require("../games/snakes-and-ladders/service");

const runId = crypto.randomUUID().slice(0, 8);
const devAId = crypto.randomUUID();
const devBId = crypto.randomUUID();
const tokenA = `p13_tok_a_${crypto.randomBytes(16).toString("hex")}`;
const tokenB = `p13_tok_b_${crypto.randomBytes(16).toString("hex")}`;
const hashA = crypto.createHash("sha256").update(tokenA).digest("hex");
const hashB = crypto.createHash("sha256").update(tokenB).digest("hex");
const userAId = crypto.randomUUID();
const userBId = crypto.randomUUID();
const convId = crypto.randomUUID();
const msgId = crypto.randomUUID();

const noopEvents = {
  emitInvitationEvent() {},
  emitSessionEvent() {},
};

test.before(async () => {
  await pool.query(
    `INSERT INTO public.devices (id, persistentid, androidid, token_hash, registration_status, device_name)
     VALUES ($1, $2, $3, $4, 'active', 'Phase13-DevA'),
            ($5, $6, $7, $8, 'active', 'Phase13-DevB')`,
    [
      devAId, `p13-pa-${runId}`, `p13-aa-${runId}`, hashA,
      devBId, `p13-pb-${runId}`, `p13-ab-${runId}`, hashB,
    ]
  );
  await pool.query(
    `INSERT INTO public.chat_users (id, phone_number, name, device_id)
     VALUES ($1, $2, 'Phase13 User A', $3),
            ($4, $5, 'Phase13 User B', $6)`,
    [
      userAId, `+1999${runId}01`, devAId,
      userBId, `+1999${runId}02`, devBId,
    ]
  );
});

test.after(async () => {
  await pool.query("DELETE FROM public.tc_invitations WHERE sender_id IN ($1, $2) OR receiver_id IN ($1, $2)", [userAId, userBId]).catch(() => {});
  await pool.query("DELETE FROM public.tc_sessions WHERE player1_id IN ($1, $2) OR player2_id IN ($1, $2)", [userAId, userBId]).catch(() => {});
  await pool.query("DELETE FROM public.sl_invitations WHERE sender_id IN ($1, $2) OR receiver_id IN ($1, $2)", [userAId, userBId]).catch(() => {});
  await pool.query("DELETE FROM public.sl_sessions WHERE player1_id IN ($1, $2) OR player2_id IN ($1, $2)", [userAId, userBId]).catch(() => {});
  await pool.query("DELETE FROM public.chat_messages WHERE id = $1", [msgId]).catch(() => {});
  await pool.query("DELETE FROM public.chat_conversations WHERE id = $1", [convId]).catch(() => {});
  await pool.query("DELETE FROM public.chat_users WHERE id IN ($1, $2)", [userAId, userBId]).catch(() => {});
  await pool.query("DELETE FROM public.devices WHERE id IN ($1, $2)", [devAId, devBId]).catch(() => {});
  await pool.end().catch(() => {});
});

test("Neon DB: deviceAuth resolves active device and rejects invalid token", async () => {
  let nextCalled = false;
  const reqValid = { get: (h) => (h.toLowerCase() === "authorization" ? `Bearer ${tokenA}` : "") };
  const resValid = { status: () => ({ json: () => {} }) };
  await deviceAuth(reqValid, resValid, () => { nextCalled = true; });
  assert.equal(nextCalled, true);
  assert.equal(reqValid.deviceId, devAId);

  let statusCode = 0;
  const reqInvalid = { get: (h) => (h.toLowerCase() === "authorization" ? "Bearer invalid-token" : "") };
  const resInvalid = { status: (s) => { statusCode = s; return { json: () => {} }; } };
  await deviceAuth(reqInvalid, resInvalid, () => {});
  assert.equal(statusCode, 401);
});

test("Neon DB: chat user update, conversation, message persistence, and deletion", async () => {
  await pool.query("UPDATE public.chat_users SET name = $1 WHERE id = $2 AND device_id = $3", ["Phase13 Updated A", userAId, devAId]);
  const updated = await pool.query("SELECT name FROM public.chat_users WHERE id = $1", [userAId]);
  assert.equal(updated.rows[0].name, "Phase13 Updated A");

  await pool.query(
    `INSERT INTO public.chat_conversations (id, user1_id, user2_id) VALUES ($1, $2, $3)`,
    [convId, userAId, userBId]
  );
  await pool.query(
    `INSERT INTO public.chat_messages (id, conversation_id, sender_id, receiver_id, message_text) VALUES ($1, $2, $3, $4, 'phase13-hello')`,
    [msgId, convId, userAId, userBId]
  );
  const fetched = await pool.query("SELECT message_text, sender_id FROM public.chat_messages WHERE id = $1", [msgId]);
  assert.equal(fetched.rowCount, 1);
  assert.equal(fetched.rows[0].message_text, "phase13-hello");

  await pool.query("DELETE FROM public.chat_messages WHERE id = $1", [msgId]);
  const afterDelete = await pool.query("SELECT id FROM public.chat_messages WHERE id = $1", [msgId]);
  assert.equal(afterDelete.rowCount, 0);
});

test("Neon DB: Triangle Chain full persistence lifecycle", async () => {
  const repo = new TriangleChainRepository(pool);
  const service = new TriangleChainService(repo, noopEvents);

  const inv = await service.createInvitation({ senderId: userAId, receiverId: userBId, boardSize: "COMPACT_37" });
  assert.ok(inv.id);
  const accepted = await service.acceptInvitation(inv.id, userBId);
  assert.equal(accepted.session.status, "ACTIVE");

  const firstTurn = accepted.session.currentTurnPlayerId;
  const moveRes = await service.submitMove({
    gameId: accepted.session.id,
    userId: firstTurn,
    actionId: `p13-tc-${runId}`,
    startPegId: 0,
    endPegId: 3,
  });
  assert.equal(moveRes.session.placedBands.length, 1);

  const resigned = await service.resign(accepted.session.id, firstTurn);
  assert.equal(resigned.status, "ABANDONED");
});

test("Neon DB: Snakes & Ladders full persistence lifecycle", async () => {
  const repo = new SnakesLaddersRepository(pool);
  const service = new SnakesLaddersService(repo, noopEvents);

  const inv = await service.createInvitation({ senderId: userAId, receiverId: userBId });
  assert.ok(inv.id);
  const accepted = await service.acceptInvitation(inv.id, userBId);
  assert.equal(accepted.session.status, "ACTIVE");

  const firstTurn = accepted.session.currentTurnPlayerId;
  const rollRes = await service.rollDiceAndMove({
    gameId: accepted.session.id,
    userId: firstTurn,
    actionId: `p13-sl-${runId}`,
  });
  assert.ok(rollRes.move.diceValue >= 1 && rollRes.move.diceValue <= 6);

  const resigned = await service.resignGame(accepted.session.id, firstTurn);
  assert.equal(resigned.status, "FINISHED");
});

test("Neon DB: concurrent queries and pool resilience", async () => {
  const results = await Promise.all(
    Array.from({ length: 10 }, (_, idx) => pool.query("SELECT $1::int AS n", [idx]))
  );
  assert.equal(results.length, 10);
  results.forEach((r, idx) => assert.equal(r.rows[0].n, idx));
});

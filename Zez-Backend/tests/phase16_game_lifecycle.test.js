const test = require("node:test");
const assert = require("node:assert/strict");
const crypto = require("node:crypto");

const { pool } = require("../src/db");
const { runLifecycleCleanup, getAdminGameMonitoring } = require("../src/services/gameLifecycle");
const { TriangleChainRepository } = require("../games/triangle-chain/repository");
const { TriangleChainService } = require("../games/triangle-chain/service");
const { SnakesLaddersRepository } = require("../games/snakes-and-ladders/repository");
const { SnakesLaddersService } = require("../games/snakes-and-ladders/service");

test("getAdminGameMonitoring aggregates Snakes & Ladders, Triangle Chain, and Tic-Tac-Toe", async () => {
  const mockPool = {
    query: async (sql) => {
      if (sql.includes("FROM public.sl_sessions")) {
        return { rows: [{ active_count: 1, completed_count: 2, cancelled_count: 1, expired_count: 1 }] };
      }
      if (sql.includes("FROM public.tc_sessions")) {
        return { rows: [{ active_count: 2, completed_count: 3, cancelled_count: 0, expired_count: 1 }] };
      }
      if (sql.includes("FROM public.chat_games")) {
        return { rows: [{ active_count: 1, completed_count: 4, expired_count: 2 }] };
      }
      if (sql.includes("FROM public.sl_invitations")) {
        return { rows: [{ waiting_count: 1, expired_count: 1 }] };
      }
      if (sql.includes("FROM public.tc_invitations")) {
        return { rows: [{ waiting_count: 2, expired_count: 1 }] };
      }
      if (sql.includes("connected_players")) {
        return { rows: [{ connected_players: 4 }] };
      }
      return { rows: [] };
    },
  };

  const mon = await getAdminGameMonitoring(mockPool);
  assert.equal(mon.summary.activeSessions, 4);
  assert.equal(mon.summary.waitingInvitations, 3);
  assert.equal(mon.summary.completedGames, 9);
  assert.equal(mon.summary.cancelledSessions, 1);
  assert.equal(mon.summary.expiredSessions, 6);
  assert.equal(mon.breakdown.triangleChain.active, 2);
  assert.equal(mon.breakdown.triangleChain.completed, 3);
  assert.equal(mon.breakdown.snakesAndLadders.active, 1);
  assert.equal(mon.breakdown.ticTacToe.active, 1);
});

test("Neon DB: concurrent join idempotency, reconnect, and idempotent cleanup", async () => {
  const runId = crypto.randomUUID().slice(0, 8);
  const devA = crypto.randomUUID();
  const devB = crypto.randomUUID();
  const userA = crypto.randomUUID();
  const userB = crypto.randomUUID();

  await pool.query(
    `INSERT INTO public.devices (id, persistentid, androidid, token_hash, registration_status, device_name)
     VALUES ($1, $2, $3, $4, 'active', 'P16-A'),
            ($5, $6, $7, $8, 'active', 'P16-B')`,
    [
      devA, `p16-pa-${runId}`, `p16-aa-${runId}`, crypto.randomBytes(32).toString("hex"),
      devB, `p16-pb-${runId}`, `p16-ab-${runId}`, crypto.randomBytes(32).toString("hex"),
    ]
  );
  await pool.query(
    `INSERT INTO public.chat_users (id, phone_number, name, device_id)
     VALUES ($1, $2, 'P16 A', $3),
            ($4, $5, 'P16 B', $6)`,
    [userA, `+1555${runId}01`, devA, userB, `+1555${runId}02`, devB]
  );

  const noopEvents = { emitInvitationEvent() {}, emitSessionEvent() {} };
  const tcService = new TriangleChainService(new TriangleChainRepository(pool), noopEvents);
  const slService = new SnakesLaddersService(new SnakesLaddersRepository(pool), noopEvents);

  try {
    // 1. Concurrent acceptInvitation on Triangle Chain yields single session without duplicate creation
    const tcInv = await tcService.createInvitation({ senderId: userA, receiverId: userB, boardSize: "COMPACT_37" });
    const [tcAcc1, tcAcc2] = await Promise.all([
      tcService.acceptInvitation(tcInv.id, userB),
      tcService.acceptInvitation(tcInv.id, userB),
    ]);
    assert.equal(tcAcc1.session.id, tcAcc2.session.id);

    // 2. Disconnect & Reconnect preserves session and restores ONLINE state
    await tcService.handleConnectionChange(tcAcc1.session.id, userA, "DISCONNECTED");
    const tcReconn = await tcService.handleConnectionChange(tcAcc1.session.id, userA, "ONLINE");
    assert.equal(tcReconn.status, "ACTIVE");

    // 3. Snakes & Ladders reconnect & idempotent cleanup preserves active session
    const slInv = await slService.createInvitation({ senderId: userA, receiverId: userB });
    const slAcc = await slService.acceptInvitation(slInv.id, userB);
    await slService.disconnectPlayer(slAcc.session.id, userA);
    const slReconn = await slService.reconnectPlayer(slAcc.session.id, userA);
    assert.equal(slReconn.status, "ACTIVE");

    const clean1 = await runLifecycleCleanup(pool, { activeIdleTtlMinutes: 30 });
    assert.equal(clean1.skipped, false);
    const clean2 = await runLifecycleCleanup(pool, { activeIdleTtlMinutes: 30 });
    assert.equal(clean2.skipped, false);

    // Active sessions touched within last 30m must NOT be expired by cleanup
    const tcStillActive = await pool.query("SELECT status FROM public.tc_sessions WHERE id = $1", [tcAcc1.session.id]);
    assert.equal(tcStillActive.rows[0].status, "ACTIVE");
    const slStillActive = await pool.query("SELECT status FROM public.sl_sessions WHERE id = $1", [slAcc.session.id]);
    assert.equal(slStillActive.rows[0].status, "ACTIVE");
  } finally {
    await pool.query("DELETE FROM public.tc_invitations WHERE sender_id IN ($1,$2) OR receiver_id IN ($1,$2)", [userA, userB]).catch(() => {});
    await pool.query("DELETE FROM public.tc_sessions WHERE player1_id IN ($1,$2) OR player2_id IN ($1,$2)", [userA, userB]).catch(() => {});
    await pool.query("DELETE FROM public.sl_invitations WHERE sender_id IN ($1,$2) OR receiver_id IN ($1,$2)", [userA, userB]).catch(() => {});
    await pool.query("DELETE FROM public.sl_sessions WHERE player1_id IN ($1,$2) OR player2_id IN ($1,$2)", [userA, userB]).catch(() => {});
    await pool.query("DELETE FROM public.chat_users WHERE id IN ($1,$2)", [userA, userB]).catch(() => {});
    await pool.query("DELETE FROM public.devices WHERE id IN ($1,$2)", [devA, devB]).catch(() => {});
    await pool.end().catch(() => {});
  }
});

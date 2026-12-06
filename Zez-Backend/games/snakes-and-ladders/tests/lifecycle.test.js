const assert = require("node:assert/strict");
const test = require("node:test");
const {
  LIFECYCLE_STATE,
  mapChatGameLifecycle,
  mapSlSessionLifecycle,
  mapSlInvitationLifecycle,
  runLifecycleCleanup,
  getAdminGameMonitoring,
  recordGameFailure,
} = require("../../../src/services/gameLifecycle");
const { SnakesLaddersService } = require("../service");
const { SnakesLaddersEvents } = require("../events");

test("lifecycle state mappings cover all canonical states", () => {
  assert.equal(mapChatGameLifecycle({ status: "waiting", guest_joined: false }), LIFECYCLE_STATE.WAITING_FOR_PLAYER);
  assert.equal(mapChatGameLifecycle({ status: "waiting", guest_joined: true }), LIFECYCLE_STATE.ACTIVE);
  assert.equal(mapChatGameLifecycle({ status: "playing" }), LIFECYCLE_STATE.ACTIVE);
  assert.equal(mapChatGameLifecycle({ status: "won" }), LIFECYCLE_STATE.COMPLETED);
  assert.equal(mapChatGameLifecycle({ status: "draw" }), LIFECYCLE_STATE.COMPLETED);
  assert.equal(mapChatGameLifecycle({ status: "ended", ended_by: "u1" }), LIFECYCLE_STATE.COMPLETED);
  assert.equal(mapChatGameLifecycle({ status: "ended", ended_by: null }), LIFECYCLE_STATE.CANCELLED);
  assert.equal(mapChatGameLifecycle({ status: "expired" }), LIFECYCLE_STATE.EXPIRED);

  assert.equal(mapSlSessionLifecycle({ status: "ACTIVE" }), LIFECYCLE_STATE.ACTIVE);
  assert.equal(mapSlSessionLifecycle({ status: "FINISHED" }), LIFECYCLE_STATE.COMPLETED);
  assert.equal(mapSlSessionLifecycle({ status: "ABANDONED" }), LIFECYCLE_STATE.CANCELLED);
  assert.equal(mapSlSessionLifecycle({ status: "EXPIRED" }), LIFECYCLE_STATE.EXPIRED);

  assert.equal(mapSlInvitationLifecycle({ status: "PENDING" }), LIFECYCLE_STATE.INVITATION_SENT);
  assert.equal(mapSlInvitationLifecycle({ status: "ACCEPTED" }), LIFECYCLE_STATE.ACTIVE);
  assert.equal(mapSlInvitationLifecycle({ status: "DECLINED" }), LIFECYCLE_STATE.CANCELLED);
  assert.equal(mapSlInvitationLifecycle({ status: "EXPIRED" }), LIFECYCLE_STATE.EXPIRED);
});

test("createInvitation deduplicates active pending invitations between same players", async () => {
  const senderId = "11111111-1111-4111-8111-111111111111";
  const receiverId = "22222222-2222-4222-8222-222222222222";
  const existingInv = {
    id: "33333333-3333-4333-8333-333333333333",
    sender_id: senderId,
    receiver_id: receiverId,
    status: "PENDING",
    expires_at: new Date(Date.now() + 60000).toISOString(),
  };
  let createdCalls = 0;
  const mockRepo = {
    findUserBasic: async (id) => ({ id, name: id === senderId ? "P1" : "P2", avatar_url: null }),
    findActivePendingInvitation: async () => existingInv,
    createInvitation: async () => {
      createdCalls += 1;
      return existingInv;
    },
  };
  const service = new SnakesLaddersService(mockRepo, new SnakesLaddersEvents());
  const inv = await service.createInvitation({ senderId, receiverId });
  assert.equal(inv.id, existingInv.id);
  assert.equal(createdCalls, 0);
});

test("runLifecycleCleanup is idempotent and preserves completed history", async () => {
  const executedSql = [];
  const mockPool = {
    query: async (sql) => {
      executedSql.push(sql);
      if (sql.includes("UPDATE public.sl_invitations")) return { rowCount: 2 };
      if (sql.includes("UPDATE public.sl_sessions")) return { rowCount: 1 };
      if (sql.includes("UPDATE public.chat_games")) return { rowCount: 3 };
      if (sql.includes("DELETE FROM public.sl_invitations")) return { rowCount: 4 };
      return { rowCount: 0, rows: [] };
    },
  };

  const res = await runLifecycleCleanup(mockPool);
  assert.equal(res.skipped, false);
  assert.equal(res.expiredInvitations, 2);
  assert.equal(res.expiredSlSessions, 1);
  assert.equal(res.expiredTttGames, 3);
  assert.equal(res.prunedInvitations, 4);

  // Ensure no DELETE touches sl_sessions, sl_move_history, or chat_games
  for (const sql of executedSql) {
    assert.equal(sql.includes("DELETE FROM public.sl_sessions"), false);
    assert.equal(sql.includes("DELETE FROM public.sl_move_history"), false);
    assert.equal(sql.includes("DELETE FROM public.chat_games"), false);
  }
});

test("getAdminGameMonitoring aggregates summary, active sessions, and failures", async () => {
  recordGameFailure("tictactoe", "test_case", new Error("Simulated test failure"));
  const mockPool = {
    query: async (sql) => {
      if (sql.includes("FROM public.sl_sessions") && sql.includes("active_count")) {
        return { rows: [{ active_count: 2, completed_count: 5, cancelled_count: 1, expired_count: 1 }] };
      }
      if (sql.includes("FROM public.chat_games") && sql.includes("active_count")) {
        return { rows: [{ active_count: 1, completed_count: 8, expired_count: 2 }] };
      }
      if (sql.includes("FROM public.sl_invitations")) {
        return { rows: [{ waiting_count: 3, expired_count: 4 }] };
      }
      if (sql.includes("connected_players")) {
        return { rows: [{ connected_players: 4 }] };
      }
      return {
        rows: [
          { game_type: "snakes_and_ladders", id: "g1", status: "ACTIVE", version: 3, player1_name: "A", player2_name: "B" },
        ],
      };
    },
  };

  const monitor = await getAdminGameMonitoring(mockPool);
  assert.equal(monitor.summary.activeSessions, 3);
  assert.equal(monitor.summary.waitingInvitations, 3);
  assert.equal(monitor.summary.completedGames, 13);
  assert.equal(monitor.summary.expiredSessions, 7);
  assert.equal(monitor.summary.cancelledSessions, 1);
  assert.equal(monitor.summary.connectedPlayers, 4);
  assert.equal(monitor.activeSessions.length, 1);
  assert.ok(monitor.recentFailures.length >= 1);
});

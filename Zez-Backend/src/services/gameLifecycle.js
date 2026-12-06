const LIFECYCLE_STATE = Object.freeze({
  CREATED: "CREATED",
  INVITATION_SENT: "INVITATION_SENT",
  WAITING_FOR_PLAYER: "WAITING_FOR_PLAYER",
  ACTIVE: "ACTIVE",
  COMPLETED: "COMPLETED",
  CANCELLED: "CANCELLED",
  EXPIRED: "EXPIRED",
});

const MAX_RECENT_FAILURES = 20;

const telemetry = {
  lastRunAt: null,
  lastDurationMs: 0,
  totalRuns: 0,
  expiredInvitationsMarked: 0,
  staleSlSessionsExpired: 0,
  staleTcSessionsExpired: 0,
  staleTttGamesExpired: 0,
  prunedOldInvitations: 0,
  recentFailures: [],
};

let cleanupTimer = null;
let cleanupInFlight = false;

function mapChatGameLifecycle(row) {
  if (!row) return LIFECYCLE_STATE.CREATED;
  switch (row.status) {
    case "waiting":
      return row.guest_joined ? LIFECYCLE_STATE.ACTIVE : LIFECYCLE_STATE.WAITING_FOR_PLAYER;
    case "playing":
      return LIFECYCLE_STATE.ACTIVE;
    case "won":
    case "draw":
      return LIFECYCLE_STATE.COMPLETED;
    case "ended":
      return row.ended_by ? LIFECYCLE_STATE.COMPLETED : LIFECYCLE_STATE.CANCELLED;
    case "expired":
      return LIFECYCLE_STATE.EXPIRED;
    default:
      return LIFECYCLE_STATE.ACTIVE;
  }
}

function mapSlSessionLifecycle(row) {
  if (!row) return LIFECYCLE_STATE.CREATED;
  switch (row.status) {
    case "ACTIVE":
      return LIFECYCLE_STATE.ACTIVE;
    case "FINISHED":
      return LIFECYCLE_STATE.COMPLETED;
    case "ABANDONED":
      return LIFECYCLE_STATE.CANCELLED;
    case "EXPIRED":
      return LIFECYCLE_STATE.EXPIRED;
    default:
      return LIFECYCLE_STATE.ACTIVE;
  }
}

function mapSlInvitationLifecycle(row) {
  if (!row) return LIFECYCLE_STATE.CREATED;
  switch (row.status) {
    case "PENDING":
      return LIFECYCLE_STATE.INVITATION_SENT;
    case "ACCEPTED":
      return LIFECYCLE_STATE.ACTIVE;
    case "DECLINED":
    case "CANCELLED":
      return LIFECYCLE_STATE.CANCELLED;
    case "EXPIRED":
      return LIFECYCLE_STATE.EXPIRED;
    default:
      return LIFECYCLE_STATE.INVITATION_SENT;
  }
}

function recordGameFailure(gameType, context, error) {
  const entry = {
    timestamp: new Date().toISOString(),
    gameType: gameType || "unknown",
    context: context || "unknown",
    message: error && error.message ? String(error.message).slice(0, 240) : String(error || "Unknown error"),
  };
  telemetry.recentFailures.unshift(entry);
  if (telemetry.recentFailures.length > MAX_RECENT_FAILURES) {
    telemetry.recentFailures.length = MAX_RECENT_FAILURES;
  }
}

/**
 * Idempotent, retention-safe lifecycle cleanup.
 * Never deletes completed game history (sl_sessions FINISHED/ABANDONED, sl_move_history, or chat_games won/draw/ended).
 */
async function runLifecycleCleanup(pool, options = {}) {
  if (!pool || cleanupInFlight) {
    return { skipped: true, ...telemetry };
  }

  const invWaitMinutes = Number(options.tttWaitingTtlMinutes || 15);
  const activeIdleMinutes = Number(options.activeIdleTtlMinutes || 30);
  const pruneInvDays = Number(options.pruneOldInvitationsDays || 7);

  cleanupInFlight = true;
  const startedMs = Date.now();

  try {
    // 1. Mark expired Snakes & Ladders invitations
    const invRes = await pool.query(
      `UPDATE public.sl_invitations
       SET status = 'EXPIRED'
       WHERE status = 'PENDING'
         AND expires_at <= NOW()`
    );

    // 2. Expire truly stale Snakes & Ladders ACTIVE sessions (no player seen & no update within activeIdleMinutes)
    const slRes = await pool.query(
      `UPDATE public.sl_sessions s
       SET status = 'EXPIRED',
           finished_at = COALESCE(s.finished_at, NOW()),
           updated_at = NOW(),
           state_version = s.state_version + 1
       WHERE s.status = 'ACTIVE'
         AND s.updated_at < NOW() - ($1 * INTERVAL '1 minute')
         AND NOT EXISTS (
           SELECT 1 FROM public.sl_player_states ps
           WHERE ps.game_id = s.id
             AND ps.last_seen_at >= NOW() - ($1 * INTERVAL '1 minute')
         )`,
      [activeIdleMinutes]
    );

    // 3. Expire stale Tic-Tac-Toe waiting/playing sessions without touching completed/ended history
    const tttRes = await pool.query(
      `UPDATE public.chat_games
       SET status = 'expired',
           version = version + 1,
           updated_at = NOW()
       WHERE (status = 'waiting' AND updated_at < NOW() - ($1 * INTERVAL '1 minute'))
          OR (status = 'playing' AND updated_at < NOW() - ($2 * INTERVAL '1 minute'))`,
      [invWaitMinutes, activeIdleMinutes]
    );

    // 4. Prune old unaccepted/expired invitations older than retention window (never touches accepted game links)
    const pruneRes = await pool.query(
      `DELETE FROM public.sl_invitations
       WHERE status IN ('EXPIRED', 'DECLINED', 'CANCELLED')
         AND game_id IS NULL
         AND created_at < NOW() - ($1 * INTERVAL '1 day')`,
      [pruneInvDays]
    );

    // 5. Triangle Chain lifecycle cleanup (invitations, stale active sessions, old unaccepted invites)
    const tcInvRes = await pool.query(
      `UPDATE public.tc_invitations
       SET status = 'EXPIRED'
       WHERE status = 'PENDING'
         AND expires_at <= NOW()`
    ).catch(() => ({ rowCount: 0 }));

    const tcSesRes = await pool.query(
      `UPDATE public.tc_sessions
       SET status = 'EXPIRED',
           finished_at = COALESCE(finished_at, NOW()),
           updated_at = NOW(),
           state_version = state_version + 1
       WHERE status = 'ACTIVE'
         AND updated_at < NOW() - ($1 * INTERVAL '1 minute')
         AND player1_last_seen_at < NOW() - ($1 * INTERVAL '1 minute')
         AND player2_last_seen_at < NOW() - ($1 * INTERVAL '1 minute')`,
      [activeIdleMinutes]
    ).catch(() => ({ rowCount: 0 }));

    const tcPruneRes = await pool.query(
      `DELETE FROM public.tc_invitations
       WHERE status IN ('EXPIRED', 'DECLINED', 'CANCELLED')
         AND game_id IS NULL
         AND created_at < NOW() - ($1 * INTERVAL '1 day')`,
      [pruneInvDays]
    ).catch(() => ({ rowCount: 0 }));

    const expiredInvitations = Number(invRes.rowCount || 0) + Number(tcInvRes.rowCount || 0);
    const expiredSlSessions = Number(slRes.rowCount || 0);
    const expiredTcSessions = Number(tcSesRes.rowCount || 0);
    const expiredTttGames = Number(tttRes.rowCount || 0);
    const prunedInvitations = Number(pruneRes.rowCount || 0) + Number(tcPruneRes.rowCount || 0);

    telemetry.lastRunAt = new Date().toISOString();
    telemetry.lastDurationMs = Date.now() - startedMs;
    telemetry.totalRuns += 1;
    telemetry.expiredInvitationsMarked += expiredInvitations;
    telemetry.staleSlSessionsExpired += expiredSlSessions;
    telemetry.staleTcSessionsExpired += expiredTcSessions;
    telemetry.staleTttGamesExpired += expiredTttGames;
    telemetry.prunedOldInvitations += prunedInvitations;

    return {
      skipped: false,
      expiredInvitations,
      expiredSlSessions,
      expiredTcSessions,
      expiredTttGames,
      prunedInvitations,
      durationMs: telemetry.lastDurationMs,
    };
  } catch (err) {
    recordGameFailure("lifecycle", "cleanup", err);
    throw err;
  } finally {
    cleanupInFlight = false;
  }
}

function startLifecycleCleanupScheduler(pool, intervalMs = 5 * 60 * 1000) {
  if (cleanupTimer || !pool) return;
  cleanupTimer = setInterval(() => {
    runLifecycleCleanup(pool).catch((err) => {
      console.error("[GameLifecycle] Scheduled cleanup error:", err && err.message ? err.message : err);
    });
  }, intervalMs);
  if (typeof cleanupTimer.unref === "function") {
    cleanupTimer.unref();
  }
}

function stopLifecycleCleanupScheduler() {
  if (cleanupTimer) {
    clearInterval(cleanupTimer);
    cleanupTimer = null;
  }
}

function getCleanupTelemetry() {
  return {
    lastRunAt: telemetry.lastRunAt,
    lastDurationMs: telemetry.lastDurationMs,
    totalRuns: telemetry.totalRuns,
    expiredInvitationsMarked: telemetry.expiredInvitationsMarked,
    staleSlSessionsExpired: telemetry.staleSlSessionsExpired,
    staleTcSessionsExpired: telemetry.staleTcSessionsExpired,
    staleTttGamesExpired: telemetry.staleTttGamesExpired,
    prunedOldInvitations: telemetry.prunedOldInvitations,
  };
}

async function getAdminGameMonitoring(pool) {
  const [slSummaryRes, tttSummaryRes, invSummaryRes, connectedRes, activeListRes, tcSummaryRes, tcInvSummaryRes] = await Promise.all([
    pool.query(`
      SELECT
        COUNT(*) FILTER (WHERE status = 'ACTIVE')::int AS active_count,
        COUNT(*) FILTER (WHERE status = 'FINISHED')::int AS completed_count,
        COUNT(*) FILTER (WHERE status = 'ABANDONED')::int AS cancelled_count,
        COUNT(*) FILTER (WHERE status = 'EXPIRED')::int AS expired_count
      FROM public.sl_sessions
    `),
    pool.query(`
      SELECT
        COUNT(*) FILTER (WHERE status IN ('waiting', 'playing'))::int AS active_count,
        COUNT(*) FILTER (WHERE status IN ('won', 'draw', 'ended'))::int AS completed_count,
        COUNT(*) FILTER (WHERE status = 'expired')::int AS expired_count
      FROM public.chat_games
    `),
    pool.query(`
      SELECT
        COUNT(*) FILTER (WHERE status = 'PENDING' AND expires_at > NOW())::int AS waiting_count,
        COUNT(*) FILTER (WHERE status = 'EXPIRED' OR (status = 'PENDING' AND expires_at <= NOW()))::int AS expired_count
      FROM public.sl_invitations
    `),
    pool.query(`
      SELECT COUNT(DISTINCT ps.user_id)::int AS connected_players
      FROM public.sl_player_states ps
      JOIN public.sl_sessions s ON s.id = ps.game_id
      WHERE s.status = 'ACTIVE'
        AND ps.connected_status = 'ONLINE'
        AND ps.last_seen_at >= NOW() - INTERVAL '5 minutes'
    `),
    pool.query(`
      SELECT 'snakes_and_ladders' AS game_type,
             s.id,
             s.status,
             s.state_version AS version,
             u1.name AS player1_name,
             u2.name AS player2_name,
             s.updated_at
      FROM public.sl_sessions s
      LEFT JOIN public.chat_users u1 ON u1.id = s.player1_id
      LEFT JOIN public.chat_users u2 ON u2.id = s.player2_id
      WHERE s.status = 'ACTIVE'
      UNION ALL
      SELECT g.game_type,
             g.id,
             g.status,
             g.version,
             g.host_name AS player1_name,
             g.guest_name AS player2_name,
             g.updated_at
      FROM public.chat_games g
      WHERE g.status IN ('waiting', 'playing')
      UNION ALL
      SELECT 'triangle_chain' AS game_type,
             tc.id,
             tc.status,
             tc.state_version AS version,
             u1.name AS player1_name,
             u2.name AS player2_name,
             tc.updated_at
      FROM public.tc_sessions tc
      LEFT JOIN public.chat_users u1 ON u1.id = tc.player1_id
      LEFT JOIN public.chat_users u2 ON u2.id = tc.player2_id
      WHERE tc.status = 'ACTIVE'
      ORDER BY updated_at DESC
      LIMIT 25
    `),
    pool.query(`
      SELECT
        COUNT(*) FILTER (WHERE status = 'ACTIVE')::int AS active_count,
        COUNT(*) FILTER (WHERE status = 'FINISHED')::int AS completed_count,
        COUNT(*) FILTER (WHERE status = 'ABANDONED')::int AS cancelled_count,
        COUNT(*) FILTER (WHERE status = 'EXPIRED')::int AS expired_count
      FROM public.tc_sessions
    `).catch(() => ({ rows: [{}] })),
    pool.query(`
      SELECT
        COUNT(*) FILTER (WHERE status = 'PENDING' AND expires_at > NOW())::int AS waiting_count,
        COUNT(*) FILTER (WHERE status = 'EXPIRED' OR (status = 'PENDING' AND expires_at <= NOW()))::int AS expired_count
      FROM public.tc_invitations
    `).catch(() => ({ rows: [{}] })),
  ]);

  const sl = slSummaryRes.rows[0] || {};
  const tc = (tcSummaryRes && tcSummaryRes.rows && tcSummaryRes.rows[0]) || {};
  const ttt = tttSummaryRes.rows[0] || {};
  const inv = invSummaryRes.rows[0] || {};
  const tcInv = (tcInvSummaryRes && tcInvSummaryRes.rows && tcInvSummaryRes.rows[0]) || {};
  const conn = connectedRes.rows[0] || {};

  return {
    summary: {
      activeSessions: Number(sl.active_count || 0) + Number(tc.active_count || 0) + Number(ttt.active_count || 0),
      waitingInvitations: Number(inv.waiting_count || 0) + Number(tcInv.waiting_count || 0),
      completedGames: Number(sl.completed_count || 0) + Number(tc.completed_count || 0) + Number(ttt.completed_count || 0),
      expiredSessions: Number(sl.expired_count || 0) + Number(tc.expired_count || 0) + Number(ttt.expired_count || 0) + Number(inv.expired_count || 0) + Number(tcInv.expired_count || 0),
      cancelledSessions: Number(sl.cancelled_count || 0) + Number(tc.cancelled_count || 0),
      connectedPlayers: Number(conn.connected_players || 0),
    },
    breakdown: {
      snakesAndLadders: {
        active: Number(sl.active_count || 0),
        completed: Number(sl.completed_count || 0),
        cancelled: Number(sl.cancelled_count || 0),
        expired: Number(sl.expired_count || 0),
      },
      triangleChain: {
        active: Number(tc.active_count || 0),
        completed: Number(tc.completed_count || 0),
        cancelled: Number(tc.cancelled_count || 0),
        expired: Number(tc.expired_count || 0),
      },
      ticTacToe: {
        active: Number(ttt.active_count || 0),
        completed: Number(ttt.completed_count || 0),
        expired: Number(ttt.expired_count || 0),
      },
      invitations: {
        waiting: Number(inv.waiting_count || 0) + Number(tcInv.waiting_count || 0),
        expired: Number(inv.expired_count || 0) + Number(tcInv.expired_count || 0),
      },
    },
    activeSessions: activeListRes.rows || [],
    recentFailures: telemetry.recentFailures.slice(0, MAX_RECENT_FAILURES),
    cleanup: getCleanupTelemetry(),
  };
}

module.exports = {
  LIFECYCLE_STATE,
  mapChatGameLifecycle,
  mapSlSessionLifecycle,
  mapSlInvitationLifecycle,
  recordGameFailure,
  runLifecycleCleanup,
  startLifecycleCleanupScheduler,
  stopLifecycleCleanupScheduler,
  getCleanupTelemetry,
  getAdminGameMonitoring,
};

const crypto = require("node:crypto");
const { BOARD_SIZES, BOARD_SPECS, normalizeBoardSize } = require("./board-config");
const {
  GAME_TYPE,
  INVITATION_STATUS,
  SESSION_STATUS,
  CONNECTION_STATUS,
  DEFAULT_PLAYER_COLORS,
} = require("./types");

let tablesInitialized = false;
let initPromise = null;

async function ensureTables(pool) {
  if (tablesInitialized) return;
  if (initPromise) return initPromise;

  initPromise = (async () => {
    // Fast read-only existence check avoids acquiring DDL locks when tables already exist
    const check = await pool.query(`
      SELECT
        to_regclass('public.tc_invitations') IS NOT NULL AS has_inv,
        to_regclass('public.tc_sessions') IS NOT NULL AS has_sess,
        to_regclass('public.tc_move_history') IS NOT NULL AS has_moves
    `);
    const row = check.rows && check.rows[0];
    if (row && row.has_inv && row.has_sess && row.has_moves) {
      tablesInitialized = true;
      return;
    }

    const client = await pool.connect();
    try {
      await client.query("BEGIN");
      await client.query("SELECT pg_advisory_xact_lock(hashtextextended('zez-tc-ensure-tables', 0))");
      await client.query(`
        CREATE TABLE IF NOT EXISTS public.tc_invitations (
          id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
          sender_id UUID NOT NULL REFERENCES public.chat_users(id) ON DELETE CASCADE,
          receiver_id UUID NOT NULL REFERENCES public.chat_users(id) ON DELETE CASCADE,
          conversation_id UUID REFERENCES public.chat_conversations(id) ON DELETE SET NULL,
          game_type VARCHAR(64) NOT NULL DEFAULT '${GAME_TYPE}',
          board_size VARCHAR(24) NOT NULL DEFAULT '${BOARD_SIZES.STANDARD_61}',
          status VARCHAR(24) NOT NULL DEFAULT '${INVITATION_STATUS.PENDING}',
          game_id UUID,
          created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
          expires_at TIMESTAMPTZ NOT NULL,
          accepted_at TIMESTAMPTZ
        );
        CREATE INDEX IF NOT EXISTS idx_tc_inv_receiver ON public.tc_invitations(receiver_id, status, created_at DESC);
        CREATE INDEX IF NOT EXISTS idx_tc_inv_sender ON public.tc_invitations(sender_id, created_at DESC);
        CREATE INDEX IF NOT EXISTS idx_tc_inv_status_expires ON public.tc_invitations(status, expires_at);

        CREATE TABLE IF NOT EXISTS public.tc_sessions (
          id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
          conversation_id UUID REFERENCES public.chat_conversations(id) ON DELETE SET NULL,
          invitation_id UUID REFERENCES public.tc_invitations(id) ON DELETE SET NULL,
          game_type VARCHAR(64) NOT NULL DEFAULT '${GAME_TYPE}',
          board_size VARCHAR(24) NOT NULL DEFAULT '${BOARD_SIZES.STANDARD_61}',
          target_score INTEGER NOT NULL DEFAULT 21,
          status VARCHAR(24) NOT NULL DEFAULT '${SESSION_STATUS.ACTIVE}',
          player1_id UUID NOT NULL REFERENCES public.chat_users(id) ON DELETE CASCADE,
          player2_id UUID NOT NULL REFERENCES public.chat_users(id) ON DELETE CASCADE,
          player1_score INTEGER NOT NULL DEFAULT 0,
          player2_score INTEGER NOT NULL DEFAULT 0,
          player1_connected VARCHAR(24) NOT NULL DEFAULT '${CONNECTION_STATUS.ONLINE}',
          player2_connected VARCHAR(24) NOT NULL DEFAULT '${CONNECTION_STATUS.ONLINE}',
          player1_last_seen_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
          player2_last_seen_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
          current_turn_player_id UUID NOT NULL,
          current_turn_index INTEGER NOT NULL DEFAULT 0,
          winner_id UUID,
          is_draw BOOLEAN NOT NULL DEFAULT FALSE,
          resigned_by UUID,
          covered_edges JSONB NOT NULL DEFAULT '[]'::jsonb,
          triangle_owners JSONB NOT NULL DEFAULT '{}'::jsonb,
          placed_bands JSONB NOT NULL DEFAULT '[]'::jsonb,
          state_version INTEGER NOT NULL DEFAULT 1,
          result_posted BOOLEAN NOT NULL DEFAULT FALSE,
          created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
          updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
          finished_at TIMESTAMPTZ
        );
        CREATE INDEX IF NOT EXISTS idx_tc_sessions_players ON public.tc_sessions(player1_id, player2_id, updated_at DESC);
        CREATE INDEX IF NOT EXISTS idx_tc_sessions_status_updated ON public.tc_sessions(status, updated_at DESC);

        CREATE TABLE IF NOT EXISTS public.tc_move_history (
          id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
          game_id UUID NOT NULL REFERENCES public.tc_sessions(id) ON DELETE CASCADE,
          action_id VARCHAR(128) NOT NULL,
          player_id UUID NOT NULL REFERENCES public.chat_users(id) ON DELETE CASCADE,
          start_peg_id INTEGER NOT NULL,
          end_peg_id INTEGER NOT NULL,
          new_edges JSONB NOT NULL DEFAULT '[]'::jsonb,
          claimed_triangles JSONB NOT NULL DEFAULT '[]'::jsonb,
          state_version INTEGER NOT NULL,
          created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
          UNIQUE (game_id, action_id)
        );
        CREATE INDEX IF NOT EXISTS idx_tc_moves_game_ver ON public.tc_move_history(game_id, state_version DESC);
      `);
      await client.query("COMMIT");
      tablesInitialized = true;
    } catch (err) {
      await client.query("ROLLBACK").catch(() => {});
      throw err;
    } finally {
      client.release();
    }
  })().finally(() => {
    initPromise = null;
  });

  return initPromise;
}

class TriangleChainRepository {
  constructor(pool) {
    this.pool = pool;
  }

  async init() {
    await ensureTables(this.pool);
  }

  async findUserBasic(userId, client = this.pool) {
    const res = await client.query(
      "SELECT id, name, avatar_url FROM public.chat_users WHERE id = $1",
      [userId]
    );
    return res.rows[0] || null;
  }

  async findChatUserIdByDeviceId(deviceId, client = this.pool) {
    if (!deviceId) return null;
    const res = await client.query(
      "SELECT id FROM public.chat_users WHERE device_id = $1 ORDER BY last_seen DESC LIMIT 1",
      [deviceId]
    );
    if (res.rows && res.rows[0]) {
      return res.rows[0].id;
    }
    // Safe migration fallback: link an unlinked (device_id IS NULL) chat_users row if the authenticated device owns the matching phone number
    const linkRes = await client.query(
      `UPDATE public.chat_users cu
       SET device_id = $1, last_seen = NOW()
       FROM public.devices d
       WHERE d.id = $1
         AND cu.device_id IS NULL
         AND RIGHT(REGEXP_REPLACE(COALESCE(cu.phone_number, ''), '\\D', '', 'g'), 10) <> ''
         AND RIGHT(REGEXP_REPLACE(COALESCE(cu.phone_number, ''), '\\D', '', 'g'), 10) IN (
           NULLIF(RIGHT(REGEXP_REPLACE(COALESCE(d.primary_phone_number, ''), '\\D', '', 'g'), 10), ''),
           NULLIF(RIGHT(REGEXP_REPLACE(COALESCE(d.sim1_phone_number, ''), '\\D', '', 'g'), 10), ''),
           NULLIF(RIGHT(REGEXP_REPLACE(COALESCE(d.sim2_phone_number, ''), '\\D', '', 'g'), 10), '')
         )
       RETURNING cu.id`,
      [deviceId]
    );
    return linkRes.rows && linkRes.rows[0] ? linkRes.rows[0].id : null;
  }

  async findActivePendingInvitation({ senderId, receiverId, conversationId = null, boardSize }) {
    await this.init();
    const res = await this.pool.query(
      `SELECT inv.*,
              su.name AS sender_name, su.avatar_url AS sender_avatar,
              ru.name AS receiver_name, ru.avatar_url AS receiver_avatar
       FROM public.tc_invitations inv
       JOIN public.chat_users su ON su.id = inv.sender_id
       JOIN public.chat_users ru ON ru.id = inv.receiver_id
       WHERE inv.sender_id = $1
         AND inv.receiver_id = $2
         AND ($3::uuid IS NULL OR inv.conversation_id = $3)
         AND inv.board_size = $4
         AND inv.status = $5
         AND inv.expires_at > NOW()
       ORDER BY inv.created_at DESC
       LIMIT 1`,
      [senderId, receiverId, conversationId, normalizeBoardSize(boardSize), INVITATION_STATUS.PENDING]
    );
    return res.rows[0] || null;
  }

  async createInvitation({ id, senderId, receiverId, conversationId = null, boardSize, ttlMs = 10 * 60 * 1000 }) {
    await this.init();
    const invId = id || crypto.randomUUID();
    const cleanSize = normalizeBoardSize(boardSize);
    const expiresAt = new Date(Date.now() + ttlMs);
    const res = await this.pool.query(
      `INSERT INTO public.tc_invitations (
         id, sender_id, receiver_id, conversation_id, game_type, board_size, status, expires_at
       ) VALUES ($1, $2, $3, $4, $5, $6, $7, $8)
       RETURNING *`,
      [invId, senderId, receiverId, conversationId, GAME_TYPE, cleanSize, INVITATION_STATUS.PENDING, expiresAt]
    );
    return res.rows[0];
  }

  async getInvitationWithUsers(invitationId, client = this.pool) {
    await this.init();
    const res = await client.query(
      `SELECT inv.*,
              su.name AS sender_name, su.avatar_url AS sender_avatar,
              ru.name AS receiver_name, ru.avatar_url AS receiver_avatar
       FROM public.tc_invitations inv
       JOIN public.chat_users su ON su.id = inv.sender_id
       JOIN public.chat_users ru ON ru.id = inv.receiver_id
       WHERE inv.id = $1`,
      [invitationId]
    );
    return res.rows[0] || null;
  }

  async markInvitationExpired(invitationId, client = this.pool) {
    const res = await client.query(
      `UPDATE public.tc_invitations
       SET status = $2
       WHERE id = $1 AND status = $3
       RETURNING *`,
      [invitationId, INVITATION_STATUS.EXPIRED, INVITATION_STATUS.PENDING]
    );
    return res.rows[0] || null;
  }

  async declineInvitation(invitationId) {
    await this.init();
    const res = await this.pool.query(
      `UPDATE public.tc_invitations
       SET status = $2
       WHERE id = $1 AND status = $3
       RETURNING *`,
      [invitationId, INVITATION_STATUS.DECLINED, INVITATION_STATUS.PENDING]
    );
    return res.rows[0] || null;
  }

  async acceptInvitationTransactional({ invitationId, accepterId }) {
    await this.init();
    const client = await this.pool.connect();
    try {
      await client.query("BEGIN");
      const lockRes = await client.query(
        `SELECT inv.*,
                su.name AS sender_name, su.avatar_url AS sender_avatar,
                ru.name AS receiver_name, ru.avatar_url AS receiver_avatar
         FROM public.tc_invitations inv
         JOIN public.chat_users su ON su.id = inv.sender_id
         JOIN public.chat_users ru ON ru.id = inv.receiver_id
         WHERE inv.id = $1
         FOR UPDATE OF inv`,
        [invitationId]
      );
      if (lockRes.rows.length === 0) {
        await client.query("ROLLBACK");
        return { outcome: "NOT_FOUND" };
      }

      const inv = lockRes.rows[0];
      if (inv.sender_id === accepterId) {
        await client.query("ROLLBACK");
        return { outcome: "SELF_ACCEPT_FORBIDDEN", invitation: inv };
      }
      if (inv.receiver_id !== accepterId) {
        await client.query("ROLLBACK");
        return { outcome: "UNAUTHORIZED", invitation: inv };
      }
      if (inv.status === INVITATION_STATUS.ACCEPTED && inv.game_id) {
        await client.query("COMMIT");
        const existingSession = await this.getSessionSnapshot(inv.game_id);
        return { outcome: "ALREADY_ACCEPTED", invitation: inv, session: existingSession };
      }
      if (inv.status === INVITATION_STATUS.DECLINED || inv.status === INVITATION_STATUS.CANCELLED) {
        await client.query("ROLLBACK");
        return { outcome: "INVALID_STATUS", invitation: inv };
      }
      if (inv.status === INVITATION_STATUS.EXPIRED || new Date(inv.expires_at).getTime() <= Date.now()) {
        await client.query(
          "UPDATE public.tc_invitations SET status = $2 WHERE id = $1",
          [invitationId, INVITATION_STATUS.EXPIRED]
        );
        await client.query("COMMIT");
        inv.status = INVITATION_STATUS.EXPIRED;
        return { outcome: "EXPIRED", invitation: inv };
      }

      const boardSize = normalizeBoardSize(inv.board_size);
      const spec = BOARD_SPECS[boardSize];
      const gameId = crypto.randomUUID();
      await client.query(
        `INSERT INTO public.tc_sessions (
           id, conversation_id, invitation_id, game_type, board_size, target_score,
           status, player1_id, player2_id, current_turn_player_id, current_turn_index, state_version
         ) VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $8, 0, 1)`,
        [
          gameId,
          inv.conversation_id,
          invitationId,
          GAME_TYPE,
          boardSize,
          spec.targetScore,
          SESSION_STATUS.ACTIVE,
          inv.sender_id,
          inv.receiver_id,
        ]
      );

      const updInv = await client.query(
        `UPDATE public.tc_invitations
         SET status = $2, accepted_at = NOW(), game_id = $3
         WHERE id = $1
         RETURNING *`,
        [invitationId, INVITATION_STATUS.ACCEPTED, gameId]
      );

      await client.query("COMMIT");
      const session = await this.getSessionSnapshot(gameId);
      return {
        outcome: "CREATED",
        invitation: { ...inv, ...updInv.rows[0] },
        session,
      };
    } catch (err) {
      await client.query("ROLLBACK").catch(() => {});
      throw err;
    } finally {
      client.release();
    }
  }

  async createRematchSession({ sourceGameId, requesterId }) {
    await this.init();
    const client = await this.pool.connect();
    try {
      await client.query("BEGIN");
      const srcRes = await client.query(
        "SELECT * FROM public.tc_sessions WHERE id = $1 FOR UPDATE",
        [sourceGameId]
      );
      if (srcRes.rows.length === 0) {
        await client.query("ROLLBACK");
        return null;
      }
      const src = srcRes.rows[0];
      if (src.player1_id !== requesterId && src.player2_id !== requesterId) {
        await client.query("ROLLBACK");
        return { unauthorized: true };
      }

      const nextStarterIdx = src.current_turn_index === 0 ? 1 : 0;
      const nextStarterId = nextStarterIdx === 0 ? src.player1_id : src.player2_id;
      const newGameId = crypto.randomUUID();
      await client.query(
        `INSERT INTO public.tc_sessions (
           id, conversation_id, invitation_id, game_type, board_size, target_score,
           status, player1_id, player2_id, current_turn_player_id, current_turn_index, state_version
         ) VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, 1)`,
        [
          newGameId,
          src.conversation_id,
          src.invitation_id,
          GAME_TYPE,
          src.board_size,
          src.target_score,
          SESSION_STATUS.ACTIVE,
          src.player1_id,
          src.player2_id,
          nextStarterId,
          nextStarterIdx,
        ]
      );
      await client.query("COMMIT");
      return { session: await this.getSessionSnapshot(newGameId) };
    } catch (err) {
      await client.query("ROLLBACK").catch(() => {});
      throw err;
    } finally {
      client.release();
    }
  }

  async getSessionSnapshot(gameId, client = this.pool) {
    await this.init();
    const res = await client.query(
      `SELECT s.*,
              u1.name AS p1_name, u1.avatar_url AS p1_avatar,
              u2.name AS p2_name, u2.avatar_url AS p2_avatar
       FROM public.tc_sessions s
       JOIN public.chat_users u1 ON u1.id = s.player1_id
       JOIN public.chat_users u2 ON u2.id = s.player2_id
       WHERE s.id = $1`,
      [gameId]
    );
    if (res.rows.length === 0) return null;
    const row = res.rows[0];

    const mvRes = await client.query(
      `SELECT action_id, player_id, start_peg_id, end_peg_id, new_edges, claimed_triangles, state_version, created_at
       FROM public.tc_move_history
       WHERE game_id = $1
       ORDER BY state_version DESC
       LIMIT 1`,
      [gameId]
    );
    return this._formatSnapshot(row, mvRes.rows[0] || null);
  }

  async executeLockedSessionUpdate(gameId, mutatorFn) {
    await this.init();
    const client = await this.pool.connect();
    try {
      await client.query("BEGIN");
      const sesRes = await client.query(
        `SELECT s.*,
                u1.name AS p1_name, u1.avatar_url AS p1_avatar,
                u2.name AS p2_name, u2.avatar_url AS p2_avatar
         FROM public.tc_sessions s
         JOIN public.chat_users u1 ON u1.id = s.player1_id
         JOIN public.chat_users u2 ON u2.id = s.player2_id
         WHERE s.id = $1
         FOR UPDATE OF s`,
        [gameId]
      );
      if (sesRes.rows.length === 0) {
        await client.query("ROLLBACK");
        return { found: false };
      }
      const ses = sesRes.rows[0];
      const snapshot = this._formatSnapshot(ses, null);
      const result = await mutatorFn({ client, sessionRow: ses, snapshot });
      if (result.abort) {
        await client.query("ROLLBACK");
        return { found: true, ...result };
      }
      await client.query("COMMIT");
      const updated = await this.getSessionSnapshot(gameId);
      return { found: true, ...result, session: updated };
    } catch (err) {
      await client.query("ROLLBACK").catch(() => {});
      throw err;
    } finally {
      client.release();
    }
  }

  async updateConnectionStatus(gameId, userId, status) {
    await this.init();
    const upd = await this.pool.query(
      `UPDATE public.tc_sessions
       SET player1_connected = CASE WHEN player1_id = $2 THEN $3 ELSE player1_connected END,
           player2_connected = CASE WHEN player2_id = $2 THEN $3 ELSE player2_connected END,
           player1_last_seen_at = CASE WHEN player1_id = $2 THEN NOW() ELSE player1_last_seen_at END,
           player2_last_seen_at = CASE WHEN player2_id = $2 THEN NOW() ELSE player2_last_seen_at END,
           updated_at = NOW()
       WHERE id = $1 AND (player1_id = $2 OR player2_id = $2)
       RETURNING id`,
      [gameId, userId, status]
    );
    if (upd.rowCount === 0) return null;
    return this.getSessionSnapshot(gameId);
  }

  async postChatSummaryOnce({ gameId, senderId, receiverId, conversationId, summaryText }) {
    if (!senderId || !receiverId || !summaryText) return null;
    const lockRes = await this.pool.query(
      `UPDATE public.tc_sessions
       SET result_posted = TRUE
       WHERE id = $1 AND result_posted = FALSE
       RETURNING id, conversation_id`,
      [gameId]
    );
    if (lockRes.rowCount === 0) return null;

    let convId = conversationId || lockRes.rows[0].conversation_id;
    if (!convId) {
      const [u1, u2] = senderId < receiverId ? [senderId, receiverId] : [receiverId, senderId];
      const convRes = await this.pool.query(
        `SELECT id FROM public.chat_conversations WHERE user1_id = $1 AND user2_id = $2 LIMIT 1`,
        [u1, u2]
      );
      convId = convRes.rows[0] ? convRes.rows[0].id : null;
    }
    if (!convId) return null;

    const msgText = `[game_end:${GAME_TYPE}|${gameId}|${summaryText}]`;
    const msgRes = await this.pool.query(
      `INSERT INTO public.chat_messages (
         conversation_id, sender_id, receiver_id, message_text, mode, status
       ) VALUES ($1, $2, $3, $4, 'normal', 'sent')
       RETURNING *`,
      [convId, senderId, receiverId, msgText]
    );
    await this.pool.query(
      `UPDATE public.chat_conversations
       SET last_message_text = $1, last_message_time = $2, deleted_for_users = '[]'::jsonb
       WHERE id = $3`,
      [msgText, msgRes.rows[0].created_at, convId]
    );
    return msgRes.rows[0];
  }

  _parseJson(val, fallback) {
    if (val == null) return fallback;
    if (typeof val === "string") {
      try { return JSON.parse(val); } catch (_) { return fallback; }
    }
    return val;
  }

  _formatSnapshot(row, lastMoveRow) {
    const coveredEdges = this._parseJson(row.covered_edges, []);
    const triangleOwners = this._parseJson(row.triangle_owners, {});
    const placedBands = this._parseJson(row.placed_bands, []);

    const lastMove = lastMoveRow
      ? {
          actionId: lastMoveRow.action_id,
          playerId: lastMoveRow.player_id,
          startPegId: Number(lastMoveRow.start_peg_id),
          endPegId: Number(lastMoveRow.end_peg_id),
          newEdgeIds: this._parseJson(lastMoveRow.new_edges, []),
          claimedTriangleIds: this._parseJson(lastMoveRow.claimed_triangles, []),
          stateVersion: Number(lastMoveRow.state_version),
          createdAt: lastMoveRow.created_at,
        }
      : null;

    return {
      id: row.id,
      conversationId: row.conversation_id || null,
      invitationId: row.invitation_id || null,
      gameType: row.game_type || GAME_TYPE,
      boardSize: normalizeBoardSize(row.board_size),
      targetScore: Number(row.target_score || 21),
      status: row.status,
      players: [
        {
          userId: row.player1_id,
          name: row.p1_name || "Player 1",
          avatarUrl: row.p1_avatar || null,
          seatIndex: 0,
          color: DEFAULT_PLAYER_COLORS[0],
          score: Number(row.player1_score || 0),
          connectedStatus: row.player1_connected || CONNECTION_STATUS.ONLINE,
        },
        {
          userId: row.player2_id,
          name: row.p2_name || "Player 2",
          avatarUrl: row.p2_avatar || null,
          seatIndex: 1,
          color: DEFAULT_PLAYER_COLORS[1],
          score: Number(row.player2_score || 0),
          connectedStatus: row.player2_connected || CONNECTION_STATUS.ONLINE,
        },
      ],
      currentTurnIndex: Number(row.current_turn_index || 0),
      currentTurnPlayerId: row.current_turn_player_id,
      winnerId: row.winner_id || null,
      isDraw: !!row.is_draw,
      resignedBy: row.resigned_by || null,
      coveredEdges,
      triangleOwners,
      placedBands,
      stateVersion: Number(row.state_version || 1),
      lastMove,
      createdAt: row.created_at,
      updatedAt: row.updated_at,
      finishedAt: row.finished_at || null,
    };
  }
}

module.exports = {
  TriangleChainRepository,
  ensureTables,
};

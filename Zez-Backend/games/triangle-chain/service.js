const { normalizeBoardSize } = require("./board-config");
const { GameRuleError, applyBandMove, resignSession } = require("./engine");
const { triangleChainEvents, GAME_EVENTS } = require("./events");
const {
  INVITATION_STATUS,
  SESSION_STATUS,
  CONNECTION_STATUS,
} = require("./types");

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
function isValidUuid(val) {
  return typeof val === "string" && UUID_RE.test(val.trim());
}

class TriangleChainService {
  constructor(repository, events = triangleChainEvents) {
    this.repo = repository;
    this.events = events;
  }

  async createInvitation({ senderId, receiverId, conversationId = null, boardSize }) {
    if (!isValidUuid(senderId) || !isValidUuid(receiverId)) {
      throw new GameRuleError("INVALID_USER_ID", "Valid senderId and receiverId UUIDs are required", 400);
    }
    if (senderId === receiverId) {
      throw new GameRuleError("SELF_INVITE_FORBIDDEN", "Cannot challenge yourself to Triangle Chain", 400);
    }

    const cleanBoardSize = normalizeBoardSize(boardSize);
    const [sender, receiver] = await Promise.all([
      this.repo.findUserBasic(senderId),
      this.repo.findUserBasic(receiverId),
    ]);
    if (!sender || !receiver) {
      throw new GameRuleError("USER_NOT_FOUND", "Both players must be authenticated users", 404);
    }

    if (typeof this.repo.findActivePendingInvitation === "function") {
      const existing = await this.repo.findActivePendingInvitation({
        senderId,
        receiverId,
        conversationId,
        boardSize: cleanBoardSize,
      });
      if (existing) {
        return existing;
      }
    }

    const row = await this.repo.createInvitation({
      senderId,
      receiverId,
      conversationId,
      boardSize: cleanBoardSize,
    });
    const invitation = {
      ...row,
      sender_name: sender.name,
      sender_avatar: sender.avatar_url,
      receiver_name: receiver.name,
      receiver_avatar: receiver.avatar_url,
    };

    this.events.emitInvitationEvent(invitation.id, GAME_EVENTS.INVITE_RECEIVED, { invitation });
    return invitation;
  }

  async getInvitation(invitationId, requesterId) {
    if (!isValidUuid(invitationId) || !isValidUuid(requesterId)) {
      throw new GameRuleError("INVALID_INPUT", "Valid invitationId and userId required", 400);
    }
    const inv = await this.repo.getInvitationWithUsers(invitationId);
    if (!inv) {
      throw new GameRuleError("INVITATION_NOT_FOUND", "Invitation not found", 404);
    }
    if (inv.sender_id !== requesterId && inv.receiver_id !== requesterId) {
      throw new GameRuleError("UNAUTHORIZED", "Not authorized to view this invitation", 403);
    }

    if (inv.status === INVITATION_STATUS.PENDING && new Date(inv.expires_at).getTime() <= Date.now()) {
      await this.repo.markInvitationExpired(inv.id);
      inv.status = INVITATION_STATUS.EXPIRED;
    }

    let session = null;
    if (inv.game_id) {
      session = await this.repo.getSessionSnapshot(inv.game_id);
    }
    return { invitation: inv, session };
  }

  async acceptInvitation(invitationId, accepterId) {
    if (!isValidUuid(invitationId) || !isValidUuid(accepterId)) {
      throw new GameRuleError("INVALID_INPUT", "Valid invitationId and userId are required", 400);
    }
    const res = await this.repo.acceptInvitationTransactional({ invitationId, accepterId });
    switch (res.outcome) {
      case "NOT_FOUND":
        throw new GameRuleError("INVITATION_NOT_FOUND", "Invitation not found", 404);
      case "SELF_ACCEPT_FORBIDDEN":
        throw new GameRuleError("SELF_ACCEPT_FORBIDDEN", "Sender cannot accept their own invitation", 403);
      case "UNAUTHORIZED":
        throw new GameRuleError("UNAUTHORIZED", "Only the invited player can accept", 403);
      case "INVALID_STATUS":
        throw new GameRuleError("INVALID_INVITATION_STATUS", `Invitation is already ${res.invitation.status}`, 409);
      case "EXPIRED":
        this.events.emitInvitationEvent(invitationId, GAME_EVENTS.INVITE_EXPIRED, { invitation: res.invitation });
        throw new GameRuleError("INVITATION_EXPIRED", "Invitation has expired", 410);
      case "ALREADY_ACCEPTED":
        return { invitation: res.invitation, session: res.session, idempotent: true };
      case "CREATED":
        this.events.emitInvitationEvent(invitationId, GAME_EVENTS.INVITE_ACCEPTED, {
          invitation: res.invitation,
          session: res.session,
        });
        this.events.emitSessionEvent(res.session.id, GAME_EVENTS.STARTED, { session: res.session });
        return { invitation: res.invitation, session: res.session, idempotent: false };
      default:
        throw new GameRuleError("INTERNAL_ERROR", "Unexpected invitation outcome", 500);
    }
  }

  async declineInvitation(invitationId, declinerId) {
    if (!isValidUuid(invitationId) || !isValidUuid(declinerId)) {
      throw new GameRuleError("INVALID_INPUT", "Valid invitationId and userId are required", 400);
    }
    const existing = await this.repo.getInvitationWithUsers(invitationId);
    if (!existing) {
      throw new GameRuleError("INVITATION_NOT_FOUND", "Invitation not found", 404);
    }
    if (existing.receiver_id !== declinerId && existing.sender_id !== declinerId) {
      throw new GameRuleError("UNAUTHORIZED", "Not authorized to decline this invitation", 403);
    }
    if (existing.status === INVITATION_STATUS.ACCEPTED) {
      throw new GameRuleError("ALREADY_ACCEPTED", "Invitation already accepted", 409);
    }
    if (existing.status === INVITATION_STATUS.DECLINED) {
      return existing;
    }
    const declined = await this.repo.declineInvitation(invitationId);
    const updated = { ...existing, ...(declined || { status: INVITATION_STATUS.DECLINED }) };
    this.events.emitInvitationEvent(invitationId, GAME_EVENTS.INVITE_DECLINED, { invitation: updated });
    return updated;
  }

  async getSession(gameId, requesterId) {
    if (!isValidUuid(gameId) || !isValidUuid(requesterId)) {
      throw new GameRuleError("INVALID_INPUT", "Valid gameId and userId required", 400);
    }
    const snapshot = await this.repo.getSessionSnapshot(gameId);
    if (!snapshot) {
      throw new GameRuleError("SESSION_NOT_FOUND", "Game session not found", 404);
    }
    if (!snapshot.players.some((p) => p.userId === requesterId)) {
      throw new GameRuleError("UNAUTHORIZED", "You are not a participant in this game", 403);
    }
    return snapshot;
  }

  async submitMove({ gameId, userId, actionId, startPegId, endPegId }) {
    if (!isValidUuid(gameId) || !isValidUuid(userId)) {
      throw new GameRuleError("INVALID_INPUT", "Valid gameId and userId required", 400);
    }
    if (!actionId || typeof actionId !== "string" || !actionId.trim()) {
      throw new GameRuleError("MISSING_ACTION_ID", "Unique actionId is required", 400);
    }
    const cleanActionId = actionId.trim().slice(0, 128);

    const txRes = await this.repo.executeLockedSessionUpdate(gameId, async ({ client, snapshot }) => {
      const dupRes = await client.query(
        `SELECT * FROM public.tc_move_history WHERE game_id = $1 AND action_id = $2`,
        [gameId, cleanActionId]
      );
      if (dupRes.rows.length > 0) {
        return { duplicate: true, existingMove: dupRes.rows[0] };
      }

      const transition = applyBandMove(snapshot, {
        userId,
        actionId: cleanActionId,
        startPegId,
        endPegId,
      });
      const { nextState, moveRecord, turnChanged } = transition;
      const isFinished = nextState.status === SESSION_STATUS.FINISHED;

      await client.query(
        `UPDATE public.tc_sessions
         SET status = $2,
             player1_score = $3,
             player2_score = $4,
             current_turn_player_id = $5,
             current_turn_index = $6,
             winner_id = $7,
             is_draw = $8,
             covered_edges = $9::jsonb,
             triangle_owners = $10::jsonb,
             placed_bands = $11::jsonb,
             state_version = $12,
             player1_connected = CASE WHEN player1_id = $13 THEN $14 ELSE player1_connected END,
             player2_connected = CASE WHEN player2_id = $13 THEN $14 ELSE player2_connected END,
             player1_last_seen_at = CASE WHEN player1_id = $13 THEN NOW() ELSE player1_last_seen_at END,
             player2_last_seen_at = CASE WHEN player2_id = $13 THEN NOW() ELSE player2_last_seen_at END,
             updated_at = NOW(),
             finished_at = CASE WHEN $15::boolean THEN NOW() ELSE finished_at END
         WHERE id = $1`,
        [
          gameId,
          nextState.status,
          nextState.players[0].score,
          nextState.players[1].score,
          nextState.currentTurnPlayerId,
          nextState.currentTurnIndex,
          nextState.winnerId,
          nextState.isDraw,
          JSON.stringify(nextState.coveredEdges),
          JSON.stringify(nextState.triangleOwners),
          JSON.stringify(nextState.placedBands),
          nextState.stateVersion,
          userId,
          CONNECTION_STATUS.ONLINE,
          isFinished,
        ]
      );

      await client.query(
        `INSERT INTO public.tc_move_history (
           game_id, action_id, player_id, start_peg_id, end_peg_id,
           new_edges, claimed_triangles, state_version
         ) VALUES ($1, $2, $3, $4, $5, $6::jsonb, $7::jsonb, $8)`,
        [
          gameId,
          moveRecord.actionId,
          moveRecord.playerId,
          moveRecord.startPegId,
          moveRecord.endPegId,
          JSON.stringify(moveRecord.newEdgeIds),
          JSON.stringify(moveRecord.claimedTriangleIds),
          moveRecord.stateVersion,
        ]
      );

      return { duplicate: false, moveRecord, turnChanged, isFinished };
    });

    if (!txRes.found) {
      throw new GameRuleError("SESSION_NOT_FOUND", "Game session not found", 404);
    }
    if (txRes.duplicate) {
      return {
        idempotentReplay: true,
        session: txRes.session,
        move: txRes.session.lastMove,
      };
    }

    const session = txRes.session;
    this.events.emitSessionEvent(gameId, GAME_EVENTS.MOVE_APPLIED, {
      session,
      move: session.lastMove,
    });
    if (txRes.isFinished) {
      this.events.emitSessionEvent(gameId, GAME_EVENTS.FINISHED, { session });
      await this._postFinishedSummary(session);
    } else if (txRes.turnChanged) {
      this.events.emitSessionEvent(gameId, GAME_EVENTS.TURN_CHANGED, { session });
    }

    return {
      idempotentReplay: false,
      session,
      move: session.lastMove,
    };
  }

  async resign(gameId, userId) {
    if (!isValidUuid(gameId) || !isValidUuid(userId)) {
      throw new GameRuleError("INVALID_INPUT", "Valid gameId and userId required", 400);
    }
    const txRes = await this.repo.executeLockedSessionUpdate(gameId, async ({ client, snapshot }) => {
      if (snapshot.status === SESSION_STATUS.FINISHED || snapshot.status === SESSION_STATUS.ABANDONED) {
        return { alreadyEnded: true };
      }
      const nextState = resignSession(snapshot, { userId });
      await client.query(
        `UPDATE public.tc_sessions
         SET status = $2,
             winner_id = $3,
             resigned_by = $4,
             state_version = $5,
             updated_at = NOW(),
             finished_at = NOW()
         WHERE id = $1`,
        [gameId, nextState.status, nextState.winnerId, nextState.resignedBy, nextState.stateVersion]
      );
      return { alreadyEnded: false };
    });

    if (!txRes.found) {
      throw new GameRuleError("SESSION_NOT_FOUND", "Game session not found", 404);
    }
    if (!txRes.alreadyEnded) {
      this.events.emitSessionEvent(gameId, GAME_EVENTS.RESIGNED, { session: txRes.session });
      await this._postFinishedSummary(txRes.session);
    }
    return txRes.session;
  }

  async rematch(sourceGameId, userId) {
    if (!isValidUuid(sourceGameId) || !isValidUuid(userId)) {
      throw new GameRuleError("INVALID_INPUT", "Valid gameId and userId required", 400);
    }
    const res = await this.repo.createRematchSession({ sourceGameId, requesterId: userId });
    if (!res) {
      throw new GameRuleError("SESSION_NOT_FOUND", "Source game session not found", 404);
    }
    if (res.unauthorized) {
      throw new GameRuleError("UNAUTHORIZED", "Not a participant in this game", 403);
    }
    this.events.emitSessionEvent(res.session.id, GAME_EVENTS.STARTED, { session: res.session });
    return res.session;
  }

  async handleConnectionChange(gameId, userId, connectedStatus) {
    if (!isValidUuid(gameId) || !isValidUuid(userId)) {
      throw new GameRuleError("INVALID_INPUT", "Valid gameId and userId required", 400);
    }
    const snapshot = await this.repo.updateConnectionStatus(gameId, userId, connectedStatus);
    if (!snapshot) {
      throw new GameRuleError("SESSION_NOT_FOUND", "Game session or participant not found", 404);
    }
    const eventName =
      connectedStatus === CONNECTION_STATUS.ONLINE
        ? GAME_EVENTS.PLAYER_RECONNECTED
        : GAME_EVENTS.PLAYER_DISCONNECTED;
    this.events.emitSessionEvent(gameId, eventName, { userId, session: snapshot });
    return snapshot;
  }

  async _postFinishedSummary(session) {
    try {
      const p1 = session.players[0];
      const p2 = session.players[1];
      let summaryText;
      if (session.isDraw) {
        summaryText = `Triangle Chain Draw (${p1.name} ${p1.score} - ${p2.score} ${p2.name})`;
      } else {
        const winner = session.players.find((p) => p.userId === session.winnerId) || p1;
        const loser = session.players.find((p) => p.userId !== winner.userId) || p2;
        const reason = session.resignedBy ? " (by resignation)" : "";
        summaryText = `Triangle Chain: ${winner.name} (${winner.score} triangles${reason}) defeated ${loser.name} (${loser.score} triangles)`;
      }
      await this.repo.postChatSummaryOnce({
        gameId: session.id,
        senderId: p1.userId,
        receiverId: p2.userId,
        conversationId: session.conversationId,
        summaryText,
      });
    } catch (err) {
      console.error("[TriangleChain] Failed to post chat summary:", err && err.message ? err.message : err);
    }
  }
}

module.exports = {
  TriangleChainService,
};

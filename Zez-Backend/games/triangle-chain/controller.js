const express = require("express");
const { BOARD_SIZES } = require("./board-config");
const { GameRuleError } = require("./engine");
const { CONNECTION_STATUS } = require("./types");

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
function isValidUuid(val) {
  return typeof val === "string" && UUID_RE.test(val.trim());
}

function handleError(res, err) {
  if (err instanceof GameRuleError) {
    return res.status(err.statusCode || 400).json({
      success: false,
      code: err.code,
      error: err.message,
    });
  }
  console.error("[TriangleChain] Controller error:", err);
  return res.status(500).json({
    success: false,
    code: "INTERNAL_ERROR",
    error: "Unexpected game server error.",
  });
}

function createTriangleChainController({ service, events, authMiddleware }) {
  const router = express.Router();

  // Require valid device authentication and derive chat user identity from trusted credentials
  if (typeof authMiddleware === "function") {
    router.use(authMiddleware);
  }

  router.use(async (req, res, next) => {
    try {
      if (!req.deviceId) {
        return res.status(401).json({
          success: false,
          code: "AUTHENTICATION_REQUIRED",
          error: "Valid device authentication is required.",
        });
      }
      const resolvedUserId = await service.repo.findChatUserIdByDeviceId(req.deviceId);
      if (!resolvedUserId) {
        return res.status(401).json({
          success: false,
          code: "CHAT_PROFILE_NOT_LINKED",
          error: "Register your chat profile with device authentication first.",
        });
      }
      const claimedHeaderId = req.header("X-User-Id");
      const claimedBodyId = req.body && (req.body.userId || req.body.senderId);
      const claimedQueryId = req.query && req.query.userId;
      for (const claimed of [claimedHeaderId, claimedBodyId, claimedQueryId]) {
        if (claimed && claimed !== resolvedUserId) {
          return res.status(403).json({
            success: false,
            code: "FORBIDDEN",
            error: "Authenticated user identity mismatch.",
          });
        }
      }
      req.authenticatedUserId = resolvedUserId;
      return next();
    } catch (err) {
      return handleError(res, err);
    }
  });

  router.post("/invitations", async (req, res) => {
    try {
      const { receiverId, conversationId, boardSize } = req.body || {};
      if (boardSize !== undefined && boardSize !== BOARD_SIZES.STANDARD_61 && boardSize !== BOARD_SIZES.COMPACT_37) {
        return res.status(400).json({
          success: false,
          code: "INVALID_BOARD_SIZE",
          error: "boardSize must be STANDARD_61 or COMPACT_37.",
        });
      }
      const invitation = await service.createInvitation({
        senderId: req.authenticatedUserId,
        receiverId,
        conversationId: isValidUuid(conversationId) ? conversationId : null,
        boardSize: boardSize || BOARD_SIZES.STANDARD_61,
      });
      return res.status(201).json({ success: true, invitation });
    } catch (err) {
      return handleError(res, err);
    }
  });

  router.get("/invitations/:id", async (req, res) => {
    try {
      if (!isValidUuid(req.params.id)) {
        return res.status(400).json({ success: false, code: "INVALID_INPUT", error: "Invalid invitationId." });
      }
      res.set("Cache-Control", "no-store, no-cache, must-revalidate");
      const result = await service.getInvitation(req.params.id, req.authenticatedUserId);
      return res.json({ success: true, ...result });
    } catch (err) {
      return handleError(res, err);
    }
  });

  router.get("/invitations/:id/events", async (req, res) => {
    try {
      if (!isValidUuid(req.params.id)) {
        return res.status(400).json({ success: false, code: "INVALID_INPUT", error: "Invalid invitationId." });
      }
      res.set("Cache-Control", "no-store, no-cache, must-revalidate");
      const state = await service.getInvitation(req.params.id, req.authenticatedUserId);
      if (state.invitation.status !== "PENDING") {
        return res.json({ success: true, changed: true, ...state });
      }
      const waitRes = await events.waitForInvitationUpdate(req.params.id, 20000);
      if (waitRes.changed && waitRes.packet) {
        const refreshed = await service.getInvitation(req.params.id, req.authenticatedUserId);
        return res.json({ success: true, changed: true, event: waitRes.packet.event, ...refreshed });
      }
      return res.json({ success: true, changed: false, timeout: true, ...state });
    } catch (err) {
      return handleError(res, err);
    }
  });

  router.post("/invitations/:id/accept", async (req, res) => {
    try {
      if (!isValidUuid(req.params.id)) {
        return res.status(400).json({ success: false, code: "INVALID_INPUT", error: "Invalid invitationId." });
      }
      const { invitation, session, idempotent } = await service.acceptInvitation(
        req.params.id,
        req.authenticatedUserId
      );
      return res.json({ success: true, invitation, session, game: session, idempotent });
    } catch (err) {
      return handleError(res, err);
    }
  });

  router.post("/invitations/:id/decline", async (req, res) => {
    try {
      if (!isValidUuid(req.params.id)) {
        return res.status(400).json({ success: false, code: "INVALID_INPUT", error: "Invalid invitationId." });
      }
      const invitation = await service.declineInvitation(req.params.id, req.authenticatedUserId);
      return res.json({ success: true, invitation });
    } catch (err) {
      return handleError(res, err);
    }
  });

  router.get("/:gameId", async (req, res) => {
    try {
      if (!isValidUuid(req.params.gameId)) {
        return res.status(400).json({ success: false, code: "INVALID_INPUT", error: "Invalid gameId." });
      }
      res.set("Cache-Control", "no-store, no-cache, must-revalidate");
      const session = await service.getSession(req.params.gameId, req.authenticatedUserId);
      return res.json({ success: true, session, game: session });
    } catch (err) {
      return handleError(res, err);
    }
  });

  router.get("/:gameId/events", async (req, res) => {
    try {
      if (!isValidUuid(req.params.gameId)) {
        return res.status(400).json({ success: false, code: "INVALID_INPUT", error: "Invalid gameId." });
      }
      res.set("Cache-Control", "no-store, no-cache, must-revalidate");
      const sinceVersion = parseInt(req.query.sinceVersion || "0", 10);
      const current = await service.getSession(req.params.gameId, req.authenticatedUserId);
      if (
        current.stateVersion > sinceVersion ||
        current.status === "FINISHED" ||
        current.status === "ABANDONED" ||
        current.status === "EXPIRED"
      ) {
        return res.json({ success: true, changed: true, session: current, game: current });
      }
      const waitRes = await events.waitForSessionUpdate(req.params.gameId, 20000);
      if (waitRes.changed && waitRes.packet && waitRes.packet.session) {
        return res.json({
          success: true,
          changed: true,
          event: waitRes.packet.event,
          move: waitRes.packet.move || null,
          session: waitRes.packet.session,
          game: waitRes.packet.session,
        });
      }
      return res.json({ success: true, changed: false, timeout: true, session: current, game: current });
    } catch (err) {
      return handleError(res, err);
    }
  });

  router.post("/:gameId/move", async (req, res) => {
    try {
      if (!isValidUuid(req.params.gameId)) {
        return res.status(400).json({ success: false, code: "INVALID_INPUT", error: "Invalid gameId." });
      }
      const { actionId, startPegId, endPegId } = req.body || {};
      if (typeof actionId !== "string" || !actionId.trim() || actionId.trim().length > 128) {
        return res.status(400).json({ success: false, code: "INVALID_ACTION_ID", error: "Valid actionId (1-128 chars) is required." });
      }
      const sPeg = Number(startPegId);
      const ePeg = Number(endPegId);
      if (!Number.isInteger(sPeg) || !Number.isInteger(ePeg) || sPeg < 0 || sPeg > 60 || ePeg < 0 || ePeg > 60) {
        return res.status(400).json({ success: false, code: "INVALID_PEG_ID", error: "Peg IDs must be integers between 0 and 60." });
      }
      const result = await service.submitMove({
        gameId: req.params.gameId,
        userId: req.authenticatedUserId,
        actionId,
        startPegId: sPeg,
        endPegId: ePeg,
      });
      return res.json({
        success: true,
        idempotentReplay: result.idempotentReplay,
        move: result.move,
        session: result.session,
        game: result.session,
      });
    } catch (err) {
      return handleError(res, err);
    }
  });

  router.post("/:gameId/rematch", async (req, res) => {
    try {
      if (!isValidUuid(req.params.gameId)) {
        return res.status(400).json({ success: false, code: "INVALID_INPUT", error: "Invalid gameId." });
      }
      const session = await service.rematch(req.params.gameId, req.authenticatedUserId);
      return res.json({ success: true, session, game: session });
    } catch (err) {
      return handleError(res, err);
    }
  });

  router.post("/:gameId/resign", async (req, res) => {
    try {
      if (!isValidUuid(req.params.gameId)) {
        return res.status(400).json({ success: false, code: "INVALID_INPUT", error: "Invalid gameId." });
      }
      const session = await service.resign(req.params.gameId, req.authenticatedUserId);
      return res.json({ success: true, session, game: session });
    } catch (err) {
      return handleError(res, err);
    }
  });

  router.post("/:gameId/reconnect", async (req, res) => {
    try {
      if (!isValidUuid(req.params.gameId)) {
        return res.status(400).json({ success: false, code: "INVALID_INPUT", error: "Invalid gameId." });
      }
      const session = await service.handleConnectionChange(
        req.params.gameId,
        req.authenticatedUserId,
        CONNECTION_STATUS.ONLINE
      );
      return res.json({ success: true, session, game: session });
    } catch (err) {
      return handleError(res, err);
    }
  });

  router.post("/:gameId/disconnect", async (req, res) => {
    try {
      if (!isValidUuid(req.params.gameId)) {
        return res.status(400).json({ success: false, code: "INVALID_INPUT", error: "Invalid gameId." });
      }
      const session = await service.handleConnectionChange(
        req.params.gameId,
        req.authenticatedUserId,
        CONNECTION_STATUS.DISCONNECTED
      );
      return res.json({ success: true, session, game: session });
    } catch (err) {
      return handleError(res, err);
    }
  });

  return router;
}

module.exports = {
  createTriangleChainController,
};

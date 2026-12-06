const { buildTopology, bandKey } = require("./board-config");
const { SESSION_STATUS } = require("./types");

class GameRuleError extends Error {
  constructor(code, message, statusCode = 400) {
    super(message);
    this.name = "GameRuleError";
    this.code = code;
    this.statusCode = statusCode;
  }
}

function hasAnyValidMoveRemaining(topology, coveredEdgesSet) {
  for (const band of topology.validBands.values()) {
    if (band.edgeIds.some((eId) => !coveredEdgesSet.has(eId))) {
      return true;
    }
  }
  return false;
}

function applyBandMove(sessionState, { userId, actionId, startPegId, endPegId }) {
  if (!sessionState) {
    throw new GameRuleError("SESSION_NOT_FOUND", "Game session not found", 404);
  }
  if (sessionState.status !== SESSION_STATUS.ACTIVE) {
    throw new GameRuleError("GAME_NOT_ACTIVE", "Game session is already finished", 409);
  }

  const players = sessionState.players || [];
  const playerIndex = players.findIndex((p) => p.userId === userId);
  if (playerIndex === -1) {
    throw new GameRuleError("UNAUTHORIZED", "You are not a participant in this match", 403);
  }
  if (sessionState.currentTurnPlayerId !== userId) {
    throw new GameRuleError("NOT_YOUR_TURN", "Wait for opponent's turn", 409);
  }

  const startId = Number(startPegId);
  const endId = Number(endPegId);
  if (!Number.isInteger(startId) || !Number.isInteger(endId) || startId === endId) {
    throw new GameRuleError("INVALID_BAND", "Select two distinct pegs forming a 4-peg line", 400);
  }

  const topology = buildTopology(sessionState.boardSize);
  const band = topology.validBands.get(bandKey(startId, endId));
  if (!band) {
    throw new GameRuleError(
      "INVALID_BAND_GEOMETRY",
      "Band must span 4 collinear pegs (3 segments) along a board line",
      400
    );
  }

  const coveredEdges = new Set((sessionState.coveredEdges || []).map(Number));
  const newEdgeIds = band.edgeIds.filter((eId) => !coveredEdges.has(eId));
  if (newEdgeIds.length === 0) {
    throw new GameRuleError(
      "DUPLICATE_BAND_SEGMENTS",
      "Band must cover at least one uncovered segment",
      409
    );
  }

  for (const eId of newEdgeIds) {
    coveredEdges.add(eId);
  }

  // Clone triangle owners map/object
  const triangleOwners = { ...(sessionState.triangleOwners || {}) };
  const candidateTriangleIds = new Set();
  for (const eId of newEdgeIds) {
    for (const tId of topology.edgeToTriangles[eId]) {
      candidateTriangleIds.add(tId);
    }
  }

  const claimedTriangleIds = [];
  for (const tId of candidateTriangleIds) {
    if (triangleOwners[tId] != null) continue;
    const tri = topology.triangles[tId];
    if (tri.edges.every((eId) => coveredEdges.has(eId))) {
      triangleOwners[tId] = playerIndex;
      claimedTriangleIds.push(tId);
    }
  }

  const nextPlayers = players.map((p, idx) =>
    idx === playerIndex
      ? { ...p, score: Number(p.score || 0) + claimedTriangleIds.length }
      : { ...p }
  );

  const placedBands = [
    ...(sessionState.placedBands || []),
    {
      startPegId: band.startPegId,
      endPegId: band.endPegId,
      playerIndex,
      playerId: userId,
    },
  ];

  const targetScore = topology.targetScore;
  const movingPlayerScore = nextPlayers[playerIndex].score;
  let nextStatus = SESSION_STATUS.ACTIVE;
  let winnerId = null;
  let isDraw = false;

  if (movingPlayerScore >= targetScore) {
    nextStatus = SESSION_STATUS.FINISHED;
    winnerId = userId;
  } else if (!hasAnyValidMoveRemaining(topology, coveredEdges)) {
    nextStatus = SESSION_STATUS.FINISHED;
    const p0Score = Number(nextPlayers[0].score || 0);
    const p1Score = Number(nextPlayers[1].score || 0);
    if (p0Score > p1Score) {
      winnerId = nextPlayers[0].userId;
    } else if (p1Score > p0Score) {
      winnerId = nextPlayers[1].userId;
    } else {
      isDraw = true;
    }
  }

  // Strict alternating turns (confirmed rule)
  const nextTurnIndex = nextStatus === SESSION_STATUS.ACTIVE ? (playerIndex === 0 ? 1 : 0) : playerIndex;
  const nextTurnPlayerId = nextPlayers[nextTurnIndex].userId;
  const nextStateVersion = Number(sessionState.stateVersion || 1) + 1;

  const moveRecord = {
    actionId,
    playerId: userId,
    playerIndex,
    startPegId: band.startPegId,
    endPegId: band.endPegId,
    newEdgeIds,
    claimedTriangleIds,
    stateVersion: nextStateVersion,
  };

  return {
    nextState: {
      ...sessionState,
      status: nextStatus,
      players: nextPlayers,
      currentTurnIndex: nextTurnIndex,
      currentTurnPlayerId: nextTurnPlayerId,
      winnerId,
      isDraw,
      coveredEdges: Array.from(coveredEdges).sort((a, b) => a - b),
      triangleOwners,
      placedBands,
      stateVersion: nextStateVersion,
      lastMove: moveRecord,
    },
    moveRecord,
    turnChanged: nextTurnPlayerId !== userId,
  };
}

function resignSession(sessionState, { userId }) {
  if (!sessionState) {
    throw new GameRuleError("SESSION_NOT_FOUND", "Game session not found", 404);
  }
  if (sessionState.status !== SESSION_STATUS.ACTIVE) {
    throw new GameRuleError("GAME_NOT_ACTIVE", "Only an active game can be resigned", 409);
  }
  const players = sessionState.players || [];
  const resigner = players.find((p) => p.userId === userId);
  if (!resigner) {
    throw new GameRuleError("UNAUTHORIZED", "You are not a participant in this match", 403);
  }
  const opponent = players.find((p) => p.userId !== userId);
  return {
    ...sessionState,
    status: SESSION_STATUS.ABANDONED,
    winnerId: opponent ? opponent.userId : null,
    resignedBy: userId,
    stateVersion: Number(sessionState.stateVersion || 1) + 1,
  };
}

module.exports = {
  GameRuleError,
  applyBandMove,
  resignSession,
  hasAnyValidMoveRemaining,
};

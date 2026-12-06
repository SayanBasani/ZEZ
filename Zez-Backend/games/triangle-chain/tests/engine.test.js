const assert = require("node:assert/strict");
const test = require("node:test");
const { BOARD_SIZES, buildTopology } = require("../board-config");
const { applyBandMove, resignSession } = require("../engine");
const { TriangleChainService } = require("../service");
const { TriangleChainEvents } = require("../events");
const { SESSION_STATUS } = require("../types");

function makeSession(boardSize = BOARD_SIZES.COMPACT_37) {
  return {
    id: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
    boardSize,
    status: SESSION_STATUS.ACTIVE,
    players: [
      { userId: "11111111-1111-4111-8111-111111111111", name: "Alice", score: 0 },
      { userId: "22222222-2222-4222-8222-222222222222", name: "Bob", score: 0 },
    ],
    currentTurnIndex: 0,
    currentTurnPlayerId: "11111111-1111-4111-8111-111111111111",
    winnerId: null,
    isDraw: false,
    coveredEdges: [],
    triangleOwners: {},
    placedBands: [],
    stateVersion: 1,
  };
}

test("board topologies match 61-peg (96 triangles) and 37-peg (54 triangles)", () => {
  const std = buildTopology(BOARD_SIZES.STANDARD_61);
  assert.equal(std.pegs.length, 61);
  assert.equal(std.triangles.length, 96);
  assert.equal(std.targetScore, 21);

  const cmp = buildTopology(BOARD_SIZES.COMPACT_37);
  assert.equal(cmp.pegs.length, 37);
  assert.equal(cmp.triangles.length, 54);
  assert.equal(cmp.targetScore, 21);
});

test("valid 4-peg move applies, rejects wrong turn, invalid length, and duplicate band", () => {
  const cmp = buildTopology(BOARD_SIZES.COMPACT_37);
  const firstBand = Array.from(cmp.validBands.values())[0];
  let state = makeSession(BOARD_SIZES.COMPACT_37);

  // Wrong turn rejected
  assert.throws(
    () =>
      applyBandMove(state, {
        userId: "22222222-2222-4222-8222-222222222222",
        actionId: "a1",
        startPegId: firstBand.startPegId,
        endPegId: firstBand.endPegId,
      }),
    (err) => err.code === "NOT_YOUR_TURN"
  );

  // Invalid geometry (adjacent 2 pegs instead of 4)
  assert.throws(
    () =>
      applyBandMove(state, {
        userId: "11111111-1111-4111-8111-111111111111",
        actionId: "a2",
        startPegId: firstBand.pegs[0],
        endPegId: firstBand.pegs[1],
      }),
    (err) => err.code === "INVALID_BAND_GEOMETRY"
  );

  // Valid move succeeds and strictly alternates turn
  const res = applyBandMove(state, {
    userId: "11111111-1111-4111-8111-111111111111",
    actionId: "a3",
    startPegId: firstBand.startPegId,
    endPegId: firstBand.endPegId,
  });
  state = res.nextState;
  assert.equal(state.coveredEdges.length, 3);
  assert.equal(state.currentTurnPlayerId, "22222222-2222-4222-8222-222222222222");

  // Duplicate band (0 new uncovered segments) rejected
  assert.throws(
    () =>
      applyBandMove(state, {
        userId: "22222222-2222-4222-8222-222222222222",
        actionId: "a4",
        startPegId: firstBand.startPegId,
        endPegId: firstBand.endPegId,
      }),
    (err) => err.code === "DUPLICATE_BAND_SEGMENTS"
  );
});

test("triangle completion awards ownership, increments score, and still alternates turn", () => {
  const cmp = buildTopology(BOARD_SIZES.COMPACT_37);
  const tri = cmp.triangles[0];
  // Pre-cover 2 edges of tri[0], leaving tri.edges[2] open
  const preCovered = [tri.edges[0], tri.edges[1]];
  // Find a valid 4-peg band that covers tri.edges[2]
  const closingBand = Array.from(cmp.validBands.values()).find((b) =>
    b.edgeIds.includes(tri.edges[2])
  );
  assert.ok(closingBand);

  const state = {
    ...makeSession(BOARD_SIZES.COMPACT_37),
    coveredEdges: preCovered,
  };

  const res = applyBandMove(state, {
    userId: "11111111-1111-4111-8111-111111111111",
    actionId: "close-tri",
    startPegId: closingBand.startPegId,
    endPegId: closingBand.endPegId,
  });
  assert.ok(res.moveRecord.claimedTriangleIds.includes(tri.id));
  assert.equal(res.nextState.triangleOwners[tri.id], 0);
  assert.ok(res.nextState.players[0].score >= 1);
  // Strict alternating turn
  assert.equal(res.nextState.currentTurnPlayerId, "22222222-2222-4222-8222-222222222222");
});

test("reaching 21 claimed triangles finishes game and blocks further moves", () => {
  const cmp = buildTopology(BOARD_SIZES.COMPACT_37);
  const tri = cmp.triangles[0];
  const closingBand = Array.from(cmp.validBands.values()).find((b) =>
    b.edgeIds.includes(tri.edges[2])
  );
  const state = {
    ...makeSession(BOARD_SIZES.COMPACT_37),
    coveredEdges: [tri.edges[0], tri.edges[1]],
    players: [
      { userId: "11111111-1111-4111-8111-111111111111", name: "Alice", score: 20 },
      { userId: "22222222-2222-4222-8222-222222222222", name: "Bob", score: 5 },
    ],
  };

  const res = applyBandMove(state, {
    userId: "11111111-1111-4111-8111-111111111111",
    actionId: "win-21",
    startPegId: closingBand.startPegId,
    endPegId: closingBand.endPegId,
  });
  assert.equal(res.nextState.status, SESSION_STATUS.FINISHED);
  assert.equal(res.nextState.winnerId, "11111111-1111-4111-8111-111111111111");

  // Further move blocked
  const anotherBand = Array.from(cmp.validBands.values())[1];
  assert.throws(
    () =>
      applyBandMove(res.nextState, {
        userId: "22222222-2222-4222-8222-222222222222",
        actionId: "after-win",
        startPegId: anotherBand.startPegId,
        endPegId: anotherBand.endPegId,
      }),
    (err) => err.code === "GAME_NOT_ACTIVE"
  );
});

test("resignSession ends match and awards win to opponent", () => {
  const state = makeSession(BOARD_SIZES.STANDARD_61);
  const resigned = resignSession(state, { userId: "11111111-1111-4111-8111-111111111111" });
  assert.equal(resigned.status, SESSION_STATUS.ABANDONED);
  assert.equal(resigned.winnerId, "22222222-2222-4222-8222-222222222222");
  assert.equal(resigned.resignedBy, "11111111-1111-4111-8111-111111111111");
});

test("TriangleChainService deduplicates active invitations with same boardSize", async () => {
  const senderId = "11111111-1111-4111-8111-111111111111";
  const receiverId = "22222222-2222-4222-8222-222222222222";
  const existingInv = {
    id: "33333333-3333-4333-8333-333333333333",
    sender_id: senderId,
    receiver_id: receiverId,
    board_size: BOARD_SIZES.STANDARD_61,
    status: "PENDING",
  };
  let createCalled = 0;
  const mockRepo = {
    findUserBasic: async (id) => ({ id, name: "Player", avatar_url: null }),
    findActivePendingInvitation: async () => existingInv,
    createInvitation: async () => {
      createCalled += 1;
      return existingInv;
    },
  };
  const service = new TriangleChainService(mockRepo, new TriangleChainEvents());
  const inv = await service.createInvitation({
    senderId,
    receiverId,
    boardSize: BOARD_SIZES.STANDARD_61,
  });
  assert.equal(inv.id, existingInv.id);
  assert.equal(createCalled, 0);
});

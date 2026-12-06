const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");
const express = require("express");
const { createTriangleChainController } = require("../controller");
const { TriangleChainService } = require("../service");
const { TriangleChainEvents } = require("../events");
const { SESSION_STATUS } = require("../types");
const { BOARD_SIZES } = require("../board-config");

const USER_A = "11111111-1111-4111-8111-111111111111";
const USER_B = "22222222-2222-4222-8222-222222222222";
const USER_C = "33333333-3333-4333-8333-333333333333";
const GAME_ID = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

function makeTestApp() {
  const events = new TriangleChainEvents();
  const mockRepo = {
    findChatUserIdByDeviceId: async (deviceId) => {
      if (deviceId === "dev-a") return USER_A;
      if (deviceId === "dev-b") return USER_B;
      if (deviceId === "dev-c") return USER_C;
      return null;
    },
    findUserBasic: async (id) => ({ id, name: "Player", avatar_url: null }),
    getSessionSnapshot: async (id) =>
      id === GAME_ID
        ? {
            id: GAME_ID,
            boardSize: BOARD_SIZES.STANDARD_61,
            targetScore: 21,
            status: SESSION_STATUS.ACTIVE,
            players: [
              { userId: USER_A, name: "A", score: 0 },
              { userId: USER_B, name: "B", score: 0 },
            ],
            currentTurnIndex: 0,
            currentTurnPlayerId: USER_A,
            coveredEdges: [],
            triangleOwners: {},
            placedBands: [],
            stateVersion: 1,
          }
        : null,
  };
  const service = new TriangleChainService(mockRepo, events);
  const fakeAuth = (req, res, next) => {
    const hdr = req.header("authorization") || "";
    if (!hdr.startsWith("Bearer ")) {
      return res.status(401).json({ success: false, code: "AUTHENTICATION_REQUIRED" });
    }
    req.deviceId = hdr.slice(7).trim();
    return next();
  };

  const app = express();
  app.use(express.json());
  app.use("/api/games/triangle-chain", createTriangleChainController({ service, events, authMiddleware: fakeAuth }));
  return app;
}

async function reqJson(server, method, path, headers = {}, body = null) {
  const addr = server.address();
  const res = await fetch(`http://127.0.0.1:${addr.port}${path}`, {
    method,
    headers: { "content-type": "application/json", ...headers },
    body: body ? JSON.stringify(body) : undefined,
  });
  return { status: res.status, data: await res.json() };
}

test("controller enforces authentication, anti-spoofing, authorization, and input bounds", async () => {
  const app = makeTestApp();
  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));

  try {
    // 1. Unauthenticated request rejected with 401
    const unauth = await reqJson(server, "GET", `/api/games/triangle-chain/${GAME_ID}`);
    assert.equal(unauth.status, 401);

    // 2. Spoofed X-User-Id rejected with 403
    const spoof = await reqJson(
      server,
      "GET",
      `/api/games/triangle-chain/${GAME_ID}`,
      { Authorization: "Bearer dev-a", "X-User-Id": USER_B }
    );
    assert.equal(spoof.status, 403);
    assert.equal(spoof.data.code, "FORBIDDEN");

    // 3. Third-party user C cannot read A vs B match -> 403 UNAUTHORIZED
    const thirdParty = await reqJson(
      server,
      "GET",
      `/api/games/triangle-chain/${GAME_ID}`,
      { Authorization: "Bearer dev-c" }
    );
    assert.equal(thirdParty.status, 403);
    assert.equal(thirdParty.data.code, "UNAUTHORIZED");

    // 4. Invalid UUID param rejected with 400
    const badId = await reqJson(
      server,
      "GET",
      "/api/games/triangle-chain/not-a-uuid",
      { Authorization: "Bearer dev-a" }
    );
    assert.equal(badId.status, 400);

    // 5. Invalid boardSize rejected with 400
    const badBoard = await reqJson(
      server,
      "POST",
      "/api/games/triangle-chain/invitations",
      { Authorization: "Bearer dev-a" },
      { receiverId: USER_B, boardSize: "MEGA_999" }
    );
    assert.equal(badBoard.status, 400);
    assert.equal(badBoard.data.code, "INVALID_BOARD_SIZE");

    // 6. Out-of-bounds peg ID rejected with 400
    const badPeg = await reqJson(
      server,
      "POST",
      `/api/games/triangle-chain/${GAME_ID}/move`,
      { Authorization: "Bearer dev-a" },
      { actionId: "a1", startPegId: -1, endPegId: 99 }
    );
    assert.equal(badPeg.status, 400);
    assert.equal(badPeg.data.code, "INVALID_PEG_ID");

    // 7. Authorized participant A succeeds
    const ok = await reqJson(
      server,
      "GET",
      `/api/games/triangle-chain/${GAME_ID}`,
      { Authorization: "Bearer dev-a" }
    );
    assert.equal(ok.status, 200);
    assert.equal(ok.data.session.id, GAME_ID);
  } finally {
    await new Promise((r) => server.close(r));
  }
});

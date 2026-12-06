const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");
const express = require("express");
const { createSnakesLaddersController } = require("../controller");
const { SnakesLaddersService } = require("../service");
const { SnakesLaddersEvents } = require("../events");
const { SESSION_STATUS } = require("../types");

const USER_A = "11111111-1111-4111-8111-111111111111";
const USER_B = "22222222-2222-4222-8222-222222222222";
const USER_C = "33333333-3333-4333-8333-333333333333";
const GAME_ID = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

function makeTestApp() {
  const events = new SnakesLaddersEvents();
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
            status: SESSION_STATUS.ACTIVE,
            currentTurnPlayerId: USER_A,
            currentTurnIndex: 0,
            boardConfigurationVersion: "sl-board-v1",
            stateVersion: 1,
            players: [
              { userId: USER_A, name: "A", seatIndex: 0, tokenColor: "red", currentPosition: 0, turnCount: 0, consecutiveSixes: 0, connectedStatus: "ONLINE" },
              { userId: USER_B, name: "B", seatIndex: 1, tokenColor: "blue", currentPosition: 0, turnCount: 0, consecutiveSixes: 0, connectedStatus: "ONLINE" },
            ],
            lastMove: null,
          }
        : null,
  };
  const service = new SnakesLaddersService(mockRepo, events);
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
  app.use("/api/games/snakes-and-ladders", createSnakesLaddersController({ service, events, authMiddleware: fakeAuth }));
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

test("snakes-and-ladders controller enforces deviceAuth, anti-spoofing, and participant authorization", async () => {
  const app = makeTestApp();
  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));

  try {
    // 1. Public board-config remains accessible
    const cfg = await reqJson(server, "GET", "/api/games/snakes-and-ladders/board-config");
    assert.equal(cfg.status, 200);
    assert.equal(cfg.data.success, true);

    // 2. Unauthenticated request rejected with 401
    const unauth = await reqJson(server, "GET", `/api/games/snakes-and-ladders/${GAME_ID}`);
    assert.equal(unauth.status, 401);

    // 3. Unlinked device token rejected with 401 CHAT_PROFILE_NOT_LINKED
    const unlinked = await reqJson(server, "GET", `/api/games/snakes-and-ladders/${GAME_ID}`, {
      Authorization: "Bearer dev-unknown",
    });
    assert.equal(unlinked.status, 401);
    assert.equal(unlinked.data.code, "CHAT_PROFILE_NOT_LINKED");

    // 4. Spoofed X-User-Id rejected with 403
    const spoof = await reqJson(server, "GET", `/api/games/snakes-and-ladders/${GAME_ID}`, {
      Authorization: "Bearer dev-a",
      "X-User-Id": USER_B,
    });
    assert.equal(spoof.status, 403);
    assert.equal(spoof.data.code, "FORBIDDEN");

    // 5. Third-party user C cannot access A vs B session
    const thirdParty = await reqJson(server, "GET", `/api/games/snakes-and-ladders/${GAME_ID}`, {
      Authorization: "Bearer dev-c",
    });
    assert.equal(thirdParty.status, 403);

    // 6. Legitimate participant A succeeds
    const ok = await reqJson(server, "GET", `/api/games/snakes-and-ladders/${GAME_ID}`, {
      Authorization: "Bearer dev-a",
    });
    assert.equal(ok.status, 200);
    assert.equal(ok.data.success, true);
    assert.equal(ok.data.session.id, GAME_ID);
  } finally {
    await new Promise((r) => server.close(r));
  }
});

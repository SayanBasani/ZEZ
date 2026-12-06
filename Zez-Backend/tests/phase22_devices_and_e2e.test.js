const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");
const crypto = require("node:crypto");

const app = require("../src/server");
const { pool } = require("../src/db");

test.after(async () => {
  await pool.end();
});

test("Phase 22: devices/register does not collide two distinct devices sharing identical model, manufacturer, OS, and board", async () => {
  const runId = crypto.randomUUID().slice(0, 8);
  const model = `P22_Model_${runId}`;
  const manufacturer = "P22_Google";
  const osVersion = "14";
  const board = `p22_board_${runId}`;

  const androidId1 = `p22_aid1_${runId}`;
  const persistentId1 = `p22_pid1_${runId}`;
  const androidId2 = `p22_aid2_${runId}`;
  const persistentId2 = `p22_pid2_${runId}`;

  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const { port } = server.address();
  const base = `http://127.0.0.1:${port}`;

  const createdIds = [];
  try {
    const reg = async (androidId, persistentId) => {
      const res = await fetch(`${base}/api/devices/register`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          androidId,
          persistentId,
          deviceName: "P22 Test Emulator",
          deviceModel: model,
          manufacturer,
          osVersion,
          deviceDetails: {
            device: { board },
            application: { packageName: "com.zez.app", appId: "quacky" },
          },
        }),
      });
      assert.equal(res.status, 200);
      return res.json();
    };

    const dev1 = await reg(androidId1, persistentId1);
    const dev2 = await reg(androidId2, persistentId2);

    assert.ok(dev1.deviceId, "Device 1 must receive a deviceId");
    assert.ok(dev2.deviceId, "Device 2 must receive a deviceId");
    createdIds.push(dev1.deviceId, dev2.deviceId);

    assert.notEqual(
      dev1.deviceId,
      dev2.deviceId,
      "Two distinct devices with different androidId/persistentId must NOT collide on hardware board fallback"
    );
    assert.ok(dev1.token, "Device 1 must receive a token");
    assert.ok(dev2.token, "Device 2 must receive a token");
    assert.notEqual(dev1.token, dev2.token);

    // Also verify two same-app devices sharing phoneNumber + hardware but different androidId do NOT merge
    const sharedPhone = `+1888${runId}`;
    const regWithPhone = async (androidId, persistentId) => {
      const res = await fetch(`${base}/api/devices/register`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          androidId,
          persistentId,
          primaryPhoneNumber: sharedPhone,
          deviceName: "P23 Shared Phone Test",
          deviceModel: model,
          manufacturer,
          osVersion,
          deviceDetails: {
            device: { board },
            application: { packageName: "com.zez.app", appId: "quacky" },
          },
        }),
      });
      assert.equal(res.status, 200);
      return res.json();
    };
    const dev3 = await regWithPhone(`p23_aid3_${runId}`, `p23_pid3_${runId}`);
    const dev4 = await regWithPhone(`p23_aid4_${runId}`, `p23_pid4_${runId}`);
    createdIds.push(dev3.deviceId, dev4.deviceId);
    assert.notEqual(dev3.deviceId, dev4.deviceId, "Two same-app devices sharing a phone number must NOT merge");

    // Legitimate re-registration with same androidId reuses same deviceId
    const dev3Re = await regWithPhone(`p23_aid3_${runId}`, `p23_pid3_${runId}`);
    assert.equal(dev3Re.deviceId, dev3.deviceId, "Legitimate re-registration with same androidId must reuse deviceId");
  } finally {
    if (createdIds.length > 0) {
      await pool.query("DELETE FROM public.devices WHERE id = ANY($1::uuid[])", [createdIds]).catch(() => {});
    }
    await new Promise((r) => server.close(r));
  }
});

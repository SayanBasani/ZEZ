const assert = require("node:assert/strict");
const test = require("node:test");
const http = require("node:http");

const app = require("../src/server");
const { pool } = require("../src/db");

test.after(async () => {
  await pool.end();
});

test("Phase 21: OTA /api/app/latest and /rollback enforce appId isolation and return valid metadata for Quacky and Zez", async () => {
  const server = http.createServer(app);
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const { port } = server.address();
  const base = `http://127.0.0.1:${port}`;

  try {
    // 1. Quacky latest check with older versionCode=1
    const qRes = await fetch(`${base}/api/app/latest?appId=quacky&currentVersionCode=1`);
    assert.equal(qRes.status, 200);
    const qJson = await qRes.json();
    assert.equal(qJson.success, true);
    assert.equal(qJson.appId, "quacky");
    if (qJson.hasRelease) {
      assert.equal(qJson.packageName, "com.zez.app");
      assert.equal(qJson.updateAvailable, true);
      assert.ok(qJson.versionCode > 1);
      assert.ok(qJson.downloadUrl);
    }

    // 2. Zez latest check with older versionCode=1
    const zRes = await fetch(`${base}/api/app/latest?appId=zez&currentVersionCode=1`);
    assert.equal(zRes.status, 200);
    const zJson = await zRes.json();
    assert.equal(zJson.success, true);
    assert.equal(zJson.appId, "zez");
    if (zJson.hasRelease) {
      assert.equal(zJson.packageName, "com.zez.manager");
      assert.equal(zJson.updateAvailable, true);
      assert.ok(zJson.versionCode > 1);
      assert.ok(zJson.downloadUrl);
    }

    // 3. Invalid appId rejected with 400
    const badRes = await fetch(`${base}/api/app/latest?appId=unknown_app`);
    assert.equal(badRes.status, 400);

    // 4. Rollback endpoints return well-formed JSON for both apps
    const qRb = await fetch(`${base}/api/app/rollback?appId=quacky&currentVersionCode=999`);
    assert.equal(qRb.status, 200);
    const qRbJson = await qRb.json();
    assert.equal(qRbJson.success, true);
    assert.equal(qRbJson.appId, "quacky");

    const zRb = await fetch(`${base}/api/app/rollback?appId=zez&currentVersionCode=999`);
    assert.equal(zRb.status, 200);
    const zRbJson = await zRb.json();
    assert.equal(zRbJson.success, true);
    assert.equal(zRbJson.appId, "zez");
  } finally {
    await new Promise((r) => server.close(r));
  }
});

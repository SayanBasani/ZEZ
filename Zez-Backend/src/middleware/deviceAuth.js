const crypto = require("node:crypto");
const { pool } = require("../db");

async function deviceAuth(req, res, next) {
  try {
    const authorization = req.get("authorization") || "";
    const match = authorization.match(/^Bearer\s+(\S+)$/i);

    if (!match) {
      return res.status(401).json({
        success: false,
        error: "Device token is required.",
      });
    }

    const tokenHash = crypto
      .createHash("sha256")
      .update(match[1])
      .digest("hex");

    const result = await pool.query(
      `SELECT id
       FROM public.devices
       WHERE (
         token_hash = $1
         OR device_details->'app_tokens'->>'quacky' = $1
         OR device_details->'app_tokens'->>'zez' = $1
       )
         AND registration_status = 'active'
       LIMIT 1`,
      [tokenHash]
    );

    if (result.rowCount !== 1) {
      return res.status(401).json({
        success: false,
        error: "Invalid or revoked device token.",
      });
    }

    req.deviceId = result.rows[0].id;
    req.device = { id: result.rows[0].id };
    return next();
  } catch (error) {
    return next(error);
  }
}

module.exports = { deviceAuth };

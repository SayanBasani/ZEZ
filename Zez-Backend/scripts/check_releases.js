require('dotenv').config({ path: require('path').resolve(__dirname, '../.env') });
const { pool } = require('../src/db');

async function check() {
  const res = await pool.query(
    "SELECT id, app_id, version_name, version_code, is_active, file_name, download_url FROM public.app_releases WHERE is_active = TRUE ORDER BY id DESC"
  );
  console.log("ACTIVE RELEASES:");
  console.log(JSON.stringify(res.rows, null, 2));
  process.exit(0);
}

check().catch(err => {
  console.error(err);
  process.exit(1);
});

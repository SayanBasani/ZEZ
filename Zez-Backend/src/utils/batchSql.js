/**
 * Builds parameterized multi-row INSERT statements without hitting PostgreSQL parameter limits.
 */
function buildMultiRowInsertQuery({ table, columns, rows, conflictClause = "", returningClause = "" }) {
  if (!Array.isArray(rows) || rows.length === 0) return null;
  const colCount = columns.length;
  const placeholders = [];
  const params = [];

  for (let r = 0; r < rows.length; r++) {
    const row = rows[r];
    const base = r * colCount;
    const slots = new Array(colCount);
    for (let c = 0; c < colCount; c++) {
      slots[c] = `$${base + c + 1}`;
      params.push(row[c]);
    }
    placeholders.push(`(${slots.join(", ")})`);
  }

  const text = `
    INSERT INTO ${table} (${columns.join(", ")})
    VALUES ${placeholders.join(", ")}
    ${conflictClause}
    ${returningClause}
  `;
  return { text, params };
}

/**
 * Executes chunked multi-row INSERT statements and returns total affected/returned rows.
 */
async function insertMultiRowChunks(executor, { table, columns, rows, conflictClause = "", returningClause = "", chunkSize = 100 }) {
  if (!Array.isArray(rows) || rows.length === 0) return 0;
  let total = 0;
  for (let i = 0; i < rows.length; i += chunkSize) {
    const chunk = rows.slice(i, i + chunkSize);
    const built = buildMultiRowInsertQuery({ table, columns, rows: chunk, conflictClause, returningClause });
    if (!built) continue;
    const res = await executor.query(built.text, built.params);
    total += res.rowCount || 0;
  }
  return total;
}

module.exports = {
  buildMultiRowInsertQuery,
  insertMultiRowChunks,
};

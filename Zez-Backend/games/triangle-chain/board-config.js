const BOARD_SIZES = Object.freeze({
  STANDARD_61: "STANDARD_61",
  COMPACT_37: "COMPACT_37",
});

const BOARD_SPECS = Object.freeze({
  [BOARD_SIZES.STANDARD_61]: {
    id: BOARD_SIZES.STANDARD_61,
    label: "Standard (61 Pegs)",
    radius: 4,
    pegCount: 61,
    triangleCount: 96,
    targetScore: 21,
  },
  [BOARD_SIZES.COMPACT_37]: {
    id: BOARD_SIZES.COMPACT_37,
    label: "Compact (37 Pegs)",
    radius: 3,
    pegCount: 37,
    triangleCount: 54,
    targetScore: 21,
  },
});

const SQRT3 = Math.sqrt(3);
// 3 axial directions for unit edges (and their opposites for 4-peg collinear bands)
const UNIT_DIRS = [
  [1, 0],
  [0, 1],
  [-1, 1],
];
const ALL_HEX_DIRS = [
  [1, 0],
  [-1, 0],
  [0, 1],
  [0, -1],
  [-1, 1],
  [1, -1],
];

const topologyCache = new Map();

function normalizeBoardSize(raw) {
  if (raw === BOARD_SIZES.COMPACT_37) return BOARD_SIZES.COMPACT_37;
  return BOARD_SIZES.STANDARD_61;
}

function edgeKey(a, b) {
  return a < b ? `${a}-${b}` : `${b}-${a}`;
}

function bandKey(a, b) {
  return a < b ? `${a}:${b}` : `${b}:${a}`;
}

function buildTopology(boardSizeRaw) {
  const boardSize = normalizeBoardSize(boardSizeRaw);
  if (topologyCache.has(boardSize)) {
    return topologyCache.get(boardSize);
  }

  const spec = BOARD_SPECS[boardSize];
  const R = spec.radius;
  const pegs = [];
  const coordToPegId = new Map();

  // Deterministic row-by-row (r from -R to +R, q from max(-R, -R-r) to min(R, R-r))
  for (let r = -R; r <= R; r++) {
    const qMin = Math.max(-R, -R - r);
    const qMax = Math.min(R, R - r);
    for (let q = qMin; q <= qMax; q++) {
      const id = pegs.length;
      const x = q + r * 0.5;
      const y = (SQRT3 / 2) * r;
      pegs.push({ id, q, r, x, y });
      coordToPegId.set(`${q},${r}`, id);
    }
  }

  // Unit edges
  const edges = [];
  const edgeKeyToIndex = new Map();
  for (const peg of pegs) {
    for (const [dq, dr] of UNIT_DIRS) {
      const nId = coordToPegId.get(`${peg.q + dq},${peg.r + dr}`);
      if (nId !== undefined) {
        const key = edgeKey(peg.id, nId);
        if (!edgeKeyToIndex.has(key)) {
          const idx = edges.length;
          edges.push({ id: idx, a: Math.min(peg.id, nId), b: Math.max(peg.id, nId), key });
          edgeKeyToIndex.set(key, idx);
        }
      }
    }
  }

  // Unit triangles: two orientations per peg
  // 1) (q,r), (q+1,r), (q,r+1)
  // 2) (q,r), (q+1,r-1), (q+1,r)
  const triangles = [];
  const edgeToTriangles = Array.from({ length: edges.length }, () => []);
  for (const peg of pegs) {
    const candidates = [
      [
        coordToPegId.get(`${peg.q},${peg.r}`),
        coordToPegId.get(`${peg.q + 1},${peg.r}`),
        coordToPegId.get(`${peg.q},${peg.r + 1}`),
      ],
      [
        coordToPegId.get(`${peg.q},${peg.r}`),
        coordToPegId.get(`${peg.q + 1},${peg.r - 1}`),
        coordToPegId.get(`${peg.q + 1},${peg.r}`),
      ],
    ];

    for (const triPegs of candidates) {
      if (triPegs[0] !== undefined && triPegs[1] !== undefined && triPegs[2] !== undefined) {
        const e0 = edgeKeyToIndex.get(edgeKey(triPegs[0], triPegs[1]));
        const e1 = edgeKeyToIndex.get(edgeKey(triPegs[1], triPegs[2]));
        const e2 = edgeKeyToIndex.get(edgeKey(triPegs[0], triPegs[2]));
        if (e0 !== undefined && e1 !== undefined && e2 !== undefined) {
          const tId = triangles.length;
          const p0 = pegs[triPegs[0]];
          const p1 = pegs[triPegs[1]];
          const p2 = pegs[triPegs[2]];
          triangles.push({
            id: tId,
            pegs: triPegs,
            edges: [e0, e1, e2],
            cx: (p0.x + p1.x + p2.x) / 3,
            cy: (p0.y + p1.y + p2.y) / 3,
          });
          edgeToTriangles[e0].push(tId);
          edgeToTriangles[e1].push(tId);
          edgeToTriangles[e2].push(tId);
        }
      }
    }
  }

  // Valid 4-peg collinear bands (3 consecutive unit edges along any of the 6 hex directions)
  const validBands = new Map();
  for (const peg of pegs) {
    for (const [dq, dr] of ALL_HEX_DIRS) {
      const p1 = coordToPegId.get(`${peg.q + dq},${peg.r + dr}`);
      const p2 = coordToPegId.get(`${peg.q + 2 * dq},${peg.r + 2 * dr}`);
      const p3 = coordToPegId.get(`${peg.q + 3 * dq},${peg.r + 3 * dr}`);
      if (p1 !== undefined && p2 !== undefined && p3 !== undefined) {
        const key = bandKey(peg.id, p3);
        if (!validBands.has(key)) {
          const e0 = edgeKeyToIndex.get(edgeKey(peg.id, p1));
          const e1 = edgeKeyToIndex.get(edgeKey(p1, p2));
          const e2 = edgeKeyToIndex.get(edgeKey(p2, p3));
          validBands.set(key, {
            key,
            startPegId: Math.min(peg.id, p3),
            endPegId: Math.max(peg.id, p3),
            pegs: peg.id < p3 ? [peg.id, p1, p2, p3] : [p3, p2, p1, peg.id],
            edgeIds: [e0, e1, e2],
          });
        }
      }
    }
  }

  const topology = {
    boardSize,
    label: spec.label,
    radius: R,
    targetScore: spec.targetScore,
    pegs,
    edges,
    triangles,
    edgeToTriangles,
    validBands,
  };
  topologyCache.set(boardSize, topology);
  return topology;
}

module.exports = {
  BOARD_SIZES,
  BOARD_SPECS,
  normalizeBoardSize,
  bandKey,
  buildTopology,
};

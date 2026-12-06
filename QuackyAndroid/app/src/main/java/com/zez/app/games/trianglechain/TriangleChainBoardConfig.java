package com.zez.app.games.trianglechain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class TriangleChainBoardConfig {

    public static final String BOARD_STANDARD_61 = "STANDARD_61";
    public static final String BOARD_COMPACT_37 = "COMPACT_37";
    public static final int TARGET_SCORE = 21;

    private static final float SQRT3 = (float) Math.sqrt(3.0);
    private static final int[][] UNIT_DIRS = {{1, 0}, {0, 1}, {-1, 1}};
    private static final int[][] ALL_HEX_DIRS = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {-1, 1}, {1, -1}
    };

    private static final Map<String, Topology> CACHE = new HashMap<>();

    private TriangleChainBoardConfig() {}

    public static final class Peg {
        public final int id;
        public final int q;
        public final int r;
        public final float x;
        public final float y;

        Peg(int id, int q, int r, float x, float y) {
            this.id = id;
            this.q = q;
            this.r = r;
            this.x = x;
            this.y = y;
        }
    }

    public static final class Edge {
        public final int id;
        public final int a;
        public final int b;

        Edge(int id, int a, int b) {
            this.id = id;
            this.a = a;
            this.b = b;
        }
    }

    public static final class Triangle {
        public final int id;
        public final int p0;
        public final int p1;
        public final int p2;
        public final int e0;
        public final int e1;
        public final int e2;

        Triangle(int id, int p0, int p1, int p2, int e0, int e1, int e2) {
            this.id = id;
            this.p0 = p0;
            this.p1 = p1;
            this.p2 = p2;
            this.e0 = e0;
            this.e1 = e1;
            this.e2 = e2;
        }
    }

    public static final class Band {
        public final String key;
        public final int startPegId;
        public final int endPegId;
        public final int[] edgeIds;

        Band(String key, int startPegId, int endPegId, int[] edgeIds) {
            this.key = key;
            this.startPegId = startPegId;
            this.endPegId = endPegId;
            this.edgeIds = edgeIds;
        }
    }

    public static final class Topology {
        public final String boardSize;
        public final int radius;
        public final List<Peg> pegs;
        public final List<Edge> edges;
        public final List<Triangle> triangles;
        public final Map<String, Band> validBands;
        public final float maxAbsX;
        public final float maxAbsY;

        Topology(String boardSize, int radius, List<Peg> pegs, List<Edge> edges,
                 List<Triangle> triangles, Map<String, Band> validBands,
                 float maxAbsX, float maxAbsY) {
            this.boardSize = boardSize;
            this.radius = radius;
            this.pegs = pegs;
            this.edges = edges;
            this.triangles = triangles;
            this.validBands = validBands;
            this.maxAbsX = maxAbsX;
            this.maxAbsY = maxAbsY;
        }

        public Band findBand(int a, int b) {
            return validBands.get(bandKey(a, b));
        }

        public Set<Integer> findValidTargetsForPeg(int startPegId, Set<Integer> coveredEdges) {
            Set<Integer> targets = new HashSet<>();
            for (Band band : validBands.values()) {
                int other = -1;
                if (band.startPegId == startPegId) other = band.endPegId;
                else if (band.endPegId == startPegId) other = band.startPegId;
                if (other == -1) continue;
                boolean hasUncovered = false;
                for (int eId : band.edgeIds) {
                    if (coveredEdges == null || !coveredEdges.contains(eId)) {
                        hasUncovered = true;
                        break;
                    }
                }
                if (hasUncovered) targets.add(other);
            }
            return targets;
        }
    }

    public static String normalizeBoardSize(String raw) {
        return BOARD_COMPACT_37.equals(raw) ? BOARD_COMPACT_37 : BOARD_STANDARD_61;
    }

    public static String bandKey(int a, int b) {
        return a < b ? (a + ":" + b) : (b + ":" + a);
    }

    private static String edgeKey(int a, int b) {
        return a < b ? (a + "-" + b) : (b + "-" + a);
    }

    public static synchronized Topology getTopology(String rawBoardSize) {
        String boardSize = normalizeBoardSize(rawBoardSize);
        Topology cached = CACHE.get(boardSize);
        if (cached != null) return cached;

        int R = BOARD_COMPACT_37.equals(boardSize) ? 3 : 4;
        List<Peg> pegs = new ArrayList<>();
        Map<String, Integer> coordToPegId = new HashMap<>();
        float maxAbsX = 0f;
        float maxAbsY = 0f;

        for (int r = -R; r <= R; r++) {
            int qMin = Math.max(-R, -R - r);
            int qMax = Math.min(R, R - r);
            for (int q = qMin; q <= qMax; q++) {
                int id = pegs.size();
                float x = q + r * 0.5f;
                float y = (SQRT3 / 2f) * r;
                maxAbsX = Math.max(maxAbsX, Math.abs(x));
                maxAbsY = Math.max(maxAbsY, Math.abs(y));
                pegs.add(new Peg(id, q, r, x, y));
                coordToPegId.put(q + "," + r, id);
            }
        }

        List<Edge> edges = new ArrayList<>();
        Map<String, Integer> edgeKeyToIndex = new HashMap<>();
        for (Peg peg : pegs) {
            for (int[] d : UNIT_DIRS) {
                Integer nId = coordToPegId.get((peg.q + d[0]) + "," + (peg.r + d[1]));
                if (nId != null) {
                    String key = edgeKey(peg.id, nId);
                    if (!edgeKeyToIndex.containsKey(key)) {
                        int idx = edges.size();
                        edges.add(new Edge(idx, Math.min(peg.id, nId), Math.max(peg.id, nId)));
                        edgeKeyToIndex.put(key, idx);
                    }
                }
            }
        }

        List<Triangle> triangles = new ArrayList<>();
        for (Peg peg : pegs) {
            int[][] cands = {
                    {peg.q, peg.r, peg.q + 1, peg.r, peg.q, peg.r + 1},
                    {peg.q, peg.r, peg.q + 1, peg.r - 1, peg.q + 1, peg.r}
            };
            for (int[] c : cands) {
                Integer p0 = coordToPegId.get(c[0] + "," + c[1]);
                Integer p1 = coordToPegId.get(c[2] + "," + c[3]);
                Integer p2 = coordToPegId.get(c[4] + "," + c[5]);
                if (p0 != null && p1 != null && p2 != null) {
                    Integer e0 = edgeKeyToIndex.get(edgeKey(p0, p1));
                    Integer e1 = edgeKeyToIndex.get(edgeKey(p1, p2));
                    Integer e2 = edgeKeyToIndex.get(edgeKey(p0, p2));
                    if (e0 != null && e1 != null && e2 != null) {
                        triangles.add(new Triangle(triangles.size(), p0, p1, p2, e0, e1, e2));
                    }
                }
            }
        }

        Map<String, Band> validBands = new HashMap<>();
        for (Peg peg : pegs) {
            for (int[] d : ALL_HEX_DIRS) {
                Integer p1 = coordToPegId.get((peg.q + d[0]) + "," + (peg.r + d[1]));
                Integer p2 = coordToPegId.get((peg.q + 2 * d[0]) + "," + (peg.r + 2 * d[1]));
                Integer p3 = coordToPegId.get((peg.q + 3 * d[0]) + "," + (peg.r + 3 * d[1]));
                if (p1 != null && p2 != null && p3 != null) {
                    String key = bandKey(peg.id, p3);
                    if (!validBands.containsKey(key)) {
                        int e0 = edgeKeyToIndex.get(edgeKey(peg.id, p1));
                        int e1 = edgeKeyToIndex.get(edgeKey(p1, p2));
                        int e2 = edgeKeyToIndex.get(edgeKey(p2, p3));
                        validBands.put(key, new Band(key, Math.min(peg.id, p3), Math.max(peg.id, p3), new int[]{e0, e1, e2}));
                    }
                }
            }
        }

        Topology topology = new Topology(boardSize, R, pegs, edges, triangles, validBands, maxAbsX, maxAbsY);
        CACHE.put(boardSize, topology);
        return topology;
    }
}

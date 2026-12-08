package com.zez.app.games.trianglechain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Pure-Java AI decision engine for Triangle Chain single-player BOT mode.
 * Supports EASY (random legal), MEDIUM (1-ply tactical claims & threat avoidance),
 * and HIGH (2-ply lookahead with opponent reply evaluation).
 * Never mutates the caller's SessionState and never touches multiplayer server state.
 */
public final class TriangleChainBotEngine {

    private static final int HIGH_TOP_CANDIDATES = 24;

    private final Random random;

    public TriangleChainBotEngine() {
        this(new Random());
    }

    public TriangleChainBotEngine(@NonNull Random random) {
        this.random = random;
    }

    public static final class BotMove {
        public final int startPegId;
        public final int endPegId;

        public BotMove(int startPegId, int endPegId) {
            this.startPegId = startPegId;
            this.endPegId = endPegId;
        }
    }

    @Nullable
    public BotMove chooseMove(
            @Nullable TriangleChainModels.SessionState session,
            @NonNull TriangleChainLocalEngine.BotDifficulty difficulty) {

        if (session == null || !"ACTIVE".equals(session.status)) {
            return null;
        }

        TriangleChainBoardConfig.Topology topology = TriangleChainBoardConfig.getTopology(session.boardSize);
        List<TriangleChainBoardConfig.Band> legalMoves =
                TriangleChainLocalEngine.getLegalMoves(topology, session.coveredEdges);
        if (legalMoves.isEmpty()) {
            return null;
        }

        switch (difficulty) {
            case EASY:
                return chooseEasyMove(legalMoves);
            case MEDIUM:
                return chooseMediumMove(topology, session, legalMoves);
            case HIGH:
                return chooseHighMove(topology, session, legalMoves);
            default:
                return chooseEasyMove(legalMoves);
        }
    }

    @NonNull
    private BotMove chooseEasyMove(@NonNull List<TriangleChainBoardConfig.Band> legalMoves) {
        TriangleChainBoardConfig.Band pick = legalMoves.get(random.nextInt(legalMoves.size()));
        return new BotMove(pick.startPegId, pick.endPegId);
    }

    @NonNull
    private BotMove chooseMediumMove(
            @NonNull TriangleChainBoardConfig.Topology topology,
            @NonNull TriangleChainModels.SessionState session,
            @NonNull List<TriangleChainBoardConfig.Band> legalMoves) {

        int botScore = getBotScore(session);
        int targetScore = session.targetScore > 0 ? session.targetScore : TriangleChainBoardConfig.TARGET_SCORE;

        TriangleChainBoardConfig.Band best = legalMoves.get(0);
        double bestScore = Double.NEGATIVE_INFINITY;

        for (TriangleChainBoardConfig.Band band : legalMoves) {
            MoveEval eval = evaluateOnePly(topology, session.coveredEdges, band);
            if (botScore + eval.claims >= targetScore) {
                return new BotMove(band.startPegId, band.endPegId);
            }
            double score = (eval.claims * 100.0)
                    - (eval.newTwoEdgeThreats * 18.0)
                    + (eval.centrality * 1.5)
                    + (random.nextDouble() * 1.8);
            if (score > bestScore) {
                bestScore = score;
                best = band;
            }
        }
        return new BotMove(best.startPegId, best.endPegId);
    }

    @NonNull
    private BotMove chooseHighMove(
            @NonNull TriangleChainBoardConfig.Topology topology,
            @NonNull TriangleChainModels.SessionState session,
            @NonNull List<TriangleChainBoardConfig.Band> legalMoves) {

        int botScore = getBotScore(session);
        int targetScore = session.targetScore > 0 ? session.targetScore : TriangleChainBoardConfig.TARGET_SCORE;

        List<ScoredCandidate> candidates = new ArrayList<>(legalMoves.size());
        for (TriangleChainBoardConfig.Band band : legalMoves) {
            MoveEval eval = evaluateOnePly(topology, session.coveredEdges, band);
            if (botScore + eval.claims >= targetScore) {
                return new BotMove(band.startPegId, band.endPegId);
            }
            double quickScore = (eval.claims * 120.0)
                    - (eval.newTwoEdgeThreats * 22.0)
                    + (eval.newOneEdgeChains * 3.5)
                    + (eval.centrality * 2.0);
            candidates.add(new ScoredCandidate(band, eval, quickScore));
        }

        Collections.sort(candidates, (a, b) -> Double.compare(b.quickScore, a.quickScore));
        int limit = Math.min(HIGH_TOP_CANDIDATES, candidates.size());

        TriangleChainBoardConfig.Band best = candidates.get(0).band;
        double bestTwoPly = Double.NEGATIVE_INFINITY;

        for (int i = 0; i < limit; i++) {
            ScoredCandidate cand = candidates.get(i);
            Set<Integer> afterBot = new HashSet<>(session.coveredEdges);
            for (int e : cand.band.edgeIds) afterBot.add(e);

            // Find opponent's strongest immediate reply
            int oppMaxClaims = 0;
            List<TriangleChainBoardConfig.Band> oppMoves =
                    TriangleChainLocalEngine.getLegalMoves(topology, afterBot);
            for (TriangleChainBoardConfig.Band oppBand : oppMoves) {
                int oppClaims = TriangleChainLocalEngine.countImmediateClaims(topology, afterBot, oppBand);
                if (oppClaims > oppMaxClaims) {
                    oppMaxClaims = oppClaims;
                    if (oppMaxClaims >= 3) break; // early cutoff on max realistic reply
                }
            }

            double twoPlyScore = (cand.eval.claims * 120.0)
                    - (oppMaxClaims * 95.0)
                    - (cand.eval.newTwoEdgeThreats * 16.0)
                    + (cand.eval.newOneEdgeChains * 3.5)
                    + (cand.eval.centrality * 2.0);

            if (twoPlyScore > bestTwoPly) {
                bestTwoPly = twoPlyScore;
                best = cand.band;
            }
        }

        return new BotMove(best.startPegId, best.endPegId);
    }

    private int getBotScore(@NonNull TriangleChainModels.SessionState session) {
        if (session.players.size() > 1) {
            return Math.max(0, session.players.get(1).score);
        }
        return 0;
    }

    @NonNull
    private MoveEval evaluateOnePly(
            @NonNull TriangleChainBoardConfig.Topology topology,
            @NonNull Set<Integer> coveredEdges,
            @NonNull TriangleChainBoardConfig.Band band) {

        Set<Integer> after = new HashSet<>(coveredEdges);
        for (int e : band.edgeIds) after.add(e);

        int claims = 0;
        int newTwoEdgeThreats = 0;
        int newOneEdgeChains = 0;

        for (TriangleChainBoardConfig.Triangle tri : topology.triangles) {
            int beforeCount = countTriEdges(coveredEdges, tri);
            if (beforeCount == 3) continue;
            int afterCount = countTriEdges(after, tri);
            if (afterCount == beforeCount) continue;

            if (afterCount == 3) {
                claims++;
            } else if (afterCount == 2 && beforeCount < 2) {
                newTwoEdgeThreats++;
            } else if (afterCount == 1 && beforeCount == 0) {
                newOneEdgeChains++;
            }
        }

        TriangleChainBoardConfig.Peg a = topology.pegs.get(band.startPegId);
        TriangleChainBoardConfig.Peg b = topology.pegs.get(band.endPegId);
        double midX = (a.x + b.x) * 0.5;
        double midY = (a.y + b.y) * 0.5;
        double distSq = midX * midX + midY * midY;
        double centrality = Math.max(0.0, 4.0 - Math.sqrt(distSq));

        return new MoveEval(claims, newTwoEdgeThreats, newOneEdgeChains, centrality);
    }

    private static int countTriEdges(
            @NonNull Set<Integer> coveredEdges,
            @NonNull TriangleChainBoardConfig.Triangle tri) {
        int c = 0;
        if (coveredEdges.contains(tri.e0)) c++;
        if (coveredEdges.contains(tri.e1)) c++;
        if (coveredEdges.contains(tri.e2)) c++;
        return c;
    }

    private static final class MoveEval {
        final int claims;
        final int newTwoEdgeThreats;
        final int newOneEdgeChains;
        final double centrality;

        MoveEval(int claims, int newTwoEdgeThreats, int newOneEdgeChains, double centrality) {
            this.claims = claims;
            this.newTwoEdgeThreats = newTwoEdgeThreats;
            this.newOneEdgeChains = newOneEdgeChains;
            this.centrality = centrality;
        }
    }

    private static final class ScoredCandidate {
        final TriangleChainBoardConfig.Band band;
        final MoveEval eval;
        final double quickScore;

        ScoredCandidate(TriangleChainBoardConfig.Band band, MoveEval eval, double quickScore) {
            this.band = band;
            this.eval = eval;
            this.quickScore = quickScore;
        }
    }
}

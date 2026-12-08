package com.zez.app.games.trianglechain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.HashSet;
import java.util.Set;

/**
 * Pure-Java authoritative state-diff engine for Triangle Chain UI animations,
 * combo detection (+1 pop, +2 DUO, +3 TRIO, win TRIANGO), and live rank calculation.
 * Never mutates game state or awards points optimistically.
 */
public final class TriangleChainFeedbackEngine {

    public enum FeedbackEvent {
        NONE,
        BASELINE_SYNC,
        BAND_PLACED,
        CLAIM_SINGLE,
        COMBO_DUO,
        COMBO_TRIO,
        CLAIM_MULTI_SILENT,
        WIN_TRIANGO,
        DRAW,
        RESIGNED
    }

    public static final class EvaluationResult {
        public final FeedbackEvent event;
        public final int scoringPlayerIndex;
        public final int deltaTriangles;
        public final Set<Integer> newlyClaimedTriangleIds;
        public final boolean isNewBandPlaced;

        EvaluationResult(FeedbackEvent event,
                         int scoringPlayerIndex,
                         int deltaTriangles,
                         Set<Integer> newlyClaimedTriangleIds,
                         boolean isNewBandPlaced) {
            this.event = event;
            this.scoringPlayerIndex = scoringPlayerIndex;
            this.deltaTriangles = deltaTriangles;
            this.newlyClaimedTriangleIds = newlyClaimedTriangleIds;
            this.isNewBandPlaced = isNewBandPlaced;
        }
    }

    private String activeSessionId = "";
    private int lastProcessedVersion = 0;
    private int lastP0Score = 0;
    private int lastP1Score = 0;
    private int lastBandCount = 0;
    private final Set<Integer> lastClaimedTriangleIds = new HashSet<>();
    private boolean hasBaseline = false;
    private boolean hasHandledFinish = false;

    public synchronized void resetForNewSession(@Nullable String sessionId) {
        activeSessionId = sessionId != null ? sessionId : "";
        lastProcessedVersion = 0;
        lastP0Score = 0;
        lastP1Score = 0;
        lastBandCount = 0;
        lastClaimedTriangleIds.clear();
        hasBaseline = false;
        hasHandledFinish = false;
    }

    @NonNull
    public synchronized EvaluationResult evaluateSnapshot(@Nullable TriangleChainModels.SessionState session) {
        if (session == null) {
            return new EvaluationResult(FeedbackEvent.NONE, -1, 0, new HashSet<>(), false);
        }

        String incomingId = session.id != null ? session.id : "";
        if (!incomingId.equals(activeSessionId)) {
            resetForNewSession(incomingId);
        }

        // Reject stale or duplicate state versions
        if (hasBaseline && session.stateVersion <= lastProcessedVersion) {
            return new EvaluationResult(FeedbackEvent.NONE, -1, 0, new HashSet<>(), false);
        }

        int p0Score = session.players.size() > 0 ? Math.max(0, session.players.get(0).score) : 0;
        int p1Score = session.players.size() > 1 ? Math.max(0, session.players.get(1).score) : 0;
        int bandCount = session.placedBands.size();

        Set<Integer> newlyClaimed = new HashSet<>();
        for (Integer triId : session.triangleOwners.keySet()) {
            if (!lastClaimedTriangleIds.contains(triId)) {
                newlyClaimed.add(triId);
            }
        }

        // First snapshot on join/reconnect: establish baseline silently without replaying old combos
        if (!hasBaseline) {
            hasBaseline = true;
            lastProcessedVersion = session.stateVersion;
            lastP0Score = p0Score;
            lastP1Score = p1Score;
            lastBandCount = bandCount;
            lastClaimedTriangleIds.clear();
            lastClaimedTriangleIds.addAll(session.triangleOwners.keySet());
            if (!"ACTIVE".equals(session.status)) {
                hasHandledFinish = true;
            }
            return new EvaluationResult(FeedbackEvent.BASELINE_SYNC, -1, 0, new HashSet<>(), false);
        }

        int d0 = Math.max(0, p0Score - lastP0Score);
        int d1 = Math.max(0, p1Score - lastP1Score);
        int scoringIdx = d0 >= d1 ? (d0 > 0 ? 0 : -1) : 1;
        int delta = Math.max(d0, d1);
        boolean newBand = bandCount > lastBandCount;

        // Update tracked authoritative baseline
        lastProcessedVersion = session.stateVersion;
        lastP0Score = p0Score;
        lastP1Score = p1Score;
        lastBandCount = bandCount;
        lastClaimedTriangleIds.clear();
        lastClaimedTriangleIds.addAll(session.triangleOwners.keySet());

        if (!"ACTIVE".equals(session.status)) {
            if (hasHandledFinish) {
                return new EvaluationResult(FeedbackEvent.NONE, -1, 0, newlyClaimed, newBand);
            }
            hasHandledFinish = true;
            if (session.isDraw) {
                return new EvaluationResult(FeedbackEvent.DRAW, -1, 0, newlyClaimed, newBand);
            }
            if ("ABANDONED".equals(session.status)) {
                return new EvaluationResult(FeedbackEvent.RESIGNED, scoringIdx, delta, newlyClaimed, newBand);
            }
            return new EvaluationResult(FeedbackEvent.WIN_TRIANGO, scoringIdx, delta, newlyClaimed, newBand);
        }

        if (delta == 1) {
            return new EvaluationResult(FeedbackEvent.CLAIM_SINGLE, scoringIdx, 1, newlyClaimed, newBand);
        } else if (delta == 2) {
            return new EvaluationResult(FeedbackEvent.COMBO_DUO, scoringIdx, 2, newlyClaimed, newBand);
        } else if (delta == 3) {
            return new EvaluationResult(FeedbackEvent.COMBO_TRIO, scoringIdx, 3, newlyClaimed, newBand);
        } else if (delta >= 4) {
            return new EvaluationResult(FeedbackEvent.CLAIM_MULTI_SILENT, scoringIdx, delta, newlyClaimed, newBand);
        } else if (newBand) {
            return new EvaluationResult(FeedbackEvent.BAND_PLACED, -1, 0, newlyClaimed, true);
        }

        return new EvaluationResult(FeedbackEvent.NONE, -1, 0, new HashSet<>(), false);
    }

    /**
     * Computes 1-based live ranks [p1Rank, p2Rank]. Tied scores share rank #1.
     */
    @NonNull
    public static int[] computeRanks(int p1Score, int p2Score) {
        if (p1Score > p2Score) return new int[]{1, 2};
        if (p2Score > p1Score) return new int[]{2, 1};
        return new int[]{1, 1};
    }

    public synchronized int getLastProcessedVersion() {
        return lastProcessedVersion;
    }

    public synchronized boolean hasHandledFinish() {
        return hasHandledFinish;
    }
}

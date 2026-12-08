package com.zez.app.games.trianglechain;

import org.junit.Test;

import static org.junit.Assert.*;

public class TriangleChainFeedbackEngineTest {

    private TriangleChainModels.SessionState makeSession(String id, int version, String status,
                                                         int p0Score, int p1Score, int bandCount,
                                                         int triCount, String winnerId, boolean isDraw) {
        TriangleChainModels.SessionState s = new TriangleChainModels.SessionState();
        s.id = id;
        s.stateVersion = version;
        s.status = status;
        s.winnerId = winnerId;
        s.isDraw = isDraw;

        TriangleChainModels.PlayerState p0 = new TriangleChainModels.PlayerState();
        p0.userId = "u1";
        p0.name = "A";
        p0.score = p0Score;
        TriangleChainModels.PlayerState p1 = new TriangleChainModels.PlayerState();
        p1.userId = "u2";
        p1.name = "B";
        p1.score = p1Score;
        s.players.add(p0);
        s.players.add(p1);

        for (int i = 0; i < bandCount; i++) {
            s.placedBands.add(new TriangleChainModels.PlacedBand());
        }
        for (int i = 0; i < triCount; i++) {
            s.triangleOwners.put(i, i % 2);
        }
        return s;
    }

    @Test
    public void baselineReconnect_doesNotReplayCombosOrFinish() {
        TriangleChainFeedbackEngine engine = new TriangleChainFeedbackEngine();
        TriangleChainModels.SessionState reconnect = makeSession("g1", 5, "ACTIVE", 3, 2, 4, 5, null, false);
        TriangleChainFeedbackEngine.EvaluationResult res = engine.evaluateSnapshot(reconnect);
        assertEquals(TriangleChainFeedbackEngine.FeedbackEvent.BASELINE_SYNC, res.event);
        assertEquals(5, engine.getLastProcessedVersion());
    }

    @Test
    public void comboThresholds_detectSingleDuoTrioAndSilentFourPlus() {
        TriangleChainFeedbackEngine engine = new TriangleChainFeedbackEngine();
        engine.evaluateSnapshot(makeSession("g1", 1, "ACTIVE", 0, 0, 0, 0, null, false));

        // +1 -> CLAIM_SINGLE
        TriangleChainFeedbackEngine.EvaluationResult r1 =
                engine.evaluateSnapshot(makeSession("g1", 2, "ACTIVE", 1, 0, 1, 1, null, false));
        assertEquals(TriangleChainFeedbackEngine.FeedbackEvent.CLAIM_SINGLE, r1.event);
        assertEquals(1, r1.newlyClaimedTriangleIds.size());

        // Duplicate version -> NONE
        TriangleChainFeedbackEngine.EvaluationResult rDup =
                engine.evaluateSnapshot(makeSession("g1", 2, "ACTIVE", 1, 0, 1, 1, null, false));
        assertEquals(TriangleChainFeedbackEngine.FeedbackEvent.NONE, rDup.event);

        // +2 -> COMBO_DUO
        TriangleChainFeedbackEngine.EvaluationResult r2 =
                engine.evaluateSnapshot(makeSession("g1", 3, "ACTIVE", 1, 2, 2, 3, null, false));
        assertEquals(TriangleChainFeedbackEngine.FeedbackEvent.COMBO_DUO, r2.event);
        assertEquals(1, r2.scoringPlayerIndex);

        // +3 -> COMBO_TRIO
        TriangleChainFeedbackEngine.EvaluationResult r3 =
                engine.evaluateSnapshot(makeSession("g1", 4, "ACTIVE", 4, 2, 3, 6, null, false));
        assertEquals(TriangleChainFeedbackEngine.FeedbackEvent.COMBO_TRIO, r3.event);
        assertEquals(0, r3.scoringPlayerIndex);

        // +4 -> CLAIM_MULTI_SILENT (no invented voice combo)
        TriangleChainFeedbackEngine.EvaluationResult r4 =
                engine.evaluateSnapshot(makeSession("g1", 5, "ACTIVE", 4, 6, 4, 10, null, false));
        assertEquals(TriangleChainFeedbackEngine.FeedbackEvent.CLAIM_MULTI_SILENT, r4.event);
    }

    @Test
    public void winAndDraw_emitOnceAndResetOnRematch() {
        TriangleChainFeedbackEngine engine = new TriangleChainFeedbackEngine();
        engine.evaluateSnapshot(makeSession("g1", 1, "ACTIVE", 20, 14, 10, 34, null, false));

        TriangleChainFeedbackEngine.EvaluationResult win =
                engine.evaluateSnapshot(makeSession("g1", 2, "FINISHED", 21, 14, 11, 35, "u1", false));
        assertEquals(TriangleChainFeedbackEngine.FeedbackEvent.WIN_TRIANGO, win.event);
        assertTrue(engine.hasHandledFinish());

        // Repeated finish event does not duplicate
        TriangleChainFeedbackEngine.EvaluationResult winDup =
                engine.evaluateSnapshot(makeSession("g1", 3, "FINISHED", 21, 14, 11, 35, "u1", false));
        assertEquals(TriangleChainFeedbackEngine.FeedbackEvent.NONE, winDup.event);

        // Rematch resets state cleanly
        engine.resetForNewSession("g2");
        assertFalse(engine.hasHandledFinish());
        TriangleChainFeedbackEngine.EvaluationResult drawBase =
                engine.evaluateSnapshot(makeSession("g2", 1, "ACTIVE", 0, 0, 0, 0, null, false));
        assertEquals(TriangleChainFeedbackEngine.FeedbackEvent.BASELINE_SYNC, drawBase.event);
        TriangleChainFeedbackEngine.EvaluationResult draw =
                engine.evaluateSnapshot(makeSession("g2", 2, "FINISHED", 10, 10, 8, 20, null, true));
        assertEquals(TriangleChainFeedbackEngine.FeedbackEvent.DRAW, draw.event);
    }

    @Test
    public void computeRanks_handlesLeadsAndTies() {
        assertArrayEquals(new int[]{1, 2}, TriangleChainFeedbackEngine.computeRanks(5, 3));
        assertArrayEquals(new int[]{2, 1}, TriangleChainFeedbackEngine.computeRanks(3, 7));
        assertArrayEquals(new int[]{1, 1}, TriangleChainFeedbackEngine.computeRanks(4, 4));
    }

    @Test
    public void abandonedResignation_emitsResignedOnceNotTriango() {
        TriangleChainFeedbackEngine engine = new TriangleChainFeedbackEngine();
        engine.evaluateSnapshot(makeSession("g1", 1, "ACTIVE", 4, 2, 5, 6, null, false));

        TriangleChainFeedbackEngine.EvaluationResult resigned =
                engine.evaluateSnapshot(makeSession("g1", 2, "ABANDONED", 4, 2, 5, 6, "u1", false));
        assertEquals(TriangleChainFeedbackEngine.FeedbackEvent.RESIGNED, resigned.event);
        assertTrue(engine.hasHandledFinish());

        TriangleChainFeedbackEngine.EvaluationResult dup =
                engine.evaluateSnapshot(makeSession("g1", 3, "ABANDONED", 4, 2, 5, 6, "u1", false));
        assertEquals(TriangleChainFeedbackEngine.FeedbackEvent.NONE, dup.event);
    }
}

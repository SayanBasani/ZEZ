package com.zez.app.games.trianglechain;

import org.junit.Test;

import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TriangleChainBotEngineTest {

    @Test
    public void allDifficultiesChooseOnlyLegalMovesOnBothBoardSizes() {
        String[] sizes = {
                TriangleChainBoardConfig.BOARD_COMPACT_37,
                TriangleChainBoardConfig.BOARD_STANDARD_61
        };
        TriangleChainLocalEngine.BotDifficulty[] diffs = TriangleChainLocalEngine.BotDifficulty.values();

        for (String size : sizes) {
            TriangleChainBoardConfig.Topology topo = TriangleChainBoardConfig.getTopology(size);
            for (TriangleChainLocalEngine.BotDifficulty diff : diffs) {
                TriangleChainBotEngine bot = new TriangleChainBotEngine(new Random(42L));
                TriangleChainModels.SessionState session = TriangleChainLocalEngine.createBotSession(
                        "user_1", "You", diff, size);
                // Human makes first move
                List<TriangleChainBoardConfig.Band> legal =
                        TriangleChainLocalEngine.getLegalMoves(topo, session.coveredEdges);
                TriangleChainBoardConfig.Band first = legal.get(0);
                session = TriangleChainLocalEngine.applyMove(session, "user_1", first.startPegId, first.endPegId);
                assertNotNull(session);

                TriangleChainBotEngine.BotMove move = bot.chooseMove(session, diff);
                assertNotNull("Bot move should not be null for " + size + "/" + diff, move);
                assertTrue("Bot move must be legal for " + size + "/" + diff,
                        TriangleChainLocalEngine.isLegalMove(topo, session.coveredEdges, move.startPegId, move.endPegId));
            }
        }
    }

    @Test
    public void botNeverSelectsOccupiedMoveAndHandlesFullBoard() {
        TriangleChainBotEngine bot = new TriangleChainBotEngine(new Random(7L));
        TriangleChainModels.SessionState session = TriangleChainLocalEngine.createBotSession(
                "user_1", "You", TriangleChainLocalEngine.BotDifficulty.HIGH, TriangleChainBoardConfig.BOARD_COMPACT_37);
        TriangleChainBoardConfig.Topology topo = TriangleChainBoardConfig.getTopology(session.boardSize);

        // Cover all edges on the board
        for (TriangleChainBoardConfig.Edge e : topo.edges) {
            session.coveredEdges.add(e.id);
        }
        assertNull(bot.chooseMove(session, TriangleChainLocalEngine.BotDifficulty.EASY));
        assertNull(bot.chooseMove(session, TriangleChainLocalEngine.BotDifficulty.MEDIUM));
        assertNull(bot.chooseMove(session, TriangleChainLocalEngine.BotDifficulty.HIGH));
    }

    @Test
    public void botRespectsGameOverCondition() {
        TriangleChainBotEngine bot = new TriangleChainBotEngine(new Random(99L));
        TriangleChainModels.SessionState session = TriangleChainLocalEngine.createBotSession(
                "user_1", "You", TriangleChainLocalEngine.BotDifficulty.MEDIUM, TriangleChainBoardConfig.BOARD_STANDARD_61);
        session.status = "FINISHED";
        session.winnerId = "user_1";

        assertNull(bot.chooseMove(session, TriangleChainLocalEngine.BotDifficulty.EASY));
        assertNull(bot.chooseMove(session, TriangleChainLocalEngine.BotDifficulty.MEDIUM));
        assertNull(bot.chooseMove(session, TriangleChainLocalEngine.BotDifficulty.HIGH));
    }

    @Test
    public void mediumAndHighCaptureImmediateMultiClaimThatEasyCanMiss() {
        TriangleChainBoardConfig.Topology topo =
                TriangleChainBoardConfig.getTopology(TriangleChainBoardConfig.BOARD_COMPACT_37);
        TriangleChainModels.SessionState session = TriangleChainLocalEngine.createBotSession(
                "user_1", "You", TriangleChainLocalEngine.BotDifficulty.MEDIUM, TriangleChainBoardConfig.BOARD_COMPACT_37);
        session.currentTurnIndex = 1;
        session.currentTurnPlayerId = TriangleChainLocalEngine.BOT_USER_ID;

        // Find a band that completes >= 2 triangles when its missing edge(s) are placed
        TriangleChainBoardConfig.Band targetBand = null;
        for (TriangleChainBoardConfig.Band b : topo.validBands.values()) {
            // Pre-cover all edges of adjacent triangles except edges in b
            for (TriangleChainBoardConfig.Triangle t : topo.triangles) {
                if (t.e0 == b.edgeIds[0] || t.e1 == b.edgeIds[0] || t.e2 == b.edgeIds[0]) {
                    session.coveredEdges.add(t.e0);
                    session.coveredEdges.add(t.e1);
                    session.coveredEdges.add(t.e2);
                }
            }
            for (int e : b.edgeIds) session.coveredEdges.remove(e);
            if (TriangleChainLocalEngine.countImmediateClaims(topo, session.coveredEdges, b) >= 2) {
                targetBand = b;
                break;
            }
            session.coveredEdges.clear();
        }
        assertNotNull("Expected a band capable of >=2 simultaneous claims", targetBand);

        TriangleChainBotEngine mediumBot = new TriangleChainBotEngine(new Random(1L));
        TriangleChainBotEngine highBot = new TriangleChainBotEngine(new Random(1L));

        TriangleChainBotEngine.BotMove medMove =
                mediumBot.chooseMove(session, TriangleChainLocalEngine.BotDifficulty.MEDIUM);
        TriangleChainBotEngine.BotMove highMove =
                highBot.chooseMove(session, TriangleChainLocalEngine.BotDifficulty.HIGH);

        assertNotNull(medMove);
        assertNotNull(highMove);

        TriangleChainBoardConfig.Band medBand = topo.findBand(medMove.startPegId, medMove.endPegId);
        TriangleChainBoardConfig.Band highBand = topo.findBand(highMove.startPegId, highMove.endPegId);
        assertNotNull(medBand);
        assertNotNull(highBand);

        assertTrue("Medium bot should take >= 2 claim",
                TriangleChainLocalEngine.countImmediateClaims(topo, session.coveredEdges, medBand) >= 2);
        assertTrue("High bot should take >= 2 claim",
                TriangleChainLocalEngine.countImmediateClaims(topo, session.coveredEdges, highBand) >= 2);
    }

    @Test
    public void easyAndMediumSelectDifferentStrategiesOnBoard() {
        TriangleChainBotEngine easyBot = new TriangleChainBotEngine(new Random(123L));
        TriangleChainBotEngine mediumBot = new TriangleChainBotEngine(new Random(123L));

        TriangleChainModels.SessionState session = TriangleChainLocalEngine.createBotSession(
                "user_1", "You", TriangleChainLocalEngine.BotDifficulty.MEDIUM, TriangleChainBoardConfig.BOARD_COMPACT_37);
        session.currentTurnIndex = 1;
        session.currentTurnPlayerId = TriangleChainLocalEngine.BOT_USER_ID;

        TriangleChainBoardConfig.Topology topo = TriangleChainBoardConfig.getTopology(session.boardSize);
        // Create an immediate +1 claim opportunity
        TriangleChainBoardConfig.Triangle tri = topo.triangles.get(0);
        session.coveredEdges.add(tri.e0);
        session.coveredEdges.add(tri.e1);

        TriangleChainBotEngine.BotMove easyMove =
                easyBot.chooseMove(session, TriangleChainLocalEngine.BotDifficulty.EASY);
        TriangleChainBotEngine.BotMove medMove =
                mediumBot.chooseMove(session, TriangleChainLocalEngine.BotDifficulty.MEDIUM);

        assertNotNull(easyMove);
        assertNotNull(medMove);

        TriangleChainBoardConfig.Band medBand = topo.findBand(medMove.startPegId, medMove.endPegId);
        assertNotNull(medBand);
        assertEquals(1, TriangleChainLocalEngine.countImmediateClaims(topo, session.coveredEdges, medBand));
    }
}

package com.zez.app.games.trianglechain;

import org.junit.Test;

import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TriangleChainLocalEngineTest {

    @Test
    public void startBotMatchOnBothBoardSizesUsesLocalSession() {
        for (String size : new String[]{
                TriangleChainBoardConfig.BOARD_COMPACT_37,
                TriangleChainBoardConfig.BOARD_STANDARD_61
        }) {
            TriangleChainModels.SessionState session = TriangleChainLocalEngine.createBotSession(
                    "u1", "Sayan", TriangleChainLocalEngine.BotDifficulty.HIGH, size);
            assertTrue(session.id.startsWith("local_bot_"));
            assertNull(session.invitationId);
            assertEquals(size, session.boardSize);
            assertEquals(TriangleChainBoardConfig.TARGET_SCORE, session.targetScore);
            assertEquals("ACTIVE", session.status);
            assertEquals("u1", session.currentTurnPlayerId);
            assertEquals(2, session.players.size());
            assertEquals("AI Bot (High)", session.players.get(1).name);
        }
    }

    @Test
    public void humanMoveFollowedByBotResponseUpdatesBoardAndAlternatesTurn() {
        TriangleChainModels.SessionState session = TriangleChainLocalEngine.createBotSession(
                "u1", "You", TriangleChainLocalEngine.BotDifficulty.MEDIUM, TriangleChainBoardConfig.BOARD_COMPACT_37);
        TriangleChainBoardConfig.Topology topo = TriangleChainBoardConfig.getTopology(session.boardSize);
        List<TriangleChainBoardConfig.Band> legal =
                TriangleChainLocalEngine.getLegalMoves(topo, session.coveredEdges);

        TriangleChainBoardConfig.Band humanBand = legal.get(0);
        TriangleChainModels.SessionState afterHuman = TriangleChainLocalEngine.applyMove(
                session, "u1", humanBand.startPegId, humanBand.endPegId);
        assertNotNull(afterHuman);
        assertEquals(2, afterHuman.stateVersion);
        assertEquals(1, afterHuman.placedBands.size());
        assertEquals(TriangleChainLocalEngine.BOT_USER_ID, afterHuman.currentTurnPlayerId);

        // Human cannot move out of turn
        assertNull(TriangleChainLocalEngine.applyMove(
                afterHuman, "u1", legal.get(1).startPegId, legal.get(1).endPegId));

        TriangleChainBotEngine bot = new TriangleChainBotEngine(new Random(5L));
        TriangleChainBotEngine.BotMove botMove = bot.chooseMove(
                afterHuman, TriangleChainLocalEngine.BotDifficulty.MEDIUM);
        assertNotNull(botMove);

        TriangleChainModels.SessionState afterBot = TriangleChainLocalEngine.applyMove(
                afterHuman, TriangleChainLocalEngine.BOT_USER_ID, botMove.startPegId, botMove.endPegId);
        assertNotNull(afterBot);
        assertEquals(3, afterBot.stateVersion);
        assertEquals(2, afterBot.placedBands.size());
        assertEquals("u1", afterBot.currentTurnPlayerId);
    }

    @Test
    public void replayCreatesFreshSessionAndResignBlocksFurtherMoves() {
        TriangleChainModels.SessionState s1 = TriangleChainLocalEngine.createBotSession(
                "u1", "You", TriangleChainLocalEngine.BotDifficulty.HIGH, TriangleChainBoardConfig.BOARD_STANDARD_61);
        TriangleChainModels.SessionState resigned = TriangleChainLocalEngine.resignLocalMatch(s1, "u1");
        assertEquals("ABANDONED", resigned.status);
        assertEquals(TriangleChainLocalEngine.BOT_USER_ID, resigned.winnerId);

        TriangleChainBoardConfig.Topology topo = TriangleChainBoardConfig.getTopology(resigned.boardSize);
        TriangleChainBoardConfig.Band any = topo.validBands.values().iterator().next();
        assertNull("Moves must be blocked after match ends",
                TriangleChainLocalEngine.applyMove(resigned, TriangleChainLocalEngine.BOT_USER_ID, any.startPegId, any.endPegId));

        // Replay preserves difficulty & board size
        TriangleChainModels.SessionState replay = TriangleChainLocalEngine.createBotSession(
                "u1", "You", TriangleChainLocalEngine.BotDifficulty.HIGH, resigned.boardSize);
        assertFalse(replay.id.equals(resigned.id));
        assertEquals("ACTIVE", replay.status);
        assertEquals(0, replay.placedBands.size());
        assertEquals(1, replay.stateVersion);
    }
}

package com.zez.app.games.tictactoe;

import com.zez.app.games.trianglechain.TriangleChainLocalEngine;
import com.zez.app.util.ChatApiClient;

import org.junit.Test;

import static org.junit.Assert.*;

public class TicTacToeLocalEngineTest {

    @Test
    public void legalMovesAndOccupiedRejectionWork() {
        ChatApiClient.GameState s = TicTacToeLocalEngine.createBotSession(
                "u1", "You", TriangleChainLocalEngine.BotDifficulty.MEDIUM, 1, 0, 0, 0);
        assertEquals("playing", s.status);
        assertEquals("u1", s.currentTurn);

        ChatApiClient.GameState s1 = TicTacToeLocalEngine.applyMove(s, "u1", 4);
        assertNotNull(s1);
        assertEquals("X", s1.board[4]);
        assertEquals(TicTacToeLocalEngine.BOT_USER_ID, s1.currentTurn);

        // Wrong turn or occupied cell rejected
        assertNull(TicTacToeLocalEngine.applyMove(s1, "u1", 0));
        assertNull(TicTacToeLocalEngine.applyMove(s1, TicTacToeLocalEngine.BOT_USER_ID, 4));
    }

    @Test
    public void winDrawAndReplayResetStateCleanly() {
        ChatApiClient.GameState s = TicTacToeLocalEngine.createBotSession(
                "u1", "You", TriangleChainLocalEngine.BotDifficulty.EASY, 1, 0, 0, 0);
        s = TicTacToeLocalEngine.applyMove(s, "u1", 0);
        s = TicTacToeLocalEngine.applyMove(s, TicTacToeLocalEngine.BOT_USER_ID, 3);
        s = TicTacToeLocalEngine.applyMove(s, "u1", 1);
        s = TicTacToeLocalEngine.applyMove(s, TicTacToeLocalEngine.BOT_USER_ID, 4);
        s = TicTacToeLocalEngine.applyMove(s, "u1", 2); // X wins top row
        assertNotNull(s);
        assertEquals("won", s.status);
        assertEquals("u1", s.winnerId);
        assertArrayEquals(new int[]{0, 1, 2}, s.winningLine);
        assertEquals(1, s.hostScore);

        // No moves accepted after win
        assertNull(TicTacToeLocalEngine.applyMove(s, TicTacToeLocalEngine.BOT_USER_ID, 5));

        // Replay starts Round 2 with empty board, preserved score, and alternating starter (Bot)
        ChatApiClient.GameState r2 = TicTacToeLocalEngine.createBotSession(
                "u1", "You", TriangleChainLocalEngine.BotDifficulty.EASY, 2, s.hostScore, s.guestScore, s.drawsCount);
        assertEquals("playing", r2.status);
        assertEquals(2, r2.roundNumber);
        assertEquals(1, r2.hostScore);
        assertEquals(TicTacToeLocalEngine.BOT_USER_ID, r2.currentTurn);
        assertNull(r2.winningLine);
        for (String cell : r2.board) {
            assertEquals("", cell);
        }

        // Round 3 alternates back to Human starter
        ChatApiClient.GameState r3 = TicTacToeLocalEngine.createBotSession(
                "u1", "You", TriangleChainLocalEngine.BotDifficulty.EASY, 3, s.hostScore, s.guestScore, s.drawsCount);
        assertEquals("u1", r3.currentTurn);
    }

    @Test
    public void drawDetection_setsDrawStatusAndIncrementsDrawsCount() {
        ChatApiClient.GameState s = TicTacToeLocalEngine.createBotSession(
                "u1", "You", TriangleChainLocalEngine.BotDifficulty.HIGH, 1, 0, 0, 0);
        // X:0, O:4, X:8, O:1, X:7, O:6, X:2, O:5, X:3 -> Draw
        int[] seq = {0, 4, 8, 1, 7, 6, 2, 5, 3};
        for (int i = 0; i < seq.length; i++) {
            String pid = (i % 2 == 0) ? "u1" : TicTacToeLocalEngine.BOT_USER_ID;
            s = TicTacToeLocalEngine.applyMove(s, pid, seq[i]);
        }
        assertNotNull(s);
        assertEquals("draw", s.status);
        assertNull(s.winnerId);
        assertNull(s.winningLine);
        assertEquals(1, s.drawsCount);
    }
}

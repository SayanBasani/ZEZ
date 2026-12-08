package com.zez.app.games.tictactoe;

import com.zez.app.games.trianglechain.TriangleChainLocalEngine;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.*;

public class TicTacToeBotEngineTest {

    @Test
    public void easy_returnsLegalMoveAndNeverOverwrites() {
        TicTacToeBotEngine bot = new TicTacToeBotEngine(new Random(42L));
        String[] board = {"X", "", "O", "", "X", "", "", "", ""};
        int move = bot.chooseMove(board, "O", "X", TriangleChainLocalEngine.BotDifficulty.EASY);
        assertTrue(move >= 0 && move < 9);
        assertEquals("", board[move]);
    }

    @Test
    public void medium_takesImmediateWinAndBlocksImmediateThreat() {
        TicTacToeBotEngine bot = new TicTacToeBotEngine(new Random(7L));
        // Immediate win for O at index 5
        String[] winBoard = {"X", "X", "", "O", "O", "", "X", "", ""};
        assertEquals(5, bot.chooseMove(winBoard, "O", "X", TriangleChainLocalEngine.BotDifficulty.MEDIUM));

        // Immediate block against X at index 2
        String[] blockBoard = {"X", "X", "", "", "O", "", "", "", ""};
        assertEquals(2, bot.chooseMove(blockBoard, "O", "X", TriangleChainLocalEngine.BotDifficulty.MEDIUM));
    }

    @Test
    public void terminalAndFullBoards_returnNoMove() {
        TicTacToeBotEngine bot = new TicTacToeBotEngine(new Random(1L));
        String[] wonBoard = {"X", "X", "X", "O", "O", "", "", "", ""};
        String[] fullDraw = {"X", "O", "X", "X", "O", "O", "O", "X", "X"};
        for (TriangleChainLocalEngine.BotDifficulty d : TriangleChainLocalEngine.BotDifficulty.values()) {
            assertEquals(-1, bot.chooseMove(wonBoard, "O", "X", d));
            assertEquals(-1, bot.chooseMove(fullDraw, "O", "X", d));
        }
    }

    @Test
    public void hardMinimax_neverLosesAcrossAllReachableHumanLines() {
        TicTacToeBotEngine bot = new TicTacToeBotEngine(new Random(0L));
        String[] empty = {"", "", "", "", "", "", "", "", ""};
        // Exhaustively test every possible human X move sequence against Hard O
        verifyHardNeverLoses(bot, empty, true);
    }

    private void verifyHardNeverLoses(TicTacToeBotEngine bot, String[] board, boolean humanTurn) {
        assertNull("Hard Bot must never lose!", TicTacToeLocalEngine.findWinningLine(board, "X"));
        if (TicTacToeLocalEngine.findWinningLine(board, "O") != null
                || TicTacToeLocalEngine.isBoardFull(board)) {
            return;
        }
        if (humanTurn) {
            for (int i = 0; i < 9; i++) {
                if (board[i].isEmpty()) {
                    board[i] = "X";
                    verifyHardNeverLoses(bot, board, false);
                    board[i] = "";
                }
            }
        } else {
            int botMove = bot.chooseMove(board, "O", "X", TriangleChainLocalEngine.BotDifficulty.HIGH);
            assertTrue(botMove >= 0 && botMove < 9 && board[botMove].isEmpty());
            board[botMove] = "O";
            verifyHardNeverLoses(bot, board, true);
            board[botMove] = "";
        }
    }
}

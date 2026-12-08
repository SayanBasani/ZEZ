package com.zez.app.games.tictactoe;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.zez.app.games.trianglechain.TriangleChainLocalEngine;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Pure-Java AI decision engine for Tic-Tac-Toe BOT mode.
 * Supports EASY (mostly random with occasional block),
 * MEDIUM (win/block + strategic center/corner mix),
 * and HIGH (full depth-aware Minimax; unbeatable from any legal state).
 */
public final class TicTacToeBotEngine {

    private static final int[] STRATEGIC_CELLS = {4, 0, 2, 6, 8};

    private final Random random;

    public TicTacToeBotEngine() {
        this(new Random());
    }

    public TicTacToeBotEngine(@NonNull Random random) {
        this.random = random;
    }

    public int chooseMove(
            @Nullable String[] board,
            @NonNull String botSymbol,
            @NonNull String humanSymbol,
            @NonNull TriangleChainLocalEngine.BotDifficulty difficulty) {

        if (board == null || board.length != 9) return -1;
        String[] safeBoard = sanitizeBoard(board);
        if (TicTacToeLocalEngine.isTerminal(safeBoard)) return -1;

        List<Integer> legal = getLegalCells(safeBoard);
        if (legal.isEmpty()) return -1;

        switch (difficulty) {
            case EASY:
                return chooseEasy(safeBoard, humanSymbol, legal);
            case MEDIUM:
                return chooseMedium(safeBoard, botSymbol, humanSymbol, legal);
            case HIGH:
                return chooseHardMinimax(safeBoard, botSymbol, humanSymbol, legal);
            default:
                return chooseEasy(safeBoard, humanSymbol, legal);
        }
    }

    private int chooseEasy(String[] board, String humanSymbol, List<Integer> legal) {
        // 25% chance to block an immediate opponent win; 75% random legal move
        if (random.nextDouble() < 0.25) {
            int block = findImmediateWinningCell(board, humanSymbol);
            if (block >= 0) return block;
        }
        return legal.get(random.nextInt(legal.size()));
    }

    private int chooseMedium(String[] board, String botSymbol, String humanSymbol, List<Integer> legal) {
        int win = findImmediateWinningCell(board, botSymbol);
        if (win >= 0) return win;

        int block = findImmediateWinningCell(board, humanSymbol);
        if (block >= 0) return block;

        if (random.nextDouble() < 0.70) {
            List<Integer> preferred = new ArrayList<>();
            for (int c : STRATEGIC_CELLS) {
                if (board[c].isEmpty()) preferred.add(c);
            }
            if (!preferred.isEmpty()) {
                return preferred.get(random.nextInt(preferred.size()));
            }
        }
        return legal.get(random.nextInt(legal.size()));
    }

    private int chooseHardMinimax(String[] board, String botSymbol, String humanSymbol, List<Integer> legal) {
        int bestScore = Integer.MIN_VALUE;
        int bestCell = legal.get(0);

        for (int cell : legal) {
            board[cell] = botSymbol;
            int score = minimax(board, 0, false, botSymbol, humanSymbol);
            board[cell] = "";
            if (score > bestScore) {
                bestScore = score;
                bestCell = cell;
            }
        }
        return bestCell;
    }

    private int minimax(String[] board, int depth, boolean isMaximizing, String botSymbol, String humanSymbol) {
        if (TicTacToeLocalEngine.findWinningLine(board, botSymbol) != null) {
            return 10 - depth;
        }
        if (TicTacToeLocalEngine.findWinningLine(board, humanSymbol) != null) {
            return depth - 10;
        }
        if (TicTacToeLocalEngine.isBoardFull(board)) {
            return 0;
        }

        if (isMaximizing) {
            int best = Integer.MIN_VALUE;
            for (int i = 0; i < 9; i++) {
                if (board[i].isEmpty()) {
                    board[i] = botSymbol;
                    best = Math.max(best, minimax(board, depth + 1, false, botSymbol, humanSymbol));
                    board[i] = "";
                }
            }
            return best;
        } else {
            int best = Integer.MAX_VALUE;
            for (int i = 0; i < 9; i++) {
                if (board[i].isEmpty()) {
                    board[i] = humanSymbol;
                    best = Math.min(best, minimax(board, depth + 1, true, botSymbol, humanSymbol));
                    board[i] = "";
                }
            }
            return best;
        }
    }

    public static int findImmediateWinningCell(@NonNull String[] board, @NonNull String symbol) {
        for (int i = 0; i < 9; i++) {
            if (board[i] == null || board[i].isEmpty()) {
                board[i] = symbol;
                boolean wins = TicTacToeLocalEngine.findWinningLine(board, symbol) != null;
                board[i] = "";
                if (wins) return i;
            }
        }
        return -1;
    }

    @NonNull
    public static List<Integer> getLegalCells(@NonNull String[] board) {
        List<Integer> legal = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            if (board[i] == null || board[i].isEmpty()) {
                legal.add(i);
            }
        }
        return legal;
    }

    @NonNull
    private static String[] sanitizeBoard(@NonNull String[] src) {
        String[] out = new String[9];
        for (int i = 0; i < 9; i++) {
            out[i] = src[i] != null ? src[i] : "";
        }
        return out;
    }
}

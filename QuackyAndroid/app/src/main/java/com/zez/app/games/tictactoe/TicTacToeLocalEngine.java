package com.zez.app.games.tictactoe;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.zez.app.games.trianglechain.TriangleChainLocalEngine;
import com.zez.app.util.ChatApiClient;

/**
 * Pure-Java authoritative rules engine for offline Tic-Tac-Toe BOT mode.
 * Reuses ChatApiClient.GameState without touching friend multiplayer APIs.
 */
public final class TicTacToeLocalEngine {

    public static final String BOT_USER_ID = "ttt_ai_bot";

    public static final int[][] WIN_LINES = {
            {0, 1, 2}, {3, 4, 5}, {6, 7, 8},
            {0, 3, 6}, {1, 4, 7}, {2, 5, 8},
            {0, 4, 8}, {2, 4, 6}
    };

    public enum GameMode {
        MULTIPLAYER,
        BOT
    }

    private TicTacToeLocalEngine() {}

    @NonNull
    public static ChatApiClient.GameState createBotSession(
            @NonNull String humanUserId,
            @NonNull String humanName,
            @NonNull TriangleChainLocalEngine.BotDifficulty difficulty,
            int roundNumber,
            int hostScore,
            int guestScore,
            int drawsCount) {

        ChatApiClient.GameState s = new ChatApiClient.GameState();
        s.id = "local_ttt_bot";
        s.hostId = humanUserId;
        s.hostName = (humanName != null && !humanName.trim().isEmpty()) ? humanName.trim() : "You";
        s.guestId = BOT_USER_ID;
        s.guestName = "AI Bot (" + difficulty.displayName + ")";
        s.guestJoined = true;
        s.status = "playing";
        s.roundNumber = Math.max(1, roundNumber);
        // Alternate who opens each round cleanly (odd rounds: Human X; even rounds: AI Bot O)
        s.currentTurn = (s.roundNumber % 2 == 0) ? BOT_USER_ID : humanUserId;
        s.hostScore = Math.max(0, hostScore);
        s.guestScore = Math.max(0, guestScore);
        s.drawsCount = Math.max(0, drawsCount);
        s.version = 1;
        s.board = new String[]{"", "", "", "", "", "", "", "", ""};
        s.winningLine = null;
        return s;
    }

    @Nullable
    public static ChatApiClient.GameState applyMove(
            @Nullable ChatApiClient.GameState current,
            @Nullable String playerId,
            int cellIndex) {

        if (current == null || playerId == null) return null;
        if (!"playing".equals(current.status)) return null;
        if (current.currentTurn == null || !current.currentTurn.equals(playerId)) return null;
        if (cellIndex < 0 || cellIndex >= 9) return null;
        if (current.board[cellIndex] != null && !current.board[cellIndex].isEmpty()) return null;

        ChatApiClient.GameState next = copyGameState(current);
        String symbol = playerId.equals(next.hostId) ? "X" : "O";
        next.board[cellIndex] = symbol;
        next.version = current.version + 1;

        int[] winLine = findWinningLine(next.board, symbol);
        if (winLine != null) {
            next.status = "won";
            next.winnerId = playerId;
            next.winningLine = winLine;
            if (playerId.equals(next.hostId)) {
                next.hostScore += 1;
            } else {
                next.guestScore += 1;
            }
        } else if (isBoardFull(next.board)) {
            next.status = "draw";
            next.winnerId = null;
            next.winningLine = null;
            next.drawsCount += 1;
        } else {
            next.currentTurn = playerId.equals(next.hostId) ? next.guestId : next.hostId;
        }

        return next;
    }

    @Nullable
    public static int[] findWinningLine(@NonNull String[] board, @NonNull String symbol) {
        if (board.length != 9) return null;
        for (int[] line : WIN_LINES) {
            if (symbol.equals(board[line[0]])
                    && symbol.equals(board[line[1]])
                    && symbol.equals(board[line[2]])) {
                return new int[]{line[0], line[1], line[2]};
            }
        }
        return null;
    }

    public static boolean isBoardFull(@NonNull String[] board) {
        if (board.length != 9) return false;
        for (int i = 0; i < 9; i++) {
            if (board[i] == null || board[i].isEmpty()) return false;
        }
        return true;
    }

    public static boolean isTerminal(@NonNull String[] board) {
        return findWinningLine(board, "X") != null
                || findWinningLine(board, "O") != null
                || isBoardFull(board);
    }

    @NonNull
    public static ChatApiClient.GameState copyGameState(@NonNull ChatApiClient.GameState src) {
        ChatApiClient.GameState copy = new ChatApiClient.GameState();
        copy.id = src.id;
        copy.conversationId = src.conversationId;
        copy.hostId = src.hostId;
        copy.guestId = src.guestId;
        copy.hostName = src.hostName;
        copy.guestName = src.guestName;
        copy.guestJoined = src.guestJoined;
        copy.status = src.status;
        copy.currentTurn = src.currentTurn;
        copy.winnerId = src.winnerId;
        copy.roundNumber = src.roundNumber;
        copy.hostScore = src.hostScore;
        copy.guestScore = src.guestScore;
        copy.drawsCount = src.drawsCount;
        copy.version = src.version;
        copy.board = new String[9];
        for (int i = 0; i < 9; i++) {
            copy.board[i] = src.board != null && i < src.board.length && src.board[i] != null
                    ? src.board[i] : "";
        }
        if (src.winningLine != null) {
            copy.winningLine = new int[src.winningLine.length];
            System.arraycopy(src.winningLine, 0, copy.winningLine, 0, src.winningLine.length);
        }
        return copy;
    }
}

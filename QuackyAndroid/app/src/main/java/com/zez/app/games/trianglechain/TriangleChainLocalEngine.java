package com.zez.app.games.trianglechain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Local authoritative rules engine for single-player Triangle Chain (BOT mode).
 * Reuses TriangleChainBoardConfig topologies and mirrors backend scoring & win rules
 * (TARGET_SCORE = 21) without touching multiplayer server state.
 */
public final class TriangleChainLocalEngine {

    public static final String BOT_USER_ID = "tc_ai_bot";

    private TriangleChainLocalEngine() {}

    public enum GameMode {
        MULTIPLAYER,
        BOT
    }

    public enum BotDifficulty {
        EASY("Easy"),
        MEDIUM("Medium"),
        HIGH("High");

        public final String displayName;

        BotDifficulty(String displayName) {
            this.displayName = displayName;
        }

        @NonNull
        public static BotDifficulty fromString(@Nullable String raw) {
            if (raw == null) return MEDIUM;
            for (BotDifficulty d : values()) {
                if (d.name().equalsIgnoreCase(raw.trim())) {
                    return d;
                }
            }
            return MEDIUM;
        }
    }

    @NonNull
    public static TriangleChainModels.SessionState createBotSession(
            @NonNull String humanUserId,
            @NonNull String humanName,
            @NonNull BotDifficulty difficulty,
            @Nullable String rawBoardSize) {

        String boardSize = TriangleChainBoardConfig.normalizeBoardSize(rawBoardSize);
        TriangleChainModels.SessionState state = new TriangleChainModels.SessionState();
        state.id = "local_bot_" + UUID.randomUUID().toString();
        state.boardSize = boardSize;
        state.targetScore = TriangleChainBoardConfig.TARGET_SCORE;
        state.status = "ACTIVE";
        state.currentTurnIndex = 0;
        state.currentTurnPlayerId = humanUserId;
        state.stateVersion = 1;

        TriangleChainModels.PlayerState p1 = new TriangleChainModels.PlayerState();
        p1.userId = humanUserId;
        p1.name = (humanName != null && !humanName.trim().isEmpty()) ? humanName.trim() : "You";
        p1.seatIndex = 0;
        p1.color = "CYAN";
        p1.score = 0;
        p1.connectedStatus = "ONLINE";

        TriangleChainModels.PlayerState p2 = new TriangleChainModels.PlayerState();
        p2.userId = BOT_USER_ID;
        p2.name = "AI Bot (" + difficulty.displayName + ")";
        p2.seatIndex = 1;
        p2.color = "CORAL";
        p2.score = 0;
        p2.connectedStatus = "BOT";

        state.players.add(p1);
        state.players.add(p2);
        return state;
    }

    @NonNull
    public static List<TriangleChainBoardConfig.Band> getLegalMoves(
            @NonNull TriangleChainBoardConfig.Topology topology,
            @NonNull Set<Integer> coveredEdges) {
        List<TriangleChainBoardConfig.Band> legal = new ArrayList<>();
        for (TriangleChainBoardConfig.Band band : topology.validBands.values()) {
            for (int edgeId : band.edgeIds) {
                if (!coveredEdges.contains(edgeId)) {
                    legal.add(band);
                    break;
                }
            }
        }
        return legal;
    }

    public static boolean isLegalMove(
            @NonNull TriangleChainBoardConfig.Topology topology,
            @NonNull Set<Integer> coveredEdges,
            int startPegId,
            int endPegId) {
        TriangleChainBoardConfig.Band band = topology.findBand(startPegId, endPegId);
        if (band == null) return false;
        for (int edgeId : band.edgeIds) {
            if (!coveredEdges.contains(edgeId)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Validates and applies a move to a copy of the given SessionState, returning the new
     * authoritative local snapshot, or null if the move is illegal or the game is not ACTIVE.
     */
    @Nullable
    public static TriangleChainModels.SessionState applyMove(
            @NonNull TriangleChainModels.SessionState current,
            @NonNull String playerId,
            int startPegId,
            int endPegId) {

        if (!"ACTIVE".equals(current.status)) return null;
        if (current.currentTurnPlayerId == null || !current.currentTurnPlayerId.equals(playerId)) {
            return null;
        }

        TriangleChainBoardConfig.Topology topology = TriangleChainBoardConfig.getTopology(current.boardSize);
        if (!isLegalMove(topology, current.coveredEdges, startPegId, endPegId)) {
            return null;
        }

        TriangleChainBoardConfig.Band band = topology.findBand(startPegId, endPegId);
        if (band == null) return null;

        TriangleChainModels.SessionState next = copySession(current);
        int playerIdx = next.currentTurnIndex;

        for (int edgeId : band.edgeIds) {
            next.coveredEdges.add(edgeId);
        }

        TriangleChainModels.PlacedBand placed = new TriangleChainModels.PlacedBand();
        placed.startPegId = startPegId;
        placed.endPegId = endPegId;
        placed.playerIndex = playerIdx;
        placed.playerId = playerId;
        next.placedBands.add(placed);

        List<Integer> claimedIds = new ArrayList<>();
        for (TriangleChainBoardConfig.Triangle tri : topology.triangles) {
            if (next.triangleOwners.containsKey(tri.id)) continue;
            if (next.coveredEdges.contains(tri.e0)
                    && next.coveredEdges.contains(tri.e1)
                    && next.coveredEdges.contains(tri.e2)) {
                next.triangleOwners.put(tri.id, playerIdx);
                claimedIds.add(tri.id);
            }
        }

        if (!claimedIds.isEmpty() && playerIdx >= 0 && playerIdx < next.players.size()) {
            next.players.get(playerIdx).score += claimedIds.size();
        }

        next.stateVersion = current.stateVersion + 1;
        TriangleChainModels.MoveRecord rec = new TriangleChainModels.MoveRecord();
        rec.actionId = UUID.randomUUID().toString();
        rec.playerId = playerId;
        rec.startPegId = startPegId;
        rec.endPegId = endPegId;
        rec.stateVersion = next.stateVersion;
        rec.claimedTriangleIds.addAll(claimedIds);
        next.lastMove = rec;

        int p0Score = next.players.size() > 0 ? next.players.get(0).score : 0;
        int p1Score = next.players.size() > 1 ? next.players.get(1).score : 0;

        if (next.players.get(playerIdx).score >= next.targetScore) {
            next.status = "FINISHED";
            next.winnerId = playerId;
            next.isDraw = false;
        } else if (getLegalMoves(topology, next.coveredEdges).isEmpty()) {
            next.status = "FINISHED";
            if (p0Score > p1Score) {
                next.winnerId = next.players.get(0).userId;
                next.isDraw = false;
            } else if (p1Score > p0Score) {
                next.winnerId = next.players.get(1).userId;
                next.isDraw = false;
            } else {
                next.winnerId = null;
                next.isDraw = true;
            }
        } else {
            next.currentTurnIndex = (playerIdx == 0) ? 1 : 0;
            next.currentTurnPlayerId = next.players.get(next.currentTurnIndex).userId;
        }

        return next;
    }

    @NonNull
    public static TriangleChainModels.SessionState resignLocalMatch(
            @NonNull TriangleChainModels.SessionState current,
            @NonNull String resigningPlayerId) {
        TriangleChainModels.SessionState next = copySession(current);
        next.status = "ABANDONED";
        next.resignedBy = resigningPlayerId;
        next.stateVersion = current.stateVersion + 1;
        for (TriangleChainModels.PlayerState p : next.players) {
            if (!p.userId.equals(resigningPlayerId)) {
                next.winnerId = p.userId;
                break;
            }
        }
        return next;
    }

    @NonNull
    public static TriangleChainModels.SessionState copySession(@NonNull TriangleChainModels.SessionState src) {
        TriangleChainModels.SessionState copy = new TriangleChainModels.SessionState();
        copy.id = src.id;
        copy.conversationId = src.conversationId;
        copy.invitationId = src.invitationId;
        copy.boardSize = src.boardSize;
        copy.targetScore = src.targetScore;
        copy.status = src.status;
        copy.currentTurnIndex = src.currentTurnIndex;
        copy.currentTurnPlayerId = src.currentTurnPlayerId;
        copy.winnerId = src.winnerId;
        copy.isDraw = src.isDraw;
        copy.resignedBy = src.resignedBy;
        copy.stateVersion = src.stateVersion;
        copy.lastMove = src.lastMove;
        for (TriangleChainModels.PlayerState p : src.players) {
            TriangleChainModels.PlayerState pc = new TriangleChainModels.PlayerState();
            pc.userId = p.userId;
            pc.name = p.name;
            pc.seatIndex = p.seatIndex;
            pc.color = p.color;
            pc.score = p.score;
            pc.connectedStatus = p.connectedStatus;
            copy.players.add(pc);
        }
        copy.coveredEdges.addAll(src.coveredEdges);
        copy.triangleOwners.putAll(src.triangleOwners);
        copy.placedBands.addAll(src.placedBands);
        return copy;
    }

    /**
     * Counts how many unclaimed triangles would be completed if the given band's edges were added.
     */
    public static int countImmediateClaims(
            @NonNull TriangleChainBoardConfig.Topology topology,
            @NonNull Set<Integer> coveredEdges,
            @NonNull TriangleChainBoardConfig.Band band) {
        Set<Integer> simEdges = new HashSet<>(coveredEdges);
        for (int e : band.edgeIds) simEdges.add(e);
        int count = 0;
        for (TriangleChainBoardConfig.Triangle tri : topology.triangles) {
            boolean already = coveredEdges.contains(tri.e0)
                    && coveredEdges.contains(tri.e1)
                    && coveredEdges.contains(tri.e2);
            if (!already && simEdges.contains(tri.e0)
                    && simEdges.contains(tri.e1)
                    && simEdges.contains(tri.e2)) {
                count++;
            }
        }
        return count;
    }
}

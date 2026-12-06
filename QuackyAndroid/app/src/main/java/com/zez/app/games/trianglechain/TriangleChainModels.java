package com.zez.app.games.trianglechain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class TriangleChainModels {

    private TriangleChainModels() {}

    public static final class Invitation {
        public String id;
        public String senderId;
        public String receiverId;
        public String senderName;
        public String receiverName;
        public String conversationId;
        public String boardSize;
        public String status;
        public String gameId;
    }

    public static final class PlayerState {
        public String userId;
        public String name;
        public int seatIndex;
        public String color;
        public int score;
        public String connectedStatus;
    }

    public static final class PlacedBand {
        public int startPegId;
        public int endPegId;
        public int playerIndex;
        public String playerId;
    }

    public static final class MoveRecord {
        public String actionId;
        public String playerId;
        public int startPegId;
        public int endPegId;
        public int stateVersion;
        public final List<Integer> claimedTriangleIds = new ArrayList<>();
    }

    public static final class SessionState {
        public String id;
        public String conversationId;
        public String invitationId;
        public String boardSize;
        public int targetScore = 21;
        public String status;
        public final List<PlayerState> players = new ArrayList<>();
        public int currentTurnIndex;
        public String currentTurnPlayerId;
        public String winnerId;
        public boolean isDraw;
        public String resignedBy;
        public final Set<Integer> coveredEdges = new HashSet<>();
        public final Map<Integer, Integer> triangleOwners = new HashMap<>();
        public final List<PlacedBand> placedBands = new ArrayList<>();
        public int stateVersion;
        public MoveRecord lastMove;
    }

    public static final class InvitationEventsResult {
        public boolean changed;
        public boolean timeout;
        public Invitation invitation;
        public SessionState session;
    }

    public static final class SessionEventsResult {
        public boolean changed;
        public boolean timeout;
        public SessionState session;
    }
}

package com.zez.app.games.snakesladders;

import java.util.Locale;
import java.util.UUID;

/**
 * Pure-Java local rules & Bot pacing engine for offline Snakes & Ladders matches.
 *
 * <p>Important design note: Snakes & Ladders is purely dice-driven with no branching move choices
 * per roll. Therefore, dice outcomes remain strictly fair and uniformly random (1..6) across all
 * difficulties. Difficulty controls only the Bot's turn-pacing/thinking delay (Easy: relaxed,
 * Medium: normal, High: brisk).
 */
public final class SnakesLaddersLocalEngine {

    public static final String BOT_USER_PREFIX = "bot_sl_";

    public enum GameMode {
        MULTIPLAYER,
        BOT;

        public static GameMode fromString(String value) {
            if ("BOT".equalsIgnoreCase(value)) {
                return BOT;
            }
            return MULTIPLAYER;
        }
    }

    public enum BotDifficulty {
        EASY("Easy", 1450L),
        MEDIUM("Medium", 950L),
        HIGH("High", 550L);

        private final String displayName;
        private final long thinkingDelayMs;

        BotDifficulty(String displayName, long thinkingDelayMs) {
            this.displayName = displayName;
            this.thinkingDelayMs = thinkingDelayMs;
        }

        public String getDisplayName() {
            return displayName;
        }

        public long getThinkingDelayMs() {
            return thinkingDelayMs;
        }

        public static BotDifficulty fromString(String value) {
            if (value == null) return MEDIUM;
            String normalized = value.trim().toUpperCase(Locale.US);
            if ("EASY".equals(normalized)) return EASY;
            if ("HIGH".equals(normalized) || "HARD".equals(normalized)) return HIGH;
            return MEDIUM;
        }
    }

    private SnakesLaddersLocalEngine() {}

    public static String botUserIdFor(BotDifficulty difficulty) {
        BotDifficulty diff = difficulty != null ? difficulty : BotDifficulty.MEDIUM;
        return BOT_USER_PREFIX + diff.name().toLowerCase(Locale.US);
    }

    public static boolean isBotPlayerId(String userId) {
        return userId != null && userId.startsWith(BOT_USER_PREFIX);
    }

    public static boolean isBotTurn(SnakesLaddersModels.SessionState session) {
        return session != null
                && "ACTIVE".equals(session.status)
                && isBotPlayerId(session.currentTurnPlayerId);
    }

    public static SnakesLaddersModels.SessionState createBotSession(
            String humanId,
            String humanName,
            BotDifficulty difficulty) {
        BotDifficulty resolvedDiff = difficulty != null ? difficulty : BotDifficulty.MEDIUM;
        String safeHumanId = (humanId != null && !humanId.trim().isEmpty()) ? humanId.trim() : "local_player";
        String safeHumanName = (humanName != null && !humanName.trim().isEmpty()) ? humanName.trim() : "You";
        String botId = botUserIdFor(resolvedDiff);

        SnakesLaddersModels.SessionState session = new SnakesLaddersModels.SessionState();
        session.id = "local_sl_" + UUID.randomUUID().toString();
        session.gameType = "SNAKES_LADDERS";
        session.status = "ACTIVE";
        session.boardConfig = SnakesLaddersBoardConfig.defaultConfig();
        session.boardConfigurationVersion = session.boardConfig.version;
        session.stateVersion = 1;
        session.currentTurnIndex = 0;
        session.currentTurnPlayerId = safeHumanId;

        SnakesLaddersModels.PlayerState human = new SnakesLaddersModels.PlayerState();
        human.userId = safeHumanId;
        human.name = safeHumanName;
        human.seatIndex = 0;
        human.tokenColor = "RED";
        human.currentPosition = 0;
        human.connectedStatus = "ONLINE";

        SnakesLaddersModels.PlayerState bot = new SnakesLaddersModels.PlayerState();
        bot.userId = botId;
        bot.name = "AI Bot (" + resolvedDiff.getDisplayName() + ")";
        bot.seatIndex = 1;
        bot.tokenColor = "BLUE";
        bot.currentPosition = 0;
        bot.connectedStatus = "ONLINE";

        session.players.add(human);
        session.players.add(bot);
        return session;
    }

    /**
     * Applies a validated dice roll (1..6) for {@code actingPlayerId} on a deep copy of {@code session}
     * using the existing {@link SnakesLaddersBoardConfig} rules:
     * exact roll to reach {@code boardSize} (100), ladder climbs, snake slides, and bonus roll on 6.
     *
     * @return updated SessionState snapshot, or null if the roll is invalid/out-of-turn/duplicate.
     */
    public static SnakesLaddersModels.SessionState rollAndApplyMove(
            SnakesLaddersModels.SessionState session,
            String actingPlayerId,
            int diceValue,
            String actionId) {
        if (session == null || !"ACTIVE".equals(session.status)) {
            return null;
        }
        if (actingPlayerId == null || !actingPlayerId.equals(session.currentTurnPlayerId)) {
            return null;
        }
        if (diceValue < 1 || diceValue > 6) {
            return null;
        }
        if (session.players.size() < 2) {
            return null;
        }
        String resolvedActionId = (actionId != null && !actionId.trim().isEmpty())
                ? actionId
                : UUID.randomUUID().toString();
        if (session.lastMove != null && resolvedActionId.equals(session.lastMove.actionId)) {
            return null;
        }

        SnakesLaddersModels.SessionState next = copySessionState(session);
        SnakesLaddersBoardConfig config = next.boardConfig != null
                ? next.boardConfig
                : SnakesLaddersBoardConfig.defaultConfig();
        next.boardConfig = config;

        int actorIndex = -1;
        SnakesLaddersModels.PlayerState actor = null;
        for (int i = 0; i < next.players.size(); i++) {
            if (actingPlayerId.equals(next.players.get(i).userId)) {
                actorIndex = i;
                actor = next.players.get(i);
                break;
            }
        }
        if (actor == null) {
            return null;
        }

        int prevPos = actor.currentPosition;
        int normalDest = prevPos + diceValue;
        boolean overshot = normalDest > config.boardSize;
        int finalPos;
        String specialType = "NONE";
        Integer specialFrom = null;
        Integer specialTo = null;

        if (overshot) {
            normalDest = prevPos;
            finalPos = prevPos;
        } else {
            finalPos = normalDest;
            for (SnakesLaddersBoardConfig.LadderDef ladder : config.ladders) {
                if (ladder.start == normalDest) {
                    specialType = "LADDER";
                    specialFrom = ladder.start;
                    specialTo = ladder.end;
                    finalPos = ladder.end;
                    break;
                }
            }
            if ("NONE".equals(specialType)) {
                for (SnakesLaddersBoardConfig.SnakeDef snake : config.snakes) {
                    if (snake.head == normalDest) {
                        specialType = "SNAKE";
                        specialFrom = snake.head;
                        specialTo = snake.tail;
                        finalPos = snake.tail;
                        break;
                    }
                }
            }
        }

        boolean isWin = !overshot && finalPos == config.boardSize;
        boolean grantedExtraTurn = !isWin && diceValue == 6;

        actor.currentPosition = finalPos;
        actor.turnCount += 1;
        actor.consecutiveSixes = (diceValue == 6) ? (actor.consecutiveSixes + 1) : 0;

        next.stateVersion = session.stateVersion + 1;
        if (isWin) {
            next.status = "FINISHED";
            next.winnerId = actor.userId;
        } else if (grantedExtraTurn) {
            next.currentTurnIndex = actorIndex;
            next.currentTurnPlayerId = actor.userId;
        } else {
            int nextIndex = (actorIndex + 1) % next.players.size();
            next.currentTurnIndex = nextIndex;
            next.currentTurnPlayerId = next.players.get(nextIndex).userId;
        }

        SnakesLaddersModels.MoveRecord move = new SnakesLaddersModels.MoveRecord();
        move.actionId = resolvedActionId;
        move.playerId = actor.userId;
        move.playerName = actor.name;
        move.diceValue = diceValue;
        move.previousPosition = prevPos;
        move.normalDestination = normalDest;
        move.finalPosition = finalPos;
        move.overshot = overshot;
        move.specialMoveType = specialType;
        move.specialMoveFrom = specialFrom;
        move.specialMoveTo = specialTo;
        move.grantedExtraTurn = grantedExtraTurn;
        move.isWin = isWin;
        move.stateVersion = next.stateVersion;
        next.lastMove = move;

        return next;
    }

    public static SnakesLaddersModels.SessionState copySessionState(SnakesLaddersModels.SessionState src) {
        if (src == null) return null;
        SnakesLaddersModels.SessionState copy = new SnakesLaddersModels.SessionState();
        copy.id = src.id;
        copy.conversationId = src.conversationId;
        copy.invitationId = src.invitationId;
        copy.gameType = src.gameType;
        copy.status = src.status;
        copy.boardConfigurationVersion = src.boardConfigurationVersion;
        copy.boardConfig = src.boardConfig != null ? src.boardConfig : SnakesLaddersBoardConfig.defaultConfig();
        copy.currentTurnIndex = src.currentTurnIndex;
        copy.currentTurnPlayerId = src.currentTurnPlayerId;
        copy.winnerId = src.winnerId;
        copy.resignedBy = src.resignedBy;
        copy.stateVersion = src.stateVersion;
        copy.lastMove = src.lastMove;
        for (SnakesLaddersModels.PlayerState p : src.players) {
            SnakesLaddersModels.PlayerState pCopy = new SnakesLaddersModels.PlayerState();
            pCopy.userId = p.userId;
            pCopy.name = p.name;
            pCopy.avatarUrl = p.avatarUrl;
            pCopy.seatIndex = p.seatIndex;
            pCopy.tokenColor = p.tokenColor;
            pCopy.currentPosition = p.currentPosition;
            pCopy.turnCount = p.turnCount;
            pCopy.consecutiveSixes = p.consecutiveSixes;
            pCopy.connectedStatus = p.connectedStatus;
            copy.players.add(pCopy);
        }
        return copy;
    }
}

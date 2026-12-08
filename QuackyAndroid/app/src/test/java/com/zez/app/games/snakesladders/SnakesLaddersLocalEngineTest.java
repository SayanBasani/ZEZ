package com.zez.app.games.snakesladders;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SnakesLaddersLocalEngineTest {

    @Test
    public void botSessionCreation_andTurnEligibility() {
        SnakesLaddersModels.SessionState s = SnakesLaddersLocalEngine.createBotSession(
                "user_1", "DevB", SnakesLaddersLocalEngine.BotDifficulty.MEDIUM);

        assertEquals("ACTIVE", s.status);
        assertEquals(1, s.stateVersion);
        assertEquals(2, s.players.size());
        assertEquals("user_1", s.currentTurnPlayerId);
        assertFalse(SnakesLaddersLocalEngine.isBotTurn(s));
        assertFalse(SnakesLaddersLocalEngine.isBotPlayerId("user_1"));
        assertTrue(SnakesLaddersLocalEngine.isBotPlayerId(s.players.get(1).userId));
    }

    @Test
    public void humanAndBotTurnSeparation_andBonusSixSequencing() {
        SnakesLaddersModels.SessionState s = SnakesLaddersLocalEngine.createBotSession(
                "user_1", "DevB", SnakesLaddersLocalEngine.BotDifficulty.HIGH);
        String botId = s.players.get(1).userId;

        // Bot cannot roll on human's turn
        assertNull(SnakesLaddersLocalEngine.rollAndApplyMove(s, botId, 4, "a0"));

        // Human rolls 6 -> granted extra turn, stays human's turn
        s = SnakesLaddersLocalEngine.rollAndApplyMove(s, "user_1", 6, "a1");
        assertNotNull(s);
        assertTrue(s.lastMove.grantedExtraTurn);
        assertEquals("user_1", s.currentTurnPlayerId);
        assertFalse(SnakesLaddersLocalEngine.isBotTurn(s));

        // Human rolls 3 -> advances to 9, switches turn to Bot
        s = SnakesLaddersLocalEngine.rollAndApplyMove(s, "user_1", 3, "a2");
        assertNotNull(s);
        assertEquals(9, s.players.get(0).currentPosition);
        assertEquals(botId, s.currentTurnPlayerId);
        assertTrue(SnakesLaddersLocalEngine.isBotTurn(s));

        // Human cannot roll during Bot's turn
        assertNull(SnakesLaddersLocalEngine.rollAndApplyMove(s, "user_1", 2, "a3"));

        // Bot rolls 4 -> advances to 4, switches turn back to human
        s = SnakesLaddersLocalEngine.rollAndApplyMove(s, botId, 4, "a4");
        assertNotNull(s);
        assertEquals(4, s.players.get(1).currentPosition);
        assertEquals("user_1", s.currentTurnPlayerId);
        assertFalse(SnakesLaddersLocalEngine.isBotTurn(s));
    }

    @Test
    public void snakeLadderAndOvershootRules_useBoardConfig() {
        SnakesLaddersModels.SessionState s = SnakesLaddersLocalEngine.createBotSession(
                "user_1", "DevB", SnakesLaddersLocalEngine.BotDifficulty.EASY);
        String botId = s.players.get(1).userId;

        // Ladder at 5 -> 26
        s = SnakesLaddersLocalEngine.rollAndApplyMove(s, "user_1", 5, "l1");
        assertNotNull(s);
        assertEquals("LADDER", s.lastMove.specialMoveType);
        assertEquals(Integer.valueOf(5), s.lastMove.specialMoveFrom);
        assertEquals(Integer.valueOf(26), s.lastMove.specialMoveTo);
        assertEquals(26, s.players.get(0).currentPosition);

        // Snake at 22 -> 2 (put Bot on 20, roll 2)
        s.players.get(1).currentPosition = 20;
        s = SnakesLaddersLocalEngine.rollAndApplyMove(s, botId, 2, "s1");
        assertNotNull(s);
        assertEquals("SNAKE", s.lastMove.specialMoveType);
        assertEquals(Integer.valueOf(22), s.lastMove.specialMoveFrom);
        assertEquals(Integer.valueOf(2), s.lastMove.specialMoveTo);
        assertEquals(2, s.players.get(1).currentPosition);

        // Overshoot at 98 (rolling 4 stays at 98)
        s.players.get(0).currentPosition = 98;
        s = SnakesLaddersLocalEngine.rollAndApplyMove(s, "user_1", 4, "o1");
        assertNotNull(s);
        assertTrue(s.lastMove.overshot);
        assertEquals(98, s.players.get(0).currentPosition);
        assertEquals("ACTIVE", s.status);
    }

    @Test
    public void duplicateRollPrevention_andWinAndReplayReset() {
        SnakesLaddersModels.SessionState s = SnakesLaddersLocalEngine.createBotSession(
                "user_1", "DevB", SnakesLaddersLocalEngine.BotDifficulty.MEDIUM);

        s.players.get(0).currentPosition = 96;
        SnakesLaddersModels.SessionState after = SnakesLaddersLocalEngine.rollAndApplyMove(s, "user_1", 2, "dup_id");
        assertNotNull(after);
        // Duplicate actionId is rejected
        assertNull(SnakesLaddersLocalEngine.rollAndApplyMove(after, "user_1", 2, "dup_id"));

        // Exact roll to 100 wins immediately (even if rolling a 6)
        after.players.get(1).currentPosition = 94;
        SnakesLaddersModels.SessionState won = SnakesLaddersLocalEngine.rollAndApplyMove(
                after, after.players.get(1).userId, 6, "win_id");
        assertNotNull(won);
        assertTrue(won.lastMove.isWin);
        assertFalse(won.lastMove.grantedExtraTurn);
        assertEquals("FINISHED", won.status);
        assertEquals(won.players.get(1).userId, won.winnerId);

        // No further moves allowed after FINISHED
        assertNull(SnakesLaddersLocalEngine.rollAndApplyMove(won, "user_1", 1, "post_win"));

        // AnimationController resetAll allows fresh replay at stateVersion=1
        List<Integer> appliedVersions = new ArrayList<>();
        SnakesLaddersAnimationController ctrl = new SnakesLaddersAnimationController(new SnakesLaddersAnimationController.Listener() {
            @Override
            public void onStartMoveAnimation(SnakesLaddersModels.SessionState snap, SnakesLaddersModels.MoveRecord move) {}

            @Override
            public void onApplyImmediateState(SnakesLaddersModels.SessionState snap) {
                appliedVersions.add(snap.stateVersion);
            }
        });
        assertTrue(ctrl.onSessionSnapshot(won, false));
        assertEquals(won.stateVersion, ctrl.getCurrentVersion());
        ctrl.resetAll();
        assertEquals(0, ctrl.getCurrentVersion());
        SnakesLaddersModels.SessionState replay = SnakesLaddersLocalEngine.createBotSession(
                "user_1", "DevB", SnakesLaddersLocalEngine.BotDifficulty.MEDIUM);
        assertTrue(ctrl.onSessionSnapshot(replay, false));
        assertEquals(1, ctrl.getCurrentVersion());
        assertEquals(2, appliedVersions.size());
    }

    @Test
    public void difficultyPacingAndMultiplayerModeIsolation() {
        assertTrue(SnakesLaddersLocalEngine.BotDifficulty.EASY.getThinkingDelayMs()
                > SnakesLaddersLocalEngine.BotDifficulty.MEDIUM.getThinkingDelayMs());
        assertTrue(SnakesLaddersLocalEngine.BotDifficulty.MEDIUM.getThinkingDelayMs()
                > SnakesLaddersLocalEngine.BotDifficulty.HIGH.getThinkingDelayMs());
        assertEquals(SnakesLaddersLocalEngine.BotDifficulty.HIGH,
                SnakesLaddersLocalEngine.BotDifficulty.fromString("HARD"));
        assertEquals(SnakesLaddersLocalEngine.GameMode.MULTIPLAYER,
                SnakesLaddersLocalEngine.GameMode.fromString(null));
        assertEquals(SnakesLaddersLocalEngine.GameMode.BOT,
                SnakesLaddersLocalEngine.GameMode.fromString("BOT"));

        // Normal multiplayer session never triggers isBotTurn
        SnakesLaddersModels.SessionState mp = new SnakesLaddersModels.SessionState();
        mp.status = "ACTIVE";
        mp.currentTurnPlayerId = "friend_user_42";
        assertFalse(SnakesLaddersLocalEngine.isBotTurn(mp));
    }
}

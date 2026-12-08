package com.zez.app.games;

import com.zez.app.games.trianglechain.TriangleChainBoardConfig;
import com.zez.app.games.trianglechain.TriangleChainLocalEngine;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class GameSetupStateMachineTest {

    @Test
    public void triangleChainBotFlowNavigatesAndPreservesSelections() {
        GameSetupStateMachine sm = new GameSetupStateMachine();
        assertEquals(GameSetupStateMachine.SetupStep.GAME_LOBBY, sm.getCurrentStep());

        sm.selectGame(GameSetupStateMachine.GameType.TRIANGLE_CHAIN);
        assertEquals(GameSetupStateMachine.SetupStep.MODE_SELECT, sm.getCurrentStep());

        // Bot entry works even when opponent is ONLINE
        sm.setPresenceState(GameSetupStateMachine.PresenceState.ONLINE);
        assertTrue(sm.selectMode(GameSetupStateMachine.PlayMode.BOT));
        assertEquals(GameSetupStateMachine.SetupStep.BOARD_SELECT, sm.getCurrentStep());

        sm.selectBoardSize(TriangleChainBoardConfig.BOARD_COMPACT_37);
        assertEquals(TriangleChainBoardConfig.BOARD_COMPACT_37, sm.getSelectedBoardSize());

        assertTrue(sm.advanceFromBoardSelection());
        assertEquals(GameSetupStateMachine.SetupStep.DIFFICULTY_SELECT, sm.getCurrentStep());

        sm.selectDifficulty(TriangleChainLocalEngine.BotDifficulty.HIGH);
        assertEquals(TriangleChainLocalEngine.BotDifficulty.HIGH, sm.getSelectedDifficulty());

        // Back navigation preserves selections
        assertTrue(sm.navigateBack());
        assertEquals(GameSetupStateMachine.SetupStep.BOARD_SELECT, sm.getCurrentStep());
        assertEquals(TriangleChainBoardConfig.BOARD_COMPACT_37, sm.getSelectedBoardSize());

        assertTrue(sm.navigateBack());
        assertEquals(GameSetupStateMachine.SetupStep.MODE_SELECT, sm.getCurrentStep());
        assertEquals(GameSetupStateMachine.PlayMode.BOT, sm.getSelectedMode());

        assertTrue(sm.navigateBack());
        assertEquals(GameSetupStateMachine.SetupStep.GAME_LOBBY, sm.getCurrentStep());

        // Back from lobby exits cleanly
        assertFalse(sm.navigateBack());
    }

    @Test
    public void triangleChainMultiplayerFlowAndPresenceStates() {
        GameSetupStateMachine sm = new GameSetupStateMachine();
        sm.selectGame(GameSetupStateMachine.GameType.TRIANGLE_CHAIN);
        assertTrue(sm.selectMode(GameSetupStateMachine.PlayMode.FRIEND));
        assertEquals(GameSetupStateMachine.SetupStep.BOARD_SELECT, sm.getCurrentStep());

        sm.selectBoardSize(TriangleChainBoardConfig.BOARD_STANDARD_61);
        assertFalse(sm.advanceFromBoardSelection()); // FRIEND mode launches instead of difficulty

        sm.setPresenceState(GameSetupStateMachine.PresenceState.ONLINE);
        assertEquals(GameSetupStateMachine.FriendLaunchOutcome.PROCEED_MULTIPLAYER, sm.evaluateFriendLaunch());

        sm.setPresenceState(GameSetupStateMachine.PresenceState.CONFIRMED_OFFLINE);
        assertEquals(GameSetupStateMachine.FriendLaunchOutcome.PROMPT_CONFIRMED_OFFLINE, sm.evaluateFriendLaunch());
        sm.switchToOfflineBotFlow();
        assertEquals(GameSetupStateMachine.PlayMode.BOT, sm.getSelectedMode());
        assertEquals(GameSetupStateMachine.SetupStep.BOARD_SELECT, sm.getCurrentStep());

        sm.setPresenceState(GameSetupStateMachine.PresenceState.UNAVAILABLE);
        assertEquals(GameSetupStateMachine.FriendLaunchOutcome.PROMPT_PRESENCE_UNAVAILABLE, sm.evaluateFriendLaunch());
    }

    @Test
    public void unsupportedModesAreRejectedAndSwitchingGamesResetsState() {
        GameSetupStateMachine sm = new GameSetupStateMachine();

        sm.selectGame(GameSetupStateMachine.GameType.TRIANGLE_CHAIN);
        sm.selectMode(GameSetupStateMachine.PlayMode.BOT);
        sm.selectBoardSize(TriangleChainBoardConfig.BOARD_COMPACT_37);
        sm.selectDifficulty(TriangleChainLocalEngine.BotDifficulty.HIGH);

        // Switch to Tic-Tac-Toe: resets stale selections & supports BOT -> DIFFICULTY_SELECT
        sm.selectGame(GameSetupStateMachine.GameType.TIC_TAC_TOE);
        assertNull(sm.getSelectedMode());
        assertEquals(TriangleChainBoardConfig.BOARD_STANDARD_61, sm.getSelectedBoardSize());
        assertEquals(TriangleChainLocalEngine.BotDifficulty.MEDIUM, sm.getSelectedDifficulty());
        assertTrue(sm.isBotSupported(GameSetupStateMachine.GameType.TIC_TAC_TOE));
        assertFalse(sm.isLocalTwoPlayerSupported(GameSetupStateMachine.GameType.TIC_TAC_TOE));
        assertTrue(sm.selectMode(GameSetupStateMachine.PlayMode.BOT));
        assertEquals(GameSetupStateMachine.SetupStep.DIFFICULTY_SELECT, sm.getCurrentStep());
        assertTrue(sm.navigateBack());
        assertEquals(GameSetupStateMachine.SetupStep.MODE_SELECT, sm.getCurrentStep());
        assertTrue(sm.selectMode(GameSetupStateMachine.PlayMode.FRIEND));
        assertEquals(GameSetupStateMachine.SetupStep.MODE_SELECT, sm.getCurrentStep());

        // Switch to Snakes & Ladders: resets stale selections & supports BOT -> DIFFICULTY_SELECT
        sm.selectGame(GameSetupStateMachine.GameType.SNAKES_LADDERS);
        assertNull(sm.getSelectedMode());
        assertTrue(sm.isBotSupported(GameSetupStateMachine.GameType.SNAKES_LADDERS));
        assertFalse(sm.isLocalTwoPlayerSupported(GameSetupStateMachine.GameType.SNAKES_LADDERS));
        assertTrue(sm.selectMode(GameSetupStateMachine.PlayMode.BOT));
        assertEquals(GameSetupStateMachine.SetupStep.DIFFICULTY_SELECT, sm.getCurrentStep());
        assertTrue(sm.navigateBack());
        assertEquals(GameSetupStateMachine.SetupStep.MODE_SELECT, sm.getCurrentStep());
        assertTrue(sm.selectMode(GameSetupStateMachine.PlayMode.FRIEND));
        assertEquals(GameSetupStateMachine.SetupStep.MODE_SELECT, sm.getCurrentStep());
    }

    @Test
    public void launchLockPreventsDuplicateLaunchesAndRestoreWorks() {
        GameSetupStateMachine sm = new GameSetupStateMachine();
        assertTrue(sm.acquireLaunchLock());
        assertFalse("Second rapid tap must be blocked", sm.acquireLaunchLock());
        sm.releaseLaunchLock();
        assertTrue(sm.acquireLaunchLock());

        sm.restoreState(
                GameSetupStateMachine.SetupStep.DIFFICULTY_SELECT,
                GameSetupStateMachine.GameType.TRIANGLE_CHAIN,
                GameSetupStateMachine.PlayMode.BOT,
                TriangleChainBoardConfig.BOARD_COMPACT_37,
                TriangleChainLocalEngine.BotDifficulty.EASY,
                GameSetupStateMachine.PresenceState.CONFIRMED_OFFLINE);
        assertEquals(GameSetupStateMachine.SetupStep.DIFFICULTY_SELECT, sm.getCurrentStep());
        assertEquals(GameSetupStateMachine.GameType.TRIANGLE_CHAIN, sm.getSelectedGame());
        assertEquals(TriangleChainLocalEngine.BotDifficulty.EASY, sm.getSelectedDifficulty());
        assertTrue(sm.acquireLaunchLock());
    }
}

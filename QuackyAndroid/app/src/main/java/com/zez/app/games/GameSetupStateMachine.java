package com.zez.app.games;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.zez.app.games.trianglechain.TriangleChainBoardConfig;
import com.zez.app.games.trianglechain.TriangleChainLocalEngine;

/**
 * Pure-Java state machine for the unified Play Together Game Setup flow.
 * Handles game selection, mode selection, board & difficulty configuration,
 * back-stack navigation, presence distinction, and double-launch prevention.
 */
public final class GameSetupStateMachine {

    public enum GameType {
        TRIANGLE_CHAIN,
        TIC_TAC_TOE,
        SNAKES_LADDERS
    }

    public enum PlayMode {
        FRIEND,
        BOT
    }

    public enum SetupStep {
        GAME_LOBBY,
        MODE_SELECT,
        BOARD_SELECT,
        DIFFICULTY_SELECT
    }

    public enum PresenceState {
        ONLINE,
        CONFIRMED_OFFLINE,
        UNAVAILABLE
    }

    public enum FriendLaunchOutcome {
        PROCEED_MULTIPLAYER,
        PROMPT_CONFIRMED_OFFLINE,
        PROMPT_PRESENCE_UNAVAILABLE
    }

    private SetupStep currentStep = SetupStep.GAME_LOBBY;
    private GameType selectedGame = null;
    private PlayMode selectedMode = null;
    private String selectedBoardSize = TriangleChainBoardConfig.BOARD_STANDARD_61;
    private TriangleChainLocalEngine.BotDifficulty selectedDifficulty =
            TriangleChainLocalEngine.BotDifficulty.MEDIUM;
    private PresenceState presenceState = PresenceState.UNAVAILABLE;
    private boolean launchLocked = false;

    public SetupStep getCurrentStep() {
        return currentStep;
    }

    @Nullable
    public GameType getSelectedGame() {
        return selectedGame;
    }

    @Nullable
    public PlayMode getSelectedMode() {
        return selectedMode;
    }

    @NonNull
    public String getSelectedBoardSize() {
        return selectedBoardSize;
    }

    @NonNull
    public TriangleChainLocalEngine.BotDifficulty getSelectedDifficulty() {
        return selectedDifficulty;
    }

    @NonNull
    public PresenceState getPresenceState() {
        return presenceState;
    }

    public void setPresenceState(@Nullable PresenceState state) {
        this.presenceState = state != null ? state : PresenceState.UNAVAILABLE;
    }

    public boolean isBotSupported(@Nullable GameType game) {
        return game == GameType.TRIANGLE_CHAIN
                || game == GameType.TIC_TAC_TOE
                || game == GameType.SNAKES_LADDERS;
    }

    public boolean isLocalTwoPlayerSupported(@Nullable GameType game) {
        return false; // None of the 3 games currently implement local 2-player pass-and-play
    }

    public void selectGame(@NonNull GameType game) {
        if (this.selectedGame != game) {
            this.selectedGame = game;
            this.selectedMode = null;
            this.selectedBoardSize = TriangleChainBoardConfig.BOARD_STANDARD_61;
            this.selectedDifficulty = TriangleChainLocalEngine.BotDifficulty.MEDIUM;
        }
        this.currentStep = SetupStep.MODE_SELECT;
    }

    public boolean selectMode(@NonNull PlayMode mode) {
        if (selectedGame == null) return false;
        if (mode == PlayMode.BOT && !isBotSupported(selectedGame)) {
            return false;
        }
        this.selectedMode = mode;
        if (selectedGame == GameType.TRIANGLE_CHAIN) {
            this.currentStep = SetupStep.BOARD_SELECT;
        } else if ((selectedGame == GameType.TIC_TAC_TOE || selectedGame == GameType.SNAKES_LADDERS)
                && mode == PlayMode.BOT) {
            this.currentStep = SetupStep.DIFFICULTY_SELECT;
        }
        return true;
    }

    public void selectBoardSize(@Nullable String boardSize) {
        this.selectedBoardSize = TriangleChainBoardConfig.normalizeBoardSize(boardSize);
    }

    public boolean advanceFromBoardSelection() {
        if (selectedGame != GameType.TRIANGLE_CHAIN || selectedMode == null) {
            return false;
        }
        if (selectedMode == PlayMode.BOT) {
            this.currentStep = SetupStep.DIFFICULTY_SELECT;
            return true;
        }
        return false; // FRIEND mode proceeds to multiplayer launch check
    }

    public void selectDifficulty(@NonNull TriangleChainLocalEngine.BotDifficulty difficulty) {
        this.selectedDifficulty = difficulty;
    }

    @NonNull
    public FriendLaunchOutcome evaluateFriendLaunch() {
        switch (presenceState) {
            case ONLINE:
                return FriendLaunchOutcome.PROCEED_MULTIPLAYER;
            case CONFIRMED_OFFLINE:
                return FriendLaunchOutcome.PROMPT_CONFIRMED_OFFLINE;
            case UNAVAILABLE:
            default:
                return FriendLaunchOutcome.PROMPT_PRESENCE_UNAVAILABLE;
        }
    }

    public void switchToOfflineBotFlow() {
        if (selectedGame == GameType.TRIANGLE_CHAIN) {
            this.selectedMode = PlayMode.BOT;
            this.currentStep = SetupStep.BOARD_SELECT;
        } else if (selectedGame == GameType.TIC_TAC_TOE || selectedGame == GameType.SNAKES_LADDERS) {
            this.selectedMode = PlayMode.BOT;
            this.currentStep = SetupStep.DIFFICULTY_SELECT;
        }
    }

    /**
     * Handles back navigation. Returns true if handled internally within setup steps,
     * or false if the activity should close without creating any session/invitation.
     */
    public boolean navigateBack() {
        switch (currentStep) {
            case DIFFICULTY_SELECT:
                currentStep = (selectedGame == GameType.TIC_TAC_TOE
                        || selectedGame == GameType.SNAKES_LADDERS)
                        ? SetupStep.MODE_SELECT
                        : SetupStep.BOARD_SELECT;
                return true;
            case BOARD_SELECT:
                currentStep = SetupStep.MODE_SELECT;
                return true;
            case MODE_SELECT:
                currentStep = SetupStep.GAME_LOBBY;
                return true;
            case GAME_LOBBY:
            default:
                return false;
        }
    }

    public boolean acquireLaunchLock() {
        if (launchLocked) return false;
        launchLocked = true;
        return true;
    }

    public void releaseLaunchLock() {
        launchLocked = false;
    }

    public void restoreState(
            @NonNull SetupStep step,
            @Nullable GameType game,
            @Nullable PlayMode mode,
            @Nullable String boardSize,
            @NonNull TriangleChainLocalEngine.BotDifficulty difficulty,
            @NonNull PresenceState presence) {
        this.currentStep = step;
        this.selectedGame = game;
        this.selectedMode = mode;
        this.selectedBoardSize = TriangleChainBoardConfig.normalizeBoardSize(boardSize);
        this.selectedDifficulty = difficulty;
        this.presenceState = presence;
        this.launchLocked = false;
    }
}

package com.zez.app.games;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import androidx.appcompat.app.AppCompatActivity;
import androidx.transition.AutoTransition;
import androidx.transition.TransitionManager;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.zez.app.R;
import com.zez.app.games.snakesladders.SnakesLaddersHistoryActivity;
import com.zez.app.games.trianglechain.TriangleChainActivity;
import com.zez.app.games.trianglechain.TriangleChainBoardConfig;
import com.zez.app.games.trianglechain.TriangleChainLocalEngine;
import com.zez.app.theme.ThemeManager;

/**
 * Unified Play Together lobby & game setup activity for Triangle Chain, Tic-Tac-Toe,
 * and Snakes & Ladders. Replaces disconnected AlertDialogs with a coherent multi-step flow.
 */
public class GameSetupActivity extends AppCompatActivity {

    public static final String EXTRA_MY_USER_ID = "extra_setup_my_user_id";
    public static final String EXTRA_MY_NAME = "extra_setup_my_name";
    public static final String EXTRA_PEER_ID = "extra_setup_peer_id";
    public static final String EXTRA_PEER_NAME = "extra_setup_peer_name";
    public static final String EXTRA_PRESENCE_STATE = "extra_setup_presence_state";

    public static final String EXTRA_ACTION = "extra_setup_action";
    public static final String EXTRA_GAME_TYPE = "extra_setup_game_type";
    public static final String EXTRA_BOARD_SIZE = "extra_setup_board_size";

    public static final String ACTION_START_MULTIPLAYER = "START_MULTIPLAYER";
    public static final String ACTION_RETRY_PRESENCE = "RETRY_PRESENCE";

    private static final String STATE_STEP = "state_step";
    private static final String STATE_GAME = "state_game";
    private static final String STATE_MODE = "state_mode";
    private static final String STATE_BOARD = "state_board";
    private static final String STATE_DIFF = "state_diff";
    private static final String STATE_PRESENCE = "state_presence";

    private final GameSetupStateMachine stateMachine = new GameSetupStateMachine();

    private String myUserId;
    private String myName;
    private String peerId;
    private String peerName;

    private TextView tvTitle;
    private TextView tvSubtitle;
    private TextView tvStepBadge;
    private ViewGroup setupStepsContainer;
    private View stepLobby;
    private View stepMode;
    private View stepBoard;
    private View stepDifficulty;

    private View frameModeGameBadge;
    private ImageView ivModeGameIcon;
    private TextView tvModeGameName;
    private TextView tvModeGameConfig;
    private TextView tvModePresencePill;
    private TextView tvModeFriendDesc;
    private MaterialCardView cardModeBot;
    private TextView tvModeBotUnavailableNote;

    private MaterialCardView cardBoard61;
    private MaterialCardView cardBoard37;
    private MaterialButton btnBoardContinue;

    private MaterialCardView cardDiffEasy;
    private MaterialCardView cardDiffMedium;
    private MaterialCardView cardDiffHigh;
    private TextView tvDiffEasyDesc;
    private TextView tvDiffMediumDesc;
    private TextView tvDiffHighDesc;
    private MaterialButton btnStartBotMatch;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(ThemeManager.wrapContext(newBase));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_game_setup);

        Intent intent = getIntent();
        myUserId = intent.getStringExtra(EXTRA_MY_USER_ID);
        myName = intent.getStringExtra(EXTRA_MY_NAME);
        peerId = intent.getStringExtra(EXTRA_PEER_ID);
        peerName = intent.getStringExtra(EXTRA_PEER_NAME);
        String rawPresence = intent.getStringExtra(EXTRA_PRESENCE_STATE);
        stateMachine.setPresenceState(parsePresence(rawPresence));

        if (savedInstanceState != null) {
            restoreSavedState(savedInstanceState);
        }

        bindViews();
        setupListeners();
        renderCurrentStep();

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                handleBackAction();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        stateMachine.releaseLaunchLock();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_STEP, stateMachine.getCurrentStep().name());
        if (stateMachine.getSelectedGame() != null) {
            outState.putString(STATE_GAME, stateMachine.getSelectedGame().name());
        }
        if (stateMachine.getSelectedMode() != null) {
            outState.putString(STATE_MODE, stateMachine.getSelectedMode().name());
        }
        outState.putString(STATE_BOARD, stateMachine.getSelectedBoardSize());
        outState.putString(STATE_DIFF, stateMachine.getSelectedDifficulty().name());
        outState.putString(STATE_PRESENCE, stateMachine.getPresenceState().name());
    }

    private void restoreSavedState(@NonNull Bundle b) {
        GameSetupStateMachine.SetupStep step = GameSetupStateMachine.SetupStep.GAME_LOBBY;
        try {
            String rawStep = b.getString(STATE_STEP);
            if (rawStep != null) step = GameSetupStateMachine.SetupStep.valueOf(rawStep);
        } catch (Exception ignored) {}

        GameSetupStateMachine.GameType game = null;
        try {
            String rawGame = b.getString(STATE_GAME);
            if (rawGame != null) game = GameSetupStateMachine.GameType.valueOf(rawGame);
        } catch (Exception ignored) {}

        GameSetupStateMachine.PlayMode mode = null;
        try {
            String rawMode = b.getString(STATE_MODE);
            if (rawMode != null) mode = GameSetupStateMachine.PlayMode.valueOf(rawMode);
        } catch (Exception ignored) {}

        TriangleChainLocalEngine.BotDifficulty diff =
                TriangleChainLocalEngine.BotDifficulty.fromString(b.getString(STATE_DIFF));
        GameSetupStateMachine.PresenceState pres = parsePresence(b.getString(STATE_PRESENCE));

        stateMachine.restoreState(step, game, mode, b.getString(STATE_BOARD), diff, pres);
    }

    private static GameSetupStateMachine.PresenceState parsePresence(@Nullable String raw) {
        if (raw == null) return GameSetupStateMachine.PresenceState.UNAVAILABLE;
        try {
            return GameSetupStateMachine.PresenceState.valueOf(raw);
        } catch (Exception ignored) {
            return GameSetupStateMachine.PresenceState.UNAVAILABLE;
        }
    }

    private void bindViews() {
        tvTitle = findViewById(R.id.tv_setup_title);
        tvSubtitle = findViewById(R.id.tv_setup_subtitle);
        tvStepBadge = findViewById(R.id.tv_setup_step_badge);
        setupStepsContainer = findViewById(R.id.container_setup_steps);
        stepLobby = findViewById(R.id.step_game_lobby);
        stepMode = findViewById(R.id.step_mode_select);
        stepBoard = findViewById(R.id.step_board_select);
        stepDifficulty = findViewById(R.id.step_difficulty_select);

        frameModeGameBadge = findViewById(R.id.frame_mode_game_badge);
        ivModeGameIcon = findViewById(R.id.iv_mode_game_icon);
        tvModeGameName = findViewById(R.id.tv_mode_game_name);
        tvModeGameConfig = findViewById(R.id.tv_mode_game_config);
        tvModePresencePill = findViewById(R.id.tv_mode_presence_pill);
        tvModeFriendDesc = findViewById(R.id.tv_mode_friend_desc);
        cardModeBot = findViewById(R.id.card_mode_bot);
        tvModeBotUnavailableNote = findViewById(R.id.tv_mode_bot_unavailable_note);

        cardBoard61 = findViewById(R.id.card_board_61);
        cardBoard37 = findViewById(R.id.card_board_37);
        btnBoardContinue = findViewById(R.id.btn_board_continue);

        cardDiffEasy = findViewById(R.id.card_diff_easy);
        cardDiffMedium = findViewById(R.id.card_diff_medium);
        cardDiffHigh = findViewById(R.id.card_diff_high);
        tvDiffEasyDesc = findViewById(R.id.tv_diff_easy_desc);
        tvDiffMediumDesc = findViewById(R.id.tv_diff_medium_desc);
        tvDiffHighDesc = findViewById(R.id.tv_diff_high_desc);
        btnStartBotMatch = findViewById(R.id.btn_start_bot_match);
    }

    private void setupListeners() {
        ImageButton btnBack = findViewById(R.id.btn_setup_back);
        MaterialButton btnCancel = findViewById(R.id.btn_setup_cancel);
        btnBack.setOnClickListener(v -> handleBackAction());
        btnCancel.setOnClickListener(v -> cancelAndExit());

        findViewById(R.id.card_lobby_triangle_chain).setOnClickListener(v -> {
            stateMachine.selectGame(GameSetupStateMachine.GameType.TRIANGLE_CHAIN);
            renderCurrentStep();
        });
        findViewById(R.id.card_lobby_tictactoe).setOnClickListener(v -> {
            stateMachine.selectGame(GameSetupStateMachine.GameType.TIC_TAC_TOE);
            renderCurrentStep();
        });
        findViewById(R.id.card_lobby_snakes).setOnClickListener(v -> {
            stateMachine.selectGame(GameSetupStateMachine.GameType.SNAKES_LADDERS);
            renderCurrentStep();
        });
        findViewById(R.id.btn_setup_sl_history).setOnClickListener(v ->
                startActivity(new Intent(this, SnakesLaddersHistoryActivity.class)));

        findViewById(R.id.card_mode_friend).setOnClickListener(v -> {
            stateMachine.selectMode(GameSetupStateMachine.PlayMode.FRIEND);
            if (stateMachine.getSelectedGame() == GameSetupStateMachine.GameType.TRIANGLE_CHAIN) {
                renderCurrentStep();
            } else {
                attemptFriendLaunch();
            }
        });

        cardModeBot.setOnClickListener(v -> {
            if (stateMachine.selectMode(GameSetupStateMachine.PlayMode.BOT)) {
                renderCurrentStep();
            }
        });

        cardBoard61.setOnClickListener(v -> {
            stateMachine.selectBoardSize(TriangleChainBoardConfig.BOARD_STANDARD_61);
            updateBoardSelectionCards();
        });
        cardBoard37.setOnClickListener(v -> {
            stateMachine.selectBoardSize(TriangleChainBoardConfig.BOARD_COMPACT_37);
            updateBoardSelectionCards();
        });
        btnBoardContinue.setOnClickListener(v -> {
            if (stateMachine.advanceFromBoardSelection()) {
                renderCurrentStep();
            } else {
                attemptFriendLaunch();
            }
        });

        cardDiffEasy.setOnClickListener(v -> {
            stateMachine.selectDifficulty(TriangleChainLocalEngine.BotDifficulty.EASY);
            updateDifficultyCards();
        });
        cardDiffMedium.setOnClickListener(v -> {
            stateMachine.selectDifficulty(TriangleChainLocalEngine.BotDifficulty.MEDIUM);
            updateDifficultyCards();
        });
        cardDiffHigh.setOnClickListener(v -> {
            stateMachine.selectDifficulty(TriangleChainLocalEngine.BotDifficulty.HIGH);
            updateDifficultyCards();
        });
        btnStartBotMatch.setOnClickListener(v -> launchLocalBotMatch());
    }

    private void handleBackAction() {
        if (stateMachine.navigateBack()) {
            renderCurrentStep();
        } else {
            cancelAndExit();
        }
    }

    private void cancelAndExit() {
        setResult(RESULT_CANCELED);
        finish();
    }

    private void renderCurrentStep() {
        if (setupStepsContainer != null && ValueAnimator.areAnimatorsEnabled() && getAnimatorDurationScale() > 0f) {
            AutoTransition transition = new AutoTransition();
            transition.setDuration(190L);
            TransitionManager.beginDelayedTransition(setupStepsContainer, transition);
        }
        GameSetupStateMachine.SetupStep step = stateMachine.getCurrentStep();
        stepLobby.setVisibility(step == GameSetupStateMachine.SetupStep.GAME_LOBBY ? View.VISIBLE : View.GONE);
        stepMode.setVisibility(step == GameSetupStateMachine.SetupStep.MODE_SELECT ? View.VISIBLE : View.GONE);
        stepBoard.setVisibility(step == GameSetupStateMachine.SetupStep.BOARD_SELECT ? View.VISIBLE : View.GONE);
        stepDifficulty.setVisibility(step == GameSetupStateMachine.SetupStep.DIFFICULTY_SELECT ? View.VISIBLE : View.GONE);

        switch (step) {
            case GAME_LOBBY:
                tvTitle.setText("Play Together");
                tvSubtitle.setText("Choose a game to play");
                tvStepBadge.setText("STEP 1 · SELECT GAME");
                break;
            case MODE_SELECT:
                tvTitle.setText("Choose Play Mode");
                tvSubtitle.setText("Select how you want to play");
                tvStepBadge.setText("STEP 2 · PLAY MODE");
                renderModeStep();
                break;
            case BOARD_SELECT:
                tvTitle.setText("Choose Board Size");
                tvSubtitle.setText("Triangle Chain hexagonal grid");
                tvStepBadge.setText("STEP 3 · BOARD SIZE");
                updateBoardSelectionCards();
                btnBoardContinue.setText(stateMachine.getSelectedMode() == GameSetupStateMachine.PlayMode.BOT
                        ? "Next: Choose Difficulty"
                        : "Send Challenge");
                break;
            case DIFFICULTY_SELECT:
                tvTitle.setText("Choose Bot Difficulty");
                if (stateMachine.getSelectedGame() == GameSetupStateMachine.GameType.TIC_TAC_TOE) {
                    tvSubtitle.setText("3×3 Live Grid · Offline AI");
                } else if (stateMachine.getSelectedGame() == GameSetupStateMachine.GameType.SNAKES_LADDERS) {
                    tvSubtitle.setText("10×10 Board · Fair Dice · Bot Pacing");
                } else {
                    tvSubtitle.setText(TriangleChainBoardConfig.BOARD_COMPACT_37.equals(stateMachine.getSelectedBoardSize())
                            ? "Compact Board (37 Pegs) · Offline AI"
                            : "Standard Board (61 Pegs) · Offline AI");
                }
                tvStepBadge.setText((stateMachine.getSelectedGame() == GameSetupStateMachine.GameType.TIC_TAC_TOE
                        || stateMachine.getSelectedGame() == GameSetupStateMachine.GameType.SNAKES_LADDERS)
                        ? "STEP 3 · AI DIFFICULTY"
                        : "STEP 4 · AI DIFFICULTY");
                updateDifficultyCards();
                break;
        }
    }

    private void renderModeStep() {
        GameSetupStateMachine.GameType game = stateMachine.getSelectedGame();
        if (game == null) return;

        switch (game) {
            case TRIANGLE_CHAIN:
                if (ivModeGameIcon != null) ivModeGameIcon.setImageResource(R.drawable.ic_game_triangle_chain);
                if (frameModeGameBadge != null) frameModeGameBadge.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#0E7490")));
                tvModeGameName.setText("Triangle Chain");
                tvModeGameConfig.setText("Standard 61 or Compact 37 · First to 21 triangles");
                break;
            case TIC_TAC_TOE:
                if (ivModeGameIcon != null) ivModeGameIcon.setImageResource(R.drawable.ic_game_tictactoe);
                if (frameModeGameBadge != null) frameModeGameBadge.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#2563EB")));
                tvModeGameName.setText("Tic-Tac-Toe");
                tvModeGameConfig.setText("3×3 live grid · Round scoreboard & rematch");
                break;
            case SNAKES_LADDERS:
                if (ivModeGameIcon != null) ivModeGameIcon.setImageResource(R.drawable.ic_game_snakes_ladders);
                if (frameModeGameBadge != null) frameModeGameBadge.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#059669")));
                tvModeGameName.setText("Snakes & Ladders");
                tvModeGameConfig.setText("10×10 board · Live dice rolls");
                break;
        }

        String displayPeer = (peerName != null && !peerName.trim().isEmpty()) ? peerName : "your friend";
        tvModeFriendDesc.setText("Send a live multiplayer challenge to " + displayPeer + " in this chat.");

        switch (stateMachine.getPresenceState()) {
            case ONLINE:
                tvModePresencePill.setText("Online");
                tvModePresencePill.setTextColor(Color.parseColor("#10B981"));
                tvModePresencePill.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#2210B981")));
                break;
            case CONFIRMED_OFFLINE:
                tvModePresencePill.setText("Offline");
                tvModePresencePill.setTextColor(Color.parseColor("#94A3B8"));
                tvModePresencePill.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#2294A3B8")));
                break;
            case UNAVAILABLE:
            default:
                tvModePresencePill.setText("Status Unavailable");
                tvModePresencePill.setTextColor(Color.parseColor("#F59E0B"));
                tvModePresencePill.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#22F59E0B")));
                break;
        }

        boolean botSupported = stateMachine.isBotSupported(game);
        cardModeBot.setVisibility(botSupported ? View.VISIBLE : View.GONE);
        tvModeBotUnavailableNote.setVisibility(botSupported ? View.GONE : View.VISIBLE);
    }

    private void updateBoardSelectionCards() {
        boolean is37 = TriangleChainBoardConfig.BOARD_COMPACT_37.equals(stateMachine.getSelectedBoardSize());
        styleSelectableCard(cardBoard61, !is37, Color.parseColor("#22B8FF"));
        styleSelectableCard(cardBoard37, is37, Color.parseColor("#22B8FF"));
    }

    private void updateDifficultyCards() {
        TriangleChainLocalEngine.BotDifficulty diff = stateMachine.getSelectedDifficulty();
        styleSelectableCard(cardDiffEasy, diff == TriangleChainLocalEngine.BotDifficulty.EASY, Color.parseColor("#10B981"));
        styleSelectableCard(cardDiffMedium, diff == TriangleChainLocalEngine.BotDifficulty.MEDIUM, Color.parseColor("#22B8FF"));
        styleSelectableCard(cardDiffHigh, diff == TriangleChainLocalEngine.BotDifficulty.HIGH, Color.parseColor("#F59E0B"));

        GameSetupStateMachine.GameType game = stateMachine.getSelectedGame();
        if (tvDiffEasyDesc != null && tvDiffMediumDesc != null && tvDiffHighDesc != null) {
            if (game == GameSetupStateMachine.GameType.SNAKES_LADDERS) {
                tvDiffEasyDesc.setText("Relaxed dice pacing with forgiving turns. Ideal for casual matches.");
                tvDiffMediumDesc.setText("Balanced fair dice rolls and steady pace across ladders & snakes.");
                tvDiffHighDesc.setText("Fast-paced competitive AI bot with crisp turn cadence.");
            } else if (game == GameSetupStateMachine.GameType.TIC_TAC_TOE) {
                tvDiffEasyDesc.setText("Playful casual bot that mixes openings and misses occasional blocks.");
                tvDiffMediumDesc.setText("Tactical bot that spots winning lines and blocks obvious threats.");
                tvDiffHighDesc.setText("Optimal minimax AI that forces draws or punishes any mistake.");
            } else {
                tvDiffEasyDesc.setText("Chooses randomly from valid legal moves. Great for casual play.");
                tvDiffMediumDesc.setText("Evaluates immediate triangle claims and avoids obvious 2-edge setups.");
                tvDiffHighDesc.setText("2-ply strategic lookahead evaluating opponent replies and defensive setups.");
            }
        }
    }

    private float getAnimatorDurationScale() {
        try {
            return Settings.Global.getFloat(getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f);
        } catch (Exception ignored) {
            return 1.0f;
        }
    }

    private void styleSelectableCard(@NonNull MaterialCardView card, boolean selected, int accentColor) {
        float d = getResources().getDisplayMetrics().density;
        int defaultBorder = MaterialColors.getColor(card, R.attr.colorThemeBorder, Color.parseColor("#2E3B56"));
        card.setStrokeColor(selected ? accentColor : defaultBorder);
        card.setStrokeWidth(Math.round((selected ? 2.2f : 1.2f) * d));
    }

    private void attemptFriendLaunch() {
        GameSetupStateMachine.GameType game = stateMachine.getSelectedGame();
        if (game == null) return;
        if (myUserId == null || peerId == null) {
            Toast.makeText(this, "Unable to send multiplayer challenge in this chat", Toast.LENGTH_SHORT).show();
            return;
        }

        GameSetupStateMachine.FriendLaunchOutcome outcome = stateMachine.evaluateFriendLaunch();
        String displayPeer = (peerName != null && !peerName.trim().isEmpty()) ? peerName : "Opponent";

        if (outcome == GameSetupStateMachine.FriendLaunchOutcome.PROCEED_MULTIPLAYER) {
            if (!stateMachine.acquireLaunchLock()) return;
            Intent result = new Intent();
            result.putExtra(EXTRA_ACTION, ACTION_START_MULTIPLAYER);
            result.putExtra(EXTRA_GAME_TYPE, game.name());
            result.putExtra(EXTRA_BOARD_SIZE, stateMachine.getSelectedBoardSize());
            setResult(RESULT_OK, result);
            finish();
            return;
        }

        if (outcome == GameSetupStateMachine.FriendLaunchOutcome.PROMPT_CONFIRMED_OFFLINE) {
            MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                    .setTitle("Opponent is currently offline")
                    .setMessage(stateMachine.isBotSupported(game)
                            ? displayPeer + " is offline right now. Would you like to play locally against the AI Bot instead?"
                            : displayPeer + " is offline right now. Return to chat or wait until they are online.")
                    .setNegativeButton("Exit", (d, w) -> cancelAndExit());
            if (stateMachine.isBotSupported(game)) {
                builder.setPositiveButton("Play with Bot", (d, w) -> {
                    stateMachine.switchToOfflineBotFlow();
                    renderCurrentStep();
                });
            }
            builder.show();
            return;
        }

        // UNAVAILABLE
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                .setTitle("Unable to Check Opponent Status")
                .setMessage("Could not confirm whether " + displayPeer + " is currently online.")
                .setNeutralButton("Retry", (d, w) -> {
                    if (!stateMachine.acquireLaunchLock()) return;
                    Intent result = new Intent();
                    result.putExtra(EXTRA_ACTION, ACTION_RETRY_PRESENCE);
                    setResult(RESULT_OK, result);
                    finish();
                })
                .setNegativeButton("Exit", (d, w) -> cancelAndExit());
        if (stateMachine.isBotSupported(game)) {
            builder.setPositiveButton("Play with Bot", (d, w) -> {
                stateMachine.switchToOfflineBotFlow();
                renderCurrentStep();
            });
        }
        builder.show();
    }

    private void launchLocalBotMatch() {
        if (!stateMachine.acquireLaunchLock()) return;
        if (stateMachine.getSelectedGame() == GameSetupStateMachine.GameType.TIC_TAC_TOE) {
            Intent intent = new Intent(this, com.zez.app.TicTacToeActivity.class);
            intent.putExtra(com.zez.app.TicTacToeActivity.EXTRA_GAME_MODE,
                    com.zez.app.games.tictactoe.TicTacToeLocalEngine.GameMode.BOT.name());
            intent.putExtra(com.zez.app.TicTacToeActivity.EXTRA_BOT_DIFFICULTY,
                    stateMachine.getSelectedDifficulty().name());
            intent.putExtra(com.zez.app.TicTacToeActivity.EXTRA_HOST_ID,
                    myUserId != null ? myUserId : "local_player");
            intent.putExtra(com.zez.app.TicTacToeActivity.EXTRA_HOST_NAME,
                    (myName != null && !myName.trim().isEmpty()) ? myName : "You");
            startActivity(intent);
            finish();
            return;
        }
        if (stateMachine.getSelectedGame() == GameSetupStateMachine.GameType.SNAKES_LADDERS) {
            Intent intent = new Intent(this, com.zez.app.games.snakesladders.SnakesAndLaddersActivity.class);
            intent.putExtra(com.zez.app.games.snakesladders.SnakesAndLaddersActivity.EXTRA_GAME_MODE,
                    com.zez.app.games.snakesladders.SnakesLaddersLocalEngine.GameMode.BOT.name());
            intent.putExtra(com.zez.app.games.snakesladders.SnakesAndLaddersActivity.EXTRA_BOT_DIFFICULTY,
                    stateMachine.getSelectedDifficulty().name());
            intent.putExtra(com.zez.app.games.snakesladders.SnakesAndLaddersActivity.EXTRA_HOST_ID,
                    myUserId != null ? myUserId : "local_player");
            intent.putExtra(com.zez.app.games.snakesladders.SnakesAndLaddersActivity.EXTRA_HOST_NAME,
                    (myName != null && !myName.trim().isEmpty()) ? myName : "You");
            startActivity(intent);
            finish();
            return;
        }
        Intent intent = new Intent(this, TriangleChainActivity.class);
        intent.putExtra(TriangleChainActivity.EXTRA_GAME_MODE,
                TriangleChainLocalEngine.GameMode.BOT.name());
        intent.putExtra(TriangleChainActivity.EXTRA_BOT_DIFFICULTY,
                stateMachine.getSelectedDifficulty().name());
        intent.putExtra(TriangleChainActivity.EXTRA_MY_USER_ID,
                myUserId != null ? myUserId : "local_player");
        intent.putExtra(TriangleChainActivity.EXTRA_MY_NAME,
                (myName != null && !myName.trim().isEmpty()) ? myName : "You");
        intent.putExtra(TriangleChainActivity.EXTRA_BOARD_SIZE,
                stateMachine.getSelectedBoardSize());
        startActivity(intent);
        finish();
    }
}

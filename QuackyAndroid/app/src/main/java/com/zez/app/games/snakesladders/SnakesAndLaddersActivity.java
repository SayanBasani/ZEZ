package com.zez.app.games.snakesladders;

import android.animation.ValueAnimator;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import androidx.appcompat.app.AppCompatActivity;

import com.zez.app.R;
import com.zez.app.games.ConfettiOverlayView;
import com.zez.app.games.GameAudioManager;
import com.zez.app.theme.ThemeManager;
import com.zez.app.util.ChatPreferencesHelper;

import java.util.Random;
import java.util.UUID;

public class SnakesAndLaddersActivity extends AppCompatActivity {

    public static final String EXTRA_GAME_ID = "extra_sl_game_id";
    public static final String EXTRA_INVITATION_ID = "extra_sl_invitation_id";
    public static final String EXTRA_CONVERSATION_ID = "extra_sl_conversation_id";
    public static final String EXTRA_PEER_ID = "extra_sl_peer_id";
    public static final String EXTRA_PEER_NAME = "extra_sl_peer_name";
    public static final String RESULT_PLAY_AGAIN_INVITE_ID = "result_sl_play_again_invite_id";
    public static final String EXTRA_GAME_MODE = "extra_sl_game_mode";
    public static final String EXTRA_BOT_DIFFICULTY = "extra_sl_bot_difficulty";
    public static final String EXTRA_HOST_ID = "extra_sl_host_id";
    public static final String EXTRA_HOST_NAME = "extra_sl_host_name";

    private TextView tvConnStatus;
    private TextView tvModeBadge;
    private LinearLayout cardP1;
    private LinearLayout cardP2;
    private TextView tvP1Token;
    private TextView tvP2Token;
    private View dotP1Online;
    private View dotP2Online;
    private TextView tvP1Name;
    private TextView tvP2Name;
    private TextView tvP1Meta;
    private TextView tvP2Meta;
    private TextView tvTurnBanner;
    private TextView tvSubstatus;
    private SnakesLaddersBoardView boardView;
    private SnakesLaddersDiceView diceView;
    private Button btnRollDice;
    private ImageButton btnRules;
    private ImageButton btnSound;
    private ImageButton btnExit;
    private ImageButton btnBack;
    private ImageButton btnHistory;
    private ImageButton btnMenu;

    private LinearLayout resultOverlay;
    private TextView tvResultTitle;
    private TextView tvResultDetails;
    private Button btnPlayAgain;
    private Button btnReturnChat;
    private Button btnViewDetails;
    private ConfettiOverlayView confettiOverlay;

    private String myUserId;
    private String gameId;
    private String invitationId;
    private String conversationId;
    private String peerId;
    private String peerName;
    private String hostName;

    private SnakesLaddersLocalEngine.GameMode gameMode = SnakesLaddersLocalEngine.GameMode.MULTIPLAYER;
    private SnakesLaddersLocalEngine.BotDifficulty botDifficulty = SnakesLaddersLocalEngine.BotDifficulty.MEDIUM;

    private volatile SnakesLaddersModels.SessionState currentSession;
    private volatile int currentVersion = 0;
    private volatile boolean isSyncActive = false;
    private volatile boolean isAnimatingMove = false;
    private volatile boolean isRollInFlight = false;
    private volatile boolean isBotTurnPending = false;

    private String lastHandledActionId = null;
    private String trackedStatsGameId = null;
    private int statTotalRolls = 0;
    private int statLaddersClimbed = 0;
    private int statSnakesBitten = 0;
    private int statSixesRolled = 0;

    private Thread syncThread;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Random botRandom = new Random();
    private GameAudioManager gameAudioManager;

    private final Runnable botTurnRunnable = new Runnable() {
        @Override
        public void run() {
            isBotTurnPending = false;
            if (isFinishing() || isDestroyed() || gameMode != SnakesLaddersLocalEngine.GameMode.BOT) {
                return;
            }
            SnakesLaddersModels.SessionState s = currentSession;
            if (s == null || isAnimatingMove || isRollInFlight || !SnakesLaddersLocalEngine.isBotTurn(s)) {
                return;
            }
            int diceValue = botRandom.nextInt(6) + 1;
            SnakesLaddersModels.SessionState next = SnakesLaddersLocalEngine.rollAndApplyMove(
                    s, s.currentTurnPlayerId, diceValue, UUID.randomUUID().toString());
            if (next != null) {
                if (gameAudioManager != null) gameAudioManager.playDiceTick();
                applySessionSnapshot(next, true);
            }
        }
    };

    private final SnakesLaddersAnimationController animationController =
            new SnakesLaddersAnimationController(new SnakesLaddersAnimationController.Listener() {
                @Override
                public void onStartMoveAnimation(SnakesLaddersModels.SessionState sessionSnapshot, SnakesLaddersModels.MoveRecord move) {
                    if (isFinishing() || isDestroyed()) return;
                    if (sessionSnapshot.boardConfig != null) {
                        boardView.setBoardConfig(sessionSnapshot.boardConfig);
                    }
                    lastHandledActionId = move.actionId;
                    recordMoveStats(move);
                    isAnimatingMove = true;
                    btnRollDice.setEnabled(false);
                    btnRollDice.setAlpha(0.48f);
                    showMoveFeedback(move, sessionSnapshot);

                    diceView.rollDiceToValue(move.diceValue, 650L, () -> {
                        if (isFinishing() || isDestroyed()) return;
                        boardView.animateMove(move, sessionSnapshot.players, sessionSnapshot.currentTurnPlayerId, () -> {
                            if (isFinishing() || isDestroyed()) return;
                            animationController.onAnimationCompleted();
                        });
                    });
                }

                @Override
                public void onApplyImmediateState(SnakesLaddersModels.SessionState sessionSnapshot) {
                    if (isFinishing() || isDestroyed()) return;
                    if (sessionSnapshot.boardConfig != null) {
                        boardView.setBoardConfig(sessionSnapshot.boardConfig);
                    }
                    if (sessionSnapshot.lastMove != null && lastHandledActionId == null) {
                        lastHandledActionId = sessionSnapshot.lastMove.actionId;
                        diceView.setValue(sessionSnapshot.lastMove.diceValue);
                    }
                    isAnimatingMove = false;
                    boardView.setStateImmediate(sessionSnapshot.players, sessionSnapshot.currentTurnPlayerId);
                    bindPlayerCards(sessionSnapshot);
                    updateControlsAndBanner(sessionSnapshot);
                    if ("FINISHED".equals(sessionSnapshot.status)) {
                        showFinishedOverlay(sessionSnapshot);
                    } else if (gameMode == SnakesLaddersLocalEngine.GameMode.BOT
                            && SnakesLaddersLocalEngine.isBotTurn(sessionSnapshot)) {
                        scheduleBotTurnIfNeeded();
                    }
                }
            });

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(ThemeManager.wrapContext(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_snakes_and_ladders);

        myUserId = ChatPreferencesHelper.getUserId(this);
        Intent intent = getIntent();
        gameMode = SnakesLaddersLocalEngine.GameMode.fromString(intent.getStringExtra(EXTRA_GAME_MODE));
        botDifficulty = SnakesLaddersLocalEngine.BotDifficulty.fromString(intent.getStringExtra(EXTRA_BOT_DIFFICULTY));
        hostName = intent.getStringExtra(EXTRA_HOST_NAME);
        if (gameMode == SnakesLaddersLocalEngine.GameMode.BOT && (myUserId == null || myUserId.trim().isEmpty())) {
            String extraHostId = intent.getStringExtra(EXTRA_HOST_ID);
            myUserId = (extraHostId != null && !extraHostId.trim().isEmpty()) ? extraHostId : "local_player";
        }
        gameId = intent.getStringExtra(EXTRA_GAME_ID);
        invitationId = intent.getStringExtra(EXTRA_INVITATION_ID);
        conversationId = intent.getStringExtra(EXTRA_CONVERSATION_ID);
        peerId = intent.getStringExtra(EXTRA_PEER_ID);
        peerName = intent.getStringExtra(EXTRA_PEER_NAME);

        if (gameMode != SnakesLaddersLocalEngine.GameMode.BOT
                && (myUserId == null || ((gameId == null || gameId.trim().isEmpty())
                && (invitationId == null || invitationId.trim().isEmpty())))) {
            Toast.makeText(this, "Invalid Snakes & Ladders session", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        gameAudioManager = new GameAudioManager(this);

        bindViews();
        updateSoundIcon();
        setupListeners();
        initializeSession();
    }

    private void bindViews() {
        tvConnStatus = findViewById(R.id.tv_sl_conn_status);
        tvModeBadge = findViewById(R.id.tv_sl_mode_badge);
        cardP1 = findViewById(R.id.card_sl_p1);
        cardP2 = findViewById(R.id.card_sl_p2);
        tvP1Token = findViewById(R.id.tv_sl_p1_token);
        tvP2Token = findViewById(R.id.tv_sl_p2_token);
        dotP1Online = findViewById(R.id.dot_sl_p1_online);
        dotP2Online = findViewById(R.id.dot_sl_p2_online);
        tvP1Name = findViewById(R.id.tv_sl_p1_name);
        tvP2Name = findViewById(R.id.tv_sl_p2_name);
        tvP1Meta = findViewById(R.id.tv_sl_p1_meta);
        tvP2Meta = findViewById(R.id.tv_sl_p2_meta);
        tvTurnBanner = findViewById(R.id.tv_sl_turn_banner);
        tvSubstatus = findViewById(R.id.tv_sl_substatus);
        boardView = findViewById(R.id.view_sl_board);
        diceView = findViewById(R.id.view_sl_dice);
        btnRollDice = findViewById(R.id.btn_sl_roll_dice);
        btnRules = findViewById(R.id.btn_sl_rules);
        btnSound = findViewById(R.id.btn_sl_sound);
        btnExit = findViewById(R.id.btn_sl_exit);
        btnBack = findViewById(R.id.btn_sl_back);
        btnHistory = findViewById(R.id.btn_sl_history);
        btnMenu = findViewById(R.id.btn_sl_menu);

        resultOverlay = findViewById(R.id.layout_sl_result_overlay);
        tvResultTitle = findViewById(R.id.tv_sl_result_title);
        tvResultDetails = findViewById(R.id.tv_sl_result_details);
        btnPlayAgain = findViewById(R.id.btn_sl_play_again);
        btnReturnChat = findViewById(R.id.btn_sl_return_chat);
        btnViewDetails = findViewById(R.id.btn_sl_view_details);
        confettiOverlay = findViewById(R.id.confetti_sl_overlay);

        btnRollDice.setEnabled(false);
        btnRollDice.setAlpha(0.48f);
        tintCircle(tvP1Token, Color.parseColor("#EF4444"));
        tintCircle(tvP2Token, Color.parseColor("#2563EB"));
        if (tvModeBadge != null) {
            if (gameMode == SnakesLaddersLocalEngine.GameMode.BOT) {
                tvModeBadge.setVisibility(View.VISIBLE);
                tvModeBadge.setText("AI BOT · " + botDifficulty.name());
            } else {
                tvModeBadge.setVisibility(View.GONE);
            }
        }
        if (gameMode == SnakesLaddersLocalEngine.GameMode.BOT) {
            btnViewDetails.setVisibility(View.GONE);
        }
    }

    private void setupListeners() {
        btnBack.setOnClickListener(v -> handleLeaveAttempt());
        btnExit.setOnClickListener(v -> handleLeaveAttempt());
        btnHistory.setOnClickListener(v -> openHistory());
        btnRules.setOnClickListener(v -> showRulesDialog());
        btnSound.setOnClickListener(v -> toggleSound());
        btnMenu.setOnClickListener(this::showGameMenu);
        btnRollDice.setOnClickListener(v -> performRollDice());

        btnPlayAgain.setOnClickListener(v -> triggerPlayAgain());
        btnReturnChat.setOnClickListener(v -> finish());
        btnViewDetails.setOnClickListener(v -> openHistory());

        diceView.setOnDiceTickListener(val -> {
            if (gameAudioManager != null) gameAudioManager.playDiceTick();
            GameAudioManager.performHaptic(diceView, GameAudioManager.HapticEvent.HOP_TICK);
        });

        boardView.setOnStepHopListener(new SnakesLaddersBoardView.OnStepHopListener() {
            @Override
            public void onStepHop(int squareNumber) {
                if (gameAudioManager != null) gameAudioManager.playTokenHop();
                GameAudioManager.performHaptic(boardView, GameAudioManager.HapticEvent.HOP_TICK);
            }

            @Override
            public void onSpecialMoveTransition(String specialMoveType) {
                if ("LADDER".equals(specialMoveType)) {
                    if (gameAudioManager != null) gameAudioManager.playLadderClimb();
                    GameAudioManager.performHaptic(boardView, GameAudioManager.HapticEvent.LADDER_CLIMB);
                } else if ("SNAKE".equals(specialMoveType)) {
                    if (gameAudioManager != null) gameAudioManager.playSnakeSlide();
                    GameAudioManager.performHaptic(boardView, GameAudioManager.HapticEvent.SNAKE_BITE);
                }
            }
        });
    }

    @Override
    public void onBackPressed() {
        handleLeaveAttempt();
    }

    private void handleLeaveAttempt() {
        SnakesLaddersModels.SessionState s = currentSession;
        if (s != null && "ACTIVE".equals(s.status)) {
            if (gameMode == SnakesLaddersLocalEngine.GameMode.BOT) {
                new MaterialAlertDialogBuilder(this)
                        .setTitle("Leave Bot Match?")
                        .setMessage("Leaving ends your current offline match against the AI Bot.")
                        .setPositiveButton("Exit to Chat", (d, w) -> finish())
                        .setNegativeButton("Stay", null)
                        .show();
                return;
            }
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Leave Match Screen?")
                    .setMessage("Your game stays saved on the server so you can return anytime from chat, or you can resign.")
                    .setPositiveButton("Save & Return to Chat", (d, w) -> finish())
                    .setNeutralButton("Resign Match", (d, w) -> performResign())
                    .setNegativeButton("Stay", null)
                    .show();
            return;
        }
        finish();
    }

    private void showGameMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, "Game Rules");
        menu.getMenu().add(0, 2, 1, "Game History & Stats");
        if (currentSession != null && "ACTIVE".equals(currentSession.status)) {
            menu.getMenu().add(0, 3, 2, "Resign Match");
        }
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                showRulesDialog();
                return true;
            } else if (item.getItemId() == 2) {
                openHistory();
                return true;
            } else if (item.getItemId() == 3) {
                new MaterialAlertDialogBuilder(this)
                        .setTitle("Resign Game?")
                        .setMessage("Resigning ends the match and awards the win to your opponent.")
                        .setPositiveButton("Resign", (d, w) -> performResign())
                        .setNegativeButton("Cancel", null)
                        .show();
                return true;
            }
            return false;
        });
        menu.show();
    }

    private void updateSoundIcon() {
        if (btnSound == null) return;
        boolean on = GameAudioManager.isSoundEnabled(this);
        btnSound.setImageResource(on ? R.drawable.ic_volume_up : R.drawable.ic_volume_off);
        btnSound.setAlpha(on ? 1.0f : 0.6f);
    }

    private void toggleSound() {
        final String[] labels = {"Sound Effects", "Haptic Feedback"};
        final boolean[] checked = {
                GameAudioManager.isSoundEnabled(this),
                GameAudioManager.isHapticsEnabled(this)
        };
        new MaterialAlertDialogBuilder(this)
                .setTitle("Audio & Haptics")
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> {
                    if (which == 0) {
                        GameAudioManager.setSoundEnabled(this, isChecked);
                        updateSoundIcon();
                    } else if (which == 1) {
                        GameAudioManager.setHapticsEnabled(this, isChecked);
                    }
                })
                .setPositiveButton("Done", null)
                .show();
    }

    private void openHistory() {
        startActivity(new Intent(this, SnakesLaddersHistoryActivity.class));
    }

    private void showRulesDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Snakes & Ladders Rules")
                .setMessage(
                        "• Both players begin outside the board (Pos 0).\n" +
                        "• Roll any number 1–6 to enter the board immediately.\n" +
                        "• Land on the bottom of a Ladder to climb up.\n" +
                        "• Land on a Snake head to slide down to its tail.\n" +
                        "• Passing over a snake or ladder has no effect.\n" +
                        "• Roll a 6 to earn an extra roll!\n" +
                        "• Both players can occupy the same square safely.\n" +
                        "• Exact roll required to land on square 100 and win."
                )
                .setPositiveButton("Got it", null)
                .show();
    }

    private void initializeSession() {
        if (gameMode == SnakesLaddersLocalEngine.GameMode.BOT) {
            startLocalBotSession();
            return;
        }
        if (gameId != null && !gameId.trim().isEmpty()) {
            loadAndReconnectSession(gameId);
            return;
        }
        // Waiting for invitation acceptance from opponent
        tvConnStatus.setText("Waiting for challenge response");
        tvTurnBanner.setText("Challenge Sent!");
        tvSubstatus.setText("Waiting for " + (peerName != null ? peerName : "opponent") + " to accept...");
        btnRollDice.setEnabled(false);
        startInvitationWaitLoop();
    }

    private void startInvitationWaitLoop() {
        isSyncActive = true;
        syncThread = new Thread(() -> {
            while (isSyncActive && (gameId == null || gameId.trim().isEmpty())) {
                try {
                    SnakesLaddersModels.InvitationEventsResult ev =
                            SnakesLaddersApiClient.listenInvitationEventsSync(getApplicationContext(), invitationId, myUserId);
                    if (!isSyncActive) break;
                    if (ev != null && ev.invitation != null) {
                        String st = ev.invitation.status;
                        if ("ACCEPTED".equals(st) && ev.invitation.gameId != null) {
                            gameId = ev.invitation.gameId;
                            syncThread = null;
                            if (ev.session != null) {
                                mainHandler.post(() -> {
                                    applySessionSnapshot(ev.session, false);
                                    startLiveSessionLoop();
                                });
                            } else {
                                mainHandler.post(() -> loadAndReconnectSession(gameId));
                            }
                            return;
                        } else if ("DECLINED".equals(st) || "EXPIRED".equals(st)) {
                            final String finalSt = st;
                            mainHandler.post(() -> {
                                tvConnStatus.setText(finalSt);
                                tvTurnBanner.setText("DECLINED".equals(finalSt) ? "Challenge Declined" : "Challenge Expired");
                                tvSubstatus.setText("Return to chat to send another game challenge.");
                            });
                            return;
                        } else if (ev.timeout && !ev.changed) {
                            Thread.sleep(1200);
                        }
                    } else {
                        Thread.sleep(1500);
                    }
                } catch (InterruptedException ie) {
                    break;
                } catch (Exception e) {
                    try { Thread.sleep(1500); } catch (Exception ignored) {}
                }
            }
        }, "SLInviteWait");
        syncThread.setDaemon(true);
        syncThread.start();
    }

    private void loadAndReconnectSession(String targetGameId) {
        tvConnStatus.setText("Connecting...");
        SnakesLaddersApiClient.reconnect(this, targetGameId, myUserId, new SnakesLaddersApiClient.ApiCallback<SnakesLaddersModels.SessionState>() {
            @Override
            public void onSuccess(SnakesLaddersModels.SessionState data) {
                if (data != null) {
                    applySessionSnapshot(data, false);
                }
                startLiveSessionLoop();
            }

            @Override
            public void onError(String message, int httpCode, String code) {
                tvConnStatus.setText("Disconnected");
                tvTurnBanner.setText("Unable to load match");
                tvSubstatus.setText(message);
                startLiveSessionLoop();
            }
        });
    }

    private void startLiveSessionLoop() {
        if (gameId == null) return;
        isSyncActive = true;
        if (syncThread != null && syncThread.isAlive()) return;
        syncThread = new Thread(() -> {
            while (isSyncActive) {
                try {
                    SnakesLaddersModels.SessionEventsResult ev =
                            SnakesLaddersApiClient.listenSessionEventsSync(getApplicationContext(), gameId, myUserId, currentVersion);
                    if (!isSyncActive) break;
                    if (ev != null && ev.session != null) {
                        final boolean hasStateUpdate = ev.changed || ev.session.stateVersion > currentVersion;
                        mainHandler.post(() -> {
                            tvConnStatus.setText("Live");
                            tvConnStatus.setTextColor(Color.parseColor("#10B981"));
                            if (hasStateUpdate) {
                                boolean shouldAnimate = ev.changed && ev.session.lastMove != null
                                        && !animationController.hasHandledAction(ev.session.lastMove.actionId);
                                applySessionSnapshot(ev.session, shouldAnimate);
                            }
                        });
                        if ("FINISHED".equals(ev.session.status) || "ABANDONED".equals(ev.session.status) || "EXPIRED".equals(ev.session.status)) {
                            break;
                        }
                        if (ev.timeout && !ev.changed) {
                            Thread.sleep(1200);
                        }
                    } else {
                        mainHandler.post(() -> {
                            tvConnStatus.setText("Reconnecting...");
                            tvConnStatus.setTextColor(Color.parseColor("#F59E0B"));
                        });
                        Thread.sleep(1500);
                    }
                } catch (InterruptedException ie) {
                    break;
                } catch (Exception e) {
                    try { Thread.sleep(1500); } catch (Exception ignored) {}
                }
            }
        }, "SLSessionSync");
        syncThread.setDaemon(true);
        syncThread.start();
    }

    private void startLocalBotSession() {
        cancelBotTurn();
        animationController.resetAll();
        currentVersion = 0;
        lastHandledActionId = null;
        resetMatchStats(null);
        isAnimatingMove = false;
        isRollInFlight = false;
        if (confettiOverlay != null) confettiOverlay.stop();
        if (resultOverlay != null) {
            resultOverlay.setVisibility(View.GONE);
        }
        diceView.setValue(1);

        String displayHumanName = (hostName != null && !hostName.trim().isEmpty())
                ? hostName.trim()
                : ChatPreferencesHelper.getUserName(this);
        if (displayHumanName == null || displayHumanName.trim().isEmpty()) {
            displayHumanName = "You";
        }
        SnakesLaddersModels.SessionState localSession =
                SnakesLaddersLocalEngine.createBotSession(myUserId, displayHumanName, botDifficulty);
        applySessionSnapshot(localSession, false);
    }

    private void scheduleBotTurnIfNeeded() {
        if (gameMode != SnakesLaddersLocalEngine.GameMode.BOT
                || isFinishing() || isDestroyed()
                || isBotTurnPending || isAnimatingMove || isRollInFlight) {
            return;
        }
        SnakesLaddersModels.SessionState s = currentSession;
        if (!SnakesLaddersLocalEngine.isBotTurn(s)) {
            return;
        }
        isBotTurnPending = true;
        btnRollDice.setEnabled(false);
        btnRollDice.setAlpha(0.48f);
        btnRollDice.setText("BOT TURN");
        tvTurnBanner.setText("AI Bot Thinking...");
        tvSubstatus.setText("Difficulty: " + botDifficulty.getDisplayName() + " · Preparing fair roll");
        long delayMs = ValueAnimator.areAnimatorsEnabled() ? botDifficulty.getThinkingDelayMs() : 120L;
        mainHandler.removeCallbacks(botTurnRunnable);
        mainHandler.postDelayed(botTurnRunnable, delayMs);
    }

    private void cancelBotTurn() {
        isBotTurnPending = false;
        mainHandler.removeCallbacks(botTurnRunnable);
    }

    private void performRollDice() {
        SnakesLaddersModels.SessionState s = currentSession;
        if (s == null || isRollInFlight || isAnimatingMove || isBotTurnPending) return;
        if (!"ACTIVE".equals(s.status)) return;
        if (myUserId == null || !myUserId.equals(s.currentTurnPlayerId)) {
            Toast.makeText(this, "Wait for opponent...", Toast.LENGTH_SHORT).show();
            return;
        }

        GameAudioManager.performHaptic(btnRollDice, GameAudioManager.HapticEvent.TAP);
        isRollInFlight = true;
        btnRollDice.setEnabled(false);
        btnRollDice.setAlpha(0.48f);
        btnRollDice.setText("ROLLING...");
        if (gameAudioManager != null) gameAudioManager.playDiceTick();

        if (gameMode == SnakesLaddersLocalEngine.GameMode.BOT) {
            int diceValue = botRandom.nextInt(6) + 1;
            SnakesLaddersModels.SessionState next = SnakesLaddersLocalEngine.rollAndApplyMove(
                    s, myUserId, diceValue, UUID.randomUUID().toString());
            isRollInFlight = false;
            if (next != null) {
                applySessionSnapshot(next, true);
            } else {
                diceView.stopRollingAnimation();
                updateControlsAndBanner(currentSession);
            }
            return;
        }

        diceView.startRollingAnimation();

        final String actionId = UUID.randomUUID().toString();
        SnakesLaddersApiClient.rollDice(this, gameId, myUserId, actionId, new SnakesLaddersApiClient.ApiCallback<SnakesLaddersModels.RollResult>() {
            @Override
            public void onSuccess(SnakesLaddersModels.RollResult data) {
                isRollInFlight = false;
                if (data != null && data.session != null) {
                    boolean animate = data.move != null && !animationController.hasHandledAction(data.move.actionId);
                    applySessionSnapshot(data.session, animate);
                } else {
                    diceView.stopRollingAnimation();
                    updateControlsAndBanner(currentSession);
                }
            }

            @Override
            public void onError(String message, int httpCode, String code) {
                isRollInFlight = false;
                diceView.stopRollingAnimation();
                Toast.makeText(SnakesAndLaddersActivity.this, message, Toast.LENGTH_SHORT).show();
                updateControlsAndBanner(currentSession);
            }
        });
    }

    private void applySessionSnapshot(SnakesLaddersModels.SessionState session, boolean animateLastMove) {
        if (session == null || isFinishing() || isDestroyed()) return;
        if (session.id != null && !session.id.equals(trackedStatsGameId)) {
            resetMatchStats(session.id);
        }
        if (session.stateVersion < currentVersion) return;
        currentSession = session;
        currentVersion = Math.max(currentVersion, session.stateVersion);
        if (gameMode == SnakesLaddersLocalEngine.GameMode.BOT) {
            tvConnStatus.setText("Offline AI");
            tvConnStatus.setTextColor(Color.parseColor("#38BDF8"));
        } else {
            tvConnStatus.setText("Live");
            tvConnStatus.setTextColor(Color.parseColor("#10B981"));
        }
        animationController.onSessionSnapshot(session, animateLastMove);
    }

    private void showMoveFeedback(SnakesLaddersModels.MoveRecord move, SnakesLaddersModels.SessionState session) {
        boolean isMyMove = myUserId != null && myUserId.equals(move.playerId);
        String actor = isMyMove ? "You" : (move.playerName != null ? move.playerName : "Opponent");
        if (move.overshot) {
            tvTurnBanner.setText(actor + " rolled " + move.diceValue + " (need exact roll for 100!)");
            tvSubstatus.setText("Token stays at position " + move.finalPosition);
        } else if ("LADDER".equals(move.specialMoveType)) {
            tvTurnBanner.setText(isMyMove ? "You rolled " + move.diceValue + " — You climbed a ladder!"
                    : actor + " rolled " + move.diceValue + " & climbed a ladder!");
            tvSubstatus.setText("Climbed " + move.specialMoveFrom + " → " + move.specialMoveTo);
        } else if ("SNAKE".equals(move.specialMoveType)) {
            tvTurnBanner.setText(isMyMove ? "Oh no! The snake caught you!"
                    : actor + " slid down a snake!");
            tvSubstatus.setText("Slid " + move.specialMoveFrom + " → " + move.specialMoveTo);
        } else {
            tvTurnBanner.setText(actor + " rolled " + move.diceValue + ".");
            tvSubstatus.setText("Moving " + move.previousPosition + " → " + move.finalPosition);
        }
    }

    private void bindPlayerCards(SnakesLaddersModels.SessionState session) {
        if (session.players.size() < 2) return;
        SnakesLaddersModels.PlayerState p1 = session.players.get(0);
        SnakesLaddersModels.PlayerState p2 = session.players.get(1);

        boolean p1IsMe = myUserId != null && myUserId.equals(p1.userId);
        boolean p2IsMe = myUserId != null && myUserId.equals(p2.userId);

        tvP1Name.setText(p1.name + (p1IsMe ? " (You)" : ""));
        tvP2Name.setText(p2.name + (p2IsMe ? " (You)" : ""));

        String c1 = p1.tokenColor != null ? p1.tokenColor.toUpperCase() : "RED";
        String c2 = p2.tokenColor != null ? p2.tokenColor.toUpperCase() : "BLUE";
        tvP1Meta.setText(c1 + " · Pos " + p1.currentPosition);
        tvP2Meta.setText(c2 + " · Pos " + p2.currentPosition);

        tvP1Token.setText(initialFor(p1.name));
        tvP2Token.setText(initialFor(p2.name));
        tintCircle(tvP1Token, SnakesLaddersBoardView.resolveTokenColor(p1.tokenColor));
        tintCircle(tvP2Token, SnakesLaddersBoardView.resolveTokenColor(p2.tokenColor));

        dotP1Online.getBackground().setTint(Color.parseColor("ONLINE".equals(p1.connectedStatus) ? "#22C55E" : "#94A3B8"));
        dotP2Online.getBackground().setTint(Color.parseColor("ONLINE".equals(p2.connectedStatus) ? "#22C55E" : "#94A3B8"));

        boolean activeGame = "ACTIVE".equals(session.status);
        boolean p1Turn = activeGame && p1.userId.equals(session.currentTurnPlayerId);
        boolean p2Turn = activeGame && p2.userId.equals(session.currentTurnPlayerId);

        highlightCard(cardP1, p1Turn, SnakesLaddersBoardView.resolveTokenColor(p1.tokenColor));
        highlightCard(cardP2, p2Turn, SnakesLaddersBoardView.resolveTokenColor(p2.tokenColor));
    }

    private String initialFor(String name) {
        if (name == null || name.trim().isEmpty()) return "P";
        return String.valueOf(Character.toUpperCase(name.trim().charAt(0)));
    }

    private void tintCircle(View view, int color) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(color);
        view.setBackground(gd);
    }

    private void highlightCard(LinearLayout card, boolean active, int strokeColor) {
        com.zez.app.games.GameUiHelper.stylePlayerCard(card, active, strokeColor);
    }

    private void updateControlsAndBanner(SnakesLaddersModels.SessionState session) {
        if (session == null) return;
        if ("FINISHED".equals(session.status)) {
            btnRollDice.setEnabled(false);
            btnRollDice.setAlpha(0.48f);
            btnRollDice.setText("GAME ENDED");
            SnakesLaddersModels.PlayerState winPlayer = null;
            for (SnakesLaddersModels.PlayerState p : session.players) {
                if (session.winnerId != null && session.winnerId.equals(p.userId)) {
                    winPlayer = p;
                    break;
                }
            }
            boolean iWon = myUserId != null && myUserId.equals(session.winnerId);
            String wName = winPlayer != null ? winPlayer.name : "Player";
            tvTurnBanner.setText(iWon ? "You Won!" : "Winner: " + wName);
            tvSubstatus.setText(session.resignedBy != null ? "Ended by resignation" : "Reached Square 100");
            return;
        }

        SnakesLaddersModels.PlayerState opponent = null;
        SnakesLaddersModels.PlayerState me = null;
        for (SnakesLaddersModels.PlayerState p : session.players) {
            if (myUserId != null && myUserId.equals(p.userId)) me = p;
            else opponent = p;
        }

        boolean myTurn = myUserId != null && myUserId.equals(session.currentTurnPlayerId);
        boolean canRoll = myTurn && !isRollInFlight && !isAnimatingMove && !isBotTurnPending;
        btnRollDice.setEnabled(canRoll);
        btnRollDice.setAlpha(canRoll ? 1.0f : 0.48f);
        btnRollDice.setText(myTurn ? "ROLL DICE" : (gameMode == SnakesLaddersLocalEngine.GameMode.BOT ? "BOT TURN" : "OPPONENT TURN"));

        if (opponent != null && "OFFLINE".equals(opponent.connectedStatus)) {
            tvTurnBanner.setText(myTurn ? "Your turn! Roll the dice." : "Waiting for opponent...");
            tvSubstatus.setText("Your opponent disconnected. Waiting for reconnection...");
            return;
        }

        if (myTurn) {
            if (me != null && me.currentPosition == 99) {
                tvTurnBanner.setText("One more step to victory!");
                tvSubstatus.setText("Roll 1 to win! Your turn.");
            } else if (session.lastMove != null && session.lastMove.grantedExtraTurn
                    && myUserId.equals(session.lastMove.playerId)) {
                tvTurnBanner.setText("You rolled a 6. Roll again!");
                tvSubstatus.setText("Bonus turn active");
            } else {
                tvTurnBanner.setText("Your turn! Roll the dice.");
                tvSubstatus.setText("Tap ROLL DICE to advance your token");
            }
        } else {
            tvTurnBanner.setText("Waiting for opponent...");
            tvSubstatus.setText((opponent != null ? opponent.name : "Opponent") + " is rolling the dice");
        }
    }

    private void resetMatchStats(String nextGameId) {
        trackedStatsGameId = nextGameId;
        statTotalRolls = 0;
        statLaddersClimbed = 0;
        statSnakesBitten = 0;
        statSixesRolled = 0;
    }

    private void recordMoveStats(SnakesLaddersModels.MoveRecord move) {
        if (move == null) return;
        statTotalRolls++;
        if (move.diceValue == 6) statSixesRolled++;
        if ("LADDER".equals(move.specialMoveType)) statLaddersClimbed++;
        else if ("SNAKE".equals(move.specialMoveType)) statSnakesBitten++;
    }

    private void showFinishedOverlay(SnakesLaddersModels.SessionState session) {
        if (gameAudioManager != null) gameAudioManager.playWin();
        GameAudioManager.performHaptic(boardView, GameAudioManager.HapticEvent.WIN_CONFIRM);

        SnakesLaddersModels.PlayerState winner = null;
        SnakesLaddersModels.PlayerState loser = null;
        for (SnakesLaddersModels.PlayerState p : session.players) {
            if (session.winnerId != null && session.winnerId.equals(p.userId)) winner = p;
            else loser = p;
        }

        boolean iWon = myUserId != null && myUserId.equals(session.winnerId);
        String winnerName = winner != null ? winner.name : "Player";
        tvResultTitle.setText(iWon ? "You Won! (" + winnerName + ")" : "Winner: " + winnerName);

        StringBuilder sb = new StringBuilder();
        if (winner != null) sb.append("Final position: ").append(winner.currentPosition);
        if (loser != null) sb.append("\nOpponent: ").append(loser.name).append(" (Pos ").append(loser.currentPosition).append(")");
        if (statTotalRolls > 0) {
            sb.append("\nRolls: ").append(statTotalRolls)
                    .append(" · 6s: ").append(statSixesRolled)
                    .append(" · Ladders: ").append(statLaddersClimbed)
                    .append(" · Snakes: ").append(statSnakesBitten);
        }
        if (session.resignedBy != null) sb.append("\nEnded by resignation");
        tvResultDetails.setText(sb.toString());

        if (confettiOverlay != null && winner != null && session.resignedBy == null) {
            confettiOverlay.launchBurst();
        }

        resultOverlay.setVisibility(View.VISIBLE);
        if (ValueAnimator.areAnimatorsEnabled()) {
            resultOverlay.setAlpha(0f);
            resultOverlay.setScaleX(0.92f);
            resultOverlay.setScaleY(0.92f);
            resultOverlay.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(260)
                    .start();
        } else {
            resultOverlay.setAlpha(1f);
            resultOverlay.setScaleX(1f);
            resultOverlay.setScaleY(1f);
        }
    }

    private void performResign() {
        if (gameMode == SnakesLaddersLocalEngine.GameMode.BOT) {
            cancelBotTurn();
            SnakesLaddersModels.SessionState s = currentSession;
            if (s != null && "ACTIVE".equals(s.status)) {
                SnakesLaddersModels.SessionState resigned = SnakesLaddersLocalEngine.copySessionState(s);
                resigned.status = "FINISHED";
                resigned.resignedBy = myUserId;
                resigned.stateVersion = s.stateVersion + 1;
                for (SnakesLaddersModels.PlayerState p : resigned.players) {
                    if (myUserId == null || !myUserId.equals(p.userId)) {
                        resigned.winnerId = p.userId;
                        break;
                    }
                }
                applySessionSnapshot(resigned, false);
                return;
            }
            finish();
            return;
        }
        if (gameId == null) {
            finish();
            return;
        }
        SnakesLaddersApiClient.resignGame(this, gameId, myUserId, new SnakesLaddersApiClient.ApiCallback<SnakesLaddersModels.SessionState>() {
            @Override
            public void onSuccess(SnakesLaddersModels.SessionState data) {
                if (data != null) applySessionSnapshot(data, false);
            }

            @Override
            public void onError(String message, int httpCode, String code) {
                Toast.makeText(SnakesAndLaddersActivity.this, message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void triggerPlayAgain() {
        if (gameMode == SnakesLaddersLocalEngine.GameMode.BOT) {
            startLocalBotSession();
            return;
        }
        if (gameId != null && myUserId != null) {
            btnPlayAgain.setEnabled(false);
            SnakesLaddersApiClient.rematchGame(this, gameId, myUserId,
                    new SnakesLaddersApiClient.ApiCallback<SnakesLaddersModels.SessionState>() {
                        @Override
                        public void onSuccess(SnakesLaddersModels.SessionState data) {
                            btnPlayAgain.setEnabled(true);
                            if (data != null && data.id != null) {
                                gameId = data.id;
                                currentVersion = 0;
                                lastHandledActionId = null;
                                animationController.resetAll();
                                resetMatchStats(data.id);
                                if (confettiOverlay != null) confettiOverlay.stop();
                                if (resultOverlay != null) resultOverlay.setVisibility(View.GONE);
                                diceView.setValue(1);
                                applySessionSnapshot(data, false);
                                startLiveSessionLoop();
                                return;
                            }
                            fallbackCreateInvitationRematch();
                        }

                        @Override
                        public void onError(String message, int httpCode, String code) {
                            if (httpCode == 404) {
                                fallbackCreateInvitationRematch();
                            } else {
                                btnPlayAgain.setEnabled(true);
                                Toast.makeText(SnakesAndLaddersActivity.this, message, Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
            return;
        }
        fallbackCreateInvitationRematch();
    }

    private void fallbackCreateInvitationRematch() {
        String targetOppId = peerId;
        if (targetOppId == null && currentSession != null) {
            for (SnakesLaddersModels.PlayerState p : currentSession.players) {
                if (!p.userId.equals(myUserId)) {
                    targetOppId = p.userId;
                    break;
                }
            }
        }
        if (targetOppId == null) {
            btnPlayAgain.setEnabled(true);
            finish();
            return;
        }
        btnPlayAgain.setEnabled(false);
        SnakesLaddersApiClient.createInvitation(this, myUserId, targetOppId, conversationId,
                new SnakesLaddersApiClient.ApiCallback<SnakesLaddersModels.InvitationState>() {
                    @Override
                    public void onSuccess(SnakesLaddersModels.InvitationState inv) {
                        Intent res = new Intent();
                        res.putExtra(RESULT_PLAY_AGAIN_INVITE_ID, inv.id);
                        setResult(RESULT_OK, res);
                        finish();
                    }

                    @Override
                    public void onError(String message, int httpCode, String code) {
                        btnPlayAgain.setEnabled(true);
                        Toast.makeText(SnakesAndLaddersActivity.this, message, Toast.LENGTH_SHORT).show();
                    }
                });
    }

    @Override
    protected void onStop() {
        super.onStop();
        cancelBotTurn();
        isSyncActive = false;
        if (syncThread != null) {
            syncThread.interrupt();
            syncThread = null;
        }
        if (gameMode != SnakesLaddersLocalEngine.GameMode.BOT
                && gameId != null && currentSession != null && "ACTIVE".equals(currentSession.status)) {
            SnakesLaddersApiClient.notifyDisconnectBestEffort(getApplicationContext(), gameId, myUserId);
        }
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        if (gameMode == SnakesLaddersLocalEngine.GameMode.BOT) {
            SnakesLaddersModels.SessionState s = currentSession;
            if (s != null && "ACTIVE".equals(s.status) && SnakesLaddersLocalEngine.isBotTurn(s) && !isAnimatingMove) {
                scheduleBotTurnIfNeeded();
            }
            return;
        }
        if (gameId != null) {
            loadAndReconnectSession(gameId);
        } else if (invitationId != null) {
            startInvitationWaitLoop();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cancelBotTurn();
        isSyncActive = false;
        animationController.resetAnimations();
        diceView.stopRollingAnimation();
        if (syncThread != null) {
            syncThread.interrupt();
            syncThread = null;
        }
        if (gameAudioManager != null) {
            gameAudioManager.release();
            gameAudioManager = null;
        }
    }
}

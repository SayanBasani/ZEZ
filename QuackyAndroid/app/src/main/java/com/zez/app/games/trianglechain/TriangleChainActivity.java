package com.zez.app.games.trianglechain;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.zez.app.R;
import com.zez.app.games.ConfettiOverlayView;
import com.zez.app.games.GameAudioManager;
import com.zez.app.games.GameUiHelper;
import com.zez.app.theme.ThemeManager;

import java.util.UUID;

public class TriangleChainActivity extends AppCompatActivity {

    public static final String EXTRA_INVITATION_ID = "extra_tc_invitation_id";
    public static final String EXTRA_GAME_ID = "extra_tc_game_id";
    public static final String EXTRA_MY_USER_ID = "extra_tc_my_user_id";
    public static final String EXTRA_MY_NAME = "extra_tc_my_name";
    public static final String EXTRA_PEER_NAME = "extra_tc_peer_name";
    public static final String EXTRA_BOARD_SIZE = "extra_tc_board_size";
    public static final String EXTRA_GAME_MODE = "extra_tc_game_mode";
    public static final String EXTRA_BOT_DIFFICULTY = "extra_tc_bot_difficulty";

    private static final long BOT_THINK_NORMAL_MS = 1250L;
    private static final long BOT_THINK_AFTER_CLAIM_MS = 1400L;
    private static final long WIN_OVERLAY_AFTER_FLIGHT_DELAY_MS = 320L;

    private ImageButton btnBack;
    private ImageButton btnSound;
    private ImageButton btnHowToPlay;
    private MaterialButton btnEndGame;
    private MaterialButton btnRematch;
    private MaterialButton btnBackChat;
    private MaterialButton btnOverlayRematch;
    private MaterialButton btnOverlayHome;
    private MaterialButton btnOverlayPeek;
    private MaterialButton btnRestoreResult;
    private ConfettiOverlayView confettiOverlay;
    private LinearLayout layoutBottomActions;
    private View layoutResultOverlay;
    private LinearLayout cardP1;
    private LinearLayout cardP2;
    private TextView tvBoardBadge;
    private TextView tvConnStatus;
    private TextView tvP1Name;
    private TextView tvP1Rank;
    private TextView tvP1Score;
    private TextView tvP1Remaining;
    private TextView tvP2Name;
    private TextView tvP2Rank;
    private TextView tvP2Score;
    private TextView tvP2Remaining;
    private TextView tvTurnBanner;
    private TextView tvSubstatus;
    private TriangleChainComboView comboView;
    private android.widget.ImageView ivResultTrophy;
    private com.google.android.material.card.MaterialCardView cardResultWinner;
    private TextView tvResultBadge;
    private TextView tvResultRank;
    private TextView tvResultTitle;
    private TextView tvResultScores;
    private TextView tvResultSubtitle;
    private boolean isRematchInFlight = false;
    private boolean isHomeExitTriggered = false;
    private TriangleChainBoardView boardView;
    private TriangleChainTokenTrayView p1TrayView;
    private TriangleChainTokenTrayView p2TrayView;
    private TriangleChainTokenFlightView tokenFlightView;

    private final TriangleChainFeedbackEngine feedbackEngine = new TriangleChainFeedbackEngine();
    private TriangleChainAudioManager audioManager;

    private String invitationId;
    private String gameId;
    private String myUserId;
    private String myName;
    private String peerName;
    private String initialBoardSize;
    private TriangleChainLocalEngine.GameMode gameMode = TriangleChainLocalEngine.GameMode.MULTIPLAYER;
    private TriangleChainLocalEngine.BotDifficulty botDifficulty = TriangleChainLocalEngine.BotDifficulty.MEDIUM;

    private final TriangleChainBotEngine botEngine = new TriangleChainBotEngine();
    private final java.util.concurrent.ExecutorService botExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private volatile boolean isActivityActive = true;
    private volatile boolean isBotThinking = false;
    private Runnable pendingBotRunnable;

    private volatile TriangleChainModels.SessionState currentSession;
    private volatile int currentVersion = 0;
    private volatile boolean isSyncActive = false;
    private volatile boolean isActionInFlight = false;
    private volatile boolean isTokenFlightActive = false;
    private Runnable pendingWinOverlayRunnable;
    private Thread syncThread;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(ThemeManager.wrapContext(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_triangle_chain);

        Intent intent = getIntent();
        invitationId = intent.getStringExtra(EXTRA_INVITATION_ID);
        gameId = intent.getStringExtra(EXTRA_GAME_ID);
        myUserId = intent.getStringExtra(EXTRA_MY_USER_ID);
        myName = intent.getStringExtra(EXTRA_MY_NAME);
        peerName = intent.getStringExtra(EXTRA_PEER_NAME);
        initialBoardSize = TriangleChainBoardConfig.normalizeBoardSize(intent.getStringExtra(EXTRA_BOARD_SIZE));
        String rawMode = intent.getStringExtra(EXTRA_GAME_MODE);
        if (TriangleChainLocalEngine.GameMode.BOT.name().equalsIgnoreCase(rawMode)) {
            gameMode = TriangleChainLocalEngine.GameMode.BOT;
        }
        botDifficulty = TriangleChainLocalEngine.BotDifficulty.fromString(
                intent.getStringExtra(EXTRA_BOT_DIFFICULTY));
        if (myUserId == null || myUserId.trim().isEmpty()) {
            myUserId = "local_player";
        }

        bindViews();
        audioManager = new TriangleChainAudioManager(this);
        updateSoundIcon();
        setupListeners();
        initializeSession();
    }

    private void bindViews() {
        btnBack = findViewById(R.id.btn_tc_back);
        btnSound = findViewById(R.id.btn_tc_sound);
        btnHowToPlay = findViewById(R.id.btn_tc_how_to_play);
        btnEndGame = findViewById(R.id.btn_tc_end_game);
        btnRematch = findViewById(R.id.btn_tc_rematch);
        btnBackChat = findViewById(R.id.btn_tc_back_chat);
        btnOverlayRematch = findViewById(R.id.btn_tc_overlay_rematch);
        btnOverlayHome = findViewById(R.id.btn_tc_overlay_home);
        btnOverlayPeek = findViewById(R.id.btn_tc_overlay_peek);
        btnRestoreResult = findViewById(R.id.btn_tc_restore_result);
        confettiOverlay = findViewById(R.id.confetti_tc_overlay);
        layoutBottomActions = findViewById(R.id.layout_tc_bottom_actions);
        layoutResultOverlay = findViewById(R.id.layout_tc_result_overlay);
        cardP1 = findViewById(R.id.card_tc_p1);
        cardP2 = findViewById(R.id.card_tc_p2);
        tvBoardBadge = findViewById(R.id.tv_tc_board_badge);
        tvConnStatus = findViewById(R.id.tv_tc_conn_status);
        tvP1Name = findViewById(R.id.tv_tc_p1_name);
        tvP1Rank = findViewById(R.id.tv_tc_p1_rank);
        tvP1Score = findViewById(R.id.tv_tc_p1_score);
        tvP1Remaining = findViewById(R.id.tv_tc_p1_remaining);
        tvP2Name = findViewById(R.id.tv_tc_p2_name);
        tvP2Rank = findViewById(R.id.tv_tc_p2_rank);
        tvP2Score = findViewById(R.id.tv_tc_p2_score);
        tvP2Remaining = findViewById(R.id.tv_tc_p2_remaining);
        tvTurnBanner = findViewById(R.id.tv_tc_turn_banner);
        tvSubstatus = findViewById(R.id.tv_tc_substatus);
        comboView = findViewById(R.id.tc_combo_view);
        ivResultTrophy = findViewById(R.id.iv_tc_result_trophy);
        cardResultWinner = findViewById(R.id.card_tc_result_winner);
        tvResultBadge = findViewById(R.id.tv_tc_result_badge);
        tvResultRank = findViewById(R.id.tv_tc_result_rank);
        tvResultTitle = findViewById(R.id.tv_tc_result_title);
        tvResultScores = findViewById(R.id.tv_tc_result_scores);
        tvResultSubtitle = findViewById(R.id.tv_tc_result_subtitle);
        boardView = findViewById(R.id.tc_board_view);
        p1TrayView = findViewById(R.id.tc_p1_tray);
        p2TrayView = findViewById(R.id.tc_p2_tray);
        tokenFlightView = findViewById(R.id.tc_token_flight_view);

        if (p1TrayView != null) {
            p1TrayView.setAccentColor(TriangleChainBoardView.COLOR_P1_CYAN);
            p1TrayView.setInvertVertical(false);
        }
        if (p2TrayView != null) {
            p2TrayView.setAccentColor(TriangleChainBoardView.COLOR_P2_CORAL);
            p2TrayView.setInvertVertical(true);
        }

        tvBoardBadge.setText(TriangleChainBoardConfig.BOARD_COMPACT_37.equals(initialBoardSize) ? "37 PEGS" : "61 PEGS");
        boardView.setBoardSize(initialBoardSize);
        styleDarkPlayerCard(cardP1, false, TriangleChainBoardView.COLOR_P1_CYAN);
        styleDarkPlayerCard(cardP2, false, TriangleChainBoardView.COLOR_P2_CORAL);
    }

    private android.graphics.drawable.GradientDrawable cardP1Bg;
    private android.graphics.drawable.GradientDrawable cardP2Bg;

    private void styleDarkPlayerCard(LinearLayout card, boolean isTurn, int accentColor) {
        if (card == null) return;
        float d = getResources().getDisplayMetrics().density;
        android.graphics.drawable.GradientDrawable gd;
        if (card == cardP1) {
            if (cardP1Bg == null) {
                cardP1Bg = new android.graphics.drawable.GradientDrawable();
                cardP1Bg.setCornerRadius(14f * d);
                card.setBackgroundTintList(null);
                card.setBackground(cardP1Bg);
            }
            gd = cardP1Bg;
        } else if (card == cardP2) {
            if (cardP2Bg == null) {
                cardP2Bg = new android.graphics.drawable.GradientDrawable();
                cardP2Bg.setCornerRadius(14f * d);
                card.setBackgroundTintList(null);
                card.setBackground(cardP2Bg);
            }
            gd = cardP2Bg;
        } else {
            gd = new android.graphics.drawable.GradientDrawable();
            gd.setCornerRadius(14f * d);
            card.setBackgroundTintList(null);
            card.setBackground(gd);
        }
        int baseBg = Color.parseColor("#1B2336");
        gd.setColor(isTurn
                ? androidx.core.graphics.ColorUtils.blendARGB(baseBg, accentColor, 0.14f)
                : baseBg);
        gd.setStroke(Math.round((isTurn ? 2f : 1f) * d),
                isTurn ? accentColor : Color.parseColor("#2E3B56"));
    }

    private void updateSoundIcon() {
        if (btnSound == null) return;
        boolean anyOn = TriangleChainAudioManager.isSoundEnabled(this)
                || TriangleChainAudioManager.isVoiceEnabled(this)
                || TriangleChainAudioManager.isMusicEnabled(this);
        btnSound.setImageResource(anyOn ? R.drawable.ic_volume_up : R.drawable.ic_volume_off);
        btnSound.setAlpha(anyOn ? 1.0f : 0.6f);
    }

    private void showAudioSettingsDialog() {
        final String[] labels = {
                "Sound Effects",
                "Voice Announcements (DUO / TRIO / TRIANGO)",
                "Background Music",
                "Haptic Feedback"
        };
        final boolean[] checked = {
                TriangleChainAudioManager.isSoundEnabled(this),
                TriangleChainAudioManager.isVoiceEnabled(this),
                TriangleChainAudioManager.isMusicEnabled(this),
                GameAudioManager.isHapticsEnabled(this)
        };
        new MaterialAlertDialogBuilder(this)
                .setTitle("Audio & Haptics")
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> {
                    if (which == 0) {
                        TriangleChainAudioManager.setSoundEnabled(this, isChecked);
                    } else if (which == 1) {
                        TriangleChainAudioManager.setVoiceEnabled(this, isChecked);
                    } else if (which == 2) {
                        TriangleChainAudioManager.setMusicEnabled(this, isChecked);
                        if (audioManager != null) {
                            audioManager.syncMusicPlayback();
                        }
                    } else if (which == 3) {
                        GameAudioManager.setHapticsEnabled(this, isChecked);
                    }
                    updateSoundIcon();
                })
                .setPositiveButton("Done", null)
                .show();
    }

    private void setupListeners() {
        btnBack.setOnClickListener(v -> handleLeaveAttempt());
        btnBackChat.setOnClickListener(v -> finishOnce());
        if (btnOverlayHome != null) btnOverlayHome.setOnClickListener(v -> finishOnce());
        btnEndGame.setOnClickListener(v -> confirmResign());
        btnRematch.setOnClickListener(v -> triggerRematch());
        if (btnOverlayRematch != null) btnOverlayRematch.setOnClickListener(v -> triggerRematch());
        if (btnOverlayPeek != null) {
            btnOverlayPeek.setOnClickListener(v -> {
                if (layoutResultOverlay != null) layoutResultOverlay.setVisibility(View.GONE);
                layoutBottomActions.setVisibility(View.VISIBLE);
                if (btnRestoreResult != null) btnRestoreResult.setVisibility(View.VISIBLE);
            });
        }
        if (btnRestoreResult != null) {
            btnRestoreResult.setOnClickListener(v -> {
                layoutBottomActions.setVisibility(View.GONE);
                btnRestoreResult.setVisibility(View.GONE);
                if (layoutResultOverlay != null) layoutResultOverlay.setVisibility(View.VISIBLE);
            });
        }
        if (btnSound != null) {
            btnSound.setOnClickListener(v -> showAudioSettingsDialog());
        }
        if (btnHowToPlay != null) {
            btnHowToPlay.setOnClickListener(v -> showHowToPlayDialog());
        }

        boardView.setOnBandSelectedListener((startPegId, endPegId) -> {
            if (gameMode == TriangleChainLocalEngine.GameMode.BOT) {
                handleLocalBotHumanMove(startPegId, endPegId);
                return;
            }
            if (isActionInFlight || gameId == null || myUserId == null) return;
            isActionInFlight = true;
            boardView.setInteractionEnabled(false);
            String actionId = UUID.randomUUID().toString();
            TriangleChainApiClient.submitMove(this, gameId, myUserId, actionId, startPegId, endPegId,
                    new TriangleChainApiClient.ApiCallback<TriangleChainModels.SessionState>() {
                        @Override
                        public void onSuccess(TriangleChainModels.SessionState data) {
                            isActionInFlight = false;
                            if (data != null) {
                                applySessionSnapshot(data);
                            }
                        }

                        @Override
                        public void onError(String message, int httpCode, String code) {
                            isActionInFlight = false;
                            Toast.makeText(TriangleChainActivity.this, message, Toast.LENGTH_SHORT).show();
                            if (currentSession != null) {
                                applySessionSnapshot(currentSession);
                            }
                        }
                    });
        });
    }

    private void initializeSession() {
        if (gameMode == TriangleChainLocalEngine.GameMode.BOT) {
            startNewLocalBotMatch();
            return;
        }
        if (gameId != null && !gameId.trim().isEmpty()) {
            loadAndReconnectSession(gameId);
            return;
        }
        tvConnStatus.setText("Waiting for opponent");
        tvTurnBanner.setText("Challenge Sent!");
        tvSubstatus.setText("Waiting for " + (peerName != null ? peerName : "opponent") + " to accept...");
        boardView.setInteractionEnabled(false);
        startInvitationWaitLoop();
    }

    private void startInvitationWaitLoop() {
        if (invitationId == null) return;
        isSyncActive = true;
        if (syncThread != null && syncThread.isAlive()) return;
        syncThread = new Thread(() -> {
            while (isSyncActive && (gameId == null || gameId.trim().isEmpty())) {
                try {
                    TriangleChainModels.InvitationEventsResult ev =
                            TriangleChainApiClient.listenInvitationEventsSync(getApplicationContext(), invitationId, myUserId);
                    if (!isSyncActive) break;
                    if (ev != null && ev.invitation != null) {
                        String st = ev.invitation.status;
                        if ("ACCEPTED".equals(st) && ev.invitation.gameId != null) {
                            gameId = ev.invitation.gameId;
                            syncThread = null;
                            if (ev.session != null) {
                                mainHandler.post(() -> {
                                    applySessionSnapshot(ev.session);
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
                                tvSubstatus.setText("Return to chat to send another challenge.");
                                layoutBottomActions.setVisibility(View.VISIBLE);
                                btnRematch.setVisibility(View.GONE);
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
        }, "TCInviteWait");
        syncThread.setDaemon(true);
        syncThread.start();
    }

    private void loadAndReconnectSession(String targetGameId) {
        tvConnStatus.setText("Connecting...");
        TriangleChainApiClient.reconnect(this, targetGameId, myUserId, new TriangleChainApiClient.ApiCallback<TriangleChainModels.SessionState>() {
            @Override
            public void onSuccess(TriangleChainModels.SessionState data) {
                if (data != null) applySessionSnapshot(data);
                startLiveSessionLoop();
            }

            @Override
            public void onError(String message, int httpCode, String code) {
                tvConnStatus.setText("Reconnecting...");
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
                    TriangleChainModels.SessionEventsResult ev =
                            TriangleChainApiClient.listenSessionEventsSync(getApplicationContext(), gameId, myUserId, currentVersion);
                    if (!isSyncActive) break;
                    if (ev != null && ev.session != null) {
                        final boolean hasUpdate = ev.changed || ev.session.stateVersion > currentVersion;
                        mainHandler.post(() -> {
                            tvConnStatus.setText("Live");
                            tvConnStatus.setTextColor(Color.parseColor("#10B981"));
                            if (hasUpdate) {
                                applySessionSnapshot(ev.session);
                            }
                        });
                        if ("FINISHED".equals(ev.session.status)
                                || "ABANDONED".equals(ev.session.status)
                                || "EXPIRED".equals(ev.session.status)) {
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
        }, "TCSessionSync");
        syncThread.setDaemon(true);
        syncThread.start();
    }

    private void applySessionSnapshot(TriangleChainModels.SessionState session) {
        if (session == null || isFinishing() || isDestroyed()) return;
        if (session.stateVersion < currentVersion) return;

        TriangleChainFeedbackEngine.EvaluationResult eval = feedbackEngine.evaluateSnapshot(session);
        currentSession = session;
        currentVersion = Math.max(currentVersion, session.stateVersion);

        cancelTokenFlightAndPendingUi();

        tvBoardBadge.setText(TriangleChainBoardConfig.BOARD_COMPACT_37.equals(session.boardSize) ? "37 PEGS" : "61 PEGS");
        boardView.setSessionState(session);

        int p1ScoreVal = 0;
        int p2ScoreVal = 0;
        String p1Label = "Player 1";
        String p2Label = "Player 2";
        int p1Rem = session.targetScore;
        int p2Rem = session.targetScore;

        if (session.players.size() >= 2) {
            TriangleChainModels.PlayerState p1 = session.players.get(0);
            TriangleChainModels.PlayerState p2 = session.players.get(1);
            p1ScoreVal = p1.score;
            p2ScoreVal = p2.score;
            if (gameMode == TriangleChainLocalEngine.GameMode.BOT) {
                p1Label = "You";
                p2Label = "AI Bot (" + botDifficulty.displayName + ")";
            } else {
                p1Label = p1.userId.equals(myUserId) ? p1.name + " (You)" : p1.name;
                p2Label = p2.userId.equals(myUserId) ? p2.name + " (You)" : p2.name;
            }

            int[] ranks = TriangleChainFeedbackEngine.computeRanks(p1ScoreVal, p2ScoreVal);
            tvP1Name.setText(p1Label);
            tvP1Score.setText(p1ScoreVal + " / " + session.targetScore);
            if (tvP1Rank != null) tvP1Rank.setText("#" + ranks[0]);
            p1Rem = Math.max(0, session.targetScore - p1ScoreVal);
            if (tvP1Remaining != null) tvP1Remaining.setText(p1Rem + " left");
            if (p1TrayView != null) p1TrayView.setRemainingCount(p1Rem);

            tvP2Name.setText(p2Label);
            tvP2Score.setText(p2ScoreVal + " / " + session.targetScore);
            if (tvP2Rank != null) tvP2Rank.setText("#" + ranks[1]);
            p2Rem = Math.max(0, session.targetScore - p2ScoreVal);
            if (tvP2Remaining != null) tvP2Remaining.setText(p2Rem + " left");
            if (p2TrayView != null) p2TrayView.setRemainingCount(p2Rem);

            boolean isActive = "ACTIVE".equals(session.status);
            boolean p1Turn = isActive && p1.userId.equals(session.currentTurnPlayerId);
            boolean p2Turn = isActive && p2.userId.equals(session.currentTurnPlayerId);
            styleDarkPlayerCard(cardP1, p1Turn, TriangleChainBoardView.COLOR_P1_CYAN);
            styleDarkPlayerCard(cardP2, p2Turn, TriangleChainBoardView.COLOR_P2_CORAL);
            if (p1TrayView != null) p1TrayView.setActiveTurn(p1Turn);
            if (p2TrayView != null) p2TrayView.setActiveTurn(p2Turn);
        }

        boolean startedTokenFlight = tryLaunchTokenFlight(session, eval, p1Rem, p2Rem, p1Label, p2Label, p1ScoreVal, p2ScoreVal);
        if (!startedTokenFlight) {
            if (eval.isNewBandPlaced || !eval.newlyClaimedTriangleIds.isEmpty()) {
                boardView.animateAuthoritativeUpdate(eval.newlyClaimedTriangleIds, eval.isNewBandPlaced);
            }
            if (audioManager != null && eval.event != TriangleChainFeedbackEngine.FeedbackEvent.NONE
                    && eval.event != TriangleChainFeedbackEngine.FeedbackEvent.BASELINE_SYNC) {
                audioManager.dispatchFeedback(eval.event);
            }
            showComboFeedback(eval);
            applyTurnAndResultUi(session, p1Label, p2Label, p1ScoreVal, p2ScoreVal, false);
        } else {
            if (eval.isNewBandPlaced) {
                boardView.animateAuthoritativeUpdate(null, true);
            }
            if (audioManager != null && eval.isNewBandPlaced) {
                audioManager.dispatchFeedback(TriangleChainFeedbackEngine.FeedbackEvent.BAND_PLACED);
            }
            applyTurnAndResultUi(session, p1Label, p2Label, p1ScoreVal, p2ScoreVal, true);
        }
    }

    private void cancelTokenFlightAndPendingUi() {
        isTokenFlightActive = false;
        if (pendingWinOverlayRunnable != null) {
            mainHandler.removeCallbacks(pendingWinOverlayRunnable);
            pendingWinOverlayRunnable = null;
        }
        if (tokenFlightView != null) {
            tokenFlightView.cancelAll();
        }
        if (p1TrayView != null) p1TrayView.setInFlightHiddenSlots(null);
        if (p2TrayView != null) p2TrayView.setInFlightHiddenSlots(null);
        if (boardView != null) boardView.setInFlightHiddenTriangles(null);
    }

    private boolean tryLaunchTokenFlight(
            TriangleChainModels.SessionState session,
            TriangleChainFeedbackEngine.EvaluationResult eval,
            int p1Rem,
            int p2Rem,
            String p1Label,
            String p2Label,
            int p1ScoreVal,
            int p2ScoreVal) {

        if (tokenFlightView == null || eval == null) return false;
        if (eval.event == TriangleChainFeedbackEngine.FeedbackEvent.BASELINE_SYNC) return false;
        if (eval.newlyClaimedTriangleIds == null || eval.newlyClaimedTriangleIds.isEmpty()) return false;
        if (eval.scoringPlayerIndex < 0) return false;

        boolean isP1 = eval.scoringPlayerIndex == 0;
        TriangleChainTokenTrayView sourceTray = isP1 ? p1TrayView : p2TrayView;
        if (sourceTray == null || sourceTray.getWidth() <= 4 || boardView.getWidth() <= 4) return false;

        int currentRem = isP1 ? p1Rem : p2Rem;
        int claimedCount = eval.newlyClaimedTriangleIds.size();
        int prevRem = Math.min(TriangleChainTokenTrayView.TOTAL_TOKENS, currentRem + claimedCount);
        int color = isP1 ? TriangleChainBoardView.COLOR_P1_CYAN : TriangleChainBoardView.COLOR_P2_CORAL;
        float startArm = sourceTray.getTokenArmPx();
        float endArm = boardView.getTriangleTokenArmPx();

        java.util.List<TriangleChainTokenFlightView.FlightSpec> specs = new java.util.ArrayList<>();
        java.util.Set<Integer> hiddenSlots = new java.util.HashSet<>();
        int[] startXY = new int[2];
        int[] endXY = new int[2];

        int slotStep = 0;
        for (Integer triId : eval.newlyClaimedTriangleIds) {
            int slotIdx = TriangleChainTokenTrayView.getConsumedSlotIndex(prevRem, slotStep, isP1);
            slotStep++;
            if (sourceTray.getSlotCenterInWindow(slotIdx, startXY)
                    && boardView.getTriangleCenterInWindow(triId, endXY)) {
                hiddenSlots.add(slotIdx);
                specs.add(new TriangleChainTokenFlightView.FlightSpec(
                        startXY[0], startXY[1], endXY[0], endXY[1],
                        startArm, endArm, color, isP1));
            }
        }
        if (specs.isEmpty()) return false;

        isTokenFlightActive = true;
        boardView.setInteractionEnabled(false);
        sourceTray.setInFlightHiddenSlots(hiddenSlots);
        boardView.setInFlightHiddenTriangles(eval.newlyClaimedTriangleIds);
        if (audioManager != null) {
            audioManager.playTokenLaunch();
        }

        final String expectedId = session.id;
        final int expectedVer = session.stateVersion;
        tokenFlightView.launchFlights(specs, () -> {
            if (isFinishing() || isDestroyed()) return;
            if (currentSession == null || !expectedId.equals(currentSession.id)
                    || currentSession.stateVersion != expectedVer) {
                return;
            }
            isTokenFlightActive = false;
            sourceTray.setInFlightHiddenSlots(null);
            boardView.setInFlightHiddenTriangles(null);
            boardView.animateAuthoritativeUpdate(eval.newlyClaimedTriangleIds, false);

            if (audioManager != null) {
                audioManager.playTokenLand();
                if (eval.event != TriangleChainFeedbackEngine.FeedbackEvent.NONE
                        && eval.event != TriangleChainFeedbackEngine.FeedbackEvent.BAND_PLACED
                        && eval.event != TriangleChainFeedbackEngine.FeedbackEvent.CLAIM_SINGLE) {
                    audioManager.dispatchFeedback(eval.event);
                }
            }
            showComboFeedback(eval);

            if ("ACTIVE".equals(session.status)) {
                boolean isMyTurn = myUserId != null && myUserId.equals(session.currentTurnPlayerId);
                boardView.setInteractionEnabled(isMyTurn && !isActionInFlight && !isBotThinking);
                if (gameMode == TriangleChainLocalEngine.GameMode.BOT
                        && TriangleChainLocalEngine.BOT_USER_ID.equals(session.currentTurnPlayerId)
                        && !isBotThinking) {
                    scheduleBotTurn(session.id, session.stateVersion, true);
                }
            } else {
                pendingWinOverlayRunnable = () -> {
                    pendingWinOverlayRunnable = null;
                    if (!isFinishing() && !isDestroyed() && currentSession != null
                            && expectedId.equals(currentSession.id)) {
                        applyTurnAndResultUi(session, p1Label, p2Label, p1ScoreVal, p2ScoreVal, false);
                    }
                };
                mainHandler.postDelayed(pendingWinOverlayRunnable, WIN_OVERLAY_AFTER_FLIGHT_DELAY_MS);
            }
        });
        return true;
    }

    private void applyTurnAndResultUi(
            TriangleChainModels.SessionState session,
            String p1Label,
            String p2Label,
            int p1ScoreVal,
            int p2ScoreVal,
            boolean deferResultOverlay) {

        if ("ACTIVE".equals(session.status)) {
            boolean isMyTurn = myUserId != null && myUserId.equals(session.currentTurnPlayerId);
            boardView.setInteractionEnabled(isMyTurn && !isActionInFlight && !isTokenFlightActive);
            layoutBottomActions.setVisibility(View.GONE);
            if (btnRestoreResult != null) btnRestoreResult.setVisibility(View.GONE);
            if (layoutResultOverlay != null) layoutResultOverlay.setVisibility(View.GONE);
            btnEndGame.setVisibility(View.VISIBLE);
            if (isMyTurn) {
                tvTurnBanner.setText("Your Turn — Stretch a 4-Peg Band");
                tvSubstatus.setText("Tap or drag 2 pegs 3 steps apart (must cover >= 1 new segment)");
            } else if (gameMode == TriangleChainLocalEngine.GameMode.BOT) {
                tvTurnBanner.setText("AI Bot Thinking...");
                tvSubstatus.setText("Difficulty: " + botDifficulty.displayName);
            } else {
                tvTurnBanner.setText("Opponent's Turn");
                tvSubstatus.setText("Waiting for opponent's move...");
            }
        } else {
            boardView.setInteractionEnabled(false);
            btnEndGame.setVisibility(View.GONE);
            if (deferResultOverlay) {
                return;
            }
            // Keep bottom action bar hidden when result overlay is present so Replay/Home are never duplicated
            layoutBottomActions.setVisibility(layoutResultOverlay != null ? View.GONE : View.VISIBLE);
            btnRematch.setVisibility(View.VISIBLE);

            boolean isAbandoned = "ABANDONED".equals(session.status);
            String titleText;
            String badgeText;
            String rankText = "#1 PLACE";
            String subtitleText;
            boolean showTrophy = false;
            int strokeAccent = TriangleChainBoardView.COLOR_P1_CYAN;

            if (session.isDraw) {
                badgeText = "MATCH DRAW";
                rankText = "TIED";
                titleText = "Match Draw!";
                subtitleText = "No more valid moves remaining.";
                strokeAccent = Color.parseColor("#64748B");
                tvTurnBanner.setText("Match Draw!");
                tvSubstatus.setText(subtitleText);
            } else if (session.winnerId != null) {
                boolean iWon = session.winnerId.equals(myUserId);
                boolean p1Won = !session.players.isEmpty() && session.winnerId.equals(session.players.get(0).userId);
                strokeAccent = p1Won ? TriangleChainBoardView.COLOR_P1_CYAN : TriangleChainBoardView.COLOR_P2_CORAL;
                showTrophy = true;
                badgeText = iWon ? "WINNER" : "OPPONENT WON";
                titleText = iWon ? "You Won!" : ((p1Won ? p1Label : p2Label) + " Won");
                subtitleText = isAbandoned
                        ? "Match ended by resignation"
                        : ("First to " + session.targetScore + " triangles");
                tvTurnBanner.setText(titleText);
                tvSubstatus.setText(isAbandoned ? "Match ended by resignation."
                        : "First to " + session.targetScore + " triangles!");
                GameUiHelper.pulseWin(tvTurnBanner);
            } else {
                badgeText = "MATCH ENDED";
                rankText = "FINISHED";
                titleText = "Match Ended";
                subtitleText = "Session closed.";
                strokeAccent = Color.parseColor("#64748B");
                tvTurnBanner.setText("Match Ended");
                tvSubstatus.setText("Session closed.");
            }

            if (layoutResultOverlay != null) {
                if (tvResultBadge != null) {
                    tvResultBadge.setText(badgeText);
                    tvResultBadge.setTextColor(showTrophy ? Color.parseColor("#FBBF24") : Color.parseColor("#CBD5E1"));
                }
                if (ivResultTrophy != null) {
                    ivResultTrophy.setVisibility(showTrophy ? View.VISIBLE : View.GONE);
                }
                if (cardResultWinner != null) {
                    cardResultWinner.setStrokeColor(strokeAccent);
                }
                if (tvResultRank != null) tvResultRank.setText(rankText);
                if (tvResultTitle != null) tvResultTitle.setText(titleText);
                if (tvResultScores != null) {
                    tvResultScores.setText(p1Label + ": " + p1ScoreVal + "  ·  " + p2Label + ": " + p2ScoreVal);
                }
                if (tvResultSubtitle != null) tvResultSubtitle.setText(subtitleText);

                if (layoutResultOverlay.getVisibility() != View.VISIBLE) {
                    layoutResultOverlay.setAlpha(0f);
                    layoutResultOverlay.setScaleX(0.92f);
                    layoutResultOverlay.setScaleY(0.92f);
                    layoutResultOverlay.setVisibility(View.VISIBLE);
                    layoutResultOverlay.animate()
                            .alpha(1f).scaleX(1f).scaleY(1f)
                            .setDuration(260)
                            .start();
                    if (!session.isDraw && session.winnerId != null && !isAbandoned) {
                        GameAudioManager.performHaptic(boardView, GameAudioManager.HapticEvent.WIN_CONFIRM);
                        if (confettiOverlay != null) confettiOverlay.launchBurst();
                    }
                }
            }
        }
    }

    private void showComboFeedback(TriangleChainFeedbackEngine.EvaluationResult eval) {
        if (comboView == null || eval == null) return;
        String text = null;
        boolean isTriango = false;
        int accent = TriangleChainBoardView.COLOR_P1_CYAN;
        if (eval.event == TriangleChainFeedbackEngine.FeedbackEvent.COMBO_DUO) {
            text = "DUO";
            accent = eval.scoringPlayerIndex == 1 ? TriangleChainBoardView.COLOR_P2_CORAL : TriangleChainBoardView.COLOR_P1_CYAN;
        } else if (eval.event == TriangleChainFeedbackEngine.FeedbackEvent.COMBO_TRIO) {
            text = "TRIO";
            accent = eval.scoringPlayerIndex == 1 ? TriangleChainBoardView.COLOR_P2_CORAL : TriangleChainBoardView.COLOR_P1_CYAN;
        } else if (eval.event == TriangleChainFeedbackEngine.FeedbackEvent.WIN_TRIANGO) {
            text = "TRIANGO";
            isTriango = true;
            accent = eval.scoringPlayerIndex == 1 ? TriangleChainBoardView.COLOR_P2_CORAL : TriangleChainBoardView.COLOR_P1_CYAN;
        }
        if (text == null) return;

        // Position using translationX/Y without mutating LayoutParams or toggling GONE (prevents mid-turn layout shifts)
        float d = getResources().getDisplayMetrics().density;
        View parentView = (View) comboView.getParent();
        int pw = parentView != null ? parentView.getWidth() : 0;
        int ph = parentView != null ? parentView.getHeight() : 0;
        if (eval.scoringPlayerIndex == 1 && pw > 0 && ph > 0) {
            comboView.setTranslationX(Math.max(0f, pw - comboView.getWidth() - 18f * d));
            comboView.setTranslationY(Math.max(0f, ph - comboView.getHeight() - 190f * d));
        } else {
            comboView.setTranslationX(14f * d);
            comboView.setTranslationY(225f * d);
        }
        comboView.configure(text, accent, isTriango);

        comboView.animate().cancel();
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) {
            comboView.setAlpha(1f);
            comboView.setScaleX(1f);
            comboView.setScaleY(1f);
            comboView.setVisibility(View.VISIBLE);
            comboView.postDelayed(() -> {
                if (comboView != null) comboView.setVisibility(View.INVISIBLE);
            }, 900);
            return;
        }
        comboView.setAlpha(0f);
        comboView.setScaleX(0.6f);
        comboView.setScaleY(0.6f);
        comboView.setVisibility(View.VISIBLE);
        comboView.animate()
                .alpha(1f).scaleX(1.08f).scaleY(1.08f)
                .setDuration(220)
                .withEndAction(() -> {
                    if (comboView == null) return;
                    comboView.animate()
                            .alpha(0f).scaleX(0.95f).scaleY(0.95f)
                            .setStartDelay(1200)
                            .setDuration(260)
                            .withEndAction(() -> {
                                if (comboView != null) comboView.setVisibility(View.INVISIBLE);
                            })
                            .start();
                })
                .start();
    }

    private void showHowToPlayDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("How to Play Triangle Chain")
                .setMessage("• Take turns placing a 4-peg straight band (3 unit steps) across the hex board.\n\n"
                        + "• Every band must cover at least one uncovered unit segment.\n\n"
                        + "• Complete 1, 2 (DUO), or 3 (TRIO) unit triangles in a single move to claim them.\n\n"
                        + "• First player to claim " + TriangleChainBoardConfig.TARGET_SCORE + " triangles wins!")
                .setPositiveButton("Got It", null)
                .show();
    }

    private void startNewLocalBotMatch() {
        cancelPendingBotTurn();
        cancelTokenFlightAndPendingUi();
        isActionInFlight = false;
        isBotThinking = false;
        currentVersion = 0;
        TriangleChainModels.SessionState fresh = TriangleChainLocalEngine.createBotSession(
                myUserId,
                myName != null ? myName : "You",
                botDifficulty,
                initialBoardSize);
        gameId = fresh.id;
        feedbackEngine.resetForNewSession(fresh.id);
        if (confettiOverlay != null) confettiOverlay.stop();
        if (btnRestoreResult != null) btnRestoreResult.setVisibility(View.GONE);
        if (layoutResultOverlay != null) layoutResultOverlay.setVisibility(View.GONE);
        if (comboView != null) {
            comboView.animate().cancel();
            comboView.setVisibility(View.GONE);
        }
        tvConnStatus.setText("Offline Bot · " + botDifficulty.displayName);
        tvConnStatus.setTextColor(Color.parseColor("#38BDF8"));
        applySessionSnapshot(fresh);
    }

    private void handleLocalBotHumanMove(int startPegId, int endPegId) {
        if (isActionInFlight || isBotThinking || isTokenFlightActive || currentSession == null) return;
        if (!"ACTIVE".equals(currentSession.status)) return;
        if (!myUserId.equals(currentSession.currentTurnPlayerId)) return;

        TriangleChainModels.SessionState next = TriangleChainLocalEngine.applyMove(
                currentSession, myUserId, startPegId, endPegId);
        if (next == null) {
            Toast.makeText(this, "Invalid move — pick 2 pegs 3 steps apart covering a new segment", Toast.LENGTH_SHORT).show();
            applySessionSnapshot(currentSession);
            return;
        }
        applySessionSnapshot(next);
        if ("ACTIVE".equals(next.status)
                && TriangleChainLocalEngine.BOT_USER_ID.equals(next.currentTurnPlayerId)
                && !isTokenFlightActive) {
            scheduleBotTurn(next.id, next.stateVersion, false);
        }
    }

    private void scheduleBotTurn(String expectedSessionId, int expectedVersion, boolean afterClaimFlight) {
        cancelPendingBotTurn();
        if (!isActivityActive || isFinishing() || isDestroyed()) return;
        isBotThinking = true;
        final TriangleChainModels.SessionState snapshot = TriangleChainLocalEngine.copySession(currentSession);
        final long startMs = android.os.SystemClock.uptimeMillis();
        final long targetDelayMs = afterClaimFlight ? BOT_THINK_AFTER_CLAIM_MS : BOT_THINK_NORMAL_MS;

        botExecutor.execute(() -> {
            TriangleChainBotEngine.BotMove move = botEngine.chooseMove(snapshot, botDifficulty);
            long elapsed = android.os.SystemClock.uptimeMillis() - startMs;
            long remainingDelay = Math.max(0L, targetDelayMs - elapsed);

            Runnable applyRunnable = () -> {
                pendingBotRunnable = null;
                isBotThinking = false;
                if (!isActivityActive || isFinishing() || isDestroyed() || isTokenFlightActive) return;
                if (gameMode != TriangleChainLocalEngine.GameMode.BOT) return;
                if (currentSession == null || !"ACTIVE".equals(currentSession.status)) return;
                if (!expectedSessionId.equals(currentSession.id) || currentSession.stateVersion != expectedVersion) return;
                if (!TriangleChainLocalEngine.BOT_USER_ID.equals(currentSession.currentTurnPlayerId)) return;
                if (move == null) return;

                TriangleChainModels.SessionState afterBot = TriangleChainLocalEngine.applyMove(
                        currentSession, TriangleChainLocalEngine.BOT_USER_ID, move.startPegId, move.endPegId);
                if (afterBot != null) {
                    applySessionSnapshot(afterBot);
                }
            };
            pendingBotRunnable = applyRunnable;
            mainHandler.postDelayed(applyRunnable, remainingDelay);
        });
    }

    private void cancelPendingBotTurn() {
        isBotThinking = false;
        if (pendingBotRunnable != null) {
            mainHandler.removeCallbacks(pendingBotRunnable);
            pendingBotRunnable = null;
        }
    }

    private void finishOnce() {
        if (isHomeExitTriggered || isFinishing() || isDestroyed()) return;
        isHomeExitTriggered = true;
        cancelPendingBotTurn();
        finish();
    }

    private void triggerRematch() {
        if (isRematchInFlight || isHomeExitTriggered || isFinishing() || isDestroyed()) return;
        if (gameMode == TriangleChainLocalEngine.GameMode.BOT) {
            isRematchInFlight = true;
            if (btnOverlayRematch != null) btnOverlayRematch.setEnabled(false);
            btnRematch.setEnabled(false);
            startNewLocalBotMatch();
            isRematchInFlight = false;
            if (btnOverlayRematch != null) btnOverlayRematch.setEnabled(true);
            btnRematch.setEnabled(true);
            return;
        }
        if (gameId == null || myUserId == null) return;
        isRematchInFlight = true;
        btnRematch.setEnabled(false);
        if (btnOverlayRematch != null) btnOverlayRematch.setEnabled(false);
        TriangleChainApiClient.rematch(this, gameId, myUserId, new TriangleChainApiClient.ApiCallback<TriangleChainModels.SessionState>() {
            @Override
            public void onSuccess(TriangleChainModels.SessionState data) {
                isRematchInFlight = false;
                btnRematch.setEnabled(true);
                if (btnOverlayRematch != null) btnOverlayRematch.setEnabled(true);
                if (data != null && data.id != null) {
                    gameId = data.id;
                    currentVersion = 0;
                    feedbackEngine.resetForNewSession(data.id);
                    if (confettiOverlay != null) confettiOverlay.stop();
                    if (btnRestoreResult != null) btnRestoreResult.setVisibility(View.GONE);
                    if (layoutResultOverlay != null) layoutResultOverlay.setVisibility(View.GONE);
                    if (comboView != null) {
                        comboView.animate().cancel();
                        comboView.setVisibility(View.INVISIBLE);
                    }
                    applySessionSnapshot(data);
                    startLiveSessionLoop();
                }
            }

            @Override
            public void onError(String message, int httpCode, String code) {
                isRematchInFlight = false;
                btnRematch.setEnabled(true);
                if (btnOverlayRematch != null) btnOverlayRematch.setEnabled(true);
                Toast.makeText(TriangleChainActivity.this, message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void handleLeaveAttempt() {
        if (currentSession != null && "ACTIVE".equals(currentSession.status)) {
            confirmResign();
        } else {
            finish();
        }
    }

    private void confirmResign() {
        if (gameId == null || currentSession == null || !"ACTIVE".equals(currentSession.status)) {
            finish();
            return;
        }
        if (gameMode == TriangleChainLocalEngine.GameMode.BOT) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Exit AI Bot Match?")
                    .setMessage("Leaving now ends your current AI Bot match and returns to chat.")
                    .setPositiveButton("Exit Match", (d, w) -> {
                        cancelPendingBotTurn();
                        finish();
                    })
                    .setNegativeButton("Keep Playing", null)
                    .show();
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("End Triangle Chain Match?")
                .setMessage("Leaving an active match forfeits the game to your opponent.")
                .setPositiveButton("Resign & Exit", (d, w) -> {
                    TriangleChainApiClient.resign(this, gameId, myUserId, new TriangleChainApiClient.ApiCallback<TriangleChainModels.SessionState>() {
                        @Override public void onSuccess(TriangleChainModels.SessionState data) { finish(); }
                        @Override public void onError(String message, int httpCode, String code) { finish(); }
                    });
                })
                .setNegativeButton("Keep Playing", null)
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (audioManager != null) {
            audioManager.onActivityResumed();
        }
        if (p1TrayView != null) p1TrayView.restartGlowIfNeeded();
        if (p2TrayView != null) p2TrayView.restartGlowIfNeeded();
        if (boardView != null) boardView.restartPulseIfNeeded();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (audioManager != null) {
            audioManager.onActivityPaused();
        }
        if (p1TrayView != null) p1TrayView.stopGlowAnimator();
        if (p2TrayView != null) p2TrayView.stopGlowAnimator();
    }

    @Override
    protected void onStart() {
        super.onStart();
        isActivityActive = true;
    }

    @Override
    protected void onStop() {
        super.onStop();
        isActivityActive = false;
        cancelPendingBotTurn();
        cancelTokenFlightAndPendingUi();
        isSyncActive = false;
        if (audioManager != null) {
            audioManager.stopPlayback();
        }
        if (syncThread != null) {
            syncThread.interrupt();
            syncThread = null;
        }
        if (gameMode == TriangleChainLocalEngine.GameMode.MULTIPLAYER
                && gameId != null && currentSession != null && "ACTIVE".equals(currentSession.status)) {
            TriangleChainApiClient.notifyDisconnectBestEffort(getApplicationContext(), gameId, myUserId);
        }
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        isActivityActive = true;
        if (gameMode == TriangleChainLocalEngine.GameMode.BOT) {
            if (currentSession != null && "ACTIVE".equals(currentSession.status)
                    && TriangleChainLocalEngine.BOT_USER_ID.equals(currentSession.currentTurnPlayerId)
                    && !isBotThinking && !isTokenFlightActive) {
                scheduleBotTurn(currentSession.id, currentSession.stateVersion, false);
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
        isActivityActive = false;
        cancelPendingBotTurn();
        cancelTokenFlightAndPendingUi();
        if (p1TrayView != null) p1TrayView.stopGlowAnimator();
        if (p2TrayView != null) p2TrayView.stopGlowAnimator();
        botExecutor.shutdownNow();
        isSyncActive = false;
        if (audioManager != null) {
            audioManager.release();
            audioManager = null;
        }
        if (syncThread != null) {
            syncThread.interrupt();
            syncThread = null;
        }
    }
}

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
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.zez.app.R;
import com.zez.app.games.GameUiHelper;
import com.zez.app.theme.ThemeManager;

import java.util.UUID;

public class TriangleChainActivity extends AppCompatActivity {

    public static final String EXTRA_INVITATION_ID = "extra_tc_invitation_id";
    public static final String EXTRA_GAME_ID = "extra_tc_game_id";
    public static final String EXTRA_MY_USER_ID = "extra_tc_my_user_id";
    public static final String EXTRA_PEER_NAME = "extra_tc_peer_name";
    public static final String EXTRA_BOARD_SIZE = "extra_tc_board_size";

    private ImageButton btnBack;
    private MaterialButton btnEndGame;
    private MaterialButton btnRematch;
    private MaterialButton btnBackChat;
    private LinearLayout layoutBottomActions;
    private LinearLayout cardP1;
    private LinearLayout cardP2;
    private TextView tvBoardBadge;
    private TextView tvConnStatus;
    private TextView tvP1Name;
    private TextView tvP1Score;
    private TextView tvP2Name;
    private TextView tvP2Score;
    private TextView tvTurnBanner;
    private TextView tvSubstatus;
    private TriangleChainBoardView boardView;

    private String invitationId;
    private String gameId;
    private String myUserId;
    private String peerName;
    private String initialBoardSize;

    private volatile TriangleChainModels.SessionState currentSession;
    private volatile int currentVersion = 0;
    private volatile boolean isSyncActive = false;
    private volatile boolean isActionInFlight = false;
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
        peerName = intent.getStringExtra(EXTRA_PEER_NAME);
        initialBoardSize = TriangleChainBoardConfig.normalizeBoardSize(intent.getStringExtra(EXTRA_BOARD_SIZE));

        bindViews();
        setupListeners();
        initializeSession();
    }

    private void bindViews() {
        btnBack = findViewById(R.id.btn_tc_back);
        btnEndGame = findViewById(R.id.btn_tc_end_game);
        btnRematch = findViewById(R.id.btn_tc_rematch);
        btnBackChat = findViewById(R.id.btn_tc_back_chat);
        layoutBottomActions = findViewById(R.id.layout_tc_bottom_actions);
        cardP1 = findViewById(R.id.card_tc_p1);
        cardP2 = findViewById(R.id.card_tc_p2);
        tvBoardBadge = findViewById(R.id.tv_tc_board_badge);
        tvConnStatus = findViewById(R.id.tv_tc_conn_status);
        tvP1Name = findViewById(R.id.tv_tc_p1_name);
        tvP1Score = findViewById(R.id.tv_tc_p1_score);
        tvP2Name = findViewById(R.id.tv_tc_p2_name);
        tvP2Score = findViewById(R.id.tv_tc_p2_score);
        tvTurnBanner = findViewById(R.id.tv_tc_turn_banner);
        tvSubstatus = findViewById(R.id.tv_tc_substatus);
        boardView = findViewById(R.id.tc_board_view);

        tvBoardBadge.setText(TriangleChainBoardConfig.BOARD_COMPACT_37.equals(initialBoardSize) ? "37 PEGS" : "61 PEGS");
        GameUiHelper.stylePlayerCard(cardP1, false, Color.parseColor("#2563EB"));
        GameUiHelper.stylePlayerCard(cardP2, false, Color.parseColor("#EF4444"));
    }

    private void setupListeners() {
        btnBack.setOnClickListener(v -> handleLeaveAttempt());
        btnBackChat.setOnClickListener(v -> finish());
        btnEndGame.setOnClickListener(v -> confirmResign());
        btnRematch.setOnClickListener(v -> triggerRematch());

        boardView.setOnBandSelectedListener((startPegId, endPegId) -> {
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
        currentSession = session;
        currentVersion = Math.max(currentVersion, session.stateVersion);

        tvBoardBadge.setText(TriangleChainBoardConfig.BOARD_COMPACT_37.equals(session.boardSize) ? "37 PEGS" : "61 PEGS");
        boardView.setSessionState(session);

        if (session.players.size() >= 2) {
            TriangleChainModels.PlayerState p1 = session.players.get(0);
            TriangleChainModels.PlayerState p2 = session.players.get(1);
            tvP1Name.setText(p1.userId.equals(myUserId) ? p1.name + " (You)" : p1.name);
            tvP1Score.setText(p1.score + " / " + session.targetScore);
            tvP2Name.setText(p2.userId.equals(myUserId) ? p2.name + " (You)" : p2.name);
            tvP2Score.setText(p2.score + " / " + session.targetScore);

            boolean isActive = "ACTIVE".equals(session.status);
            boolean p1Turn = isActive && p1.userId.equals(session.currentTurnPlayerId);
            boolean p2Turn = isActive && p2.userId.equals(session.currentTurnPlayerId);
            GameUiHelper.stylePlayerCard(cardP1, p1Turn, Color.parseColor("#2563EB"));
            GameUiHelper.stylePlayerCard(cardP2, p2Turn, Color.parseColor("#EF4444"));
        }

        if ("ACTIVE".equals(session.status)) {
            boolean isMyTurn = myUserId != null && myUserId.equals(session.currentTurnPlayerId);
            boardView.setInteractionEnabled(isMyTurn && !isActionInFlight);
            layoutBottomActions.setVisibility(View.GONE);
            btnEndGame.setVisibility(View.VISIBLE);
            if (isMyTurn) {
                tvTurnBanner.setText("Your Turn — Stretch a 4-Peg Band");
                tvSubstatus.setText("Drag or tap 2 pegs 3 steps apart (must cover >= 1 new segment)");
            } else {
                tvTurnBanner.setText("Opponent's Turn");
                tvSubstatus.setText("Waiting for opponent's move...");
            }
        } else {
            boardView.setInteractionEnabled(false);
            btnEndGame.setVisibility(View.GONE);
            layoutBottomActions.setVisibility(View.VISIBLE);
            btnRematch.setVisibility(View.VISIBLE);

            if (session.isDraw) {
                tvTurnBanner.setText("Match Draw!");
                tvSubstatus.setText("No more valid moves remaining.");
            } else if (session.winnerId != null) {
                boolean iWon = session.winnerId.equals(myUserId);
                tvTurnBanner.setText(iWon ? "You Won!" : "Opponent Won");
                tvSubstatus.setText("ABANDONED".equals(session.status) ? "Match ended by resignation."
                        : "First to " + session.targetScore + " triangles!");
                GameUiHelper.pulseWin(tvTurnBanner);
            } else {
                tvTurnBanner.setText("Match Ended");
                tvSubstatus.setText("Session closed.");
            }
        }
    }

    private void triggerRematch() {
        if (gameId == null || myUserId == null) return;
        btnRematch.setEnabled(false);
        TriangleChainApiClient.rematch(this, gameId, myUserId, new TriangleChainApiClient.ApiCallback<TriangleChainModels.SessionState>() {
            @Override
            public void onSuccess(TriangleChainModels.SessionState data) {
                btnRematch.setEnabled(true);
                if (data != null && data.id != null) {
                    gameId = data.id;
                    currentVersion = 0;
                    applySessionSnapshot(data);
                    startLiveSessionLoop();
                }
            }

            @Override
            public void onError(String message, int httpCode, String code) {
                btnRematch.setEnabled(true);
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
        new AlertDialog.Builder(this)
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
    protected void onStop() {
        super.onStop();
        isSyncActive = false;
        if (syncThread != null) {
            syncThread.interrupt();
            syncThread = null;
        }
        if (gameId != null && currentSession != null && "ACTIVE".equals(currentSession.status)) {
            TriangleChainApiClient.notifyDisconnectBestEffort(getApplicationContext(), gameId, myUserId);
        }
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        if (gameId != null) {
            loadAndReconnectSession(gameId);
        } else if (invitationId != null) {
            startInvitationWaitLoop();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        isSyncActive = false;
        if (syncThread != null) {
            syncThread.interrupt();
            syncThread = null;
        }
    }
}

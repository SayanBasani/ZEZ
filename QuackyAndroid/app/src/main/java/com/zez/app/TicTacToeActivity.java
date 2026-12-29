package com.zez.app;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import androidx.appcompat.app.AppCompatActivity;

import com.zez.app.games.ConfettiOverlayView;
import com.zez.app.games.GameAudioManager;
import com.zez.app.games.tictactoe.TicTacToeBotEngine;
import com.zez.app.games.tictactoe.TicTacToeCellView;
import com.zez.app.games.tictactoe.TicTacToeLocalEngine;
import com.zez.app.games.tictactoe.TicTacToeWinningLineView;
import com.zez.app.games.trianglechain.TriangleChainLocalEngine;
import com.zez.app.util.ChatApiClient;
import com.zez.app.util.ChatPreferencesHelper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class TicTacToeActivity extends AppCompatActivity {

    public static final String EXTRA_GAME_ID = "extra_game_id";
    public static final String EXTRA_CONVERSATION_ID = "extra_conversation_id";
    public static final String EXTRA_HOST_ID = "extra_host_id";
    public static final String EXTRA_HOST_NAME = "extra_host_name";
    public static final String EXTRA_GUEST_ID = "extra_guest_id";
    public static final String EXTRA_GUEST_NAME = "extra_guest_name";
    public static final String EXTRA_GAME_MODE = "extra_ttt_game_mode";
    public static final String EXTRA_BOT_DIFFICULTY = "extra_ttt_bot_difficulty";
    public static final String RESULT_GAME_ENDED = "result_game_ended";
    public static final String RESULT_GAME_ID = "result_game_id";
    public static final String RESULT_GAME_SUMMARY = "result_game_summary";

    private static final long HUMAN_PLACE_ANIM_MS = 240L;
    private static final long BOT_THINK_DELAY_MS = 1050L;

    private final TicTacToeCellView[] cells = new TicTacToeCellView[9];
    private LinearLayout cardPlayerX;
    private LinearLayout cardPlayerO;
    private TextView tvXSymbol;
    private TextView tvOSymbol;
    private TextView tvXName;
    private TextView tvOName;
    private TextView tvXScore;
    private TextView tvOScore;
    private int xAccentColor;
    private int oAccentColor;
    private int winAccentColor;
    private TextView tvDrawsScore;
    private TextView tvRound;
    private TextView tvStatus;
    private TextView tvSubstatus;
    private ProgressBar pbBotThinking;
    private ImageButton btnSound;
    private ConfettiOverlayView confettiOverlay;
    private Button btnRematch;
    private Button btnFinish;
    private TextView btnEndGame;
    private TextView tvModeBadge;
    private LinearLayout gridBoard;
    private TicTacToeWinningLineView winningLineView;

    private String gameId;
    private String conversationId;
    private String myUserId;
    private String myName;
    private String extraHostId;
    private String extraHostName;
    private String extraGuestId;
    private String extraGuestName;
    private TicTacToeLocalEngine.GameMode gameMode = TicTacToeLocalEngine.GameMode.MULTIPLAYER;
    private TriangleChainLocalEngine.BotDifficulty botDifficulty = TriangleChainLocalEngine.BotDifficulty.MEDIUM;

    private final TicTacToeBotEngine botEngine = new TicTacToeBotEngine();
    private final ExecutorService botExecutor = Executors.newSingleThreadExecutor();
    private volatile boolean isActivityActive = true;
    private volatile boolean isBotThinking = false;
    private volatile boolean isPlacementAnimating = false;
    private Runnable pendingBotRunnable;
    private Runnable pendingUnlockRunnable;
    private GameAudioManager gameAudioManager;
    private String lastTerminalEventKey = "";

    private volatile ChatApiClient.GameState currentGame;
    private volatile int currentVersion = 0;
    private volatile boolean isSyncActive = false;
    private volatile boolean isActionInFlight = false;
    private boolean didEndGameHere = false;

    private Thread syncThread;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final String[] lastRenderedBoard = new String[]{"", "", "", "", "", "", "", "", ""};

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(com.zez.app.theme.ThemeManager.wrapContext(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        com.zez.app.theme.ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_tic_tac_toe);

        myUserId = ChatPreferencesHelper.getUserId(this);
        myName = ChatPreferencesHelper.getUserName(this);

        Intent intent = getIntent();
        gameId = intent.getStringExtra(EXTRA_GAME_ID);
        conversationId = intent.getStringExtra(EXTRA_CONVERSATION_ID);
        extraHostId = intent.getStringExtra(EXTRA_HOST_ID);
        extraHostName = intent.getStringExtra(EXTRA_HOST_NAME);
        extraGuestId = intent.getStringExtra(EXTRA_GUEST_ID);
        extraGuestName = intent.getStringExtra(EXTRA_GUEST_NAME);

        String rawMode = intent.getStringExtra(EXTRA_GAME_MODE);
        if (TicTacToeLocalEngine.GameMode.BOT.name().equalsIgnoreCase(rawMode)) {
            gameMode = TicTacToeLocalEngine.GameMode.BOT;
        }
        botDifficulty = TriangleChainLocalEngine.BotDifficulty.fromString(
                intent.getStringExtra(EXTRA_BOT_DIFFICULTY));

        if (gameMode == TicTacToeLocalEngine.GameMode.BOT) {
            if (myUserId == null || myUserId.trim().isEmpty()) {
                myUserId = (extraHostId != null && !extraHostId.trim().isEmpty()) ? extraHostId : "local_player";
            }
            if (myName == null || myName.trim().isEmpty()) {
                myName = (extraHostName != null && !extraHostName.trim().isEmpty()) ? extraHostName : "You";
            }
        } else if (gameId == null || gameId.trim().isEmpty()) {
            Toast.makeText(this, "Invalid game session", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        bindViews();
        sizeBoardCleanly();
        setupListeners();
        if (gameMode == TicTacToeLocalEngine.GameMode.BOT) {
            startNewBotMatch(1, 0, 0, 0);
        } else {
            initializeSession();
        }
    }

    private void bindViews() {
        boolean isDark = com.zez.app.theme.ThemeManager.isDarkMode(this);
        // Ensure >= 4.5:1 WCAG contrast on both dark and light card surfaces
        xAccentColor = Color.parseColor(isDark ? "#38BDF8" : "#0369A1");
        oAccentColor = Color.parseColor(isDark ? "#FB7185" : "#BE123C");
        winAccentColor = Color.parseColor(isDark ? "#10B981" : "#047857");

        cardPlayerX = findViewById(R.id.card_player_x);
        cardPlayerO = findViewById(R.id.card_player_o);
        tvXSymbol = findViewById(R.id.tv_x_symbol);
        tvOSymbol = findViewById(R.id.tv_o_symbol);
        tvXName = findViewById(R.id.tv_x_name);
        tvOName = findViewById(R.id.tv_o_name);
        tvXScore = findViewById(R.id.tv_x_score);
        tvOScore = findViewById(R.id.tv_o_score);
        tvDrawsScore = findViewById(R.id.tv_draws_score);
        tvRound = findViewById(R.id.tv_ttt_round);
        tvStatus = findViewById(R.id.tv_ttt_status);
        tvSubstatus = findViewById(R.id.tv_ttt_substatus);
        pbBotThinking = findViewById(R.id.pb_ttt_bot_thinking);
        btnSound = findViewById(R.id.btn_ttt_sound);
        confettiOverlay = findViewById(R.id.confetti_ttt_overlay);
        btnRematch = findViewById(R.id.btn_ttt_rematch);
        gameAudioManager = new GameAudioManager(this);
        updateSoundIcon();
        btnFinish = findViewById(R.id.btn_ttt_finish);
        btnEndGame = findViewById(R.id.btn_ttt_end_game);
        tvModeBadge = findViewById(R.id.tv_ttt_mode_badge);
        gridBoard = findViewById(R.id.grid_ttt_board);
        winningLineView = findViewById(R.id.ttt_winning_line_view);

        if (tvXSymbol != null) tvXSymbol.setTextColor(xAccentColor);
        if (tvXScore != null) tvXScore.setTextColor(xAccentColor);
        if (tvOSymbol != null) tvOSymbol.setTextColor(oAccentColor);
        if (tvOScore != null) tvOScore.setTextColor(oAccentColor);

        if (tvModeBadge != null && gameMode == TicTacToeLocalEngine.GameMode.BOT) {
            tvModeBadge.setText("AI BOT · " + botDifficulty.displayName.toUpperCase());
            tvModeBadge.setTextColor(xAccentColor);
            tvModeBadge.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    Color.argb(34, Color.red(xAccentColor), Color.green(xAccentColor), Color.blue(xAccentColor))));
        }

        int[] ids = {
                R.id.btn_cell_0, R.id.btn_cell_1, R.id.btn_cell_2,
                R.id.btn_cell_3, R.id.btn_cell_4, R.id.btn_cell_5,
                R.id.btn_cell_6, R.id.btn_cell_7, R.id.btn_cell_8
        };
        for (int i = 0; i < 9; i++) {
            cells[i] = findViewById(ids[i]);
            if (cells[i] != null) {
                cells[i].setContentDescription("Board cell " + (i + 1) + ", empty");
            }
        }

        if (extraHostName != null && !extraHostName.isEmpty()) tvXName.setText(extraHostName);
        if (extraGuestName != null && !extraGuestName.isEmpty()) tvOName.setText(extraGuestName);
    }

    private void sizeBoardCleanly() {
        if (gridBoard == null) return;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int maxSide = Math.min(dm.widthPixels - (int) (48 * dm.density), (int) (332 * dm.density));
        if (dm.heightPixels < (int) (720 * dm.density)) {
            maxSide = Math.min(maxSide, (int) (268 * dm.density));
        }
        gridBoard.getLayoutParams().width = maxSide;
        gridBoard.getLayoutParams().height = maxSide;
        gridBoard.requestLayout();
        if (winningLineView != null) {
            winningLineView.getLayoutParams().width = maxSide;
            winningLineView.getLayoutParams().height = maxSide;
            winningLineView.requestLayout();
        }
    }

    private void setupListeners() {
        ImageButton btnBack = findViewById(R.id.btn_ttt_back);
        if (btnBack != null) {
            btnBack.setOnClickListener(v -> finish());
        }
        if (btnSound != null) {
            btnSound.setOnClickListener(v -> showAudioSettingsDialog());
        }
        btnFinish.setOnClickListener(v -> finish());

        for (int i = 0; i < 9; i++) {
            final int index = i;
            cells[i].setOnClickListener(v -> onCellClicked(index));
        }

        btnRematch.setOnClickListener(v -> {
            if (isActionInFlight) return;
            if (gameMode == TicTacToeLocalEngine.GameMode.BOT) {
                ChatApiClient.GameState g = currentGame;
                int nextRound = g != null ? (g.roundNumber + 1) : 1;
                int xScore = g != null ? g.hostScore : 0;
                int oScore = g != null ? g.guestScore : 0;
                int draws = g != null ? g.drawsCount : 0;
                startNewBotMatch(nextRound, xScore, oScore, draws);
                return;
            }
            isActionInFlight = true;
            btnRematch.setEnabled(false);
            btnRematch.setText("Starting next round...");
            ChatApiClient.rematchGame(this, gameId, myUserId, new ChatApiClient.ChatCallback<ChatApiClient.GameState>() {
                @Override
                public void onSuccess(ChatApiClient.GameState data) {
                    isActionInFlight = false;
                    btnRematch.setEnabled(true);
                    btnRematch.setText("Play Next Round");
                    if (data != null) {
                        currentVersion = Math.max(currentVersion, data.version);
                        applyGameState(data);
                    }
                }

                @Override
                public void onError(String errorMessage) {
                    isActionInFlight = false;
                    btnRematch.setEnabled(true);
                    btnRematch.setText("Play Next Round");
                    Toast.makeText(TicTacToeActivity.this, errorMessage, Toast.LENGTH_SHORT).show();
                }
            });
        });

        btnEndGame.setOnClickListener(v -> confirmEndGame());
    }

    private void initializeSession() {
        tvStatus.setText("Joining Tic Tac Toe...");
        tvSubstatus.setText("Syncing game room");

        ChatApiClient.getGame(this, gameId, new ChatApiClient.ChatCallback<ChatApiClient.GameState>() {
            @Override
            public void onSuccess(ChatApiClient.GameState data) {
                if (data == null) return;
                currentVersion = Math.max(currentVersion, data.version);
                applyGameState(data);
                if (myUserId != null && !data.guestJoined && myUserId.equals(data.guestId) && !"ended".equals(data.status)) {
                    joinExistingGame();
                } else {
                    startLiveSyncLoop();
                }
            }

            @Override
            public void onError(String errorMessage) {
                // Attempt create if host opened room before backend finished create, or join if guest
                if (extraHostId != null && extraGuestId != null && !extraHostId.isEmpty() && !extraGuestId.isEmpty()) {
                    ChatApiClient.createGame(
                            TicTacToeActivity.this,
                            gameId,
                            conversationId,
                            extraHostId,
                            extraGuestId,
                            extraHostName,
                            extraGuestName,
                            new ChatApiClient.ChatCallback<ChatApiClient.GameState>() {
                                @Override
                                public void onSuccess(ChatApiClient.GameState created) {
                                    if (created != null) {
                                        currentVersion = Math.max(currentVersion, created.version);
                                        applyGameState(created);
                                        if (myUserId != null && myUserId.equals(created.guestId) && !created.guestJoined) {
                                            joinExistingGame();
                                        } else {
                                            startLiveSyncLoop();
                                        }
                                    }
                                }

                                @Override
                                public void onError(String createErr) {
                                    tvStatus.setText("Game server unavailable");
                                    tvSubstatus.setText(createErr != null ? createErr : "Please deploy backend game update");
                                }
                            }
                    );
                } else {
                    joinExistingGame();
                }
            }
        });
    }

    private void joinExistingGame() {
        if (myUserId == null) return;
        ChatApiClient.joinGame(this, gameId, myUserId, new ChatApiClient.ChatCallback<ChatApiClient.GameState>() {
            @Override
            public void onSuccess(ChatApiClient.GameState data) {
                if (data != null) {
                    currentVersion = Math.max(currentVersion, data.version);
                    applyGameState(data);
                }
                startLiveSyncLoop();
            }

            @Override
            public void onError(String errorMessage) {
                tvStatus.setText("Could not join match");
                tvSubstatus.setText(errorMessage != null ? errorMessage : "Check connection or server update");
                startLiveSyncLoop();
            }
        });
    }

    private void startLiveSyncLoop() {
        if (syncThread != null && syncThread.isAlive()) return;
        isSyncActive = true;
        syncThread = new Thread(() -> {
            while (isSyncActive) {
                try {
                    ChatApiClient.GameEventsResult ev =
                            ChatApiClient.listenGameEventsSync(getApplicationContext(), gameId, currentVersion);
                    if (!isSyncActive) break;
                    if (ev != null && ev.game != null) {
                        if (ev.game.version > currentVersion || (ev.changed && ev.game.version >= currentVersion)) {
                            currentVersion = Math.max(currentVersion, ev.game.version);
                            mainHandler.post(() -> applyGameState(ev.game));
                        }
                        if ("ended".equalsIgnoreCase(ev.game.status)) {
                            break;
                        }
                        if (ev.timeout && !ev.changed) {
                            Thread.sleep(1200);
                        }
                    } else if (ev == null) {
                        Thread.sleep(1500);
                    }
                } catch (InterruptedException ie) {
                    break;
                } catch (Exception e) {
                    try { Thread.sleep(1500); } catch (Exception ignored) {}
                }
            }
        }, "TttLiveSync");
        syncThread.setDaemon(true);
        syncThread.start();
    }

    private void onCellClicked(int index) {
        ChatApiClient.GameState g = currentGame;
        if (g == null || isActionInFlight || isBotThinking || isPlacementAnimating || myUserId == null) return;

        String st = g.status != null ? g.status : "waiting";
        if ("ended".equals(st) || "won".equals(st) || "draw".equals(st)) return;

        if (g.board[index] != null && !g.board[index].isEmpty()) return;

        if (gameMode == TicTacToeLocalEngine.GameMode.BOT) {
            if (!myUserId.equals(g.currentTurn)) return;
            GameAudioManager.performHaptic(cells[index], GameAudioManager.HapticEvent.MOVE_PLACE);
            ChatApiClient.GameState next = TicTacToeLocalEngine.applyMove(g, myUserId, index);
            if (next == null) return;
            if (gameAudioManager != null) gameAudioManager.playMarkX();
            isPlacementAnimating = true;
            applyGameState(next);
            long animMs = areSystemAnimationsDisabled() ? 0L : HUMAN_PLACE_ANIM_MS;
            if (pendingUnlockRunnable != null) mainHandler.removeCallbacks(pendingUnlockRunnable);
            pendingUnlockRunnable = () -> {
                pendingUnlockRunnable = null;
                isPlacementAnimating = false;
                if (!isActivityActive || isFinishing() || isDestroyed()) return;
                if ("playing".equals(next.status)
                        && TicTacToeLocalEngine.BOT_USER_ID.equals(next.currentTurn)
                        && currentGame != null && currentGame.version == next.version) {
                    scheduleBotTurn(next.roundNumber, next.version);
                }
            };
            mainHandler.postDelayed(pendingUnlockRunnable, animMs);
            return;
        }

        boolean isSelfPlay = g.hostId != null && g.hostId.equals(g.guestId);
        if (!isSelfPlay && !myUserId.equals(g.currentTurn)) {
            Toast.makeText(this, "Wait for opponent's move", Toast.LENGTH_SHORT).show();
            return;
        }

        GameAudioManager.performHaptic(cells[index], GameAudioManager.HapticEvent.MOVE_PLACE);
        if (gameAudioManager != null) {
            if (myUserId.equals(g.hostId)) gameAudioManager.playMarkX();
            else gameAudioManager.playMarkO();
        }
        isActionInFlight = true;

        ChatApiClient.makeGameMove(this, gameId, myUserId, index, new ChatApiClient.ChatCallback<ChatApiClient.GameState>() {
            @Override
            public void onSuccess(ChatApiClient.GameState data) {
                isActionInFlight = false;
                if (data != null) {
                    currentVersion = Math.max(currentVersion, data.version);
                    applyGameState(data);
                }
            }

            @Override
            public void onError(String errorMessage) {
                isActionInFlight = false;
                Toast.makeText(TicTacToeActivity.this, errorMessage, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void applyGameState(ChatApiClient.GameState g) {
        if (g == null || isFinishing() || isDestroyed()) return;
        if (g.version > 0 && g.version < currentVersion) return;
        currentVersion = Math.max(currentVersion, g.version);
        currentGame = g;

        String hostDisplay = (g.hostName != null && !g.hostName.isEmpty()) ? g.hostName : "Player X";
        String guestDisplay = (g.guestName != null && !g.guestName.isEmpty()) ? g.guestName : "Player O";
        if (myUserId != null && myUserId.equals(g.hostId) && !hostDisplay.endsWith(" (You)")) {
            hostDisplay = hostDisplay + " (You)";
        } else if (myUserId != null && myUserId.equals(g.guestId) && !guestDisplay.endsWith(" (You)")) {
            guestDisplay = guestDisplay + " (You)";
        }

        tvXName.setText(hostDisplay);
        tvOName.setText(guestDisplay);
        tvXScore.setText(String.valueOf(g.hostScore));
        tvOScore.setText(String.valueOf(g.guestScore));
        tvDrawsScore.setText("Draws\n" + g.drawsCount);
        tvRound.setText("Round " + g.roundNumber);

        boolean xActive = "playing".equals(g.status) || "waiting".equals(g.status);
        boolean isXTurn = xActive && g.hostId != null && g.hostId.equals(g.currentTurn);
        boolean isOTurn = xActive && g.guestId != null && g.guestId.equals(g.currentTurn) && !isXTurn;

        stylePlayerCard(cardPlayerX, isXTurn, xAccentColor);
        stylePlayerCard(cardPlayerO, isOTurn, oAccentColor);

        boolean[] isWinningCell = new boolean[9];
        if (g.winningLine != null) {
            for (int idx : g.winningLine) {
                if (idx >= 0 && idx < 9) isWinningCell[idx] = true;
            }
        }

        int winnerAccent = winAccentColor;
        if ("won".equals(g.status) && g.winnerId != null) {
            winnerAccent = g.winnerId.equals(g.hostId) ? xAccentColor : oAccentColor;
        }

        boolean isEnded = "ended".equals(g.status);
        for (int i = 0; i < 9; i++) {
            String val = g.board[i] != null ? g.board[i] : "";
            String prev = lastRenderedBoard[i];
            int cellMarkColor = "X".equals(val) ? xAccentColor : oAccentColor;
            boolean animateNewMark = !val.isEmpty() && !val.equals(prev);
            cells[i].setMark(val, cellMarkColor, animateNewMark);
            cells[i].setContentDescription("Row " + ((i / 3) + 1) + " column " + ((i % 3) + 1) + ", " + (val.isEmpty() ? "empty" : val));
            lastRenderedBoard[i] = val;

            styleBoardCell(cells[i], isWinningCell[i], !isEnded, winnerAccent);
            if (isWinningCell[i] && !areSystemAnimationsDisabled()) {
                cells[i].animate().scaleX(1.06f).scaleY(1.06f).setDuration(220).start();
            } else if (val.isEmpty()) {
                cells[i].setScaleX(1f);
                cells[i].setScaleY(1f);
                cells[i].setAlpha(1f);
            }
        }

        if (winningLineView != null) {
            if ("won".equals(g.status) && g.winningLine != null) {
                winningLineView.animateWinningLine(g.winningLine, winnerAccent);
            } else {
                winningLineView.clearLine();
            }
        }

        String terminalKey = g.roundNumber + "_" + g.status + "_" + g.version;
        if (("won".equals(g.status) || "draw".equals(g.status)) && !terminalKey.equals(lastTerminalEventKey)) {
            lastTerminalEventKey = terminalKey;
            if ("won".equals(g.status)) {
                if (gameAudioManager != null) gameAudioManager.playWin();
                GameAudioManager.performHaptic(gridBoard, GameAudioManager.HapticEvent.WIN_CONFIRM);
                if (confettiOverlay != null) confettiOverlay.launchBurst();
            } else {
                if (gameAudioManager != null) gameAudioManager.playDraw();
            }
        }

        if (pbBotThinking != null) {
            boolean showThinking = gameMode == TicTacToeLocalEngine.GameMode.BOT
                    && "playing".equals(g.status)
                    && TicTacToeLocalEngine.BOT_USER_ID.equals(g.currentTurn);
            pbBotThinking.setVisibility(showThinking ? View.VISIBLE : View.GONE);
        }

        boolean amIHost = myUserId != null && myUserId.equals(g.hostId);
        boolean isSelfPlay = g.hostId != null && g.hostId.equals(g.guestId);
        boolean isMyTurn = isSelfPlay || (myUserId != null && myUserId.equals(g.currentTurn));
        String mySymbol = amIHost ? "X" : "O";

        if ("waiting".equals(g.status)) {
            if (amIHost) {
                tvStatus.setText(isMyTurn ? "Your Turn (X) • Waiting for " + g.guestName : "Waiting for friend...");
                tvSubstatus.setText("You can make your first move now or wait for them to tap Join");
            } else {
                tvStatus.setText("Joining match...");
                tvSubstatus.setText("Syncing live board state");
            }
            btnRematch.setVisibility(View.GONE);
        } else if ("playing".equals(g.status)) {
            if (isSelfPlay) {
                int moves = 0;
                for (String c : g.board) if (!c.isEmpty()) moves++;
                tvStatus.setText((moves % 2 == 0 ? "X" : "O") + "'s Turn");
                tvSubstatus.setText("Solo test / pass-and-play mode");
            } else if (isMyTurn) {
                tvStatus.setText("Your Turn (" + mySymbol + ")");
                tvSubstatus.setText("Tap an empty square to play");
            } else if (gameMode == TicTacToeLocalEngine.GameMode.BOT) {
                tvStatus.setText("AI Bot Thinking...");
                tvSubstatus.setText("Difficulty: " + botDifficulty.displayName + " · Evaluating board");
            } else {
                String opp = amIHost ? g.guestName : g.hostName;
                tvStatus.setText(opp + "'s Turn");
                tvSubstatus.setText("Waiting for opponent's move...");
            }
            btnRematch.setVisibility(View.GONE);
        } else if ("won".equals(g.status)) {
            boolean iWon = myUserId != null && myUserId.equals(g.winnerId);
            String winnerName = (g.winnerId != null && g.winnerId.equals(g.hostId)) ? g.hostName : g.guestName;
            tvStatus.setText(iWon ? "You Won Round " + g.roundNumber + "!" : winnerName + " Won Round " + g.roundNumber);
            tvSubstatus.setText("Score: " + g.hostName + " " + g.hostScore + " - " + g.guestScore + " " + g.guestName);
            btnRematch.setVisibility(View.VISIBLE);
        } else if ("draw".equals(g.status)) {
            tvStatus.setText("Round " + g.roundNumber + " is a Draw!");
            tvSubstatus.setText("Tap Play Next Round to break the tie");
            btnRematch.setVisibility(View.VISIBLE);
        } else if ("ended".equals(g.status)) {
            tvStatus.setText("Match Ended");
            tvSubstatus.setText("Final: " + g.hostName + " " + g.hostScore + " - " + g.guestScore + " " + g.guestName + " (" + g.drawsCount + " Draws)");
            btnRematch.setVisibility(View.GONE);
            btnEndGame.setVisibility(View.GONE);
            btnFinish.setText("Return to Chat");
        }
    }

    private void stylePlayerCard(LinearLayout card, boolean highlighted, int activeStrokeColor) {
        com.zez.app.games.GameUiHelper.stylePlayerCard(card, highlighted, activeStrokeColor);
    }

    private void styleBoardCell(TicTacToeCellView cell, boolean isWinning, boolean enabled, int winColor) {
        float density = getResources().getDisplayMetrics().density;
        int surface = com.google.android.material.color.MaterialColors.getColor(cell, R.attr.colorThemeSurface, 0xFF161D2E);
        int border = com.google.android.material.color.MaterialColors.getColor(cell, R.attr.colorThemeBorder, 0xFF2E364D);
        if (isWinning) {
            int winFill = Color.argb(34, Color.red(winColor), Color.green(winColor), Color.blue(winColor));
            cell.applyPooledAppearance(winFill, winColor, Math.round(2.5f * density), 16f * density);
            com.zez.app.games.GameUiHelper.pulseWin(cell);
        } else {
            cell.applyPooledAppearance(surface, border, Math.max(1, Math.round(1.2f * density)), 16f * density);
        }
        cell.setEnabled(enabled);
    }

    private void confirmEndGame() {
        if (gameMode == TicTacToeLocalEngine.GameMode.BOT) {
            cancelPendingBotWork();
            finish();
            return;
        }
        ChatApiClient.GameState g = currentGame;
        if (g != null && "ended".equals(g.status)) {
            finish();
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("End Game?")
                .setMessage("This will close the live match for both players and post the final score in chat.")
                .setPositiveButton("End Match", (d, w) -> performEndGame())
                .setNegativeButton("Keep Playing", null)
                .show();
    }

    private void performEndGame() {
        btnEndGame.setEnabled(false);
        ChatApiClient.endGame(this, gameId, myUserId, new ChatApiClient.ChatCallback<ChatApiClient.GameState>() {
            @Override
            public void onSuccess(ChatApiClient.GameState data) {
                didEndGameHere = true;
                String summary = buildSummary(data != null ? data : currentGame);
                Intent res = new Intent();
                res.putExtra(RESULT_GAME_ENDED, true);
                res.putExtra(RESULT_GAME_ID, gameId);
                res.putExtra(RESULT_GAME_SUMMARY, summary);
                setResult(RESULT_OK, res);
                finish();
            }

            @Override
            public void onError(String errorMessage) {
                didEndGameHere = true;
                Intent res = new Intent();
                res.putExtra(RESULT_GAME_ENDED, true);
                res.putExtra(RESULT_GAME_ID, gameId);
                res.putExtra(RESULT_GAME_SUMMARY, buildSummary(currentGame));
                setResult(RESULT_OK, res);
                finish();
            }
        });
    }

    private String buildSummary(ChatApiClient.GameState g) {
        if (g == null) return "Tic Tac Toe match ended";
        return "Tic Tac Toe Final Score: " + g.hostName + " " + g.hostScore + " - " + g.guestScore + " " + g.guestName
                + " (" + g.drawsCount + " Draws)";
    }

    private void startNewBotMatch(int roundNumber, int hostScore, int guestScore, int drawsCount) {
        cancelPendingBotWork();
        isActionInFlight = false;
        isBotThinking = false;
        isPlacementAnimating = false;
        currentVersion = 0;
        lastTerminalEventKey = "";
        for (int i = 0; i < 9; i++) {
            lastRenderedBoard[i] = "";
            if (cells[i] != null) cells[i].animate().cancel();
        }
        if (winningLineView != null) winningLineView.clearLine();
        if (confettiOverlay != null) confettiOverlay.stop();
        ChatApiClient.GameState fresh = TicTacToeLocalEngine.createBotSession(
                myUserId, myName, botDifficulty, roundNumber, hostScore, guestScore, drawsCount);
        applyGameState(fresh);
        if (TicTacToeLocalEngine.BOT_USER_ID.equals(fresh.currentTurn)) {
            scheduleBotTurn(fresh.roundNumber, fresh.version);
        }
    }

    private void scheduleBotTurn(int expectedRound, int expectedVersion) {
        cancelPendingBotWork();
        if (!isActivityActive || isFinishing() || isDestroyed()) return;
        ChatApiClient.GameState snap = currentGame != null ? TicTacToeLocalEngine.copyGameState(currentGame) : null;
        if (snap == null || !"playing".equals(snap.status)) return;

        isBotThinking = true;
        final long startMs = android.os.SystemClock.uptimeMillis();
        botExecutor.execute(() -> {
            int chosenCell = botEngine.chooseMove(snap.board, "O", "X", botDifficulty);
            long elapsed = android.os.SystemClock.uptimeMillis() - startMs;
            long remainingDelay = Math.max(0L, BOT_THINK_DELAY_MS - elapsed);

            Runnable applyBotRunnable = () -> {
                pendingBotRunnable = null;
                isBotThinking = false;
                if (!isActivityActive || isFinishing() || isDestroyed()) return;
                if (gameMode != TicTacToeLocalEngine.GameMode.BOT) return;
                if (currentGame == null || !"playing".equals(currentGame.status)) return;
                if (currentGame.roundNumber != expectedRound || currentGame.version != expectedVersion) return;
                if (!TicTacToeLocalEngine.BOT_USER_ID.equals(currentGame.currentTurn)) return;
                if (chosenCell < 0) return;

                ChatApiClient.GameState afterBot = TicTacToeLocalEngine.applyMove(
                        currentGame, TicTacToeLocalEngine.BOT_USER_ID, chosenCell);
                if (afterBot != null) {
                    if (gameAudioManager != null) gameAudioManager.playMarkO();
                    applyGameState(afterBot);
                }
            };
            pendingBotRunnable = applyBotRunnable;
            mainHandler.postDelayed(applyBotRunnable, remainingDelay);
        });
    }

    private void cancelPendingBotWork() {
        isBotThinking = false;
        isPlacementAnimating = false;
        if (pendingBotRunnable != null) {
            mainHandler.removeCallbacks(pendingBotRunnable);
            pendingBotRunnable = null;
        }
        if (pendingUnlockRunnable != null) {
            mainHandler.removeCallbacks(pendingUnlockRunnable);
            pendingUnlockRunnable = null;
        }
    }

    private boolean areSystemAnimationsDisabled() {
        try {
            float scale = Settings.Global.getFloat(
                    getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f);
            return scale <= 0.0f;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void updateSoundIcon() {
        if (btnSound == null) return;
        boolean on = GameAudioManager.isSoundEnabled(this);
        btnSound.setImageResource(on ? R.drawable.ic_volume_up : R.drawable.ic_volume_off);
        btnSound.setAlpha(on ? 1.0f : 0.6f);
    }

    private void showAudioSettingsDialog() {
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

    @Override
    protected void onStart() {
        super.onStart();
        isActivityActive = true;
    }

    @Override
    protected void onStop() {
        super.onStop();
        isActivityActive = false;
        cancelPendingBotWork();
        isSyncActive = false;
        if (syncThread != null) {
            syncThread.interrupt();
            syncThread = null;
        }
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        isActivityActive = true;
        if (gameMode == TicTacToeLocalEngine.GameMode.BOT) {
            if (currentGame != null && "playing".equals(currentGame.status)
                    && TicTacToeLocalEngine.BOT_USER_ID.equals(currentGame.currentTurn)
                    && !isBotThinking) {
                scheduleBotTurn(currentGame.roundNumber, currentGame.version);
            }
            return;
        }
        if (gameId != null && currentGame != null && !"ended".equalsIgnoreCase(currentGame.status)) {
            ChatApiClient.getGame(this, gameId, new ChatApiClient.ChatCallback<ChatApiClient.GameState>() {
                @Override
                public void onSuccess(ChatApiClient.GameState data) {
                    if (data != null) {
                        currentVersion = Math.max(currentVersion, data.version);
                        applyGameState(data);
                    }
                    if (data == null || !"ended".equalsIgnoreCase(data.status)) {
                        startLiveSyncLoop();
                    }
                }

                @Override
                public void onError(String errorMessage) {
                    startLiveSyncLoop();
                }
            });
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        isActivityActive = false;
        cancelPendingBotWork();
        botExecutor.shutdownNow();
        if (winningLineView != null) winningLineView.clearLine();
        if (gameAudioManager != null) {
            gameAudioManager.release();
            gameAudioManager = null;
        }
        isSyncActive = false;
        if (syncThread != null) {
            syncThread.interrupt();
            syncThread = null;
        }
    }
}

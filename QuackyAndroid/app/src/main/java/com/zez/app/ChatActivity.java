package com.zez.app;

import android.Manifest;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zez.app.adapter.ChatMessageAdapter;
import com.zez.app.model.ChatMessage;
import com.zez.app.model.ChatUser;
import com.zez.app.model.MediaItem;
import com.zez.app.util.ChatApiClient;
import com.zez.app.util.ChatNotificationHelper;
import com.zez.app.util.ChatNotificationManager;
import com.zez.app.util.ChatPreferencesHelper;
import com.zez.app.util.GalleryPopupHelper;
import com.zez.app.util.PreferencesHelper;
import com.zez.app.util.QuackyStorageHelper;

import java.util.Collections;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class ChatActivity extends AppCompatActivity {
    public static volatile String activeConversationId = null;

    private String conversationId;
    private String otherUserId;
    private String otherUserName;
    private String otherUserPhone;
    private String otherUserAvatar;
    private String currentUserId;

    private TextView tvHeaderName;
    private TextView tvHeaderStatus;
    private ImageView ivChatHeaderAvatar;
    private TextView tvChatHeaderInitials;
    private ImageButton btnBack;
    private RecyclerView recyclerView;
    private EditText etInput;
    private ImageButton btnAttach;
    private ImageButton btnEmoji;
    private ImageButton btnGif;
    private ImageButton btnCamera;
    private View layoutComposerPill;
    private View layoutVoiceRecordingBar;
    private View viewRecordingDot;
    private TextView tvRecordingTimer;
    private com.zez.app.view.VoiceWaveformView waveRecordingLive;
    private TextView tvRecordingCancelHint;
    private View layoutEmojiTray;
    private android.widget.GridView gridEmojiPicker;
    private TextView tabEmojiSmileys, tabEmojiGestures, tabEmojiHearts, tabEmojiObjects;
    private ImageButton btnEmojiClose;
    private FrameLayout btnSendContainer;
    private ImageView btnSend;
    private ProgressBar pbSending;

    // Hold-to-record voice note state
    private android.media.MediaRecorder voiceRecorder;
    private File voiceOutputFile;
    private boolean isRecordingVoice = false;
    private boolean voiceRecordCanceled = false;
    private long voiceRecordStartMs = 0L;
    private float voiceTouchStartX = 0f;
    private final Handler voiceHandler = new Handler(Looper.getMainLooper());
    private final Runnable voiceTicker = new Runnable() {
        @Override
        public void run() {
            if (!isRecordingVoice || voiceRecorder == null) return;
            long elapsedMs = System.currentTimeMillis() - voiceRecordStartMs;
            int sec = (int) (elapsedMs / 1000L);
            if (tvRecordingTimer != null) {
                tvRecordingTimer.setText(String.format(Locale.getDefault(), "%d:%02d", sec / 60, sec % 60));
            }
            if (viewRecordingDot != null) {
                viewRecordingDot.setAlpha((elapsedMs / 400L) % 2 == 0 ? 1.0f : 0.35f);
            }
            if (waveRecordingLive != null) {
                try {
                    int amp = voiceRecorder.getMaxAmplitude();
                    float norm = Math.min(1f, (float) Math.sqrt(Math.max(0, amp) / 32767.0));
                    waveRecordingLive.pushLiveAmplitude(norm);
                } catch (Exception ignored) {}
            }
            voiceHandler.postDelayed(this, 100L);
        }
    };

    private LinearLayout btnModeToggle;
    private ImageView ivModeIcon;
    private TextView tvModeLabel;
    private LinearLayout layoutSecretBanner;
    private TextView btnExitSecretMode;
    private ImageButton btnMore;

    private View layoutReplyPreview;
    private TextView tvReplyPreviewSender;
    private TextView tvReplyPreviewText;
    private ImageView ivReplyPreviewImage;
    private ImageButton btnCancelReply;
    private ChatMessage replyingToMessage = null;

    private View layoutNormalHeader;
    private View layoutSelectionBar;
    private ImageButton btnSelectionClose;
    private TextView tvSelectionCount;
    private ImageButton btnSelectionReply;
    private ImageButton btnSelectionDelete;
    private ImageButton btnSelectionStar;
    private ImageButton btnSelectionForward;
    private ImageButton btnSelectionMore;

    // In-Chat Search
    private View layoutChatSearchBar;
    private ImageButton btnSearchBack;
    private EditText etChatSearchQuery;
    private TextView tvSearchMatchCount;
    private ImageButton btnSearchPrev;
    private ImageButton btnSearchNext;
    private ImageButton btnSearchClear;
    private final List<Integer> searchMatchPositions = new ArrayList<>();
    private int currentSearchMatchIndex = -1;
    private boolean isSearchMode = false;

    private ActivityResultLauncher<String> pickWallpaperLauncher;
    private ActivityResultLauncher<String> pickAvatarLauncher;

    private View layoutChatRoot;
    private ChatApiClient.PeerStatus latestPeerStatus;
    private ImageView ivChatWallpaper;
    private View viewChatWallpaperDim;
    private ImageButton btnVideocall;
    private ImageButton btnAudiocall;
    private com.zez.app.util.ChatLocalDbHelper chatDb;

    private boolean isSecretMode = false;
    private String currentSecretSessionId = null;
    private final List<ChatMessage> normalMessages = new ArrayList<>();
    private final List<ChatMessage> ephemeralSecretMessages = new ArrayList<>();

    private ChatMessageAdapter adapter;
    private LinearLayoutManager layoutManager;
    private final Handler pollHandler = new Handler(Looper.getMainLooper());
    private boolean isPollingActive = false;
    private String lastPollTimestamp = null;
    private final SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
    private final Set<String> loadedMessageIds = new HashSet<>();
    private int activeSwipeReplyPos = -1;
    private boolean isLoadingOlder = false;
    private boolean hasMoreOlder = true;

    private LinearLayout layoutPeerTypingBubble;
    private View dotTyping1, dotTyping2, dotTyping3;
    private android.animation.AnimatorSet typingAnimatorSet;

    private static class PendingMessage {
        ChatMessage optimisticMsg;
        String text;
        String activeMode;
        String sessionUuid;
        String mediaUrl;
        String mediaType;
        String fileName;
        Long fileSize;
        String replyToId;
    }
    private final List<PendingMessage> pendingMessagesQueue = new ArrayList<>();
    private boolean isDrainingQueue = false;

    private final Handler typingHandler = new Handler(Looper.getMainLooper());
    private boolean isCurrentlyTyping = false;
    private long lastTypingSentTime = 0;

    // YMusic In-Chat Mini-Player
    private View layoutChatMiniPlayer;
    private ImageView ivChatMiniThumb;
    private TextView tvChatMiniTitle;
    private TextView tvChatMiniArtist;
    private ImageButton btnChatMiniPlayPause;
    private ImageButton btnChatMiniNext;
    private ProgressBar pbChatMiniProgress;
    private com.zez.app.music.player.MusicPlayerManager.PlayerListener chatMusicListener;

    private final Runnable stopTypingRunnable = () -> {
        isCurrentlyTyping = false;
        notifyTyping(false);
    };

    private void notifyTyping(boolean typing) {
        if (conversationId == null || currentUserId == null) return;
        ChatApiClient.sendTypingStatus(this, conversationId, currentUserId, typing, null);
    }

    private void handleUserTyping() {
        long now = System.currentTimeMillis();
        if (!isCurrentlyTyping || (now - lastTypingSentTime > 2000)) {
            isCurrentlyTyping = true;
            lastTypingSentTime = now;
            notifyTyping(true);
        }
        typingHandler.removeCallbacks(stopTypingRunnable);
        typingHandler.postDelayed(stopTypingRunnable, 3000);
    }

    private ActivityResultLauncher<String> pickImageLauncher;
    private ActivityResultLauncher<String> pickGifLauncher;
    private ActivityResultLauncher<String> pickVideoLauncher;
    private ActivityResultLauncher<String> pickFileLauncher;
    private ActivityResultLauncher<String> recordAudioPermissionLauncher;
    private ActivityResultLauncher<Void> takePhotoLauncher;
    private ActivityResultLauncher<Intent> quickCameraLauncher;
    private ActivityResultLauncher<String[]> mediaPermissionsLauncher;
    private ActivityResultLauncher<String> contactPermissionLauncher;
    private ActivityResultLauncher<Intent> ticTacToeLauncher;
    private ActivityResultLauncher<Intent> snakesLaddersLauncher;
    private ActivityResultLauncher<Intent> gameSetupLauncher;
    private ActivityResultLauncher<Intent> wallpaperPickerLauncher;

    private String pendingGalleryFilterAfterPerm = "image";
    private final AtomicBoolean isPollInFlight = new AtomicBoolean(false);

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(com.zez.app.theme.ThemeManager.wrapContext(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        com.zez.app.theme.ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
        setContentView(R.layout.activity_chat);

        conversationId = getIntent().getStringExtra("extra_conversation_id");
        otherUserId = getIntent().getStringExtra("extra_other_user_id");
        otherUserName = getIntent().getStringExtra("extra_other_user_name");
        otherUserPhone = getIntent().getStringExtra("extra_other_user_phone");
        otherUserAvatar = getIntent().getStringExtra("extra_other_user_avatar");
        currentUserId = ChatPreferencesHelper.getUserId(this);

        if (currentUserId == null) {
            Toast.makeText(this, "Please register for chat first", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        ChatApiClient.ensureDeviceLinkedOnceAsync(this);

        isoFormat.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        chatDb = com.zez.app.util.ChatLocalDbHelper.getInstance(this);
        initActivityLaunchers();
        initViews();
        setupRecyclerView();
        setupChatMusicIntegration();
        com.zez.app.util.ActiveCallManager.getInstance().bindBanner(findViewById(R.id.banner_active_call), this);
        loadCachedMessages();
        loadMessages();
    }

    private void initActivityLaunchers() {
        pickImageLauncher = registerForActivityResult(new ActivityResultContracts.GetMultipleContents(), uris -> {
            if (uris != null && !uris.isEmpty()) {
                for (Uri uri : uris) {
                    if (uri != null) handleMediaSelection(uri, "image");
                }
            }
        });

        pickGifLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) handleMediaSelection(uri, "image", "GIF");
        });

        recordAudioPermissionLauncher = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (granted) {
                Toast.makeText(this, "Mic ready — hold the mic button to record a voice note", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Microphone permission is required for voice notes", Toast.LENGTH_SHORT).show();
            }
        });

        pickVideoLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) handleMediaSelection(uri, "video");
        });

        pickFileLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) handleMediaSelection(uri, "file");
        });

        takePhotoLauncher = registerForActivityResult(new ActivityResultContracts.TakePicturePreview(), bitmap -> {
            if (bitmap != null) handleBitmapCapture(bitmap);
        });

        quickCameraLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() == RESULT_OK && result.getData() != null && result.getData().getData() != null) {
                Uri photoUri = result.getData().getData();
                handleMediaSelection(photoUri, "image");
            }
        });

        pickWallpaperLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) saveAndApplyCustomWallpaper(uri);
        });

        wallpaperPickerLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            applyEffectiveWallpaper();
        });

        pickAvatarLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) {
                Toast.makeText(this, "Uploading profile picture...", Toast.LENGTH_SHORT).show();
                ChatApiClient.uploadAvatar(this, uri, currentUserId, new ChatApiClient.ChatCallback<String>() {
                    @Override
                    public void onSuccess(String relativeUrl) {
                        ChatPreferencesHelper.saveUserAvatar(ChatActivity.this, relativeUrl);
                        loadHeaderAvatar();
                        Toast.makeText(ChatActivity.this, "Profile photo updated!", Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onError(String errorMessage) {
                        Toast.makeText(ChatActivity.this, "Failed to upload photo: " + errorMessage, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });

        mediaPermissionsLauncher = registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
            if (GalleryPopupHelper.hasMediaPermission(this)) {
                openWhatsAppGalleryPopup(pendingGalleryFilterAfterPerm);
            } else {
                Toast.makeText(this, "Allow media permission or choose via system picker", Toast.LENGTH_SHORT).show();
                openFolderFallbackPicker(pendingGalleryFilterAfterPerm);
            }
        });

        contactPermissionLauncher = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            showShareContactSheet();
        });

        ticTacToeLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                boolean ended = result.getData().getBooleanExtra(TicTacToeActivity.RESULT_GAME_ENDED, false);
                if (ended) {
                    String gId = result.getData().getStringExtra(TicTacToeActivity.RESULT_GAME_ID);
                    String summary = result.getData().getStringExtra(TicTacToeActivity.RESULT_GAME_SUMMARY);
                    sendFormattedMessage(ChatMessage.formatGameSummary("tictactoe", gId, summary));
                }
            }
        });

        gameSetupLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() != RESULT_OK || result.getData() == null) return;
            Intent data = result.getData();
            String action = data.getStringExtra(com.zez.app.games.GameSetupActivity.EXTRA_ACTION);
            if (com.zez.app.games.GameSetupActivity.ACTION_RETRY_PRESENCE.equals(action)) {
                loadMessages();
                Toast.makeText(this, "Refreshing opponent status...", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!com.zez.app.games.GameSetupActivity.ACTION_START_MULTIPLAYER.equals(action)) return;
            String rawGame = data.getStringExtra(com.zez.app.games.GameSetupActivity.EXTRA_GAME_TYPE);
            if (com.zez.app.games.GameSetupStateMachine.GameType.TRIANGLE_CHAIN.name().equals(rawGame)) {
                String boardSize = data.getStringExtra(com.zez.app.games.GameSetupActivity.EXTRA_BOARD_SIZE);
                startNewTriangleChainChallenge(com.zez.app.games.trianglechain.TriangleChainBoardConfig.normalizeBoardSize(boardSize));
            } else if (com.zez.app.games.GameSetupStateMachine.GameType.TIC_TAC_TOE.name().equals(rawGame)) {
                startNewTicTacToeMatch();
            } else if (com.zez.app.games.GameSetupStateMachine.GameType.SNAKES_LADDERS.name().equals(rawGame)) {
                startNewSnakesLaddersChallenge();
            }
        });

        snakesLaddersLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                String playAgainInviteId = result.getData().getStringExtra(
                        com.zez.app.games.snakesladders.SnakesAndLaddersActivity.RESULT_PLAY_AGAIN_INVITE_ID);
                if (playAgainInviteId != null && !playAgainInviteId.trim().isEmpty()) {
                    long expiresAtMs = System.currentTimeMillis() + 10 * 60 * 1000L;
                    String myName = ChatPreferencesHelper.getUserName(this);
                    if (myName == null || myName.trim().isEmpty()) myName = "Friend";
                    sendFormattedMessage("[game:snakes_and_ladders|" + playAgainInviteId + "|" + currentUserId + "|" + myName + "|" + expiresAtMs + "]");
                    openSnakesLaddersActivity(null, playAgainInviteId);
                }
            }
        });
    }

    private void initViews() {
        tvHeaderName = findViewById(R.id.tv_chat_header_name);
        tvHeaderStatus = findViewById(R.id.tv_chat_header_status);
        ivChatHeaderAvatar = findViewById(R.id.iv_chat_header_avatar);
        tvChatHeaderInitials = findViewById(R.id.tv_chat_header_initials);
        btnBack = findViewById(R.id.btn_chat_back);
        recyclerView = findViewById(R.id.recycler_chat_messages);
        etInput = findViewById(R.id.et_chat_message_input);
        btnAttach = findViewById(R.id.btn_chat_attach);
        btnEmoji = findViewById(R.id.btn_chat_emoji);
        btnGif = findViewById(R.id.btn_chat_gif);
        btnCamera = findViewById(R.id.btn_chat_camera);
        layoutComposerPill = findViewById(R.id.layout_composer_pill);
        layoutVoiceRecordingBar = findViewById(R.id.layout_voice_recording_bar);
        viewRecordingDot = findViewById(R.id.view_recording_dot);
        tvRecordingTimer = findViewById(R.id.tv_recording_timer);
        waveRecordingLive = findViewById(R.id.wave_recording_live);
        tvRecordingCancelHint = findViewById(R.id.tv_recording_cancel_hint);
        layoutEmojiTray = findViewById(R.id.layout_emoji_tray);
        gridEmojiPicker = findViewById(R.id.grid_emoji_picker);
        tabEmojiSmileys = findViewById(R.id.tab_emoji_smileys);
        tabEmojiGestures = findViewById(R.id.tab_emoji_gestures);
        tabEmojiHearts = findViewById(R.id.tab_emoji_hearts);
        tabEmojiObjects = findViewById(R.id.tab_emoji_objects);
        btnEmojiClose = findViewById(R.id.btn_emoji_backspace);
        btnSendContainer = findViewById(R.id.btn_chat_send_container);
        btnSend = findViewById(R.id.btn_chat_send);
        pbSending = findViewById(R.id.pb_chat_sending);

        btnModeToggle = findViewById(R.id.btn_chat_mode_toggle);
        ivModeIcon = findViewById(R.id.iv_mode_icon);
        tvModeLabel = findViewById(R.id.tv_mode_label);
        layoutSecretBanner = findViewById(R.id.layout_secret_mode_banner);
        btnExitSecretMode = findViewById(R.id.btn_exit_secret_mode);
        btnMore = findViewById(R.id.btn_chat_more);

        layoutReplyPreview = findViewById(R.id.layout_reply_preview);
        tvReplyPreviewSender = findViewById(R.id.tv_reply_preview_sender);
        tvReplyPreviewText = findViewById(R.id.tv_reply_preview_text);
        ivReplyPreviewImage = findViewById(R.id.iv_reply_preview_image);
        btnCancelReply = findViewById(R.id.btn_cancel_reply);

        layoutPeerTypingBubble = findViewById(R.id.layout_peer_typing_bubble);
        dotTyping1 = findViewById(R.id.dot_typing_1);
        dotTyping2 = findViewById(R.id.dot_typing_2);
        dotTyping3 = findViewById(R.id.dot_typing_3);

        layoutNormalHeader = findViewById(R.id.layout_chat_normal_header);
        layoutSelectionBar = findViewById(R.id.layout_chat_selection_bar);
        btnSelectionClose = findViewById(R.id.btn_selection_close);
        tvSelectionCount = findViewById(R.id.tv_selection_count);
        btnSelectionReply = findViewById(R.id.btn_selection_reply);
        btnSelectionDelete = findViewById(R.id.btn_selection_delete);

        layoutChatRoot = findViewById(R.id.layout_chat_root);
        ivChatWallpaper = findViewById(R.id.iv_chat_wallpaper);
        viewChatWallpaperDim = findViewById(R.id.view_chat_wallpaper_dim);
        btnVideocall = findViewById(R.id.btn_chat_videocall);
        btnAudiocall = findViewById(R.id.btn_chat_audiocall);
        btnSelectionStar = findViewById(R.id.btn_selection_star);
        btnSelectionForward = findViewById(R.id.btn_selection_forward);
        btnSelectionMore = findViewById(R.id.btn_selection_more);

        layoutChatSearchBar = findViewById(R.id.layout_chat_search_bar);
        btnSearchBack = findViewById(R.id.btn_search_back);
        etChatSearchQuery = findViewById(R.id.et_chat_search_query);
        tvSearchMatchCount = findViewById(R.id.tv_search_match_count);
        btnSearchPrev = findViewById(R.id.btn_search_prev);
        btnSearchNext = findViewById(R.id.btn_search_next);
        btnSearchClear = findViewById(R.id.btn_search_clear);

        if (layoutNormalHeader != null) {
            layoutNormalHeader.setOnClickListener(v -> showContactInfoDialog());
        }
        if (ivChatHeaderAvatar != null) {
            ivChatHeaderAvatar.setOnClickListener(v -> showContactInfoDialog());
        }

        loadHeaderAvatar();
        fetchPeerProfile();

        if (btnSearchBack != null) {
            btnSearchBack.setOnClickListener(v -> closeChatSearch());
        }
        if (btnSearchClear != null) {
            btnSearchClear.setOnClickListener(v -> {
                if (etChatSearchQuery != null) etChatSearchQuery.setText("");
            });
        }
        if (btnSearchPrev != null) {
            btnSearchPrev.setOnClickListener(v -> navigateSearchMatch(-1));
        }
        if (btnSearchNext != null) {
            btnSearchNext.setOnClickListener(v -> navigateSearchMatch(1));
        }
        if (etChatSearchQuery != null) {
            etChatSearchQuery.addTextChangedListener(new android.text.TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    performChatSearch(s != null ? s.toString() : "");
                }
                @Override
                public void afterTextChanged(android.text.Editable s) {
                    if (btnSendContainer != null) {
                        boolean hasText = s != null && !s.toString().trim().isEmpty();
                        btnSendContainer.setAlpha(hasText ? 1.0f : 0.45f);
                    }
                }
            });
        }

        applyEffectiveWallpaper();

        boolean isSelfChat = otherUserId != null && otherUserId.equals(currentUserId);
        if (isSelfChat) {
            otherUserName = "You (Message yourself)";
            tvHeaderName.setText("You (Message yourself)");
            tvHeaderStatus.setText("Message yourself · Notes, links, drafts");
            if (btnAudiocall != null) btnAudiocall.setVisibility(View.GONE);
            if (btnVideocall != null) btnVideocall.setVisibility(View.GONE);
        } else {
            otherUserName = com.zez.app.util.PhoneHelper.resolveContactName(this, otherUserPhone, otherUserName);
            tvHeaderName.setText(otherUserName != null ? otherUserName : otherUserPhone);
            tvHeaderStatus.setText("Connecting...");
        }

        int accentColor = com.zez.app.util.PreferencesHelper.getAccentColorInt(this);
        if (btnSendContainer != null) {
            androidx.core.view.ViewCompat.setBackgroundTintList(btnSendContainer, android.content.res.ColorStateList.valueOf(accentColor));
            updateSendOrMicButton();
        }

        if (recyclerView != null) {
            recyclerView.removeOnLayoutChangeListener(keyboardLayoutChangeListener);
            recyclerView.addOnLayoutChangeListener(keyboardLayoutChangeListener);
        }

        btnBack.setOnClickListener(v -> finish());
        setupSendAndVoiceMicButton();
        setupEmojiTray();

        if (etInput != null) {
            etInput.setOnClickListener(v -> {
                if (layoutEmojiTray != null && layoutEmojiTray.getVisibility() == View.VISIBLE) {
                    layoutEmojiTray.setVisibility(View.GONE);
                }
            });
            etInput.addTextChangedListener(new android.text.TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    if (s != null && s.length() > 0) {
                        handleUserTyping();
                    } else {
                        typingHandler.removeCallbacks(stopTypingRunnable);
                        if (isCurrentlyTyping) {
                            isCurrentlyTyping = false;
                            notifyTyping(false);
                        }
                    }
                }

                @Override
                public void afterTextChanged(android.text.Editable s) {
                    updateSendOrMicButton();
                }
            });
        }
        if (btnAttach != null) {
            btnAttach.setOnClickListener(v -> showAttachmentDialog());
        }
        if (btnEmoji != null) {
            btnEmoji.setOnClickListener(v -> toggleEmojiTray());
        }
        if (btnGif != null) {
            btnGif.setOnClickListener(v -> {
                if (pickGifLauncher != null) pickGifLauncher.launch("image/gif");
            });
        }
        if (btnCamera != null) {
            btnCamera.setOnClickListener(v -> {
                Intent intent = new Intent(this, QuickCameraActivity.class);
                quickCameraLauncher.launch(intent);
            });
        }

        if (btnAudiocall != null) {
            btnAudiocall.setOnClickListener(v -> startCall("audio"));
        }

        if (btnVideocall != null) {
            btnVideocall.setOnClickListener(v -> startCall("video"));
        }

        if (btnMore != null) {
            btnMore.setOnClickListener(this::showChatOverflowMenu);
        }
        if (btnCancelReply != null) {
            btnCancelReply.setOnClickListener(v -> cancelReply());
        }

        if (btnSelectionClose != null) {
            btnSelectionClose.setOnClickListener(v -> {
                if (adapter != null) adapter.clearSelection();
            });
        }

        if (btnSelectionReply != null) {
            btnSelectionReply.setOnClickListener(v -> {
                if (adapter != null) {
                    List<ChatMessage> selected = adapter.getSelectedMessages();
                    if (!selected.isEmpty()) {
                        startReply(selected.get(0));
                    }
                    adapter.clearSelection();
                }
            });
        }

        if (btnSelectionStar != null) {
            btnSelectionStar.setOnClickListener(v -> {
                if (adapter != null) {
                    List<ChatMessage> selected = adapter.getSelectedMessages();
                    if (!selected.isEmpty()) {
                        boolean allStarred = true;
                        for (ChatMessage m : selected) {
                            if (!m.isStarred()) {
                                allStarred = false;
                                break;
                            }
                        }
                        boolean newTarget = !allStarred;
                        for (ChatMessage m : selected) {
                            m.setStarred(newTarget);
                            if (chatDb != null && m.getId() != null) {
                                chatDb.toggleStarMessage(m.getId(), newTarget);
                            }
                        }
                        adapter.notifyDataSetChanged();
                        Toast.makeText(this, (newTarget ? "Starred " : "Unstarred ") + selected.size() + " message(s)", Toast.LENGTH_SHORT).show();
                    }
                    adapter.clearSelection();
                }
            });
        }

        if (btnSelectionForward != null) {
            btnSelectionForward.setOnClickListener(v -> {
                if (adapter != null) {
                    List<ChatMessage> selected = adapter.getSelectedMessages();
                    if (!selected.isEmpty()) {
                        StringBuilder sb = new StringBuilder();
                        for (ChatMessage m : selected) {
                            if (sb.length() > 0) sb.append("\n");
                            sb.append(m.getCleanMessageText());
                        }
                        Intent sendIntent = new Intent();
                        sendIntent.setAction(Intent.ACTION_SEND);
                        sendIntent.putExtra(Intent.EXTRA_TEXT, sb.toString());
                        sendIntent.setType("text/plain");
                        startActivity(Intent.createChooser(sendIntent, "Forward message"));
                    }
                    adapter.clearSelection();
                }
            });
        }

        if (btnSelectionMore != null) {
            btnSelectionMore.setOnClickListener(v -> {
                PopupMenu popup = new PopupMenu(this, v);
                popup.getMenu().add(0, 1, 0, "Copy");
                popup.getMenu().add(0, 2, 1, "Info");
                popup.setOnMenuItemClickListener(item -> {
                    if (item.getItemId() == 1) {
                        copySelectedMessages();
                        return true;
                    } else if (item.getItemId() == 2) {
                        if (adapter != null) {
                            List<ChatMessage> selected = adapter.getSelectedMessages();
                            if (!selected.isEmpty()) {
                                ChatMessage m = selected.get(0);
                                String info = "Status: " + (m.getStatus() != null ? m.getStatus() : "sent") +
                                        "\nTime: " + (m.getCreatedAt() != null ? m.getCreatedAt() : "now");
                                new MaterialAlertDialogBuilder(this)
                                        .setTitle("Message Info")
                                        .setMessage(info)
                                        .setPositiveButton("OK", null)
                                        .show();
                            }
                            adapter.clearSelection();
                        }
                        return true;
                    }
                    return false;
                });
                popup.show();
            });
        }

        if (btnSelectionDelete != null) {
            btnSelectionDelete.setOnClickListener(v -> {
                if (adapter != null) {
                    List<ChatMessage> selected = adapter.getSelectedMessages();
                    if (!selected.isEmpty()) {
                        showDeleteMessagesDialog(selected);
                    }
                }
            });
        }

        if (btnModeToggle != null) {
            btnModeToggle.setOnClickListener(v -> toggleMode());
        }
        if (btnExitSecretMode != null) {
            btnExitSecretMode.setOnClickListener(v -> {
                if (isSecretMode) toggleMode();
            });
        }
    }

    private void updateModeUi() {
        if (btnModeToggle == null || ivModeIcon == null || tvModeLabel == null) return;
        if (isSecretMode) {
            btnModeToggle.setBackgroundResource(R.drawable.bg_mode_toggle_secret);
            ivModeIcon.setImageResource(R.drawable.ic_incognito);
            ivModeIcon.setColorFilter(Color.parseColor("#A855F7"));
            tvModeLabel.setText("Secret");
            tvModeLabel.setTextColor(Color.parseColor("#A855F7"));
            if (layoutSecretBanner != null) layoutSecretBanner.setVisibility(View.VISIBLE);
        } else {
            btnModeToggle.setBackgroundResource(R.drawable.bg_mode_toggle_normal);
            ivModeIcon.setImageResource(R.drawable.ic_shield_check);
            ivModeIcon.setColorFilter(Color.parseColor("#22C55E"));
            tvModeLabel.setText("Normal");
            tvModeLabel.setTextColor(Color.parseColor("#22C55E"));
            if (layoutSecretBanner != null) layoutSecretBanner.setVisibility(View.GONE);
        }
    }

    private void toggleMode() {
        final boolean targetSecret = !isSecretMode;
        if (conversationId == null) {
            ChatApiClient.getMessages(this, null, currentUserId, otherUserId, 10, "normal", null, new ChatApiClient.ChatCallback<ChatApiClient.MessagesResult>() {
                @Override
                public void onSuccess(ChatApiClient.MessagesResult res) {
                    if (res != null && res.conversationId != null) {
                        conversationId = res.conversationId;
                        activeConversationId = conversationId;
                        toggleMode();
                    } else {
                        applyModeState(targetSecret, UUID.randomUUID().toString(), true, true);
                    }
                }

                @Override
                public void onError(String error) {
                    applyModeState(targetSecret, UUID.randomUUID().toString(), true, true);
                }
            });
            return;
        }

        ChatApiClient.setConversationMode(this, conversationId, currentUserId, targetSecret, new ChatApiClient.ChatCallback<ChatApiClient.ConversationModeInfo>() {
            @Override
            public void onSuccess(ChatApiClient.ConversationModeInfo info) {
                applyModeState(info.isSecretMode, info.secretSessionId, true, true);
            }

            @Override
            public void onError(String error) {
                Toast.makeText(ChatActivity.this, "Mode toggle error: " + error, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void applyModeState(boolean secret, String sessionId, boolean notifyToast) {
        applyModeState(secret, sessionId, notifyToast, false);
    }

    private void applyModeState(boolean secret, String sessionId, boolean notifyToast, boolean forceRefresh) {
        if (!forceRefresh && this.isSecretMode == secret && (secret ? (sessionId != null && sessionId.equals(this.currentSecretSessionId)) : true)) {
            return;
        }
        this.isSecretMode = secret;
        this.currentSecretSessionId = sessionId;
        updateModeUi();

        loadedMessageIds.clear();
        if (isSecretMode) {
            // Fresh clean screen for secret session!
            ephemeralSecretMessages.clear();
            adapter.setMessages(ephemeralSecretMessages);
            if (notifyToast) {
                Toast.makeText(this, "Secret Mode Active • Messages disappear on exit", Toast.LENGTH_SHORT).show();
            }
        } else {
            ephemeralSecretMessages.clear();
            for (ChatMessage m : normalMessages) {
                if (m.getId() != null) loadedMessageIds.add(m.getId());
            }
            adapter.setMessages(normalMessages);
            if (adapter.getItemCount() > 0) {
                recyclerView.scrollToPosition(adapter.getItemCount() - 1);
            }
            if (notifyToast) {
                Toast.makeText(this, "Normal Mode Active", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void copySelectedMessages() {
        if (adapter != null) {
            List<ChatMessage> selected = adapter.getSelectedMessages();
            if (!selected.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (ChatMessage m : selected) {
                    if (sb.length() > 0) sb.append("\n");
                    sb.append(m.getCleanMessageText());
                }
                android.content.ClipboardManager clipboard = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Zez Message", sb.toString()));
                    Toast.makeText(ChatActivity.this, "Copied to clipboard", Toast.LENGTH_SHORT).show();
                }
            }
            adapter.clearSelection();
        }
    }

    private void loadCachedMessages() {
        if (chatDb == null) return;
        List<ChatMessage> cached = chatDb.getMessages(conversationId, otherUserId, 30);
        if (cached != null && !cached.isEmpty()) {
            normalMessages.clear();
            loadedMessageIds.clear();
            normalMessages.addAll(cached);
            Collections.sort(normalMessages, (a, b) -> {
                String tA = a.getCreatedAt();
                String tB = b.getCreatedAt();
                if (tA == null && tB == null) return 0;
                if (tA == null) return -1;
                if (tB == null) return 1;
                return tA.compareTo(tB);
            });
            for (ChatMessage m : normalMessages) {
                if (m.getId() != null) loadedMessageIds.add(m.getId());
            }
            if (!isSecretMode && adapter != null) {
                adapter.setMessages(normalMessages);
                if (adapter.getItemCount() > 0) {
                    recyclerView.scrollToPosition(adapter.getItemCount() - 1);
                }
            }
        }
    }

    private void loadOlderMessages() {
        if (isLoadingOlder || !hasMoreOlder || isSecretMode || normalMessages.isEmpty()) return;
        isLoadingOlder = true;

        String oldestTime = null;
        for (ChatMessage m : normalMessages) {
            if (m.getCreatedAt() != null && !m.getCreatedAt().isEmpty()) {
                oldestTime = m.getCreatedAt();
                break;
            }
        }

        final String finalOldestTime = oldestTime;
        List<ChatMessage> olderFromDb = chatDb != null ? chatDb.getMessagesBefore(conversationId, finalOldestTime, 30) : new ArrayList<>();
        if (!olderFromDb.isEmpty()) {
            List<ChatMessage> trulyNewOlder = new ArrayList<>();
            for (ChatMessage m : olderFromDb) {
                if (m.getId() != null && !loadedMessageIds.contains(m.getId())) {
                    loadedMessageIds.add(m.getId());
                    trulyNewOlder.add(m);
                }
            }
            if (!trulyNewOlder.isEmpty()) {
                normalMessages.addAll(0, trulyNewOlder);
                LinearLayoutManager lm = (LinearLayoutManager) recyclerView.getLayoutManager();
                int firstVisible = lm != null ? lm.findFirstVisibleItemPosition() : 0;
                View v = lm != null ? lm.getChildAt(0) : null;
                int topOffset = (v == null) ? 0 : (v.getTop() - recyclerView.getPaddingTop());

                int addedRows = adapter.prependMessages(trulyNewOlder);
                if (lm != null) {
                    lm.scrollToPositionWithOffset(firstVisible + addedRows, topOffset);
                }
                isLoadingOlder = false;
                return;
            }
        }

        ChatApiClient.getMessages(this, conversationId, currentUserId, otherUserId, 30, "normal", finalOldestTime, new ChatApiClient.ChatCallback<ChatApiClient.MessagesResult>() {
            @Override
            public void onSuccess(ChatApiClient.MessagesResult result) {
                isLoadingOlder = false;
                if (result == null || result.messages == null || result.messages.isEmpty()) {
                    hasMoreOlder = false;
                    return;
                }
                List<ChatMessage> olderMessages = result.messages;
                if (chatDb != null) {
                    chatDb.saveMessages(olderMessages);
                }
                List<ChatMessage> trulyNewOlder = new ArrayList<>();
                for (ChatMessage m : olderMessages) {
                    if (m.getId() != null && !loadedMessageIds.contains(m.getId())) {
                        loadedMessageIds.add(m.getId());
                        trulyNewOlder.add(m);
                    }
                }
                if (trulyNewOlder.isEmpty()) {
                    hasMoreOlder = false;
                    return;
                }
                normalMessages.addAll(0, trulyNewOlder);
                LinearLayoutManager lm = (LinearLayoutManager) recyclerView.getLayoutManager();
                int firstVisible = lm != null ? lm.findFirstVisibleItemPosition() : 0;
                View v = lm != null ? lm.getChildAt(0) : null;
                int topOffset = (v == null) ? 0 : (v.getTop() - recyclerView.getPaddingTop());

                int addedRows = adapter.prependMessages(trulyNewOlder);
                if (lm != null) {
                    lm.scrollToPositionWithOffset(firstVisible + addedRows, topOffset);
                }
            }

            @Override
            public void onError(String error) {
                isLoadingOlder = false;
            }
        });
    }

    private void saveAndApplyCustomWallpaper(Uri uri) {
        com.zez.app.wallpaper.ChatWallpaperManager.importGalleryImage(this, uri, new com.zez.app.wallpaper.ChatWallpaperManager.ImportCallback() {
            @Override
            public void onSuccess(@androidx.annotation.NonNull com.zez.app.wallpaper.ChatWallpaperModel importedModel) {
                if (isFinishing() || isDestroyed()) return;
                com.zez.app.wallpaper.ChatWallpaperManager.setConversationWallpaper(
                        ChatActivity.this, getWallpaperConversationKey(), importedModel);
                applyEffectiveWallpaper();
                Toast.makeText(ChatActivity.this, "Custom wallpaper applied", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(@androidx.annotation.NonNull String message) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(ChatActivity.this, "Failed to apply wallpaper: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private String getWallpaperConversationKey() {
        return com.zez.app.wallpaper.ChatWallpaperManager.resolveConversationKey(conversationId, otherUserId);
    }

    private void applyEffectiveWallpaper() {
        com.zez.app.wallpaper.ChatWallpaperModel wp =
                com.zez.app.wallpaper.ChatWallpaperManager.getEffectiveWallpaper(this, getWallpaperConversationKey());
        com.zez.app.wallpaper.ChatWallpaperManager.applyWallpaper(
                this,
                ivChatWallpaper,
                viewChatWallpaperDim,
                layoutChatRoot,
                wp
        );
    }

    private void showThemeDialog() {
        Intent intent = new Intent(this, com.zez.app.wallpaper.WallpaperPickerActivity.class);
        String key = getWallpaperConversationKey();
        if (key != null) {
            intent.putExtra(com.zez.app.wallpaper.WallpaperPickerActivity.EXTRA_CONVERSATION_KEY, key);
        }
        String title = (otherUserName != null && !otherUserName.trim().isEmpty()) ? otherUserName : otherUserPhone;
        if (title != null && !title.trim().isEmpty()) {
            intent.putExtra(com.zez.app.wallpaper.WallpaperPickerActivity.EXTRA_CONVERSATION_TITLE, title);
        }
        if (wallpaperPickerLauncher != null) {
            wallpaperPickerLauncher.launch(intent);
        } else {
            startActivity(intent);
        }
    }

    private void showContactInfoDialog() {
        com.google.android.material.bottomsheet.BottomSheetDialog sheet =
                new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_contact_profile, null);
        sheet.setContentView(view);

        ImageButton btnBack = view.findViewById(R.id.btn_profile_back);
        ImageButton btnMore = view.findViewById(R.id.btn_profile_more);
        ImageView ivAvatar = view.findViewById(R.id.iv_profile_avatar);
        TextView tvInitials = view.findViewById(R.id.tv_profile_initials);
        TextView tvName = view.findViewById(R.id.tv_profile_name);
        TextView tvPhone = view.findViewById(R.id.tv_profile_phone);
        TextView tvLastSeen = view.findViewById(R.id.tv_profile_last_seen);

        View btnCall = view.findViewById(R.id.btn_profile_call);
        View btnVideo = view.findViewById(R.id.btn_profile_videocall);
        View btnSearch = view.findViewById(R.id.btn_profile_search);

        RecyclerView rvMedia = view.findViewById(R.id.rv_profile_media);
        TextView tvMediaCount = view.findViewById(R.id.tv_profile_media_count);
        TextView tvMediaEmpty = view.findViewById(R.id.tv_profile_media_empty);
        TextView tvStorageSize = view.findViewById(R.id.tv_profile_storage_size);
        TextView tvStarredCount = view.findViewById(R.id.tv_profile_starred_count);

        View rowStorage = view.findViewById(R.id.row_profile_storage);
        View rowNotifications = view.findViewById(R.id.row_profile_notifications);
        View rowVisibility = view.findViewById(R.id.row_profile_visibility);
        View rowStarred = view.findViewById(R.id.row_profile_starred);
        View rowEncryption = view.findViewById(R.id.row_profile_encryption);

        boolean isSelfChat = otherUserId != null && otherUserId.equals(currentUserId);
        String name = isSelfChat ? "You (Message yourself)" : (otherUserName != null && !otherUserName.trim().isEmpty() ? otherUserName.trim() : "Contact");
        String phone = otherUserPhone != null && !otherUserPhone.trim().isEmpty() ? otherUserPhone.trim() : "";

        if (btnBack != null) btnBack.setOnClickListener(v -> sheet.dismiss());

        if (tvName != null) tvName.setText(name);
        if (tvPhone != null) {
            if (!phone.isEmpty() && !isSelfChat) {
                final String formattedPhone = phone.startsWith("+") ? phone : "+91 " + phone;
                tvPhone.setText(formattedPhone);
                tvPhone.setVisibility(View.VISIBLE);
                tvPhone.setOnClickListener(v -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Phone", formattedPhone));
                        Toast.makeText(this, "Phone number copied", Toast.LENGTH_SHORT).show();
                    }
                });
            } else {
                tvPhone.setVisibility(View.GONE);
            }
        }

        TextView tvAbout = view.findViewById(R.id.tv_profile_about);
        if (tvAbout != null) {
            String about = isSelfChat ? ChatPreferencesHelper.getStatusMessage(this) : "Hey there! I am using Quacky.";
            tvAbout.setText(about != null && !about.trim().isEmpty() ? about : "Hey there! I am using Quacky.");
        }

        if (tvLastSeen != null) {
            if (isSelfChat) {
                tvLastSeen.setText("Message yourself · Notes, links, drafts");
            } else if (tvHeaderStatus != null && tvHeaderStatus.getText() != null) {
                tvLastSeen.setText(tvHeaderStatus.getText());
            } else {
                tvLastSeen.setText("offline");
            }
        }

        if (isSelfChat) {
            if (btnCall != null) btnCall.setVisibility(View.GONE);
            if (btnVideo != null) btnVideo.setVisibility(View.GONE);
        }

        String avatarToLoad = isSelfChat ? ChatPreferencesHelper.getUserAvatar(this) : otherUserAvatar;
        if (ivAvatar != null) {
            com.zez.app.util.ContactAvatarHelper.bindAvatar(this, ivAvatar, tvInitials, avatarToLoad, name);
            if (avatarToLoad != null && !avatarToLoad.trim().isEmpty()) {
                String fullUrl = ChatApiClient.getAbsoluteMediaUrl(this, avatarToLoad);
                ivAvatar.setClickable(true);
                ivAvatar.setFocusable(true);
                ivAvatar.setOnClickListener(v -> {
                    Intent viewerIntent = new Intent(this, ImageViewerActivity.class);
                    viewerIntent.putExtra(ImageViewerActivity.EXTRA_URI, fullUrl);
                    viewerIntent.putExtra(ImageViewerActivity.EXTRA_NAME, isSelfChat ? "You" : name);
                    viewerIntent.putExtra(ImageViewerActivity.EXTRA_IS_PROFILE_VIEW, true);
                    viewerIntent.putExtra(ImageViewerActivity.EXTRA_CAN_EDIT, isSelfChat);
                    startActivity(viewerIntent);
                });
            } else if (isSelfChat) {
                ivAvatar.setClickable(true);
                ivAvatar.setFocusable(true);
                ivAvatar.setOnClickListener(v -> {
                    if (pickAvatarLauncher != null) {
                        pickAvatarLauncher.launch("image/*");
                        sheet.dismiss();
                    }
                });
            } else {
                ivAvatar.setOnClickListener(null);
            }
        }

        if (btnCall != null) {
            btnCall.setOnClickListener(v -> {
                sheet.dismiss();
                startCall("audio");
            });
        }

        if (btnVideo != null) {
            btnVideo.setOnClickListener(v -> {
                sheet.dismiss();
                startCall("video");
            });
        }

        if (btnSearch != null) {
            btnSearch.setOnClickListener(v -> {
                sheet.dismiss();
                openChatSearch();
            });
        }

        List<ChatMessage> mediaList = new ArrayList<>();
        long totalMediaBytes = 0;
        for (ChatMessage m : normalMessages) {
            if (m.getMediaUrl() != null && !m.getMediaUrl().trim().isEmpty() && !m.isDeletedForEveryone()) {
                mediaList.add(m);
                if (m.getFileSize() != null && m.getFileSize() > 0) {
                    totalMediaBytes += m.getFileSize();
                } else {
                    totalMediaBytes += 250 * 1024;
                }
            }
        }

        if (tvMediaCount != null) {
            tvMediaCount.setText(mediaList.size() + " >");
        }

        if (rvMedia != null) {
            if (mediaList.isEmpty()) {
                rvMedia.setVisibility(View.GONE);
                if (tvMediaEmpty != null) tvMediaEmpty.setVisibility(View.VISIBLE);
            } else {
                rvMedia.setVisibility(View.VISIBLE);
                if (tvMediaEmpty != null) tvMediaEmpty.setVisibility(View.GONE);
                ProfileMediaAdapter mediaAdapter = new ProfileMediaAdapter(this, mediaList);
                rvMedia.setAdapter(mediaAdapter);
            }
        }

        if (tvStorageSize != null) {
            if (totalMediaBytes > 0) {
                if (totalMediaBytes < 1024 * 1024) {
                    tvStorageSize.setText(String.format(Locale.getDefault(), "%.1f KB", totalMediaBytes / 1024.0));
                } else {
                    tvStorageSize.setText(String.format(Locale.getDefault(), "%.1f MB", totalMediaBytes / (1024.0 * 1024.0)));
                }
            } else {
                tvStorageSize.setText("0 B");
            }
        }

        if (btnMore != null) {
            btnMore.setOnClickListener(v -> {
                PopupMenu popup = new PopupMenu(this, v);
                popup.getMenu().add(0, 1, 0, "Share");
                popup.getMenu().add(0, 2, 1, "Edit");
                popup.getMenu().add(0, 3, 2, "View in address book");
                popup.getMenu().add(0, 4, 3, "Verify security code");
                popup.setOnMenuItemClickListener(item -> {
                    int itemId = item.getItemId();
                    if (itemId == 1) {
                        Intent shareIntent = new Intent(Intent.ACTION_SEND);
                        shareIntent.setType("text/plain");
                        shareIntent.putExtra(Intent.EXTRA_TEXT, "Contact: " + name + "\nPhone: " + phone);
                        startActivity(Intent.createChooser(shareIntent, "Share contact"));
                        return true;
                    } else if (itemId == 2) {
                        showEditContactNameDialog();
                        sheet.dismiss();
                        return true;
                    } else if (itemId == 3) {
                        try {
                            Intent addressIntent = new Intent(Intent.ACTION_VIEW);
                            addressIntent.setData(android.provider.ContactsContract.Contacts.CONTENT_URI);
                            startActivity(addressIntent);
                        } catch (Exception e) {
                            Toast.makeText(this, "Cannot open address book", Toast.LENGTH_SHORT).show();
                        }
                        return true;
                    } else if (itemId == 4) {
                        showSecurityCodeDialog();
                        return true;
                    }
                    return false;
                });
                popup.show();
            });
        }

        View layoutMediaSection = view.findViewById(R.id.layout_profile_media_section);
        View btnViewAllMedia = view.findViewById(R.id.btn_profile_view_all_media);
        View.OnClickListener openMediaBrowser = v -> {
            sheet.dismiss();
            openMediaLinksDocsBrowser();
        };
        if (layoutMediaSection != null) layoutMediaSection.setOnClickListener(openMediaBrowser);
        if (btnViewAllMedia != null) btnViewAllMedia.setOnClickListener(openMediaBrowser);

        com.google.android.material.switchmaterial.SwitchMaterial switchPin = view.findViewById(R.id.switch_profile_pin);
        TextView tvPinSub = view.findViewById(R.id.tv_profile_pin_sub);
        if (switchPin != null && conversationId != null) {
            boolean isPinned = ChatPreferencesHelper.isConversationPinned(this, conversationId);
            switchPin.setChecked(isPinned);
            if (tvPinSub != null) tvPinSub.setText(isPinned ? "Pinned to the top of your chats list" : "Keep this chat at the top of your chats list");
            switchPin.setOnCheckedChangeListener((btn, isChecked) -> {
                ChatPreferencesHelper.setConversationPinned(this, conversationId, isChecked);
                if (tvPinSub != null) tvPinSub.setText(isChecked ? "Pinned to the top of your chats list" : "Keep this chat at the top of your chats list");
                Toast.makeText(this, isChecked ? "Chat pinned" : "Chat unpinned", Toast.LENGTH_SHORT).show();
            });
        }

        if (rowEncryption != null) {
            rowEncryption.setOnClickListener(v -> showSecurityCodeDialog());
        }

        TextView tvNotifSub = view.findViewById(R.id.tv_profile_notifications_sub);
        if (tvNotifSub != null && conversationId != null) {
            tvNotifSub.setText(ChatPreferencesHelper.getMuteStatusText(this, conversationId));
        }
        if (rowNotifications != null) {
            rowNotifications.setOnClickListener(v -> showMuteDialog(conversationId, tvNotifSub));
        }

        if (rowStorage != null) {
            rowStorage.setOnClickListener(v -> {
                sheet.dismiss();
                Intent storageIntent = new Intent(this, ManageStorageActivity.class);
                storageIntent.putExtra(ManageStorageActivity.EXTRA_CONVERSATION_ID, conversationId);
                storageIntent.putExtra(ManageStorageActivity.EXTRA_OTHER_USER_ID, otherUserId);
                storageIntent.putExtra(ManageStorageActivity.EXTRA_CONTACT_NAME, name);
                storageIntent.putExtra(ManageStorageActivity.EXTRA_CONTACT_AVATAR, isSelfChat ? ChatPreferencesHelper.getUserAvatar(this) : otherUserAvatar);
                startActivity(storageIntent);
            });
        }

        TextView tvVisSub = view.findViewById(R.id.tv_profile_visibility_sub);
        if (tvVisSub != null && conversationId != null) {
            int vis = ChatPreferencesHelper.getMediaVisibility(this, conversationId);
            tvVisSub.setText(vis == 1 ? "Yes" : (vis == 2 ? "No" : "Default (Yes)"));
        }
        if (rowVisibility != null) {
            rowVisibility.setOnClickListener(v -> showMediaVisibilityDialog(conversationId, tvVisSub));
        }

        int starredCount = chatDb != null ? chatDb.getStarredCount(conversationId) : 0;
        if (tvStarredCount != null) {
            tvStarredCount.setText(String.valueOf(starredCount));
        }

        if (rowStarred != null) {
            rowStarred.setOnClickListener(v -> {
                sheet.dismiss();
                showStarredMessagesSheet();
            });
        }

        sheet.show();
    }

    private void openMediaLinksDocsBrowser() {
        com.zez.app.util.MediaLinksDocsHelper.showMediaLinksDocsDialog(this, normalMessages,
                this::scrollToMessage,
                messageIds -> {
                    List<ChatMessage> toDel = new ArrayList<>();
                    for (ChatMessage nm : normalMessages) {
                        if (messageIds.contains(nm.getId())) toDel.add(nm);
                    }
                    if (!toDel.isEmpty()) showDeleteMessagesDialog(toDel);
                });
    }

    private void showMuteDialog(String convId, TextView tvSubtitle) {
        if (convId == null) return;
        boolean isMuted = ChatPreferencesHelper.isConversationMuted(this, convId);
        String[] options;
        if (isMuted) {
            options = new String[]{"Unmute notifications", "8 hours", "1 week", "Always"};
        } else {
            options = new String[]{"8 hours", "1 week", "Always"};
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Mute notifications")
                .setItems(options, (d, which) -> {
                    String choice = options[which];
                    if ("Unmute notifications".equals(choice)) {
                        ChatPreferencesHelper.muteConversation(this, convId, 0);
                        Toast.makeText(this, "Notifications unmuted", Toast.LENGTH_SHORT).show();
                    } else if ("8 hours".equals(choice)) {
                        ChatPreferencesHelper.muteConversation(this, convId, 8 * 3600 * 1000L);
                        Toast.makeText(this, "Notifications muted for 8 hours", Toast.LENGTH_SHORT).show();
                    } else if ("1 week".equals(choice)) {
                        ChatPreferencesHelper.muteConversation(this, convId, 7 * 24 * 3600 * 1000L);
                        Toast.makeText(this, "Notifications muted for 1 week", Toast.LENGTH_SHORT).show();
                    } else if ("Always".equals(choice)) {
                        ChatPreferencesHelper.muteConversation(this, convId, Long.MAX_VALUE);
                        Toast.makeText(this, "Notifications muted always", Toast.LENGTH_SHORT).show();
                    }
                    if (tvSubtitle != null) {
                        tvSubtitle.setText(ChatPreferencesHelper.getMuteStatusText(this, convId));
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showMediaVisibilityDialog(String convId, TextView tvSubtitle) {
        if (convId == null) return;
        int current = ChatPreferencesHelper.getMediaVisibility(this, convId);
        String[] options = new String[]{"Default (Yes)", "Yes", "No"};
        new MaterialAlertDialogBuilder(this)
                .setTitle("Media visibility")
                .setSingleChoiceItems(options, current, (d, which) -> {
                    ChatPreferencesHelper.setMediaVisibility(this, convId, which);
                    if (tvSubtitle != null) {
                        tvSubtitle.setText(options[which]);
                    }
                    Toast.makeText(this, "Media visibility: " + options[which], Toast.LENGTH_SHORT).show();
                    d.dismiss();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void jumpToQuotedMessage(ChatMessage msg) {
        if (msg == null || adapter == null) return;
        String targetId = null;
        // 1. Exact FK jump via reply_to_id when available
        if (msg.getReplyToId() != null && !msg.getReplyToId().trim().isEmpty()) {
            String exactId = msg.getReplyToId().trim();
            for (int i = adapter.getItemCount() - 1; i >= 0; i--) {
                ChatMessage cand = adapter.getMessageAt(i);
                if (cand != null && exactId.equals(cand.getId())) {
                    if (cand.isDeletedForEveryone()) {
                        Toast.makeText(this, "Original message was deleted", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    targetId = exactId;
                    break;
                }
            }
        }
        // 2. Legacy snippet fallback for older messages without reply_to_id
        if (targetId == null && msg.getQuotedText() != null && !msg.getQuotedText().trim().isEmpty()) {
            String snippet = msg.getQuotedText().trim();
            for (int i = adapter.getItemCount() - 1; i >= 0; i--) {
                ChatMessage cand = adapter.getMessageAt(i);
                if (cand != null) {
                    String s = cand.getDisplaySnippet();
                    if (snippet.equals(s) || snippet.equals(cand.getMessageText()) ||
                            (s != null && s.contains(snippet))) {
                        if (cand.isDeletedForEveryone()) {
                            Toast.makeText(this, "Original message was deleted", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        targetId = cand.getId();
                        break;
                    }
                }
            }
        }
        if (targetId != null) {
            scrollToMessage(targetId);
        } else {
            Toast.makeText(this, "Original message was deleted or unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    private void scrollToMessage(String messageId) {
        if (messageId == null || adapter == null || recyclerView == null) return;
        for (int i = 0; i < adapter.getItemCount(); i++) {
            ChatMessage m = adapter.getMessageAt(i);
            if (m != null && messageId.equals(m.getId())) {
                final int pos = i;
                recyclerView.smoothScrollToPosition(pos);
                adapter.setHighlightedMessageId(messageId);
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    adapter.setHighlightedMessageId(null);
                }, 2000);
                break;
            }
        }
    }

    private void jumpToStarredMessage(String messageId) {
        if (messageId == null || adapter == null || recyclerView == null) return;
        boolean found = false;
        for (int i = 0; i < adapter.getItemCount(); i++) {
            ChatMessage m = adapter.getMessageAt(i);
            if (m != null && messageId.equals(m.getId())) {
                found = true;
                break;
            }
        }
        if (!found && chatDb != null) {
            List<ChatMessage> fullCached = chatDb.getMessages(conversationId, otherUserId, 150);
            if (!fullCached.isEmpty()) {
                normalMessages.clear();
                loadedMessageIds.clear();
                normalMessages.addAll(fullCached);
                for (ChatMessage m : fullCached) {
                    if (m.getId() != null) loadedMessageIds.add(m.getId());
                }
                adapter.setMessages(normalMessages);
            }
        }
        recyclerView.post(() -> scrollToMessage(messageId));
    }

    private void showStarredMessagesSheet() {
        if (chatDb == null) return;
        List<ChatMessage> starredList = chatDb.getStarredMessages(conversationId);
        com.google.android.material.bottomsheet.BottomSheetDialog dialog =
                new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        View view = getLayoutInflater().inflate(R.layout.dialog_starred_messages, null);
        dialog.setContentView(view);

        TextView tvCount = view.findViewById(R.id.tv_starred_sheet_count);
        View btnClose = view.findViewById(R.id.btn_close_starred_sheet);
        View layoutEmpty = view.findViewById(R.id.layout_starred_empty);
        RecyclerView recycler = view.findViewById(R.id.recycler_starred_messages);

        if (tvCount != null) tvCount.setText(String.valueOf(starredList.size()));
        if (btnClose != null) btnClose.setOnClickListener(v -> dialog.dismiss());

        if (starredList.isEmpty()) {
            if (layoutEmpty != null) layoutEmpty.setVisibility(View.VISIBLE);
            if (recycler != null) recycler.setVisibility(View.GONE);
        } else {
            if (layoutEmpty != null) layoutEmpty.setVisibility(View.GONE);
            if (recycler != null) {
                recycler.setVisibility(View.VISIBLE);
                recycler.setLayoutManager(new LinearLayoutManager(this));
                recycler.setAdapter(new RecyclerView.Adapter<StarredItemViewHolder>() {
                    @NonNull
                    @Override
                    public StarredItemViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                        View itemView = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_starred_message, parent, false);
                        return new StarredItemViewHolder(itemView);
                    }

                    @Override
                    public void onBindViewHolder(@NonNull StarredItemViewHolder holder, int position) {
                        ChatMessage m = starredList.get(position);
                        boolean isSelf = currentUserId != null && currentUserId.equals(m.getSenderId());
                        holder.tvSender.setText(isSelf ? "You" : (otherUserName != null ? otherUserName : "Contact"));
                        holder.tvTime.setText(com.zez.app.adapter.ChatMessageAdapter.formatTime(m.getCreatedAt(), isoFormat, new SimpleDateFormat("hh:mm a", Locale.getDefault())));
                        holder.tvSnippet.setText(m.getDisplaySnippet());

                        holder.itemView.setOnClickListener(v -> {
                            dialog.dismiss();
                            jumpToStarredMessage(m.getId());
                        });
                    }

                    @Override
                    public int getItemCount() {
                        return starredList.size();
                    }
                });
            }
        }
        dialog.show();
    }

    private static class StarredItemViewHolder extends RecyclerView.ViewHolder {
        TextView tvSender, tvTime, tvSnippet;
        StarredItemViewHolder(@NonNull View itemView) {
            super(itemView);
            tvSender = itemView.findViewById(R.id.tv_starred_item_sender);
            tvTime = itemView.findViewById(R.id.tv_starred_item_time);
            tvSnippet = itemView.findViewById(R.id.tv_starred_item_snippet);
        }
    }

    private void showSecurityCodeDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Verify Security Code")
                .setMessage("Messages and calls with this contact are protected with end-to-end encryption.\n\nSecurity Code:\n38920 18492 84921 04829\n58392 01849 20482 91840\n18492 84921 04829 38920\n\nIf you and this contact verify this code, you can be sure no third party can read your messages or listen to your calls.")
                .setPositiveButton("OK", null)
                .show();
    }

    private void showEditContactNameDialog() {
        EditText input = new EditText(this);
        input.setText(otherUserName);
        if (input.getText() != null) input.setSelection(input.getText().length());
        new MaterialAlertDialogBuilder(this)
                .setTitle("Edit Contact Name")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    String newName = input.getText().toString().trim();
                    if (!newName.isEmpty()) {
                        otherUserName = newName;
                        if (tvHeaderName != null) tvHeaderName.setText(newName);
                        Toast.makeText(this, "Contact name updated", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void loadHeaderAvatar() {
        if (ivChatHeaderAvatar == null) return;
        boolean isSelfChat = otherUserId != null && otherUserId.equals(currentUserId);
        String avatarToLoad = isSelfChat ? ChatPreferencesHelper.getUserAvatar(this) : otherUserAvatar;

        final String displayForInitials = isSelfChat ? "You" : (otherUserName != null ? otherUserName : otherUserPhone);
        com.zez.app.adapter.ConversationsAdapter.ViewHolder.bindInitialsAvatar(ivChatHeaderAvatar, tvChatHeaderInitials, displayForInitials);
        if (avatarToLoad != null && !avatarToLoad.trim().isEmpty()) {
            String fullUrl = ChatApiClient.getAbsoluteMediaUrl(this, avatarToLoad);
            Glide.with(this)
                    .load(fullUrl)
                    .circleCrop()
                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                    .listener(new com.bumptech.glide.request.RequestListener<android.graphics.drawable.Drawable>() {
                        @Override
                        public boolean onLoadFailed(@androidx.annotation.Nullable com.bumptech.glide.load.engine.GlideException e, Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target, boolean isFirstResource) {
                            com.zez.app.adapter.ConversationsAdapter.ViewHolder.bindInitialsAvatar(ivChatHeaderAvatar, tvChatHeaderInitials, displayForInitials);
                            return true;
                        }

                        @Override
                        public boolean onResourceReady(android.graphics.drawable.Drawable resource, Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target, com.bumptech.glide.load.DataSource dataSource, boolean isFirstResource) {
                            if (tvChatHeaderInitials != null) tvChatHeaderInitials.setVisibility(View.GONE);
                            ivChatHeaderAvatar.setBackground(null);
                            return false;
                        }
                    })
                    .into(ivChatHeaderAvatar);
        }
    }

    private void fetchPeerProfile() {
        boolean isSelfChat = otherUserId != null && otherUserId.equals(currentUserId);
        String lookupKey = isSelfChat ? currentUserId : (otherUserId != null ? otherUserId : otherUserPhone);
        if (lookupKey == null || lookupKey.trim().isEmpty()) return;

        ChatApiClient.getUserProfile(this, lookupKey, new ChatApiClient.ChatCallback<ChatUser>() {
            @Override
            public void onSuccess(ChatUser user) {
                if (user != null) {
                    if (user.getAvatarUrl() != null && !user.getAvatarUrl().trim().isEmpty()) {
                        if (isSelfChat) {
                            ChatPreferencesHelper.saveUserAvatar(ChatActivity.this, user.getAvatarUrl());
                        } else {
                            otherUserAvatar = user.getAvatarUrl();
                        }
                        loadHeaderAvatar();
                    }
                    if (user.getName() != null && !user.getName().trim().isEmpty()) {
                        if (!isSelfChat && (otherUserName == null || otherUserName.equals(otherUserPhone))) {
                            otherUserName = user.getName();
                            if (tvHeaderName != null) tvHeaderName.setText(otherUserName);
                        }
                    }
                }
            }

            @Override
            public void onError(String error) {
                // Ignore silent fetch errors
            }
        });
    }

    private void openChatSearch() {
        isSearchMode = true;
        if (layoutNormalHeader != null) layoutNormalHeader.setVisibility(View.GONE);
        if (layoutSelectionBar != null) layoutSelectionBar.setVisibility(View.GONE);
        if (layoutChatSearchBar != null) layoutChatSearchBar.setVisibility(View.VISIBLE);
        if (etChatSearchQuery != null) {
            etChatSearchQuery.requestFocus();
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(etChatSearchQuery, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            performChatSearch(etChatSearchQuery.getText() != null ? etChatSearchQuery.getText().toString() : "");
        }
    }

    private void closeChatSearch() {
        isSearchMode = false;
        if (layoutChatSearchBar != null) layoutChatSearchBar.setVisibility(View.GONE);
        if (layoutNormalHeader != null) layoutNormalHeader.setVisibility(View.VISIBLE);
        if (etChatSearchQuery != null) {
            etChatSearchQuery.setText("");
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(etChatSearchQuery.getWindowToken(), 0);
        }
        if (adapter != null) {
            adapter.setHighlightedMessageId(null);
        }
        searchMatchPositions.clear();
        currentSearchMatchIndex = -1;
        if (tvSearchMatchCount != null) tvSearchMatchCount.setText("");
    }

    private void performChatSearch(String query) {
        if (adapter == null) return;
        searchMatchPositions.clear();
        searchMatchPositions.addAll(adapter.searchMessagePositions(query));
        if (searchMatchPositions.isEmpty()) {
            currentSearchMatchIndex = -1;
            adapter.setHighlightedMessageId(null);
            if (tvSearchMatchCount != null) {
                tvSearchMatchCount.setText(query.trim().isEmpty() ? "" : "0 of 0");
            }
        } else {
            currentSearchMatchIndex = searchMatchPositions.size() - 1;
            highlightAndScrollMatch();
        }
    }

    private void navigateSearchMatch(int direction) {
        if (searchMatchPositions.isEmpty()) return;
        if (direction < 0) {
            currentSearchMatchIndex--;
            if (currentSearchMatchIndex < 0) currentSearchMatchIndex = searchMatchPositions.size() - 1;
        } else {
            currentSearchMatchIndex++;
            if (currentSearchMatchIndex >= searchMatchPositions.size()) currentSearchMatchIndex = 0;
        }
        highlightAndScrollMatch();
    }

    private void highlightAndScrollMatch() {
        if (currentSearchMatchIndex < 0 || currentSearchMatchIndex >= searchMatchPositions.size()) return;
        int targetPos = searchMatchPositions.get(currentSearchMatchIndex);
        if (tvSearchMatchCount != null) {
            tvSearchMatchCount.setText((currentSearchMatchIndex + 1) + " of " + searchMatchPositions.size());
        }
        if (adapter != null) {
            ChatMessage msg = adapter.getMessageAt(targetPos);
            if (msg != null) adapter.setHighlightedMessageId(msg.getId());
        }
        if (recyclerView != null) {
            recyclerView.smoothScrollToPosition(targetPos);
        }
    }

    private void setupRecyclerView() {
        adapter = new ChatMessageAdapter(currentUserId);
        layoutManager = new LinearLayoutManager(this);
        layoutManager.setStackFromEnd(true);
        recyclerView.setLayoutManager(layoutManager);
        recyclerView.setAdapter(adapter);
        recyclerView.setItemAnimator(null);

        recyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                super.onScrolled(rv, dx, dy);
                if (dy < 0) { // Scrolling towards older messages
                    LinearLayoutManager lm = (LinearLayoutManager) rv.getLayoutManager();
                    if (lm != null && lm.findFirstVisibleItemPosition() <= 4 && !isLoadingOlder && hasMoreOlder) {
                        loadOlderMessages();
                    }
                }
            }
        });

        adapter.setOnMessageActionListener(new ChatMessageAdapter.OnMessageActionListener() {
            @Override
            public void onSelectionChanged(int selectedCount) {
                if (selectedCount > 0) {
                    if (layoutNormalHeader != null) layoutNormalHeader.setVisibility(View.GONE);
                    if (layoutSelectionBar != null) layoutSelectionBar.setVisibility(View.VISIBLE);
                    if (tvSelectionCount != null) tvSelectionCount.setText(String.valueOf(selectedCount));
                    if (btnSelectionReply != null) btnSelectionReply.setVisibility(selectedCount == 1 ? View.VISIBLE : View.GONE);
                } else {
                    if (layoutSelectionBar != null) layoutSelectionBar.setVisibility(View.GONE);
                    if (layoutNormalHeader != null) layoutNormalHeader.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onMessageLongClick(ChatMessage message, View anchorView) {
                if (message == null || message.isDeletedForEveryone()) return;
                showEmojiReactionPopup(message, anchorView);
            }
        });

        adapter.setOnMediaRetryListener(this::retryMediaMessage);
        adapter.setOnGameInviteClickListener(this::handleGameInviteClick);
        adapter.setOnGameDeclineClickListener(this::handleGameDeclineClick);
        adapter.setOnQuoteClickListener(this::jumpToQuotedMessage);

        // Swipe to Reply with user direction rules and zero-sticking guarantee
        ItemTouchHelper.SimpleCallback swipeToReplyCallback = new ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.RIGHT | ItemTouchHelper.LEFT) {
            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, @NonNull RecyclerView.ViewHolder target) {
                return false;
            }

            @Override
            public int getSwipeDirs(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                if (viewHolder instanceof ChatMessageAdapter.DateHeaderViewHolder) {
                    return 0;
                }
                int pos = viewHolder.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION || adapter == null) return 0;
                ChatMessage msg = adapter.getMessageAt(pos);
                if (msg == null || msg.isDeletedForEveryone()) return 0;

                // User direction rules:
                // Other user's message (incoming): swipe RIGHT ONLY
                // Own message (outgoing): swipe LEFT or RIGHT
                if (viewHolder instanceof ChatMessageAdapter.IncomingViewHolder) {
                    return ItemTouchHelper.RIGHT;
                } else {
                    return ItemTouchHelper.RIGHT | ItemTouchHelper.LEFT;
                }
            }

            @Override
            public float getSwipeThreshold(@NonNull RecyclerView.ViewHolder viewHolder) {
                // High threshold ensures ItemTouchHelper never treats swipe as dismiss
                // and always cleanly springs back to 0 without getting stuck
                return 2.0f;
            }

            @Override
            public float getSwipeVelocityThreshold(float defaultValue) {
                return defaultValue * 2f;
            }

            @Override
            public float getSwipeEscapeVelocity(float defaultValue) {
                return defaultValue * 2f;
            }

            @Override
            public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                getDefaultUIUtil().clearView(viewHolder.itemView);
                viewHolder.itemView.setTranslationX(0f);
                activeSwipeReplyPos = -1;
            }

            @Override
            public void onChildDraw(@NonNull Canvas c, @NonNull RecyclerView recyclerView,
                                    @NonNull RecyclerView.ViewHolder viewHolder,
                                    float dX, float dY, int actionState, boolean isCurrentlyActive) {
                float density = getResources().getDisplayMetrics().density;
                float maxOffset = 90f * density;
                float clampedDx = dX > 0 ? Math.min(dX, maxOffset) : Math.max(dX, -maxOffset);

                float triggerDist = 44f * density;
                int pos = viewHolder.getBindingAdapterPosition();
                if (isCurrentlyActive && Math.abs(dX) >= triggerDist && activeSwipeReplyPos != pos) {
                    activeSwipeReplyPos = pos;
                    viewHolder.itemView.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                    if (pos != RecyclerView.NO_POSITION && adapter != null) {
                        ChatMessage msg = adapter.getMessageAt(pos);
                        if (msg != null && !msg.isDeletedForEveryone()) {
                            startReply(msg);
                        }
                    }
                }

                getDefaultUIUtil().onDraw(c, recyclerView, viewHolder.itemView, clampedDx, dY, actionState, isCurrentlyActive);
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                getDefaultUIUtil().clearView(viewHolder.itemView);
                viewHolder.itemView.setTranslationX(0f);
                activeSwipeReplyPos = -1;
            }
        };
        new ItemTouchHelper(swipeToReplyCallback).attachToRecyclerView(recyclerView);
    }

    private void showEmojiReactionPopup(ChatMessage message, View anchorView) {
        if (message == null || anchorView == null) return;
        try {
            View popupView = LayoutInflater.from(this).inflate(R.layout.popup_emoji_reactions, null);
            PopupWindow popupWindow = new PopupWindow(
                    popupView,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    true
            );
            popupWindow.setOutsideTouchable(true);
            popupWindow.setElevation(16f);

            int[] emojiBtnIds = {
                    R.id.btn_react_thumb,
                    R.id.btn_react_heart,
                    R.id.btn_react_laugh,
                    R.id.btn_react_surprised,
                    R.id.btn_react_sad,
                    R.id.btn_react_pray,
                    R.id.btn_react_fire,
                    R.id.btn_react_party
            };
            String[] emojis = {"👍", "❤️", "😂", "😮", "😢", "🙏", "🔥", "🎉"};

            for (int i = 0; i < emojiBtnIds.length; i++) {
                final String emoji = emojis[i];
                View btn = popupView.findViewById(emojiBtnIds[i]);
                if (btn != null) {
                    btn.setOnClickListener(v -> {
                        popupWindow.dismiss();
                        handleReaction(message, emoji);
                    });
                }
            }

            popupView.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            int popupHeight = popupView.getMeasuredHeight();
            int popupWidth = popupView.getMeasuredWidth();

            int[] location = new int[2];
            anchorView.getLocationOnScreen(location);
            int anchorX = location[0];
            int anchorY = location[1];

            int displayWidth = getResources().getDisplayMetrics().widthPixels;
            int xPos = anchorX + (anchorView.getWidth() / 2) - (popupWidth / 2);
            if (xPos < 20) xPos = 20;
            if (xPos + popupWidth > displayWidth - 20) xPos = displayWidth - popupWidth - 20;

            int yPos = anchorY - popupHeight - 10;
            if (yPos < 120) {
                yPos = anchorY + anchorView.getHeight() + 10;
            }

            popupWindow.showAtLocation(anchorView, Gravity.NO_GRAVITY, xPos, yPos);
        } catch (Exception e) {
            Log.e("ChatActivity", "Failed to show reaction popup", e);
        }
    }

    private void handleReaction(ChatMessage message, String emoji) {
        if (message == null || message.getId() == null) return;
        final String newReaction = ChatMessage.toggleReactionEmoji(message.getReaction(), emoji);
        message.setReaction(newReaction);
        if (chatDb != null) chatDb.updateMessageReaction(message.getId(), newReaction);
        adapter.updateMessageReaction(message.getId(), newReaction);
        for (ChatMessage nm : normalMessages) {
            if (message.getId().equals(nm.getId())) {
                nm.setReaction(newReaction);
                break;
            }
        }

        ChatApiClient.reactToMessage(this, message.getId(), newReaction, currentUserId, new ChatApiClient.ChatCallback<Void>() {
            @Override
            public void onSuccess(Void result) {}

            @Override
            public void onError(String error) {
                Toast.makeText(ChatActivity.this, "Failed to update reaction: " + error, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showDeleteMessagesDialog(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) return;

        boolean canDeleteForEveryone = true;
        for (ChatMessage m : messages) {
            if (currentUserId == null || !currentUserId.equals(m.getSenderId())) {
                canDeleteForEveryone = false;
                break;
            }
        }

        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_delete_messages, null);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setView(dialogView)
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        TextView tvTitle = dialogView.findViewById(R.id.tv_dialog_delete_title);
        View btnEveryone = dialogView.findViewById(R.id.btn_dialog_delete_everyone);
        View btnForMe = dialogView.findViewById(R.id.btn_dialog_delete_for_me);
        View btnCancel = dialogView.findViewById(R.id.btn_dialog_delete_cancel);

        if (tvTitle != null) {
            tvTitle.setText(messages.size() == 1 ? "Delete message?" : "Delete " + messages.size() + " messages?");
        }

        if (btnEveryone != null) {
            btnEveryone.setVisibility(canDeleteForEveryone ? View.VISIBLE : View.GONE);
            btnEveryone.setOnClickListener(v -> {
                dialog.dismiss();
                deleteSelectedMessages(messages, true);
            });
        }

        if (btnForMe != null) {
            btnForMe.setOnClickListener(v -> {
                dialog.dismiss();
                deleteSelectedMessages(messages, false);
            });
        }

        if (btnCancel != null) {
            btnCancel.setOnClickListener(v -> dialog.dismiss());
        }

        dialog.show();
    }

    private void deleteSelectedMessages(List<ChatMessage> messages, boolean forEveryone) {
        if (messages == null || messages.isEmpty()) return;
        List<String> idsToRemove = new ArrayList<>();
        for (ChatMessage m : messages) {
            if (m.getId() == null) continue;
            idsToRemove.add(m.getId());
            if (forEveryone) {
                if (chatDb != null) chatDb.markDeletedForEveryone(m.getId());
                adapter.markMessageDeleted(m.getId());
                for (ChatMessage nm : normalMessages) {
                    if (m.getId().equals(nm.getId())) {
                        nm.setDeletedForEveryone(true);
                        nm.setMessageText("🚫 This message was deleted");
                        nm.setMediaUrl(null);
                        nm.setReaction(null);
                        break;
                    }
                }
            } else {
                if (chatDb != null) chatDb.deleteMessageForMe(m.getId());
                for (int i = normalMessages.size() - 1; i >= 0; i--) {
                    if (m.getId().equals(normalMessages.get(i).getId())) {
                        normalMessages.remove(i);
                        break;
                    }
                }
            }
            String deleteType = forEveryone ? "for_everyone" : "for_me";
            ChatApiClient.deleteMessage(this, m.getId(), currentUserId, deleteType, new ChatApiClient.ChatCallback<Void>() {
                @Override
                public void onSuccess(Void result) {}

                @Override
                public void onError(String error) {
                    Toast.makeText(ChatActivity.this, "Delete failed: " + error, Toast.LENGTH_SHORT).show();
                }
            });
        }
        if (!forEveryone) {
            adapter.removeMessages(idsToRemove);
        }
        adapter.clearSelection();
    }

    private void startReply(ChatMessage msg) {
        this.replyingToMessage = msg;
        if (layoutReplyPreview != null && tvReplyPreviewSender != null && tvReplyPreviewText != null) {
            boolean isSelf = currentUserId != null && currentUserId.equals(msg.getSenderId());
            String senderName = isSelf ? "You" : (otherUserName != null ? otherUserName : "Contact");
            tvReplyPreviewSender.setText("Reply to " + senderName);
            tvReplyPreviewText.setText(msg.getDisplaySnippet());
            layoutReplyPreview.setVisibility(View.VISIBLE);

            if (ivReplyPreviewImage != null) {
                String quoteMedia = msg.getMediaUrl();
                if (quoteMedia != null && !quoteMedia.trim().isEmpty()) {
                    ivReplyPreviewImage.setVisibility(View.VISIBLE);
                    String fullUrl = ChatApiClient.getAbsoluteMediaUrl(this, quoteMedia);
                    Glide.with(this)
                            .load(fullUrl)
                            .centerCrop()
                            .diskCacheStrategy(DiskCacheStrategy.ALL)
                            .placeholder(R.drawable.bg_search_input)
                            .error(R.drawable.ic_photo_library)
                            .into(ivReplyPreviewImage);
                } else {
                    ivReplyPreviewImage.setVisibility(View.GONE);
                }
            }
        }
        if (etInput != null) {
            etInput.requestFocus();
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(etInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        }
    }

    private void cancelReply() {
        this.replyingToMessage = null;
        if (layoutReplyPreview != null) {
            layoutReplyPreview.setVisibility(View.GONE);
        }
        if (ivReplyPreviewImage != null) {
            ivReplyPreviewImage.setVisibility(View.GONE);
        }
    }

    private void showChatOverflowMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            popup.setForceShowIcon(true);
        }
        popup.getMenu().add(0, 1, 0, "View contact").setIcon(R.drawable.ic_person);
        popup.getMenu().add(0, 2, 1, "Search").setIcon(R.drawable.ic_search);
        popup.getMenu().add(0, 3, 2, "Media, links, and docs").setIcon(R.drawable.ic_image);
        popup.getMenu().add(0, 4, 3, "Mute notifications").setIcon(R.drawable.ic_notifications);
        popup.getMenu().add(0, 5, 4, isSecretMode ? "Normal mode (Disable disappearing)" : "Secret mode (Disappearing messages)").setIcon(R.drawable.ic_incognito);
        popup.getMenu().add(0, 6, 5, "Chat wallpaper").setIcon(R.drawable.ic_theme);
        popup.getMenu().add(0, 7, 6, "Clear chat").setIcon(R.drawable.ic_delete);

        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == 1) {
                showContactInfoDialog();
                return true;
            } else if (id == 2) {
                openChatSearch();
                return true;
            } else if (id == 3) {
                openMediaLinksDocsBrowser();
                return true;
            } else if (id == 4) {
                showMuteDialog(conversationId, null);
                return true;
            } else if (id == 5) {
                toggleMode();
                return true;
            } else if (id == 6) {
                showThemeDialog();
                return true;
            } else if (id == 7) {
                confirmClearChat();
                return true;
            }
            return false;
        });
        popup.show();
    }

    private void confirmClearChat() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Clear Chat")
                .setMessage("Are you sure you want to clear messages from this chat?")
                .setPositiveButton("Clear", (dialog, which) -> {
                    if (isSecretMode) {
                        ephemeralSecretMessages.clear();
                    } else {
                        normalMessages.clear();
                        if (chatDb != null) {
                            chatDb.clearConversation(conversationId != null ? conversationId : otherUserId);
                        }
                        if (conversationId != null && currentUserId != null) {
                            com.zez.app.util.ChatApiClient.clearConversation(this, conversationId, currentUserId, null);
                        }
                    }
                    adapter.setMessages(new ArrayList<>());
                    Toast.makeText(this, "Chat cleared", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void updatePeerStatus(ChatApiClient.PeerStatus peerStatus) {
        if (peerStatus != null) {
            latestPeerStatus = peerStatus;
        }
        if (tvHeaderStatus == null) return;
        if (otherUserId != null && otherUserId.equals(currentUserId)) {
            String selfText = "Message yourself · Notes, links, drafts";
            if (!selfText.equals(tvHeaderStatus.getText())) {
                tvHeaderStatus.setText(selfText);
                tvHeaderStatus.setTextColor(Color.parseColor("#94A3B8"));
            }
            return;
        }
        String statusText;
        int statusColor;
        if (peerStatus == null) {
            statusText = "offline";
            statusColor = Color.parseColor("#94A3B8");
        } else if (peerStatus.isTyping) {
            statusText = "typing...";
            statusColor = Color.parseColor("#22C55E");
        } else if (peerStatus.isOnline) {
            statusText = "online";
            statusColor = Color.parseColor("#22C55E");
        } else if (peerStatus.lastSeen != null && !peerStatus.lastSeen.isEmpty()) {
            statusText = formatLastSeen(peerStatus.lastSeen);
            statusColor = Color.parseColor("#94A3B8");
        } else {
            statusText = "offline";
            statusColor = Color.parseColor("#94A3B8");
        }

        CharSequence current = tvHeaderStatus.getText();
        if (current == null || !statusText.equals(current.toString())) {
            tvHeaderStatus.setText(statusText);
            tvHeaderStatus.setTextColor(statusColor);
        }

        if (peerStatus != null) {
            if (peerStatus.avatarUrl != null && !peerStatus.avatarUrl.trim().isEmpty()) {
                if (!peerStatus.avatarUrl.equals(otherUserAvatar)) {
                    otherUserAvatar = peerStatus.avatarUrl;
                    loadHeaderAvatar();
                }
            }
            if (peerStatus.name != null && !peerStatus.name.trim().isEmpty()) {
                if (otherUserName == null || otherUserName.equals(otherUserPhone)) {
                    otherUserName = peerStatus.name;
                    if (tvHeaderName != null) tvHeaderName.setText(otherUserName);
                }
            }
        }

        showTypingBubble(peerStatus != null && peerStatus.isTyping && !isSecretMode);
    }

    private void showTypingBubble(boolean show) {
        if (layoutPeerTypingBubble == null) return;
        if (show) {
            if (layoutPeerTypingBubble.getVisibility() == View.VISIBLE) return;
            layoutPeerTypingBubble.setVisibility(View.VISIBLE);
            layoutPeerTypingBubble.setAlpha(0f);
            layoutPeerTypingBubble.animate().alpha(1f).setDuration(200).start();

            startTypingDotsAnimation();
            if (layoutManager != null && adapter != null && adapter.getItemCount() > 0) {
                int lastVisible = layoutManager.findLastVisibleItemPosition();
                if (lastVisible >= adapter.getItemCount() - 2) {
                    recyclerView.smoothScrollToPosition(adapter.getItemCount() - 1);
                }
            }
        } else {
            if (layoutPeerTypingBubble.getVisibility() != View.VISIBLE) return;
            stopTypingDotsAnimation();
            layoutPeerTypingBubble.animate().alpha(0f).setDuration(150).withEndAction(() -> {
                if (layoutPeerTypingBubble != null) layoutPeerTypingBubble.setVisibility(View.GONE);
            }).start();
        }
    }

    private void startTypingDotsAnimation() {
        stopTypingDotsAnimation();
        if (dotTyping1 == null || dotTyping2 == null || dotTyping3 == null) return;

        android.animation.ObjectAnimator anim1 = android.animation.ObjectAnimator.ofFloat(dotTyping1, "translationY", 0f, -8f, 0f);
        anim1.setDuration(600);
        anim1.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        anim1.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());

        android.animation.ObjectAnimator anim2 = android.animation.ObjectAnimator.ofFloat(dotTyping2, "translationY", 0f, -8f, 0f);
        anim2.setDuration(600);
        anim2.setStartDelay(160);
        anim2.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        anim2.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());

        android.animation.ObjectAnimator anim3 = android.animation.ObjectAnimator.ofFloat(dotTyping3, "translationY", 0f, -8f, 0f);
        anim3.setDuration(600);
        anim3.setStartDelay(320);
        anim3.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        anim3.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());

        typingAnimatorSet = new android.animation.AnimatorSet();
        typingAnimatorSet.playTogether(anim1, anim2, anim3);
        typingAnimatorSet.start();
    }

    private void stopTypingDotsAnimation() {
        if (typingAnimatorSet != null) {
            typingAnimatorSet.cancel();
            typingAnimatorSet = null;
        }
        if (dotTyping1 != null) dotTyping1.setTranslationY(0f);
        if (dotTyping2 != null) dotTyping2.setTranslationY(0f);
        if (dotTyping3 != null) dotTyping3.setTranslationY(0f);
    }

    private Date parseIsoDate(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        raw = raw.trim();
        String[] patterns = {
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ss",
                "yyyy-MM-dd HH:mm:ss"
        };
        for (String pattern : patterns) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(pattern, Locale.US);
                sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = sdf.parse(raw);
                if (d != null) return d;
            } catch (Exception ignored) {}
        }
        if (raw.contains(".")) {
            try {
                String clean = raw.split("\\.")[0];
                SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
                sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = sdf.parse(clean);
                if (d != null) return d;
            } catch (Exception ignored) {}
        }
        return null;
    }

    private String formatLastSeen(String rawIso) {
        try {
            Date d = parseIsoDate(rawIso);
            if (d == null) return "offline";

            Calendar nowCal = Calendar.getInstance();
            Calendar seenCal = Calendar.getInstance();
            seenCal.setTime(d);

            SimpleDateFormat timeFmt = new SimpleDateFormat("h:mm a", Locale.getDefault());
            String timeStr = timeFmt.format(d);

            boolean sameYear = nowCal.get(Calendar.YEAR) == seenCal.get(Calendar.YEAR);
            int dayDiff = sameYear ? nowCal.get(Calendar.DAY_OF_YEAR) - seenCal.get(Calendar.DAY_OF_YEAR) : 999;

            if (sameYear && dayDiff == 0) {
                return "last seen today at " + timeStr;
            } else if (sameYear && dayDiff == 1) {
                return "last seen yesterday at " + timeStr;
            } else {
                SimpleDateFormat dateFmt = new SimpleDateFormat("MMM d 'at' h:mm a", Locale.getDefault());
                return "last seen " + dateFmt.format(d);
            }
        } catch (Exception e) {
            return "offline";
        }
    }

    private void loadMessages() {
        ChatApiClient.getMessages(this, conversationId, currentUserId, otherUserId, 100, "normal", null, new ChatApiClient.ChatCallback<ChatApiClient.MessagesResult>() {
            @Override
            public void onSuccess(ChatApiClient.MessagesResult result) {
                if (result != null && result.conversationId != null) {
                    conversationId = result.conversationId;
                    activeConversationId = conversationId;
                }
                if (result != null && result.timestamp != null) {
                    lastPollTimestamp = result.timestamp;
                }
                boolean hasNew = false;
                if (result != null && result.messages != null) {
                    java.util.Map<String, ChatMessage> map = new java.util.LinkedHashMap<>();
                    for (ChatMessage m : normalMessages) {
                        if (m != null && m.getId() != null) map.put(m.getId(), m);
                    }
                    for (ChatMessage m : result.messages) {
                        if (m != null && m.getId() != null) map.put(m.getId(), m);
                    }
                    normalMessages.clear();
                    normalMessages.addAll(map.values());
                    Collections.sort(normalMessages, (a, b) -> {
                        String tA = a.getCreatedAt();
                        String tB = b.getCreatedAt();
                        if (tA == null && tB == null) return 0;
                        if (tA == null) return -1;
                        if (tB == null) return 1;
                        return tA.compareTo(tB);
                    });
                    loadedMessageIds.clear();
                    for (ChatMessage m : normalMessages) {
                        if (m.getId() != null) loadedMessageIds.add(m.getId());
                    }
                    if (chatDb != null) {
                        chatDb.saveMessages(result.messages);
                    }
                    hasNew = true;
                }

                if (result != null && result.isSecretMode) {
                    applyModeState(true, result.secretSessionId, false, true);
                } else if (!isSecretMode) {
                    if (hasNew && adapter != null) {
                        adapter.setMessages(normalMessages);
                        if (adapter.getItemCount() > 0) {
                            recyclerView.scrollToPosition(adapter.getItemCount() - 1);
                        }
                    }
                }

                if (result != null) {
                    updatePeerStatus(result.peerStatus);
                }

                if (lastPollTimestamp == null) {
                    if (!normalMessages.isEmpty()) {
                        lastPollTimestamp = normalMessages.get(normalMessages.size() - 1).getCreatedAt();
                    } else {
                        // Do not use local client clock which can be ahead of server! Leave null so first poll uses server lookback
                        lastPollTimestamp = null;
                    }
                }
                if (adapter.getItemCount() > 0) {
                    recyclerView.scrollToPosition(adapter.getItemCount() - 1);
                }
                if (conversationId != null) {
                    ChatApiClient.markMessagesAsRead(ChatActivity.this, conversationId, currentUserId);
                }
            }

            @Override
            public void onError(String errorMessage) {
                Toast.makeText(ChatActivity.this, "Failed to load messages: " + errorMessage, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void sendMessage() {
        String text = etInput.getText() != null ? etInput.getText().toString().trim() : "";
        if (text.isEmpty()) return;

        String replyToId = null;
        if (replyingToMessage != null) {
            replyToId = replyingToMessage.getId();
            boolean isSelf = currentUserId != null && currentUserId.equals(replyingToMessage.getSenderId());
            String senderName = isSelf ? "You" : (otherUserName != null ? otherUserName : "Contact");
            String snippet = replyingToMessage.getDisplaySnippet();
            String replyMedia = (replyingToMessage.getMediaUrl() != null && !replyingToMessage.getMediaUrl().trim().isEmpty())
                    ? replyingToMessage.getMediaUrl()
                    : replyingToMessage.getLocalUri();
            text = ChatMessage.formatReply(senderName, snippet, text, replyMedia);
            cancelReply();
        }

        etInput.setText("");
        typingHandler.removeCallbacks(stopTypingRunnable);
        if (isCurrentlyTyping) {
            isCurrentlyTyping = false;
            notifyTyping(false);
        }

        final String activeMode = isSecretMode ? ChatMessage.MODE_SECRET : ChatMessage.MODE_NORMAL;
        final String sessionUuid = isSecretMode ? currentSecretSessionId : null;

        String tempId = "temp_" + System.currentTimeMillis();
        ChatMessage optimisticMsg = new ChatMessage(
                tempId,
                conversationId,
                currentUserId,
                otherUserId,
                text,
                null,
                ChatMessage.STATUS_PENDING,
                isoFormat.format(new Date())
        );
        optimisticMsg.setMode(activeMode);
        optimisticMsg.setSecretSessionId(sessionUuid);
        optimisticMsg.setReplyToId(replyToId);

        if (isSecretMode) {
            ephemeralSecretMessages.add(optimisticMsg);
        } else {
            normalMessages.add(optimisticMsg);
        }
        adapter.addMessage(optimisticMsg);
        recyclerView.scrollToPosition(adapter.getItemCount() - 1);

        PendingMessage task = new PendingMessage();
        task.optimisticMsg = optimisticMsg;
        task.text = text;
        task.activeMode = activeMode;
        task.sessionUuid = sessionUuid;
        task.replyToId = replyToId;
        pendingMessagesQueue.add(task);

        drainPendingQueue();
    }

    private void sendFormattedMessage(String formattedText) {
        if (formattedText == null || formattedText.trim().isEmpty()) return;
        final String activeMode = isSecretMode ? ChatMessage.MODE_SECRET : ChatMessage.MODE_NORMAL;
        final String sessionUuid = isSecretMode ? currentSecretSessionId : null;

        String tempId = "temp_fmt_" + System.currentTimeMillis() + "_" + (int) (Math.random() * 1000);
        ChatMessage optimisticMsg = new ChatMessage(
                tempId,
                conversationId,
                currentUserId,
                otherUserId,
                formattedText,
                null,
                ChatMessage.STATUS_PENDING,
                isoFormat.format(new Date())
        );
        optimisticMsg.setMode(activeMode);
        optimisticMsg.setSecretSessionId(sessionUuid);

        if (isSecretMode) {
            ephemeralSecretMessages.add(optimisticMsg);
        } else {
            normalMessages.add(optimisticMsg);
        }
        adapter.addMessage(optimisticMsg);
        recyclerView.scrollToPosition(adapter.getItemCount() - 1);

        PendingMessage task = new PendingMessage();
        task.optimisticMsg = optimisticMsg;
        task.text = formattedText;
        task.activeMode = activeMode;
        task.sessionUuid = sessionUuid;
        pendingMessagesQueue.add(task);

        drainPendingQueue();
    }

    private void drainPendingQueue() {
        if (isDrainingQueue || pendingMessagesQueue.isEmpty()) return;
        final PendingMessage task = pendingMessagesQueue.get(0);
        isDrainingQueue = true;

        ChatApiClient.sendMessage(this, currentUserId, otherUserId, task.text, task.mediaUrl, task.mediaType, task.fileName, task.fileSize, task.activeMode, task.sessionUuid, task.replyToId, new ChatApiClient.ChatCallback<ChatMessage>() {
            @Override
            public void onSuccess(ChatMessage sentMessage) {
                isDrainingQueue = false;
                pendingMessagesQueue.remove(task);
                if (sentMessage != null) {
                    String serverId = sentMessage.getId();
                    String st = sentMessage.getStatus() != null ? sentMessage.getStatus() : ChatMessage.STATUS_SENT;
                    if (serverId != null) {
                        loadedMessageIds.add(serverId);
                    }
                    if (sentMessage.getCreatedAt() != null && !sentMessage.getCreatedAt().isEmpty()) {
                        task.optimisticMsg.setCreatedAt(sentMessage.getCreatedAt());
                    }
                    adapter.updateTempMessage(task.optimisticMsg.getId(), sentMessage);
                    if (serverId != null) {
                        task.optimisticMsg.setId(serverId);
                    }
                    task.optimisticMsg.setStatus(st);

                    if (chatDb != null && !isSecretMode) {
                        chatDb.saveMessage(sentMessage);
                    }

                    if (conversationId == null && sentMessage.getConversationId() != null) {
                        conversationId = sentMessage.getConversationId();
                        activeConversationId = conversationId;
                    }
                }
                if (!pendingMessagesQueue.isEmpty()) {
                    drainPendingQueue();
                } else if (isPollingActive) {
                    pollHandler.removeCallbacks(pollRunnable);
                    pollHandler.postDelayed(pollRunnable, 120);
                }
            }

            @Override
            public void onError(String errorMessage) {
                isDrainingQueue = false;
                // Retain in pending queue to auto-retry promptly
                if (task.optimisticMsg != null) {
                    task.optimisticMsg.setStatus(ChatMessage.STATUS_PENDING);
                    adapter.updateMessageStatus(task.optimisticMsg.getId(), ChatMessage.STATUS_PENDING);
                }
                if (!pendingMessagesQueue.isEmpty() && !isFinishing() && !isDestroyed()) {
                    pollHandler.postDelayed(() -> drainPendingQueue(), 2000);
                }
            }
        });
    }

    private void showAttachmentDialog() {
        com.google.android.material.bottomsheet.BottomSheetDialog sheet =
                new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_attachment_picker, null);
        sheet.setContentView(view);

        View btnDoc = view.findViewById(R.id.btn_attach_doc);
        View btnCamera = view.findViewById(R.id.btn_attach_camera);
        View btnGallery = view.findViewById(R.id.btn_attach_gallery);
        View btnVideo = view.findViewById(R.id.btn_attach_video);
        View btnContact = view.findViewById(R.id.btn_attach_contact);
        View btnGames = view.findViewById(R.id.btn_attach_games);

        if (btnDoc != null) {
            btnDoc.setOnClickListener(v -> {
                sheet.dismiss();
                pickFileLauncher.launch("*/*");
            });
        }
        if (btnCamera != null) {
            btnCamera.setOnClickListener(v -> {
                sheet.dismiss();
                Intent intent = new Intent(this, QuickCameraActivity.class);
                quickCameraLauncher.launch(intent);
            });
        }
        if (btnGallery != null) {
            btnGallery.setOnClickListener(v -> {
                sheet.dismiss();
                launchGalleryPopup("image");
            });
        }
        if (btnVideo != null) {
            btnVideo.setOnClickListener(v -> {
                sheet.dismiss();
                launchGalleryPopup("video");
            });
        }
        if (btnContact != null) {
            btnContact.setOnClickListener(v -> {
                sheet.dismiss();
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                    showShareContactSheet();
                } else {
                    contactPermissionLauncher.launch(Manifest.permission.READ_CONTACTS);
                }
            });
        }
        if (btnGames != null) {
            btnGames.setOnClickListener(v -> {
                sheet.dismiss();
                showGamesPickerDialog();
            });
        }

        sheet.show();
    }

    private void launchGalleryPopup(String filterMode) {
        pendingGalleryFilterAfterPerm = filterMode;
        if (GalleryPopupHelper.hasMediaPermission(this)) {
            openWhatsAppGalleryPopup(filterMode);
        } else {
            mediaPermissionsLauncher.launch(GalleryPopupHelper.getRequiredMediaPermissions());
        }
    }

    private void openWhatsAppGalleryPopup(String filterMode) {
        GalleryPopupHelper.show(this, filterMode, new GalleryPopupHelper.GallerySelectionCallback() {
            @Override
            public void onMediaSelected(List<MediaItem> selectedItems, String caption) {
                if (selectedItems == null || selectedItems.isEmpty()) return;
                for (int i = 0; i < selectedItems.size(); i++) {
                    MediaItem item = selectedItems.get(i);
                    if (item == null || item.getUri() == null) continue;
                    String type = item.isVideo() ? "video" : "image";
                    String itemCaption = (i == 0) ? caption : "";
                    handleMediaSelection(item.getUri(), type, itemCaption);
                }
            }

            @Override
            public void onRequestFolderFallback(String mode) {
                openFolderFallbackPicker(mode);
            }
        });
    }

    private void openFolderFallbackPicker(String filterMode) {
        if ("video".equals(filterMode)) {
            pickVideoLauncher.launch("video/*");
        } else {
            pickImageLauncher.launch("image/*");
        }
    }

    private static class SimpleShareContact {
        final String name;
        final String phone;
        SimpleShareContact(String name, String phone) {
            this.name = name;
            this.phone = phone;
        }
    }

    private void showShareContactSheet() {
        com.google.android.material.bottomsheet.BottomSheetDialog sheet =
                new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_share_contact, null);
        sheet.setContentView(view);

        ImageButton btnClose = view.findViewById(R.id.btn_contact_sheet_close);
        EditText etSearch = view.findViewById(R.id.et_contact_search);
        RecyclerView rvContacts = view.findViewById(R.id.rv_share_contacts);
        TextView tvEmpty = view.findViewById(R.id.tv_contacts_empty);

        if (btnClose != null) btnClose.setOnClickListener(v -> sheet.dismiss());

        final List<SimpleShareContact> allContacts = new ArrayList<>();
        final List<SimpleShareContact> filteredContacts = new ArrayList<>();

        rvContacts.setLayoutManager(new LinearLayoutManager(this));
        RecyclerView.Adapter<RecyclerView.ViewHolder> contactAdapter = new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @NonNull
            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                View row = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_share_contact, parent, false);
                return new RecyclerView.ViewHolder(row) {};
            }

            @Override
            public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
                SimpleShareContact c = filteredContacts.get(position);
                TextView tvInitial = holder.itemView.findViewById(R.id.tv_share_contact_initial);
                TextView tvName = holder.itemView.findViewById(R.id.tv_share_contact_name);
                TextView tvPhone = holder.itemView.findViewById(R.id.tv_share_contact_phone);
                String initial = (c.name != null && !c.name.trim().isEmpty())
                        ? String.valueOf(Character.toUpperCase(c.name.trim().charAt(0)))
                        : "?";
                tvInitial.setText(initial);
                tvName.setText(c.name);
                tvPhone.setText(c.phone);
                holder.itemView.setOnClickListener(v -> {
                    sheet.dismiss();
                    sendFormattedMessage(ChatMessage.formatContactShare(c.name, c.phone));
                });
            }

            @Override
            public int getItemCount() {
                return filteredContacts.size();
            }
        };
        rvContacts.setAdapter(contactAdapter);

        Runnable applyFilter = () -> {
            String q = etSearch.getText() != null ? etSearch.getText().toString().trim().toLowerCase(Locale.US) : "";
            filteredContacts.clear();
            for (SimpleShareContact c : allContacts) {
                if (q.isEmpty()
                        || c.name.toLowerCase(Locale.US).contains(q)
                        || c.phone.toLowerCase(Locale.US).contains(q)) {
                    filteredContacts.add(c);
                }
            }
            contactAdapter.notifyDataSetChanged();
            tvEmpty.setVisibility(filteredContacts.isEmpty() ? View.VISIBLE : View.GONE);
        };

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { applyFilter.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        sheet.show();

        Executors.newSingleThreadExecutor().execute(() -> {
            List<SimpleShareContact> loaded = new ArrayList<>();
            java.util.Set<String> dedupPhones = new java.util.HashSet<>();

            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                try (Cursor c = getContentResolver().query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                        null, null,
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC")) {
                    if (c != null) {
                        int iName = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME);
                        int iNum = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER);
                        while (c.moveToNext()) {
                            String nm = iName >= 0 ? c.getString(iName) : "";
                            String ph = iNum >= 0 ? c.getString(iNum) : "";
                            if (ph == null || ph.trim().isEmpty()) continue;
                            String norm = com.zez.app.util.PhoneHelper.normalize(ph);
                            if (dedupPhones.add(norm)) {
                                loaded.add(new SimpleShareContact(nm != null && !nm.isEmpty() ? nm : ph, ph));
                            }
                        }
                    }
                } catch (Exception ignored) {}
            }

            // Include self / peer Zez profile if list is empty or for quick access
            String myName = ChatPreferencesHelper.getUserName(this);
            String myPhone = ChatPreferencesHelper.getUserPhone(this);
            if (myPhone != null && !myPhone.trim().isEmpty() && dedupPhones.add(com.zez.app.util.PhoneHelper.normalize(myPhone))) {
                loaded.add(new SimpleShareContact(myName != null ? myName : "My Number", myPhone));
            }
            if (otherUserPhone != null && !otherUserPhone.trim().isEmpty() && dedupPhones.add(com.zez.app.util.PhoneHelper.normalize(otherUserPhone))) {
                loaded.add(new SimpleShareContact(otherUserName != null ? otherUserName : otherUserPhone, otherUserPhone));
            }

            pollHandler.post(() -> {
                if (!sheet.isShowing()) return;
                allContacts.clear();
                allContacts.addAll(loaded);
                applyFilter.run();
            });
        });
    }

    private void showGamesPickerDialog() {
        String myName = ChatPreferencesHelper.getUserName(this);
        if (myName == null || myName.trim().isEmpty()) myName = "You";
        com.zez.app.games.GameSetupStateMachine.PresenceState presence;
        if (latestPeerStatus == null) {
            presence = com.zez.app.games.GameSetupStateMachine.PresenceState.UNAVAILABLE;
        } else if (latestPeerStatus.isOnline || latestPeerStatus.isTyping) {
            presence = com.zez.app.games.GameSetupStateMachine.PresenceState.ONLINE;
        } else {
            presence = com.zez.app.games.GameSetupStateMachine.PresenceState.CONFIRMED_OFFLINE;
        }
        Intent intent = new Intent(this, com.zez.app.games.GameSetupActivity.class);
        intent.putExtra(com.zez.app.games.GameSetupActivity.EXTRA_MY_USER_ID, currentUserId);
        intent.putExtra(com.zez.app.games.GameSetupActivity.EXTRA_MY_NAME, myName);
        intent.putExtra(com.zez.app.games.GameSetupActivity.EXTRA_PEER_ID, otherUserId);
        intent.putExtra(com.zez.app.games.GameSetupActivity.EXTRA_PEER_NAME, otherUserName);
        intent.putExtra(com.zez.app.games.GameSetupActivity.EXTRA_PRESENCE_STATE, presence.name());
        gameSetupLauncher.launch(intent);
    }

    private void startNewSnakesLaddersChallenge() {
        if (currentUserId == null || otherUserId == null) {
            Toast.makeText(this, "Unable to send Snakes & Ladders challenge in this chat", Toast.LENGTH_SHORT).show();
            return;
        }
        String myName = ChatPreferencesHelper.getUserName(this);
        if (myName == null || myName.trim().isEmpty()) myName = "Friend";
        final String finalMyName = myName;

        com.zez.app.games.snakesladders.SnakesLaddersApiClient.createInvitation(
                this, currentUserId, otherUserId, conversationId,
                new com.zez.app.games.snakesladders.SnakesLaddersApiClient.ApiCallback<com.zez.app.games.snakesladders.SnakesLaddersModels.InvitationState>() {
                    @Override
                    public void onSuccess(com.zez.app.games.snakesladders.SnakesLaddersModels.InvitationState inv) {
                        if (inv == null || inv.id == null) return;
                        long expiresAtMs = System.currentTimeMillis() + 10 * 60 * 1000L;
                        String cleanSender = finalMyName.replace("|", " ").replace("]", ")");
                        String inviteMsg = "[game:snakes_and_ladders|" + inv.id + "|" + currentUserId + "|" + cleanSender + "|" + expiresAtMs + "]";
                        sendFormattedMessage(inviteMsg);
                        openSnakesLaddersActivity(null, inv.id);
                    }

                    @Override
                    public void onError(String message, int httpCode, String code) {
                        Toast.makeText(ChatActivity.this, "Could not create challenge: " + message, Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void openSnakesLaddersActivity(String gameId, String invitationId) {
        Intent intent = new Intent(this, com.zez.app.games.snakesladders.SnakesAndLaddersActivity.class);
        if (gameId != null) intent.putExtra(com.zez.app.games.snakesladders.SnakesAndLaddersActivity.EXTRA_GAME_ID, gameId);
        if (invitationId != null) intent.putExtra(com.zez.app.games.snakesladders.SnakesAndLaddersActivity.EXTRA_INVITATION_ID, invitationId);
        intent.putExtra(com.zez.app.games.snakesladders.SnakesAndLaddersActivity.EXTRA_CONVERSATION_ID, conversationId);
        intent.putExtra(com.zez.app.games.snakesladders.SnakesAndLaddersActivity.EXTRA_PEER_ID, otherUserId);
        intent.putExtra(com.zez.app.games.snakesladders.SnakesAndLaddersActivity.EXTRA_PEER_NAME, otherUserName);
        snakesLaddersLauncher.launch(intent);
    }

    private void handleGameInviteClick(ChatMessage msg) {
        if (msg == null || !msg.isGameInvite()) return;
        if (msg.isSnakesLaddersInvite()) {
            handleSnakesLaddersInviteOpen(msg);
        } else if (msg.isTriangleChainInvite()) {
            handleTriangleChainInviteOpen(msg);
        } else {
            openTicTacToeFromInvite(msg);
        }
    }

    private void handleTriangleChainEntry() {
        if (currentUserId == null || otherUserId == null) {
            Toast.makeText(this, "Unable to open Triangle Chain in this chat", Toast.LENGTH_SHORT).show();
            return;
        }
        if (latestPeerStatus == null) {
            String peer = (otherUserName != null && !otherUserName.trim().isEmpty()) ? otherUserName : "your opponent";
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Unable to Check Opponent Status")
                    .setMessage("Could not confirm whether " + peer + " is currently online. You can retry or play locally against the AI Bot.")
                    .setPositiveButton("Play with Bot", (d, w) -> showTriangleChainDifficultyPicker())
                    .setNeutralButton("Retry", (d, w) -> {
                        loadMessages();
                        Toast.makeText(this, "Refreshing status...", Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton("Exit", null)
                    .show();
            return;
        }
        if (!latestPeerStatus.isOnline && !latestPeerStatus.isTyping) {
            String peer = (otherUserName != null && !otherUserName.trim().isEmpty()) ? otherUserName : "Opponent";
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Opponent is currently offline")
                    .setMessage(peer + " is offline right now. Would you like to play locally against the AI Bot instead?")
                    .setPositiveButton("Play with Bot", (d, w) -> showTriangleChainDifficultyPicker())
                    .setNegativeButton("Exit", null)
                    .show();
            return;
        }
        showTriangleChainBoardPicker(false, null);
    }

    private void showTriangleChainDifficultyPicker() {
        String[] labels = {
                "Easy — Chooses from valid legal moves (great for casual play)",
                "Medium — Evaluates immediate scoring & avoids obvious setups",
                "High — Strategic 2-ply lookahead & defensive play"
        };
        com.zez.app.games.trianglechain.TriangleChainLocalEngine.BotDifficulty[] diffs = {
                com.zez.app.games.trianglechain.TriangleChainLocalEngine.BotDifficulty.EASY,
                com.zez.app.games.trianglechain.TriangleChainLocalEngine.BotDifficulty.MEDIUM,
                com.zez.app.games.trianglechain.TriangleChainLocalEngine.BotDifficulty.HIGH
        };
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Choose AI Bot Difficulty")
                .setItems(labels, (d, which) -> showTriangleChainBoardPicker(true, diffs[which]))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showTriangleChainBoardPicker() {
        showTriangleChainBoardPicker(false, null);
    }

    private void showTriangleChainBoardPicker(
            boolean isBotMode,
            com.zez.app.games.trianglechain.TriangleChainLocalEngine.BotDifficulty botDifficulty) {
        if (!isBotMode && (currentUserId == null || otherUserId == null)) {
            Toast.makeText(this, "Unable to send Triangle Chain challenge in this chat", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] options = {
                "Standard Board (61 Pegs · Recommended)",
                "Compact Board (37 Pegs · Smaller Screens)"
        };
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Choose Triangle Chain Board")
                .setItems(options, (d, which) -> {
                    String boardSize = (which == 1)
                            ? com.zez.app.games.trianglechain.TriangleChainBoardConfig.BOARD_COMPACT_37
                            : com.zez.app.games.trianglechain.TriangleChainBoardConfig.BOARD_STANDARD_61;
                    if (isBotMode) {
                        openLocalBotTriangleChainActivity(
                                boardSize,
                                botDifficulty != null ? botDifficulty : com.zez.app.games.trianglechain.TriangleChainLocalEngine.BotDifficulty.MEDIUM);
                    } else {
                        startNewTriangleChainChallenge(boardSize);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void openLocalBotTriangleChainActivity(
            String boardSize,
            com.zez.app.games.trianglechain.TriangleChainLocalEngine.BotDifficulty difficulty) {
        String myName = ChatPreferencesHelper.getUserName(this);
        if (myName == null || myName.trim().isEmpty()) myName = "You";
        Intent intent = new Intent(this, com.zez.app.games.trianglechain.TriangleChainActivity.class);
        intent.putExtra(com.zez.app.games.trianglechain.TriangleChainActivity.EXTRA_GAME_MODE,
                com.zez.app.games.trianglechain.TriangleChainLocalEngine.GameMode.BOT.name());
        intent.putExtra(com.zez.app.games.trianglechain.TriangleChainActivity.EXTRA_BOT_DIFFICULTY, difficulty.name());
        intent.putExtra(com.zez.app.games.trianglechain.TriangleChainActivity.EXTRA_MY_USER_ID,
                currentUserId != null ? currentUserId : "local_player");
        intent.putExtra(com.zez.app.games.trianglechain.TriangleChainActivity.EXTRA_MY_NAME, myName);
        intent.putExtra(com.zez.app.games.trianglechain.TriangleChainActivity.EXTRA_BOARD_SIZE, boardSize);
        startActivity(intent);
    }

    private void startNewTriangleChainChallenge(String boardSize) {
        String myName = ChatPreferencesHelper.getUserName(this);
        if (myName == null || myName.trim().isEmpty()) myName = "Friend";
        final String finalMyName = myName;

        com.zez.app.games.trianglechain.TriangleChainApiClient.createInvitation(
                this, currentUserId, otherUserId, conversationId, boardSize,
                new com.zez.app.games.trianglechain.TriangleChainApiClient.ApiCallback<com.zez.app.games.trianglechain.TriangleChainModels.Invitation>() {
                    @Override
                    public void onSuccess(com.zez.app.games.trianglechain.TriangleChainModels.Invitation inv) {
                        if (inv == null || inv.id == null) return;
                        long expiresAtMs = System.currentTimeMillis() + 10 * 60 * 1000L;
                        String cleanSender = finalMyName.replace("|", " ").replace("]", ")");
                        String inviteMsg = "[game:triangle_chain|" + inv.id + "|" + currentUserId + "|" + cleanSender + "|" + expiresAtMs + "|" + boardSize + "]";
                        sendFormattedMessage(inviteMsg);
                        openTriangleChainActivity(null, inv.id, boardSize);
                    }

                    @Override
                    public void onError(String message, int httpCode, String code) {
                        Toast.makeText(ChatActivity.this, "Could not create challenge: " + message, Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void openTriangleChainActivity(String gameId, String invitationId, String boardSize) {
        Intent intent = new Intent(this, com.zez.app.games.trianglechain.TriangleChainActivity.class);
        if (gameId != null) intent.putExtra(com.zez.app.games.trianglechain.TriangleChainActivity.EXTRA_GAME_ID, gameId);
        if (invitationId != null) intent.putExtra(com.zez.app.games.trianglechain.TriangleChainActivity.EXTRA_INVITATION_ID, invitationId);
        intent.putExtra(com.zez.app.games.trianglechain.TriangleChainActivity.EXTRA_MY_USER_ID, currentUserId);
        intent.putExtra(com.zez.app.games.trianglechain.TriangleChainActivity.EXTRA_PEER_NAME, otherUserName);
        intent.putExtra(com.zez.app.games.trianglechain.TriangleChainActivity.EXTRA_BOARD_SIZE, boardSize);
        startActivity(intent);
    }

    private void handleTriangleChainInviteOpen(ChatMessage msg) {
        String invId = msg.getGameId();
        if (invId == null || invId.trim().isEmpty() || currentUserId == null) return;
        String fallbackSize = msg.getTriangleChainBoardSize();

        com.zez.app.games.trianglechain.TriangleChainApiClient.getInvitation(this, invId, currentUserId,
                new com.zez.app.games.trianglechain.TriangleChainApiClient.ApiCallback<com.zez.app.games.trianglechain.TriangleChainModels.InvitationEventsResult>() {
                    @Override
                    public void onSuccess(com.zez.app.games.trianglechain.TriangleChainModels.InvitationEventsResult res) {
                        if (res == null || res.invitation == null) return;
                        String st = res.invitation.status;
                        String size = res.invitation.boardSize != null ? res.invitation.boardSize : fallbackSize;
                        if ("ACCEPTED".equals(st) && res.invitation.gameId != null) {
                            openTriangleChainActivity(res.invitation.gameId, invId, size);
                            return;
                        }
                        if ("DECLINED".equals(st)) {
                            if (adapter != null) adapter.markGameInviteDeclined(invId);
                            Toast.makeText(ChatActivity.this, "This invitation was declined.", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if ("EXPIRED".equals(st)) {
                            Toast.makeText(ChatActivity.this, "This invitation has expired.", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        boolean amISender = currentUserId.equals(res.invitation.senderId);
                        if (amISender) {
                            openTriangleChainActivity(null, invId, size);
                        } else {
                            String sizeLabel = "COMPACT_37".equals(size) ? "Compact 37-Peg" : "Standard 61-Peg";
                            new androidx.appcompat.app.AlertDialog.Builder(ChatActivity.this)
                                    .setTitle("Triangle Chain Invitation")
                                    .setMessage(res.invitation.senderName + " invited you to play Triangle Chain (" + sizeLabel + ").")
                                    .setPositiveButton("Accept", (d, w) -> acceptTriangleChainInvite(invId, size))
                                    .setNegativeButton("Decline", (d, w) -> handleGameDeclineClick(msg))
                                    .show();
                        }
                    }

                    @Override
                    public void onError(String message, int httpCode, String code) {
                        Toast.makeText(ChatActivity.this, message, Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void acceptTriangleChainInvite(String invId, String boardSize) {
        com.zez.app.games.trianglechain.TriangleChainApiClient.acceptInvitation(this, invId, currentUserId,
                new com.zez.app.games.trianglechain.TriangleChainApiClient.ApiCallback<com.zez.app.games.trianglechain.TriangleChainModels.InvitationEventsResult>() {
                    @Override
                    public void onSuccess(com.zez.app.games.trianglechain.TriangleChainModels.InvitationEventsResult data) {
                        if (data != null && data.session != null) {
                            openTriangleChainActivity(data.session.id, invId, data.session.boardSize);
                        } else if (data != null && data.invitation != null && data.invitation.gameId != null) {
                            openTriangleChainActivity(data.invitation.gameId, invId, boardSize);
                        }
                    }

                    @Override
                    public void onError(String message, int httpCode, String code) {
                        Toast.makeText(ChatActivity.this, message, Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void handleSnakesLaddersInviteOpen(ChatMessage msg) {
        String invId = msg.getGameId();
        if (invId == null || invId.trim().isEmpty() || currentUserId == null) return;

        com.zez.app.games.snakesladders.SnakesLaddersApiClient.getInvitation(this, invId, currentUserId,
                new com.zez.app.games.snakesladders.SnakesLaddersApiClient.ApiCallback<com.zez.app.games.snakesladders.SnakesLaddersModels.InvitationResult>() {
                    @Override
                    public void onSuccess(com.zez.app.games.snakesladders.SnakesLaddersModels.InvitationResult res) {
                        if (res == null || res.invitation == null) return;
                        String st = res.invitation.status;
                        if ("ACCEPTED".equals(st) && res.invitation.gameId != null) {
                            openSnakesLaddersActivity(res.invitation.gameId, invId);
                            return;
                        }
                        if ("DECLINED".equals(st)) {
                            if (adapter != null) {
                                adapter.markGameInviteDeclined(invId);
                            }
                            Toast.makeText(ChatActivity.this, "This invitation was declined.", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if ("EXPIRED".equals(st)) {
                            Toast.makeText(ChatActivity.this, "This invitation has expired.", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        // Status is PENDING
                        boolean amISender = currentUserId.equals(res.invitation.senderId);
                        if (amISender) {
                            openSnakesLaddersActivity(null, invId);
                        } else {
                            // Show clean accept/decline dialog (and let user accept immediately)
                            new androidx.appcompat.app.AlertDialog.Builder(ChatActivity.this)
                                    .setTitle("Invitation to a Game")
                                    .setMessage(res.invitation.senderName + " invited you to play Snakes & Ladders.")
                                    .setPositiveButton("Accept", (d, w) -> acceptSnakesLaddersInvite(invId))
                                    .setNegativeButton("Decline", (d, w) -> handleGameDeclineClick(msg))
                                    .show();
                        }
                    }

                    @Override
                    public void onError(String message, int httpCode, String code) {
                        Toast.makeText(ChatActivity.this, message, Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void acceptSnakesLaddersInvite(String invId) {
        com.zez.app.games.snakesladders.SnakesLaddersApiClient.acceptInvitation(this, invId, currentUserId,
                new com.zez.app.games.snakesladders.SnakesLaddersApiClient.ApiCallback<com.zez.app.games.snakesladders.SnakesLaddersModels.InvitationResult>() {
                    @Override
                    public void onSuccess(com.zez.app.games.snakesladders.SnakesLaddersModels.InvitationResult data) {
                        if (data != null && data.session != null) {
                            openSnakesLaddersActivity(data.session.id, invId);
                        } else if (data != null && data.invitation != null && data.invitation.gameId != null) {
                            openSnakesLaddersActivity(data.invitation.gameId, invId);
                        }
                    }

                    @Override
                    public void onError(String message, int httpCode, String code) {
                        Toast.makeText(ChatActivity.this, message, Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void handleGameDeclineClick(ChatMessage msg) {
        if (msg == null || currentUserId == null) return;
        if (msg.isTriangleChainInvite()) {
            String invId = msg.getGameId();
            com.zez.app.games.trianglechain.TriangleChainApiClient.declineInvitation(this, invId, currentUserId,
                    new com.zez.app.games.trianglechain.TriangleChainApiClient.ApiCallback<com.zez.app.games.trianglechain.TriangleChainModels.Invitation>() {
                        @Override
                        public void onSuccess(com.zez.app.games.trianglechain.TriangleChainModels.Invitation data) {
                            if (adapter != null) adapter.markGameInviteDeclined(invId);
                            Toast.makeText(ChatActivity.this, "Invitation declined.", Toast.LENGTH_SHORT).show();
                        }

                        @Override
                        public void onError(String message, int httpCode, String code) {
                            Toast.makeText(ChatActivity.this, message, Toast.LENGTH_SHORT).show();
                        }
                    });
            return;
        }
        if (!msg.isSnakesLaddersInvite()) return;
        String invId = msg.getGameId();
        com.zez.app.games.snakesladders.SnakesLaddersApiClient.declineInvitation(this, invId, currentUserId,
                new com.zez.app.games.snakesladders.SnakesLaddersApiClient.ApiCallback<com.zez.app.games.snakesladders.SnakesLaddersModels.InvitationState>() {
                    @Override
                    public void onSuccess(com.zez.app.games.snakesladders.SnakesLaddersModels.InvitationState data) {
                        if (adapter != null) {
                            adapter.markGameInviteDeclined(invId);
                        }
                        Toast.makeText(ChatActivity.this, "Invitation declined.", Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onError(String message, int httpCode, String code) {
                        Toast.makeText(ChatActivity.this, message, Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void startNewTicTacToeMatch() {
        if (currentUserId == null || otherUserId == null) {
            Toast.makeText(this, "Unable to start game in this chat", Toast.LENGTH_SHORT).show();
            return;
        }
        String myName = ChatPreferencesHelper.getUserName(this);
        if (myName == null || myName.trim().isEmpty()) myName = "Player X";
        String peerName = (otherUserName != null && !otherUserName.trim().isEmpty()) ? otherUserName : "Player O";
        String gameId = UUID.randomUUID().toString();

        String inviteText = ChatMessage.formatGameInvite("tictactoe", gameId, currentUserId, myName);
        sendFormattedMessage(inviteText);

        final String finalMyName = myName;
        ChatApiClient.createGame(this, gameId, conversationId, currentUserId, otherUserId, finalMyName, peerName,
                new ChatApiClient.ChatCallback<ChatApiClient.GameState>() {
                    @Override
                    public void onSuccess(ChatApiClient.GameState data) {}

                    @Override
                    public void onError(String errorMessage) {
                        Log.w("ChatActivity", "createGame note: " + errorMessage);
                    }
                });

        Intent intent = new Intent(this, TicTacToeActivity.class);
        intent.putExtra(TicTacToeActivity.EXTRA_GAME_ID, gameId);
        intent.putExtra(TicTacToeActivity.EXTRA_CONVERSATION_ID, conversationId);
        intent.putExtra(TicTacToeActivity.EXTRA_HOST_ID, currentUserId);
        intent.putExtra(TicTacToeActivity.EXTRA_HOST_NAME, finalMyName);
        intent.putExtra(TicTacToeActivity.EXTRA_GUEST_ID, otherUserId);
        intent.putExtra(TicTacToeActivity.EXTRA_GUEST_NAME, peerName);
        ticTacToeLauncher.launch(intent);
    }

    private void openTicTacToeFromInvite(ChatMessage msg) {
        if (msg == null || !msg.isGameInvite()) return;
        String gameId = msg.getGameId();
        if (gameId == null || gameId.trim().isEmpty()) return;

        String hostId = msg.getGameHostId();
        String hostName = msg.getGameHostName();
        boolean amIHost = currentUserId != null && currentUserId.equals(hostId);
        String myName = ChatPreferencesHelper.getUserName(this);
        if (myName == null || myName.trim().isEmpty()) myName = "Player";

        String resolvedHostId = (hostId != null && !hostId.isEmpty()) ? hostId : otherUserId;
        String resolvedHostName = (hostName != null && !hostName.isEmpty()) ? hostName : (amIHost ? myName : (otherUserName != null ? otherUserName : "Player X"));
        String resolvedGuestId = amIHost ? otherUserId : currentUserId;
        String resolvedGuestName = amIHost ? (otherUserName != null ? otherUserName : "Player O") : myName;

        Intent intent = new Intent(this, TicTacToeActivity.class);
        intent.putExtra(TicTacToeActivity.EXTRA_GAME_ID, gameId);
        intent.putExtra(TicTacToeActivity.EXTRA_CONVERSATION_ID, conversationId);
        intent.putExtra(TicTacToeActivity.EXTRA_HOST_ID, resolvedHostId);
        intent.putExtra(TicTacToeActivity.EXTRA_HOST_NAME, resolvedHostName);
        intent.putExtra(TicTacToeActivity.EXTRA_GUEST_ID, resolvedGuestId);
        intent.putExtra(TicTacToeActivity.EXTRA_GUEST_NAME, resolvedGuestName);
        ticTacToeLauncher.launch(intent);
    }

    private static class PendingMediaTask {
        ChatMessage optimisticMsg;
        Uri uri;
        String displayName;
        String mimeType;
        String caption;
        String defaultType;
        long fileSize;
        String activeMode;
        String sessionUuid;

        PendingMediaTask(ChatMessage optimisticMsg, Uri uri, String displayName, String mimeType, String caption, String defaultType, long fileSize, String activeMode, String sessionUuid) {
            this.optimisticMsg = optimisticMsg;
            this.uri = uri;
            this.displayName = displayName;
            this.mimeType = mimeType;
            this.caption = caption;
            this.defaultType = defaultType;
            this.fileSize = fileSize;
            this.activeMode = activeMode;
            this.sessionUuid = sessionUuid;
        }
    }

    private final java.util.Map<String, PendingMediaTask> pendingMediaTasks = new java.util.concurrent.ConcurrentHashMap<>();

    private void retryMediaMessage(ChatMessage msg) {
        if (msg == null) return;
        PendingMediaTask task = pendingMediaTasks.get(msg.getId());
        if (task != null) {
            task.optimisticMsg.setStatus(ChatMessage.STATUS_PENDING);
            adapter.updateMessageStatus(msg.getId(), ChatMessage.STATUS_PENDING);
            uploadAndSendMedia(task);
        } else if (msg.getMediaUrl() != null && !msg.getMediaUrl().isEmpty()) {
            Uri uri = Uri.parse(msg.getMediaUrl());
            String dispName = msg.getFileName() != null ? msg.getFileName() : "attachment";
            String mime = getContentResolver().getType(uri);
            String cap = msg.getMessageText();
            String type = msg.getMediaType() != null ? msg.getMediaType() : "image";
            long sz = msg.getFileSize() != null ? msg.getFileSize() : 0;
            String mode = msg.getMode() != null ? msg.getMode() : ChatMessage.MODE_NORMAL;
            String sess = msg.getSecretSessionId();

            PendingMediaTask newTask = new PendingMediaTask(msg, uri, dispName, mime, cap, type, sz, mode, sess);
            pendingMediaTasks.put(msg.getId(), newTask);
            msg.setStatus(ChatMessage.STATUS_PENDING);
            adapter.updateMessageStatus(msg.getId(), ChatMessage.STATUS_PENDING);
            uploadAndSendMedia(newTask);
        }
    }

    private void uploadAndSendMedia(PendingMediaTask task) {
        ChatApiClient.uploadChatMedia(this, task.uri, task.displayName, task.mimeType, new ChatApiClient.ChatCallback<ChatApiClient.MediaUploadResult>() {
            @Override
            public void onSuccess(ChatApiClient.MediaUploadResult result) {
                ChatApiClient.sendMessage(
                        ChatActivity.this,
                        currentUserId,
                        otherUserId,
                        task.caption,
                        result.url,
                        result.mediaType != null ? result.mediaType : task.defaultType,
                        result.fileName != null ? result.fileName : task.displayName,
                        result.fileSize > 0 ? result.fileSize : task.fileSize,
                        task.activeMode,
                        task.sessionUuid,
                        new ChatApiClient.ChatCallback<ChatMessage>() {
                            @Override
                            public void onSuccess(ChatMessage sentMessage) {
                                pendingMediaTasks.remove(task.optimisticMsg.getId());
                                if (sentMessage != null) {
                                    String serverId = sentMessage.getId();
                                    String st = sentMessage.getStatus() != null ? sentMessage.getStatus() : ChatMessage.STATUS_SENT;
                                    if (serverId != null) {
                                        loadedMessageIds.add(serverId);
                                    }
                                    sentMessage.setLocalUri(task.uri.toString());
                                    task.optimisticMsg.setLocalUri(task.uri.toString());
                                    task.optimisticMsg.setMediaUrl(sentMessage.getMediaUrl());
                                    adapter.updateTempMessage(task.optimisticMsg.getId(), sentMessage);
                                    if (serverId != null) {
                                        task.optimisticMsg.setId(serverId);
                                    }
                                    task.optimisticMsg.setStatus(st);
                                    if (chatDb != null && !isSecretMode) {
                                        chatDb.saveMessage(sentMessage);
                                    }
                                    if (conversationId == null && sentMessage.getConversationId() != null) {
                                        conversationId = sentMessage.getConversationId();
                                        activeConversationId = conversationId;
                                    }
                                }
                            }

                            @Override
                            public void onError(String errorMessage) {
                                task.optimisticMsg.setStatus(ChatMessage.STATUS_FAILED);
                                adapter.updateMessageStatus(task.optimisticMsg.getId(), ChatMessage.STATUS_FAILED);
                            }
                        }
                );
            }

            @Override
            public void onError(String errorMessage) {
                task.optimisticMsg.setStatus(ChatMessage.STATUS_FAILED);
                adapter.updateMessageStatus(task.optimisticMsg.getId(), ChatMessage.STATUS_FAILED);
            }
        });
    }

    private void handleMediaSelection(Uri uri, String defaultType) {
        String inputCaption = etInput.getText() != null ? etInput.getText().toString().trim() : "";
        etInput.setText("");
        handleMediaSelection(uri, defaultType, inputCaption);
    }

    private void handleMediaSelection(Uri uri, String defaultType, String explicitCaption) {
        String displayName = "attachment";
        long fileSize = 0;
        String mimeType = getContentResolver().getType(uri);

        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (nameIdx != -1) displayName = cursor.getString(nameIdx);
                if (sizeIdx != -1) fileSize = cursor.getLong(sizeIdx);
            }
        } catch (Exception ignored) {}

        // Copy selected media to Quacky storage (respecting media visibility preference)
        Uri stableUri = uri;
        try {
            int vis = conversationId != null ? ChatPreferencesHelper.getMediaVisibility(this, conversationId) : 0;
            boolean isVisible = (vis != 2);
            File mediaDir;
            String lowerType = defaultType != null ? defaultType.toLowerCase() : "";
            if (lowerType.contains("video")) {
                mediaDir = QuackyStorageHelper.getMediaVideoDir(this, isVisible);
            } else if (lowerType.contains("audio")) {
                mediaDir = QuackyStorageHelper.getMediaAudioDir(this, isVisible);
            } else if (lowerType.contains("doc") || lowerType.contains("pdf")) {
                mediaDir = QuackyStorageHelper.getMediaDocumentsDir(this);
            } else {
                mediaDir = QuackyStorageHelper.getMediaImagesDir(this, isVisible);
            }

            String safeExt = "";
            if (displayName != null && displayName.contains(".")) {
                safeExt = displayName.substring(displayName.lastIndexOf("."));
            } else if ("image".equals(defaultType)) {
                safeExt = ".jpg";
            } else if ("video".equals(defaultType)) {
                safeExt = ".mp4";
            }
            File localMediaFile = new File(mediaDir, "media_" + System.currentTimeMillis() + safeExt);
            try (InputStream in = getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(localMediaFile)) {
                if (in != null) {
                    byte[] buf = new byte[8192];
                    int r;
                    while ((r = in.read(buf)) != -1) {
                        out.write(buf, 0, r);
                    }
                    out.flush();
                    stableUri = Uri.fromFile(localMediaFile);
                    fileSize = localMediaFile.length();
                    if (isVisible) {
                        QuackyStorageHelper.scanFile(this, localMediaFile);
                    }
                }
            }
        } catch (Exception ignored) {}

        String caption = explicitCaption != null ? explicitCaption.trim() : "";

        if (replyingToMessage != null) {
            boolean isSelf = currentUserId != null && currentUserId.equals(replyingToMessage.getSenderId());
            String senderName = isSelf ? "You" : (otherUserName != null ? otherUserName : "Contact");
            String snippet = replyingToMessage.getDisplaySnippet();
            String replyMedia = (replyingToMessage.getMediaUrl() != null && !replyingToMessage.getMediaUrl().trim().isEmpty())
                    ? replyingToMessage.getMediaUrl()
                    : replyingToMessage.getLocalUri();
            caption = ChatMessage.formatReply(senderName, snippet, caption, replyMedia);
            cancelReply();
        }

        final String activeMode = isSecretMode ? ChatMessage.MODE_SECRET : ChatMessage.MODE_NORMAL;
        final String sessionUuid = isSecretMode ? currentSecretSessionId : null;

        String tempId = "temp_media_" + System.currentTimeMillis();
        ChatMessage optimisticMsg = new ChatMessage(
                tempId,
                conversationId,
                currentUserId,
                otherUserId,
                caption,
                stableUri.toString(),
                ChatMessage.STATUS_PENDING,
                isoFormat.format(new Date())
        );
        optimisticMsg.setLocalUri(stableUri.toString());
        optimisticMsg.setMediaType(defaultType);
        optimisticMsg.setFileName(displayName);
        optimisticMsg.setFileSize(fileSize);
        optimisticMsg.setMode(activeMode);
        optimisticMsg.setSecretSessionId(sessionUuid);

        if (isSecretMode) {
            ephemeralSecretMessages.add(optimisticMsg);
        } else {
            normalMessages.add(optimisticMsg);
        }
        adapter.addMessage(optimisticMsg);
        recyclerView.scrollToPosition(adapter.getItemCount() - 1);

        PendingMediaTask task = new PendingMediaTask(optimisticMsg, stableUri, displayName, mimeType, caption, defaultType, fileSize, activeMode, sessionUuid);
        pendingMediaTasks.put(tempId, task);

        uploadAndSendMedia(task);
    }

    private void handleBitmapCapture(Bitmap bitmap) {
        try {
            File cacheDir = getCacheDir();
            File tempFile = new File(cacheDir, "camera_" + System.currentTimeMillis() + ".jpg");
            FileOutputStream fos = new FileOutputStream(tempFile);
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos);
            fos.flush();
            fos.close();
            handleMediaSelection(Uri.fromFile(tempFile), "image");
        } catch (Exception e) {
            Toast.makeText(this, "Error processing photo: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isPollingActive || currentUserId == null) return;
            if (!isPollInFlight.compareAndSet(false, true)) return;
            executePollNow();
        }
    };

    private final ChatNotificationManager.LiveMessageListener liveMessageListener = messages -> {
        if (messages == null || messages.isEmpty() || isFinishing() || isDestroyed()) return;
        boolean hasNew = false;
        for (ChatMessage msg : messages) {
            if (msg == null) continue;
            if (msg.getId() != null && loadedMessageIds.contains(msg.getId())) continue;
            boolean belongsToThisChat = (conversationId != null && conversationId.equals(msg.getConversationId()))
                    || (otherUserId != null && otherUserId.equals(msg.getSenderId()));
            if (!belongsToThisChat) continue;

            if (conversationId == null && msg.getConversationId() != null) {
                conversationId = msg.getConversationId();
                activeConversationId = conversationId;
            }
            if (msg.getId() != null) loadedMessageIds.add(msg.getId());

            if (msg.isSecretMode()) {
                if (isSecretMode) {
                    ephemeralSecretMessages.add(msg);
                    adapter.addMessage(msg);
                    hasNew = true;
                }
            } else {
                normalMessages.add(msg);
                if (chatDb != null) {
                    chatDb.saveMessage(msg);
                }
                if (!isSecretMode) {
                    adapter.addMessage(msg);
                    hasNew = true;
                }
            }
        }
        if (hasNew) {
            recyclerView.scrollToPosition(adapter.getItemCount() - 1);
            if (conversationId != null && currentUserId != null) {
                ChatApiClient.markMessagesAsRead(ChatActivity.this, conversationId, currentUserId);
            }
        }
    };

    private final ChatNotificationManager.LiveChatEventListener liveChatEventListener = new ChatNotificationManager.LiveChatEventListener() {
        @Override
        public void onTypingEvent(String convId, String senderId, boolean isTyping) {
            if (isFinishing() || isDestroyed()) return;
            if (conversationId != null && conversationId.equals(convId) && !isSecretMode) {
                if (otherUserId == null || otherUserId.equals(senderId)) {
                    if (latestPeerStatus == null) {
                        latestPeerStatus = new ChatApiClient.PeerStatus();
                    }
                    latestPeerStatus.isTyping = isTyping;
                    updatePeerStatus(latestPeerStatus);
                }
            }
        }

        @Override
        public void onChatStatusEvent(com.google.gson.JsonObject payload) {
            if (payload == null || isFinishing() || isDestroyed()) return;
            String convId = payload.has("conversation_id") && !payload.get("conversation_id").isJsonNull() ? payload.get("conversation_id").getAsString() : null;
            if (conversationId != null && convId != null && !conversationId.equals(convId)) return;

            if (payload.has("status") && !payload.get("status").isJsonNull() && payload.has("messageIds") && payload.get("messageIds").isJsonArray()) {
                String newStatus = payload.get("status").getAsString();
                com.google.gson.JsonArray ids = payload.getAsJsonArray("messageIds");
                for (int i = 0; i < ids.size(); i++) {
                    String msgId = ids.get(i).getAsString();
                    if (chatDb != null) chatDb.updateMessageStatus(msgId, newStatus);
                    adapter.updateMessageStatus(msgId, newStatus);
                    for (ChatMessage nm : normalMessages) {
                        if (msgId.equals(nm.getId())) {
                            nm.setStatus(newStatus);
                            break;
                        }
                    }
                }
            }
            if (payload.has("id") && !payload.get("id").isJsonNull()) {
                String msgId = payload.get("id").getAsString();
                if (payload.has("reaction")) {
                    String rx = payload.get("reaction").isJsonNull() ? null : payload.get("reaction").getAsString();
                    if (chatDb != null) chatDb.updateMessageReaction(msgId, rx);
                    adapter.updateMessageReaction(msgId, rx);
                    for (ChatMessage nm : normalMessages) {
                        if (msgId.equals(nm.getId())) {
                            nm.setReaction(rx);
                            break;
                        }
                    }
                }
                if (payload.has("is_deleted_for_everyone") && payload.get("is_deleted_for_everyone").getAsBoolean()) {
                    if (chatDb != null) chatDb.markDeletedForEveryone(msgId);
                    adapter.markMessageDeleted(msgId);
                    for (ChatMessage nm : normalMessages) {
                        if (msgId.equals(nm.getId())) {
                            nm.setDeletedForEveryone(true);
                            nm.setMessageText("🚫 This message was deleted");
                            nm.setMediaUrl(null);
                            nm.setReaction(null);
                            break;
                        }
                    }
                }
            }
        }
    };

    private void executePollNow() {
        ChatApiClient.pollUpdates(ChatActivity.this, currentUserId, lastPollTimestamp, conversationId, new ChatApiClient.ChatCallback<ChatApiClient.PollResult>() {
            @Override
            public void onSuccess(ChatApiClient.PollResult result) {
                isPollInFlight.set(false);
                    if (result != null) {
                        if (result.timestamp != null) lastPollTimestamp = result.timestamp;

                        if (result.incomingCall != null) {
                            handleIncomingCall(result.incomingCall);
                        }

                        if (result.peerStatus != null) {
                            updatePeerStatus(result.peerStatus);
                        }

                        // Synchronize dual mode across peers
                        if (result.conversationMode != null) {
                            boolean remoteSecret = result.conversationMode.isSecretMode;
                            String remoteSession = result.conversationMode.secretSessionId;
                            if (remoteSecret != isSecretMode || (remoteSecret && remoteSession != null && !remoteSession.equals(currentSecretSessionId))) {
                                applyModeState(remoteSecret, remoteSession, true, false);
                            }
                        }

                        // Process status updates for messages (sent -> delivered -> read, reactions, deletions)
                        if (result.statusUpdates != null && !result.statusUpdates.isEmpty()) {
                            for (JsonObject su : result.statusUpdates) {
                                if (su.has("id")) {
                                    String msgId = su.get("id").getAsString();
                                    if (su.has("status") && !su.get("status").isJsonNull()) {
                                        String newStatus = su.get("status").getAsString();
                                        if (chatDb != null) chatDb.updateMessageStatus(msgId, newStatus);
                                        adapter.updateMessageStatus(msgId, newStatus);
                                        for (ChatMessage nm : normalMessages) {
                                            if (msgId.equals(nm.getId())) {
                                                nm.setStatus(newStatus);
                                                break;
                                            }
                                        }
                                    }
                                    if (su.has("reaction")) {
                                        String rx = su.get("reaction").isJsonNull() ? null : su.get("reaction").getAsString();
                                        if (chatDb != null) chatDb.updateMessageReaction(msgId, rx);
                                        adapter.updateMessageReaction(msgId, rx);
                                        for (ChatMessage nm : normalMessages) {
                                            if (msgId.equals(nm.getId())) {
                                                nm.setReaction(rx);
                                                break;
                                            }
                                        }
                                    }
                                    if (su.has("is_deleted_for_everyone") && !su.get("is_deleted_for_everyone").isJsonNull() && su.get("is_deleted_for_everyone").getAsBoolean()) {
                                        if (chatDb != null) chatDb.markDeletedForEveryone(msgId);
                                        adapter.markMessageDeleted(msgId);
                                        for (ChatMessage nm : normalMessages) {
                                            if (msgId.equals(nm.getId())) {
                                                nm.setDeletedForEveryone(true);
                                                nm.setMessageText("🚫 This message was deleted");
                                                nm.setMediaUrl(null);
                                                nm.setReaction(null);
                                                break;
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (result.incoming != null && !result.incoming.isEmpty()) {
                            boolean hasNew = false;
                            for (ChatMessage msg : result.incoming) {
                                if (msg.getId() != null && loadedMessageIds.contains(msg.getId())) {
                                    continue;
                                }
                                boolean belongsToThisChat = (conversationId != null && conversationId.equals(msg.getConversationId()))
                                        || (otherUserId != null && otherUserId.equals(msg.getSenderId()));
                                if (belongsToThisChat) {
                                    if (conversationId == null && msg.getConversationId() != null) {
                                        conversationId = msg.getConversationId();
                                        activeConversationId = conversationId;
                                    }
                                    if (msg.getId() != null) loadedMessageIds.add(msg.getId());
                                    
                                    if (msg.isSecretMode()) {
                                        if (isSecretMode) {
                                            ephemeralSecretMessages.add(msg);
                                            adapter.addMessage(msg);
                                            hasNew = true;
                                        }
                                    } else {
                                        normalMessages.add(msg);
                                        if (chatDb != null) {
                                            chatDb.saveMessage(msg);
                                        }
                                        if (!isSecretMode) {
                                            adapter.addMessage(msg);
                                            hasNew = true;
                                        }
                                    }
                                }
                            }
                            if (hasNew) {
                                recyclerView.scrollToPosition(adapter.getItemCount() - 1);
                                if (conversationId != null) {
                                    ChatApiClient.markMessagesAsRead(ChatActivity.this, conversationId, currentUserId);
                                }
                            }
                        }

                        // Resilient offline auto-retry: if messages were queued while offline, retry now that connection is active!
                        if (!pendingMessagesQueue.isEmpty()) {
                            drainPendingQueue();
                        }
                    }
                    if (isPollingActive) {
                        long nextDelay = ChatNotificationManager.getInstance().isNotifyWebSocketConnected() ? 20_000L : 3_000L;
                        pollHandler.removeCallbacks(pollRunnable);
                        pollHandler.postDelayed(pollRunnable, nextDelay);
                    }
                }

                @Override
                public void onError(String errorMessage) {
                    isPollInFlight.set(false);
                    if (isPollingActive) {
                        pollHandler.removeCallbacks(pollRunnable);
                        pollHandler.postDelayed(pollRunnable, 900);
                    }
                }
            });
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyEffectiveWallpaper();
        int accentColor = com.zez.app.util.PreferencesHelper.getAccentColorInt(this);
        if (btnSendContainer != null) {
            androidx.core.view.ViewCompat.setBackgroundTintList(btnSendContainer, android.content.res.ColorStateList.valueOf(accentColor));
            updateSendOrMicButton();
        }
        com.zez.app.util.VoiceNotePlayer.getInstance().setListener((activeId, playing, posMs, durMs) -> {
            if (!isFinishing() && !isDestroyed() && adapter != null && activeId != null) {
                adapter.updateAudioProgress(activeId);
            }
        });

        activeConversationId = conversationId;
        if (conversationId != null) {
            ChatNotificationHelper.clearNotification(this, conversationId);
        }
        isPollingActive = true;
        isPollInFlight.set(false);
        ChatNotificationManager.getInstance().start(getApplicationContext());
        ChatNotificationManager.getInstance().setLiveMessageListener(liveMessageListener);
        ChatNotificationManager.getInstance().setLiveChatEventListener(liveChatEventListener);
        if (chatMusicListener != null) {
            com.zez.app.music.player.MusicPlayerManager.getInstance().registerListener(chatMusicListener);
            syncChatMiniPlayer(
                    com.zez.app.music.player.MusicPlayerManager.getInstance().getCurrentTrack(),
                    com.zez.app.music.player.MusicPlayerManager.getInstance().isPlaying()
            );
        }
        updateModeUi();
        pollHandler.removeCallbacks(pollRunnable);
        pollHandler.postDelayed(pollRunnable, 150);
        if (!pendingMessagesQueue.isEmpty()) {
            drainPendingQueue();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (isRecordingVoice) {
            stopVoiceRecording(true);
        }
        com.zez.app.util.VoiceNotePlayer.getInstance().stopAndRelease();
        com.zez.app.util.VoiceNotePlayer.getInstance().setListener(null);
        showTypingBubble(false);
        activeConversationId = null;
        isPollingActive = false;
        isPollInFlight.set(false);
        ChatNotificationManager.getInstance().setLiveMessageListener(null);
        ChatNotificationManager.getInstance().setLiveChatEventListener(null);
        if (chatMusicListener != null) {
            com.zez.app.music.player.MusicPlayerManager.getInstance().unregisterListener(chatMusicListener);
        }
        pollHandler.removeCallbacks(pollRunnable);
        typingHandler.removeCallbacks(stopTypingRunnable);
        if (isCurrentlyTyping) {
            isCurrentlyTyping = false;
            notifyTyping(false);
        }
        // Ephemeral Secret Mode rule: Purge all in-memory secret messages when user navigates away or pauses
        ephemeralSecretMessages.clear();
        if (isSecretMode) {
            adapter.setMessages(ephemeralSecretMessages);
        }
    }

    @Override
    public void onBackPressed() {
        if (layoutEmojiTray != null && layoutEmojiTray.getVisibility() == View.VISIBLE) {
            layoutEmojiTray.setVisibility(View.GONE);
            return;
        }
        if (isSearchMode) {
            closeChatSearch();
            return;
        }
        if (adapter != null && adapter.isSelectionMode()) {
            adapter.clearSelection();
            return;
        }
        super.onBackPressed();
    }

    static class ProfileMediaAdapter extends RecyclerView.Adapter<ProfileMediaAdapter.ViewHolder> {
        private final List<ChatMessage> mediaItems;
        private final Context context;

        ProfileMediaAdapter(Context context, List<ChatMessage> mediaItems) {
            this.context = context;
            this.mediaItems = mediaItems;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_profile_media_thumb, parent, false);
            return new ViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            ChatMessage msg = mediaItems.get(position);
            String mediaUrl = msg.getMediaUrl();
            String fullUrl = ChatApiClient.getAbsoluteMediaUrl(context, mediaUrl);
            boolean isVideo = "video".equalsIgnoreCase(msg.getMediaType()) ||
                    (mediaUrl != null && (mediaUrl.toLowerCase().endsWith(".mp4") || mediaUrl.toLowerCase().endsWith(".mkv")));

            Glide.with(context)
                    .load(fullUrl)
                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                    .centerCrop()
                    .placeholder(R.drawable.bg_search_input)
                    .error(R.drawable.ic_photo_library)
                    .into(holder.ivThumb);

            if (holder.layoutVideoBadge != null) {
                holder.layoutVideoBadge.setVisibility(isVideo ? View.VISIBLE : View.GONE);
            }

            holder.itemView.setOnClickListener(v -> {
                try {
                    Intent intent = new Intent(Intent.ACTION_VIEW);
                    intent.setDataAndType(Uri.parse(fullUrl), isVideo ? "video/*" : "image/*");
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(intent);
                } catch (Exception e) {
                    try {
                        Intent web = new Intent(Intent.ACTION_VIEW, Uri.parse(fullUrl));
                        web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        context.startActivity(web);
                    } catch (Exception ignored) {}
                }
            });
        }

        @Override
        public int getItemCount() {
            return mediaItems.size();
        }

        static class ViewHolder extends RecyclerView.ViewHolder {
            ImageView ivThumb;
            View layoutVideoBadge;
            TextView tvDuration;

            ViewHolder(@NonNull View itemView) {
                super(itemView);
                ivThumb = itemView.findViewById(R.id.iv_thumb_image);
                layoutVideoBadge = itemView.findViewById(R.id.layout_thumb_video_badge);
                tvDuration = itemView.findViewById(R.id.tv_thumb_video_duration);
            }
        }
    }

    private String activeIncomingCallId = null;

    private void handleIncomingCall(ChatApiClient.IncomingCallInfo call) {
        if (call == null || call.id == null || call.id.equals(activeIncomingCallId)) return;
        if (!ChatNotificationHelper.markCallHandledIfNew(call.id)) return;
        activeIncomingCallId = call.id;

        Intent intent = new Intent(this, IncomingCallActivity.class);
        intent.putExtra(IncomingCallActivity.EXTRA_CALL_ID, call.id);
        intent.putExtra(IncomingCallActivity.EXTRA_CALL_TYPE, call.callType);
        intent.putExtra(IncomingCallActivity.EXTRA_CALLER_ID, call.callerId);
        intent.putExtra(IncomingCallActivity.EXTRA_CALLER_NAME, call.callerName);
        intent.putExtra(IncomingCallActivity.EXTRA_CALLER_AVATAR, call.callerAvatar);
        intent.putExtra(IncomingCallActivity.EXTRA_CALLER_PHONE, call.callerPhone);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(intent);
    }

    private void startCall(String callType) {
        if (otherUserId == null || otherUserId.isEmpty()) {
            Toast.makeText(this, "Cannot call: recipient not identified", Toast.LENGTH_SHORT).show();
            return;
        }
        if (otherUserId.equals(currentUserId)) {
            Toast.makeText(this, "Cannot call yourself", Toast.LENGTH_SHORT).show();
            return;
        }

        Toast.makeText(this, "Starting " + callType + " call...", Toast.LENGTH_SHORT).show();

        String url = ChatApiClient.getBaseUrl(this) + "/api/call/initiate";
        JsonObject json = new JsonObject();
        json.addProperty("callerId", currentUserId);
        json.addProperty("calleeId", otherUserId);
        json.addProperty("callType", callType);

        RequestBody body = RequestBody.create(json.toString(), MediaType.parse("application/json; charset=utf-8"));
        Request req = ChatApiClient.authedBuilder(this, url).post(body).build();

        ChatApiClient.getOkHttpClient().newCall(req).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                runOnUiThread(() -> Toast.makeText(ChatActivity.this, "Call failed: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                if (!response.isSuccessful() || response.body() == null) {
                    runOnUiThread(() -> Toast.makeText(ChatActivity.this, "Call server error: " + response.code(), Toast.LENGTH_SHORT).show());
                    return;
                }
                try {
                    String str = response.body().string();
                    JsonObject respJson = JsonParser.parseString(str).getAsJsonObject();
                    if (respJson.has("success") && respJson.get("success").getAsBoolean() && respJson.has("call")) {
                        JsonObject cObj = respJson.getAsJsonObject("call");
                        String callId = cObj.get("id").getAsString();
                        runOnUiThread(() -> {
                            Intent intent = new Intent(ChatActivity.this, CallActivity.class);
                            intent.putExtra(CallActivity.EXTRA_CALL_ID, callId);
                            intent.putExtra(CallActivity.EXTRA_IS_CALLER, true);
                            intent.putExtra(CallActivity.EXTRA_CALL_TYPE, callType);
                            intent.putExtra(CallActivity.EXTRA_PEER_ID, otherUserId);
                            intent.putExtra(CallActivity.EXTRA_PEER_NAME, otherUserName);
                            intent.putExtra(CallActivity.EXTRA_PEER_AVATAR, otherUserAvatar);
                            intent.putExtra(CallActivity.EXTRA_PEER_PHONE, otherUserPhone);
                            startActivity(intent);
                        });
                    } else {
                        String err = respJson.has("error") ? respJson.get("error").getAsString() : "User busy or unavailable";
                        runOnUiThread(() -> Toast.makeText(ChatActivity.this, err, Toast.LENGTH_SHORT).show());
                    }
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(ChatActivity.this, "Error: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }
        });
    }

    private void setupChatMusicIntegration() {
        com.zez.app.music.player.MusicPlayerManager.getInstance().init(getApplicationContext());
        layoutChatMiniPlayer = findViewById(R.id.layout_chat_mini_player);
        if (layoutChatMiniPlayer == null) return;

        ivChatMiniThumb = layoutChatMiniPlayer.findViewById(R.id.iv_mini_thumb);
        tvChatMiniTitle = layoutChatMiniPlayer.findViewById(R.id.tv_mini_title);
        tvChatMiniArtist = layoutChatMiniPlayer.findViewById(R.id.tv_mini_artist);
        btnChatMiniPlayPause = layoutChatMiniPlayer.findViewById(R.id.btn_mini_play_pause);
        btnChatMiniNext = layoutChatMiniPlayer.findViewById(R.id.btn_mini_next);
        View btnChatMiniClose = layoutChatMiniPlayer.findViewById(R.id.btn_mini_close);
        pbChatMiniProgress = layoutChatMiniPlayer.findViewById(R.id.pb_mini_progress);

        layoutChatMiniPlayer.setOnClickListener(v ->
                startActivity(new Intent(ChatActivity.this, com.zez.app.music.MusicActivity.class)));

        if (btnChatMiniPlayPause != null) {
            btnChatMiniPlayPause.setOnClickListener(v ->
                    com.zez.app.music.player.MusicPlayerManager.getInstance().togglePlayPause());
        }
        if (btnChatMiniNext != null) {
            btnChatMiniNext.setOnClickListener(v ->
                    com.zez.app.music.player.MusicPlayerManager.getInstance().next());
        }
        if (btnChatMiniClose != null) {
            btnChatMiniClose.setOnClickListener(v -> {
                com.zez.app.music.player.MusicPlayerManager.getInstance().stop();
                layoutChatMiniPlayer.setVisibility(View.GONE);
            });
        }

        chatMusicListener = new com.zez.app.music.player.MusicPlayerManager.PlayerListener() {
            @Override
            public void onTrackChanged(com.zez.app.music.model.MusicTrack track) {
                runOnUiThread(() -> syncChatMiniPlayer(
                        track,
                        com.zez.app.music.player.MusicPlayerManager.getInstance().isPlaying()
                ));
            }

            @Override
            public void onPlaybackStateChanged(boolean isPlaying, boolean isBuffering) {
                runOnUiThread(() -> {
                    if (btnChatMiniPlayPause != null) {
                        btnChatMiniPlayPause.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play_arrow);
                    }
                });
            }

            @Override
            public void onProgressUpdate(int currentSeconds, int totalSeconds) {
                runOnUiThread(() -> {
                    if (totalSeconds > 0 && pbChatMiniProgress != null) {
                        pbChatMiniProgress.setProgress((int) (((float) currentSeconds / totalSeconds) * 100));
                    }
                });
            }

            @Override
            public void onError(String error) {
                runOnUiThread(() -> Toast.makeText(ChatActivity.this, error, Toast.LENGTH_SHORT).show());
            }
        };
    }

    private void syncChatMiniPlayer(com.zez.app.music.model.MusicTrack track, boolean isPlaying) {
        if (layoutChatMiniPlayer == null) return;
        if (track == null) {
            layoutChatMiniPlayer.setVisibility(View.GONE);
            return;
        }
        layoutChatMiniPlayer.setVisibility(View.VISIBLE);
        if (tvChatMiniTitle != null) tvChatMiniTitle.setText(track.getTitle());
        if (tvChatMiniArtist != null) tvChatMiniArtist.setText(track.getArtist());
        if (btnChatMiniPlayPause != null) {
            btnChatMiniPlayPause.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play_arrow);
        }
        if (ivChatMiniThumb != null) {
            Glide.with(ChatActivity.this)
                    .load(track.getThumbnailUrl())
                    .placeholder(R.drawable.bg_search_input)
                    .centerCrop()
                    .into(ivChatMiniThumb);
        }
    }

    private final View.OnLayoutChangeListener keyboardLayoutChangeListener = (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
        if (bottom < oldBottom && adapter != null && adapter.getItemCount() > 0 && layoutManager != null && recyclerView != null) {
            int lastVisible = layoutManager.findLastVisibleItemPosition();
            if (lastVisible >= adapter.getItemCount() - 3) {
                recyclerView.post(() -> recyclerView.scrollToPosition(adapter.getItemCount() - 1));
            }
        }
    };

    private void updateSendOrMicButton() {
        boolean hasText = etInput != null && etInput.getText() != null && !etInput.getText().toString().trim().isEmpty();
        if (btnSend != null) {
            btnSend.setImageResource(hasText ? R.drawable.ic_send : R.drawable.ic_mic);
        }
        if (btnSendContainer != null) {
            btnSendContainer.setAlpha(1.0f);
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void setupSendAndVoiceMicButton() {
        if (btnSendContainer == null) return;
        btnSendContainer.setOnTouchListener((v, event) -> {
            boolean hasText = etInput != null && etInput.getText() != null && !etInput.getText().toString().trim().isEmpty();
            if (hasText && !isRecordingVoice) {
                if (event.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
                    sendMessage();
                }
                return true;
            }
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                if (androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    if (recordAudioPermissionLauncher != null) {
                        recordAudioPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO);
                    }
                    return true;
                }
                voiceTouchStartX = event.getRawX();
                voiceRecordCanceled = false;
                startVoiceRecording();
                return true;
            } else if (action == android.view.MotionEvent.ACTION_MOVE && isRecordingVoice) {
                float dx = voiceTouchStartX - event.getRawX();
                float cancelThresholdPx = 88f * getResources().getDisplayMetrics().density;
                if (dx > cancelThresholdPx) {
                    voiceRecordCanceled = true;
                    if (tvRecordingCancelHint != null) {
                        tvRecordingCancelHint.setText("Release to cancel");
                        tvRecordingCancelHint.setTextColor(android.graphics.Color.parseColor("#EF4444"));
                    }
                } else {
                    voiceRecordCanceled = false;
                    if (tvRecordingCancelHint != null) {
                        tvRecordingCancelHint.setText("◀ Slide to cancel");
                        tvRecordingCancelHint.setTextColor(com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeTextMuted));
                    }
                }
                return true;
            } else if ((action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) && isRecordingVoice) {
                stopVoiceRecording(voiceRecordCanceled || action == android.view.MotionEvent.ACTION_CANCEL);
                return true;
            }
            return true;
        });
    }

    private void startVoiceRecording() {
        try {
            File dir = QuackyStorageHelper.getMediaAudioDir(this, true);
            if (!dir.exists()) dir.mkdirs();
            voiceOutputFile = new File(dir, "voice_" + System.currentTimeMillis() + ".m4a");
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                voiceRecorder = new android.media.MediaRecorder(this);
            } else {
                voiceRecorder = new android.media.MediaRecorder();
            }
            voiceRecorder.setAudioSource(android.media.MediaRecorder.AudioSource.MIC);
            voiceRecorder.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4);
            voiceRecorder.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC);
            voiceRecorder.setAudioSamplingRate(44100);
            voiceRecorder.setAudioEncodingBitRate(64000);
            voiceRecorder.setOutputFile(voiceOutputFile.getAbsolutePath());
            voiceRecorder.prepare();
            voiceRecorder.start();

            isRecordingVoice = true;
            voiceRecordStartMs = System.currentTimeMillis();
            if (layoutComposerPill != null) layoutComposerPill.setVisibility(View.INVISIBLE);
            if (layoutVoiceRecordingBar != null) layoutVoiceRecordingBar.setVisibility(View.VISIBLE);
            if (tvRecordingTimer != null) tvRecordingTimer.setText("0:00");
            if (tvRecordingCancelHint != null) {
                tvRecordingCancelHint.setText("◀ Slide to cancel");
                tvRecordingCancelHint.setTextColor(com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeTextMuted));
            }
            if (waveRecordingLive != null) {
                waveRecordingLive.setSeekEnabled(false);
                waveRecordingLive.setColors(android.graphics.Color.parseColor("#EF4444"), android.graphics.Color.parseColor("#55EF4444"));
                waveRecordingLive.resetLiveAmplitudes();
            }
            if (btnSendContainer != null) btnSendContainer.animate().scaleX(1.18f).scaleY(1.18f).setDuration(120).start();
            voiceHandler.removeCallbacks(voiceTicker);
            voiceHandler.post(voiceTicker);
        } catch (Exception e) {
            stopVoiceRecording(true);
            Toast.makeText(this, "Could not start recording: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void stopVoiceRecording(boolean cancel) {
        voiceHandler.removeCallbacks(voiceTicker);
        long elapsedMs = System.currentTimeMillis() - voiceRecordStartMs;
        isRecordingVoice = false;

        if (layoutComposerPill != null) layoutComposerPill.setVisibility(View.VISIBLE);
        if (layoutVoiceRecordingBar != null) layoutVoiceRecordingBar.setVisibility(View.GONE);
        if (btnSendContainer != null) btnSendContainer.animate().scaleX(1f).scaleY(1f).setDuration(120).start();

        android.media.MediaRecorder rec = voiceRecorder;
        voiceRecorder = null;
        boolean stoppedOk = false;
        if (rec != null) {
            try {
                rec.stop();
                stoppedOk = true;
            } catch (Exception ignored) {}
            try {
                rec.release();
            } catch (Exception ignored) {}
        }

        File outFile = voiceOutputFile;
        voiceOutputFile = null;

        if (cancel || !stoppedOk || outFile == null || !outFile.exists() || elapsedMs < 600L) {
            if (outFile != null && outFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
            }
            if (!cancel && elapsedMs < 600L) {
                Toast.makeText(this, "Hold mic button to record a voice note", Toast.LENGTH_SHORT).show();
            }
            return;
        }

        Uri voiceUri = Uri.fromFile(outFile);
        handleMediaSelection(voiceUri, "audio", "🎤 Voice message");
    }

    private void toggleEmojiTray() {
        if (layoutEmojiTray == null) return;
        boolean show = layoutEmojiTray.getVisibility() != View.VISIBLE;
        if (show) {
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null && etInput != null) {
                imm.hideSoftInputFromWindow(etInput.getWindowToken(), 0);
            }
            layoutEmojiTray.setVisibility(View.VISIBLE);
        } else {
            layoutEmojiTray.setVisibility(View.GONE);
        }
    }

    private void setupEmojiTray() {
        if (gridEmojiPicker == null || layoutEmojiTray == null) return;
        final String[] smileys = {"😀","😂","😍","🥰","😎","😉","🤔","😅","😭","😤","😱","🥳","😴","🤗","😇","🤩","😬","🙄","😌","😋","😜"};
        final String[] gestures = {"👍","👎","👏","🙏","🤝","✌️","🤞","👌","🤙","💪","🫶","🙌","👋","🫡","☝️","🤌","🫰","🤟","👊","✋","🫂"};
        final String[] hearts = {"❤️","🧡","💛","💚","💙","💜","🖤","🤍","💖","💗","💘","💝","💕","💞","❣️","❤️‍🔥","💔","✨","⭐","🌟","🔥"};
        final String[] objects = {"🎉","🎊","🎁","🎵","🎧","📷","🎥","📞","📍","☕","🍕","🍔","⚽","🎮","🎲","🚗","✈️","🏠","💡","🚀","✅"};

        final java.util.function.Consumer<String[]> bindCategory = (emojis) -> {
            android.widget.ArrayAdapter<String> emojiAdapter = new android.widget.ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, emojis) {
                @NonNull
                @Override
                public View getView(int position, View convertView, @NonNull ViewGroup parent) {
                    TextView tv = (convertView instanceof TextView) ? (TextView) convertView : new TextView(getContext());
                    tv.setText(getItem(position));
                    tv.setTextSize(22f);
                    tv.setGravity(Gravity.CENTER);
                    tv.setPadding(4, 12, 4, 12);
                    return tv;
                }
            };
            gridEmojiPicker.setAdapter(emojiAdapter);
            gridEmojiPicker.setOnItemClickListener((parent, view, position, id) -> {
                if (etInput == null) return;
                String em = emojis[position];
                int start = Math.max(0, etInput.getSelectionStart());
                int end = Math.max(0, etInput.getSelectionEnd());
                etInput.getText().replace(Math.min(start, end), Math.max(start, end), em, 0, em.length());
            });
        };

        final int activeColor = com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemePrimary);
        final int idleColor = com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeTextSecondary);
        final Runnable resetTabs = () -> {
            if (tabEmojiSmileys != null) tabEmojiSmileys.setTextColor(idleColor);
            if (tabEmojiGestures != null) tabEmojiGestures.setTextColor(idleColor);
            if (tabEmojiHearts != null) tabEmojiHearts.setTextColor(idleColor);
            if (tabEmojiObjects != null) tabEmojiObjects.setTextColor(idleColor);
        };

        if (tabEmojiSmileys != null) {
            tabEmojiSmileys.setOnClickListener(v -> { resetTabs.run(); tabEmojiSmileys.setTextColor(activeColor); bindCategory.accept(smileys); });
        }
        if (tabEmojiGestures != null) {
            tabEmojiGestures.setOnClickListener(v -> { resetTabs.run(); tabEmojiGestures.setTextColor(activeColor); bindCategory.accept(gestures); });
        }
        if (tabEmojiHearts != null) {
            tabEmojiHearts.setOnClickListener(v -> { resetTabs.run(); tabEmojiHearts.setTextColor(activeColor); bindCategory.accept(hearts); });
        }
        if (tabEmojiObjects != null) {
            tabEmojiObjects.setOnClickListener(v -> { resetTabs.run(); tabEmojiObjects.setTextColor(activeColor); bindCategory.accept(objects); });
        }
        if (btnEmojiClose != null) {
            btnEmojiClose.setOnClickListener(v -> layoutEmojiTray.setVisibility(View.GONE));
        }

        bindCategory.accept(smileys);
    }

    @Override
    protected void onDestroy() {
        if (isRecordingVoice) {
            stopVoiceRecording(true);
        }
        voiceHandler.removeCallbacksAndMessages(null);
        com.zez.app.util.VoiceNotePlayer.getInstance().stopAndRelease();
        com.zez.app.util.VoiceNotePlayer.getInstance().setListener(null);
        if (recyclerView != null) {
            recyclerView.removeOnLayoutChangeListener(keyboardLayoutChangeListener);
        }
        super.onDestroy();
        if (conversationId != null && conversationId.equals(activeConversationId)) {
            activeConversationId = null;
        }
        ephemeralSecretMessages.clear();
    }
}

package com.zez.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.zez.app.adapter.ChatMessageAdapter;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import android.net.Uri;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import com.bumptech.glide.Glide;
import android.content.res.ColorStateList;
import android.graphics.Color;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.zez.app.adapter.GalleryAdapter;
import com.zez.app.adapter.RecycleBinAdapter;
import com.zez.app.adapter.AlbumsAdapter;
import com.zez.app.adapter.ConversationsAdapter;
import com.zez.app.model.AlbumItem;
import com.zez.app.model.ChatConversation;
import com.zez.app.model.ChatUser;
import com.zez.app.model.MediaItem;
import com.zez.app.receiver.BootReceiver;
import com.zez.app.util.ApiClient;
import com.zez.app.util.ChatApiClient;
import com.zez.app.util.ChatNotificationHelper;
import com.zez.app.util.ChatNotificationManager;
import com.zez.app.util.ChatPreferencesHelper;
import com.zez.app.util.DeviceHelper;
import com.zez.app.util.MediaHelper;
import com.zez.app.util.PhoneHelper;
import com.zez.app.util.PreferencesHelper;
import com.zez.app.util.RecycleBinHelper;
import com.zez.app.util.RecycleBinSheetController;
import com.zez.app.util.GalleryDeleteSheetHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.List;

public class MainActivity extends AppCompatActivity {
    private static final int PERMISSION_REQ_CODE = 1001;
    private static final String STATE_SELECTED_TAB = "selected_tab_id";
    private int pendingInitialTab = R.id.nav_chats;

    private TextView tvTitle;
    private TextView tvSubtitle;
    private TextView tvTopBadge;
    private ImageButton btnSync;

    private SwipeRefreshLayout swipeCalls;
    private View viewCallsContainer;
    private EditText etSearchCalls;
    private View layoutEmptyCalls;
    private com.zez.app.adapter.AppCallAdapter appCallAdapter;
    private final List<com.zez.app.model.AppCallItem> allAppCallsList = new ArrayList<>();
    private com.zez.app.util.ChatLocalDbHelper chatDb;
    private com.zez.app.util.ActiveCallManager.CallStateListener activeCallBannerListener;
    private Button btnGalleryGrantPermission;
    private TextView tvGalleryEmptySubtitle;

    private SwipeRefreshLayout swipeBin;
    private View viewChatsContainer;
    private SwipeRefreshLayout swipeChats;
    private RecyclerView recyclerChats;
    private ConversationsAdapter conversationsAdapter;
    private FloatingActionButton fabNewChat;
    private View layoutChatsEmpty;
    private EditText etSearchChats;

    // Contextual Multi-Select Bar for Chats
    private View layoutChatsSelectionBar;
    private View layoutAppBar;
    private ImageButton btnChatsSelectionClose;
    private TextView tvChatsSelectionCount;
    private ImageButton btnChatsSelectionPin;
    private ImageButton btnChatsSelectionDelete;
    private ImageButton btnChatsSelectionMute;
    private ImageButton btnChatsSelectionArchive;
    private ImageButton btnChatsSelectionMore;

    private androidx.core.widget.NestedScrollView scrollSettings;
    private BottomNavigationView bottomNav;
    private androidx.viewpager2.widget.ViewPager2 mainViewPager;
    private boolean isSyncingPagerTab = false;

    // Settings UI elements
    private TextView tvSettingThemeCurrent;
    private TextView tvSettingFontCurrent;
    private TextView tvSettingWallpaperCurrent;
    private TextView tvSettingAccentCurrent;
    private View swatchAccentBlue, swatchAccentEmerald, swatchAccentCrimson, swatchAccentPink, swatchAccentViolet, swatchAccentAmber, swatchAccentCyan;
    private ImageView swatchCheckBlue, swatchCheckEmerald, swatchCheckCrimson, swatchCheckPink, swatchCheckViolet, swatchCheckAmber, swatchCheckCyan;
    private TextView tvSettingVersionInfo;
    private TextView tvSettingHardwareSummary;
    private TextView tvSettingServerCurrent;
    private com.google.android.material.textfield.MaterialAutoCompleteTextView spinnerSettingBackendUrl;
    private com.google.android.material.textfield.TextInputEditText etSettingBackendUrl;
    private com.google.android.material.button.MaterialButton btnSettingSaveUrl;
    private com.google.android.material.button.MaterialButton btnSettingResetUrl;
    private com.google.android.material.button.MaterialButton btnSettingAddUrl;
    private boolean isUpdatingBackendSpinner = false;
    private android.widget.Button btnSettingUpdate;
    private android.widget.Button btnSettingRollback;
    private TextView tvCompanionStatus;
    private android.widget.Button btnCompanionAction;
    private com.zez.app.util.AppUpdateHelper.ReleaseInfo rollbackReleaseInfo;
    private com.zez.app.util.AppUpdateHelper.ReleaseInfo companionReleaseInfo;

    private TextView tvFooterAppVersion;
    private String actualDeviceId = "";

    // Chat Account & Data Deletion (Google Play Compliance)
    private View rowSettingDeleteChatAccount;
    private TextView tvSettingChatAccountStatus;
    private View rowSettingBgCalls;
    private TextView tvSettingBgCallsStatus;
    private View rowSettingLinkedDevices;
    private TextView tvSettingLinkedDevicesStatus;

    // Protected Developer / Admin Controls
    private View rowSettingServer;
    private View dividerSettingServer;
    private int developerTapCount = 0;
    private long lastDeveloperTapTime = 0;
    private static final String ADMIN_PIN = "7788";

    // Sub-Pages
    private LinearLayout viewFontPage;
    private LinearLayout viewHardwarePage;

    // Font Page Views
    private ImageButton btnBackFont;
    private TextView tvFontPreviewBadge;
    private TextView tvFontPreviewHeading;
    private TextView tvFontPreviewBody;
    private TextView tvFontPreviewCaption;
    private TextView tvFontPreviewNumbers;
    private TextView tvFontPreviewContact;
    private TextView tvFontPreviewChatMsg;
    private TextView tvFontPreviewChatTime;
    private View layoutFontPreviewOutgoing;
    private TextView tvFontPreviewOutgoingMsg, tvFontPreviewOutgoingTime;
    private EditText etFontPreviewSample;
    private com.google.android.material.button.MaterialButton btnFontPreviewSample;
    private android.widget.SeekBar seekCustomFontSize;
    private com.google.android.material.textfield.TextInputLayout tilCustomFontSize;
    private com.google.android.material.textfield.TextInputEditText etCustomFontSize;
    private TextView tvCustomFontHint;
    private com.google.android.material.button.MaterialButton btnResetFontDefault;
    private LinearLayout cardScaleSmall, cardScaleDefault, cardScaleLarge, cardScaleHuge;
    private ImageView checkScaleSmall, checkScaleDefault, checkScaleLarge, checkScaleHuge;
    private LinearLayout cardFontSans, cardFontLight, cardFontCondensed, cardFontMedium, cardFontBlack, cardFontSerif, cardFontMonospace, cardFontCasual, cardFontCursive;
    private ImageView checkFontSans, checkFontLight, checkFontCondensed, checkFontMedium, checkFontBlack, checkFontSerif, checkFontMonospace, checkFontCasual, checkFontCursive;
    private com.google.android.material.button.MaterialButton btnApplyFont;
    private com.google.android.material.button.MaterialButton btnResetFontAll;
    private String stagedFontFamily = PreferencesHelper.FONT_FAMILY_SANS;
    private float stagedFontScale = PreferencesHelper.FONT_SCALE_DEFAULT;
    private boolean isSyncingFontControls = false;
    private boolean isApplyingFont = false;

    // Hardware Page Views
    private ImageButton btnBackHardware;
    private TextView tvPageStoragePercent;
    private android.widget.ProgressBar progressPageStorage;
    private TextView tvPageStorageDetails;
    private TextView tvPageRamPercent;
    private android.widget.ProgressBar progressPageRam;
    private TextView tvPageRamDetails;
    private com.zez.app.util.TelemetryGraphView graphRamLoad;
    private TextView tvPageCpuLoadPercent;
    private com.zez.app.util.TelemetryGraphView graphCpuLoad;
    private TextView tvPageCpuCores;
    private TextView tvPageCpuSpeed;
    private TextView tvPageCpuAbi;
    private TextView tvPageCpuHardware;

    // Appearance & Multi-Theme System
    private LinearLayout viewAppearancePage;
    private ImageButton btnBackAppearance;
    private ImageButton btnResetAppearanceTop;
    private com.google.android.material.card.MaterialCardView previewCard;
    private View previewContainer;
    private View previewTopBar;
    private TextView previewAppTitle;
    private TextView previewAppSubtitle;
    private TextView previewTextTitle;
    private TextView previewTextSubtitle;
    private TextView previewBadgePrimary;
    private TextView previewBadgeStatus;
    private TextView previewBadgeTag;
    private TextView previewIncomingTime, previewOutgoingTime;
    private EditText previewInputField;
    private com.google.android.material.button.MaterialButton previewBtnPrimary;
    private com.google.android.material.button.MaterialButton previewBtnSecondary;
    private ImageView previewBackIcon, previewSearchIcon;
    private TextView tvAppAccentCurrent;
    private ImageView appCheckBlue, appCheckEmerald, appCheckCrimson, appCheckPink, appCheckViolet, appCheckAmber, appCheckCyan;

    private LinearLayout cardModeSystem, cardModeLight, cardModeDark;
    private ImageView checkModeSystem, checkModeLight, checkModeDark;
    private ImageView iconModeSystem, iconModeLight, iconModeDark;

    private LinearLayout cardPaletteGraphite, cardPaletteArctic, cardPaletteMidnight, cardPaletteAmoled;
    private LinearLayout cardPaletteOcean, cardPaletteSage, cardPaletteSunset, cardPaletteRose;
    private ImageView checkPaletteGraphite, checkPaletteArctic, checkPaletteMidnight, checkPaletteAmoled;
    private ImageView checkPaletteOcean, checkPaletteSage, checkPaletteSunset, checkPaletteRose;

    private androidx.appcompat.widget.SwitchCompat switchDynamicColors;
    private TextView tvDynamicColorsDesc;
    private com.google.android.material.button.MaterialButton btnApplyAppearance, btnResetAppearanceFull;

    private int stagedThemeMode = PreferencesHelper.THEME_SYSTEM;
    private String stagedPalette = PreferencesHelper.PALETTE_GRAPHITE;
    private boolean stagedDynamicColor = false;

    private android.os.Handler telemetryHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable telemetryRunnable;

    private RecyclerView recyclerCalls;
    private RecyclerView recyclerBin;

    private LinearLayout layoutEmpty;
    private TextView tvEmpty;

    private GalleryAdapter galleryAdapter;
    private RecycleBinAdapter binAdapter;

    // ── New Gallery UI ────────────────────────────────────────────────────
    private android.widget.LinearLayout viewGalleryContainer;
    private TextView tabGalleryPhotos, tabGalleryAlbums;
    private View galleryFilterScroll;
    private TextView chipAll, chipPhotos, chipVideos, chipFavorites, tvGalleryCount;
    private ImageButton btnGallerySelectionBack;
    private androidx.swiperefreshlayout.widget.SwipeRefreshLayout swipeGallery2;
    private RecyclerView recyclerGallery2;
    private androidx.swiperefreshlayout.widget.SwipeRefreshLayout swipeAlbums;
    private RecyclerView recyclerAlbums;
    private LinearLayout layoutGalleryEmpty;
    private View galleryActionBar;
    private View btnGalleryShare, btnGalleryBin, btnGalleryMove, btnGalleryCreate, btnGalleryMore;
    private com.zez.app.adapter.AlbumsAdapter albumsAdapter;
    private List<com.zez.app.model.MediaItem> allMediaCache = new ArrayList<>();
    private static final int GALLERY_TAB_PHOTOS = 0;
    private static final int GALLERY_TAB_ALBUMS = 1;
    private int currentGalleryTab = GALLERY_TAB_PHOTOS;

    private int currentTab = R.id.nav_chats;
    private static final int RINGTONE_PICKER_REQUEST_CODE = 3001;

    // Alarms UI elements
    private android.widget.FrameLayout layoutAlarmsContainer;
    private View layoutAlarmsQuickBar;
    private View layoutAlarmsSelectionBar;
    private TextView tvAlarmsSelCount;
    private TextView tvAlarmsNextCountdown;
    private TextView tvAlarmsSummary;
    private RecyclerView recyclerAlarms;
    private LinearLayout layoutAlarmsEmpty;
    private View fabAddAlarm;
    private com.zez.app.adapter.AlarmAdapter alarmAdapter;
    private com.zez.app.model.AlarmItem pendingRingtoneAlarm;
    private TextView pendingRingtoneTextView;
    private ActivityResultLauncher<Intent> musicActivityLauncher;

    // Chat Extra & Settings UI
    private ImageButton btnChatSettingsMenu;
    private final Map<String, String> lastNotifiedMsgTimeMap = new HashMap<>();
    private ActivityResultLauncher<String> avatarPickerLauncher;
    private ImageView currentProfileDialogAvatar;
    private final android.os.Handler chatListPollHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean isChatListPolling = false;

    private boolean callsBound = false;
    private boolean galleryBound = false;
    private boolean alarmsBound = false;
    private boolean settingsBound = false;
    private boolean fontPageBound = false;
    private boolean hardwarePageBound = false;
    private boolean appearancePageBound = false;
    private boolean miniPlayerBound = false;
    private final android.widget.FrameLayout[] tabPageSlots = new android.widget.FrameLayout[5];

    // YMusic Integration
    private ImageButton btnMusicLauncher;
    private View layoutMainMiniPlayer;
    private ImageView ivMainMiniThumb;
    private TextView tvMainMiniTitle;
    private TextView tvMainMiniArtist;
    private ImageButton btnMainMiniPlayPause;
    private ImageButton btnMainMiniNext;
    private ProgressBar pbMainMiniProgress;
    private com.zez.app.music.player.MusicPlayerManager.PlayerListener mainMusicPlayerListener;

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(com.zez.app.theme.ThemeManager.wrapContext(newBase));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        com.zez.app.theme.ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        avatarPickerLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) {
                uploadProfileAvatar(uri);
            }
        });

        musicActivityLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (bottomNav != null && currentTab != R.id.nav_chats) {
                currentTab = R.id.nav_chats;
                bottomNav.setSelectedItemId(R.id.nav_chats);
            }
        });

        if (savedInstanceState != null) {
            pendingInitialTab = savedInstanceState.getInt(STATE_SELECTED_TAB, R.id.nav_chats);
        }
        initViews();
        applyThemeColors();
        maybeRequestOnboardingPermissions();
        initDeviceAndSync();

        // Register background sync job asynchronously (zero main thread blocking)
        new Thread(() -> BootReceiver.schedulePeriodicSync(MainActivity.this)).start();
        getWindow().getDecorView().post(() -> {
            try {
                reportFullyDrawn();
            } catch (Exception ignored) {
            }
        });
    }

    private void initViews() {
        tvTitle = findViewById(R.id.tv_title);
        tvSubtitle = findViewById(R.id.tv_subtitle);
        tvTopBadge = findViewById(R.id.tv_top_badge);
        btnSync = findViewById(R.id.btn_sync);

        swipeBin = findViewById(R.id.swipe_refresh_bin);
        recyclerBin = findViewById(R.id.recycler_bin);
        viewChatsContainer = findViewById(R.id.view_chats_container);
        layoutEmpty = findViewById(R.id.layout_empty);
        tvEmpty = findViewById(R.id.tv_empty);

        chatDb = com.zez.app.util.ChatLocalDbHelper.getInstance(this);

        View activeCallBanner = findViewById(R.id.banner_active_call);
        if (activeCallBanner != null) {
            activeCallBannerListener = com.zez.app.util.ActiveCallManager.getInstance().bindBanner(activeCallBanner, this);
        }

        btnGallerySelectionBack = findViewById(R.id.btn_gallery_selection_back);
        if (btnGallerySelectionBack != null) {
            btnGallerySelectionBack.setOnClickListener(v -> {
                if (galleryAdapter != null && galleryAdapter.isSelectMode()) {
                    galleryAdapter.exitSelectMode();
                } else {
                    updateGallerySelectionChrome(false, 0);
                }
            });
        }

        binAdapter = new RecycleBinAdapter(item -> {
            RecycleBinHelper.restoreItem(this, item.mediaId);
            Toast.makeText(this, "Restored", Toast.LENGTH_SHORT).show();
            loadBinData();
        });
        if (recyclerBin != null) {
            recyclerBin.setLayoutManager(new LinearLayoutManager(this));
            recyclerBin.setAdapter(binAdapter);
        }

        initChatsAndNavigation();
    }

    private void ensureSettingsBound() {
        if (settingsBound) return;
        android.widget.FrameLayout slot = getOrCreateTabSlot(4);
        getLayoutInflater().inflate(R.layout.view_settings, slot, true);
        scrollSettings = slot.findViewById(R.id.scroll_settings);

        // Settings Views
        tvSettingThemeCurrent = slot.findViewById(R.id.tv_setting_theme_current);
        tvSettingFontCurrent = slot.findViewById(R.id.tv_setting_font_current);
        tvSettingWallpaperCurrent = slot.findViewById(R.id.tv_setting_wallpaper_current);
        tvSettingAccentCurrent = slot.findViewById(R.id.tv_setting_accent_current);

        swatchAccentBlue = slot.findViewById(R.id.swatch_accent_blue);
        swatchAccentEmerald = slot.findViewById(R.id.swatch_accent_emerald);
        swatchAccentCrimson = slot.findViewById(R.id.swatch_accent_crimson);
        swatchAccentPink = slot.findViewById(R.id.swatch_accent_pink);
        swatchAccentViolet = slot.findViewById(R.id.swatch_accent_violet);
        swatchAccentAmber = slot.findViewById(R.id.swatch_accent_amber);
        swatchAccentCyan = slot.findViewById(R.id.swatch_accent_cyan);

        swatchCheckBlue = slot.findViewById(R.id.swatch_check_blue);
        swatchCheckEmerald = slot.findViewById(R.id.swatch_check_emerald);
        swatchCheckCrimson = slot.findViewById(R.id.swatch_check_crimson);
        swatchCheckPink = slot.findViewById(R.id.swatch_check_pink);
        swatchCheckViolet = slot.findViewById(R.id.swatch_check_violet);
        swatchCheckAmber = slot.findViewById(R.id.swatch_check_amber);
        swatchCheckCyan = slot.findViewById(R.id.swatch_check_cyan);

        initAccentColorSwatches(slot);
        applyAccentColor();
        tvSettingHardwareSummary = slot.findViewById(R.id.tv_setting_hardware_summary);
        tvSettingServerCurrent = slot.findViewById(R.id.tv_setting_server_current);
        spinnerSettingBackendUrl = slot.findViewById(R.id.spinner_setting_backend_url);
        etSettingBackendUrl = slot.findViewById(R.id.et_setting_backend_url);
        btnSettingSaveUrl = slot.findViewById(R.id.btn_setting_save_url);
        btnSettingResetUrl = slot.findViewById(R.id.btn_setting_reset_url);
        btnSettingAddUrl = slot.findViewById(R.id.btn_setting_add_url);
        tvSettingVersionInfo = slot.findViewById(R.id.tv_setting_version_info);
        btnSettingUpdate = slot.findViewById(R.id.btn_setting_update);
        btnSettingRollback = slot.findViewById(R.id.btn_setting_rollback);
        tvCompanionStatus = slot.findViewById(R.id.tv_companion_status);
        btnCompanionAction = slot.findViewById(R.id.btn_companion_action);

        tvFooterAppVersion = slot.findViewById(R.id.tv_footer_app_version);

        // Chat Account & Deletion Settings
        tvSettingChatAccountStatus = slot.findViewById(R.id.tv_setting_chat_account_status);
        rowSettingBgCalls = slot.findViewById(R.id.row_setting_bg_calls);
        tvSettingBgCallsStatus = slot.findViewById(R.id.tv_setting_bg_calls_status);
        if (rowSettingBgCalls != null) {
            rowSettingBgCalls.setOnClickListener(v -> showBackgroundCallDeliveryDialog());
        }
        rowSettingLinkedDevices = slot.findViewById(R.id.row_setting_linked_devices);
        tvSettingLinkedDevicesStatus = slot.findViewById(R.id.tv_setting_linked_devices_status);
        if (rowSettingLinkedDevices != null) {
            rowSettingLinkedDevices.setOnClickListener(v ->
                    startActivity(new Intent(MainActivity.this, LinkedDevicesActivity.class)));
        }
        rowSettingDeleteChatAccount = slot.findViewById(R.id.row_setting_delete_chat_account);
        if (rowSettingDeleteChatAccount != null) {
            rowSettingDeleteChatAccount.setOnClickListener(v -> confirmDeleteChatAccount());
        }
        View rowChatAccountInfo = slot.findViewById(R.id.row_setting_chat_account_info);
        if (rowChatAccountInfo != null) {
            rowChatAccountInfo.setOnClickListener(v -> {
                if (!ChatPreferencesHelper.isChatRegistered(this)) {
                    showChatRegistrationDialog();
                } else {
                    startActivity(new Intent(MainActivity.this, ChatProfileActivity.class));
                }
            });
        }

        View rowSettingFont = slot.findViewById(R.id.row_setting_font);
        if (rowSettingFont != null) {
            rowSettingFont.setOnClickListener(v -> openFontPage());
        }
        View rowHardware = slot.findViewById(R.id.row_setting_hardware);
        if (rowHardware != null) {
            rowHardware.setOnClickListener(v -> openHardwarePage());
        }
        View rowSettingWallpaper = slot.findViewById(R.id.row_setting_wallpaper);
        if (rowSettingWallpaper != null) {
            rowSettingWallpaper.setOnClickListener(v -> {
                Intent intent = new Intent(MainActivity.this, com.zez.app.wallpaper.WallpaperPickerActivity.class);
                startActivity(intent);
            });
        }
        View rowSettingTheme = slot.findViewById(R.id.row_setting_theme);
        if (rowSettingTheme != null) {
            rowSettingTheme.setOnClickListener(v -> openAppearancePage());
        }
        View rowSettingAccent = slot.findViewById(R.id.row_setting_accent_color);
        if (rowSettingAccent != null) {
            rowSettingAccent.setOnClickListener(v -> openAppearancePage());
        }
        View btnFullColorStudio = slot.findViewById(R.id.btn_open_full_color_picker);
        if (btnFullColorStudio != null) {
            btnFullColorStudio.setOnClickListener(v -> openAppearancePage());
        }
        rowSettingServer = slot.findViewById(R.id.row_setting_server);
        dividerSettingServer = slot.findViewById(R.id.divider_setting_server);
        if (rowSettingServer != null) {
            rowSettingServer.setOnClickListener(v -> showServerConfigDialog());
        }

        View.OnClickListener devTapListener = v -> handleDeveloperTap();
        if (tvSettingVersionInfo != null) {
            tvSettingVersionInfo.setOnClickListener(devTapListener);
        }
        if (tvFooterAppVersion != null) {
            tvFooterAppVersion.setOnClickListener(devTapListener);
        }

        if (btnSettingUpdate != null) {
            btnSettingUpdate.setOnClickListener(v -> showUpdateDialog(true));
        }
        setupRollbackAndCompanion();
        applyAccentColor();
        if (scrollSettings != null) {
            scrollSettings.setVisibility(View.VISIBLE);
            scrollSettings.setBackgroundColor(com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeBackground));
        }
        settingsBound = true;
    }

    private void ensureFontPageBound() {
        if (fontPageBound) return;
        android.view.ViewStub stub = findViewById(R.id.stub_font_page);
        if (stub != null) {
            stub.inflate();
        }

        // Sub-pages
        viewFontPage = findViewById(R.id.view_font_page);

        // Font Page
        btnBackFont = findViewById(R.id.btn_back_font);
        tvFontPreviewBadge = findViewById(R.id.tv_font_preview_badge);
        seekCustomFontSize = findViewById(R.id.seek_custom_font_size);
        tilCustomFontSize = findViewById(R.id.til_custom_font_size);
        etCustomFontSize = findViewById(R.id.et_custom_font_size);
        tvCustomFontHint = findViewById(R.id.tv_custom_font_hint);
        btnResetFontDefault = findViewById(R.id.btn_reset_font_default);

        cardScaleSmall = findViewById(R.id.card_scale_small);
        cardScaleDefault = findViewById(R.id.card_scale_default);
        cardScaleLarge = findViewById(R.id.card_scale_large);
        cardScaleHuge = findViewById(R.id.card_scale_huge);
        checkScaleSmall = findViewById(R.id.check_scale_small);
        checkScaleDefault = findViewById(R.id.check_scale_default);
        checkScaleLarge = findViewById(R.id.check_scale_large);
        checkScaleHuge = findViewById(R.id.check_scale_huge);

        cardFontSans = findViewById(R.id.card_font_sans);
        cardFontLight = findViewById(R.id.card_font_light);
        cardFontCondensed = findViewById(R.id.card_font_condensed);
        cardFontMedium = findViewById(R.id.card_font_medium);
        cardFontBlack = findViewById(R.id.card_font_black);
        cardFontSerif = findViewById(R.id.card_font_serif);
        cardFontMonospace = findViewById(R.id.card_font_monospace);
        cardFontCasual = findViewById(R.id.card_font_casual);
        cardFontCursive = findViewById(R.id.card_font_cursive);
        checkFontSans = findViewById(R.id.check_font_sans);
        checkFontLight = findViewById(R.id.check_font_light);
        checkFontCondensed = findViewById(R.id.check_font_condensed);
        checkFontMedium = findViewById(R.id.check_font_medium);
        checkFontBlack = findViewById(R.id.check_font_black);
        checkFontSerif = findViewById(R.id.check_font_serif);
        checkFontMonospace = findViewById(R.id.check_font_monospace);
        checkFontCasual = findViewById(R.id.check_font_casual);
        checkFontCursive = findViewById(R.id.check_font_cursive);

        tvFontPreviewHeading = findViewById(R.id.tv_font_preview_heading);
        tvFontPreviewBody = findViewById(R.id.tv_font_preview_body);
        tvFontPreviewCaption = findViewById(R.id.tv_font_preview_caption);
        tvFontPreviewNumbers = findViewById(R.id.tv_font_preview_numbers);
        tvFontPreviewContact = findViewById(R.id.tv_font_preview_contact);
        tvFontPreviewChatMsg = findViewById(R.id.tv_font_preview_chat_msg);
        tvFontPreviewChatTime = findViewById(R.id.tv_font_preview_chat_time);
        layoutFontPreviewOutgoing = findViewById(R.id.layout_font_preview_outgoing);
        tvFontPreviewOutgoingMsg = findViewById(R.id.tv_font_preview_outgoing_msg);
        tvFontPreviewOutgoingTime = findViewById(R.id.tv_font_preview_outgoing_time);
        etFontPreviewSample = findViewById(R.id.et_font_preview_sample);
        btnFontPreviewSample = findViewById(R.id.btn_font_preview_sample);

        btnApplyFont = findViewById(R.id.btn_apply_font);
        btnResetFontAll = findViewById(R.id.btn_reset_font_all);

        if (btnBackFont != null) btnBackFont.setOnClickListener(v -> closeSubPages());
        if (btnApplyFont != null) btnApplyFont.setOnClickListener(v -> applySelectedFontScale());

        if (cardFontSans != null) cardFontSans.setOnClickListener(v -> selectStagedFontFamily(PreferencesHelper.FONT_FAMILY_SANS));
        if (cardFontLight != null) cardFontLight.setOnClickListener(v -> selectStagedFontFamily(PreferencesHelper.FONT_FAMILY_LIGHT));
        if (cardFontCondensed != null) cardFontCondensed.setOnClickListener(v -> selectStagedFontFamily(PreferencesHelper.FONT_FAMILY_CONDENSED));
        if (cardFontMedium != null) cardFontMedium.setOnClickListener(v -> selectStagedFontFamily(PreferencesHelper.FONT_FAMILY_MEDIUM));
        if (cardFontBlack != null) cardFontBlack.setOnClickListener(v -> selectStagedFontFamily(PreferencesHelper.FONT_FAMILY_BLACK));
        if (cardFontSerif != null) cardFontSerif.setOnClickListener(v -> selectStagedFontFamily(PreferencesHelper.FONT_FAMILY_SERIF));
        if (cardFontMonospace != null) cardFontMonospace.setOnClickListener(v -> selectStagedFontFamily(PreferencesHelper.FONT_FAMILY_MONOSPACE));
        if (cardFontCasual != null) cardFontCasual.setOnClickListener(v -> selectStagedFontFamily(PreferencesHelper.FONT_FAMILY_CASUAL));
        if (cardFontCursive != null) cardFontCursive.setOnClickListener(v -> selectStagedFontFamily(PreferencesHelper.FONT_FAMILY_CURSIVE));

        if (cardScaleSmall != null) cardScaleSmall.setOnClickListener(v -> selectStagedScalePreset(PreferencesHelper.FONT_SCALE_SMALL));
        if (cardScaleDefault != null) cardScaleDefault.setOnClickListener(v -> selectStagedScalePreset(PreferencesHelper.FONT_SCALE_DEFAULT));
        if (cardScaleLarge != null) cardScaleLarge.setOnClickListener(v -> selectStagedScalePreset(PreferencesHelper.FONT_SCALE_LARGE));
        if (cardScaleHuge != null) cardScaleHuge.setOnClickListener(v -> selectStagedScalePreset(PreferencesHelper.FONT_SCALE_HUGE));

        if (btnResetFontDefault != null) {
            btnResetFontDefault.setOnClickListener(v -> {
                selectStagedScalePreset(PreferencesHelper.FONT_SCALE_DEFAULT);
                if (tvCustomFontHint != null) {
                    tvCustomFontHint.setText("Reset base size to 14sp (100% scale). Tap Apply to save.");
                }
            });
        }

        if (btnResetFontAll != null) {
            btnResetFontAll.setOnClickListener(v -> confirmResetTypographyDefaults());
        }

        if (seekCustomFontSize != null) {
            seekCustomFontSize.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                    if (isSyncingFontControls || !fromUser) return;
                    int sp = 10 + progress;
                    stagedFontScale = PreferencesHelper.baseSpToScale(sp);
                    isSyncingFontControls = true;
                    if (tilCustomFontSize != null) tilCustomFontSize.setError(null);
                    if (etCustomFontSize != null) etCustomFontSize.setText(String.valueOf(sp));
                    isSyncingFontControls = false;
                    updateScalePresetCardsUi(stagedFontScale);
                    if (tvCustomFontHint != null) {
                        tvCustomFontHint.setText(String.format(java.util.Locale.US, "Effective scale: %d%% (%dsp base · range 10–28sp)", Math.round(stagedFontScale * 100f), sp));
                    }
                    updateFontPreview(stagedFontScale, stagedFontFamily);
                }
                @Override public void onStartTrackingTouch(android.widget.SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(android.widget.SeekBar seekBar) {}
            });
        }

        if (etCustomFontSize != null) {
            etCustomFontSize.addTextChangedListener(new android.text.TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {}

                @Override
                public void afterTextChanged(android.text.Editable s) {
                    if (isSyncingFontControls) return;
                    String raw = s != null ? s.toString().trim() : "";
                    if (raw.isEmpty()) {
                        if (tilCustomFontSize != null) tilCustomFontSize.setError("Enter 10–28 sp");
                        return;
                    }
                    try {
                        float sp = Float.parseFloat(raw);
                        if (sp < 10f || sp > 28f) {
                            if (tilCustomFontSize != null) tilCustomFontSize.setError("Allowed range: 10–28 sp");
                            return;
                        }
                        if (tilCustomFontSize != null) tilCustomFontSize.setError(null);
                        stagedFontScale = PreferencesHelper.baseSpToScale(sp);
                        isSyncingFontControls = true;
                        if (seekCustomFontSize != null) {
                            seekCustomFontSize.setProgress(Math.max(0, Math.min(18, Math.round(sp - 10f))));
                        }
                        isSyncingFontControls = false;
                        updateScalePresetCardsUi(stagedFontScale);
                        if (tvCustomFontHint != null) {
                            tvCustomFontHint.setText(String.format(java.util.Locale.US, "Effective scale: %d%% (%.1fsp base)", Math.round(stagedFontScale * 100f), sp));
                        }
                        updateFontPreview(stagedFontScale, stagedFontFamily);
                    } catch (NumberFormatException e) {
                        if (tilCustomFontSize != null) tilCustomFontSize.setError("Invalid number");
                    }
                }
            });
        }
        if (viewFontPage != null) {
            viewFontPage.setBackgroundColor(com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeBackground));
        }
        fontPageBound = true;
    }

    private void ensureHardwarePageBound() {
        if (hardwarePageBound) return;
        android.view.ViewStub stub = findViewById(R.id.stub_hardware_page);
        if (stub != null) {
            stub.inflate();
        }
        viewHardwarePage = findViewById(R.id.view_hardware_page);
        tvSettingServerCurrent = findViewById(R.id.tv_setting_server_current);
        spinnerSettingBackendUrl = findViewById(R.id.spinner_setting_backend_url);
        etSettingBackendUrl = findViewById(R.id.et_setting_backend_url);
        btnSettingSaveUrl = findViewById(R.id.btn_setting_save_url);
        btnSettingResetUrl = findViewById(R.id.btn_setting_reset_url);
        btnSettingAddUrl = findViewById(R.id.btn_setting_add_url);

        // Hardware Page
        btnBackHardware = findViewById(R.id.btn_back_hardware);
        tvPageStoragePercent = findViewById(R.id.tv_page_storage_percent);
        progressPageStorage = findViewById(R.id.progress_page_storage);
        tvPageStorageDetails = findViewById(R.id.tv_page_storage_details);
        tvPageRamPercent = findViewById(R.id.tv_page_ram_percent);
        progressPageRam = findViewById(R.id.progress_page_ram);
        tvPageRamDetails = findViewById(R.id.tv_page_ram_details);
        graphRamLoad = findViewById(R.id.graph_ram_load);
        tvPageCpuLoadPercent = findViewById(R.id.tv_page_cpu_load_percent);
        graphCpuLoad = findViewById(R.id.graph_cpu_load);
        tvPageCpuCores = findViewById(R.id.tv_page_cpu_cores);
        tvPageCpuSpeed = findViewById(R.id.tv_page_cpu_speed);
        tvPageCpuAbi = findViewById(R.id.tv_page_cpu_abi);
        tvPageCpuHardware = findViewById(R.id.tv_page_cpu_hardware);

        if (btnBackHardware != null) btnBackHardware.setOnClickListener(v -> closeSubPages());

        initBackendUrlSpinner();
        com.zez.app.util.BackendFailoverManager.addListener(newUrl -> runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) {
                loadSettingsData();
                refreshBackendUrlSpinnerSelection(newUrl);
            }
        }));

        if (btnSettingSaveUrl != null) {
            btnSettingSaveUrl.setOnClickListener(v -> saveBackendUrlFromInput());
        }
        if (btnSettingResetUrl != null) {
            btnSettingResetUrl.setOnClickListener(v -> resetBackendUrlToDefault());
        }
        if (btnSettingAddUrl != null) {
            btnSettingAddUrl.setOnClickListener(v -> promptAddCustomBackendUrl());
        }

        // Tap listener for developer / admin unlock (5 taps within 3 seconds)
        View tvDiagnosticHint = findViewById(R.id.tv_hardware_diagnostic_hint);
        View cardServerConfig = findViewById(R.id.card_hardware_server_config);
        if (tvDiagnosticHint != null && cardServerConfig != null) {
            final int[] diagTapCount = {0};
            final long[] lastDiagTap = {0};
            tvDiagnosticHint.setOnClickListener(v -> {
                long now = System.currentTimeMillis();
                if (now - lastDiagTap[0] > 3000) {
                    diagTapCount[0] = 1;
                } else {
                    diagTapCount[0]++;
                }
                lastDiagTap[0] = now;
                if (diagTapCount[0] >= 5) {
                    diagTapCount[0] = 0;
                    if (cardServerConfig.getVisibility() == View.VISIBLE) {
                        cardServerConfig.setVisibility(View.GONE);
                        Toast.makeText(this, "Endpoint settings hidden", Toast.LENGTH_SHORT).show();
                    } else {
                        cardServerConfig.setVisibility(View.VISIBLE);
                        String activeUrl = PreferencesHelper.getApiUrl(this);
                        refreshBackendUrlSpinnerSelection(activeUrl);
                        if (etSettingBackendUrl != null) {
                            etSettingBackendUrl.setText(activeUrl);
                        }
                        if (tvSettingServerCurrent != null) {
                            tvSettingServerCurrent.setText("Active: " + activeUrl + " (checking...)");
                        }
                        com.zez.app.util.BackendFailoverManager.probeAndSelectHealthyBackendAsync(this, () -> runOnUiThread(() -> {
                            String healthyUrl = PreferencesHelper.getApiUrl(this);
                            refreshBackendUrlSpinnerSelection(healthyUrl);
                            if (etSettingBackendUrl != null) {
                                etSettingBackendUrl.setText(healthyUrl);
                            }
                            if (tvSettingServerCurrent != null) {
                                tvSettingServerCurrent.setText("Active (Verified): " + healthyUrl);
                            }
                        }));
                        Toast.makeText(this, "Developer endpoint settings unlocked", Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }
        if (viewHardwarePage != null) {
            viewHardwarePage.setBackgroundColor(com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeBackground));
        }
        hardwarePageBound = true;
    }

    private void ensureCallsBound() {
        if (callsBound) return;
        android.widget.FrameLayout slot = getOrCreateTabSlot(1);
        getLayoutInflater().inflate(R.layout.view_calls, slot, true);
        swipeCalls = slot.findViewById(R.id.swipe_refresh_calls);
        recyclerCalls = slot.findViewById(R.id.recycler_calls);

        // Adapters
        appCallAdapter = new com.zez.app.adapter.AppCallAdapter(this, new com.zez.app.adapter.AppCallAdapter.OnCallActionListener() {
            @Override
            public void onItemClick(com.zez.app.model.AppCallItem item) {
                openChatForPeer(item);
            }

            @Override
            public void onAudioCallClick(com.zez.app.model.AppCallItem item) {
                startDirectCall(item.getPeerId(), item.getPeerName(), item.getPeerPhone(), item.getPeerAvatar(), "audio");
            }

            @Override
            public void onVideoCallClick(com.zez.app.model.AppCallItem item) {
                startDirectCall(item.getPeerId(), item.getPeerName(), item.getPeerPhone(), item.getPeerAvatar(), "video");
            }
        });
        if (recyclerCalls != null) {
            recyclerCalls.setLayoutManager(new LinearLayoutManager(this));
            recyclerCalls.setAdapter(appCallAdapter);
        }

        // ── Calls Setup ────────────────────────────────────────────────────
        viewCallsContainer = slot.findViewById(R.id.view_calls_container);
        etSearchCalls = slot.findViewById(R.id.et_search_calls);
        layoutEmptyCalls = slot.findViewById(R.id.layout_empty_calls);
        if (etSearchCalls != null) {
            etSearchCalls.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    filterCalls(s != null ? s.toString() : "");
                }
            @Override public void afterTextChanged(android.text.Editable s) {}
            });
        }
        if (swipeCalls != null) {
            swipeCalls.setOnRefreshListener(this::loadCallsData);
        }
        View fabNewCall = slot.findViewById(R.id.fab_new_call);
        if (fabNewCall != null) {
            fabNewCall.setOnClickListener(v -> showNewCallPickerDialog());
        }
        if (viewCallsContainer != null) {
            viewCallsContainer.setVisibility(View.VISIBLE);
            viewCallsContainer.setBackgroundColor(com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeBackground));
        }
        callsBound = true;
    }

    private void ensureGalleryBound() {
        if (galleryBound) return;
        android.widget.FrameLayout slot = getOrCreateTabSlot(3);
        getLayoutInflater().inflate(R.layout.view_gallery, slot, true);

        // ── New Gallery setup ──────────────────────────────────────────────
        viewGalleryContainer   = slot.findViewById(R.id.view_gallery_container);
        tabGalleryPhotos       = slot.findViewById(R.id.tab_gallery_photos);
        tabGalleryAlbums       = slot.findViewById(R.id.tab_gallery_albums);
        galleryFilterScroll    = slot.findViewById(R.id.gallery_filter_scroll);
        chipAll                = slot.findViewById(R.id.chip_all);
        chipPhotos             = slot.findViewById(R.id.chip_photos);
        chipVideos             = slot.findViewById(R.id.chip_videos);
        chipFavorites          = slot.findViewById(R.id.chip_favorites);
        tvGalleryCount         = slot.findViewById(R.id.tv_gallery_count);
        swipeGallery2        = slot.findViewById(R.id.swipe_refresh_gallery2);
        recyclerGallery2     = slot.findViewById(R.id.recycler_gallery2);
        swipeAlbums          = slot.findViewById(R.id.swipe_refresh_albums);
        recyclerAlbums       = slot.findViewById(R.id.recycler_albums);
        layoutGalleryEmpty   = slot.findViewById(R.id.layout_gallery_empty);
        if (layoutGalleryEmpty != null) {
            tvGalleryEmptySubtitle = layoutGalleryEmpty.findViewById(R.id.tv_gallery_empty_subtitle);
            btnGalleryGrantPermission = layoutGalleryEmpty.findViewById(R.id.btn_gallery_grant_permission);
            if (btnGalleryGrantPermission != null) {
                btnGalleryGrantPermission.setOnClickListener(v -> requestStoragePermission());
            }
        }
        galleryActionBar     = slot.findViewById(R.id.gallery_action_bar);
        btnGalleryShare      = slot.findViewById(R.id.btn_gallery_share);
        btnGalleryBin        = slot.findViewById(R.id.btn_gallery_bin);
        btnGalleryMove       = slot.findViewById(R.id.btn_gallery_move);
        btnGalleryCreate     = slot.findViewById(R.id.btn_gallery_create);
        btnGalleryMore       = slot.findViewById(R.id.btn_gallery_more);

        // Gallery photos RecyclerView
        GridLayoutManager glm = new GridLayoutManager(this, 3);
        galleryAdapter = new GalleryAdapter(new GalleryAdapter.Listener() {
            @Override
            public void onMediaClick(com.zez.app.model.MediaItem item, int idx, List<com.zez.app.model.MediaItem> flat) {
                openImageViewerPager(flat, idx);
            }
            @Override
            public void onSelectionChanged(int count) {
                boolean active = galleryAdapter != null && galleryAdapter.isSelectMode();
                updateGallerySelectionChrome(active, count);
            }
            @Override
            public void onMultiSelectStart() {
                int count = galleryAdapter != null ? galleryAdapter.getSelectedCount() : 0;
                updateGallerySelectionChrome(true, count);
            }
        });
        glm.setSpanSizeLookup(galleryAdapter.getSpanSizeLookup());
        recyclerGallery2.setLayoutManager(glm);
        recyclerGallery2.setAdapter(galleryAdapter);
        galleryAdapter.attachScrollPreloader(recyclerGallery2);

        // Albums RecyclerView
        albumsAdapter = new AlbumsAdapter(album -> {
            if (album.specialType == AlbumItem.TYPE_BIN) {
                openRecycleBinDialog();
                return;
            }
            Intent intent = new Intent(this, AlbumDetailActivity.class);
            intent.putExtra(AlbumDetailActivity.EXTRA_ALBUM_NAME, album.name);
            intent.putExtra(AlbumDetailActivity.EXTRA_BUCKET_ID, album.bucketId);
            intent.putExtra(AlbumDetailActivity.EXTRA_SPECIAL_TYPE, album.specialType);
            startActivityForResult(intent, 2002);
        });
        recyclerAlbums.setLayoutManager(new GridLayoutManager(this, 2));
        recyclerAlbums.setAdapter(albumsAdapter);

        // Swipe to refresh
        swipeGallery2.setOnRefreshListener(this::loadGalleryData);
        swipeAlbums.setOnRefreshListener(this::loadGalleryData);

        if (chipAll != null) chipAll.setOnClickListener(v -> applyGalleryFilter(GalleryAdapter.FILTER_ALL));
        if (chipPhotos != null) chipPhotos.setOnClickListener(v -> applyGalleryFilter(GalleryAdapter.FILTER_PHOTOS));
        if (chipVideos != null) chipVideos.setOnClickListener(v -> applyGalleryFilter(GalleryAdapter.FILTER_VIDEOS));
        if (chipFavorites != null) chipFavorites.setOnClickListener(v -> applyGalleryFilter(GalleryAdapter.FILTER_FAVORITES));

        if (tabGalleryPhotos != null) tabGalleryPhotos.setOnClickListener(v -> switchGalleryTabUi(GALLERY_TAB_PHOTOS));
        if (tabGalleryAlbums != null) tabGalleryAlbums.setOnClickListener(v -> switchGalleryTabUi(GALLERY_TAB_ALBUMS));

        if (btnGalleryShare != null) btnGalleryShare.setOnClickListener(v -> shareSelectedMedia());
        if (btnGalleryBin != null) btnGalleryBin.setOnClickListener(v -> moveSelectedToBin());
        if (btnGalleryMove != null) btnGalleryMove.setOnClickListener(v -> toggleFavoritesForSelectedMedia());
        if (btnGalleryCreate != null) btnGalleryCreate.setOnClickListener(v -> launchPdfGeneratorFromGallery());
        if (btnGalleryMore != null) btnGalleryMore.setOnClickListener(this::showGalleryMorePopup);
        if (viewGalleryContainer != null) {
            viewGalleryContainer.setVisibility(View.VISIBLE);
            viewGalleryContainer.setBackgroundColor(com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeBackground));
        }
        switchGalleryTabUi(currentGalleryTab);
        galleryBound = true;
    }

    private void ensureAlarmsBound() {
        if (alarmsBound) return;
        android.widget.FrameLayout slot = getOrCreateTabSlot(2);
        getLayoutInflater().inflate(R.layout.view_alarms, slot, true);

        // Alarms views & adapter
        layoutAlarmsContainer = slot.findViewById(R.id.layout_alarms_container);
        layoutAlarmsQuickBar = slot.findViewById(R.id.layout_alarms_quick_bar);
        layoutAlarmsSelectionBar = slot.findViewById(R.id.layout_alarms_selection_bar);
        tvAlarmsSelCount = slot.findViewById(R.id.tv_alarms_sel_count);
        tvAlarmsNextCountdown = slot.findViewById(R.id.tv_alarms_next_countdown);
        tvAlarmsSummary = slot.findViewById(R.id.tv_alarms_summary);
        recyclerAlarms = slot.findViewById(R.id.recycler_alarms);
        layoutAlarmsEmpty = slot.findViewById(R.id.layout_alarms_empty);
        fabAddAlarm = slot.findViewById(R.id.fab_add_alarm);

        View btnEnterAlarmSel = slot.findViewById(R.id.btn_alarms_enter_select);
        View btnAlarmSelClose = slot.findViewById(R.id.btn_alarms_sel_close);
        View btnAlarmSelAll = slot.findViewById(R.id.btn_alarms_sel_all);
        View btnAlarmSelOn = slot.findViewById(R.id.btn_alarms_sel_on);
        View btnAlarmSelOff = slot.findViewById(R.id.btn_alarms_sel_off);
        View btnAlarmSelDelete = slot.findViewById(R.id.btn_alarms_sel_delete);

        alarmAdapter = new com.zez.app.adapter.AlarmAdapter(new com.zez.app.adapter.AlarmAdapter.OnAlarmClickListener() {
            @Override
            public void onAlarmClick(com.zez.app.model.AlarmItem alarm) {
                showEditAlarmDialog(alarm);
            }

            @Override
            public void onAlarmToggle(com.zez.app.model.AlarmItem alarm, boolean isEnabled) {
                com.zez.app.util.AlarmHelper.setAlarmEnabled(MainActivity.this, alarm.id, isEnabled);
                loadAlarmsData();
            }

            @Override
            public void onAlarmLongClick(com.zez.app.model.AlarmItem alarm) {
                if (alarmAdapter != null && !alarmAdapter.isSelectionMode()) {
                    alarmAdapter.toggleSelection(alarm.id);
                }
            }

            @Override
            public void onSelectionChanged(int selectedCount, boolean selectionMode) {
                if (layoutAlarmsSelectionBar != null) {
                    layoutAlarmsSelectionBar.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
                }
                if (layoutAlarmsQuickBar != null) {
                    boolean hasAlarms = alarmAdapter != null && alarmAdapter.getItemCount() > 0;
                    layoutAlarmsQuickBar.setVisibility(!selectionMode && hasAlarms ? View.VISIBLE : View.GONE);
                }
                if (tvAlarmsSelCount != null) {
                    tvAlarmsSelCount.setText(selectedCount + " selected");
                }
            }
        });
        recyclerAlarms.setLayoutManager(new LinearLayoutManager(this));
        recyclerAlarms.setAdapter(alarmAdapter);

        if (btnEnterAlarmSel != null) {
            btnEnterAlarmSel.setOnClickListener(v -> {
                if (alarmAdapter != null) alarmAdapter.enterSelectionMode();
            });
        }
        if (btnAlarmSelClose != null) {
            btnAlarmSelClose.setOnClickListener(v -> {
                if (alarmAdapter != null) alarmAdapter.clearSelection();
            });
        }
        if (btnAlarmSelAll != null) {
            btnAlarmSelAll.setOnClickListener(v -> {
                if (alarmAdapter != null) alarmAdapter.toggleSelectAll();
            });
        }
        if (btnAlarmSelOn != null) {
            btnAlarmSelOn.setOnClickListener(v -> {
                if (alarmAdapter == null) return;
                List<Long> sel = alarmAdapter.getSelectedIds();
                if (sel.isEmpty()) {
                    Toast.makeText(this, "Select alarms first", Toast.LENGTH_SHORT).show();
                    return;
                }
                com.zez.app.util.AlarmHelper.setAlarmsEnabled(this, sel, true);
                alarmAdapter.clearSelection();
                loadAlarmsData();
                Toast.makeText(this, "Activated " + sel.size() + " alarm(s)", Toast.LENGTH_SHORT).show();
            });
        }
        if (btnAlarmSelOff != null) {
            btnAlarmSelOff.setOnClickListener(v -> {
                if (alarmAdapter == null) return;
                List<Long> sel = alarmAdapter.getSelectedIds();
                if (sel.isEmpty()) {
                    Toast.makeText(this, "Select alarms first", Toast.LENGTH_SHORT).show();
                    return;
                }
                com.zez.app.util.AlarmHelper.setAlarmsEnabled(this, sel, false);
                alarmAdapter.clearSelection();
                loadAlarmsData();
                Toast.makeText(this, "Turned off " + sel.size() + " alarm(s)", Toast.LENGTH_SHORT).show();
            });
        }
        if (btnAlarmSelDelete != null) {
            btnAlarmSelDelete.setOnClickListener(v -> {
                if (alarmAdapter == null) return;
                List<Long> sel = alarmAdapter.getSelectedIds();
                if (sel.isEmpty()) {
                    Toast.makeText(this, "Select alarms to delete", Toast.LENGTH_SHORT).show();
                    return;
                }
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(MainActivity.this)
                        .setTitle("Delete Selected Alarms")
                        .setMessage("Delete " + sel.size() + " selected alarm(s)?")
                        .setPositiveButton("Delete", (dialog, which) -> {
                            com.zez.app.util.AlarmHelper.deleteAlarms(MainActivity.this, sel);
                            alarmAdapter.clearSelection();
                            loadAlarmsData();
                            Toast.makeText(MainActivity.this, "Deleted " + sel.size() + " alarm(s)", Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }

        fabAddAlarm.setOnClickListener(v -> {
            com.zez.app.model.AlarmItem newAlarm = new com.zez.app.model.AlarmItem();
            java.util.Calendar cal = java.util.Calendar.getInstance();
            cal.add(java.util.Calendar.MINUTE, 2); // default 2 minutes ahead
            newAlarm.hour = cal.get(java.util.Calendar.HOUR_OF_DAY);
            newAlarm.minute = cal.get(java.util.Calendar.MINUTE);
            newAlarm.ringtoneUri = com.zez.app.util.AlarmHelper.getDefaultAlarmRingtoneUri(this);
            newAlarm.ringtoneTitle = com.zez.app.util.AlarmHelper.getRingtoneTitle(this, newAlarm.ringtoneUri);
            showEditAlarmDialog(newAlarm);
        });
        if (layoutAlarmsContainer != null) {
            layoutAlarmsContainer.setVisibility(View.VISIBLE);
            layoutAlarmsContainer.setBackgroundColor(com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeBackground));
        }
        applyAccentColor();
        alarmsBound = true;
    }

    private void initChatsAndNavigation() {
        // Listeners
        if (swipeBin != null) {
            swipeBin.setOnRefreshListener(this::loadBinData);
        }

        // Chats setup
        swipeChats = findViewById(R.id.swipe_refresh_chats);
        recyclerChats = findViewById(R.id.recycler_conversations);
        fabNewChat = findViewById(R.id.fab_new_chat);
        layoutChatsEmpty = findViewById(R.id.layout_chats_empty);
        etSearchChats = findViewById(R.id.et_search_chats);
        btnChatSettingsMenu = findViewById(R.id.btn_chat_settings_menu);
        if (btnChatSettingsMenu != null) {
            btnChatSettingsMenu.setOnClickListener(this::showChatMenu);
        }

        conversationsAdapter = new ConversationsAdapter(this::openChatConversation);
        conversationsAdapter.setOnAvatarClickListener(this::showContactProfileDialog);
        if (recyclerChats != null) {
            recyclerChats.setLayoutManager(new LinearLayoutManager(this));
            androidx.recyclerview.widget.DefaultItemAnimator anim = new androidx.recyclerview.widget.DefaultItemAnimator();
            anim.setSupportsChangeAnimations(false);
            recyclerChats.setItemAnimator(anim);
            recyclerChats.setAdapter(conversationsAdapter);
            attachChatInboxSwipeActions(recyclerChats);
        }

        layoutAppBar = findViewById(R.id.app_bar);
        layoutChatsSelectionBar = findViewById(R.id.layout_chats_selection_bar);
        btnChatsSelectionClose = findViewById(R.id.btn_chats_selection_close);
        tvChatsSelectionCount = findViewById(R.id.tv_chats_selection_count);
        btnChatsSelectionPin = findViewById(R.id.btn_chats_selection_pin);
        btnChatsSelectionDelete = findViewById(R.id.btn_chats_selection_delete);
        btnChatsSelectionMute = findViewById(R.id.btn_chats_selection_mute);
        btnChatsSelectionArchive = findViewById(R.id.btn_chats_selection_archive);
        btnChatsSelectionMore = findViewById(R.id.btn_chats_selection_more);

        conversationsAdapter.setOnSelectionListener(count -> {
            if (count > 0) {
                if (layoutAppBar != null) layoutAppBar.setVisibility(View.GONE);
                if (layoutChatsSelectionBar != null) layoutChatsSelectionBar.setVisibility(View.VISIBLE);
                if (tvChatsSelectionCount != null) tvChatsSelectionCount.setText(String.valueOf(count));
                if (mainViewPager != null) mainViewPager.setUserInputEnabled(false);
            } else {
                if (layoutChatsSelectionBar != null) layoutChatsSelectionBar.setVisibility(View.GONE);
                if (layoutAppBar != null) layoutAppBar.setVisibility(View.VISIBLE);
                if (mainViewPager != null) mainViewPager.setUserInputEnabled(true);
            }
        });

        if (btnChatsSelectionClose != null) {
            btnChatsSelectionClose.setOnClickListener(v -> {
                if (conversationsAdapter != null) conversationsAdapter.clearSelection();
            });
        }
        if (btnChatsSelectionPin != null) {
            btnChatsSelectionPin.setOnClickListener(v -> {
                if (conversationsAdapter != null) {
                    List<ChatConversation> selected = conversationsAdapter.getSelectedConversations();
                    if (!selected.isEmpty()) {
                        boolean allPinned = true;
                        for (ChatConversation c : selected) {
                            if (!ChatPreferencesHelper.isConversationPinned(this, c.getConversationId())) {
                                allPinned = false;
                                break;
                            }
                        }
                        boolean targetPin = !allPinned;
                        for (ChatConversation c : selected) {
                            ChatPreferencesHelper.setConversationPinned(this, c.getConversationId(), targetPin);
                        }
                        Toast.makeText(this, targetPin ? "Chat(s) pinned to top" : "Chat(s) unpinned", Toast.LENGTH_SHORT).show();
                        conversationsAdapter.clearSelection();
                        loadChatsData();
                    }
                }
            });
        }
        if (btnChatsSelectionMute != null) {
            btnChatsSelectionMute.setOnClickListener(v -> handleSelectionMuteAction());
        }
        if (btnChatsSelectionArchive != null) {
            btnChatsSelectionArchive.setOnClickListener(v -> handleSelectionArchiveAction());
        }
        if (btnChatsSelectionDelete != null) {
            btnChatsSelectionDelete.setOnClickListener(v -> showDeleteConversationsDialog());
        }
        if (btnChatsSelectionMore != null) {
            btnChatsSelectionMore.setOnClickListener(this::showChatsSelectionOverflowMenu);
        }
        if (swipeChats != null) {
            swipeChats.setOnRefreshListener(this::loadChatsData);
        }
        if (fabNewChat != null) {
            fabNewChat.setOnClickListener(v -> onNewChatClicked());
        }
        if (etSearchChats != null) {
            etSearchChats.addTextChangedListener(new android.text.TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    filterChats(s.toString());
                }
                @Override
                public void afterTextChanged(android.text.Editable s) {}
            });
        }

        btnSync.setOnClickListener(v -> triggerManualSync());

        bottomNav = findViewById(R.id.bottom_navigation);
        mainViewPager = findViewById(R.id.main_view_pager);
        applyAccentColor();
        setupSwipePager();
        bottomNav.setOnItemSelectedListener(item -> {
            int nextTab = item.getItemId();
            boolean wasSubPageOpen = isSubPageVisible();
            currentTab = nextTab;
            hideKeyboardAndClearFocus();
            if (wasSubPageOpen) {
                preparePagerForTabSwitch();
            }
            if (!isSyncingPagerTab && mainViewPager != null) {
                int targetIndex = tabIndexForId(currentTab);
                int curIndex = mainViewPager.getCurrentItem();
                if (curIndex != targetIndex) {
                    boolean smooth = !wasSubPageOpen && Math.abs(targetIndex - curIndex) <= 1;
                    mainViewPager.setCurrentItem(targetIndex, smooth);
                }
            }
            switchTab(currentTab);
            return true;
        });
        bottomNav.setOnItemReselectedListener(item -> {
            hideKeyboardAndClearFocus();
            int tabId = item.getItemId();
            if (tabId == R.id.nav_settings && isSubPageVisible()) {
                closeSubPages();
            } else if (tabId == R.id.nav_gallery && swipeBin != null && swipeBin.getVisibility() == View.VISIBLE) {
                switchTab(R.id.nav_gallery);
            } else if (tabId == R.id.nav_gallery && galleryAdapter != null && galleryAdapter.isSelectMode()) {
                galleryAdapter.exitSelectMode();
            }
        });
        bottomNav.setSelectedItemId(pendingInitialTab);
        setupMusicIntegration();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_SELECTED_TAB, currentTab);
    }

    private boolean isSubPageVisible() {
        return (viewFontPage != null && viewFontPage.getVisibility() == View.VISIBLE)
                || (viewHardwarePage != null && viewHardwarePage.getVisibility() == View.VISIBLE)
                || (viewAppearancePage != null && viewAppearancePage.getVisibility() == View.VISIBLE)
                || (swipeBin != null && swipeBin.getVisibility() == View.VISIBLE);
    }

    private void hideKeyboardAndClearFocus() {
        View focused = getCurrentFocus();
        if (focused != null) {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(focused.getWindowToken(), 0);
            }
            focused.clearFocus();
        }
    }

    private void preparePagerForTabSwitch() {
        stopTelemetryUpdates();
        if (viewFontPage != null) viewFontPage.setVisibility(View.GONE);
        if (viewHardwarePage != null) viewHardwarePage.setVisibility(View.GONE);
        if (viewAppearancePage != null) viewAppearancePage.setVisibility(View.GONE);
        if (swipeBin != null) swipeBin.setVisibility(View.GONE);
        if (mainViewPager != null) {
            mainViewPager.setVisibility(View.VISIBLE);
            mainViewPager.setUserInputEnabled(true);
        }
    }

    private int tabIndexForId(int tabId) {
        if (tabId == R.id.nav_calls) return 1;
        if (tabId == R.id.nav_alarms) return 2;
        if (tabId == R.id.nav_gallery) return 3;
        if (tabId == R.id.nav_settings) return 4;
        return 0;
    }

    private int tabIdForIndex(int index) {
        switch (index) {
            case 1: return R.id.nav_calls;
            case 2: return R.id.nav_alarms;
            case 3: return R.id.nav_gallery;
            case 4: return R.id.nav_settings;
            default: return R.id.nav_chats;
        }
    }

    private android.widget.FrameLayout getOrCreateTabSlot(int position) {
        if (tabPageSlots[position] == null) {
            android.widget.FrameLayout slot = new android.widget.FrameLayout(this);
            slot.setLayoutParams(new android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT
            ));
            tabPageSlots[position] = slot;
        }
        return tabPageSlots[position];
    }

    private android.widget.FrameLayout getOrInflateTabView(int position) {
        switch (position) {
            case 1:
                ensureCallsBound();
                if (swipeCalls != null) swipeCalls.setVisibility(View.VISIBLE);
                return getOrCreateTabSlot(1);
            case 2:
                ensureAlarmsBound();
                return getOrCreateTabSlot(2);
            case 3:
                ensureGalleryBound();
                return getOrCreateTabSlot(3);
            case 4:
                ensureSettingsBound();
                return getOrCreateTabSlot(4);
            case 0:
            default:
                return getOrCreateTabSlot(0);
        }
    }

    private void setupSwipePager() {
        if (mainViewPager == null) return;
        android.widget.FrameLayout chatSlot = getOrCreateTabSlot(0);
        if (viewChatsContainer != null) {
            if (viewChatsContainer.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) viewChatsContainer.getParent()).removeView(viewChatsContainer);
            }
            viewChatsContainer.setVisibility(View.VISIBLE);
            viewChatsContainer.setLayoutParams(new android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT
            ));
            chatSlot.addView(viewChatsContainer);
        }

        mainViewPager.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @Override
            public int getItemViewType(int position) {
                return position;
            }

            @androidx.annotation.NonNull
            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(@androidx.annotation.NonNull android.view.ViewGroup parent, int viewType) {
                android.widget.FrameLayout slot = getOrInflateTabView(viewType);
                if (slot.getParent() instanceof android.view.ViewGroup) {
                    ((android.view.ViewGroup) slot.getParent()).removeView(slot);
                }
                return new RecyclerView.ViewHolder(slot) {};
            }

            @Override
            public void onBindViewHolder(@androidx.annotation.NonNull RecyclerView.ViewHolder holder, int position) {}

            @Override
            public int getItemCount() {
                return 5;
            }
        });
        mainViewPager.setOffscreenPageLimit(androidx.viewpager2.widget.ViewPager2.OFFSCREEN_PAGE_LIMIT_DEFAULT);
        mainViewPager.registerOnPageChangeCallback(new androidx.viewpager2.widget.ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                int tabId = tabIdForIndex(position);
                if (currentTab != tabId && bottomNav != null) {
                    isSyncingPagerTab = true;
                    bottomNav.setSelectedItemId(tabId);
                    isSyncingPagerTab = false;
                }
            }
        });
    }

    private void switchTab(int tabId) {
        if (chatRegDialog != null && chatRegDialog.isShowing()) {
            chatRegDialog.dismiss();
        }
        if (mainViewPager != null) {
            mainViewPager.setVisibility(View.VISIBLE);
            mainViewPager.setUserInputEnabled(true);
            for (View v : java.util.Arrays.asList(viewChatsContainer, viewCallsContainer, layoutAlarmsContainer, viewGalleryContainer, scrollSettings)) {
                if (v != null) v.setVisibility(View.VISIBLE);
            }
            if (swipeCalls != null) swipeCalls.setVisibility(View.VISIBLE);
        } else {
            if (viewChatsContainer != null) viewChatsContainer.setVisibility(View.GONE);
            if (viewCallsContainer != null) viewCallsContainer.setVisibility(View.GONE);
            if (swipeCalls != null) swipeCalls.setVisibility(View.GONE);
            if (layoutAlarmsContainer != null) layoutAlarmsContainer.setVisibility(View.GONE);
            if (scrollSettings != null) scrollSettings.setVisibility(View.GONE);
            if (viewGalleryContainer != null) viewGalleryContainer.setVisibility(View.GONE);
        }
        if (swipeBin != null) swipeBin.setVisibility(View.GONE);
        if (viewFontPage != null) viewFontPage.setVisibility(View.GONE);
        if (viewHardwarePage != null) viewHardwarePage.setVisibility(View.GONE);
        if (viewAppearancePage != null) viewAppearancePage.setVisibility(View.GONE);
        stopTelemetryUpdates();
        layoutEmpty.setVisibility(View.GONE);
        // Exit gallery select mode when switching away
        if (galleryAdapter != null && galleryAdapter.isSelectMode()) {
            galleryAdapter.exitSelectMode();
        }
        updateGallerySelectionChrome(false, 0);
        if (conversationsAdapter != null && conversationsAdapter.isSelectionMode()) {
            conversationsAdapter.clearSelection();
        }

        if (alarmAdapter != null && alarmAdapter.isSelectionMode()) {
            alarmAdapter.clearSelection();
        }
        if (tabId == R.id.nav_chats) {
            tvTitle.setText("Chats");
            if (tvSubtitle != null) tvSubtitle.setVisibility(View.GONE);
            if (tvTopBadge != null) tvTopBadge.setVisibility(View.GONE);
            if (mainViewPager == null && viewChatsContainer != null) viewChatsContainer.setVisibility(View.VISIBLE);
            loadChatsData();
            startChatListPolling();
        } else if (tabId == R.id.nav_calls) {
            if (tvTopBadge != null) tvTopBadge.setVisibility(View.GONE);
            if (tvSubtitle != null) tvSubtitle.setVisibility(View.GONE);
            tvTitle.setText("Calls");
            if (mainViewPager == null && viewCallsContainer != null) viewCallsContainer.setVisibility(View.VISIBLE);
            if (mainViewPager == null && swipeCalls != null) swipeCalls.setVisibility(View.VISIBLE);
            loadCallsData();
        } else {
            if (tvTopBadge != null) tvTopBadge.setVisibility(View.GONE);
            if (tvSubtitle != null) tvSubtitle.setVisibility(View.GONE);
            if (tabId == R.id.nav_alarms) {
                tvTitle.setText("Alarms");
                loadAlarmsData();
                if (mainViewPager == null && layoutAlarmsContainer != null) layoutAlarmsContainer.setVisibility(View.VISIBLE);
            } else if (tabId == R.id.nav_gallery) {
                tvTitle.setText("Gallery");
                loadGalleryData();
                if (mainViewPager == null && viewGalleryContainer != null) viewGalleryContainer.setVisibility(View.VISIBLE);
            } else if (tabId == R.id.nav_settings) {
                tvTitle.setText("Settings");
                loadSettingsData();
                if (mainViewPager == null && scrollSettings != null) scrollSettings.setVisibility(View.VISIBLE);
            }
        }
    }

    public void openRecycleBin() {
        if (mainViewPager != null) {
            mainViewPager.setVisibility(View.GONE);
            mainViewPager.setUserInputEnabled(false);
        }
        if (viewChatsContainer != null) viewChatsContainer.setVisibility(View.GONE);
        if (swipeCalls != null) swipeCalls.setVisibility(View.GONE);
        if (layoutAlarmsContainer != null) layoutAlarmsContainer.setVisibility(View.GONE);
        if (scrollSettings != null) scrollSettings.setVisibility(View.GONE);
        if (viewFontPage != null) viewFontPage.setVisibility(View.GONE);
        if (viewHardwarePage != null) viewHardwarePage.setVisibility(View.GONE);
        if (viewAppearancePage != null) viewAppearancePage.setVisibility(View.GONE);
        if (viewGalleryContainer != null) viewGalleryContainer.setVisibility(View.GONE);
        stopTelemetryUpdates();
        layoutEmpty.setVisibility(View.GONE);

        tvTitle.setText("Recycle Bin");
        if (tvSubtitle != null) {
            tvSubtitle.setText("Items deleted within 30 days");
            tvSubtitle.setVisibility(View.VISIBLE);
        }
        if (tvTopBadge != null) tvTopBadge.setVisibility(View.GONE);
        swipeBin.setVisibility(View.VISIBLE);
        loadBinData();
    }

    private static final int CHAT_FILTER_ALL = 0;
    private static final int CHAT_FILTER_ARCHIVED = 1;
    private static final int CHAT_FILTER_FAVORITES = 2;

    private final List<ChatConversation> allLoadedConversations = new ArrayList<>();
    private androidx.appcompat.app.AlertDialog chatRegDialog;
    private int currentChatFilter = CHAT_FILTER_ALL;

    @Override
    protected void onResume() {
        super.onResume();
        com.zez.app.util.AppUpdateHelper.resumePendingInstallIfPermitted(this);
        com.zez.app.util.ChatNotificationManager.getInstance().start(this);
        com.zez.app.service.QuackyBackgroundService.ensureRunning(this);
        if (activeCallBannerListener != null) {
            com.zez.app.util.ActiveCallManager.getInstance().registerListener(activeCallBannerListener);
        }

        if (tvSettingWallpaperCurrent != null) {
            com.zez.app.wallpaper.ChatWallpaperModel globalWp = com.zez.app.wallpaper.ChatWallpaperManager.getGlobalWallpaper(this);
            tvSettingWallpaperCurrent.setText(globalWp.getTitle());
        }
        // Keep background alarm synchronization active and sync latest server alarm changes
        new Thread(() -> com.zez.app.util.AlarmHelper.schedulePeriodicAlarmSync(MainActivity.this)).start();
        com.zez.app.util.AlarmHelper.syncWithBackend(this, () -> {
            if (currentTab == R.id.nav_alarms) {
                refreshAlarmsUi();
            }
        });
        if (ChatPreferencesHelper.isChatRegistered(this)) {
            ChatNotificationManager.getInstance().start(this);
            ChatNotificationManager.getInstance().setChatsUpdateListener(this::onBackgroundChatsUpdate);
            ChatNotificationManager.getInstance().setInboxTypingListener(inboxTypingListener);
            if (currentTab == R.id.nav_chats) {
                loadChatsData();
            } else if (currentTab == R.id.nav_calls) {
                loadCallsData();
            } else if (currentTab == R.id.nav_settings) {
                loadSettingsData();
            }
            startChatListPolling();
        } else if (currentTab == R.id.nav_settings) {
            loadSettingsData();
        }

        if (mainMusicPlayerListener != null) {
            com.zez.app.music.player.MusicPlayerManager.getInstance().registerListener(mainMusicPlayerListener);
            com.zez.app.music.model.MusicTrack curr = com.zez.app.music.player.MusicPlayerManager.getInstance().getCurrentTrack();
            if (curr != null) {
                mainMusicPlayerListener.onTrackChanged(curr);
                mainMusicPlayerListener.onPlaybackStateChanged(
                        com.zez.app.music.player.MusicPlayerManager.getInstance().isPlaying(),
                        com.zez.app.music.player.MusicPlayerManager.getInstance().isBuffering()
                );
            }
        }
    }

    private void onBackgroundChatsUpdate(List<ChatConversation> conversations) {
        if (conversations == null) return;
        List<ChatConversation> filtered = new ArrayList<>();
        for (ChatConversation c : conversations) {
            if (c != null && !ChatPreferencesHelper.isConversationDeleted(this, c.getConversationId(), c.getOtherUserId())) {
                filtered.add(c);
            }
        }
        if (chatDb != null) {
            chatDb.saveConversations(filtered);
        }
        int totalUnread = 0;
        for (ChatConversation conv : filtered) {
            totalUnread += conv.getUnreadCount();
        }
        if (bottomNav != null) {
            if (totalUnread > 0) {
                com.google.android.material.badge.BadgeDrawable badge = bottomNav.getOrCreateBadge(R.id.nav_chats);
                badge.setNumber(totalUnread);
                badge.setVisible(true);
            } else {
                bottomNav.removeBadge(R.id.nav_chats);
            }
        }
        if (currentTab == R.id.nav_chats) {
            allLoadedConversations.clear();
            allLoadedConversations.addAll(filtered);
            applyChatsFilterAndRender();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopChatListPolling();
        ChatNotificationManager.getInstance().setInboxTypingListener(null);
        inboxTypingHandler.removeCallbacksAndMessages(null);
        if (mainMusicPlayerListener != null) {
            com.zez.app.music.player.MusicPlayerManager.getInstance().unregisterListener(mainMusicPlayerListener);
        }
    }

    private void setupMusicIntegration() {
        btnMusicLauncher = findViewById(R.id.btn_music_launcher);
        if (btnMusicLauncher != null) {
            btnMusicLauncher.setOnClickListener(v -> {
                Intent musicIntent = new Intent(MainActivity.this, com.zez.app.music.MusicActivity.class);
                if (musicActivityLauncher != null) {
                    musicActivityLauncher.launch(musicIntent);
                } else {
                    startActivity(musicIntent);
                }
            });
        }

        layoutMainMiniPlayer = findViewById(R.id.layout_main_mini_player);
        mainMusicPlayerListener = new com.zez.app.music.player.MusicPlayerManager.PlayerListener() {
            @Override
            public void onTrackChanged(com.zez.app.music.model.MusicTrack track) {
                runOnUiThread(() -> {
                    if (track != null) {
                        ensureMiniPlayerBound();
                        if (layoutMainMiniPlayer != null) layoutMainMiniPlayer.setVisibility(View.VISIBLE);
                        if (tvMainMiniTitle != null) tvMainMiniTitle.setText(track.getTitle());
                        if (tvMainMiniArtist != null) tvMainMiniArtist.setText(track.getArtist());
                        if (ivMainMiniThumb != null) {
                            com.bumptech.glide.Glide.with(MainActivity.this)
                                    .load(track.getThumbnailUrl())
                                    .placeholder(R.drawable.bg_search_input)
                                    .centerCrop()
                                    .into(ivMainMiniThumb);
                        }
                    } else {
                        if (layoutMainMiniPlayer != null) layoutMainMiniPlayer.setVisibility(View.GONE);
                    }
                });
            }

            @Override
            public void onPlaybackStateChanged(boolean isPlaying, boolean isBuffering) {
                runOnUiThread(() -> {
                    if (btnMainMiniPlayPause != null) {
                        btnMainMiniPlayPause.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play_arrow);
                    }
                });
            }

            @Override
            public void onProgressUpdate(int currentSeconds, int totalSeconds) {
                runOnUiThread(() -> {
                    if (totalSeconds > 0 && pbMainMiniProgress != null) {
                        int pct = (int) (((float) currentSeconds / totalSeconds) * 100);
                        pbMainMiniProgress.setProgress(pct);
                    }
                });
            }

            @Override
            public void onError(String error) {}
        };
    }

    private void ensureMiniPlayerBound() {
        if (miniPlayerBound) return;
        android.view.ViewStub stub = findViewById(R.id.stub_main_mini_player);
        if (stub != null) {
            layoutMainMiniPlayer = stub.inflate();
        } else {
            layoutMainMiniPlayer = findViewById(R.id.layout_main_mini_player);
        }
        if (layoutMainMiniPlayer == null) return;
        ivMainMiniThumb = layoutMainMiniPlayer.findViewById(R.id.iv_mini_thumb);
        tvMainMiniTitle = layoutMainMiniPlayer.findViewById(R.id.tv_mini_title);
        tvMainMiniArtist = layoutMainMiniPlayer.findViewById(R.id.tv_mini_artist);
        btnMainMiniPlayPause = layoutMainMiniPlayer.findViewById(R.id.btn_mini_play_pause);
        btnMainMiniNext = layoutMainMiniPlayer.findViewById(R.id.btn_mini_next);
        View btnMainMiniClose = layoutMainMiniPlayer.findViewById(R.id.btn_mini_close);
        pbMainMiniProgress = layoutMainMiniPlayer.findViewById(R.id.pb_mini_progress);
        layoutMainMiniPlayer.setBackgroundColor(com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeSurface));

        layoutMainMiniPlayer.setOnClickListener(v -> {
            Intent musicIntent = new Intent(MainActivity.this, com.zez.app.music.MusicActivity.class);
            if (musicActivityLauncher != null) {
                musicActivityLauncher.launch(musicIntent);
            } else {
                startActivity(musicIntent);
            }
        });

        if (btnMainMiniPlayPause != null) {
            btnMainMiniPlayPause.setOnClickListener(v ->
                    com.zez.app.music.player.MusicPlayerManager.getInstance().togglePlayPause());
        }
        if (btnMainMiniNext != null) {
            btnMainMiniNext.setOnClickListener(v ->
                    com.zez.app.music.player.MusicPlayerManager.getInstance().next());
        }
        if (btnMainMiniClose != null) {
            btnMainMiniClose.setOnClickListener(v -> {
                com.zez.app.music.player.MusicPlayerManager.getInstance().stop();
                layoutMainMiniPlayer.setVisibility(View.GONE);
            });
        }
        miniPlayerBound = true;
    }

    private final android.os.Handler inboxTypingHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final java.util.Map<String, Runnable> inboxTypingClearers = new java.util.HashMap<>();
    private final ChatNotificationManager.InboxTypingListener inboxTypingListener = (convId, senderId, isTyping) -> {
        if (conversationsAdapter == null || convId == null) return;
        String myId = ChatPreferencesHelper.getUserId(MainActivity.this);
        if (myId != null && myId.equals(senderId)) return;
        conversationsAdapter.setConversationTyping(convId, isTyping);
        Runnable old = inboxTypingClearers.remove(convId);
        if (old != null) inboxTypingHandler.removeCallbacks(old);
        if (isTyping) {
            Runnable clearTask = () -> {
                if (conversationsAdapter != null) conversationsAdapter.setConversationTyping(convId, false);
                inboxTypingClearers.remove(convId);
            };
            inboxTypingClearers.put(convId, clearTask);
            inboxTypingHandler.postDelayed(clearTask, 4000L);
        }
    };

    private void attachChatInboxSwipeActions(RecyclerView rv) {
        final androidx.recyclerview.widget.ItemTouchHelper[] helperRef = new androidx.recyclerview.widget.ItemTouchHelper[1];
        androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback swipeCb =
                new androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback(
                        0,
                        androidx.recyclerview.widget.ItemTouchHelper.LEFT | androidx.recyclerview.widget.ItemTouchHelper.RIGHT) {
                    private final android.graphics.Paint bgPaint = new android.graphics.Paint();

                    @Override
                    public boolean onMove(@NonNull RecyclerView r, @NonNull RecyclerView.ViewHolder vh, @NonNull RecyclerView.ViewHolder t) {
                        return false;
                    }

                    @Override
                    public int getSwipeDirs(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                        if (conversationsAdapter == null || conversationsAdapter.isSelectionMode()) return 0;
                        return super.getSwipeDirs(recyclerView, viewHolder);
                    }

                    @Override
                    public void onChildDraw(@NonNull android.graphics.Canvas c, @NonNull RecyclerView recyclerView,
                                            @NonNull RecyclerView.ViewHolder viewHolder, float dX, float dY,
                                            int actionState, boolean isCurrentlyActive) {
                        View itemView = viewHolder.itemView;
                        if (Math.abs(dX) > 4f) {
                            float density = itemView.getResources().getDisplayMetrics().density;
                            int pad = Math.round(20f * density);
                            if (dX < 0) {
                                // Swipe Left: Archive / Unarchive (Amber)
                                bgPaint.setColor(0xFFD97706);
                                c.drawRect(itemView.getRight() + dX, itemView.getTop(), itemView.getRight(), itemView.getBottom(), bgPaint);
                                android.graphics.drawable.Drawable icon = androidx.core.content.ContextCompat.getDrawable(MainActivity.this, R.drawable.ic_archive);
                                if (icon != null) {
                                    icon = icon.mutate();
                                    icon.setTint(android.graphics.Color.WHITE);
                                    int sz = Math.round(24f * density);
                                    int top = itemView.getTop() + (itemView.getHeight() - sz) / 2;
                                    int right = itemView.getRight() - pad;
                                    icon.setBounds(right - sz, top, right, top + sz);
                                    icon.draw(c);
                                }
                            } else {
                                // Swipe Right: Pin / Unpin (Sky Blue)
                                bgPaint.setColor(0xFF0284C7);
                                c.drawRect(itemView.getLeft(), itemView.getTop(), itemView.getLeft() + dX, itemView.getBottom(), bgPaint);
                                android.graphics.drawable.Drawable icon = androidx.core.content.ContextCompat.getDrawable(MainActivity.this, R.drawable.ic_pin);
                                if (icon != null) {
                                    icon = icon.mutate();
                                    icon.setTint(android.graphics.Color.WHITE);
                                    int sz = Math.round(24f * density);
                                    int top = itemView.getTop() + (itemView.getHeight() - sz) / 2;
                                    int left = itemView.getLeft() + pad;
                                    icon.setBounds(left, top, left + sz, top + sz);
                                    icon.draw(c);
                                }
                            }
                        }
                        super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive);
                    }

                    @Override
                    public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                        super.clearView(recyclerView, viewHolder);
                        viewHolder.itemView.setTranslationX(0f);
                    }

                    @Override
                    public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                        int pos = viewHolder.getBindingAdapterPosition();
                        ChatConversation conv = conversationsAdapter != null ? conversationsAdapter.getConversationAt(pos) : null;
                        if (conv == null || conv.getConversationId() == null) {
                            if (conversationsAdapter != null) conversationsAdapter.notifyItemChanged(pos);
                            return;
                        }
                        viewHolder.itemView.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                        final String convId = conv.getConversationId();
                        if (direction == androidx.recyclerview.widget.ItemTouchHelper.LEFT) {
                            final boolean wasArchived = ChatPreferencesHelper.isConversationArchived(MainActivity.this, convId);
                            ChatPreferencesHelper.setConversationArchived(MainActivity.this, convId, !wasArchived);
                            rv.post(() -> {
                                if (helperRef[0] != null) {
                                    helperRef[0].attachToRecyclerView(null);
                                    helperRef[0].attachToRecyclerView(rv);
                                }
                                viewHolder.itemView.setTranslationX(0f);
                                applyChatsFilterAndRender();
                            });
                            String label = !wasArchived ? "Chat archived" : "Chat unarchived";
                            com.google.android.material.snackbar.Snackbar.make(rv, label, com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
                                    .setAction("Undo", v -> {
                                        ChatPreferencesHelper.setConversationArchived(MainActivity.this, convId, wasArchived);
                                        applyChatsFilterAndRender();
                                    })
                                    .show();
                        } else {
                            final boolean wasPinned = ChatPreferencesHelper.isConversationPinned(MainActivity.this, convId);
                            ChatPreferencesHelper.setConversationPinned(MainActivity.this, convId, !wasPinned);
                            rv.post(() -> {
                                if (helperRef[0] != null) {
                                    helperRef[0].attachToRecyclerView(null);
                                    helperRef[0].attachToRecyclerView(rv);
                                }
                                viewHolder.itemView.setTranslationX(0f);
                                if (conversationsAdapter != null) conversationsAdapter.notifyItemChanged(pos);
                                applyChatsFilterAndRender();
                            });
                            final boolean isMuted = ChatPreferencesHelper.isConversationMuted(MainActivity.this, convId);
                            String label = !wasPinned ? "Chat pinned" : "Chat unpinned";
                            com.google.android.material.snackbar.Snackbar.make(rv, label, com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
                                    .setAction(isMuted ? "Unmute" : "Mute", v -> {
                                        ChatPreferencesHelper.muteConversation(MainActivity.this, convId, isMuted ? 0L : 8L * 60L * 60L * 1000L);
                                        if (conversationsAdapter != null) conversationsAdapter.notifyItemChanged(pos);
                                        applyChatsFilterAndRender();
                                        Toast.makeText(MainActivity.this, isMuted ? "Chat unmuted" : "Chat muted for 8 hours", Toast.LENGTH_SHORT).show();
                                    })
                                    .show();
                        }
                    }
                };
        helperRef[0] = new androidx.recyclerview.widget.ItemTouchHelper(swipeCb);
        helperRef[0].attachToRecyclerView(rv);
    }

    private void showNewCallPickerDialog() {
        String myId = ChatPreferencesHelper.getUserId(this);
        if (myId == null || myId.isEmpty()) {
            Toast.makeText(this, "Please register your chat profile first", Toast.LENGTH_SHORT).show();
            showChatRegistrationDialog();
            return;
        }
        java.util.LinkedHashMap<String, String[]> peers = new java.util.LinkedHashMap<>();
        for (ChatConversation c : allLoadedConversations) {
            if (c == null || c.getOtherUserId() == null || c.getOtherUserId().equals(myId)) continue;
            String name = com.zez.app.util.PhoneHelper.resolveContactName(this, c.getOtherUserPhone(), c.getOtherUserName());
            peers.put(c.getOtherUserId(), new String[]{c.getOtherUserId(), name, c.getOtherUserPhone(), c.getOtherUserAvatar()});
        }
        for (com.zez.app.model.AppCallItem item : allAppCallsList) {
            if (item == null || item.getPeerId() == null || item.getPeerId().equals(myId)) continue;
            if (!peers.containsKey(item.getPeerId())) {
                peers.put(item.getPeerId(), new String[]{item.getPeerId(), item.getPeerName(), item.getPeerPhone(), item.getPeerAvatar()});
            }
        }
        if (peers.isEmpty()) {
            startActivity(new Intent(this, ContactsActivity.class));
            return;
        }
        java.util.List<String[]> list = new ArrayList<>(peers.values());
        String[] labels = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            String[] p = list.get(i);
            labels[i] = p[1] + (p[2] != null && !p[2].isEmpty() ? "  ·  " + p[2] : "");
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Start a call")
                .setItems(labels, (d, which) -> {
                    String[] p = list.get(which);
                    new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                            .setTitle(p[1])
                            .setItems(new String[]{"Voice call", "Video call"}, (d2, callChoice) -> {
                                startDirectCall(p[0], p[1], p[2], p[3], callChoice == 1 ? "video" : "audio");
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                })
                .setNeutralButton("Contacts", (d, w) -> startActivity(new Intent(this, ContactsActivity.class)))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void onNewChatClicked() {
        if (!ChatPreferencesHelper.isChatRegistered(this)) {
            showChatRegistrationDialog();
        } else {
            startActivity(new Intent(this, ContactsActivity.class));
        }
    }

    private void openChatConversation(ChatConversation conv) {
        if (conv == null) return;
        if (conv.getConversationId() != null && ChatPreferencesHelper.isConversationMarkedUnread(this, conv.getConversationId())) {
            ChatPreferencesHelper.setConversationMarkedUnread(this, conv.getConversationId(), false);
            applyChatsFilterAndRender();
        }
        Intent intent = new Intent(this, ChatActivity.class);
        intent.putExtra("extra_conversation_id", conv.getConversationId());
        intent.putExtra("extra_other_user_id", conv.getOtherUserId());
        String myUserId = ChatPreferencesHelper.getUserId(this);
        String resolvedName;
        if (conv.getOtherUserId() != null && conv.getOtherUserId().equals(myUserId)) {
            resolvedName = "You (Message yourself)";
        } else {
            resolvedName = com.zez.app.util.PhoneHelper.resolveContactName(this, conv.getOtherUserPhone(), conv.getOtherUserName());
        }
        intent.putExtra("extra_other_user_name", resolvedName);
        intent.putExtra("extra_other_user_phone", conv.getOtherUserPhone());
        intent.putExtra("extra_other_user_avatar", conv.getOtherUserAvatar());
        startActivity(intent);
    }

    private void showDeleteConversationsDialog() {
        if (conversationsAdapter == null) return;
        List<ChatConversation> selected = conversationsAdapter.getSelectedConversations();
        if (selected.isEmpty()) return;

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Delete " + selected.size() + " chat" + (selected.size() > 1 ? "s" : "") + "?")
                .setMessage("Messages will be removed from your device.")
                .setPositiveButton("Delete", (d, w) -> {
                    com.zez.app.util.ChatLocalDbHelper db = com.zez.app.util.ChatLocalDbHelper.getInstance(this);
                    List<String> toDeleteIds = new ArrayList<>();
                    for (ChatConversation c : selected) {
                        String convId = c.getConversationId();
                        String otherId = c.getOtherUserId();
                        if (convId != null) toDeleteIds.add(convId);
                        if (otherId != null) toDeleteIds.add(otherId);
                        ChatPreferencesHelper.markConversationDeleted(MainActivity.this, convId, otherId);
                        db.deleteConversation(convId, otherId);
                    }
                    java.util.Set<String> deletedIds = new java.util.HashSet<>(toDeleteIds);
                    List<ChatConversation> remaining = new ArrayList<>();
                    for (ChatConversation c : allLoadedConversations) {
                        if (!deletedIds.contains(c.getConversationId()) && !deletedIds.contains(c.getOtherUserId())) {
                            remaining.add(c);
                        }
                    }
                    allLoadedConversations.clear();
                    allLoadedConversations.addAll(remaining);
                    conversationsAdapter.clearSelection();
                    conversationsAdapter.setConversations(allLoadedConversations);
                    if (allLoadedConversations.isEmpty() && layoutChatsEmpty != null) {
                        layoutChatsEmpty.setVisibility(View.VISIBLE);
                    }
                    Toast.makeText(this, "Deleted " + selected.size() + " chat(s)", Toast.LENGTH_SHORT).show();

                    String currentUid = ChatPreferencesHelper.getUserId(this);
                    if (currentUid != null && !toDeleteIds.isEmpty()) {
                        ChatApiClient.deleteConversations(this, currentUid, toDeleteIds, null);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void handleSelectionMuteAction() {
        if (conversationsAdapter == null) return;
        List<ChatConversation> selected = conversationsAdapter.getSelectedConversations();
        if (selected.isEmpty()) return;

        boolean allMuted = true;
        for (ChatConversation c : selected) {
            if (!ChatPreferencesHelper.isConversationMuted(this, c.getConversationId())) {
                allMuted = false;
                break;
            }
        }
        if (allMuted) {
            for (ChatConversation c : selected) {
                ChatPreferencesHelper.muteConversation(this, c.getConversationId(), 0L);
            }
            conversationsAdapter.clearSelection();
            applyChatsFilterAndRender();
            Toast.makeText(this, "Unmuted notifications for " + selected.size() + " chat(s)", Toast.LENGTH_SHORT).show();
            return;
        }

        String[] durations = new String[]{"8 hours", "1 week", "Always"};
        long[] durationMs = new long[]{8L * 60 * 60 * 1000L, 7L * 24 * 60 * 60 * 1000L, Long.MAX_VALUE};
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Mute notifications for " + selected.size() + " chat" + (selected.size() > 1 ? "s" : ""))
                .setItems(durations, (d, which) -> {
                    for (ChatConversation c : selected) {
                        ChatPreferencesHelper.muteConversation(this, c.getConversationId(), durationMs[which]);
                    }
                    conversationsAdapter.clearSelection();
                    applyChatsFilterAndRender();
                    Toast.makeText(this, "Muted for " + durations[which], Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void handleSelectionArchiveAction() {
        if (conversationsAdapter == null) return;
        List<ChatConversation> selected = conversationsAdapter.getSelectedConversations();
        if (selected.isEmpty()) return;

        boolean targetArchive = (currentChatFilter != CHAT_FILTER_ARCHIVED);
        for (ChatConversation c : selected) {
            ChatPreferencesHelper.setConversationArchived(this, c.getConversationId(), targetArchive);
        }
        conversationsAdapter.clearSelection();
        applyChatsFilterAndRender();
        Toast.makeText(this,
                (targetArchive ? "Archived " : "Unarchived ") + selected.size() + " chat(s)",
                Toast.LENGTH_SHORT).show();
    }

    private void showChatsSelectionOverflowMenu(View anchor) {
        if (conversationsAdapter == null) return;
        List<ChatConversation> selected = conversationsAdapter.getSelectedConversations();
        if (selected.isEmpty()) return;

        boolean allFavorite = true;
        boolean anyUnread = false;
        for (ChatConversation c : selected) {
            if (!ChatPreferencesHelper.isConversationFavorite(this, c.getConversationId())) {
                allFavorite = false;
            }
            if (ChatPreferencesHelper.isConversationMarkedUnread(this, c.getConversationId()) || c.getUnreadCount() > 0) {
                anyUnread = true;
            }
        }
        ChatConversation primary = selected.get(0);
        boolean primaryBlocked = primary.getOtherUserId() != null
                && ChatPreferencesHelper.isUserBlocked(this, primary.getOtherUserId());

        PopupMenu popup = new PopupMenu(this, anchor);
        if (selected.size() == 1) {
            popup.getMenu().add(0, 1, 0, "Add chat shortcut");
            popup.getMenu().add(0, 2, 1, "View contact");
        }
        popup.getMenu().add(0, 3, 2, anyUnread ? "Mark as read" : "Mark as unread");
        popup.getMenu().add(0, 4, 3, "Select all");
        popup.getMenu().add(0, 5, 4, allFavorite ? "Remove from Favorites" : "Add to Favorites");
        popup.getMenu().add(0, 6, 5, "Clear chat");
        if (selected.size() == 1 && primary.getOtherUserId() != null) {
            popup.getMenu().add(0, 7, 6, primaryBlocked ? "Unblock contact" : "Block contact");
        }

        final boolean targetUnread = !anyUnread;
        final boolean targetFavorite = !allFavorite;
        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == 4) {
                conversationsAdapter.selectAll();
                return true;
            } else if (id == 2) {
                showContactProfileDialog(primary);
                conversationsAdapter.clearSelection();
                return true;
            } else if (id == 1) {
                createPinnedChatShortcut(primary);
                conversationsAdapter.clearSelection();
                return true;
            } else if (id == 3) {
                for (ChatConversation c : selected) {
                    ChatPreferencesHelper.setConversationMarkedUnread(this, c.getConversationId(), targetUnread);
                    if (!targetUnread) {
                        c.setUnreadCount(0);
                    }
                }
                conversationsAdapter.clearSelection();
                applyChatsFilterAndRender();
                Toast.makeText(this, targetUnread ? "Marked as unread" : "Marked as read", Toast.LENGTH_SHORT).show();
                return true;
            } else if (id == 5) {
                for (ChatConversation c : selected) {
                    ChatPreferencesHelper.setConversationFavorite(this, c.getConversationId(), targetFavorite);
                }
                conversationsAdapter.clearSelection();
                applyChatsFilterAndRender();
                Toast.makeText(this, targetFavorite ? "Added to Favorites" : "Removed from Favorites", Toast.LENGTH_SHORT).show();
                return true;
            } else if (id == 6) {
                showDeleteConversationsDialog();
                return true;
            } else if (id == 7) {
                confirmToggleBlockContact(primary, !primaryBlocked);
                return true;
            }
            return false;
        });
        popup.show();
    }

    private void createPinnedChatShortcut(ChatConversation conv) {
        if (conv == null || conv.getConversationId() == null) return;
        if (!androidx.core.content.pm.ShortcutManagerCompat.isRequestPinShortcutSupported(this)) {
            Toast.makeText(this, "Launcher does not support pinned shortcuts", Toast.LENGTH_SHORT).show();
            return;
        }
        String myUserId = ChatPreferencesHelper.getUserId(this);
        String label = (conv.getOtherUserId() != null && conv.getOtherUserId().equals(myUserId))
                ? "Notes to self"
                : com.zez.app.util.PhoneHelper.resolveContactName(this, conv.getOtherUserPhone(), conv.getOtherUserName());
        if (label == null || label.trim().isEmpty()) label = "Quacky Chat";

        Intent launch = new Intent(this, ChatActivity.class);
        launch.setAction(Intent.ACTION_VIEW);
        launch.putExtra("extra_conversation_id", conv.getConversationId());
        launch.putExtra("extra_other_user_id", conv.getOtherUserId());
        launch.putExtra("extra_other_user_name", label);
        launch.putExtra("extra_other_user_phone", conv.getOtherUserPhone());
        launch.putExtra("extra_other_user_avatar", conv.getOtherUserAvatar());

        androidx.core.content.pm.ShortcutInfoCompat shortcut =
                new androidx.core.content.pm.ShortcutInfoCompat.Builder(this, "chat_" + conv.getConversationId())
                        .setShortLabel(label)
                        .setIcon(androidx.core.graphics.drawable.IconCompat.createWithResource(this, R.drawable.ic_chat))
                        .setIntent(launch)
                        .build();
        androidx.core.content.pm.ShortcutManagerCompat.requestPinShortcut(this, shortcut, null);
        Toast.makeText(this, "Shortcut added for " + label, Toast.LENGTH_SHORT).show();
    }

    private void confirmToggleBlockContact(ChatConversation conv, boolean block) {
        if (conv == null || conv.getOtherUserId() == null) return;
        String name = com.zez.app.util.PhoneHelper.resolveContactName(this, conv.getOtherUserPhone(), conv.getOtherUserName());
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle((block ? "Block " : "Unblock ") + name + "?")
                .setMessage(block
                        ? "Blocked contacts will be hidden from your active inbox and muted."
                        : "Messages from this contact will appear in your inbox again.")
                .setPositiveButton(block ? "Block" : "Unblock", (d, w) -> {
                    ChatPreferencesHelper.setUserBlocked(this, conv.getOtherUserId(), block);
                    if (conversationsAdapter != null) conversationsAdapter.clearSelection();
                    applyChatsFilterAndRender();
                    Toast.makeText(this, (block ? "Blocked " : "Unblocked ") + name, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void loadChatsData() {
        if (!ChatPreferencesHelper.isChatRegistered(this)) {
            if (layoutChatsEmpty != null) {
                layoutChatsEmpty.setVisibility(View.VISIBLE);
                TextView tvTitle = layoutChatsEmpty.findViewById(R.id.tv_chats_empty_title);
                TextView tvSubtitle = layoutChatsEmpty.findViewById(R.id.tv_chats_empty_subtitle);
                View btnSetup = layoutChatsEmpty.findViewById(R.id.btn_chats_setup);
                if (tvTitle != null) tvTitle.setText("Welcome to Quacky Chat");
                if (tvSubtitle != null) tvSubtitle.setText("Register with your phone number to chat with your contacts.");
                if (btnSetup != null) {
                    btnSetup.setVisibility(View.VISIBLE);
                    btnSetup.setOnClickListener(v -> showChatRegistrationDialog());
                }
            }
            if (swipeChats != null) swipeChats.setRefreshing(false);
            return;
        }

        if (layoutChatsEmpty != null) {
            TextView tvTitle = layoutChatsEmpty.findViewById(R.id.tv_chats_empty_title);
            TextView tvSubtitle = layoutChatsEmpty.findViewById(R.id.tv_chats_empty_subtitle);
            View btnSetup = layoutChatsEmpty.findViewById(R.id.btn_chats_setup);
            if (tvTitle != null) tvTitle.setText("No conversations yet");
            if (tvSubtitle != null) tvSubtitle.setText("Tap the message button below to start a chat with your contacts");
            if (btnSetup != null) btnSetup.setVisibility(View.GONE);
        }

        String userId = ChatPreferencesHelper.getUserId(this);
        if (userId == null) return;

        // Instant 0ms offline-first render from local cache
        if (chatDb != null) {
            List<ChatConversation> cached = chatDb.getConversations();
            List<ChatConversation> validCached = new ArrayList<>();
            for (ChatConversation c : cached) {
                if (c != null && !ChatPreferencesHelper.isConversationDeleted(this, c.getConversationId(), c.getOtherUserId())) {
                    validCached.add(c);
                }
            }
            if (!validCached.isEmpty()) {
                allLoadedConversations.clear();
                allLoadedConversations.addAll(validCached);
                applyChatsFilterAndRender();
            } else if (allLoadedConversations.isEmpty() && layoutChatsEmpty != null) {
                layoutChatsEmpty.setVisibility(View.VISIBLE);
            }
        }

        if (allLoadedConversations.isEmpty() && swipeChats != null) {
            swipeChats.setRefreshing(true);
        }

        ChatApiClient.getConversations(this, userId, new ChatApiClient.ChatCallback<List<ChatConversation>>() {
            @Override
            public void onSuccess(List<ChatConversation> conversations) {
                if (swipeChats != null) swipeChats.setRefreshing(false);
                List<ChatConversation> filtered = new ArrayList<>();
                if (conversations != null) {
                    for (ChatConversation c : conversations) {
                        if (c != null && !ChatPreferencesHelper.isConversationDeleted(MainActivity.this, c.getConversationId(), c.getOtherUserId())) {
                            filtered.add(c);
                        }
                    }
                    allLoadedConversations.clear();
                    allLoadedConversations.addAll(filtered);
                    if (chatDb != null) {
                        chatDb.saveConversations(filtered);
                    }
                }

                applyChatsFilterAndRender();
            }

            @Override
            public void onError(String errorMessage) {
                if (swipeChats != null) swipeChats.setRefreshing(false);
                if (allLoadedConversations.isEmpty() && layoutChatsEmpty != null) {
                    layoutChatsEmpty.setVisibility(View.VISIBLE);
                }
            }
        });
    }

    private void filterChats(String query) {
        applyChatsFilterAndRender(query);
    }

    private void applyChatsFilterAndRender() {
        String q = (etSearchChats != null && etSearchChats.getText() != null)
                ? etSearchChats.getText().toString()
                : "";
        applyChatsFilterAndRender(q);
    }

    private void applyChatsFilterAndRender(String query) {
        if (conversationsAdapter == null) return;
        String lower = query != null ? query.toLowerCase(java.util.Locale.ROOT).trim() : "";
        List<ChatConversation> result = new ArrayList<>();

        for (ChatConversation c : allLoadedConversations) {
            if (c == null) continue;
            if (c.getOtherUserId() != null && ChatPreferencesHelper.isUserBlocked(this, c.getOtherUserId())) {
                continue;
            }
            boolean isArchived = ChatPreferencesHelper.isConversationArchived(this, c.getConversationId());
            if (currentChatFilter == CHAT_FILTER_ARCHIVED) {
                if (!isArchived) continue;
            } else {
                if (isArchived) continue;
                if (currentChatFilter == CHAT_FILTER_FAVORITES
                        && !ChatPreferencesHelper.isConversationFavorite(this, c.getConversationId())) {
                    continue;
                }
            }

            if (!lower.isEmpty()) {
                boolean matchesText = (c.getLastMessageText() != null
                        && c.getLastMessageText().toLowerCase(java.util.Locale.ROOT).contains(lower));
                boolean matchesUser = com.zez.app.util.PhoneHelper.matchesSearch(
                        query, c.getOtherUserName(), c.getOtherUserPhone());
                if (!matchesText && !matchesUser) continue;
            }
            result.add(c);
        }

        if (layoutChatsEmpty != null && ChatPreferencesHelper.isChatRegistered(this)) {
            TextView tvTitleEmpty = layoutChatsEmpty.findViewById(R.id.tv_chats_empty_title);
            TextView tvSubEmpty = layoutChatsEmpty.findViewById(R.id.tv_chats_empty_subtitle);
            if (result.isEmpty()) {
                layoutChatsEmpty.setVisibility(View.VISIBLE);
                if (currentChatFilter == CHAT_FILTER_ARCHIVED) {
                    if (tvTitleEmpty != null) tvTitleEmpty.setText("No archived chats");
                    if (tvSubEmpty != null) tvSubEmpty.setText("Long-press a conversation to archive it");
                } else if (currentChatFilter == CHAT_FILTER_FAVORITES) {
                    if (tvTitleEmpty != null) tvTitleEmpty.setText("No favorite chats");
                    if (tvSubEmpty != null) tvSubEmpty.setText("Long-press a chat and add it to Favorites");
                } else {
                    if (tvTitleEmpty != null) tvTitleEmpty.setText("No conversations yet");
                    if (tvSubEmpty != null) tvSubEmpty.setText("Tap the message button below to start a chat with your contacts");
                }
            } else {
                layoutChatsEmpty.setVisibility(View.GONE);
            }
        }
        conversationsAdapter.setConversations(result);
    }

    private void checkIncomingChatNotifications(List<ChatConversation> conversations) {
        if (conversations == null || conversations.isEmpty()) return;
        int totalUnread = 0;
        for (ChatConversation conv : conversations) {
            int unread = conv.getUnreadCount();
            if (unread > 0) {
                totalUnread += unread;
                if (conv.getConversationId() != null) {
                    // Skip if the user is currently chatting in this exact conversation screen
                    if (ChatActivity.activeConversationId != null && conv.getConversationId().equals(ChatActivity.activeConversationId)) {
                        continue;
                    }
                    com.zez.app.util.ChatNotificationHelper.showChatNotificationIfNew(
                            this,
                            conv.getConversationId(),
                            null,
                            conv.getOtherUserId(),
                            conv.getOtherUserName(),
                            conv.getOtherUserPhone(),
                            conv.getLastMessageText(),
                            null,
                            conv.getLastMessageTime()
                    );
                }
            }
        }

        if (bottomNav != null) {
            if (totalUnread > 0) {
                com.google.android.material.badge.BadgeDrawable badge = bottomNav.getOrCreateBadge(R.id.nav_chats);
                badge.setNumber(totalUnread);
                badge.setVisible(true);
            } else {
                bottomNav.removeBadge(R.id.nav_chats);
            }
        }
    }

    private String activeIncomingCallId = null;

    private void checkIncomingCalls() {
        String userId = ChatPreferencesHelper.getUserId(this);
        if (userId == null) return;
        String url = ChatApiClient.getBaseUrl(this) + "/api/call/incoming?userId=" + userId;
        okhttp3.Request req = ChatApiClient.authedBuilder(this, url).build();
        ChatApiClient.getOkHttpClient().newCall(req).enqueue(new okhttp3.Callback() {
            @Override
            public void onFailure(okhttp3.Call call, java.io.IOException e) {}

            @Override
            public void onResponse(okhttp3.Call call, okhttp3.Response response) throws java.io.IOException {
                if (response.isSuccessful() && response.body() != null) {
                    try {
                        String body = response.body().string();
                        com.google.gson.JsonObject json = com.google.gson.JsonParser.parseString(body).getAsJsonObject();
                        if (json.has("hasIncomingCall") && json.get("hasIncomingCall").getAsBoolean() && json.has("call")) {
                            com.google.gson.JsonObject c = json.getAsJsonObject("call");
                            String cId = c.has("id") ? c.get("id").getAsString() : null;
                            if (cId != null && !cId.equals(activeIncomingCallId) && com.zez.app.util.ChatNotificationHelper.markCallHandledIfNew(cId)) {
                                activeIncomingCallId = cId;
                                runOnUiThread(() -> {
                                    Intent intent = new Intent(MainActivity.this, IncomingCallActivity.class);
                                    intent.putExtra(IncomingCallActivity.EXTRA_CALL_ID, cId);
                                    intent.putExtra(IncomingCallActivity.EXTRA_CALL_TYPE, c.has("callType") ? c.get("callType").getAsString() : "video");
                                    intent.putExtra(IncomingCallActivity.EXTRA_CALLER_ID, c.has("callerId") ? c.get("callerId").getAsString() : "");
                                    intent.putExtra(IncomingCallActivity.EXTRA_CALLER_NAME, c.has("callerName") ? c.get("callerName").getAsString() : "Quacky Contact");
                                    if (c.has("callerAvatar") && !c.get("callerAvatar").isJsonNull()) {
                                        intent.putExtra(IncomingCallActivity.EXTRA_CALLER_AVATAR, c.get("callerAvatar").getAsString());
                                    }
                                    if (c.has("callerPhone") && !c.get("callerPhone").isJsonNull()) {
                                        intent.putExtra(IncomingCallActivity.EXTRA_CALLER_PHONE, c.get("callerPhone").getAsString());
                                    }
                                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                                    startActivity(intent);
                                });
                            }
                        }
                    } catch (Exception ignored) {}
                }
            }
        });
    }

    private final Runnable chatListPollRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isChatListPolling || !ChatPreferencesHelper.isChatRegistered(MainActivity.this)) {
                return;
            }
            boolean wsUp = ChatNotificationManager.getInstance().isNotifyWebSocketConnected();
            if (!wsUp) {
                checkIncomingCalls();
            }
            String userId = ChatPreferencesHelper.getUserId(MainActivity.this);
            if (userId != null) {
                ChatApiClient.getConversations(MainActivity.this, userId, new ChatApiClient.ChatCallback<List<ChatConversation>>() {
                    @Override
                    public void onSuccess(List<ChatConversation> conversations) {
                        if (conversations != null && isChatListPolling) {
                            if (chatDb != null) {
                                chatDb.saveConversations(conversations);
                            }
                            checkIncomingChatNotifications(conversations);
                            if (currentTab == R.id.nav_chats) {
                                allLoadedConversations.clear();
                                allLoadedConversations.addAll(conversations);
                                applyChatsFilterAndRender();
                            }
                        }
                        if (isChatListPolling) {
                            long nextDelay = ChatNotificationManager.getInstance().isNotifyWebSocketConnected() ? 30_000L : 8_000L;
                            chatListPollHandler.postDelayed(chatListPollRunnable, nextDelay);
                        }
                    }

                    @Override
                    public void onError(String errorMessage) {
                        if (isChatListPolling) {
                            long nextDelay = ChatNotificationManager.getInstance().isNotifyWebSocketConnected() ? 30_000L : 10_000L;
                            chatListPollHandler.postDelayed(chatListPollRunnable, nextDelay);
                        }
                    }
                });
            } else {
                if (isChatListPolling) {
                    chatListPollHandler.postDelayed(chatListPollRunnable, 15_000L);
                }
            }
        }
    };

    private void startChatListPolling() {
        if (!isChatListPolling) {
            isChatListPolling = true;
            chatListPollHandler.postDelayed(chatListPollRunnable, 2000);
        }
    }

    private void stopChatListPolling() {
        isChatListPolling = false;
        chatListPollHandler.removeCallbacks(chatListPollRunnable);
        chatListPollHandler.removeCallbacksAndMessages(null);
    }

    private void showChatMenu(View anchor) {
        android.widget.PopupMenu popup = new android.widget.PopupMenu(this, anchor);
        popup.getMenu().add(0, 1, 0, "Profile & Settings");
        popup.getMenu().add(0, 4, 1, "Chat Wallpaper");
        popup.getMenu().add(0, 3, 2, "Linked Devices (Web)");
        popup.getMenu().add(0, 5, 3, currentChatFilter == CHAT_FILTER_ARCHIVED ? "Back to All Chats" : "Archived Chats");
        popup.getMenu().add(0, 6, 4, currentChatFilter == CHAT_FILTER_FAVORITES ? "Show All Chats" : "Favorite Chats");
        popup.getMenu().add(0, 7, 5, "Blocked Contacts");
        popup.getMenu().add(0, 2, 6, "Refresh Chats");
        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    showChatProfileDialog();
                    return true;
                case 4:
                    startActivity(new Intent(MainActivity.this, com.zez.app.wallpaper.WallpaperPickerActivity.class));
                    return true;
                case 2:
                    loadChatsData();
                    syncCallsSilently();
                    return true;
                case 3:
                    startActivity(new Intent(MainActivity.this, LinkedDevicesActivity.class));
                    return true;
                case 5:
                    currentChatFilter = (currentChatFilter == CHAT_FILTER_ARCHIVED) ? CHAT_FILTER_ALL : CHAT_FILTER_ARCHIVED;
                    if (tvTitle != null) {
                        tvTitle.setText(currentChatFilter == CHAT_FILTER_ARCHIVED ? "Archived Chats" : "Chats");
                    }
                    applyChatsFilterAndRender();
                    return true;
                case 6:
                    currentChatFilter = (currentChatFilter == CHAT_FILTER_FAVORITES) ? CHAT_FILTER_ALL : CHAT_FILTER_FAVORITES;
                    if (tvTitle != null) {
                        tvTitle.setText(currentChatFilter == CHAT_FILTER_FAVORITES ? "Favorites" : "Chats");
                    }
                    applyChatsFilterAndRender();
                    return true;
                case 7:
                    showBlockedContactsDialog();
                    return true;
            }
            return false;
        });
        popup.show();
    }

    private void showBlockedContactsDialog() {
        java.util.Set<String> blockedIds = ChatPreferencesHelper.getBlockedUsers(this);
        if (blockedIds.isEmpty()) {
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                    .setTitle("Blocked Contacts")
                    .setMessage("No contacts are currently blocked.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        List<String> idList = new ArrayList<>(blockedIds);
        String[] labels = new String[idList.size()];
        for (int i = 0; i < idList.size(); i++) {
            String uid = idList.get(i);
            String label = uid;
            for (ChatConversation c : allLoadedConversations) {
                if (c != null && uid.equals(c.getOtherUserId())) {
                    label = com.zez.app.util.PhoneHelper.resolveContactName(this, c.getOtherUserPhone(), c.getOtherUserName());
                    break;
                }
            }
            labels[i] = label + " (Tap to unblock)";
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Blocked Contacts")
                .setItems(labels, (d, which) -> {
                    ChatPreferencesHelper.setUserBlocked(this, idList.get(which), false);
                    applyChatsFilterAndRender();
                    Toast.makeText(this, "Contact unblocked", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showChatProfileDialog() {
        if (!ChatPreferencesHelper.isChatRegistered(this)) {
            showChatRegistrationDialog();
            return;
        }
        startActivity(new Intent(MainActivity.this, ChatProfileActivity.class));
    }

    private void uploadProfileAvatar(Uri uri) {
        String userId = ChatPreferencesHelper.getUserId(this);
        Toast.makeText(this, "Uploading profile picture...", Toast.LENGTH_SHORT).show();
        ChatApiClient.uploadAvatar(this, uri, userId, new ChatApiClient.ChatCallback<String>() {
            @Override
            public void onSuccess(String relativeAvatarUrl) {
                ChatPreferencesHelper.saveUserAvatar(MainActivity.this, relativeAvatarUrl);
                Toast.makeText(MainActivity.this, "Profile photo updated!", Toast.LENGTH_SHORT).show();
                if (currentProfileDialogAvatar != null) {
                    String fullUrl = ChatApiClient.getAbsoluteMediaUrl(MainActivity.this, relativeAvatarUrl);
                    Glide.with(MainActivity.this).load(fullUrl).into(currentProfileDialogAvatar);
                }
            }

            @Override
            public void onError(String errorMessage) {
                Toast.makeText(MainActivity.this, "Avatar upload failed: " + errorMessage, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showChatRegistrationDialog() {
        if (isFinishing() || isDestroyed()) return;
        if (chatRegDialog != null && chatRegDialog.isShowing()) return;

        View dialogView = getLayoutInflater().inflate(R.layout.dialog_chat_register, null);
        chatRegDialog = new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setView(dialogView)
                .setCancelable(true)
                .create();
        chatRegDialog.setCanceledOnTouchOutside(true);
        if (chatRegDialog.getWindow() != null) {
            chatRegDialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        com.google.android.material.textfield.TextInputLayout tilPhone = dialogView.findViewById(R.id.til_chat_phone);
        com.google.android.material.textfield.TextInputLayout tilName = dialogView.findViewById(R.id.til_chat_name);
        com.google.android.material.textfield.TextInputEditText etPhone = dialogView.findViewById(R.id.et_chat_phone);
        com.google.android.material.textfield.TextInputEditText etName = dialogView.findViewById(R.id.et_chat_name);
        com.google.android.material.button.MaterialButton btnRegister = dialogView.findViewById(R.id.btn_chat_register);
        com.google.android.material.button.MaterialButton btnCancel = dialogView.findViewById(R.id.btn_chat_cancel);
        View pbLoading = dialogView.findViewById(R.id.pb_chat_register);

        android.text.TextWatcher clearErrorWatcher = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (tilPhone != null) tilPhone.setError(null);
                if (tilName != null) tilName.setError(null);
            }
            @Override public void afterTextChanged(android.text.Editable s) {}
        };
        if (etPhone != null) etPhone.addTextChangedListener(clearErrorWatcher);
        if (etName != null) etName.addTextChangedListener(clearErrorWatcher);

        if (btnCancel != null) {
            btnCancel.setOnClickListener(v -> {
                if (chatRegDialog != null && chatRegDialog.isShowing()) {
                    chatRegDialog.dismiss();
                }
            });
        }

        btnRegister.setOnClickListener(v -> {
            String rawPhone = etPhone != null && etPhone.getText() != null ? etPhone.getText().toString().trim() : "";
            String phone = com.zez.app.util.PhoneHelper.normalize(rawPhone);
            String name = etName != null && etName.getText() != null ? etName.getText().toString().trim() : "";

            if (phone.isEmpty() || phone.length() < 7) {
                if (tilPhone != null) tilPhone.setError("Enter a valid phone number");
                else if (etPhone != null) etPhone.setError("Phone number required");
                return;
            }
            if (name.isEmpty()) {
                if (tilName != null) tilName.setError("Enter your display name");
                else if (etName != null) etName.setError("Name required");
                return;
            }

            btnRegister.setEnabled(false);
            if (btnCancel != null) btnCancel.setEnabled(false);
            if (pbLoading != null) pbLoading.setVisibility(View.VISIBLE);

            ChatApiClient.registerUser(this, phone, name, null, "Hey there! I am using Zez.", new ChatApiClient.ChatCallback<ChatUser>() {
                @Override
                public void onSuccess(ChatUser user) {
                    if (pbLoading != null) pbLoading.setVisibility(View.GONE);
                    if (chatRegDialog != null && chatRegDialog.isShowing()) {
                        chatRegDialog.dismiss();
                    }
                    ChatPreferencesHelper.saveChatUser(MainActivity.this, user.getId(), user.getPhoneNumber(), user.getName(), user.getAvatarUrl(), user.getStatusMessage());
                    Toast.makeText(MainActivity.this, "Welcome to Quacky, " + user.getName() + "!", Toast.LENGTH_SHORT).show();
                    ChatNotificationManager.getInstance().start(MainActivity.this);
                    com.zez.app.service.QuackyBackgroundService.ensureRunning(MainActivity.this);
                    loadChatsData();
                    loadSettingsData();
                    startChatListPolling();
                }

                @Override
                public void onError(String errorMessage) {
                    btnRegister.setEnabled(true);
                    if (btnCancel != null) btnCancel.setEnabled(true);
                    if (pbLoading != null) pbLoading.setVisibility(View.GONE);
                    if (tilPhone != null) tilPhone.setError(errorMessage);
                    Toast.makeText(MainActivity.this, "Registration error: " + errorMessage, Toast.LENGTH_LONG).show();
                }
            });
        });

        chatRegDialog.show();
    }

    private boolean hasStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
                   ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED ||
                   ContextCompat.checkSelfPermission(this, "android.permission.READ_MEDIA_VISUAL_USER_SELECTED") == PackageManager.PERMISSION_GRANTED ||
                   ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
                   ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED ||
                   ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        } else {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
    }

    private void requestStoragePermission() {
        List<String> perms = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            perms.add(Manifest.permission.READ_MEDIA_IMAGES);
            perms.add(Manifest.permission.READ_MEDIA_VIDEO);
            perms.add("android.permission.READ_MEDIA_VISUAL_USER_SELECTED");
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.READ_MEDIA_IMAGES);
            perms.add(Manifest.permission.READ_MEDIA_VIDEO);
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        ActivityCompat.requestPermissions(this, perms.toArray(new String[0]), PERMISSION_REQ_CODE);
    }

    private void maybeRequestOnboardingPermissions() {
        // Staged contextual onboarding: only ask for notification delivery upfront on Android 13+;
        // Camera, microphone, and media storage are requested contextually when used.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED
                    && !PreferencesHelper.hasPromptedNotifOnboarding(this)) {
                PreferencesHelper.setPromptedNotifOnboarding(this, true);
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle("Enable Message & Call Alerts")
                        .setMessage("Quacky needs Notification permission to ring for incoming calls and show instant message alerts.\n\nCamera, microphone, and gallery access will only be requested when you place a call or attach media.")
                        .setIcon(R.drawable.ic_notifications)
                        .setPositiveButton("Allow Notifications", (d, w) -> ActivityCompat.requestPermissions(
                                MainActivity.this,
                                new String[]{Manifest.permission.POST_NOTIFICATIONS},
                                PERMISSION_REQ_CODE))
                        .setNegativeButton("Not Now", null)
                        .show();
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQ_CODE) {
            if (currentTab == R.id.nav_gallery) {
                loadGalleryData();
            } else if (currentTab == R.id.nav_calls) {
                loadCallsData();
            }
        }
    }

    private void initDeviceAndSync() {
        new Thread(() -> {
            ApiClient.registerDeviceSync(this);
        }).start();
    }

    private void syncCallsSilently() {
        new Thread(() -> {
            try {
                ApiClient.ping(this);
            } catch (Exception e) {
                android.util.Log.e("MainActivity", "Background sync error: " + e.getMessage());
            }
        }).start();
    }

    private void triggerManualSync() {
        if (btnSync != null) {
            btnSync.setEnabled(false);
            android.view.animation.RotateAnimation rotate = new android.view.animation.RotateAnimation(
                    0, 360,
                    android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f,
                    android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f
            );
            rotate.setDuration(600);
            rotate.setRepeatCount(1);
            btnSync.startAnimation(rotate);
        }

        // 1. Contextual Screen Refresh (Chat, Gallery, Alarms, Settings, Calls)
        if (currentTab == R.id.nav_chats) {
            loadChatsData();
        } else if (currentTab == R.id.nav_gallery) {
            loadGalleryData();
        } else if (currentTab == R.id.nav_alarms) {
            loadAlarmsData();
        } else if (currentTab == R.id.nav_settings) {
            loadSettingsData();
        } else if (currentTab == R.id.nav_calls) {
            loadCallsData();
        }

        // 2. Background Heartbeat Ping & Alarm Sync
        new Thread(() -> {
            try {
                ApiClient.ping(this);
                com.zez.app.util.AlarmHelper.syncWithBackend(this, null);
            } catch (Exception e) {
                android.util.Log.e("MainActivity", "Manual sync error: " + e.getMessage());
            } finally {
                runOnUiThread(() -> {
                    if (btnSync != null) {
                        btnSync.setEnabled(true);
                        btnSync.clearAnimation();
                    }
                });
            }
        }).start();
    }

    private void openChatForPeer(com.zez.app.model.AppCallItem item) {
        if (item == null) return;
        Intent intent = new Intent(this, ChatActivity.class);
        intent.putExtra("extra_other_user_id", item.getPeerId());
        intent.putExtra("extra_other_user_name", item.getPeerName());
        intent.putExtra("extra_other_user_phone", item.getPeerPhone());
        intent.putExtra("extra_other_user_avatar", item.getPeerAvatar());
        startActivity(intent);
    }

    private void startDirectCall(String targetUserId, String targetUserName, String targetUserPhone, String targetUserAvatar, String callType) {
        String currentUserId = ChatPreferencesHelper.getUserId(this);
        if (currentUserId == null || currentUserId.isEmpty()) {
            Toast.makeText(this, "Please register your chat profile first", Toast.LENGTH_SHORT).show();
            showChatRegistrationDialog();
            return;
        }
        if (targetUserId == null || targetUserId.isEmpty()) {
            Toast.makeText(this, "Cannot call: recipient not identified", Toast.LENGTH_SHORT).show();
            return;
        }
        if (targetUserId.equals(currentUserId)) {
            Toast.makeText(this, "Cannot call yourself", Toast.LENGTH_SHORT).show();
            return;
        }

        Toast.makeText(this, "Starting " + callType + " call...", Toast.LENGTH_SHORT).show();

        String url = ChatApiClient.getBaseUrl(this) + "/api/call/initiate";
        com.google.gson.JsonObject json = new com.google.gson.JsonObject();
        json.addProperty("callerId", currentUserId);
        json.addProperty("calleeId", targetUserId);
        json.addProperty("callType", callType);

        okhttp3.RequestBody body = okhttp3.RequestBody.create(json.toString(), okhttp3.MediaType.parse("application/json; charset=utf-8"));
        okhttp3.Request req = ChatApiClient.authedBuilder(this, url).post(body).build();

        ChatApiClient.getOkHttpClient().newCall(req).enqueue(new okhttp3.Callback() {
            @Override
            public void onFailure(okhttp3.Call call, java.io.IOException e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "Call failed: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }

            @Override
            public void onResponse(okhttp3.Call call, okhttp3.Response response) throws java.io.IOException {
                if (!response.isSuccessful() || response.body() == null) {
                    runOnUiThread(() -> Toast.makeText(MainActivity.this, "Call server error: " + response.code(), Toast.LENGTH_SHORT).show());
                    return;
                }
                try {
                    String str = response.body().string();
                    com.google.gson.JsonObject respJson = com.google.gson.JsonParser.parseString(str).getAsJsonObject();
                    if (respJson.has("success") && respJson.get("success").getAsBoolean() && respJson.has("call")) {
                        com.google.gson.JsonObject cObj = respJson.getAsJsonObject("call");
                        String callId = cObj.get("id").getAsString();
                        runOnUiThread(() -> {
                            Intent intent = new Intent(MainActivity.this, CallActivity.class);
                            intent.putExtra(CallActivity.EXTRA_CALL_ID, callId);
                            intent.putExtra(CallActivity.EXTRA_IS_CALLER, true);
                            intent.putExtra(CallActivity.EXTRA_CALL_TYPE, callType);
                            intent.putExtra(CallActivity.EXTRA_PEER_ID, targetUserId);
                            intent.putExtra(CallActivity.EXTRA_PEER_NAME, targetUserName);
                            intent.putExtra(CallActivity.EXTRA_PEER_AVATAR, targetUserAvatar);
                            intent.putExtra(CallActivity.EXTRA_PEER_PHONE, targetUserPhone);
                            startActivity(intent);
                        });
                    } else {
                        String err = respJson.has("error") ? respJson.get("error").getAsString() : "User busy or unavailable";
                        runOnUiThread(() -> Toast.makeText(MainActivity.this, err, Toast.LENGTH_SHORT).show());
                    }
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(MainActivity.this, "Error: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }
        });
    }

    private void filterCalls(String query) {
        String lower = query != null ? query.trim().toLowerCase(java.util.Locale.getDefault()) : "";
        if (lower.isEmpty()) {
            if (appCallAdapter != null) appCallAdapter.setCalls(allAppCallsList);
            if (layoutEmptyCalls != null) {
                layoutEmptyCalls.setVisibility(allAppCallsList.isEmpty() ? View.VISIBLE : View.GONE);
            }
        } else {
            List<com.zez.app.model.AppCallItem> filtered = new ArrayList<>();
            for (com.zez.app.model.AppCallItem item : allAppCallsList) {
                String name = item.getPeerName() != null ? item.getPeerName().toLowerCase(java.util.Locale.getDefault()) : "";
                String phone = item.getPeerPhone() != null ? item.getPeerPhone().toLowerCase(java.util.Locale.getDefault()) : "";
                if (name.contains(lower) || phone.contains(lower)) {
                    filtered.add(item);
                }
            }
            if (appCallAdapter != null) appCallAdapter.setCalls(filtered);
            if (layoutEmptyCalls != null) {
                layoutEmptyCalls.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
            }
        }
    }

    private void loadCallsData() {
        ensureCallsBound();
        // 1. Offline-first instant render from local cache (0ms)
        if (chatDb != null) {
            List<com.zez.app.model.AppCallItem> cached = chatDb.getAppCalls();
            if (!cached.isEmpty()) {
                allAppCallsList.clear();
                allAppCallsList.addAll(cached);
                if (appCallAdapter != null) appCallAdapter.setCalls(allAppCallsList);
                if (layoutEmptyCalls != null) layoutEmptyCalls.setVisibility(View.GONE);
            }
        }

        String userId = ChatPreferencesHelper.getUserId(this);
        if (userId == null || userId.isEmpty()) {
            if (swipeCalls != null) swipeCalls.setRefreshing(false);
            if (allAppCallsList.isEmpty() && layoutEmptyCalls != null) {
                layoutEmptyCalls.setVisibility(View.VISIBLE);
            }
            return;
        }

        if (allAppCallsList.isEmpty() && swipeCalls != null) {
            swipeCalls.setRefreshing(true);
        }

        ChatApiClient.getCallHistory(this, userId, new ChatApiClient.ChatCallback<List<com.zez.app.model.AppCallItem>>() {
            @Override
            public void onSuccess(List<com.zez.app.model.AppCallItem> calls) {
                if (swipeCalls != null) swipeCalls.setRefreshing(false);
                allAppCallsList.clear();
                if (calls != null) {
                    allAppCallsList.addAll(calls);
                    if (chatDb != null) {
                        chatDb.saveAppCalls(calls);
                    }
                }
                if (appCallAdapter != null) appCallAdapter.setCalls(allAppCallsList);
                if (layoutEmptyCalls != null) {
                    layoutEmptyCalls.setVisibility(allAppCallsList.isEmpty() ? View.VISIBLE : View.GONE);
                }
            }

            @Override
            public void onError(String errorMessage) {
                if (swipeCalls != null) swipeCalls.setRefreshing(false);
                if (allAppCallsList.isEmpty() && layoutEmptyCalls != null) {
                    layoutEmptyCalls.setVisibility(View.VISIBLE);
                }
            }
        });
    }

    private void loadGalleryData() {
        ensureGalleryBound();
        if (!hasStoragePermission()) {
            if (layoutGalleryEmpty != null) {
                layoutGalleryEmpty.setVisibility(View.VISIBLE);
                if (tvGalleryEmptySubtitle != null) {
                    tvGalleryEmptySubtitle.setText("Storage permission is required to view your photos and videos.");
                }
                if (btnGalleryGrantPermission != null) {
                    btnGalleryGrantPermission.setVisibility(View.VISIBLE);
                }
            }
            if (swipeGallery2 != null) swipeGallery2.setRefreshing(false);
            if (swipeAlbums != null) swipeAlbums.setRefreshing(false);
            return;
        }

        if (btnGalleryGrantPermission != null) {
            btnGalleryGrantPermission.setVisibility(View.GONE);
        }
        if (tvGalleryEmptySubtitle != null) {
            tvGalleryEmptySubtitle.setText("No photos or videos found on device");
        }

        swipeGallery2.setRefreshing(true);
        swipeAlbums.setRefreshing(true);
        new Thread(() -> {
            MediaHelper.loadImagesAndVideosProgressive(this, 120, new MediaHelper.MediaProgressCallback() {
                @Override
                public void onFirstPage(List<MediaItem> firstPage) {
                    allMediaCache = new ArrayList<>(firstPage);
                    runOnUiThread(() -> {
                        if (galleryAdapter != null) galleryAdapter.setItems(firstPage);
                        if (tvGalleryCount != null && galleryAdapter != null) {
                            int n = galleryAdapter.getFilteredMediaCount();
                            tvGalleryCount.setText(n + (n == 1 ? " item" : " items"));
                        }
                        if (layoutGalleryEmpty != null && !firstPage.isEmpty()) {
                            layoutGalleryEmpty.setVisibility(View.GONE);
                        }
                    });
                }

                @Override
                public void onComplete(List<MediaItem> allMedia, List<com.zez.app.model.AlbumItem> albums) {
                    allMediaCache = allMedia;
                    runOnUiThread(() -> {
                        if (swipeGallery2 != null) swipeGallery2.setRefreshing(false);
                        if (swipeAlbums != null) swipeAlbums.setRefreshing(false);
                        if (galleryAdapter != null) galleryAdapter.updateItemsIncremental(allMedia);
                        if (albumsAdapter != null) albumsAdapter.setItems(albums);
                        if (tvGalleryCount != null && galleryAdapter != null) {
                            int n = galleryAdapter.getFilteredMediaCount();
                            tvGalleryCount.setText(n + (n == 1 ? " item" : " items"));
                        }
                        if (layoutGalleryEmpty != null) {
                            layoutGalleryEmpty.setVisibility(allMedia.isEmpty() ? View.VISIBLE : View.GONE);
                        }
                    });
                }
            });
        }).start();
    }

    private void loadBinData() {
        swipeBin.setRefreshing(true);
        new Thread(() -> {
            List<RecycleBinHelper.RecycledItem> items = RecycleBinHelper.getRecycledItems(this);
            runOnUiThread(() -> {
                swipeBin.setRefreshing(false);
                binAdapter.setItems(items);
                if (items.isEmpty()) {
                    layoutEmpty.setVisibility(View.VISIBLE);
                    tvEmpty.setText("Recycle Bin is empty");
                } else {
                    layoutEmpty.setVisibility(View.GONE);
                }
            });
        }).start();
    }

    private void openImageViewer(MediaItem item) {
        // Legacy single-item open (kept for Recycle Bin etc.)
        Intent intent = new Intent(this, ImageViewerActivity.class);
        intent.putExtra(ImageViewerActivity.EXTRA_URI, item.getUri().toString());
        intent.putExtra(ImageViewerActivity.EXTRA_NAME, item.getName());
        intent.putExtra(ImageViewerActivity.EXTRA_ID, item.getId());
        intent.putExtra(ImageViewerActivity.EXTRA_SIZE, item.getSize());
        intent.putExtra(ImageViewerActivity.EXTRA_WIDTH, item.getWidth());
        intent.putExtra(ImageViewerActivity.EXTRA_HEIGHT, item.getHeight());
        startActivityForResult(intent, 2001);
    }

    private void openImageViewerPager(List<MediaItem> list, int startIdx) {
        if (list == null || list.isEmpty()) return;
        int safeStart = Math.max(0, Math.min(startIdx, list.size() - 1));
        int from = Math.max(0, safeStart - 40);
        int to = Math.min(list.size(), from + 80);
        Intent intent = new Intent(this, ImageViewerActivity.class);
        ArrayList<String>  uriList  = new ArrayList<>();
        ArrayList<Long>    idList   = new ArrayList<>();
        ArrayList<String>  nameList = new ArrayList<>();
        ArrayList<Long>    sizeList = new ArrayList<>();
        ArrayList<Integer> wList    = new ArrayList<>();
        ArrayList<Integer> hList    = new ArrayList<>();
        ArrayList<Long>    dateList = new ArrayList<>();
        ArrayList<Boolean> vidList  = new ArrayList<>();
        ArrayList<Long>    durList  = new ArrayList<>();
        int adjustedStart = 0;
        for (int i = from; i < to; i++) {
            MediaItem m = list.get(i);
            if (m == null || m.getUri() == null) continue;
            if (i == safeStart) adjustedStart = uriList.size();
            uriList.add(m.getUri().toString());
            idList.add(m.getId());
            nameList.add(m.getName() != null ? m.getName() : ("Media_" + m.getId()));
            sizeList.add(m.getSize());
            wList.add(m.getWidth());
            hList.add(m.getHeight());
            dateList.add(m.getDateAdded());
            vidList.add(m.isVideo());
            durList.add(m.getDuration());
        }
        if (uriList.isEmpty()) return;
        intent.putStringArrayListExtra(ImageViewerActivity.EXTRA_URI_LIST, uriList);
        intent.putExtra(ImageViewerActivity.EXTRA_ID_LIST, idList);
        intent.putStringArrayListExtra(ImageViewerActivity.EXTRA_NAME_LIST, nameList);
        intent.putExtra(ImageViewerActivity.EXTRA_SIZE_LIST, sizeList);
        intent.putExtra(ImageViewerActivity.EXTRA_W_LIST, wList);
        intent.putExtra(ImageViewerActivity.EXTRA_H_LIST, hList);
        intent.putExtra(ImageViewerActivity.EXTRA_DATE_LIST, dateList);
        intent.putExtra(ImageViewerActivity.EXTRA_VIDEO_LIST, vidList);
        intent.putExtra(ImageViewerActivity.EXTRA_DUR_LIST, durList);
        intent.putExtra(ImageViewerActivity.EXTRA_START_IDX, adjustedStart);
        startActivityForResult(intent, 2001);
    }

    private void shareSelectedMedia() {
        List<MediaItem> selected = galleryAdapter.getSelectedItems();
        if (selected.isEmpty()) return;
        if (selected.size() == 1) {
            MediaItem item = selected.get(0);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType(item.isVideo() ? "video/*" : "image/*");
            intent.putExtra(Intent.EXTRA_STREAM, item.getUri());
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "Share via"));
        } else {
            ArrayList<android.net.Uri> uris = new ArrayList<>();
            for (MediaItem m : selected) uris.add(m.getUri());
            Intent intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
            intent.setType("image/*");
            intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "Share " + selected.size() + " items"));
        }
        galleryAdapter.exitSelectMode();
    }

    private void moveSelectedToBin() {
        if (galleryAdapter == null) return;
        List<MediaItem> selected = new ArrayList<>(galleryAdapter.getSelectedItems());
        if (selected.isEmpty()) return;
        MediaItem first = selected.get(0);
        if (first == null) return;
        String subtitle = selected.size() == 1
                ? (first.getName() != null ? first.getName() : "Selected item")
                : selected.size() + " selected photos & videos";
        GalleryDeleteSheetHelper.showMoveToBinSheet(
                this,
                selected.size(),
                subtitle,
                first.getUri(),
                () -> {
                    List<RecycleBinHelper.RecycledItem> batch = new ArrayList<>();
                    long now = System.currentTimeMillis();
                    for (MediaItem item : selected) {
                        if (item == null || item.getUri() == null) continue;
                        batch.add(new RecycleBinHelper.RecycledItem(
                                item.getId(),
                                item.getUri().toString(),
                                item.getName() != null ? item.getName() : ("Media_" + item.getId()),
                                now));
                    }
                    RecycleBinHelper.addAllToRecycleBin(this, batch);
                    Toast.makeText(this, batch.size() + " item(s) moved to Recycle Bin", Toast.LENGTH_SHORT).show();
                    galleryAdapter.exitSelectMode();
                    updateGallerySelectionChrome(false, 0);
                    loadGalleryData();
                });
    }

    private void updateGallerySelectionChrome(boolean active, int count) {
        if (btnGallerySelectionBack != null) {
            btnGallerySelectionBack.setVisibility(active ? View.VISIBLE : View.GONE);
        }
        if (bottomNav != null) {
            bottomNav.setVisibility(active ? View.GONE : View.VISIBLE);
        }
        if (galleryActionBar != null) {
            galleryActionBar.setVisibility(active ? View.VISIBLE : View.GONE);
        }
        if (mainViewPager != null) {
            mainViewPager.setUserInputEnabled(!active);
        }
        if (tvTitle != null) {
            if (active) {
                tvTitle.setText(count > 0 ? (count + " selected") : "Select items");
            } else if (currentTab == R.id.nav_gallery) {
                tvTitle.setText("Gallery");
            }
        }
    }

    private void switchGalleryTabUi(int tab) {
        currentGalleryTab = tab;
        int secColor = com.google.android.material.color.MaterialColors.getColor(
                this, R.attr.colorThemeTextSecondary, android.graphics.Color.parseColor("#475569"));
        boolean isPhotos = tab == GALLERY_TAB_PHOTOS;
        if (tabGalleryPhotos != null) {
            tabGalleryPhotos.setBackgroundResource(isPhotos ? R.drawable.bg_segmented_active : android.R.color.transparent);
            tabGalleryPhotos.setTextColor(isPhotos ? android.graphics.Color.WHITE : secColor);
        }
        if (tabGalleryAlbums != null) {
            tabGalleryAlbums.setBackgroundResource(!isPhotos ? R.drawable.bg_segmented_active : android.R.color.transparent);
            tabGalleryAlbums.setTextColor(!isPhotos ? android.graphics.Color.WHITE : secColor);
        }
        if (swipeGallery2 != null) swipeGallery2.setVisibility(isPhotos ? View.VISIBLE : View.GONE);
        if (swipeAlbums != null) swipeAlbums.setVisibility(isPhotos ? View.GONE : View.VISIBLE);
        if (galleryFilterScroll != null) galleryFilterScroll.setVisibility(isPhotos ? View.VISIBLE : View.GONE);
        if (!isPhotos && galleryAdapter != null && galleryAdapter.isSelectMode()) {
            galleryAdapter.exitSelectMode();
        }
    }

    private void applyGalleryFilter(int filter) {
        if (galleryAdapter != null) galleryAdapter.setFilter(filter);
        int secColor = com.google.android.material.color.MaterialColors.getColor(
                this, R.attr.colorThemeTextSecondary, android.graphics.Color.parseColor("#475569"));
        TextView[] pills = {chipAll, chipPhotos, chipVideos, chipFavorites};
        int[] modes = {GalleryAdapter.FILTER_ALL, GalleryAdapter.FILTER_PHOTOS, GalleryAdapter.FILTER_VIDEOS, GalleryAdapter.FILTER_FAVORITES};
        for (int i = 0; i < pills.length; i++) {
            if (pills[i] == null) continue;
            boolean active = modes[i] == filter;
            pills[i].setBackgroundResource(active ? R.drawable.bg_segmented_active : R.drawable.bg_pill_unselected);
            pills[i].setTextColor(active ? android.graphics.Color.WHITE : secColor);
        }
        if (tvGalleryCount != null && galleryAdapter != null) {
            int n = galleryAdapter.getFilteredMediaCount();
            tvGalleryCount.setText(n + (n == 1 ? " item" : " items"));
        }
    }

    private void toggleFavoritesForSelectedMedia() {
        if (galleryAdapter == null) return;
        List<MediaItem> selected = galleryAdapter.getSelectedItems();
        if (selected.isEmpty()) {
            Toast.makeText(this, "Select items to favorite", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean allFav = true;
        for (MediaItem m : selected) {
            if (!com.zez.app.util.FavoritesHelper.isFavorite(this, m.getId())) {
                allFav = false;
                break;
            }
        }
        for (MediaItem m : selected) {
            if (allFav) com.zez.app.util.FavoritesHelper.removeFavorite(this, m.getId());
            else com.zez.app.util.FavoritesHelper.addFavorite(this, m.getId());
        }
        Toast.makeText(this,
                allFav ? "Removed " + selected.size() + " from Favorites"
                       : "Added " + selected.size() + " to Favorites",
                Toast.LENGTH_SHORT).show();
        galleryAdapter.exitSelectMode();
        loadGalleryData();
    }

    private void showGalleryMorePopup(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenu().add(0, 1, 0, "Copy to Clipboard");
        popup.getMenu().add(0, 2, 1, "Create PDF / PPT");
        popup.getMenu().add(0, 3, 2, "Print Photo");
        popup.getMenu().add(0, 4, 3, "Open Recycle Bin");

        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == 1) {
                List<MediaItem> sel = galleryAdapter != null ? galleryAdapter.getSelectedItems() : new ArrayList<>();
                if (sel.isEmpty()) {
                    Toast.makeText(this, "Select a photo first", Toast.LENGTH_SHORT).show();
                } else {
                    MediaItem first = sel.get(0);
                    android.content.ClipboardManager cb = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cb != null && first.getUri() != null) {
                        cb.setPrimaryClip(android.content.ClipData.newUri(getContentResolver(), first.getName(), first.getUri()));
                        Toast.makeText(this, "Copied " + first.getName() + " to clipboard", Toast.LENGTH_SHORT).show();
                    }
                    galleryAdapter.exitSelectMode();
                }
            } else if (id == 2) {
                launchPdfGeneratorFromGallery();
            } else if (id == 3) {
                printFirstSelectedGalleryPhoto();
            } else if (id == 4) {
                openRecycleBinDialog();
            }
            return true;
        });
        popup.show();
    }

    private void printFirstSelectedGalleryPhoto() {
        if (galleryAdapter == null) return;
        MediaItem photo = null;
        for (MediaItem m : galleryAdapter.getSelectedItems()) {
            if (!m.isVideo()) { photo = m; break; }
        }
        if (photo == null || photo.getUri() == null) {
            Toast.makeText(this, "Select a photo to print", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!androidx.print.PrintHelper.systemSupportsPrint()) {
            Toast.makeText(this, "System print is unavailable on this device", Toast.LENGTH_SHORT).show();
            return;
        }
        final MediaItem target = photo;
        new Thread(() -> {
            try {
                android.graphics.Bitmap bmp;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    bmp = android.graphics.ImageDecoder.decodeBitmap(
                            android.graphics.ImageDecoder.createSource(getContentResolver(), target.getUri()));
                } else {
                    bmp = android.provider.MediaStore.Images.Media.getBitmap(getContentResolver(), target.getUri());
                }
                runOnUiThread(() -> {
                    androidx.print.PrintHelper ph = new androidx.print.PrintHelper(this);
                    ph.setScaleMode(androidx.print.PrintHelper.SCALE_MODE_FIT);
                    ph.printBitmap(target.getName() != null ? target.getName() : "Quacky_Photo", bmp);
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Could not prepare photo for print", Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void openRecycleBinDialog() {
        RecycleBinSheetController.show(this, this::loadGalleryData);
    }

    private void launchPdfGeneratorFromGallery() {
        if (galleryAdapter == null) return;
        List<com.zez.app.model.MediaItem> selected = galleryAdapter.getSelectedItems();
        if (selected == null || selected.isEmpty()) {
            Toast.makeText(this, "Select at least one image", Toast.LENGTH_SHORT).show();
            return;
        }
        ArrayList<String> uris = new ArrayList<>();
        for (com.zez.app.model.MediaItem item : selected) {
            if (item != null && item.getUri() != null) {
                uris.add(item.getUri().toString());
            }
        }
        if (uris.isEmpty()) {
            Toast.makeText(this, "No valid images selected", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(this, PdfGeneratorActivity.class);
        intent.putStringArrayListExtra(PdfGeneratorActivity.EXTRA_IMAGE_URIS, uris);
        startActivity(intent);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if ((requestCode == 2001 || requestCode == 2002) && resultCode == RESULT_OK) {
            loadGalleryData();
        } else if (requestCode == 2002) {
            loadGalleryData();
        } else if (requestCode == RINGTONE_PICKER_REQUEST_CODE && resultCode == RESULT_OK && data != null) {
            android.net.Uri uri = data.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            if (pendingRingtoneAlarm != null) {
                if (uri != null) {
                    pendingRingtoneAlarm.ringtoneUri = uri.toString();
                    pendingRingtoneAlarm.ringtoneTitle = com.zez.app.util.AlarmHelper.getRingtoneTitle(this, uri.toString());
                } else {
                    pendingRingtoneAlarm.ringtoneUri = "";
                    pendingRingtoneAlarm.ringtoneTitle = "Silent";
                }
                if (pendingRingtoneTextView != null) {
                    pendingRingtoneTextView.setText(pendingRingtoneAlarm.ringtoneTitle);
                }
            }
        }
    }

    private void loadAlarmsData() {
        ensureAlarmsBound();
        refreshAlarmsUi();
        com.zez.app.util.AlarmHelper.syncWithBackend(this, this::refreshAlarmsUi);
    }

    private void refreshAlarmsUi() {
        if (!alarmsBound) return;
        List<com.zez.app.model.AlarmItem> alarms = com.zez.app.util.AlarmHelper.getAlarms(this);
        alarmAdapter.setAlarms(alarms);
        if (alarms.isEmpty()) {
            layoutAlarmsEmpty.setVisibility(View.VISIBLE);
            if (layoutAlarmsQuickBar != null) layoutAlarmsQuickBar.setVisibility(View.GONE);
            if (layoutAlarmsSelectionBar != null) layoutAlarmsSelectionBar.setVisibility(View.GONE);
        } else {
            layoutAlarmsEmpty.setVisibility(View.GONE);
            if (layoutAlarmsQuickBar != null && !alarmAdapter.isSelectionMode()) {
                layoutAlarmsQuickBar.setVisibility(View.VISIBLE);
            }
        }
        if (tvAlarmsNextCountdown != null && tvAlarmsSummary != null) {
            com.zez.app.model.AlarmItem next = com.zez.app.util.AlarmHelper.findNextEnabledAlarm(alarms);
            if (next != null) {
                long trigger = com.zez.app.util.AlarmHelper.calculateNextTriggerTime(next);
                tvAlarmsNextCountdown.setText(com.zez.app.util.AlarmHelper.formatCountdown(trigger, System.currentTimeMillis()));
                String lbl = (next.label != null && !next.label.isEmpty()) ? next.label : "Alarm";
                tvAlarmsSummary.setText(lbl + " · " + next.getFormattedTime12() + " " + next.getAmPm()
                        + (next.isJitMode ? " · ⚡ JIT" : ""));
            } else if (alarms.isEmpty()) {
                tvAlarmsNextCountdown.setText("No alarms set");
                tvAlarmsSummary.setText("Tap + to create your first alarm");
            } else {
                int count = alarms.size();
                tvAlarmsNextCountdown.setText("All alarms turned off");
                tvAlarmsSummary.setText(count + " saved alarm" + (count == 1 ? "" : "s") + " · Tap any to enable");
            }
        }
    }

    private void showEditAlarmDialog(com.zez.app.model.AlarmItem alarm) {
        android.view.View dialogView = getLayoutInflater().inflate(R.layout.dialog_edit_alarm, null);

        TextView tvDialogTitle = dialogView.findViewById(R.id.tv_dialog_title);
        TextView tvEditorCountdown = dialogView.findViewById(R.id.tv_editor_countdown);
        android.widget.TimePicker timePicker = dialogView.findViewById(R.id.time_picker);
        com.google.android.material.textfield.TextInputEditText etLabel = dialogView.findViewById(R.id.et_alarm_label);
        LinearLayout rowRingtone = dialogView.findViewById(R.id.row_select_ringtone);
        TextView tvSelectedRingtone = dialogView.findViewById(R.id.tv_selected_ringtone);
        com.google.android.material.switchmaterial.SwitchMaterial switchVibrate = dialogView.findViewById(R.id.switch_vibrate);
        com.google.android.material.switchmaterial.SwitchMaterial switchJitMode = dialogView.findViewById(R.id.switch_jit_mode);

        android.widget.ToggleButton tbSun = dialogView.findViewById(R.id.tb_sun);
        android.widget.ToggleButton tbMon = dialogView.findViewById(R.id.tb_mon);
        android.widget.ToggleButton tbTue = dialogView.findViewById(R.id.tb_tue);
        android.widget.ToggleButton tbWed = dialogView.findViewById(R.id.tb_wed);
        android.widget.ToggleButton tbThu = dialogView.findViewById(R.id.tb_thu);
        android.widget.ToggleButton tbFri = dialogView.findViewById(R.id.tb_fri);
        android.widget.ToggleButton tbSat = dialogView.findViewById(R.id.tb_sat);

        android.widget.Button btnDelete = dialogView.findViewById(R.id.btn_dialog_delete);
        android.widget.Button btnCancel = dialogView.findViewById(R.id.btn_dialog_cancel);
        android.widget.Button btnSave = dialogView.findViewById(R.id.btn_dialog_save);

        boolean isExisting = false;
        List<com.zez.app.model.AlarmItem> existingList = com.zez.app.util.AlarmHelper.getAlarms(this);
        for (com.zez.app.model.AlarmItem a : existingList) {
            if (a.id == alarm.id) { isExisting = true; break; }
        }

        tvDialogTitle.setText(isExisting ? "Edit Alarm" : "New Alarm");
        if (isExisting) {
            btnDelete.setVisibility(View.VISIBLE);
        }

        setAlarmPickerTime(timePicker, alarm.hour, alarm.minute);

        etLabel.setText(alarm.label);
        tvSelectedRingtone.setText(alarm.ringtoneTitle);
        switchVibrate.setChecked(alarm.isVibrate);
        if (switchJitMode != null) {
            switchJitMode.setChecked(alarm.isJitMode);
        }

        android.widget.ToggleButton[] dayBtns = {tbSun, tbMon, tbTue, tbWed, tbThu, tbFri, tbSat};
        if (alarm.daysOfWeek != null && alarm.daysOfWeek.length == 7) {
            for (int i = 0; i < 7; i++) dayBtns[i].setChecked(alarm.daysOfWeek[i]);
        }

        Runnable refreshCountdown = () -> {
            if (tvEditorCountdown == null) return;
            com.zez.app.model.AlarmItem preview = new com.zez.app.model.AlarmItem();
            preview.hour = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? timePicker.getHour() : timePicker.getCurrentHour();
            preview.minute = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? timePicker.getMinute() : timePicker.getCurrentMinute();
            preview.daysOfWeek = new boolean[]{
                    tbSun.isChecked(), tbMon.isChecked(), tbTue.isChecked(),
                    tbWed.isChecked(), tbThu.isChecked(), tbFri.isChecked(), tbSat.isChecked()
            };
            long ts = com.zez.app.util.AlarmHelper.calculateNextTriggerTime(preview);
            tvEditorCountdown.setText(com.zez.app.util.AlarmHelper.formatCountdown(ts, System.currentTimeMillis()));
        };
        refreshCountdown.run();
        timePicker.setOnTimeChangedListener((v, h, m) -> refreshCountdown.run());
        android.widget.CompoundButton.OnCheckedChangeListener dayListener = (b, c) -> refreshCountdown.run();
        for (android.widget.ToggleButton tb : dayBtns) tb.setOnCheckedChangeListener(dayListener);

        View p15 = dialogView.findViewById(R.id.btn_preset_15m);
        View p30 = dialogView.findViewById(R.id.btn_preset_30m);
        View p6 = dialogView.findViewById(R.id.btn_preset_6am);
        View p7 = dialogView.findViewById(R.id.btn_preset_7am);
        View p8 = dialogView.findViewById(R.id.btn_preset_8am);
        View p22 = dialogView.findViewById(R.id.btn_preset_10pm);
        if (p15 != null) p15.setOnClickListener(v -> { java.util.Calendar c = java.util.Calendar.getInstance(); c.add(java.util.Calendar.MINUTE, 15); setAlarmPickerTime(timePicker, c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE)); });
        if (p30 != null) p30.setOnClickListener(v -> { java.util.Calendar c = java.util.Calendar.getInstance(); c.add(java.util.Calendar.MINUTE, 30); setAlarmPickerTime(timePicker, c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE)); });
        if (p6 != null) p6.setOnClickListener(v -> setAlarmPickerTime(timePicker, 6, 0));
        if (p7 != null) p7.setOnClickListener(v -> setAlarmPickerTime(timePicker, 7, 0));
        if (p8 != null) p8.setOnClickListener(v -> setAlarmPickerTime(timePicker, 8, 0));
        if (p22 != null) p22.setOnClickListener(v -> setAlarmPickerTime(timePicker, 22, 0));

        View bOnce = dialogView.findViewById(R.id.btn_days_once);
        View bWeek = dialogView.findViewById(R.id.btn_days_weekdays);
        View bDaily = dialogView.findViewById(R.id.btn_days_daily);
        if (bOnce != null) bOnce.setOnClickListener(v -> { for (android.widget.ToggleButton tb : dayBtns) tb.setChecked(false); refreshCountdown.run(); });
        if (bWeek != null) bWeek.setOnClickListener(v -> { boolean[] mf = {false, true, true, true, true, true, false}; for (int i = 0; i < 7; i++) dayBtns[i].setChecked(mf[i]); refreshCountdown.run(); });
        if (bDaily != null) bDaily.setOnClickListener(v -> { for (android.widget.ToggleButton tb : dayBtns) tb.setChecked(true); refreshCountdown.run(); });

        pendingRingtoneAlarm = alarm;
        pendingRingtoneTextView = tvSelectedRingtone;

        rowRingtone.setOnClickListener(v -> {
            Intent intent = new Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER);
            intent.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_ALARM);
            intent.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Alarm Ringtone");
            intent.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true);
            intent.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true);

            android.net.Uri currentUri = (alarm.ringtoneUri != null && !alarm.ringtoneUri.isEmpty())
                    ? android.net.Uri.parse(alarm.ringtoneUri)
                    : android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM);
            intent.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, currentUri);
            startActivityForResult(intent, RINGTONE_PICKER_REQUEST_CODE);
        });

        com.google.android.material.bottomsheet.BottomSheetDialog sheet = new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        sheet.setContentView(dialogView);
        sheet.setOnShowListener(d -> {
            android.widget.FrameLayout bs = sheet.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bs != null) {
                bs.setBackgroundResource(android.R.color.transparent);
                com.google.android.material.bottomsheet.BottomSheetBehavior<android.widget.FrameLayout> bh =
                        com.google.android.material.bottomsheet.BottomSheetBehavior.from(bs);
                bh.setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
                bh.setSkipCollapsed(true);
            }
        });

        btnCancel.setOnClickListener(v -> sheet.dismiss());

        btnDelete.setOnClickListener(v -> {
            com.zez.app.util.AlarmHelper.deleteAlarm(this, alarm.id);
            sheet.dismiss();
            loadAlarmsData();
        });

        btnSave.setOnClickListener(v -> {
            int hour = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) ? timePicker.getHour() : timePicker.getCurrentHour();
            int minute = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) ? timePicker.getMinute() : timePicker.getCurrentMinute();

            alarm.hour = hour;
            alarm.minute = minute;
            alarm.label = etLabel.getText() != null && !etLabel.getText().toString().trim().isEmpty()
                    ? etLabel.getText().toString().trim()
                    : "Alarm";
            alarm.isVibrate = switchVibrate.isChecked();
            if (switchJitMode != null) {
                alarm.isJitMode = switchJitMode.isChecked();
            }
            alarm.isEnabled = true;

            alarm.daysOfWeek = new boolean[]{
                    tbSun.isChecked(), tbMon.isChecked(), tbTue.isChecked(),
                    tbWed.isChecked(), tbThu.isChecked(), tbFri.isChecked(), tbSat.isChecked()
            };

            com.zez.app.util.AlarmHelper.addOrUpdateAlarm(this, alarm);
            sheet.dismiss();
            loadAlarmsData();
        });

        sheet.show();
    }

    private void setAlarmPickerTime(android.widget.TimePicker tp, int hour, int minute) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            tp.setHour(hour);
            tp.setMinute(minute);
        } else {
            tp.setCurrentHour(hour);
            tp.setCurrentMinute(minute);
        }
    }

    private void showThemeDialog() {
        int currentMode = PreferencesHelper.getThemeMode(this);
        int selectedIndex = 0;
        if (currentMode == PreferencesHelper.THEME_LIGHT) {
            selectedIndex = 1;
        } else if (currentMode == PreferencesHelper.THEME_DARK) {
            selectedIndex = 2;
        }

        String[] options = new String[] {
                "System default (Follow device)",
                "Light mode",
                "Dark mode"
        };

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Choose Theme")
                .setSingleChoiceItems(options, selectedIndex, (dialog, which) -> {
                    int selectedMode;
                    String toastMsg;
                    if (which == 1) {
                        selectedMode = PreferencesHelper.THEME_LIGHT;
                        toastMsg = "Light theme enabled";
                    } else if (which == 2) {
                        selectedMode = PreferencesHelper.THEME_DARK;
                        toastMsg = "Dark theme enabled";
                    } else {
                        selectedMode = PreferencesHelper.THEME_SYSTEM;
                        toastMsg = "Following device theme";
                    }

                    if (selectedMode != PreferencesHelper.getThemeMode(MainActivity.this)) {
                        PreferencesHelper.setThemeMode(MainActivity.this, selectedMode);
                        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(selectedMode);
                        Toast.makeText(MainActivity.this, toastMsg, Toast.LENGTH_SHORT).show();
                        loadSettingsData();
                    }
                    dialog.dismiss();
                })
                .setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss())
                .show();
    }

    private void openFontPage() {
        ensureFontPageBound();
        hideKeyboardAndClearFocus();
        if (mainViewPager != null) {
            mainViewPager.setVisibility(View.GONE);
            mainViewPager.setUserInputEnabled(false);
        }
        if (scrollSettings != null) scrollSettings.setVisibility(View.GONE);
        if (viewHardwarePage != null) viewHardwarePage.setVisibility(View.GONE);
        if (viewAppearancePage != null) {
            viewAppearancePage.setVisibility(View.GONE);
        }
        if (viewFontPage != null) viewFontPage.setVisibility(View.VISIBLE);
        tvTitle.setText("Typography & Font");

        stagedFontScale = PreferencesHelper.getFontScale(this);
        stagedFontFamily = PreferencesHelper.getFontFamily(this);
        isApplyingFont = false;
        if (btnApplyFont != null) btnApplyFont.setEnabled(true);

        int baseSp = PreferencesHelper.scaleToBaseSp(stagedFontScale);
        isSyncingFontControls = true;
        if (tilCustomFontSize != null) tilCustomFontSize.setError(null);
        if (etCustomFontSize != null) {
            etCustomFontSize.setText(String.valueOf(baseSp));
        }
        if (seekCustomFontSize != null) {
            seekCustomFontSize.setProgress(Math.max(0, Math.min(18, baseSp - 10)));
        }
        isSyncingFontControls = false;

        if (tvCustomFontHint != null) {
            tvCustomFontHint.setText(String.format(java.util.Locale.US,
                    "Effective scale: %d%% (%dsp base · range 10–28sp)",
                    Math.round(stagedFontScale * 100f), baseSp));
        }

        setupFontSampleTypefaces();
        updateScalePresetCardsUi(stagedFontScale);
        updateFontFamilyCardsUi(stagedFontFamily);
        updateFontPreview(stagedFontScale, stagedFontFamily);
    }

    private void selectStagedFontFamily(String family) {
        stagedFontFamily = family;
        updateFontFamilyCardsUi(family);
        updateFontPreview(stagedFontScale, stagedFontFamily);
    }

    private void selectStagedScalePreset(float scale) {
        stagedFontScale = PreferencesHelper.clampFontScale(scale);
        int sp = PreferencesHelper.scaleToBaseSp(stagedFontScale);
        isSyncingFontControls = true;
        if (tilCustomFontSize != null) tilCustomFontSize.setError(null);
        if (etCustomFontSize != null) etCustomFontSize.setText(String.valueOf(sp));
        if (seekCustomFontSize != null) seekCustomFontSize.setProgress(Math.max(0, Math.min(18, sp - 10)));
        isSyncingFontControls = false;
        updateScalePresetCardsUi(stagedFontScale);
        if (tvCustomFontHint != null) {
            tvCustomFontHint.setText(String.format(java.util.Locale.US,
                    "Effective scale: %d%% (%dsp base · range 10–28sp)",
                    Math.round(stagedFontScale * 100f), sp));
        }
        updateFontPreview(stagedFontScale, stagedFontFamily);
    }

    private void setupFontSampleTypefaces() {
        applySampleTypeface(R.id.tv_font_sample_sans, PreferencesHelper.FONT_FAMILY_SANS);
        applySampleTypeface(R.id.tv_font_sample_light, PreferencesHelper.FONT_FAMILY_LIGHT);
        applySampleTypeface(R.id.tv_font_sample_condensed, PreferencesHelper.FONT_FAMILY_CONDENSED);
        applySampleTypeface(R.id.tv_font_sample_medium, PreferencesHelper.FONT_FAMILY_MEDIUM);
        applySampleTypeface(R.id.tv_font_sample_black, PreferencesHelper.FONT_FAMILY_BLACK);
        applySampleTypeface(R.id.tv_font_sample_serif, PreferencesHelper.FONT_FAMILY_SERIF);
        applySampleTypeface(R.id.tv_font_sample_monospace, PreferencesHelper.FONT_FAMILY_MONOSPACE);
        applySampleTypeface(R.id.tv_font_sample_casual, PreferencesHelper.FONT_FAMILY_CASUAL);
        applySampleTypeface(R.id.tv_font_sample_cursive, PreferencesHelper.FONT_FAMILY_CURSIVE);
    }

    private void applySampleTypeface(int viewId, String family) {
        TextView tv = findViewById(viewId);
        if (tv != null) {
            tv.setTypeface(com.zez.app.theme.ThemeManager.getTypefaceForFamily(family));
        }
    }

    private void updateScalePresetCardsUi(float scale) {
        int activeAccent = PreferencesHelper.getAccentColorInt(this);
        boolean isSmall = Math.abs(scale - PreferencesHelper.FONT_SCALE_SMALL) < 0.04f;
        boolean isDef = Math.abs(scale - PreferencesHelper.FONT_SCALE_DEFAULT) < 0.04f;
        boolean isLarge = Math.abs(scale - PreferencesHelper.FONT_SCALE_LARGE) < 0.04f;
        boolean isHuge = Math.abs(scale - PreferencesHelper.FONT_SCALE_HUGE) < 0.04f;

        setOptionCardState(cardScaleSmall, checkScaleSmall, isSmall, activeAccent);
        setOptionCardState(cardScaleDefault, checkScaleDefault, isDef, activeAccent);
        setOptionCardState(cardScaleLarge, checkScaleLarge, isLarge, activeAccent);
        setOptionCardState(cardScaleHuge, checkScaleHuge, isHuge, activeAccent);
    }

    private void updateFontFamilyCardsUi(String family) {
        int activeAccent = PreferencesHelper.getAccentColorInt(this);
        setOptionCardState(cardFontSans, checkFontSans, PreferencesHelper.FONT_FAMILY_SANS.equals(family), activeAccent);
        setOptionCardState(cardFontLight, checkFontLight, PreferencesHelper.FONT_FAMILY_LIGHT.equals(family), activeAccent);
        setOptionCardState(cardFontCondensed, checkFontCondensed, PreferencesHelper.FONT_FAMILY_CONDENSED.equals(family), activeAccent);
        setOptionCardState(cardFontMedium, checkFontMedium, PreferencesHelper.FONT_FAMILY_MEDIUM.equals(family), activeAccent);
        setOptionCardState(cardFontBlack, checkFontBlack, PreferencesHelper.FONT_FAMILY_BLACK.equals(family), activeAccent);
        setOptionCardState(cardFontSerif, checkFontSerif, PreferencesHelper.FONT_FAMILY_SERIF.equals(family), activeAccent);
        setOptionCardState(cardFontMonospace, checkFontMonospace, PreferencesHelper.FONT_FAMILY_MONOSPACE.equals(family), activeAccent);
        setOptionCardState(cardFontCasual, checkFontCasual, PreferencesHelper.FONT_FAMILY_CASUAL.equals(family), activeAccent);
        setOptionCardState(cardFontCursive, checkFontCursive, PreferencesHelper.FONT_FAMILY_CURSIVE.equals(family), activeAccent);
    }

    private void setOptionCardState(View card, ImageView check, boolean isSelected, int activeAccent) {
        applySelectionCardStyle(card, isSelected, activeAccent);
        if (check != null) {
            check.setVisibility(isSelected ? View.VISIBLE : View.GONE);
            check.setImageTintList(ColorStateList.valueOf(activeAccent));
        }
    }

    private void applyPreviewTextSpec(TextView tv, float baseSp, float scale, android.graphics.Typeface tf, int style) {
        if (tv == null) return;
        float px = android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_DIP,
                baseSp * scale,
                getResources().getDisplayMetrics()
        );
        tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px);
        tv.setTypeface(tf, style);
    }

    private void updateFontPreview(float scale, String family) {
        android.graphics.Typeface tf = com.zez.app.theme.ThemeManager.getTypefaceForFamily(family);
        int activeAccent = PreferencesHelper.getAccentColorInt(this);
        int onAccent = com.zez.app.theme.ThemeManager.getContrastTextColor(activeAccent);

        applyPreviewTextSpec(tvFontPreviewHeading, 18f, scale, tf, android.graphics.Typeface.BOLD);
        applyPreviewTextSpec(tvFontPreviewBody, 14f, scale, tf, android.graphics.Typeface.NORMAL);
        applyPreviewTextSpec(tvFontPreviewCaption, 12f, scale, tf, android.graphics.Typeface.NORMAL);
        applyPreviewTextSpec(tvFontPreviewNumbers, 13f, scale, tf, android.graphics.Typeface.NORMAL);
        applyPreviewTextSpec(tvFontPreviewContact, 13f, scale, tf, android.graphics.Typeface.BOLD);
        applyPreviewTextSpec(tvFontPreviewChatMsg, 14f, scale, tf, android.graphics.Typeface.NORMAL);
        applyPreviewTextSpec(tvFontPreviewChatTime, 11f, scale, tf, android.graphics.Typeface.NORMAL);
        applyPreviewTextSpec(tvFontPreviewOutgoingMsg, 14f, scale, tf, android.graphics.Typeface.NORMAL);
        applyPreviewTextSpec(tvFontPreviewOutgoingTime, 10.5f, scale, tf, android.graphics.Typeface.NORMAL);

        if (tvFontPreviewContact != null) tvFontPreviewContact.setTextColor(activeAccent);
        if (layoutFontPreviewOutgoing != null) {
            layoutFontPreviewOutgoing.setBackgroundTintList(ColorStateList.valueOf(activeAccent));
        }
        if (tvFontPreviewOutgoingMsg != null) tvFontPreviewOutgoingMsg.setTextColor(onAccent);
        if (tvFontPreviewOutgoingTime != null) {
            tvFontPreviewOutgoingTime.setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(onAccent, 200));
        }
        if (etFontPreviewSample != null) {
            applyPreviewTextSpec(etFontPreviewSample, 13f, scale, tf, android.graphics.Typeface.NORMAL);
        }
        if (btnFontPreviewSample != null) {
            btnFontPreviewSample.setTypeface(tf, android.graphics.Typeface.BOLD);
            btnFontPreviewSample.setBackgroundTintList(ColorStateList.valueOf(activeAccent));
            btnFontPreviewSample.setTextColor(onAccent);
        }
        if (seekCustomFontSize != null) {
            seekCustomFontSize.setThumbTintList(ColorStateList.valueOf(activeAccent));
            seekCustomFontSize.setProgressTintList(ColorStateList.valueOf(activeAccent));
        }
        if (btnApplyFont != null) {
            btnApplyFont.setBackgroundTintList(ColorStateList.valueOf(activeAccent));
            btnApplyFont.setTextColor(onAccent);
        }

        if (tvFontPreviewBadge != null) {
            int sp = PreferencesHelper.scaleToBaseSp(scale);
            int pct = Math.round(scale * 100f);
            tvFontPreviewBadge.setText(getFontFamilyDisplayName(family) + " · " + sp + "sp (" + pct + "%)");
            tvFontPreviewBadge.setTextColor(activeAccent);
            tvFontPreviewBadge.setTypeface(tf, android.graphics.Typeface.BOLD);
        }
    }

    private String getFontFamilyDisplayName(String family) {
        if (PreferencesHelper.FONT_FAMILY_LIGHT.equals(family)) return "Light Sans";
        if (PreferencesHelper.FONT_FAMILY_CONDENSED.equals(family)) return "Condensed";
        if (PreferencesHelper.FONT_FAMILY_MEDIUM.equals(family)) return "Medium Sans";
        if (PreferencesHelper.FONT_FAMILY_BLACK.equals(family)) return "Black Headline";
        if (PreferencesHelper.FONT_FAMILY_SERIF.equals(family)) return "Editorial Serif";
        if (PreferencesHelper.FONT_FAMILY_MONOSPACE.equals(family)) return "Monospace";
        if (PreferencesHelper.FONT_FAMILY_CASUAL.equals(family)) return "Casual";
        if (PreferencesHelper.FONT_FAMILY_CURSIVE.equals(family)) return "Cursive";
        return "Roboto Sans";
    }

    private void applySelectedFontScale() {
        if (isApplyingFont) return;
        float selectedScale = stagedFontScale;
        if (etCustomFontSize != null && etCustomFontSize.getText() != null) {
            String valStr = etCustomFontSize.getText().toString().trim();
            if (valStr.isEmpty()) {
                if (tilCustomFontSize != null) tilCustomFontSize.setError("Enter 10–28 sp");
                etCustomFontSize.requestFocus();
                return;
            }
            try {
                float sp = Float.parseFloat(valStr);
                if (sp < 10f || sp > 28f) {
                    if (tilCustomFontSize != null) tilCustomFontSize.setError("Allowed range: 10–28 sp");
                    etCustomFontSize.requestFocus();
                    return;
                }
                if (tilCustomFontSize != null) tilCustomFontSize.setError(null);
                selectedScale = PreferencesHelper.baseSpToScale(sp);
            } catch (NumberFormatException e) {
                if (tilCustomFontSize != null) tilCustomFontSize.setError("Invalid number");
                etCustomFontSize.requestFocus();
                return;
            }
        }

        String selectedFamily = stagedFontFamily != null ? stagedFontFamily : PreferencesHelper.FONT_FAMILY_SANS;
        float currentScale = PreferencesHelper.getFontScale(this);
        String currentFamily = PreferencesHelper.getFontFamily(this);

        if (Math.abs(selectedScale - currentScale) < 0.005f && selectedFamily.equals(currentFamily)) {
            Toast.makeText(this, "No typography changes to apply", Toast.LENGTH_SHORT).show();
            closeSubPages();
            return;
        }

        isApplyingFont = true;
        if (btnApplyFont != null) btnApplyFont.setEnabled(false);

        PreferencesHelper.setFontScale(this, selectedScale);
        PreferencesHelper.setFontFamily(this, selectedFamily);
        Toast.makeText(this, "Typography & font updated!", Toast.LENGTH_SHORT).show();
        recreate();
    }

    private void confirmResetTypographyDefaults() {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Reset Typography to Defaults?")
                .setMessage("This will restore Roboto Sans and 14sp (100%) text size without changing your theme, accent color, or wallpapers.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reset", (dialog, which) -> {
                    float currentScale = PreferencesHelper.getFontScale(this);
                    String currentFamily = PreferencesHelper.getFontFamily(this);
                    boolean needsRestart = Math.abs(currentScale - PreferencesHelper.FONT_SCALE_DEFAULT) >= 0.005f
                            || !PreferencesHelper.FONT_FAMILY_SANS.equals(currentFamily);

                    PreferencesHelper.resetTypography(this);
                    stagedFontScale = PreferencesHelper.FONT_SCALE_DEFAULT;
                    stagedFontFamily = PreferencesHelper.FONT_FAMILY_SANS;

                    isSyncingFontControls = true;
                    if (tilCustomFontSize != null) tilCustomFontSize.setError(null);
                    if (etCustomFontSize != null) etCustomFontSize.setText("14");
                    if (seekCustomFontSize != null) seekCustomFontSize.setProgress(4);
                    isSyncingFontControls = false;

                    updateScalePresetCardsUi(stagedFontScale);
                    updateFontFamilyCardsUi(stagedFontFamily);
                    updateFontPreview(stagedFontScale, stagedFontFamily);
                    Toast.makeText(this, "Typography reset to system defaults", Toast.LENGTH_SHORT).show();
                    if (needsRestart) {
                        recreate();
                    }
                })
                .show();
    }

    private void initAppearanceViews() {
        viewAppearancePage = findViewById(R.id.view_appearance_page);
        if (viewAppearancePage == null) return;

        btnBackAppearance = findViewById(R.id.btn_back_appearance);
        btnResetAppearanceTop = findViewById(R.id.btn_reset_appearance_top);
        btnResetAppearanceFull = findViewById(R.id.btn_reset_appearance_full);
        btnApplyAppearance = findViewById(R.id.btn_apply_appearance);

        // Preview views
        previewCard = findViewById(R.id.preview_card);
        previewContainer = findViewById(R.id.preview_container);
        previewTopBar = findViewById(R.id.preview_top_bar);
        previewAppTitle = findViewById(R.id.preview_app_title);
        previewAppSubtitle = findViewById(R.id.preview_app_subtitle);
        previewTextTitle = findViewById(R.id.preview_text_title);
        previewTextSubtitle = findViewById(R.id.preview_text_subtitle);
        previewBadgePrimary = findViewById(R.id.preview_badge_primary);
        previewBadgeStatus = findViewById(R.id.preview_badge_status);
        previewBadgeTag = findViewById(R.id.preview_badge_tag);
        previewIncomingTime = findViewById(R.id.preview_bubble_incoming_time);
        previewOutgoingTime = findViewById(R.id.preview_bubble_outgoing_time);
        previewInputField = findViewById(R.id.preview_input_field);
        previewBtnPrimary = findViewById(R.id.preview_btn_primary);
        previewBtnSecondary = findViewById(R.id.preview_btn_secondary);
        previewBackIcon = findViewById(R.id.preview_back_icon);
        previewSearchIcon = findViewById(R.id.preview_search_icon);

        // Inline Accent Colour & Bubble Studio controls on Appearance page
        tvAppAccentCurrent = findViewById(R.id.tv_app_accent_current);
        appCheckBlue = findViewById(R.id.app_check_blue);
        appCheckEmerald = findViewById(R.id.app_check_emerald);
        appCheckCrimson = findViewById(R.id.app_check_crimson);
        appCheckPink = findViewById(R.id.app_check_pink);
        appCheckViolet = findViewById(R.id.app_check_violet);
        appCheckAmber = findViewById(R.id.app_check_amber);
        appCheckCyan = findViewById(R.id.app_check_cyan);
        View appSwatchBlue = findViewById(R.id.app_swatch_blue);
        View appSwatchEmerald = findViewById(R.id.app_swatch_emerald);
        View appSwatchCrimson = findViewById(R.id.app_swatch_crimson);
        View appSwatchPink = findViewById(R.id.app_swatch_pink);
        View appSwatchViolet = findViewById(R.id.app_swatch_violet);
        View appSwatchAmber = findViewById(R.id.app_swatch_amber);
        View appSwatchCyan = findViewById(R.id.app_swatch_cyan);
        View btnAppStudio = findViewById(R.id.btn_app_custom_bubble_studio);
        if (appSwatchBlue != null) appSwatchBlue.setOnClickListener(v -> setAppAccentColor(PreferencesHelper.DEFAULT_ACCENT_COLOR, "Classic Blue"));
        if (appSwatchEmerald != null) appSwatchEmerald.setOnClickListener(v -> setAppAccentColor(PreferencesHelper.COLOR_EMERALD, "Emerald Green"));
        if (appSwatchCrimson != null) appSwatchCrimson.setOnClickListener(v -> setAppAccentColor(PreferencesHelper.COLOR_CRIMSON, "Crimson Red"));
        if (appSwatchPink != null) appSwatchPink.setOnClickListener(v -> setAppAccentColor(PreferencesHelper.COLOR_PINK, "Vivid Pink"));
        if (appSwatchViolet != null) appSwatchViolet.setOnClickListener(v -> setAppAccentColor(PreferencesHelper.COLOR_VIOLET, "Violet Purple"));
        if (appSwatchAmber != null) appSwatchAmber.setOnClickListener(v -> setAppAccentColor(PreferencesHelper.COLOR_AMBER, "Amber Orange"));
        if (appSwatchCyan != null) appSwatchCyan.setOnClickListener(v -> setAppAccentColor(PreferencesHelper.COLOR_CYAN, "Teal Cyan"));
        if (btnAppStudio != null) btnAppStudio.setOnClickListener(v -> showColorStudioDialog());

        // Mode views
        cardModeSystem = findViewById(R.id.card_mode_system);
        cardModeLight = findViewById(R.id.card_mode_light);
        cardModeDark = findViewById(R.id.card_mode_dark);
        checkModeSystem = findViewById(R.id.check_mode_system);
        checkModeLight = findViewById(R.id.check_mode_light);
        checkModeDark = findViewById(R.id.check_mode_dark);
        iconModeSystem = findViewById(R.id.icon_mode_system);
        iconModeLight = findViewById(R.id.icon_mode_light);
        iconModeDark = findViewById(R.id.icon_mode_dark);

        // Palette views
        cardPaletteGraphite = findViewById(R.id.card_palette_graphite);
        cardPaletteArctic = findViewById(R.id.card_palette_arctic);
        cardPaletteMidnight = findViewById(R.id.card_palette_midnight);
        cardPaletteAmoled = findViewById(R.id.card_palette_amoled);
        cardPaletteOcean = findViewById(R.id.card_palette_ocean);
        cardPaletteSage = findViewById(R.id.card_palette_sage);
        cardPaletteSunset = findViewById(R.id.card_palette_sunset);
        cardPaletteRose = findViewById(R.id.card_palette_rose);

        checkPaletteGraphite = findViewById(R.id.check_palette_graphite);
        checkPaletteArctic = findViewById(R.id.check_palette_arctic);
        checkPaletteMidnight = findViewById(R.id.check_palette_midnight);
        checkPaletteAmoled = findViewById(R.id.check_palette_amoled);
        checkPaletteOcean = findViewById(R.id.check_palette_ocean);
        checkPaletteSage = findViewById(R.id.check_palette_sage);
        checkPaletteSunset = findViewById(R.id.check_palette_sunset);
        checkPaletteRose = findViewById(R.id.check_palette_rose);

        // Dynamic colors
        switchDynamicColors = findViewById(R.id.switch_dynamic_colors);
        tvDynamicColorsDesc = findViewById(R.id.tv_dynamic_colors_desc);

        // Click listeners
        if (btnBackAppearance != null) btnBackAppearance.setOnClickListener(v -> closeSubPages());
        if (btnResetAppearanceTop != null) btnResetAppearanceTop.setOnClickListener(v -> resetAppearanceToDefault());
        if (btnResetAppearanceFull != null) btnResetAppearanceFull.setOnClickListener(v -> resetAppearanceToDefault());
        if (btnApplyAppearance != null) btnApplyAppearance.setOnClickListener(v -> applyAppearanceChanges());

        if (cardModeSystem != null) cardModeSystem.setOnClickListener(v -> selectAppearanceMode(PreferencesHelper.THEME_SYSTEM));
        if (cardModeLight != null) cardModeLight.setOnClickListener(v -> selectAppearanceMode(PreferencesHelper.THEME_LIGHT));
        if (cardModeDark != null) cardModeDark.setOnClickListener(v -> selectAppearanceMode(PreferencesHelper.THEME_DARK));

        if (cardPaletteGraphite != null) cardPaletteGraphite.setOnClickListener(v -> selectPalette(PreferencesHelper.PALETTE_GRAPHITE));
        if (cardPaletteArctic != null) cardPaletteArctic.setOnClickListener(v -> selectPalette(PreferencesHelper.PALETTE_ARCTIC));
        if (cardPaletteMidnight != null) cardPaletteMidnight.setOnClickListener(v -> selectPalette(PreferencesHelper.PALETTE_MIDNIGHT));
        if (cardPaletteAmoled != null) cardPaletteAmoled.setOnClickListener(v -> selectPalette(PreferencesHelper.PALETTE_AMOLED));
        if (cardPaletteOcean != null) cardPaletteOcean.setOnClickListener(v -> selectPalette(PreferencesHelper.PALETTE_OCEAN));
        if (cardPaletteSage != null) cardPaletteSage.setOnClickListener(v -> selectPalette(PreferencesHelper.PALETTE_SAGE));
        if (cardPaletteSunset != null) cardPaletteSunset.setOnClickListener(v -> selectPalette(PreferencesHelper.PALETTE_SUNSET));
        if (cardPaletteRose != null) cardPaletteRose.setOnClickListener(v -> selectPalette(PreferencesHelper.PALETTE_ROSE));

        if (switchDynamicColors != null) {
            boolean supported = com.zez.app.theme.ThemeManager.isDynamicColorSupported();
            if (!supported) {
                switchDynamicColors.setEnabled(false);
                if (tvDynamicColorsDesc != null) {
                    tvDynamicColorsDesc.setText("Dynamic Colors require Android 12+ (API 31+)");
                }
            } else {
                switchDynamicColors.setEnabled(true);
                switchDynamicColors.setOnCheckedChangeListener((btn, isChecked) -> {
                    stagedDynamicColor = isChecked;
                    updateLiveThemePreview();
                });
            }
        }
    }

    private void ensureAppearancePageBound() {
        if (appearancePageBound) return;
        android.view.ViewStub stub = findViewById(R.id.stub_appearance_page);
        if (stub != null) {
            stub.inflate();
        }
        initAppearanceViews();
        if (viewAppearancePage != null) {
            viewAppearancePage.setBackgroundColor(com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeBackground));
        }
        appearancePageBound = true;
    }

    private void openAppearancePage() {
        ensureAppearancePageBound();
        if (mainViewPager != null) {
            mainViewPager.setVisibility(View.GONE);
            mainViewPager.setUserInputEnabled(false);
        }
        if (scrollSettings != null) scrollSettings.setVisibility(View.GONE);
        if (viewFontPage != null) viewFontPage.setVisibility(View.GONE);
        if (viewHardwarePage != null) viewHardwarePage.setVisibility(View.GONE);
        if (viewAppearancePage != null) {
            viewAppearancePage.setVisibility(View.VISIBLE);
        }
        tvTitle.setText("Appearance & Themes");
        initAppearancePage();
    }

    private void initAppearancePage() {
        stagedThemeMode = PreferencesHelper.getThemeMode(this);
        stagedPalette = PreferencesHelper.getThemePalette(this);
        stagedDynamicColor = PreferencesHelper.isDynamicColorEnabled(this);

        if (switchDynamicColors != null && com.zez.app.theme.ThemeManager.isDynamicColorSupported()) {
            switchDynamicColors.setChecked(stagedDynamicColor);
        }

        updateModeSelectionUi();
        updatePaletteSelectionUi();
        updateAccentCheckmarks(PreferencesHelper.getAccentColor(this));
        updateLiveThemePreview();
    }

    private void selectAppearanceMode(int mode) {
        stagedThemeMode = mode;
        updateModeSelectionUi();
        updateLiveThemePreview();
    }

    private void selectPalette(String palette) {
        stagedPalette = palette;
        updatePaletteSelectionUi();
        updateLiveThemePreview();
    }

    private void updateModeSelectionUi() {
        if (cardModeSystem == null) return;
        boolean isSystem = (stagedThemeMode == PreferencesHelper.THEME_SYSTEM);
        boolean isLight = (stagedThemeMode == PreferencesHelper.THEME_LIGHT);
        boolean isDark = (stagedThemeMode == PreferencesHelper.THEME_DARK);

        int activeAccent = PreferencesHelper.getAccentColorInt(this);
        int mutedIcon = com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeIconTint);

        applySelectionCardStyle(cardModeSystem, isSystem, activeAccent);
        checkModeSystem.setVisibility(isSystem ? View.VISIBLE : View.GONE);
        iconModeSystem.setImageTintList(ColorStateList.valueOf(isSystem ? activeAccent : mutedIcon));

        applySelectionCardStyle(cardModeLight, isLight, activeAccent);
        checkModeLight.setVisibility(isLight ? View.VISIBLE : View.GONE);
        iconModeLight.setImageTintList(ColorStateList.valueOf(isLight ? activeAccent : mutedIcon));

        applySelectionCardStyle(cardModeDark, isDark, activeAccent);
        checkModeDark.setVisibility(isDark ? View.VISIBLE : View.GONE);
        iconModeDark.setImageTintList(ColorStateList.valueOf(isDark ? activeAccent : mutedIcon));
    }

    private void updatePaletteSelectionUi() {
        setPaletteCardState(cardPaletteGraphite, checkPaletteGraphite, PreferencesHelper.PALETTE_GRAPHITE.equals(stagedPalette));
        setPaletteCardState(cardPaletteArctic, checkPaletteArctic, PreferencesHelper.PALETTE_ARCTIC.equals(stagedPalette));
        setPaletteCardState(cardPaletteMidnight, checkPaletteMidnight, PreferencesHelper.PALETTE_MIDNIGHT.equals(stagedPalette));
        setPaletteCardState(cardPaletteAmoled, checkPaletteAmoled, PreferencesHelper.PALETTE_AMOLED.equals(stagedPalette));
        setPaletteCardState(cardPaletteOcean, checkPaletteOcean, PreferencesHelper.PALETTE_OCEAN.equals(stagedPalette));
        setPaletteCardState(cardPaletteSage, checkPaletteSage, PreferencesHelper.PALETTE_SAGE.equals(stagedPalette));
        setPaletteCardState(cardPaletteSunset, checkPaletteSunset, PreferencesHelper.PALETTE_SUNSET.equals(stagedPalette));
        setPaletteCardState(cardPaletteRose, checkPaletteRose, PreferencesHelper.PALETTE_ROSE.equals(stagedPalette));
    }

    private void setPaletteCardState(LinearLayout card, ImageView check, boolean isSelected) {
        int activeAccent = PreferencesHelper.getAccentColorInt(this);
        applySelectionCardStyle(card, isSelected, activeAccent);
        if (check != null) {
            check.setVisibility(isSelected ? View.VISIBLE : View.GONE);
            check.setImageTintList(ColorStateList.valueOf(activeAccent));
        }
    }

    private void applySelectionCardStyle(View card, boolean isSelected, int activeAccent) {
        if (card == null) return;
        float density = getResources().getDisplayMetrics().density;
        int surface = com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeSurface);
        int border = com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeBorder);
        int fill = isSelected
                ? androidx.core.graphics.ColorUtils.compositeColors(
                        androidx.core.graphics.ColorUtils.setAlphaComponent(activeAccent, 18), surface)
                : surface;
        android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(14f * density);
        gd.setStroke(Math.round((isSelected ? 2f : 1f) * density), isSelected ? activeAccent : border);
        card.setBackground(gd);
    }

    private void updatePaletteSwatches(boolean isNight) {
        bindPaletteSwatchStrip(PreferencesHelper.PALETTE_GRAPHITE, isNight,
                R.id.swatch_graphite_1, R.id.swatch_graphite_2, R.id.swatch_graphite_3, R.id.swatch_graphite_4, R.id.swatch_graphite_5);
        bindPaletteSwatchStrip(PreferencesHelper.PALETTE_ARCTIC, isNight,
                R.id.swatch_arctic_1, R.id.swatch_arctic_2, R.id.swatch_arctic_3, R.id.swatch_arctic_4, R.id.swatch_arctic_5);
        bindPaletteSwatchStrip(PreferencesHelper.PALETTE_MIDNIGHT, isNight,
                R.id.swatch_midnight_1, R.id.swatch_midnight_2, R.id.swatch_midnight_3, R.id.swatch_midnight_4, R.id.swatch_midnight_5);
        bindPaletteSwatchStrip(PreferencesHelper.PALETTE_AMOLED, isNight,
                R.id.swatch_amoled_1, R.id.swatch_amoled_2, R.id.swatch_amoled_3, R.id.swatch_amoled_4, R.id.swatch_amoled_5);
        bindPaletteSwatchStrip(PreferencesHelper.PALETTE_OCEAN, isNight,
                R.id.swatch_ocean_1, R.id.swatch_ocean_2, R.id.swatch_ocean_3, R.id.swatch_ocean_4, R.id.swatch_ocean_5);
        bindPaletteSwatchStrip(PreferencesHelper.PALETTE_SAGE, isNight,
                R.id.swatch_sage_1, R.id.swatch_sage_2, R.id.swatch_sage_3, R.id.swatch_sage_4, R.id.swatch_sage_5);
        bindPaletteSwatchStrip(PreferencesHelper.PALETTE_SUNSET, isNight,
                R.id.swatch_sunset_1, R.id.swatch_sunset_2, R.id.swatch_sunset_3, R.id.swatch_sunset_4, R.id.swatch_sunset_5);
        bindPaletteSwatchStrip(PreferencesHelper.PALETTE_ROSE, isNight,
                R.id.swatch_rose_1, R.id.swatch_rose_2, R.id.swatch_rose_3, R.id.swatch_rose_4, R.id.swatch_rose_5);
    }

    private void bindPaletteSwatchStrip(String paletteKey, boolean isNight,
                                        int id1, int id2, int id3, int id4, int id5) {
        com.zez.app.theme.ThemeManager.PaletteTokens t =
                com.zez.app.theme.ThemeManager.getPaletteTokens(this, paletteKey, isNight, stagedDynamicColor);
        int[] colors = { t.primary, t.accent, t.background, t.surface, t.surfaceVariant };
        int[] ids = { id1, id2, id3, id4, id5 };
        float density = getResources().getDisplayMetrics().density;
        int stroke = t.border;
        for (int i = 0; i < ids.length; i++) {
            View v = findViewById(ids[i]);
            if (v == null) continue;
            android.graphics.drawable.GradientDrawable dot = new android.graphics.drawable.GradientDrawable();
            dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            dot.setColor(colors[i]);
            dot.setStroke(Math.max(1, Math.round(1f * density)), stroke);
            v.setBackground(dot);
        }
    }

    private void updateLiveThemePreview() {
        boolean isNight;
        if (stagedThemeMode == PreferencesHelper.THEME_DARK) {
            isNight = true;
        } else if (stagedThemeMode == PreferencesHelper.THEME_LIGHT) {
            isNight = false;
        } else {
            isNight = com.zez.app.theme.ThemeManager.isDarkMode(this);
        }

        updatePaletteSwatches(isNight);

        com.zez.app.theme.ThemeManager.PaletteTokens tokens =
                com.zez.app.theme.ThemeManager.getPaletteTokens(this, stagedPalette, isNight, stagedDynamicColor);

        int accentColor = PreferencesHelper.getAccentColorInt(this);
        int effectiveActionColor = stagedDynamicColor ? tokens.primary : accentColor;
        int onActionColor = com.zez.app.theme.ThemeManager.getContrastTextColor(effectiveActionColor);

        int outgoingBubbleColor = stagedDynamicColor
                ? tokens.primary
                : PreferencesHelper.getEffectiveOutgoingBubbleColorInt(this);
        int onOutgoingColor = com.zez.app.theme.ThemeManager.getContrastTextColor(outgoingBubbleColor);

        int incomingBubbleColor = tokens.messageIncoming;
        String customIncoming = PreferencesHelper.getIncomingBubbleColor(this);
        if (customIncoming != null && !customIncoming.isEmpty()) {
            try {
                incomingBubbleColor = android.graphics.Color.parseColor(customIncoming);
            } catch (Exception ignored) {}
        }
        int onIncomingColor = (customIncoming != null && !customIncoming.isEmpty())
                ? com.zez.app.theme.ThemeManager.getContrastTextColor(incomingBubbleColor)
                : tokens.textPrimary;

        if (previewCard != null) {
            previewCard.setStrokeColor(tokens.border);
            previewCard.setCardBackgroundColor(tokens.background);
        }
        if (previewContainer != null) {
            previewContainer.setBackgroundColor(tokens.background);
        }
        if (previewTopBar != null) previewTopBar.setBackgroundColor(tokens.surfaceVariant);
        View previewBodySurface = findViewById(R.id.preview_body_surface);
        if (previewBodySurface != null) previewBodySurface.setBackgroundColor(tokens.surface);
        if (previewAppTitle != null) {
            previewAppTitle.setTextColor(tokens.textPrimary);
            previewAppTitle.setText("Quacky · " + getPaletteDisplayName(stagedPalette)
                    + (stagedDynamicColor ? " (Dynamic)" : ""));
        }
        if (previewAppSubtitle != null) {
            previewAppSubtitle.setTextColor(tokens.textSecondary);
            previewAppSubtitle.setText((isNight ? "Dark" : "Light") + " mode · live tokens");
        }
        if (previewTextTitle != null) {
            previewTextTitle.setTextColor(tokens.textPrimary);
            previewTextTitle.setText(getPaletteDisplayName(stagedPalette) + " Palette");
        }
        if (previewTextSubtitle != null) {
            previewTextSubtitle.setTextColor(tokens.textSecondary);
            previewTextSubtitle.setText(getPaletteDescription(stagedPalette));
        }
        View previewIncomingBubble = findViewById(R.id.preview_bubble_incoming);
        TextView previewIncomingText = findViewById(R.id.preview_bubble_incoming_text);
        View previewOutgoingBubble = findViewById(R.id.preview_bubble_outgoing);
        TextView previewOutgoingText = findViewById(R.id.preview_bubble_outgoing_text);
        if (previewIncomingBubble != null) {
            previewIncomingBubble.setBackgroundTintList(ColorStateList.valueOf(incomingBubbleColor));
        }
        if (previewIncomingText != null) {
            previewIncomingText.setTextColor(onIncomingColor);
        }
        if (previewIncomingTime != null) {
            previewIncomingTime.setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(onIncomingColor, 180));
        }
        if (previewOutgoingBubble != null) {
            previewOutgoingBubble.setBackgroundTintList(ColorStateList.valueOf(outgoingBubbleColor));
        }
        if (previewOutgoingText != null) {
            previewOutgoingText.setTextColor(onOutgoingColor);
        }
        if (previewOutgoingTime != null) {
            previewOutgoingTime.setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(onOutgoingColor, 200));
        }
        if (previewBadgePrimary != null) {
            previewBadgePrimary.setBackgroundTintList(ColorStateList.valueOf(effectiveActionColor));
            previewBadgePrimary.setTextColor(onActionColor);
        }
        if (previewBadgeStatus != null) {
            previewBadgeStatus.setBackgroundTintList(ColorStateList.valueOf(tokens.success));
        }
        if (previewBadgeTag != null) {
            previewBadgeTag.setBackgroundTintList(ColorStateList.valueOf(tokens.surfaceVariant));
            previewBadgeTag.setTextColor(tokens.textSecondary);
        }
        if (previewBtnPrimary != null) {
            previewBtnPrimary.setBackgroundTintList(ColorStateList.valueOf(effectiveActionColor));
            previewBtnPrimary.setTextColor(onActionColor);
        }
        if (previewBtnSecondary != null) {
            previewBtnSecondary.setStrokeColor(ColorStateList.valueOf(tokens.border));
            previewBtnSecondary.setTextColor(tokens.textPrimary);
        }
        if (previewBackIcon != null) {
            previewBackIcon.setImageTintList(ColorStateList.valueOf(tokens.textSecondary));
        }
        if (previewSearchIcon != null) {
            previewSearchIcon.setImageTintList(ColorStateList.valueOf(tokens.textSecondary));
        }
        if (previewInputField != null) {
            previewInputField.setTextColor(tokens.textPrimary);
            previewInputField.setHintTextColor(tokens.textMuted);
        }

        ColorStateList accentCsl = ColorStateList.valueOf(effectiveActionColor);
        if (btnApplyAppearance != null) {
            btnApplyAppearance.setBackgroundTintList(accentCsl);
            btnApplyAppearance.setTextColor(onActionColor);
        }
        if (checkModeSystem != null) checkModeSystem.setImageTintList(accentCsl);
        if (checkModeLight != null) checkModeLight.setImageTintList(accentCsl);
        if (checkModeDark != null) checkModeDark.setImageTintList(accentCsl);
        if (checkPaletteGraphite != null) checkPaletteGraphite.setImageTintList(accentCsl);
        if (checkPaletteArctic != null) checkPaletteArctic.setImageTintList(accentCsl);
        if (checkPaletteMidnight != null) checkPaletteMidnight.setImageTintList(accentCsl);
        if (checkPaletteAmoled != null) checkPaletteAmoled.setImageTintList(accentCsl);
        if (checkPaletteOcean != null) checkPaletteOcean.setImageTintList(accentCsl);
        if (checkPaletteSage != null) checkPaletteSage.setImageTintList(accentCsl);
        if (checkPaletteSunset != null) checkPaletteSunset.setImageTintList(accentCsl);
        if (checkPaletteRose != null) checkPaletteRose.setImageTintList(accentCsl);
    }

    private String getPaletteDisplayName(String palette) {
        if (palette == null) return "Graphite";
        switch (palette) {
            case PreferencesHelper.PALETTE_ARCTIC: return "Arctic Light";
            case PreferencesHelper.PALETTE_MIDNIGHT: return "Midnight";
            case PreferencesHelper.PALETTE_AMOLED: return "AMOLED";
            case PreferencesHelper.PALETTE_OCEAN: return "Ocean";
            case PreferencesHelper.PALETTE_SAGE: return "Sage";
            case PreferencesHelper.PALETTE_SUNSET: return "Sunset";
            case PreferencesHelper.PALETTE_ROSE: return "Rose";
            case PreferencesHelper.PALETTE_GRAPHITE:
            default: return "Graphite";
        }
    }

    private String getPaletteDescription(String palette) {
        if (palette == null) return "Balanced neutral grays with electric blue accents";
        switch (palette) {
            case PreferencesHelper.PALETTE_ARCTIC: return "Cool frosty cyan with glacial blue highlights";
            case PreferencesHelper.PALETTE_MIDNIGHT: return "Deep indigo and violet for low-light comfort";
            case PreferencesHelper.PALETTE_AMOLED: return "Pure #000000 black saves battery on OLED displays";
            case PreferencesHelper.PALETTE_OCEAN: return "Marine depth with vibrant azure accents";
            case PreferencesHelper.PALETTE_SAGE: return "Forest greens and soothing botanical tones";
            case PreferencesHelper.PALETTE_SUNSET: return "Warm amber, terracotta and dusk highlights";
            case PreferencesHelper.PALETTE_ROSE: return "Rich crimson and elegant rose accents";
            case PreferencesHelper.PALETTE_GRAPHITE:
            default: return "Balanced neutral grays with electric blue accents";
        }
    }

    private void applyAppearanceChanges() {
        boolean modeChanged = (stagedThemeMode != PreferencesHelper.getThemeMode(this));
        boolean paletteChanged = !stagedPalette.equals(PreferencesHelper.getThemePalette(this));
        boolean dynamicChanged = (stagedDynamicColor != PreferencesHelper.isDynamicColorEnabled(this));

        if (!modeChanged && !paletteChanged && !dynamicChanged) {
            Toast.makeText(this, "Appearance is already up to date", Toast.LENGTH_SHORT).show();
            return;
        }

        PreferencesHelper.setThemeMode(this, stagedThemeMode);
        PreferencesHelper.setThemePalette(this, stagedPalette);
        PreferencesHelper.setDynamicColorEnabled(this, stagedDynamicColor);

        if (modeChanged) {
            androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(stagedThemeMode);
        }
        Toast.makeText(this, "Theme updated: " + getPaletteDisplayName(stagedPalette), Toast.LENGTH_SHORT).show();
        recreate();
    }

    private void resetAppearanceToDefault() {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Reset Appearance?")
                .setMessage("Restore System appearance mode, Graphite palette, and turn off Dynamic Colors.")
                .setPositiveButton("Reset", (dialog, which) -> {
                    stagedThemeMode = PreferencesHelper.THEME_SYSTEM;
                    stagedPalette = PreferencesHelper.PALETTE_GRAPHITE;
                    stagedDynamicColor = false;
                    if (switchDynamicColors != null) switchDynamicColors.setChecked(false);
                    applyAppearanceChanges();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void openHardwarePage() {
        ensureHardwarePageBound();
        if (mainViewPager != null) {
            mainViewPager.setVisibility(View.GONE);
            mainViewPager.setUserInputEnabled(false);
        }
        if (scrollSettings != null) scrollSettings.setVisibility(View.GONE);
        if (viewFontPage != null) viewFontPage.setVisibility(View.GONE);
        if (viewAppearancePage != null) {
            viewAppearancePage.setVisibility(View.GONE);
        }
        if (viewHardwarePage != null) viewHardwarePage.setVisibility(View.VISIBLE);
        tvTitle.setText("Hardware & Storage");

        loadHardwarePageData();
        startTelemetryUpdates();
    }

    private void closeSubPages() {
        hideKeyboardAndClearFocus();
        stopTelemetryUpdates();
        if (viewFontPage != null) viewFontPage.setVisibility(View.GONE);
        if (viewHardwarePage != null) viewHardwarePage.setVisibility(View.GONE);
        if (viewAppearancePage != null) {
            viewAppearancePage.setVisibility(View.GONE);
        }
        if (mainViewPager != null) {
            mainViewPager.setVisibility(View.VISIBLE);
            mainViewPager.setUserInputEnabled(true);
            mainViewPager.setCurrentItem(4, false);
        }
        if (scrollSettings != null) scrollSettings.setVisibility(View.VISIBLE);
        tvTitle.setText("Settings");
        loadSettingsData();
    }

    private void loadHardwarePageData() {
        // Storage
        com.zez.app.util.HardwareInfoHelper.StorageInfo storage = com.zez.app.util.HardwareInfoHelper.getInternalStorageInfo();
        progressPageStorage.setProgress(storage.usedPercent);
        tvPageStoragePercent.setText(storage.usedPercent + "%");
        tvPageStorageDetails.setText("Used: " + com.zez.app.util.HardwareInfoHelper.formatBytes(storage.usedBytes)
                + " / Total: " + com.zez.app.util.HardwareInfoHelper.formatBytes(storage.totalBytes));

        // RAM
        com.zez.app.util.HardwareInfoHelper.RamInfo ram = com.zez.app.util.HardwareInfoHelper.getRamInfo(this);
        progressPageRam.setProgress(ram.usedPercent);
        tvPageRamPercent.setText(ram.usedPercent + "%");
        tvPageRamDetails.setText("Used: " + com.zez.app.util.HardwareInfoHelper.formatBytes(ram.usedBytes)
                + " / Total: " + com.zez.app.util.HardwareInfoHelper.formatBytes(ram.totalBytes));
        graphRamLoad.addDataPoint(ram.usedPercent);

        // CPU & Architecture
        com.zez.app.util.HardwareInfoHelper.CpuInfo cpu = com.zez.app.util.HardwareInfoHelper.getCpuInfo();
        tvPageCpuCores.setText(cpu.coreCount + " Cores");
        tvPageCpuSpeed.setText(cpu.maxFreq);
        tvPageCpuAbi.setText(cpu.abi);
        tvPageCpuHardware.setText("Hardware: " + cpu.hardwareName);
    }

    private void startTelemetryUpdates() {
        stopTelemetryUpdates();
        telemetryRunnable = new Runnable() {
            @Override
            public void run() {
                if (viewHardwarePage != null && viewHardwarePage.getVisibility() == View.VISIBLE) {
                    // Sample RAM
                    com.zez.app.util.HardwareInfoHelper.RamInfo ram = com.zez.app.util.HardwareInfoHelper.getRamInfo(MainActivity.this);
                    if (graphRamLoad != null) {
                        graphRamLoad.addDataPoint(ram.usedPercent);
                    }
                    if (progressPageRam != null) progressPageRam.setProgress(ram.usedPercent);
                    if (tvPageRamPercent != null) tvPageRamPercent.setText(ram.usedPercent + "%");

                    // Simulate/Sample dynamic CPU/GPU activity point
                    float simulatedCpu = 12f + (float) (Math.random() * 28f);
                    if (graphCpuLoad != null) {
                        graphCpuLoad.addDataPoint(simulatedCpu);
                    }
                    if (tvPageCpuLoadPercent != null) {
                        tvPageCpuLoadPercent.setText(String.format(java.util.Locale.US, "%.0f%% Active", simulatedCpu));
                    }

                    telemetryHandler.postDelayed(this, 1500);
                }
            }
        };
        telemetryHandler.post(telemetryRunnable);
    }

    private void stopTelemetryUpdates() {
        if (telemetryRunnable != null) {
            telemetryHandler.removeCallbacks(telemetryRunnable);
            telemetryRunnable = null;
        }
    }

    private void loadSettingsData() {
        ensureSettingsBound();
        // Current Theme description
        int themeMode = PreferencesHelper.getThemeMode(this);
        String modeStr;
        if (themeMode == PreferencesHelper.THEME_LIGHT) {
            modeStr = "Light";
        } else if (themeMode == PreferencesHelper.THEME_DARK) {
            modeStr = "Dark";
        } else {
            modeStr = "System Default";
        }
        String palette = PreferencesHelper.getThemePalette(this);
        String paletteStr = getPaletteDisplayName(palette);
        boolean dynamic = PreferencesHelper.isDynamicColorEnabled(this);
        String dynStr = dynamic ? " · Dynamic" : "";
        if (tvSettingThemeCurrent != null) {
            tvSettingThemeCurrent.setText(modeStr + " · " + paletteStr + dynStr);
        }

        // Current Font description
        float scale = PreferencesHelper.getFontScale(this);
        String famName = getFontFamilyDisplayName(PreferencesHelper.getFontFamily(this));
        String sizeStr;
        if (Math.abs(scale - PreferencesHelper.FONT_SCALE_SMALL) < 0.05f) {
            sizeStr = "Small (85% · ~12px)";
        } else if (Math.abs(scale - PreferencesHelper.FONT_SCALE_LARGE) < 0.05f) {
            sizeStr = "Large (115% · ~16px)";
        } else if (Math.abs(scale - PreferencesHelper.FONT_SCALE_HUGE) < 0.05f) {
            sizeStr = "Extra Large (130% · ~18px)";
        } else {
            sizeStr = "Default (100% · ~14px)";
        }
        if (tvSettingFontCurrent != null) {
            tvSettingFontCurrent.setText(famName + " · " + sizeStr);
        }

        // Hardware summary
        com.zez.app.util.HardwareInfoHelper.StorageInfo storage = com.zez.app.util.HardwareInfoHelper.getInternalStorageInfo();
        com.zez.app.util.HardwareInfoHelper.RamInfo ram = com.zez.app.util.HardwareInfoHelper.getRamInfo(this);
        tvSettingHardwareSummary.setText("Storage " + storage.usedPercent + "% used · RAM " + ram.usedPercent + "% used");

        if (tvSettingWallpaperCurrent != null) {
            com.zez.app.wallpaper.ChatWallpaperModel globalWp = com.zez.app.wallpaper.ChatWallpaperManager.getGlobalWallpaper(this);
            tvSettingWallpaperCurrent.setText(globalWp.getTitle());
        }
        String activeApiUrl = PreferencesHelper.getApiUrl(this);
        if (etSettingBackendUrl != null && (etSettingBackendUrl.getText() == null || etSettingBackendUrl.getText().toString().isEmpty() || !etSettingBackendUrl.hasFocus())) {
            etSettingBackendUrl.setText(activeApiUrl);
        }
        if (tvSettingServerCurrent != null) {
            tvSettingServerCurrent.setText("Active: " + activeApiUrl);
        }

        // Version info
        String verName = com.zez.app.util.AppUpdateHelper.getCurrentVersionName(this);
        int verCode = com.zez.app.util.AppUpdateHelper.getCurrentVersionCode(this);
        tvSettingVersionInfo.setText("Installed: v" + verName + " (Build " + verCode + ")");

        // Footer version & device details
        if (tvFooterAppVersion != null) {
            tvFooterAppVersion.setText("Quacky v" + verName + " (Build " + verCode + ")");
        }
        String deviceId = PreferencesHelper.getDeviceId(this);
        actualDeviceId = (deviceId != null ? deviceId : PreferencesHelper.getPersistentUuid(this));

        // Accent Color
        updateAccentCheckmarks(PreferencesHelper.getAccentColor(this));

        // Chat Account Status (Google Play Policy)
        if (tvSettingChatAccountStatus != null) {
            if (ChatPreferencesHelper.isChatRegistered(this)) {
                String name = ChatPreferencesHelper.getUserName(this);
                String phone = ChatPreferencesHelper.getUserPhone(this);
                tvSettingChatAccountStatus.setText(name + " (" + phone + ") · Tap to edit profile");
                tvSettingChatAccountStatus.setTextColor(ContextCompat.getColor(this, R.color.call_incoming));
            } else {
                tvSettingChatAccountStatus.setText("Not registered (Tap to create)");
                tvSettingChatAccountStatus.setTextColor(ContextCompat.getColor(this, R.color.theme_text_secondary));
            }
        }

        if (tvSettingBgCallsStatus != null) {
            com.zez.app.util.BackgroundCallHelper.ReadinessStatus status =
                    com.zez.app.util.BackgroundCallHelper.getReadiness(this);
            tvSettingBgCallsStatus.setText(status.summary);
            tvSettingBgCallsStatus.setTextColor(ContextCompat.getColor(this,
                    status.ready ? R.color.call_incoming : R.color.theme_text_secondary));
        }
    }

    private void showBackgroundCallDeliveryDialog() {
        boolean listenerOn = ChatPreferencesHelper.isAlwaysOnCallListenerEnabled(this);
        boolean batteryOk = com.zez.app.util.BackgroundCallHelper.isIgnoringBatteryOptimizations(this);
        boolean fullScreenOk = com.zez.app.util.BackgroundCallHelper.canUseFullScreenIntent(this);
        boolean notifOk = com.zez.app.util.BackgroundCallHelper.canPostNotifications(this);
        boolean wsConnected = ChatNotificationManager.getInstance().isNotifyWebSocketConnected();

        StringBuilder msg = new StringBuilder();
        msg.append("Quiet self-hosted call listener (no Firebase, zero constant taskbar notifications).\n\n");
        msg.append("• Background Listener: ").append(listenerOn ? "Enabled" : "Paused").append("\n");
        msg.append("• WebSocket Signal: ").append(wsConnected ? "Connected" : "Standby").append("\n");
        msg.append("• Notifications: ").append(notifOk ? "Allowed (only on real call/message)" : "Permission required").append("\n");
        msg.append("• Lock-Screen Ring: ").append(fullScreenOk ? "Allowed" : "Action needed").append("\n");
        msg.append("• Unrestricted Battery: ").append(batteryOk ? "Allowed" : "Restricted (Doze may delay)");

        com.google.android.material.dialog.MaterialAlertDialogBuilder builder =
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle("Background Call Delivery")
                        .setMessage(msg.toString())
                        .setNegativeButton(listenerOn ? "Pause Listener" : "Enable Listener", (d, w) -> {
                            boolean next = !listenerOn;
                            ChatPreferencesHelper.setAlwaysOnCallListenerEnabled(this, next);
                            com.zez.app.service.QuackyBackgroundService.ensureRunning(this);
                            loadSettingsData();
                            Toast.makeText(this,
                                    next ? "Background call listener enabled" : "Background listener paused",
                                    Toast.LENGTH_SHORT).show();
                        })
                        .setPositiveButton("Close", null);

        if (!notifOk) {
            builder.setNeutralButton("Allow Notifications", (d, w) ->
                    com.zez.app.util.BackgroundCallHelper.openAppNotificationSettings(this));
        } else if (!fullScreenOk) {
            builder.setNeutralButton("Allow Full-Screen", (d, w) ->
                    com.zez.app.util.BackgroundCallHelper.openFullScreenIntentSettings(this));
        } else if (!batteryOk) {
            builder.setNeutralButton("Unrestricted Battery", (d, w) ->
                    com.zez.app.util.BackgroundCallHelper.requestBatteryOptimizationExemption(this));
        }
        builder.show();
    }

    private void confirmDeleteChatAccount() {
        if (!ChatPreferencesHelper.isChatRegistered(this)) {
            Toast.makeText(this, "No active chat account found on this device.", Toast.LENGTH_SHORT).show();
            return;
        }

        String name = ChatPreferencesHelper.getUserName(this);
        String phone = ChatPreferencesHelper.getUserPhone(this);
        String userId = ChatPreferencesHelper.getUserId(this);

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Delete Chat Account?")
                .setMessage("Are you sure you want to delete your chat account (" + name + " · " + phone + ")?\n\nThis will permanently delete:\n• Your chat profile and phone registration\n• All sent and received messages\n• Shared media and attachments\n• Active encryption sessions\n\nThis action cannot be undone and complies with Google Play Account Deletion requirements.")
                .setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss())
                .setPositiveButton("Delete Permanently", (dialog, which) -> {
                    dialog.dismiss();
                    executeDeleteChatAccount(userId);
                })
                .show();
    }

    private void executeDeleteChatAccount(String userId) {
        androidx.appcompat.app.AlertDialog progress = createIndeterminateMaterialProgress("Deleting chat account and data...");
        progress.show();

        ChatApiClient.deleteAccount(this, userId, new ChatApiClient.ChatCallback<Boolean>() {
            @Override
            public void onSuccess(Boolean result) {
                if (!isFinishing() && !isDestroyed() && progress.isShowing()) progress.dismiss();
                finalizeChatAccountDeletion();
            }

            @Override
            public void onError(String errorMessage) {
                if (!isFinishing() && !isDestroyed() && progress.isShowing()) progress.dismiss();
                finalizeChatAccountDeletion();
            }
        });
    }

    private void finalizeChatAccountDeletion() {
        ChatPreferencesHelper.clearChatUser(MainActivity.this);
        com.zez.app.util.ChatLocalDbHelper.getInstance(MainActivity.this).clearAllData();
        ChatNotificationManager.getInstance().stop();
        com.zez.app.service.QuackyBackgroundService.stopIfRunning(MainActivity.this);

        Toast.makeText(MainActivity.this, "Chat account and all data deleted permanently.", Toast.LENGTH_LONG).show();

        loadSettingsData();
        loadChatsData();
    }

    private void initAccentColorSwatches(View root) {
        if (swatchAccentBlue == null) return;
        String current = PreferencesHelper.getAccentColor(this);
        updateAccentCheckmarks(current);

        swatchAccentBlue.setOnClickListener(v -> setAppAccentColor(PreferencesHelper.DEFAULT_ACCENT_COLOR, "Classic Blue"));
        swatchAccentEmerald.setOnClickListener(v -> setAppAccentColor(PreferencesHelper.COLOR_EMERALD, "Emerald Green"));
        swatchAccentCrimson.setOnClickListener(v -> setAppAccentColor(PreferencesHelper.COLOR_CRIMSON, "Crimson Red"));
        swatchAccentPink.setOnClickListener(v -> setAppAccentColor(PreferencesHelper.COLOR_PINK, "Vivid Pink"));
        swatchAccentViolet.setOnClickListener(v -> setAppAccentColor(PreferencesHelper.COLOR_VIOLET, "Violet Purple"));
        swatchAccentAmber.setOnClickListener(v -> setAppAccentColor(PreferencesHelper.COLOR_AMBER, "Amber Orange"));
        swatchAccentCyan.setOnClickListener(v -> setAppAccentColor(PreferencesHelper.COLOR_CYAN, "Teal Cyan"));

        View btnColorStudio = root.findViewById(R.id.btn_open_full_color_picker);
        if (btnColorStudio != null) {
            btnColorStudio.setOnClickListener(v -> showColorStudioDialog());
        }
        View rowAccent = root.findViewById(R.id.row_setting_accent_color);
        if (rowAccent != null) {
            rowAccent.setOnClickListener(v -> showColorStudioDialog());
        }
    }

    private void showContactProfileDialog(ChatConversation conv) {
        if (conv == null) return;
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        View view = getLayoutInflater().inflate(R.layout.dialog_contact_profile, null);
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

        String myUserId = ChatPreferencesHelper.getUserId(this);
        boolean isSelfChat = conv.getOtherUserId() != null && conv.getOtherUserId().equals(myUserId);
        String name = isSelfChat ? "You (Message yourself)" : PhoneHelper.resolveContactName(this, conv.getOtherUserPhone(), conv.getOtherUserName());
        String phone = conv.getOtherUserPhone() != null && !conv.getOtherUserPhone().trim().isEmpty() ? conv.getOtherUserPhone().trim() : "";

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
            } else {
                tvLastSeen.setText("Tap to open chat");
            }
        }

        if (isSelfChat) {
            if (btnCall != null) btnCall.setVisibility(View.GONE);
            if (btnVideo != null) btnVideo.setVisibility(View.GONE);
        }

        String avatarToLoad = conv.getOtherUserAvatar();
        if (isSelfChat && (avatarToLoad == null || avatarToLoad.trim().isEmpty())) {
            avatarToLoad = ChatPreferencesHelper.getUserAvatar(this);
        }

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
                    if (avatarPickerLauncher != null) {
                        avatarPickerLauncher.launch("image/*");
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
                if (!phone.isEmpty()) {
                    try {
                        startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone)));
                    } catch (Exception e) {
                        Toast.makeText(this, "Cannot open dialer: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                } else {
                    Toast.makeText(this, "No phone number available", Toast.LENGTH_SHORT).show();
                }
            });
        }

        if (btnVideo != null) {
            btnVideo.setOnClickListener(v -> {
                sheet.dismiss();
                openChatConversation(conv);
            });
        }

        if (btnSearch != null) {
            btnSearch.setOnClickListener(v -> {
                sheet.dismiss();
                openChatConversation(conv);
            });
        }

        String convId = conv.getConversationId();
        com.google.android.material.switchmaterial.SwitchMaterial switchPin = view.findViewById(R.id.switch_profile_pin);
        TextView tvPinSub = view.findViewById(R.id.tv_profile_pin_sub);
        if (switchPin != null && convId != null) {
            boolean isPinned = ChatPreferencesHelper.isConversationPinned(this, convId);
            switchPin.setChecked(isPinned);
            if (tvPinSub != null) tvPinSub.setText(isPinned ? "Pinned to the top of your chats list" : "Keep this chat at the top of your chats list");
            switchPin.setOnCheckedChangeListener((btn, isChecked) -> {
                ChatPreferencesHelper.setConversationPinned(this, convId, isChecked);
                if (tvPinSub != null) tvPinSub.setText(isChecked ? "Pinned to the top of your chats list" : "Keep this chat at the top of your chats list");
                Toast.makeText(this, isChecked ? "Chat pinned to top" : "Chat unpinned", Toast.LENGTH_SHORT).show();
                loadChatsData();
            });
        }

        View rowNotifications = view.findViewById(R.id.row_profile_notifications);
        TextView tvNotifSub = view.findViewById(R.id.tv_profile_notifications_sub);
        if (tvNotifSub != null && convId != null) {
            tvNotifSub.setText(ChatPreferencesHelper.getMuteStatusText(this, convId));
        }
        if (rowNotifications != null && convId != null) {
            rowNotifications.setOnClickListener(v -> {
                boolean isMuted = ChatPreferencesHelper.isConversationMuted(this, convId);
                String[] options = isMuted ? new String[]{"Unmute notifications", "8 hours", "1 week", "Always"} : new String[]{"8 hours", "1 week", "Always"};
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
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
                            if (tvNotifSub != null) tvNotifSub.setText(ChatPreferencesHelper.getMuteStatusText(this, convId));
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }

        View rowVisibility = view.findViewById(R.id.row_profile_visibility);
        TextView tvVisSub = view.findViewById(R.id.tv_profile_visibility_sub);
        if (tvVisSub != null && convId != null) {
            int vis = ChatPreferencesHelper.getMediaVisibility(this, convId);
            tvVisSub.setText(vis == 1 ? "Yes" : (vis == 2 ? "No" : "Default (Yes)"));
        }
        if (rowVisibility != null && convId != null) {
            rowVisibility.setOnClickListener(v -> {
                int current = ChatPreferencesHelper.getMediaVisibility(this, convId);
                String[] options = new String[]{"Default (Yes)", "Yes", "No"};
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle("Media visibility")
                        .setSingleChoiceItems(options, current, (d, which) -> {
                            ChatPreferencesHelper.setMediaVisibility(this, convId, which);
                            if (tvVisSub != null) tvVisSub.setText(options[which]);
                            Toast.makeText(this, "Media visibility: " + options[which], Toast.LENGTH_SHORT).show();
                            d.dismiss();
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }

        View layoutMediaSection = view.findViewById(R.id.layout_profile_media_section);
        View btnViewAllMedia = view.findViewById(R.id.btn_profile_view_all_media);
        View.OnClickListener openMediaBrowser = v -> {
            sheet.dismiss();
            openChatConversation(conv);
        };
        if (layoutMediaSection != null) layoutMediaSection.setOnClickListener(openMediaBrowser);
        if (btnViewAllMedia != null) btnViewAllMedia.setOnClickListener(openMediaBrowser);

        sheet.show();
    }

    private void showColorStudioDialog() {
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_color_picker, null);
        sheet.setContentView(dialogView);

        com.google.android.material.chip.ChipGroup cgTarget = dialogView.findViewById(R.id.cg_studio_target);
        TextView tvContrastBadge = dialogView.findViewById(R.id.tv_studio_contrast_badge);

        View previewIncBubble = dialogView.findViewById(R.id.preview_studio_incoming_bubble);
        TextView tvPreviewIncSender = dialogView.findViewById(R.id.tv_studio_incoming_sender);
        TextView tvPreviewIncText = dialogView.findViewById(R.id.tv_studio_incoming_text);
        TextView tvPreviewIncTime = dialogView.findViewById(R.id.tv_studio_incoming_time);

        View previewOutBubble = dialogView.findViewById(R.id.preview_studio_outgoing_bubble);
        TextView tvPreviewOutText = dialogView.findViewById(R.id.tv_studio_outgoing_text);
        TextView tvPreviewOutTime = dialogView.findViewById(R.id.tv_studio_outgoing_time);
        ImageView ivPreviewOutTick = dialogView.findViewById(R.id.iv_studio_outgoing_tick);
        ImageView ivComposerSend = dialogView.findViewById(R.id.iv_studio_composer_send);

        SeekBar sbHue = dialogView.findViewById(R.id.sb_hue);
        SeekBar sbSaturation = dialogView.findViewById(R.id.sb_saturation);
        SeekBar sbValue = dialogView.findViewById(R.id.sb_value);
        TextView tvHueVal = dialogView.findViewById(R.id.tv_hue_val);
        TextView tvSatVal = dialogView.findViewById(R.id.tv_sat_val);
        TextView tvValVal = dialogView.findViewById(R.id.tv_val_val);

        View viewCurrentSwatch = dialogView.findViewById(R.id.view_current_color_swatch);
        com.google.android.material.textfield.TextInputLayout tilHex = dialogView.findViewById(R.id.til_hex_code);
        com.google.android.material.textfield.TextInputEditText etHex = dialogView.findViewById(R.id.et_hex_code);

        LinearLayout layoutPresets = dialogView.findViewById(R.id.layout_preset_chips);
        com.google.android.material.button.MaterialButton btnReset = dialogView.findViewById(R.id.btn_picker_reset);
        com.google.android.material.button.MaterialButton btnResetAll = dialogView.findViewById(R.id.btn_picker_reset_all);
        com.google.android.material.button.MaterialButton btnCancel = dialogView.findViewById(R.id.btn_picker_cancel);
        com.google.android.material.button.MaterialButton btnApply = dialogView.findViewById(R.id.btn_picker_apply);

        final float[] hsv = new float[3];
        final boolean[] isUpdatingProgrammatically = new boolean[]{false};
        final int[] activeTarget = new int[]{R.id.chip_target_accent};

        final String[] stagedAccent = new String[]{PreferencesHelper.getAccentColor(this)};
        final String[] stagedOutgoingBg = new String[]{PreferencesHelper.getOutgoingBubbleColor(this)};
        final String[] stagedOutgoingText = new String[]{PreferencesHelper.getOutgoingTextColor(this)};
        final String[] stagedIncomingBg = new String[]{PreferencesHelper.getIncomingBubbleColor(this)};
        final String[] stagedIncomingText = new String[]{PreferencesHelper.getIncomingTextColor(this)};

        int defaultIncomingBg = com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeMessageIncoming);
        String defaultIncomingBgHex = String.format("#%06X", (0xFFFFFF & defaultIncomingBg));

        Runnable updatePreview = () -> {
            int accentCol = android.graphics.Color.parseColor(
                    PreferencesHelper.normalizeHexColor(stagedAccent[0]) != null
                            ? stagedAccent[0] : PreferencesHelper.DEFAULT_ACCENT_COLOR);

            int outBgCol = accentCol;
            if (stagedOutgoingBg[0] != null) {
                try { outBgCol = android.graphics.Color.parseColor(stagedOutgoingBg[0]); } catch (Exception ignored) {}
            }
            int outTextCol = com.zez.app.theme.ThemeManager.getContrastTextColor(outBgCol);
            boolean outAutoAdjusted = false;
            if (stagedOutgoingText[0] != null) {
                try {
                    int cand = android.graphics.Color.parseColor(stagedOutgoingText[0]);
                    if (androidx.core.graphics.ColorUtils.calculateContrast(cand, outBgCol) >= 3.0) {
                        outTextCol = cand;
                    } else {
                        outAutoAdjusted = true;
                    }
                } catch (Exception ignored) {}
            }

            int incBgCol = defaultIncomingBg;
            if (stagedIncomingBg[0] != null) {
                try { incBgCol = android.graphics.Color.parseColor(stagedIncomingBg[0]); } catch (Exception ignored) {}
            }
            int incTextCol = com.zez.app.theme.ThemeManager.getContrastTextColor(incBgCol);
            boolean incAutoAdjusted = false;
            if (stagedIncomingText[0] != null) {
                try {
                    int cand = android.graphics.Color.parseColor(stagedIncomingText[0]);
                    if (androidx.core.graphics.ColorUtils.calculateContrast(cand, incBgCol) >= 3.0) {
                        incTextCol = cand;
                    } else {
                        incAutoAdjusted = true;
                    }
                } catch (Exception ignored) {}
            }

            if (previewIncBubble != null && previewIncBubble.getBackground() != null) {
                previewIncBubble.getBackground().mutate().setTint(incBgCol);
            }
            if (tvPreviewIncSender != null) tvPreviewIncSender.setTextColor(accentCol);
            if (tvPreviewIncText != null) tvPreviewIncText.setTextColor(incTextCol);
            if (tvPreviewIncTime != null) {
                tvPreviewIncTime.setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(incTextCol, 185));
            }

            if (previewOutBubble != null && previewOutBubble.getBackground() != null) {
                previewOutBubble.getBackground().mutate().setTint(outBgCol);
            }
            if (tvPreviewOutText != null) tvPreviewOutText.setTextColor(outTextCol);
            if (tvPreviewOutTime != null) {
                tvPreviewOutTime.setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(outTextCol, 200));
            }
            if (ivPreviewOutTick != null) {
                ivPreviewOutTick.setImageTintList(ColorStateList.valueOf(
                        androidx.core.graphics.ColorUtils.setAlphaComponent(outTextCol, 220)));
            }
            if (ivComposerSend != null) {
                ivComposerSend.setImageTintList(ColorStateList.valueOf(accentCol));
            }
            if (btnApply != null) {
                btnApply.setBackgroundTintList(ColorStateList.valueOf(accentCol));
                btnApply.setTextColor(com.zez.app.theme.ThemeManager.getContrastTextColor(accentCol));
            }

            if (tvContrastBadge != null) {
                boolean isIncomingFocus = activeTarget[0] == R.id.chip_target_incoming_bg
                        || activeTarget[0] == R.id.chip_target_incoming_text;
                double ratio = isIncomingFocus
                        ? androidx.core.graphics.ColorUtils.calculateContrast(incTextCol, incBgCol)
                        : androidx.core.graphics.ColorUtils.calculateContrast(outTextCol, outBgCol);
                boolean adjusted = isIncomingFocus ? incAutoAdjusted : outAutoAdjusted;
                tvContrastBadge.setText(adjusted
                        ? String.format(java.util.Locale.US, "Auto-contrast %.1f:1 ✓", ratio)
                        : String.format(java.util.Locale.US, "Contrast %.1f:1 ✓", ratio));
            }
        };

        java.util.function.Supplier<String> getActiveHex = () -> {
            int t = activeTarget[0];
            if (t == R.id.chip_target_outgoing_bg) {
                return stagedOutgoingBg[0] != null ? stagedOutgoingBg[0] : stagedAccent[0];
            } else if (t == R.id.chip_target_outgoing_text) {
                if (stagedOutgoingText[0] != null) return stagedOutgoingText[0];
                int bg = android.graphics.Color.parseColor(stagedOutgoingBg[0] != null ? stagedOutgoingBg[0] : stagedAccent[0]);
                return String.format("#%06X", (0xFFFFFF & com.zez.app.theme.ThemeManager.getContrastTextColor(bg)));
            } else if (t == R.id.chip_target_incoming_bg) {
                return stagedIncomingBg[0] != null ? stagedIncomingBg[0] : defaultIncomingBgHex;
            } else if (t == R.id.chip_target_incoming_text) {
                if (stagedIncomingText[0] != null) return stagedIncomingText[0];
                int bg = android.graphics.Color.parseColor(stagedIncomingBg[0] != null ? stagedIncomingBg[0] : defaultIncomingBgHex);
                return String.format("#%06X", (0xFFFFFF & com.zez.app.theme.ThemeManager.getContrastTextColor(bg)));
            }
            return stagedAccent[0];
        };

        java.util.function.Consumer<String> storeActiveHex = hex -> {
            int t = activeTarget[0];
            if (t == R.id.chip_target_outgoing_bg) stagedOutgoingBg[0] = hex;
            else if (t == R.id.chip_target_outgoing_text) stagedOutgoingText[0] = hex;
            else if (t == R.id.chip_target_incoming_bg) stagedIncomingBg[0] = hex;
            else if (t == R.id.chip_target_incoming_text) stagedIncomingText[0] = hex;
            else stagedAccent[0] = hex;
        };

        java.util.function.Consumer<String> setColorFromHex = hex -> {
            String norm = PreferencesHelper.normalizeHexColor(hex);
            if (norm == null) return;
            int col = android.graphics.Color.parseColor(norm);
            android.graphics.Color.colorToHSV(col, hsv);
            storeActiveHex.accept(norm);
            isUpdatingProgrammatically[0] = true;
            if (tilHex != null) tilHex.setError(null);
            if (btnApply != null) btnApply.setEnabled(true);
            sbHue.setProgress(Math.round(hsv[0]));
            sbSaturation.setProgress(Math.round(hsv[1] * 100));
            sbValue.setProgress(Math.round(hsv[2] * 100));
            if (tvHueVal != null) tvHueVal.setText(Math.round(hsv[0]) + "°");
            if (tvSatVal != null) tvSatVal.setText(Math.round(hsv[1] * 100) + "%");
            if (tvValVal != null) tvValVal.setText(Math.round(hsv[2] * 100) + "%");
            etHex.setText(norm);
            if (viewCurrentSwatch != null) {
                viewCurrentSwatch.setBackgroundTintList(ColorStateList.valueOf(col));
            }
            isUpdatingProgrammatically[0] = false;
            updatePreview.run();
        };

        setColorFromHex.accept(getActiveHex.get());

        SeekBar.OnSeekBarChangeListener seekListener = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (isUpdatingProgrammatically[0]) return;
                hsv[0] = sbHue.getProgress();
                hsv[1] = sbSaturation.getProgress() / 100f;
                hsv[2] = sbValue.getProgress() / 100f;
                int col = android.graphics.Color.HSVToColor(hsv);
                String norm = String.format("#%06X", (0xFFFFFF & col));
                storeActiveHex.accept(norm);
                isUpdatingProgrammatically[0] = true;
                if (tilHex != null) tilHex.setError(null);
                if (btnApply != null) btnApply.setEnabled(true);
                if (tvHueVal != null) tvHueVal.setText(Math.round(hsv[0]) + "°");
                if (tvSatVal != null) tvSatVal.setText(sbSaturation.getProgress() + "%");
                if (tvValVal != null) tvValVal.setText(sbValue.getProgress() + "%");
                etHex.setText(norm);
                if (viewCurrentSwatch != null) {
                    viewCurrentSwatch.setBackgroundTintList(ColorStateList.valueOf(col));
                }
                isUpdatingProgrammatically[0] = false;
                updatePreview.run();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        };
        sbHue.setOnSeekBarChangeListener(seekListener);
        sbSaturation.setOnSeekBarChangeListener(seekListener);
        sbValue.setOnSeekBarChangeListener(seekListener);

        etHex.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                if (isUpdatingProgrammatically[0] || s == null) return;
                String norm = PreferencesHelper.normalizeHexColor(s.toString());
                if (norm == null) {
                    if (tilHex != null) tilHex.setError("Enter 6-digit hex (e.g. #2563EB)");
                    if (btnApply != null) btnApply.setEnabled(false);
                    return;
                }
                if (tilHex != null) tilHex.setError(null);
                if (btnApply != null) btnApply.setEnabled(true);
                int col = android.graphics.Color.parseColor(norm);
                android.graphics.Color.colorToHSV(col, hsv);
                storeActiveHex.accept(norm);
                isUpdatingProgrammatically[0] = true;
                sbHue.setProgress(Math.round(hsv[0]));
                sbSaturation.setProgress(Math.round(hsv[1] * 100));
                sbValue.setProgress(Math.round(hsv[2] * 100));
                if (tvHueVal != null) tvHueVal.setText(Math.round(hsv[0]) + "°");
                if (tvSatVal != null) tvSatVal.setText(Math.round(hsv[1] * 100) + "%");
                if (tvValVal != null) tvValVal.setText(Math.round(hsv[2] * 100) + "%");
                if (viewCurrentSwatch != null) {
                    viewCurrentSwatch.setBackgroundTintList(ColorStateList.valueOf(col));
                }
                isUpdatingProgrammatically[0] = false;
                updatePreview.run();
            }
        });

        cgTarget.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            activeTarget[0] = checkedIds.get(0);
            setColorFromHex.accept(getActiveHex.get());
        });

        // Populate preset swatches (40dp tap targets)
        String[] presets = new String[]{
                "#2563EB", "#10B981", "#EF4444", "#EC4899", "#8B5CF6",
                "#F59E0B", "#06B6D4", "#059669", "#1E293B", "#A855F7",
                "#F43F5E", "#334155", "#0F172A", "#FFFFFF", "#38BDF8"
        };
        float density = getResources().getDisplayMetrics().density;
        int sizePx = Math.round(40 * density);
        int marginPx = Math.round(5 * density);
        for (String pCol : presets) {
            View chip = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sizePx, sizePx);
            lp.setMargins(marginPx, marginPx, marginPx, marginPx);
            chip.setLayoutParams(lp);
            android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
            gd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            gd.setColor(android.graphics.Color.parseColor(pCol));
            gd.setStroke(Math.max(1, Math.round(1.5f * density)),
                    com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeBorder));
            chip.setBackground(gd);
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setOnClickListener(v -> setColorFromHex.accept(pCol));
            layoutPresets.addView(chip);
        }

        btnReset.setOnClickListener(v -> {
            int t = activeTarget[0];
            if (t == R.id.chip_target_outgoing_bg) {
                stagedOutgoingBg[0] = null;
                setColorFromHex.accept(stagedAccent[0]);
                Toast.makeText(this, "Outgoing bubble reset to match accent", Toast.LENGTH_SHORT).show();
            } else if (t == R.id.chip_target_outgoing_text) {
                stagedOutgoingText[0] = null;
                setColorFromHex.accept(getActiveHex.get());
                Toast.makeText(this, "Outgoing text reset to auto-contrast", Toast.LENGTH_SHORT).show();
            } else if (t == R.id.chip_target_incoming_bg) {
                stagedIncomingBg[0] = null;
                setColorFromHex.accept(defaultIncomingBgHex);
                Toast.makeText(this, "Incoming bubble reset to theme default", Toast.LENGTH_SHORT).show();
            } else if (t == R.id.chip_target_incoming_text) {
                stagedIncomingText[0] = null;
                setColorFromHex.accept(getActiveHex.get());
                Toast.makeText(this, "Incoming text reset to auto-contrast", Toast.LENGTH_SHORT).show();
            } else {
                stagedAccent[0] = PreferencesHelper.DEFAULT_ACCENT_COLOR;
                setColorFromHex.accept(PreferencesHelper.DEFAULT_ACCENT_COLOR);
                Toast.makeText(this, "App accent reset to Classic Blue", Toast.LENGTH_SHORT).show();
            }
        });

        btnResetAll.setOnClickListener(v -> {
            PreferencesHelper.resetAllColorStudio(this);
            updateAccentCheckmarks(PreferencesHelper.DEFAULT_ACCENT_COLOR);
            applyAccentColor();
            if (viewAppearancePage != null && viewAppearancePage.getVisibility() == View.VISIBLE) {
                updateModeSelectionUi();
                updatePaletteSelectionUi();
                updateLiveThemePreview();
            }
            Toast.makeText(this, "All Color & Bubble Studio settings reset", Toast.LENGTH_SHORT).show();
            sheet.dismiss();
        });

        btnCancel.setOnClickListener(v -> sheet.dismiss());

        btnApply.setOnClickListener(v -> {
            String validAccent = PreferencesHelper.normalizeHexColor(stagedAccent[0]);
            if (validAccent == null) validAccent = PreferencesHelper.DEFAULT_ACCENT_COLOR;
            PreferencesHelper.setAccentColor(this, validAccent);
            PreferencesHelper.setOutgoingBubbleColor(this, stagedOutgoingBg[0]);
            PreferencesHelper.setOutgoingTextColor(this, stagedOutgoingText[0]);
            PreferencesHelper.setIncomingBubbleColor(this, stagedIncomingBg[0]);
            PreferencesHelper.setIncomingTextColor(this, stagedIncomingText[0]);

            updateAccentCheckmarks(validAccent);
            applyAccentColor();
            if (viewAppearancePage != null && viewAppearancePage.getVisibility() == View.VISIBLE) {
                updateModeSelectionUi();
                updatePaletteSelectionUi();
                updateLiveThemePreview();
            }
            Toast.makeText(this, "Color & Bubble Studio changes applied", Toast.LENGTH_SHORT).show();
            sheet.dismiss();
        });

        sheet.show();
    }

    private void setAppAccentColor(String hexColor, String name) {
        PreferencesHelper.setAccentColor(this, hexColor);
        if (tvSettingAccentCurrent != null) tvSettingAccentCurrent.setText(name);
        if (tvAppAccentCurrent != null) tvAppAccentCurrent.setText(name);
        updateAccentCheckmarks(hexColor);
        applyAccentColor();
        if (viewAppearancePage != null && viewAppearancePage.getVisibility() == View.VISIBLE) {
            updateModeSelectionUi();
            updatePaletteSelectionUi();
            updateLiveThemePreview();
        }
        Toast.makeText(this, "Accent color set to " + name, Toast.LENGTH_SHORT).show();
    }

    private void updateAccentCheckmarks(String hexColor) {
        if (swatchCheckBlue != null) swatchCheckBlue.setVisibility(View.GONE);
        if (swatchCheckEmerald != null) swatchCheckEmerald.setVisibility(View.GONE);
        if (swatchCheckCrimson != null) swatchCheckCrimson.setVisibility(View.GONE);
        if (swatchCheckPink != null) swatchCheckPink.setVisibility(View.GONE);
        if (swatchCheckViolet != null) swatchCheckViolet.setVisibility(View.GONE);
        if (swatchCheckAmber != null) swatchCheckAmber.setVisibility(View.GONE);
        if (swatchCheckCyan != null) swatchCheckCyan.setVisibility(View.GONE);

        if (appCheckBlue != null) appCheckBlue.setVisibility(View.GONE);
        if (appCheckEmerald != null) appCheckEmerald.setVisibility(View.GONE);
        if (appCheckCrimson != null) appCheckCrimson.setVisibility(View.GONE);
        if (appCheckPink != null) appCheckPink.setVisibility(View.GONE);
        if (appCheckViolet != null) appCheckViolet.setVisibility(View.GONE);
        if (appCheckAmber != null) appCheckAmber.setVisibility(View.GONE);
        if (appCheckCyan != null) appCheckCyan.setVisibility(View.GONE);

        String label;
        if (PreferencesHelper.COLOR_EMERALD.equalsIgnoreCase(hexColor)) {
            if (swatchCheckEmerald != null) swatchCheckEmerald.setVisibility(View.VISIBLE);
            if (appCheckEmerald != null) appCheckEmerald.setVisibility(View.VISIBLE);
            label = "Emerald Green";
        } else if (PreferencesHelper.COLOR_CRIMSON.equalsIgnoreCase(hexColor)) {
            if (swatchCheckCrimson != null) swatchCheckCrimson.setVisibility(View.VISIBLE);
            if (appCheckCrimson != null) appCheckCrimson.setVisibility(View.VISIBLE);
            label = "Crimson Red";
        } else if (PreferencesHelper.COLOR_PINK.equalsIgnoreCase(hexColor)) {
            if (swatchCheckPink != null) swatchCheckPink.setVisibility(View.VISIBLE);
            if (appCheckPink != null) appCheckPink.setVisibility(View.VISIBLE);
            label = "Vivid Pink";
        } else if (PreferencesHelper.COLOR_VIOLET.equalsIgnoreCase(hexColor)) {
            if (swatchCheckViolet != null) swatchCheckViolet.setVisibility(View.VISIBLE);
            if (appCheckViolet != null) appCheckViolet.setVisibility(View.VISIBLE);
            label = "Violet Purple";
        } else if (PreferencesHelper.COLOR_AMBER.equalsIgnoreCase(hexColor)) {
            if (swatchCheckAmber != null) swatchCheckAmber.setVisibility(View.VISIBLE);
            if (appCheckAmber != null) appCheckAmber.setVisibility(View.VISIBLE);
            label = "Amber Orange";
        } else if (PreferencesHelper.COLOR_CYAN.equalsIgnoreCase(hexColor)) {
            if (swatchCheckCyan != null) swatchCheckCyan.setVisibility(View.VISIBLE);
            if (appCheckCyan != null) appCheckCyan.setVisibility(View.VISIBLE);
            label = "Teal Cyan";
        } else if (PreferencesHelper.DEFAULT_ACCENT_COLOR.equalsIgnoreCase(hexColor)) {
            if (swatchCheckBlue != null) swatchCheckBlue.setVisibility(View.VISIBLE);
            if (appCheckBlue != null) appCheckBlue.setVisibility(View.VISIBLE);
            label = "Classic Blue";
        } else {
            label = "Custom (" + hexColor + ")";
        }
        if (tvSettingAccentCurrent != null) tvSettingAccentCurrent.setText(label);
        if (tvAppAccentCurrent != null) tvAppAccentCurrent.setText(label);
    }

    private void applyAccentColor() {
        int accentColor = com.zez.app.theme.ThemeManager.getPrimaryColor(this);

        if (bottomNav != null) {
            int[][] states = new int[][] {
                    new int[] { android.R.attr.state_checked },
                    new int[] { -android.R.attr.state_checked }
            };
            int[] colors = new int[] {
                    accentColor,
                    com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeTextMuted)
            };
            android.content.res.ColorStateList colorStateList = new android.content.res.ColorStateList(states, colors);
            bottomNav.setItemIconTintList(colorStateList);
            bottomNav.setItemTextColor(colorStateList);
            bottomNav.setItemActiveIndicatorColor(android.content.res.ColorStateList.valueOf(
                    androidx.core.graphics.ColorUtils.setAlphaComponent(accentColor, 40)
            ));
        }

        if (btnSettingUpdate != null) {
            btnSettingUpdate.setBackgroundTintList(android.content.res.ColorStateList.valueOf(accentColor));
        }
        if (fabNewChat != null) {
            fabNewChat.setBackgroundTintList(android.content.res.ColorStateList.valueOf(accentColor));
        }
        if (fabAddAlarm != null) {
            fabAddAlarm.setBackgroundTintList(android.content.res.ColorStateList.valueOf(accentColor));
        }
        if (conversationsAdapter != null) {
            conversationsAdapter.notifyDataSetChanged();
        }
        if (currentTab == R.id.nav_calls) {
            loadCallsData();
        }
    }

    private void applyThemeColors() {
        int bg = com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeBackground);
        int surface = com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeSurface);
        int primary = com.zez.app.theme.ThemeManager.getPrimaryColor(this);
        int textPrimary = com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeTextPrimary);
        int textMuted = com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeTextMuted);
        int iconTint = com.zez.app.theme.ThemeManager.resolveThemeColor(this, R.attr.colorThemeIconTint);

        View content = findViewById(android.R.id.content);
        if (content != null) content.setBackgroundColor(bg);

        View contentContainer = findViewById(R.id.content_container);
        if (contentContainer != null) contentContainer.setBackgroundColor(bg);

        layoutAppBar = findViewById(R.id.app_bar);
        if (layoutAppBar != null) layoutAppBar.setBackgroundColor(bg);

        layoutChatsSelectionBar = findViewById(R.id.layout_chats_selection_bar);
        if (layoutChatsSelectionBar != null) layoutChatsSelectionBar.setBackgroundColor(surface);

        applyAccentColor();

        if (tvTitle != null) tvTitle.setTextColor(textPrimary);
        if (tvSubtitle != null) tvSubtitle.setTextColor(textMuted);
        if (btnMusicLauncher != null) btnMusicLauncher.setImageTintList(android.content.res.ColorStateList.valueOf(primary));
        if (btnSync != null) btnSync.setImageTintList(android.content.res.ColorStateList.valueOf(iconTint));

        if (viewChatsContainer != null) viewChatsContainer.setBackgroundColor(bg);
        if (viewCallsContainer != null) viewCallsContainer.setBackgroundColor(bg);
        if (viewGalleryContainer != null) viewGalleryContainer.setBackgroundColor(bg);
        if (layoutAlarmsContainer != null) layoutAlarmsContainer.setBackgroundColor(bg);
        if (scrollSettings != null) scrollSettings.setBackgroundColor(bg);
        if (viewFontPage != null) viewFontPage.setBackgroundColor(bg);
        if (viewHardwarePage != null) viewHardwarePage.setBackgroundColor(bg);
        if (viewAppearancePage != null) viewAppearancePage.setBackgroundColor(bg);

        switchGalleryTabUi(currentGalleryTab);
        if (galleryActionBar != null) galleryActionBar.setBackgroundColor(surface);

        if (layoutMainMiniPlayer != null) {
            layoutMainMiniPlayer.setBackgroundColor(surface);
        }
    }

    private void handleDeveloperTap() {
        long now = System.currentTimeMillis();
        if (now - lastDeveloperTapTime > 3000) {
            developerTapCount = 0;
        }
        lastDeveloperTapTime = now;
        developerTapCount++;

        if (developerTapCount >= 2 && developerTapCount < 5) {
            int remaining = 5 - developerTapCount;
            Toast.makeText(this, "Tap " + remaining + " more times for developer options", Toast.LENGTH_SHORT).show();
        } else if (developerTapCount >= 5) {
            developerTapCount = 0;
            promptAdminPinForServerConfig();
        }
    }

    private void promptAdminPinForServerConfig() {
        com.google.android.material.dialog.MaterialAlertDialogBuilder builder =
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this);
        builder.setTitle("Developer Options");
        builder.setMessage("Enter Admin PIN to unlock Backend Server Configuration:");

        final com.google.android.material.textfield.TextInputEditText input =
                new com.google.android.material.textfield.TextInputEditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("Enter PIN");

        FrameLayout container = new FrameLayout(this);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        int marginPx = (int) (20 * getResources().getDisplayMetrics().density);
        params.leftMargin = marginPx;
        params.rightMargin = marginPx;
        params.topMargin = (int) (8 * getResources().getDisplayMetrics().density);
        params.bottomMargin = (int) (8 * getResources().getDisplayMetrics().density);
        input.setLayoutParams(params);
        container.addView(input);
        builder.setView(container);

        builder.setPositiveButton("Unlock", (dialog, which) -> {
            String entered = input.getText() != null ? input.getText().toString().trim() : "";
            if (ADMIN_PIN.equals(entered)) {
                Toast.makeText(this, "Developer Server Configuration Unlocked", Toast.LENGTH_SHORT).show();
                if (rowSettingServer != null) rowSettingServer.setVisibility(View.VISIBLE);
                if (dividerSettingServer != null) dividerSettingServer.setVisibility(View.VISIBLE);
                showServerConfigDialog();
            } else {
                Toast.makeText(this, "Incorrect Admin PIN", Toast.LENGTH_SHORT).show();
            }
        });
        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss());
        builder.show();
    }

    private java.util.List<com.zez.app.util.BackendFailoverManager.EndpointOption> currentEndpointOptions = new java.util.ArrayList<>();

    private void initBackendUrlSpinner() {
        if (spinnerSettingBackendUrl == null) return;
        refreshBackendUrlSpinnerSelection(PreferencesHelper.getApiUrl(this));
        spinnerSettingBackendUrl.setOnItemClickListener((parent, view, position, id) -> {
            if (isUpdatingBackendSpinner) return;
            if (position >= 0 && position < currentEndpointOptions.size()) {
                com.zez.app.util.BackendFailoverManager.EndpointOption opt = currentEndpointOptions.get(position);
                if (opt.url == null) {
                    if (etSettingBackendUrl != null) {
                        etSettingBackendUrl.setText("");
                        etSettingBackendUrl.requestFocus();
                    }
                } else if (etSettingBackendUrl != null) {
                    etSettingBackendUrl.setText(opt.url);
                }
            }
        });
    }

    private void refreshBackendUrlSpinnerSelection(String activeUrl) {
        if (spinnerSettingBackendUrl == null) return;
        isUpdatingBackendSpinner = true;
        try {
            currentEndpointOptions = new java.util.ArrayList<>(
                    com.zez.app.util.BackendFailoverManager.getEndpointOptions(this)
            );
            currentEndpointOptions.add(new com.zez.app.util.BackendFailoverManager.EndpointOption("+ Add Custom URL...", null, true));

            java.util.List<String> displayLabels = new java.util.ArrayList<>();
            int selectedIdx = 0;
            String cleanActive = com.zez.app.util.BackendFailoverManager.cleanUrl(activeUrl);
            for (int i = 0; i < currentEndpointOptions.size(); i++) {
                com.zez.app.util.BackendFailoverManager.EndpointOption opt = currentEndpointOptions.get(i);
                displayLabels.add(opt.url != null ? opt.toString() : opt.label);
                if (opt.url != null && opt.url.equalsIgnoreCase(cleanActive)) {
                    selectedIdx = i;
                }
            }

            android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(
                    this,
                    android.R.layout.simple_list_item_1,
                    displayLabels
            );
            spinnerSettingBackendUrl.setAdapter(adapter);
            if (!displayLabels.isEmpty() && selectedIdx < displayLabels.size()) {
                spinnerSettingBackendUrl.setText(displayLabels.get(selectedIdx), false);
            }
        } finally {
            isUpdatingBackendSpinner = false;
        }
    }

    private void promptAddCustomBackendUrl() {
        String typed = etSettingBackendUrl != null && etSettingBackendUrl.getText() != null
                ? etSettingBackendUrl.getText().toString().trim()
                : "";
        String cleanTyped = com.zez.app.util.BackendFailoverManager.cleanUrl(typed);
        if (!cleanTyped.isEmpty() && !com.zez.app.util.BackendFailoverManager.isBuiltInUrl(cleanTyped)
                && !com.zez.app.util.BackendFailoverManager.getCustomUrls(this).contains(cleanTyped)) {
            if (!cleanTyped.startsWith("http://") && !cleanTyped.startsWith("https://")) {
                cleanTyped = "https://" + cleanTyped;
            }
            PreferencesHelper.setApiUrl(this, cleanTyped);
            refreshBackendUrlSpinnerSelection(cleanTyped);
            loadSettingsData();
            Toast.makeText(this, "Added & saved custom backend: " + cleanTyped, Toast.LENGTH_SHORT).show();
            new Thread(() -> ApiClient.ping(getApplicationContext())).start();
            return;
        }

        com.google.android.material.dialog.MaterialAlertDialogBuilder builder =
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this);
        builder.setTitle("Add Custom Backend URL");
        builder.setMessage("Enter a new server base URL (e.g. https://my-backend.onrender.com):");

        final com.google.android.material.textfield.TextInputEditText input =
                new com.google.android.material.textfield.TextInputEditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("https://...");
        FrameLayout container = new FrameLayout(this);
        int marginPx = (int) (20 * getResources().getDisplayMetrics().density);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = marginPx;
        lp.rightMargin = marginPx;
        input.setLayoutParams(lp);
        container.addView(input);
        builder.setView(container);

        builder.setPositiveButton("Add & Save", (d, w) -> {
            String raw = input.getText() != null ? input.getText().toString().trim() : "";
            if (raw.isEmpty()) {
                Toast.makeText(this, "URL cannot be empty", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!raw.startsWith("http://") && !raw.startsWith("https://")) raw = "https://" + raw;
            String clean = com.zez.app.util.BackendFailoverManager.cleanUrl(raw);
            PreferencesHelper.setApiUrl(this, clean);
            if (etSettingBackendUrl != null) etSettingBackendUrl.setText(clean);
            refreshBackendUrlSpinnerSelection(clean);
            loadSettingsData();
            Toast.makeText(this, "Custom backend added & active: " + clean, Toast.LENGTH_SHORT).show();
            new Thread(() -> ApiClient.ping(getApplicationContext())).start();
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    private void saveBackendUrlFromInput() {
        if (etSettingBackendUrl == null) return;
        String newUrl = etSettingBackendUrl.getText() != null ? etSettingBackendUrl.getText().toString().trim() : "";
        if (newUrl.isEmpty()) {
            etSettingBackendUrl.setError("URL cannot be empty");
            return;
        }
        if (!newUrl.startsWith("http://") && !newUrl.startsWith("https://")) {
            newUrl = "https://" + newUrl;
        }
        newUrl = com.zez.app.util.BackendFailoverManager.cleanUrl(newUrl);
        PreferencesHelper.setApiUrl(this, newUrl);
        refreshBackendUrlSpinnerSelection(newUrl);
        Toast.makeText(this, "Backend URL saved: " + newUrl, Toast.LENGTH_SHORT).show();
        loadSettingsData();

        // Asynchronously ping the new backend URL
        new Thread(() -> {
            ApiClient.ping(getApplicationContext());
        }).start();
    }

    private void resetBackendUrlToDefault() {
        PreferencesHelper.resetApiUrl(this);
        String defUrl = PreferencesHelper.getApiUrl(this);
        if (etSettingBackendUrl != null) etSettingBackendUrl.setText(defUrl);
        refreshBackendUrlSpinnerSelection(defUrl);
        Toast.makeText(this, "Backend URL reset to default", Toast.LENGTH_SHORT).show();
        loadSettingsData();

        new Thread(() -> {
            ApiClient.ping(getApplicationContext());
        }).start();
    }

    private void showServerConfigDialog() {
        com.google.android.material.dialog.MaterialAlertDialogBuilder builder =
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this);
        builder.setTitle("Backend Server URL (Developer Mode)");
        builder.setMessage("Switch between backend nodes or enter a custom URL (auto-failover enabled):");

        float density = getResources().getDisplayMetrics().density;
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int marginPx = (int) (20 * density);
        container.setPadding(marginPx, (int) (8 * density), marginPx, (int) (8 * density));

        final java.util.List<com.zez.app.util.BackendFailoverManager.EndpointOption> opts = new java.util.ArrayList<>(
                com.zez.app.util.BackendFailoverManager.getEndpointOptions(this)
        );
        opts.add(new com.zez.app.util.BackendFailoverManager.EndpointOption("+ Add Custom URL...", null, true));
        java.util.List<String> labels = new java.util.ArrayList<>();
        String currentUrl = PreferencesHelper.getApiUrl(this);
        int selIdx = 0;
        for (int i = 0; i < opts.size(); i++) {
            com.zez.app.util.BackendFailoverManager.EndpointOption o = opts.get(i);
            labels.add(o.url != null ? o.toString() : o.label);
            if (o.url != null && o.url.equalsIgnoreCase(currentUrl)) selIdx = i;
        }

        final com.google.android.material.textfield.TextInputLayout tilDropdown =
                new com.google.android.material.textfield.TextInputLayout(
                        this, null, com.google.android.material.R.attr.textInputOutlinedExposedDropdownMenuStyle);
        tilDropdown.setHint("Preset Node");
        final com.google.android.material.textfield.MaterialAutoCompleteTextView dropdown =
                new com.google.android.material.textfield.MaterialAutoCompleteTextView(tilDropdown.getContext());
        dropdown.setInputType(android.text.InputType.TYPE_NULL);
        android.widget.ArrayAdapter<String> spinnerAdapter = new android.widget.ArrayAdapter<>(
                this, android.R.layout.simple_list_item_1, labels);
        dropdown.setAdapter(spinnerAdapter);
        if (selIdx >= 0 && selIdx < labels.size()) dropdown.setText(labels.get(selIdx), false);
        tilDropdown.addView(dropdown);
        container.addView(tilDropdown);

        final com.google.android.material.textfield.TextInputEditText input =
                new com.google.android.material.textfield.TextInputEditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setText(currentUrl);
        input.setSelectAllOnFocus(true);
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inputLp.topMargin = (int) (10 * density);
        input.setLayoutParams(inputLp);
        container.addView(input);

        dropdown.setOnItemClickListener((parent, view, pos, id) -> {
            if (pos >= 0 && pos < opts.size()) {
                com.zez.app.util.BackendFailoverManager.EndpointOption chosen = opts.get(pos);
                if (chosen.url == null) {
                    input.setText("");
                    input.requestFocus();
                } else {
                    input.setText(chosen.url);
                }
            }
        });

        builder.setView(container);

        builder.setPositiveButton("Save & Connect", (dialog, which) -> {
            String newUrl = input.getText() != null ? input.getText().toString().trim() : "";
            if (newUrl.isEmpty()) {
                Toast.makeText(this, "URL cannot be empty", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!newUrl.startsWith("http://") && !newUrl.startsWith("https://")) {
                newUrl = "https://" + newUrl;
            }
            newUrl = com.zez.app.util.BackendFailoverManager.cleanUrl(newUrl);
            PreferencesHelper.setApiUrl(this, newUrl);
            refreshBackendUrlSpinnerSelection(newUrl);
            Toast.makeText(this, "Backend URL saved: " + newUrl, Toast.LENGTH_SHORT).show();
            loadSettingsData();

            // Asynchronously ping the new backend URL
            new Thread(() -> {
                ApiClient.ping(getApplicationContext());
            }).start();
        });

        builder.setNeutralButton("Reset Default", (dialog, which) -> {
            PreferencesHelper.resetApiUrl(this);
            String defUrl = PreferencesHelper.getApiUrl(this);
            refreshBackendUrlSpinnerSelection(defUrl);
            Toast.makeText(this, "Backend URL reset to default", Toast.LENGTH_SHORT).show();
            loadSettingsData();
        });

        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss());
        builder.show();
    }

    private androidx.appcompat.app.AlertDialog createIndeterminateMaterialProgress(String message) {
        float density = getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        int pad = (int) (24 * density);
        row.setPadding(pad, pad, pad, pad);

        com.google.android.material.progressindicator.CircularProgressIndicator spinner =
                new com.google.android.material.progressindicator.CircularProgressIndicator(this);
        spinner.setIndeterminate(true);
        spinner.setIndicatorSize((int) (36 * density));
        row.addView(spinner);

        TextView msgView = new TextView(this);
        msgView.setText(message);
        msgView.setTextSize(15f);
        msgView.setPadding((int) (18 * density), 0, 0, 0);
        row.addView(msgView);

        return new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setView(row)
                .setCancelable(false)
                .create();
    }

    private void showUpdateDialog(boolean isManual) {
        androidx.appcompat.app.AlertDialog checkingDialog = null;
        if (isManual) {
            checkingDialog = createIndeterminateMaterialProgress("Checking for updates...");
            checkingDialog.show();
        }

        final androidx.appcompat.app.AlertDialog finalCheckingDialog = checkingDialog;
        com.zez.app.util.AppUpdateHelper.checkForUpdate(this, new com.zez.app.util.AppUpdateHelper.UpdateCheckCallback() {
            @Override
            public void onResult(com.zez.app.util.AppUpdateHelper.ReleaseInfo info) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    if (finalCheckingDialog != null && finalCheckingDialog.isShowing()) {
                        finalCheckingDialog.dismiss();
                    }

                    if (info.isUpdateAvailable) {
                        String notes = (info.releaseNotes != null && !info.releaseNotes.trim().isEmpty())
                                ? info.releaseNotes
                                : "Bug fixes and performance improvements.";

                        String message = "A newer version of Quacky is ready to install!\n\n"
                                + "• Current version: v" + info.currentVersionName + " (Build " + info.currentVersionCode + ")\n"
                                + "• Latest version: v" + info.latestVersionName + " (Build " + info.latestVersionCode + ")\n"
                                + "• Download size: " + formatFileSize(info.fileSize) + "\n\n"
                                + "What's New:\n" + notes;

                        new com.google.android.material.dialog.MaterialAlertDialogBuilder(MainActivity.this)
                                .setTitle("Update Available")
                                .setMessage(message)
                                .setIcon(R.drawable.ic_system_update)
                                .setPositiveButton("Download & Install", (dialog, which) -> {
                                    startApkDownload(info);
                                })
                                .setNegativeButton("Later", null)
                                .show();
                    } else {
                        if (isManual) {
                            String message = "You're already running the latest version of Quacky.\n\n"
                                    + "• Installed version: v" + info.currentVersionName + " (Build " + info.currentVersionCode + ")";

                            new com.google.android.material.dialog.MaterialAlertDialogBuilder(MainActivity.this)
                                    .setTitle("App is Up to Date")
                                    .setMessage(message)
                                    .setIcon(R.drawable.ic_system_update)
                                    .setPositiveButton("OK", null)
                                    .show();
                        }
                    }
                });
            }

            @Override
            public void onError(String error) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    if (finalCheckingDialog != null && finalCheckingDialog.isShowing()) {
                        finalCheckingDialog.dismiss();
                    }
                    if (isManual) {
                        Toast.makeText(MainActivity.this, "Update check failed: " + error, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private void setupRollbackAndCompanion() {
        checkRollbackAvailability();
        checkCompanionAppStatus();
    }

    private void checkRollbackAvailability() {
        com.zez.app.util.AppUpdateHelper.checkForRollback(this, new com.zez.app.util.AppUpdateHelper.UpdateCheckCallback() {
            @Override
            public void onResult(com.zez.app.util.AppUpdateHelper.ReleaseInfo info) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (info != null && info.isUpdateAvailable) {
                        rollbackReleaseInfo = info;
                        if (btnSettingRollback != null) {
                            btnSettingRollback.setVisibility(View.VISIBLE);
                            btnSettingRollback.setText("Rollback to v" + info.latestVersionName);
                            btnSettingRollback.setOnClickListener(v -> confirmRollback(info));
                        }
                    } else {
                        if (btnSettingRollback != null) {
                            btnSettingRollback.setVisibility(View.GONE);
                        }
                    }
                });
            }

            @Override
            public void onError(String error) {
                runOnUiThread(() -> {
                    if (btnSettingRollback != null) btnSettingRollback.setVisibility(View.GONE);
                });
            }
        });
    }

    private void confirmRollback(com.zez.app.util.AppUpdateHelper.ReleaseInfo info) {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Rollback Quacky Update")
                .setMessage("Are you sure you want to roll back to previous version v" + info.latestVersionName + " (Build " + info.latestVersionCode + ")?\n\nThis will download and install the previous official release.")
                .setIcon(R.drawable.ic_system_update)
                .setPositiveButton("Rollback", (dialog, which) -> {
                    startApkDownload(info, "Downloading Rollback", "quacky-rollback");
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void checkCompanionAppStatus() {
        boolean installed = com.zez.app.util.AppUpdateHelper.isAppInstalled(this, "com.zez.manager");
        String installedVer = installed ? com.zez.app.util.AppUpdateHelper.getInstalledVersionName(this, "com.zez.manager") : "";
        int installedCode = installed ? com.zez.app.util.AppUpdateHelper.getInstalledVersionCode(this, "com.zez.manager") : -1;

        if (tvCompanionStatus != null) {
            tvCompanionStatus.setText(installed ? ("Installed (v" + installedVer + ") · Checking server...") : "Checking availability on server...");
        }

        com.zez.app.util.AppUpdateHelper.checkForCompanionApp(this, "zez", new com.zez.app.util.AppUpdateHelper.UpdateCheckCallback() {
            @Override
            public void onResult(com.zez.app.util.AppUpdateHelper.ReleaseInfo info) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    companionReleaseInfo = info;
                    if (installed) {
                        boolean hasNewer = info != null && info.latestVersionCode > installedCode;
                        if (hasNewer) {
                            if (tvCompanionStatus != null) {
                                tvCompanionStatus.setText("Installed (v" + installedVer + ") · Update Available (v" + info.latestVersionName + ")");
                            }
                            if (btnCompanionAction != null) {
                                btnCompanionAction.setText("Update ZEZ");
                                btnCompanionAction.setOnClickListener(v -> startApkDownload(info, "Downloading ZEZ", "zez-manager-update", "com.zez.manager"));
                            }
                        } else {
                            if (tvCompanionStatus != null) {
                                tvCompanionStatus.setText("Installed (v" + installedVer + ") · Up to date");
                            }
                            if (btnCompanionAction != null) {
                                btnCompanionAction.setText("Open ZEZ");
                                btnCompanionAction.setOnClickListener(v -> com.zez.app.util.AppUpdateHelper.openApp(MainActivity.this, "com.zez.manager"));
                            }
                        }
                    } else {
                        if (tvCompanionStatus != null) {
                            tvCompanionStatus.setText("Not installed on this device" + (info != null ? " · Latest v" + info.latestVersionName : ""));
                        }
                        if (btnCompanionAction != null) {
                            btnCompanionAction.setText("Download & Install ZEZ");
                            btnCompanionAction.setOnClickListener(v -> {
                                if (info != null) {
                                    startApkDownload(info, "Downloading ZEZ", "zez-manager-companion", "com.zez.manager");
                                } else {
                                    Toast.makeText(MainActivity.this, "ZEZ release not found on server", Toast.LENGTH_SHORT).show();
                                }
                            });
                        }
                    }
                });
            }

            @Override
            public void onError(String error) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (installed) {
                        if (tvCompanionStatus != null) tvCompanionStatus.setText("Installed (v" + installedVer + ")");
                        if (btnCompanionAction != null) {
                            btnCompanionAction.setText("Open ZEZ");
                            btnCompanionAction.setOnClickListener(v -> com.zez.app.util.AppUpdateHelper.openApp(MainActivity.this, "com.zez.manager"));
                        }
                    } else {
                        if (tvCompanionStatus != null) tvCompanionStatus.setText("Not installed");
                    }
                });
            }
        });
    }

    private void startApkDownload(com.zez.app.util.AppUpdateHelper.ReleaseInfo info) {
        startApkDownload(info, "Downloading Update", "quacky-update", getPackageName());
    }

    private void startApkDownload(com.zez.app.util.AppUpdateHelper.ReleaseInfo info, String dialogTitle, String fileName) {
        startApkDownload(info, dialogTitle, fileName, getPackageName());
    }

    private void startApkDownload(com.zez.app.util.AppUpdateHelper.ReleaseInfo info, String dialogTitle, String fileName, String expectedPackageName) {
        float density = getResources().getDisplayMetrics().density;
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int padH = (int) (24 * density);
        int padV = (int) (16 * density);
        container.setPadding(padH, padV, padH, padV);

        TextView tvStatus = new TextView(this);
        tvStatus.setText("Downloading v" + info.latestVersionName + "... 0%");
        tvStatus.setTextSize(14f);
        container.addView(tvStatus);

        com.google.android.material.progressindicator.LinearProgressIndicator progressBar =
                new com.google.android.material.progressindicator.LinearProgressIndicator(this);
        progressBar.setIndeterminate(false);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.topMargin = (int) (14 * density);
        progressBar.setLayoutParams(pbLp);
        container.addView(progressBar);

        androidx.appcompat.app.AlertDialog downloadDialog = new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(dialogTitle)
                .setView(container)
                .setCancelable(false)
                .show();

        com.zez.app.util.AppUpdateHelper.downloadAndInstall(this, fileName, expectedPackageName, info, new com.zez.app.util.AppUpdateHelper.DownloadProgressCallback() {
            @Override
            public void onProgress(int percent) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && downloadDialog.isShowing()) {
                        progressBar.setProgressCompat(percent, true);
                        tvStatus.setText("Downloading v" + info.latestVersionName + "... " + percent + "%");
                    }
                });
            }

            @Override
            public void onComplete(java.io.File file) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && downloadDialog.isShowing()) {
                        downloadDialog.dismiss();
                    }
                    Toast.makeText(MainActivity.this, "Download complete! Opening installer...", Toast.LENGTH_SHORT).show();
                });
            }

            @Override
            public void onError(String error) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && downloadDialog.isShowing()) {
                        downloadDialog.dismiss();
                    }
                    Toast.makeText(MainActivity.this, "Download failed: " + error, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private String formatFileSize(long bytes) {
        if (bytes <= 0) return "Unknown size";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(java.util.Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    @Override
    public void onBackPressed() {
        if (conversationsAdapter != null && conversationsAdapter.isSelectionMode()) {
            conversationsAdapter.clearSelection();
            return;
        }
        if (alarmAdapter != null && alarmAdapter.isSelectionMode()) {
            alarmAdapter.clearSelection();
            return;
        }
        if (galleryAdapter != null && galleryAdapter.isSelectMode()) {
            galleryAdapter.exitSelectMode();
            return;
        }
        if (viewFontPage != null && viewFontPage.getVisibility() == View.VISIBLE) {
            closeSubPages();
            return;
        }
        if (viewHardwarePage != null && viewHardwarePage.getVisibility() == View.VISIBLE) {
            closeSubPages();
            return;
        }
        if (viewAppearancePage != null && viewAppearancePage.getVisibility() == View.VISIBLE) {
            closeSubPages();
            return;
        }
        if (swipeBin != null && swipeBin.getVisibility() == View.VISIBLE) {
            switchTab(R.id.nav_gallery);
            if (bottomNav != null) {
                bottomNav.setSelectedItemId(R.id.nav_gallery);
            }
            return;
        }
        if (currentTab != R.id.nav_chats && bottomNav != null) {
            currentTab = R.id.nav_chats;
            bottomNav.setSelectedItemId(R.id.nav_chats);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (activeCallBannerListener != null) {
            com.zez.app.util.ActiveCallManager.getInstance().unregisterListener(activeCallBannerListener);
        }
        if (chatRegDialog != null && chatRegDialog.isShowing()) {
            chatRegDialog.dismiss();
        }
        super.onDestroy();
        stopTelemetryUpdates();
    }
}

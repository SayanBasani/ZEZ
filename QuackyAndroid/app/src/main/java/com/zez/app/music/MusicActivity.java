package com.zez.app.music;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.bumptech.glide.Glide;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.zez.app.R;
import com.zez.app.music.adapter.ActiveDownloadAdapter;
import com.zez.app.music.adapter.MusicAdapter;
import com.zez.app.music.adapter.MusicSuggestionAdapter;
import com.zez.app.music.download.DownloadTask;
import com.zez.app.music.download.MusicDownloadHelper;
import com.zez.app.music.download.MusicDownloadManager;
import com.zez.app.music.model.MusicTrack;
import com.zez.app.music.player.MusicPlayerManager;
import com.zez.app.music.player.MusicPlayerService;
import com.zez.app.music.ui.YMusicDialogs;
import com.zez.app.music.util.MusicHistoryManager;
import com.zez.app.music.util.MusicPlaylistManager;
import com.zez.app.music.util.YouTubeApiHelper;

import java.util.List;
import java.util.Locale;

public class MusicActivity extends AppCompatActivity implements MusicPlayerManager.PlayerListener {

    private DrawerLayout drawerMusic;
    private ImageButton btnMusicMenu;
    private ImageButton btnBack;
    private ImageButton btnSearchToggle;
    private LinearLayout layoutSearchBox;
    private EditText etSearch;
    private ImageButton btnSearchClear;

    private TextView tvMusicMainTitle;
    private TextView tvMusicModeBadge;
    private TextView chipTrending;
    private TextView chipYtMusic;
    private TextView chipTopTracks;
    private TextView chipViral;
    private TextView chipRecommended;
    private TextView chipMoods;
    private TextView chipCharts;
    private TextView chipPlaylists;
    private TextView chipDownloads;
    private TextView chipHistory;
    private TextView activeChip;

    private View drawerItemYtMusic;
    private View drawerItemViral;
    private TextView tvDrawerCacheLabel;
    private String currentContinuationToken = null;
    private boolean isLoadingMore = false;
    private boolean isYtMusicMode = false;

    // History Header
    private View layoutHistoryHeader;
    private TextView tvHistoryCount;
    private TextView btnClearPlaybackHistory;

    // Downloads Sub-Tabs
    private View layoutDownloadsSubtabs;
    private TextView btnSubtabDownloading;
    private TextView btnSubtabCompleted;
    private ActiveDownloadAdapter activeDownloadAdapter;
    private boolean isViewingDownloadingSubtab = false;

    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvTracks;
    private RecyclerView rvSuggestions;
    private ProgressBar pbLoading;
    private LinearLayout layoutEmpty;
    private TextView tvEmptyTitle;
    private TextView tvEmptySubtitle;

    // Mini Player
    private View cardMiniPlayer;
    private ImageView ivMiniThumb;
    private TextView tvMiniTitle;
    private TextView tvMiniArtist;
    private ImageButton btnMiniPlayPause;
    private ImageButton btnMiniNext;
    private ImageButton btnMiniClose;
    private ProgressBar pbMiniProgress;

    // Full Player BottomSheet references
    private BottomSheetDialog playerSheetDialog;
    private TextView btnModeAudio;
    private TextView btnModeVideo;
    private FrameLayout layoutPlayerVideoContainer;
    private View layoutVideoStagePills;
    private TextView btnVideoFitFill;
    private TextView tvVideoQualityPill;
    private ImageButton btnVideoFullscreen;
    private ImageButton btnPlayerQueueTop;
    private ImageButton btnPlayerMore;
    private View btnPlayerQueueBtn;
    private ImageView ivPlayerArt;
    private TextView tvPlayerTitle;
    private TextView tvPlayerArtist;
    private TextView tvUpNextTeaser;
    private TextView tvPlayerSleepBadge;
    private SeekBar sbPlayerProgress;
    private TextView tvPlayerCurrentTime;
    private TextView tvPlayerTotalTime;
    private FloatingActionButton fabPlayerPlayPause;
    private ImageButton btnPlayerPrev;
    private ImageButton btnPlayerNext;
    private View btnPlayerRew10;
    private View btnPlayerFwd10;
    private ImageButton btnPlayerShuffle;
    private ImageButton btnPlayerRepeat;
    private TextView btnPlayerEq;
    private TextView btnPlayerSpeed;
    private TextView btnPlayerLyrics;
    private TextView btnPlayerSleep;
    private TextView btnPlayerAddPlaylist;
    private View btnPlayerDownload;
    private boolean isUserSeeking = false;

    private MusicAdapter musicAdapter;
    private MusicSuggestionAdapter suggestionAdapter;
    private final Handler searchDebounceHandler = new Handler(Looper.getMainLooper());
    private Runnable searchDebounceRunnable;
    private boolean isSelectingSuggestion = false;
    private volatile boolean suppressSuggestions = false;
    private boolean isSearchResultMode = false;
    private String currentCategory = "Trending";

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(com.zez.app.theme.ThemeManager.wrapContext(newBase));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        com.zez.app.theme.ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_music);

        MusicPlayerManager.getInstance().init(this);

        initViews();
        applyThemeColors();
        setupListeners();
        setupRecyclerViews();

        // Load default category
        selectCategory(chipTrending, "Trending");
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

        View appBar = findViewById(R.id.app_bar_music);
        if (appBar != null) appBar.setBackgroundColor(surface);

        View drawerNav = findViewById(R.id.nav_drawer_content);
        if (drawerNav != null) drawerNav.setBackgroundColor(surface);

        if (cardMiniPlayer != null) cardMiniPlayer.setBackgroundColor(surface);
        if (btnMusicMenu != null) btnMusicMenu.setImageTintList(android.content.res.ColorStateList.valueOf(iconTint));
        if (btnBack != null) btnBack.setImageTintList(android.content.res.ColorStateList.valueOf(iconTint));
        if (btnSearchToggle != null) btnSearchToggle.setImageTintList(android.content.res.ColorStateList.valueOf(iconTint));
        if (tvMusicMainTitle != null) tvMusicMainTitle.setTextColor(textPrimary);
    }

    private void initViews() {
        drawerMusic = findViewById(R.id.drawer_music);
        btnMusicMenu = findViewById(R.id.btn_music_menu);
        btnBack = findViewById(R.id.btn_music_back);
        btnSearchToggle = findViewById(R.id.btn_music_search_toggle);
        layoutSearchBox = findViewById(R.id.layout_music_search_box);
        etSearch = findViewById(R.id.et_music_search);
        btnSearchClear = findViewById(R.id.btn_music_search_clear);

        tvMusicMainTitle = findViewById(R.id.tv_music_main_title);
        tvMusicModeBadge = findViewById(R.id.tv_music_mode_badge);

        chipTrending = findViewById(R.id.chip_cat_trending);
        chipYtMusic = findViewById(R.id.chip_cat_yt_music);
        chipTopTracks = findViewById(R.id.chip_cat_top_tracks);
        chipViral = findViewById(R.id.chip_cat_viral);
        chipRecommended = findViewById(R.id.chip_cat_recommended);
        chipMoods = findViewById(R.id.chip_cat_moods);
        chipCharts = findViewById(R.id.chip_cat_charts);
        chipPlaylists = findViewById(R.id.chip_cat_playlists);
        chipDownloads = findViewById(R.id.chip_cat_downloads);
        chipHistory = findViewById(R.id.chip_cat_history);

        drawerItemYtMusic = findViewById(R.id.drawer_item_yt_music);
        drawerItemViral = findViewById(R.id.drawer_item_viral);
        tvDrawerCacheLabel = findViewById(R.id.tv_drawer_cache_label);

        swipeRefresh = findViewById(R.id.swipe_music);
        rvTracks = findViewById(R.id.rv_music_tracks);
        rvSuggestions = findViewById(R.id.rv_music_suggestions);
        pbLoading = findViewById(R.id.pb_music_loading);
        layoutEmpty = findViewById(R.id.layout_music_empty);
        tvEmptyTitle = findViewById(R.id.tv_music_empty_title);
        tvEmptySubtitle = findViewById(R.id.tv_music_empty_subtitle);

        // Downloads Sub-Tabs
        layoutDownloadsSubtabs = findViewById(R.id.layout_downloads_subtabs);
        btnSubtabDownloading = findViewById(R.id.btn_subtab_downloading);
        btnSubtabCompleted = findViewById(R.id.btn_subtab_completed);

        // History Header
        layoutHistoryHeader = findViewById(R.id.layout_history_header);
        tvHistoryCount = findViewById(R.id.tv_history_count);
        btnClearPlaybackHistory = findViewById(R.id.btn_clear_playback_history);

        // Mini player
        cardMiniPlayer = findViewById(R.id.card_mini_player);
        ivMiniThumb = findViewById(R.id.iv_mini_thumb);
        tvMiniTitle = findViewById(R.id.tv_mini_title);
        tvMiniArtist = findViewById(R.id.tv_mini_artist);
        btnMiniPlayPause = findViewById(R.id.btn_mini_play_pause);
        btnMiniNext = findViewById(R.id.btn_mini_next);
        btnMiniClose = findViewById(R.id.btn_mini_close);
        pbMiniProgress = findViewById(R.id.pb_mini_progress);
    }

    private void setupListeners() {
        if (btnMusicMenu != null) {
            btnMusicMenu.setOnClickListener(v -> {
                if (drawerMusic != null) {
                    updateDrawerCacheLabel();
                    drawerMusic.openDrawer(GravityCompat.START);
                }
            });
        }

        btnBack.setOnClickListener(v -> {
            if (drawerMusic != null && drawerMusic.isDrawerOpen(GravityCompat.START)) {
                drawerMusic.closeDrawers();
            } else {
                navigateBackToChat();
            }
        });

        // YMusic Navigation Drawer items
        setupDrawerItem(R.id.drawer_item_trending, chipTrending, "Trending");
        setupDrawerItem(R.id.drawer_item_top_tracks, chipTopTracks, "Top tracks");
        setupDrawerItem(R.id.drawer_item_recommended, chipRecommended, "Recommended");
        setupDrawerItem(R.id.drawer_item_charts, chipCharts, "Charts");
        setupDrawerItem(R.id.drawer_item_playlists, chipPlaylists, "Playlists");
        setupDrawerItem(R.id.drawer_item_downloads, chipDownloads, "Downloads");
        setupDrawerItem(R.id.drawer_item_history, chipHistory, "History");

        View drawerEq = findViewById(R.id.drawer_item_equalizer);
        if (drawerEq != null) {
            drawerEq.setOnClickListener(v -> {
                if (drawerMusic != null) drawerMusic.closeDrawers();
                YMusicDialogs.showEqualizerSheet(this);
            });
        }
        View drawerSpeed = findViewById(R.id.drawer_item_speed_pitch);
        if (drawerSpeed != null) {
            drawerSpeed.setOnClickListener(v -> {
                if (drawerMusic != null) drawerMusic.closeDrawers();
                YMusicDialogs.showSpeedPitchSheet(this);
            });
        }
        View drawerSleep = findViewById(R.id.drawer_item_sleep_timer);
        if (drawerSleep != null) {
            drawerSleep.setOnClickListener(v -> {
                if (drawerMusic != null) drawerMusic.closeDrawers();
                showSleepTimerDialog();
            });
        }
        View drawerClearCache = findViewById(R.id.drawer_item_clear_cache);
        if (drawerClearCache != null) {
            drawerClearCache.setOnClickListener(v -> {
                MusicPlayerService.clearMediaCache(this);
                updateDrawerCacheLabel();
                Toast.makeText(this, "Stream cache cleared", Toast.LENGTH_SHORT).show();
            });
        }

        View drawerBackApp = findViewById(R.id.drawer_item_back_app);
        if (drawerBackApp != null) {
            drawerBackApp.setOnClickListener(v -> {
                if (drawerMusic != null) drawerMusic.closeDrawers();
                navigateBackToChat();
            });
        }

        btnSearchToggle.setOnClickListener(v -> {
            if (layoutSearchBox.getVisibility() == View.VISIBLE) {
                layoutSearchBox.setVisibility(View.GONE);
                rvSuggestions.setVisibility(View.GONE);
                hideKeyboard();
            } else {
                layoutSearchBox.setVisibility(View.VISIBLE);
                etSearch.requestFocus();
                showKeyboard();
                showRecentSearchSuggestions();
            }
        });

        btnSearchClear.setOnClickListener(v -> {
            etSearch.setText("");
            showRecentSearchSuggestions();
        });

        etSearch.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus && etSearch.getText().toString().trim().length() <= 1) {
                showRecentSearchSuggestions();
            }
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                btnSearchClear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                if (isSelectingSuggestion) {
                    rvSuggestions.setVisibility(View.GONE);
                    return;
                }
                suppressSuggestions = false;
                if (s.length() > 1) {
                    if (searchDebounceRunnable != null) {
                        searchDebounceHandler.removeCallbacks(searchDebounceRunnable);
                    }
                    searchDebounceRunnable = () -> fetchSuggestions(s.toString());
                    searchDebounceHandler.postDelayed(searchDebounceRunnable, 300);
                } else {
                    showRecentSearchSuggestions();
                }
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE ||
                    (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                String q = etSearch.getText().toString().trim();
                if (!q.isEmpty()) {
                    suppressSuggestions = true;
                    searchDebounceHandler.removeCallbacksAndMessages(null);
                    rvSuggestions.setVisibility(View.GONE);
                    etSearch.clearFocus();
                    hideKeyboard();
                    performSearch(q);
                }
                return true;
            }
            return false;
        });

        chipTrending.setOnClickListener(v -> selectCategory(chipTrending, "Trending"));
        if (chipYtMusic != null) {
            chipYtMusic.setOnClickListener(v -> selectCategory(chipYtMusic, "YT Music"));
        }
        chipTopTracks.setOnClickListener(v -> selectCategory(chipTopTracks, "Top tracks"));
        if (chipViral != null) {
            chipViral.setOnClickListener(v -> selectCategory(chipViral, "Viral 50"));
        }
        chipRecommended.setOnClickListener(v -> selectCategory(chipRecommended, "Recommended"));
        if (chipMoods != null) {
            chipMoods.setOnClickListener(v -> selectCategory(chipMoods, "Moods & Chill"));
        }
        chipCharts.setOnClickListener(v -> selectCategory(chipCharts, "Charts"));
        if (chipPlaylists != null) {
            chipPlaylists.setOnClickListener(v -> selectCategory(chipPlaylists, "Playlists"));
        }
        chipDownloads.setOnClickListener(v -> selectCategory(chipDownloads, "Downloads"));
        if (chipHistory != null) {
            chipHistory.setOnClickListener(v -> selectCategory(chipHistory, "History"));
        }

        if (drawerItemYtMusic != null) {
            drawerItemYtMusic.setOnClickListener(v -> switchMode(true));
        }
        if (drawerItemViral != null) {
            drawerItemViral.setOnClickListener(v -> {
                if (drawerMusic != null) drawerMusic.closeDrawers();
                if (chipViral != null) {
                    selectCategory(chipViral, "Viral 50");
                } else {
                    selectCategory(chipTrending, "Viral 50");
                }
            });
        }

        // Infinite Scrolling on rvTracks
        rvTracks.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@androidx.annotation.NonNull RecyclerView recyclerView, int dx, int dy) {
                if (dy > 0) { // Scrolling down
                    LinearLayoutManager lm = (LinearLayoutManager) recyclerView.getLayoutManager();
                    if (lm != null && !isLoadingMore && currentContinuationToken != null && !currentContinuationToken.isEmpty()) {
                        int visibleCount = lm.getChildCount();
                        int totalCount = lm.getItemCount();
                        int firstVisible = lm.findFirstVisibleItemPosition();
                        if ((visibleCount + firstVisible) >= totalCount - 4 && totalCount >= 10) {
                            loadMoreTracks();
                        }
                    }
                }
            }
        });

        if (btnClearPlaybackHistory != null) {
            btnClearPlaybackHistory.setOnClickListener(v -> {
                new MaterialAlertDialogBuilder(this)
                        .setTitle("Clear Playback History")
                        .setMessage("Are you sure you want to clear your recently played songs?")
                        .setPositiveButton("Clear", (dialog, which) -> {
                            MusicHistoryManager.clearPlaybackHistory(this);
                            loadPlaybackHistory();
                            Toast.makeText(this, "Playback history cleared", Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }

        swipeRefresh.setOnRefreshListener(() -> {
            if ("Downloads".equalsIgnoreCase(currentCategory)) {
                if (isViewingDownloadingSubtab) {
                    refreshDownloadingList();
                } else {
                    loadCompletedDownloads();
                }
            } else if ("History".equalsIgnoreCase(currentCategory)) {
                loadPlaybackHistory();
            } else if (isSearchResultMode && etSearch != null && !etSearch.getText().toString().trim().isEmpty()) {
                performSearch(etSearch.getText().toString().trim());
            } else {
                loadCategoryMusic(currentCategory, true);
            }
        });

        // Mini player click opens full player
        View.OnClickListener openPlayerSheetListener = v -> showPlayerBottomSheet();
        cardMiniPlayer.setOnClickListener(openPlayerSheetListener);
        if (tvMiniTitle != null) tvMiniTitle.setOnClickListener(openPlayerSheetListener);
        if (tvMiniArtist != null) tvMiniArtist.setOnClickListener(openPlayerSheetListener);
        if (ivMiniThumb != null) ivMiniThumb.setOnClickListener(openPlayerSheetListener);
        btnMiniPlayPause.setOnClickListener(v -> MusicPlayerManager.getInstance().togglePlayPause());
        btnMiniNext.setOnClickListener(v -> MusicPlayerManager.getInstance().next());
        if (btnMiniClose != null) {
            btnMiniClose.setOnClickListener(v -> {
                MusicPlayerManager.getInstance().stop();
                if (cardMiniPlayer != null) cardMiniPlayer.setVisibility(View.GONE);
            });
        }

        // Downloads Sub-Tabs clicks
        if (btnSubtabDownloading != null) {
            btnSubtabDownloading.setOnClickListener(v -> switchDownloadsSubtab(true));
        }
        if (btnSubtabCompleted != null) {
            btnSubtabCompleted.setOnClickListener(v -> switchDownloadsSubtab(false));
        }
    }

    private void setupRecyclerViews() {
        musicAdapter = new MusicAdapter(this, (track, position) -> {
            if (isSearchResultMode) {
                // Exact single-track selection: never auto-advance into alternate versions of the same song
                MusicPlayerManager.getInstance().playTrack(track);
            } else if ("Downloads".equalsIgnoreCase(currentCategory) || "History".equalsIgnoreCase(currentCategory)) {
                MusicPlayerManager.getInstance().playQueue(musicAdapter.getTracks(), position);
            } else {
                List<MusicTrack> deduped = com.zez.app.music.util.MusicRecommendationEngine.deduplicateBySongTitle(musicAdapter.getTracks());
                int idx = deduped.indexOf(track);
                if (idx < 0) {
                    deduped.add(0, track);
                    idx = 0;
                }
                MusicPlayerManager.getInstance().playQueue(deduped, idx);
            }
            showPlayerBottomSheet();
        });

        activeDownloadAdapter = new ActiveDownloadAdapter(this, task -> {
            MusicDownloadManager.getInstance().cancelDownload(task.getVideoId());
            Toast.makeText(this, "Download cancelled", Toast.LENGTH_SHORT).show();
        });

        rvTracks.setLayoutManager(new LinearLayoutManager(this));
        rvTracks.setAdapter(musicAdapter);

        suggestionAdapter = new MusicSuggestionAdapter(new MusicSuggestionAdapter.OnSuggestionClickListener() {
            @Override
            public void onSuggestionClick(String query) {
                isSelectingSuggestion = true;
                suppressSuggestions = true;
                searchDebounceHandler.removeCallbacksAndMessages(null);
                etSearch.setText(query);
                etSearch.setSelection(query.length());
                rvSuggestions.setVisibility(View.GONE);
                etSearch.clearFocus();
                hideKeyboard();
                performSearch(query);
                isSelectingSuggestion = false;
            }

            @Override
            public void onClearHistoryClick() {
                MusicHistoryManager.clearSearchHistory(MusicActivity.this);
                rvSuggestions.setVisibility(View.GONE);
                Toast.makeText(MusicActivity.this, "Search history cleared", Toast.LENGTH_SHORT).show();
            }
        });
        rvSuggestions.setLayoutManager(new LinearLayoutManager(this));
        rvSuggestions.setAdapter(suggestionAdapter);
    }

    private void selectCategory(TextView chip, String category) {
        if (activeChip != null) {
            activeChip.setTextColor(ContextCompat.getColor(this, R.color.theme_text_secondary));
            activeChip.setBackgroundResource(R.drawable.bg_mode_toggle_normal);
        }
        activeChip = chip;
        activeChip.setTextColor(ContextCompat.getColor(this, android.R.color.white));
        activeChip.setBackgroundResource(R.drawable.bg_mode_toggle_active);

        this.isSearchResultMode = false;
        if (musicAdapter != null) musicAdapter.setSearchResultMode(false);
        this.currentCategory = category;
        if ("Downloads".equalsIgnoreCase(category)) {
            if (layoutDownloadsSubtabs != null) layoutDownloadsSubtabs.setVisibility(View.VISIBLE);
            if (layoutHistoryHeader != null) layoutHistoryHeader.setVisibility(View.GONE);
            loadDownloads();
        } else if ("Playlists".equalsIgnoreCase(category)) {
            if (layoutDownloadsSubtabs != null) layoutDownloadsSubtabs.setVisibility(View.GONE);
            if (layoutHistoryHeader != null) layoutHistoryHeader.setVisibility(View.GONE);
            rvTracks.setAdapter(musicAdapter);
            loadLocalPlaylistsFeed();
        } else if ("History".equalsIgnoreCase(category)) {
            if (layoutDownloadsSubtabs != null) layoutDownloadsSubtabs.setVisibility(View.GONE);
            if (layoutHistoryHeader != null) layoutHistoryHeader.setVisibility(View.VISIBLE);
            rvTracks.setAdapter(musicAdapter);
            loadPlaybackHistory();
        } else {
            if (layoutDownloadsSubtabs != null) layoutDownloadsSubtabs.setVisibility(View.GONE);
            if (layoutHistoryHeader != null) layoutHistoryHeader.setVisibility(View.GONE);
            rvTracks.setAdapter(musicAdapter);
            loadCategoryMusic(category, false);
        }
    }

    private void loadLocalPlaylistsFeed() {
        pbLoading.setVisibility(View.GONE);
        swipeRefresh.setRefreshing(false);
        List<MusicPlaylistManager.MusicPlaylist> pls = MusicPlaylistManager.getPlaylists(this);
        if (pls.isEmpty()) {
            musicAdapter.setTracks(null);
            showEmpty("No playlists yet", "Tap ⋮ on any track and choose \"Add to playlist\" to organize your songs.");
            return;
        }
        String[] labels = new String[pls.size()];
        for (int i = 0; i < pls.size(); i++) {
            int cnt = pls.get(i).tracks != null ? pls.get(i).tracks.size() : 0;
            labels[i] = pls.get(i).name + " (" + cnt + " songs)";
        }
        layoutEmpty.setVisibility(View.GONE);
        MusicPlaylistManager.MusicPlaylist activePl = pls.get(0);
        if (activePl.tracks == null || activePl.tracks.isEmpty()) {
            showEmpty(activePl.name + " is empty", "Add songs using the ⋮ track menu.");
            musicAdapter.setTracks(null);
        } else {
            musicAdapter.setTracks(activePl.tracks);
        }
        if (pls.size() > 1) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Your Playlists")
                    .setItems(labels, (d, idx) -> {
                        MusicPlaylistManager.MusicPlaylist chosen = pls.get(idx);
                        if (chosen.tracks != null && !chosen.tracks.isEmpty()) {
                            layoutEmpty.setVisibility(View.GONE);
                            musicAdapter.setTracks(chosen.tracks);
                        } else {
                            musicAdapter.setTracks(null);
                            showEmpty(chosen.name + " is empty", "Add songs using the ⋮ menu.");
                        }
                    })
                    .setNeutralButton("Manage", (d, w) -> {
                        new MaterialAlertDialogBuilder(this)
                                .setTitle("Delete a Playlist")
                                .setItems(labels, (d2, delIdx) -> {
                                    MusicPlaylistManager.deletePlaylist(this, pls.get(delIdx).id);
                                    loadLocalPlaylistsFeed();
                                })
                                .setNegativeButton("Close", null)
                                .show();
                    })
                    .setNegativeButton("Close", null)
                    .show();
        }
    }

    private void loadCategoryMusic(String category, boolean forceRefresh) {
        currentContinuationToken = null;
        if (!forceRefresh) {
            List<MusicTrack> cached = YouTubeApiHelper.getInstance().getCachedFeedSync(this, category);
            if (!cached.isEmpty()) {
                pbLoading.setVisibility(View.GONE);
                layoutEmpty.setVisibility(View.GONE);
                musicAdapter.setTracks(cached);
                if (YouTubeApiHelper.getInstance().isDiskFeedFresh(this, category)) {
                    swipeRefresh.setRefreshing(false);
                    return;
                }
            } else {
                pbLoading.setVisibility(View.VISIBLE);
                layoutEmpty.setVisibility(View.GONE);
            }
        } else {
            pbLoading.setVisibility(View.VISIBLE);
            layoutEmpty.setVisibility(View.GONE);
        }

        YouTubeApiHelper.getInstance().getPersonalizedFeed(this, category, forceRefresh, new YouTubeApiHelper.Callback<YouTubeApiHelper.SearchResult>() {
            @Override
            public void onSuccess(YouTubeApiHelper.SearchResult result) {
                if (isFinishing() || isDestroyed()) return;
                pbLoading.setVisibility(View.GONE);
                swipeRefresh.setRefreshing(false);
                if (result == null || result.getTracks() == null || result.getTracks().isEmpty()) {
                    showEmpty("No tracks found", "Could not load " + category + " music.");
                } else {
                    currentContinuationToken = result.getContinuationToken();
                    layoutEmpty.setVisibility(View.GONE);
                    musicAdapter.setTracks(result.getTracks());
                }
            }

            @Override
            public void onError(Exception e) {
                if (isFinishing() || isDestroyed()) return;
                pbLoading.setVisibility(View.GONE);
                swipeRefresh.setRefreshing(false);
                showEmpty("Connection error", "Unable to load music. Please check your network.");
            }
        });
    }

    private void loadDownloads() {
        pbLoading.setVisibility(View.GONE);
        swipeRefresh.setRefreshing(false);
        if (layoutDownloadsSubtabs != null) layoutDownloadsSubtabs.setVisibility(View.VISIBLE);

        List<DownloadTask> active = MusicDownloadManager.getInstance().getActiveTasks();
        if (!active.isEmpty()) {
            switchDownloadsSubtab(true);
        } else {
            switchDownloadsSubtab(false);
        }
    }

    private void switchDownloadsSubtab(boolean showDownloading) {
        this.isViewingDownloadingSubtab = showDownloading;
        updateDownloadBadge();

        if (showDownloading) {
            btnSubtabDownloading.setTextColor(ContextCompat.getColor(this, R.color.theme_text_primary));
            btnSubtabDownloading.setBackgroundResource(R.drawable.bg_mode_toggle_active);
            btnSubtabCompleted.setTextColor(ContextCompat.getColor(this, R.color.theme_text_secondary));
            btnSubtabCompleted.setBackgroundResource(R.drawable.bg_mode_toggle_normal);

            rvTracks.setAdapter(activeDownloadAdapter);
            refreshDownloadingList();
        } else {
            btnSubtabCompleted.setTextColor(ContextCompat.getColor(this, R.color.theme_text_primary));
            btnSubtabCompleted.setBackgroundResource(R.drawable.bg_mode_toggle_active);
            btnSubtabDownloading.setTextColor(ContextCompat.getColor(this, R.color.theme_text_secondary));
            btnSubtabDownloading.setBackgroundResource(R.drawable.bg_mode_toggle_normal);

            rvTracks.setAdapter(musicAdapter);
            loadCompletedDownloads();
        }
    }

    private void updateDownloadBadge() {
        if (btnSubtabDownloading != null) {
            int count = MusicDownloadManager.getInstance().getActiveTasks().size();
            btnSubtabDownloading.setText("⏳ Downloading (" + count + ")");
        }
    }

    private void refreshDownloadingList() {
        pbLoading.setVisibility(View.GONE);
        swipeRefresh.setRefreshing(false);
        List<DownloadTask> tasks = MusicDownloadManager.getInstance().getActiveTasks();
        updateDownloadBadge();
        if (tasks.isEmpty()) {
            showEmpty("No active downloads", "Media currently downloading with live speed will appear here.");
            activeDownloadAdapter.setTasks(tasks);
        } else {
            layoutEmpty.setVisibility(View.GONE);
            activeDownloadAdapter.setTasks(tasks);
        }
    }

    private void loadCompletedDownloads() {
        pbLoading.setVisibility(View.GONE);
        swipeRefresh.setRefreshing(false);
        List<MusicTrack> downloaded = MusicDownloadHelper.getDownloadedTracks(this);
        updateDownloadBadge();
        if (downloaded.isEmpty()) {
            showEmpty("No downloaded tracks", "Downloaded music and videos will appear here for offline playback.");
            musicAdapter.setTracks(downloaded);
        } else {
            layoutEmpty.setVisibility(View.GONE);
            musicAdapter.setTracks(downloaded);
        }
    }

    private void loadPlaybackHistory() {
        pbLoading.setVisibility(View.GONE);
        swipeRefresh.setRefreshing(false);
        List<MusicTrack> hist = MusicHistoryManager.getPlaybackHistory(this);
        if (tvHistoryCount != null) {
            tvHistoryCount.setText("Recently Played (" + hist.size() + ")");
        }
        if (hist.isEmpty()) {
            showEmpty("No playback history", "Songs you listen to will automatically appear here.");
            musicAdapter.setTracks(hist);
        } else {
            layoutEmpty.setVisibility(View.GONE);
            musicAdapter.setTracks(hist);
        }
    }

    private void showRecentSearchSuggestions() {
        if (isSelectingSuggestion || suppressSuggestions || isFinishing() || isDestroyed()) return;
        List<String> history = MusicHistoryManager.getSearchHistory(this);
        if (history != null && !history.isEmpty() && layoutSearchBox.getVisibility() == View.VISIBLE) {
            suggestionAdapter.setHistorySuggestions(history);
            rvSuggestions.setVisibility(View.VISIBLE);
        } else {
            rvSuggestions.setVisibility(View.GONE);
        }
    }

    private void performSearch(String query) {
        suppressSuggestions = true;
        isSearchResultMode = true;
        if (musicAdapter != null) musicAdapter.setSearchResultMode(true);
        currentContinuationToken = null;
        MusicHistoryManager.addSearchQuery(this, query);
        searchDebounceHandler.removeCallbacksAndMessages(null);
        rvSuggestions.setVisibility(View.GONE);
        etSearch.clearFocus();
        pbLoading.setVisibility(View.VISIBLE);
        layoutEmpty.setVisibility(View.GONE);
        musicAdapter.setTracks(null);

        YouTubeApiHelper.getInstance().search(query, new YouTubeApiHelper.Callback<YouTubeApiHelper.SearchResult>() {
            @Override
            public void onSuccess(YouTubeApiHelper.SearchResult result) {
                if (isFinishing() || isDestroyed()) return;
                pbLoading.setVisibility(View.GONE);
                swipeRefresh.setRefreshing(false);
                if (result == null || result.getTracks() == null || result.getTracks().isEmpty()) {
                    showEmpty("No results found", "Try another search keyword.");
                } else {
                    currentContinuationToken = result.getContinuationToken();
                    layoutEmpty.setVisibility(View.GONE);
                    musicAdapter.setTracks(result.getTracks());
                }
            }

            @Override
            public void onError(Exception e) {
                if (isFinishing() || isDestroyed()) return;
                pbLoading.setVisibility(View.GONE);
                swipeRefresh.setRefreshing(false);
                showEmpty("Search failed", "Please verify your internet connection.");
            }
        });
    }

    private void loadMoreTracks() {
        if (isLoadingMore || currentContinuationToken == null || currentContinuationToken.isEmpty()) return;
        isLoadingMore = true;
        YouTubeApiHelper.getInstance().searchContinuation(currentContinuationToken, new YouTubeApiHelper.Callback<YouTubeApiHelper.SearchResult>() {
            @Override
            public void onSuccess(YouTubeApiHelper.SearchResult result) {
                isLoadingMore = false;
                if (isFinishing() || isDestroyed()) return;
                currentContinuationToken = result.getContinuationToken();
                if (result.getTracks() != null && !result.getTracks().isEmpty()) {
                    musicAdapter.appendTracks(result.getTracks());
                }
            }

            @Override
            public void onError(Exception e) {
                isLoadingMore = false;
                android.util.Log.w("MusicActivity", "Error loading more tracks: " + e.getMessage());
            }
        });
    }

    private void switchMode(boolean isYtMusic) {
        this.isYtMusicMode = isYtMusic;
        if (drawerMusic != null) drawerMusic.closeDrawers();
        if (tvMusicMainTitle != null) {
            tvMusicMainTitle.setText(isYtMusic ? "YT Music" : "YMusic");
        }
        if (tvMusicModeBadge != null) {
            tvMusicModeBadge.setText(isYtMusic ? "YouTube Music" : "Music");
            tvMusicModeBadge.setBackgroundTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor(isYtMusic ? "#EF4444" : "#FF0000")));
        }
        if (isYtMusic) {
            selectCategory(chipYtMusic != null ? chipYtMusic : (chipViral != null ? chipViral : chipTrending), "YT Music");
            Toast.makeText(this, "Switched to YT Music", Toast.LENGTH_SHORT).show();
        } else {
            selectCategory(chipTrending, "Trending");
        }
    }

    private void fetchSuggestions(String query) {
        if (isSelectingSuggestion || suppressSuggestions || pbLoading.getVisibility() == View.VISIBLE) return;
        YouTubeApiHelper.getInstance().getSuggestions(query, new YouTubeApiHelper.Callback<List<String>>() {
            @Override
            public void onSuccess(List<String> result) {
                if (isFinishing() || isDestroyed()) return;
                if (!isSelectingSuggestion && !suppressSuggestions && result != null && !result.isEmpty()
                        && layoutSearchBox.getVisibility() == View.VISIBLE && etSearch.hasFocus()) {
                    suggestionAdapter.setSuggestions(result);
                    rvSuggestions.setVisibility(View.VISIBLE);
                } else {
                    rvSuggestions.setVisibility(View.GONE);
                }
            }

            @Override
            public void onError(Exception e) {
                if (isFinishing() || isDestroyed()) return;
                rvSuggestions.setVisibility(View.GONE);
            }
        });
    }

    private void showEmpty(String title, String subtitle) {
        layoutEmpty.setVisibility(View.VISIBLE);
        tvEmptyTitle.setText(title);
        tvEmptySubtitle.setText(subtitle);
    }

    private void showPlayerBottomSheet() {
        if (playerSheetDialog == null) {
            playerSheetDialog = new BottomSheetDialog(this, R.style.Theme_Zez_BottomSheetDialog);
            View sheetView = getLayoutInflater().inflate(R.layout.bottom_sheet_music_player, null);
            playerSheetDialog.setContentView(sheetView);

            btnModeAudio = sheetView.findViewById(R.id.btn_mode_audio);
            btnModeVideo = sheetView.findViewById(R.id.btn_mode_video);
            layoutPlayerVideoContainer = sheetView.findViewById(R.id.layout_player_video_container);
            layoutVideoStagePills = sheetView.findViewById(R.id.layout_video_stage_pills);
            btnVideoFitFill = sheetView.findViewById(R.id.btn_video_fit_fill);
            tvVideoQualityPill = sheetView.findViewById(R.id.tv_video_quality_pill);
            btnVideoFullscreen = sheetView.findViewById(R.id.btn_video_fullscreen);
            btnPlayerQueueTop = sheetView.findViewById(R.id.btn_player_queue_top);
            btnPlayerMore = sheetView.findViewById(R.id.btn_player_more);
            btnPlayerQueueBtn = sheetView.findViewById(R.id.btn_player_queue_btn);

            ivPlayerArt = sheetView.findViewById(R.id.iv_player_album_art);
            tvPlayerTitle = sheetView.findViewById(R.id.tv_player_title);
            tvPlayerArtist = sheetView.findViewById(R.id.tv_player_artist);
            tvUpNextTeaser = sheetView.findViewById(R.id.tv_up_next_teaser);
            tvPlayerSleepBadge = sheetView.findViewById(R.id.tv_player_sleep_badge);
            sbPlayerProgress = sheetView.findViewById(R.id.sb_player_progress);
            tvPlayerCurrentTime = sheetView.findViewById(R.id.tv_player_current_time);
            tvPlayerTotalTime = sheetView.findViewById(R.id.tv_player_total_time);
            fabPlayerPlayPause = sheetView.findViewById(R.id.fab_player_play_pause);
            btnPlayerPrev = sheetView.findViewById(R.id.btn_player_prev);
            btnPlayerNext = sheetView.findViewById(R.id.btn_player_next);
            btnPlayerRew10 = sheetView.findViewById(R.id.btn_player_rew10);
            btnPlayerFwd10 = sheetView.findViewById(R.id.btn_player_fwd10);
            btnPlayerShuffle = sheetView.findViewById(R.id.btn_player_shuffle);
            btnPlayerRepeat = sheetView.findViewById(R.id.btn_player_repeat);
            btnPlayerEq = sheetView.findViewById(R.id.btn_player_eq);
            btnPlayerSpeed = sheetView.findViewById(R.id.btn_player_speed);
            btnPlayerLyrics = sheetView.findViewById(R.id.btn_player_lyrics);
            btnPlayerSleep = sheetView.findViewById(R.id.btn_player_sleep);
            btnPlayerAddPlaylist = sheetView.findViewById(R.id.btn_player_add_playlist);
            btnPlayerDownload = sheetView.findViewById(R.id.btn_player_download);

            sheetView.findViewById(R.id.btn_player_collapse).setOnClickListener(v -> playerSheetDialog.dismiss());

            View btnPlayerClose = sheetView.findViewById(R.id.btn_player_close);
            if (btnPlayerClose != null) {
                btnPlayerClose.setOnClickListener(v -> {
                    playerSheetDialog.dismiss();
                    MusicPlayerManager.getInstance().stop();
                    if (cardMiniPlayer != null) cardMiniPlayer.setVisibility(View.GONE);
                });
            }

            if (btnModeAudio != null) {
                btnModeAudio.setOnClickListener(v -> MusicPlayerManager.getInstance().setVideoMode(false));
            }
            if (btnModeVideo != null) {
                btnModeVideo.setOnClickListener(v -> MusicPlayerManager.getInstance().setVideoMode(true));
            }

            if (btnPlayerQueueTop != null) {
                btnPlayerQueueTop.setOnClickListener(v -> showQueueBottomSheet());
            }
            if (btnPlayerQueueBtn != null) {
                btnPlayerQueueBtn.setOnClickListener(v -> showQueueBottomSheet());
            }
            if (tvUpNextTeaser != null) {
                tvUpNextTeaser.setOnClickListener(v -> showQueueBottomSheet());
            }
            if (btnVideoFitFill != null) {
                btnVideoFitFill.setOnClickListener(v -> {
                    if (nativeVideoController != null) {
                        boolean fill = nativeVideoController.toggleFillCropMode();
                        btnVideoFitFill.setText(fill ? "Fill" : "Fit");
                    }
                });
            }
            if (tvVideoQualityPill != null) {
                tvVideoQualityPill.setOnClickListener(v -> {
                    if (nativeVideoController != null) {
                        nativeVideoController.showQualityPickerDialog(MusicActivity.this);
                    }
                });
            }
            if (btnVideoFullscreen != null) {
                btnVideoFullscreen.setOnClickListener(v -> {
                    if (nativeVideoController == null) {
                        nativeVideoController = new com.zez.app.music.player.NativeVideoPlayerController(MusicActivity.this);
                    }
                    nativeVideoController.enterFullscreen(MusicActivity.this, layoutPlayerVideoContainer, fillMode -> {
                        if (btnVideoFitFill != null) {
                            btnVideoFitFill.setText(fillMode ? "Fill" : "Fit");
                        }
                        if (tvVideoQualityPill != null) {
                            tvVideoQualityPill.setText(MusicPlayerManager.getInstance().getCurrentVideoQualityLabel());
                        }
                    });
                });
            }
            if (btnPlayerRew10 != null) {
                btnPlayerRew10.setOnClickListener(v -> MusicPlayerManager.getInstance().seekBySeconds(-10));
            }
            if (btnPlayerFwd10 != null) {
                btnPlayerFwd10.setOnClickListener(v -> MusicPlayerManager.getInstance().seekBySeconds(10));
            }
            if (btnPlayerEq != null) {
                btnPlayerEq.setOnClickListener(v -> YMusicDialogs.showEqualizerSheet(MusicActivity.this));
            }
            if (btnPlayerSpeed != null) {
                btnPlayerSpeed.setOnClickListener(v -> {
                    YMusicDialogs.showSpeedPitchSheet(MusicActivity.this);
                    updateSpeedChipText();
                });
            }
            if (btnPlayerLyrics != null) {
                btnPlayerLyrics.setOnClickListener(v -> {
                    MusicTrack cur = MusicPlayerManager.getInstance().getCurrentTrack();
                    if (cur != null) YMusicDialogs.showLyricsSheet(MusicActivity.this, cur);
                });
            }
            if (btnPlayerSleep != null) {
                btnPlayerSleep.setOnClickListener(v -> YMusicDialogs.showSleepTimerSheet(MusicActivity.this));
            }
            if (btnPlayerAddPlaylist != null) {
                btnPlayerAddPlaylist.setOnClickListener(v -> {
                    MusicTrack cur = MusicPlayerManager.getInstance().getCurrentTrack();
                    if (cur != null) YMusicDialogs.showAddToPlaylistDialog(MusicActivity.this, cur);
                });
            }

            if (btnPlayerMore != null) {
                btnPlayerMore.setOnClickListener(v -> {
                    MusicTrack current = MusicPlayerManager.getInstance().getCurrentTrack();
                    if (current != null && musicAdapter != null) {
                        boolean isVid = MusicPlayerManager.getInstance().isVideoMode();
                        String qLabel = nativeVideoController != null ? nativeVideoController.getCurrentQualityLabel() : "Auto";
                        musicAdapter.showTrackOptionsSheet(current, isVid, qLabel, () -> {
                            if (nativeVideoController != null) {
                                nativeVideoController.showQualityPickerDialog(MusicActivity.this);
                            }
                        });
                    }
                });
            }

            playerSheetDialog.setOnDismissListener(dialog -> {
                if (nativeVideoController != null) {
                    nativeVideoController.release();
                }
                if (layoutPlayerVideoContainer != null) {
                    layoutPlayerVideoContainer.removeAllViews();
                }
            });

            fabPlayerPlayPause.setOnClickListener(v -> MusicPlayerManager.getInstance().togglePlayPause());
            btnPlayerNext.setOnClickListener(v -> MusicPlayerManager.getInstance().next());
            btnPlayerPrev.setOnClickListener(v -> MusicPlayerManager.getInstance().previous());

            btnPlayerShuffle.setOnClickListener(v -> {
                MusicPlayerManager.getInstance().toggleShuffle();
                updateShuffleRepeatUI();
            });

            btnPlayerRepeat.setOnClickListener(v -> {
                MusicPlayerManager.getInstance().toggleRepeat();
                updateShuffleRepeatUI();
            });

            btnPlayerDownload.setOnClickListener(v -> {
                MusicTrack current = MusicPlayerManager.getInstance().getCurrentTrack();
                if (current != null) {
                    MusicDownloadHelper.showDownloadDialog(this, current, null);
                }
            });

            sheetView.findViewById(R.id.btn_player_share).setOnClickListener(v -> {
                MusicTrack current = MusicPlayerManager.getInstance().getCurrentTrack();
                if (current != null) {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("text/plain");
                    share.putExtra(Intent.EXTRA_SUBJECT, current.getTitle());
                    share.putExtra(Intent.EXTRA_TEXT, "Listen to " + current.getTitle() + " on YouTube:\nhttps://www.youtube.com/watch?v=" + current.getId());
                    startActivity(Intent.createChooser(share, "Share Song"));
                }
            });

            sbPlayerProgress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser) {
                        tvPlayerCurrentTime.setText(formatTime(progress));
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                    isUserSeeking = true;
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    isUserSeeking = false;
                    MusicPlayerManager.getInstance().seekTo(seekBar.getProgress());
                }
            });
        }

        playerSheetDialog.show();
        YMusicDialogs.expandBottomSheet(playerSheetDialog);
        updateFullPlayerUI();
    }

    private void updateSpeedChipText() {
        if (btnPlayerSpeed != null) {
            float spd = MusicPlayerManager.getInstance().getPlaybackSpeed();
            btnPlayerSpeed.setText(String.format(Locale.US, "Speed %.2gx", spd));
        }
    }

    private void updateUpNextTeaserUI() {
        if (tvUpNextTeaser == null) return;
        MusicTrack upNext = MusicPlayerManager.getInstance().getNextUpTrack();
        if (upNext != null) {
            tvUpNextTeaser.setVisibility(View.VISIBLE);
            tvUpNextTeaser.setText("Up Next: " + upNext.getTitle() + " · " + upNext.getArtist());
        } else {
            tvUpNextTeaser.setVisibility(View.VISIBLE);
            tvUpNextTeaser.setText(MusicPlayerManager.getInstance().isAutoPlaySimilar()
                    ? "Up Next: Auto-loading related songs..."
                    : "Up Next: End of queue (tap to edit)");
        }
    }

    private void updateDrawerCacheLabel() {
        if (tvDrawerCacheLabel != null) {
            long bytes = MusicPlayerService.getMediaCacheSizeBytes(this);
            double mb = bytes / (1024.0 * 1024.0);
            tvDrawerCacheLabel.setText(String.format(Locale.US, "Clear Stream Cache (%.1f MB)", mb));
        }
    }

    private void updateFullPlayerUI() {
        MusicTrack current = MusicPlayerManager.getInstance().getCurrentTrack();
        if (current == null || playerSheetDialog == null) return;

        tvPlayerTitle.setText(current.getTitle());
        tvPlayerArtist.setText(current.getArtist());
        if (ivPlayerArt != null) {
            ivPlayerArt.setVisibility(View.VISIBLE);
            String fb = current.getId() != null
                    ? "https://i.ytimg.com/vi/" + current.getId() + "/hqdefault.jpg"
                    : null;
            ivPlayerArt.post(() -> Glide.with(ivPlayerArt)
                    .load(current.getThumbnailUrl())
                    .centerCrop()
                    .error(fb != null ? Glide.with(ivPlayerArt).load(fb).centerCrop() : null)
                    .into(ivPlayerArt));
        }

        int initialDur = parseDurationToSeconds(current.getDuration());
        if (initialDur > 0) {
            if (tvPlayerTotalTime != null) tvPlayerTotalTime.setText(formatTime(initialDur));
            if (sbPlayerProgress != null) sbPlayerProgress.setMax(initialDur);
        } else if (current.getDuration() != null && !current.getDuration().isEmpty()) {
            if (tvPlayerTotalTime != null) tvPlayerTotalTime.setText(current.getDuration());
        }

        boolean isPlaying = MusicPlayerManager.getInstance().isPlaying();
        fabPlayerPlayPause.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play_arrow);

        updateShuffleRepeatUI();
        updateSpeedChipText();
        updateUpNextTeaserUI();
        onSleepTimerTick(MusicPlayerManager.getInstance().getSleepTimerRemainingMs());
        updateVideoModeUI(MusicPlayerManager.getInstance().isVideoMode());
    }

    private void updateShuffleRepeatUI() {
        if (btnPlayerShuffle != null) {
            boolean shuffle = MusicPlayerManager.getInstance().isShuffle();
            btnPlayerShuffle.setImageTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(this, shuffle ? R.color.primary : R.color.theme_icon_tint)
            ));
        }
        if (btnPlayerRepeat != null) {
            int repeatMode = MusicPlayerManager.getInstance().getRepeatMode();
            if (repeatMode == MusicPlayerManager.REPEAT_MODE_NONE) {
                btnPlayerRepeat.setImageResource(R.drawable.ic_repeat);
                btnPlayerRepeat.setImageTintList(ColorStateList.valueOf(
                        ContextCompat.getColor(this, R.color.theme_icon_tint)
                ));
            } else if (repeatMode == MusicPlayerManager.REPEAT_MODE_ALL) {
                btnPlayerRepeat.setImageResource(R.drawable.ic_repeat);
                btnPlayerRepeat.setImageTintList(ColorStateList.valueOf(
                        ContextCompat.getColor(this, R.color.primary)
                ));
            } else if (repeatMode == MusicPlayerManager.REPEAT_MODE_ONE) {
                btnPlayerRepeat.setImageResource(R.drawable.ic_repeat_one);
                btnPlayerRepeat.setImageTintList(ColorStateList.valueOf(
                        ContextCompat.getColor(this, R.color.primary)
                ));
            }
        }
    }

    private com.zez.app.music.player.NativeVideoPlayerController nativeVideoController = null;

    private void updateVideoModeUI(boolean isVideo) {
        if (btnModeAudio == null || btnModeVideo == null) return;
        if (isVideo) {
            btnModeVideo.setTextColor(ContextCompat.getColor(this, android.R.color.white));
            btnModeVideo.setBackgroundResource(R.drawable.bg_mode_toggle_active);
            btnModeAudio.setTextColor(ContextCompat.getColor(this, R.color.theme_text_muted));
            btnModeAudio.setBackground(null);

            if (layoutPlayerVideoContainer != null) {
                MusicTrack current = MusicPlayerManager.getInstance().getCurrentTrack();
                if (current != null) {
                    if (nativeVideoController == null) {
                        nativeVideoController = new com.zez.app.music.player.NativeVideoPlayerController(this);
                    }
                    if (nativeVideoController.isFullscreen()) {
                        nativeVideoController.ensureSurfaceAttached(layoutPlayerVideoContainer, current.getId());
                    } else {
                        nativeVideoController.attachAndPlay(layoutPlayerVideoContainer, current.getId());
                    }
                }
                layoutPlayerVideoContainer.setVisibility(View.VISIBLE);
                layoutPlayerVideoContainer.setAlpha(1.0f);
                if (layoutVideoStagePills != null) {
                    layoutVideoStagePills.setVisibility(View.VISIBLE);
                    layoutVideoStagePills.bringToFront();
                }
                if (btnVideoFitFill != null && nativeVideoController != null) {
                    btnVideoFitFill.setText(nativeVideoController.isFillCropMode() ? "Fill" : "Fit");
                }
                if (tvVideoQualityPill != null) {
                    tvVideoQualityPill.setText(MusicPlayerManager.getInstance().getCurrentVideoQualityLabel());
                }
            }
        } else {
            btnModeAudio.setTextColor(ContextCompat.getColor(this, android.R.color.white));
            btnModeAudio.setBackgroundResource(R.drawable.bg_mode_toggle_active);
            btnModeVideo.setTextColor(ContextCompat.getColor(this, R.color.theme_text_muted));
            btnModeVideo.setBackground(null);
            if (layoutVideoStagePills != null) layoutVideoStagePills.setVisibility(View.GONE);

            if (nativeVideoController != null) {
                nativeVideoController.release();
            }
            if (layoutPlayerVideoContainer != null) {
                layoutPlayerVideoContainer.removeAllViews();
            }

            if (ivPlayerArt != null) {
                ivPlayerArt.setVisibility(View.VISIBLE);
            }
            if (layoutPlayerVideoContainer != null) {
                layoutPlayerVideoContainer.setVisibility(View.GONE);
            }
        }
    }

    private void showQueueBottomSheet() {
        YMusicDialogs.showQueueSheet(this);
    }

    private void setupDrawerItem(int viewId, TextView chip, String category) {
        View item = findViewById(viewId);
        if (item != null) {
            item.setOnClickListener(v -> {
                if (drawerMusic != null) drawerMusic.closeDrawers();
                selectCategory(chip, category);
            });
        }
    }

    private void showSleepTimerDialog() {
        YMusicDialogs.showSleepTimerSheet(this);
    }

    private void navigateBackToChat() {
        Intent result = new Intent();
        result.putExtra("extra_return_to_chats", true);
        setResult(RESULT_OK, result);
        if (isTaskRoot()) {
            Intent main = new Intent(this, com.zez.app.MainActivity.class);
            main.putExtra("extra_open_tab", R.id.nav_chats);
            main.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(main);
        }
        finish();
    }

    @Override
    public void onBackPressed() {
        if (drawerMusic != null && drawerMusic.isDrawerOpen(GravityCompat.START)) {
            drawerMusic.closeDrawer(GravityCompat.START);
            return;
        }
        if (playerSheetDialog != null && playerSheetDialog.isShowing()) {
            playerSheetDialog.dismiss();
            return;
        }
        if (layoutSearchBox != null && layoutSearchBox.getVisibility() == View.VISIBLE) {
            layoutSearchBox.setVisibility(View.GONE);
            if (rvSuggestions != null) rvSuggestions.setVisibility(View.GONE);
            return;
        }
        navigateBackToChat();
    }

    // PlayerListener callbacks
    @Override
    public void onTrackChanged(MusicTrack track) {
        if (musicAdapter != null) {
            musicAdapter.setPlayingTrackId(track != null ? track.getId() : null);
        }
        if (track == null) {
            if (cardMiniPlayer != null) cardMiniPlayer.setVisibility(View.GONE);
            if (playerSheetDialog != null && playerSheetDialog.isShowing()) {
                playerSheetDialog.dismiss();
            }
            return;
        }
        cardMiniPlayer.setVisibility(View.VISIBLE);
        tvMiniTitle.setText(track.getTitle());
        tvMiniArtist.setText(track.getArtist());
        String fb = track.getId() != null ? "https://i.ytimg.com/vi/" + track.getId() + "/hqdefault.jpg" : null;
        Glide.with(this)
                .load(track.getThumbnailUrl())
                .error(fb != null ? Glide.with(this).load(fb).centerCrop() : null)
                .into(ivMiniThumb);

        // Immediately reset progress bars and time indicators for the new track
        if (pbMiniProgress != null) pbMiniProgress.setProgress(0);
        if (sbPlayerProgress != null) {
            sbPlayerProgress.setProgress(0);
            sbPlayerProgress.setMax(100);
        }
        if (tvPlayerCurrentTime != null) tvPlayerCurrentTime.setText("0:00");
        if (tvPlayerTotalTime != null) tvPlayerTotalTime.setText("0:00");

        if (playerSheetDialog != null && playerSheetDialog.isShowing()) {
            updateFullPlayerUI();
        }
        if (nativeVideoController != null && nativeVideoController.isFullscreen()) {
            nativeVideoController.onTrackChanged(track);
        }
    }

    @Override
    public void onPlaybackStateChanged(boolean isPlaying, boolean isBuffering) {
        btnMiniPlayPause.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play_arrow);
        if (fabPlayerPlayPause != null) {
            fabPlayerPlayPause.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play_arrow);
        }
        if (nativeVideoController != null && MusicPlayerManager.getInstance().isVideoMode()) {
            nativeVideoController.syncPlaybackState(isPlaying);
            nativeVideoController.setLoadingVisible(isBuffering);
        }
        if (tvVideoQualityPill != null && MusicPlayerManager.getInstance().isVideoMode()) {
            tvVideoQualityPill.setText(MusicPlayerManager.getInstance().getCurrentVideoQualityLabel());
        }
    }

    @Override
    public void onVideoSizeChanged(int width, int height) {
        if (nativeVideoController != null) {
            nativeVideoController.onVideoSizeChanged(width, height);
        }
    }

    @Override
    public void onSleepTimerTick(long remainingMs) {
        if (tvPlayerSleepBadge == null) return;
        if (remainingMs == -1L) {
            tvPlayerSleepBadge.setVisibility(View.VISIBLE);
            tvPlayerSleepBadge.setText("Sleep: End of track");
        } else if (remainingMs > 0L) {
            long sec = (remainingMs + 999L) / 1000L;
            tvPlayerSleepBadge.setVisibility(View.VISIBLE);
            tvPlayerSleepBadge.setText(String.format(Locale.US, "Sleep: %d:%02d", sec / 60, sec % 60));
        } else {
            tvPlayerSleepBadge.setVisibility(View.GONE);
        }
    }

    public static int parseDurationToSeconds(String durStr) {
        if (durStr == null || durStr.trim().isEmpty()) return 0;
        try {
            String[] parts = durStr.trim().split(":");
            if (parts.length == 2) {
                return Integer.parseInt(parts[0].trim()) * 60 + Integer.parseInt(parts[1].trim());
            } else if (parts.length == 3) {
                return Integer.parseInt(parts[0].trim()) * 3600 + Integer.parseInt(parts[1].trim()) * 60 + Integer.parseInt(parts[2].trim());
            }
        } catch (Exception ignored) {}
        return 0;
    }

    @Override
    public void onProgressUpdate(int currentSeconds, int totalSeconds) {
        if (totalSeconds <= 0) {
            MusicTrack current = MusicPlayerManager.getInstance().getCurrentTrack();
            if (current != null) {
                totalSeconds = parseDurationToSeconds(current.getDuration());
            }
        }
        if (nativeVideoController != null && MusicPlayerManager.getInstance().isVideoMode()) {
            nativeVideoController.syncProgressSeconds(currentSeconds, totalSeconds);
        }

        if (totalSeconds > 0) {
            int progressPercent = (int) (((float) currentSeconds / totalSeconds) * 100);
            if (pbMiniProgress != null) pbMiniProgress.setProgress(progressPercent);

            if (!isUserSeeking && sbPlayerProgress != null) {
                sbPlayerProgress.setMax(totalSeconds);
                sbPlayerProgress.setProgress(currentSeconds);
                tvPlayerCurrentTime.setText(formatTime(currentSeconds));
                tvPlayerTotalTime.setText(formatTime(totalSeconds));
            }
        } else {
            if (tvPlayerCurrentTime != null && !isUserSeeking) {
                tvPlayerCurrentTime.setText(formatTime(currentSeconds));
            }
        }
    }

    @Override
    public void onError(String error) {
        Toast.makeText(this, error, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onVideoModeChanged(boolean isVideoMode) {
        runOnUiThread(() -> {
            if (playerSheetDialog != null && playerSheetDialog.isShowing()) {
                updateVideoModeUI(isVideoMode);
            }
        });
    }

    @Override
    public void onQueueChanged(List<MusicTrack> queue, int currentIndex) {
        if (playerSheetDialog != null && playerSheetDialog.isShowing()) {
            updateUpNextTeaserUI();
        }
    }

    private String formatTime(int totalSecs) {
        int m = totalSecs / 60;
        int s = totalSecs % 60;
        return String.format(Locale.getDefault(), "%d:%02d", m, s);
    }

    private void showKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(etSearch, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(etSearch.getWindowToken(), 0);
        }
    }

    private final MusicDownloadManager.DownloadProgressListener downloadProgressListener = new MusicDownloadManager.DownloadProgressListener() {
        @Override
        public void onDownloadStarted(DownloadTask task) {
            runOnUiThread(() -> {
                updateDownloadBadge();
                if ("Downloads".equalsIgnoreCase(currentCategory) && isViewingDownloadingSubtab) {
                    refreshDownloadingList();
                }
            });
        }

        @Override
        public void onProgress(DownloadTask task) {
            runOnUiThread(() -> {
                if ("Downloads".equalsIgnoreCase(currentCategory) && isViewingDownloadingSubtab) {
                    activeDownloadAdapter.updateTask(task);
                }
            });
        }

        @Override
        public void onCompleted(DownloadTask task) {
            runOnUiThread(() -> {
                updateDownloadBadge();
                if ("Downloads".equalsIgnoreCase(currentCategory)) {
                    if (isViewingDownloadingSubtab) {
                        refreshDownloadingList();
                    } else {
                        loadCompletedDownloads();
                    }
                }
            });
        }

        @Override
        public void onError(DownloadTask task, String error) {
            runOnUiThread(() -> {
                updateDownloadBadge();
                if ("Downloads".equalsIgnoreCase(currentCategory) && isViewingDownloadingSubtab) {
                    refreshDownloadingList();
                }
            });
        }

        @Override
        public void onCancelled(DownloadTask task) {
            runOnUiThread(() -> {
                updateDownloadBadge();
                if ("Downloads".equalsIgnoreCase(currentCategory) && isViewingDownloadingSubtab) {
                    refreshDownloadingList();
                }
            });
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        MusicPlayerManager.getInstance().init(this);
        MusicPlayerManager.getInstance().registerListener(this);
        MusicDownloadManager.getInstance().addListener(downloadProgressListener);
        updateDownloadBadge();
        MusicTrack current = MusicPlayerManager.getInstance().getCurrentTrack();
        if (current != null) {
            onTrackChanged(current);
            onPlaybackStateChanged(
                    MusicPlayerManager.getInstance().isPlaying(),
                    MusicPlayerManager.getInstance().isBuffering()
            );
            if (nativeVideoController != null && MusicPlayerManager.getInstance().isVideoMode()) {
                nativeVideoController.ensureSurfaceAttached(layoutPlayerVideoContainer, current.getId());
            }
        }
    }

    @Override
    protected void onPause() {
        MusicDownloadManager.getInstance().removeListener(downloadProgressListener);
        MusicPlayerManager.getInstance().unregisterListener(this);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (searchDebounceRunnable != null) {
            searchDebounceHandler.removeCallbacks(searchDebounceRunnable);
        }
        if (playerSheetDialog != null && playerSheetDialog.isShowing()) {
            playerSheetDialog.dismiss();
        }
        if (nativeVideoController != null) {
            nativeVideoController.release();
            nativeVideoController = null;
        }
        super.onDestroy();
    }
}

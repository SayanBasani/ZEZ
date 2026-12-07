package com.zez.app.wallpaper;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.zez.app.R;
import com.zez.app.theme.ThemeManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Full-featured Chat Wallpaper & Background Personalization Activity.
 * Supports both Global Default mode (from Settings) and Individual Conversation mode (from ChatActivity).
 */
public class WallpaperPickerActivity extends AppCompatActivity {

    public static final String EXTRA_CONVERSATION_KEY = "extra_wallpaper_conversation_key";
    public static final String EXTRA_CONVERSATION_TITLE = "extra_wallpaper_conversation_title";

    private String conversationKey;
    private String conversationTitle;
    private boolean isConversationMode;

    private TextView tvSubtitle;
    private TextView tvScopeBadge;
    private View layoutPreviewBgFallback;
    private ImageView ivPreviewWallpaper;
    private View viewPreviewDim;
    private LinearLayout layoutMyPhotosEmpty;
    private LinearLayout layoutPatternIntensity;
    private LinearLayout layoutScaleMode;

    private SeekBar seekDimLight;
    private TextView tvDimLightPct;
    private SeekBar seekDimDark;
    private TextView tvDimDarkPct;
    private SeekBar seekBrightness;
    private TextView tvBrightnessPct;
    private SeekBar seekPatternIntensity;
    private TextView tvPatternIntensityPct;
    private ChipGroup cgPreviewMode;
    private Chip chipPreviewLight, chipPreviewDark;
    private View previewIncomingBubble, previewOutgoingBubble, previewInputBar;
    private TextView previewIncomingText, previewIncomingTime, previewOutgoingText, previewOutgoingTime, previewInputHint;
    private ChipGroup cgScaleMode;
    private Chip chipCenterCrop, chipFitCenter, chipCenter, chipFill;
    private MaterialButton btnApply;
    private MaterialButton btnReset;
    private MaterialButton btnResetAdjustments;

    private WallpaperCategoryAdapter categoryAdapter;
    private WallpaperAdapter wallpaperAdapter;

    private ChatWallpaperModel stagedWallpaper;
    private ChatWallpaperModel customPhotoEntry;
    private String currentCategory = ChatWallpaperModel.CATEGORY_ALL;
    private boolean previewDarkMode = false;
    private boolean isSyncingControls = false;

    private ActivityResultLauncher<PickVisualMediaRequest> pickMediaLauncher;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(ThemeManager.wrapContext(newBase));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wallpaper_picker);

        conversationKey = getIntent().getStringExtra(EXTRA_CONVERSATION_KEY);
        conversationTitle = getIntent().getStringExtra(EXTRA_CONVERSATION_TITLE);
        isConversationMode = conversationKey != null && !conversationKey.trim().isEmpty();

        initGalleryLauncher();
        initViews();
        loadInitialState();
    }

    private void initGalleryLauncher() {
        pickMediaLauncher = registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
            if (uri != null) {
                importSelectedPhoto(uri);
            }
        });
    }

    private void initViews() {
        ImageButton btnBack = findViewById(R.id.btn_wallpaper_back);
        tvSubtitle = findViewById(R.id.tv_wallpaper_subtitle);
        tvScopeBadge = findViewById(R.id.tv_wallpaper_scope_badge);
        layoutPreviewBgFallback = findViewById(R.id.layout_preview_bg_fallback);
        ivPreviewWallpaper = findViewById(R.id.iv_preview_wallpaper);
        viewPreviewDim = findViewById(R.id.view_preview_dim);
        layoutMyPhotosEmpty = findViewById(R.id.layout_my_photos_empty);
        layoutPatternIntensity = findViewById(R.id.layout_pattern_intensity);
        layoutScaleMode = findViewById(R.id.layout_scale_mode);

        seekDimLight = findViewById(R.id.seek_wallpaper_dim_light);
        tvDimLightPct = findViewById(R.id.tv_wallpaper_dim_light_pct);
        seekDimDark = findViewById(R.id.seek_wallpaper_dim_dark);
        tvDimDarkPct = findViewById(R.id.tv_wallpaper_dim_dark_pct);
        btnResetAdjustments = findViewById(R.id.btn_reset_wp_adjustments);
        cgPreviewMode = findViewById(R.id.cg_preview_mode);
        chipPreviewLight = findViewById(R.id.chip_preview_light);
        chipPreviewDark = findViewById(R.id.chip_preview_dark);
        previewIncomingBubble = findViewById(R.id.preview_wp_incoming_bubble);
        previewIncomingText = findViewById(R.id.preview_wp_incoming_text);
        previewIncomingTime = findViewById(R.id.preview_wp_incoming_time);
        previewOutgoingBubble = findViewById(R.id.preview_wp_outgoing_bubble);
        previewOutgoingText = findViewById(R.id.preview_wp_outgoing_text);
        previewOutgoingTime = findViewById(R.id.preview_wp_outgoing_time);
        previewInputBar = findViewById(R.id.preview_wp_input_bar);
        previewInputHint = findViewById(R.id.preview_wp_input_hint);

        previewDarkMode = ThemeManager.isDarkMode(this);
        if (previewDarkMode && chipPreviewDark != null) {
            chipPreviewDark.setChecked(true);
        } else if (chipPreviewLight != null) {
            chipPreviewLight.setChecked(true);
        }

        seekBrightness = findViewById(R.id.seek_wallpaper_brightness);
        tvBrightnessPct = findViewById(R.id.tv_wallpaper_brightness_pct);
        seekPatternIntensity = findViewById(R.id.seek_pattern_intensity);
        tvPatternIntensityPct = findViewById(R.id.tv_pattern_intensity_pct);
        cgScaleMode = findViewById(R.id.cg_scale_mode);
        chipCenterCrop = findViewById(R.id.chip_scale_center_crop);
        chipFitCenter = findViewById(R.id.chip_scale_fit_center);
        chipCenter = findViewById(R.id.chip_scale_center);
        chipFill = findViewById(R.id.chip_scale_fill);

        MaterialButton btnPickGallery = findViewById(R.id.btn_pick_gallery);
        btnApply = findViewById(R.id.btn_apply_wallpaper);
        btnReset = findViewById(R.id.btn_reset_wallpaper);

        btnBack.setOnClickListener(v -> finish());

        if (isConversationMode) {
            String name = (conversationTitle != null && !conversationTitle.trim().isEmpty())
                    ? conversationTitle.trim() : "this chat";
            tvSubtitle.setText("Custom wallpaper for " + name);
            boolean hasOverride = ChatWallpaperManager.hasConversationOverride(this, conversationKey);
            tvScopeBadge.setText(hasOverride ? "Custom Chat" : "Using Global");
            btnApply.setText("Apply to This Chat");
            btnReset.setText("Reset to Global Default");
        } else {
            tvSubtitle.setText("Global default for all conversations");
            tvScopeBadge.setText("Global Default");
            btnApply.setText("Apply to All Chats");
            btnReset.setText("Reset Global Wallpaper");
        }

        btnPickGallery.setOnClickListener(v -> {
            try {
                pickMediaLauncher.launch(new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build());
            } catch (Exception e) {
                Toast.makeText(this, "Unable to open photo picker", Toast.LENGTH_SHORT).show();
            }
        });

        RecyclerView rvCategories = findViewById(R.id.rv_wallpaper_categories);
        rvCategories.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        categoryAdapter = new WallpaperCategoryAdapter(WallpaperRepository.getCategories(), category -> {
            currentCategory = category;
            refreshGrid();
        });
        rvCategories.setAdapter(categoryAdapter);

        RecyclerView rvWallpapers = findViewById(R.id.rv_wallpapers);
        rvWallpapers.setLayoutManager(new GridLayoutManager(this, 3));
        wallpaperAdapter = new WallpaperAdapter(selected -> {
            // Preserve user's active readability sliders when switching presets
            float lightDim = stagedWallpaper != null ? stagedWallpaper.getLightDimOverlay() : 0f;
            float darkDim = stagedWallpaper != null ? stagedWallpaper.getDarkDimOverlay() : 0f;
            float brightness = stagedWallpaper != null ? stagedWallpaper.getBrightness() : 1f;
            float intensity = stagedWallpaper != null ? stagedWallpaper.getPatternIntensity() : 0.55f;

            stagedWallpaper = new ChatWallpaperModel(selected);
            stagedWallpaper.setLightDimOverlay(lightDim);
            stagedWallpaper.setDarkDimOverlay(darkDim);
            stagedWallpaper.setBrightness(brightness);
            stagedWallpaper.setPatternIntensity(intensity);
            syncControlsFromStaged();
            updateLivePreview();
        });
        rvWallpapers.setAdapter(wallpaperAdapter);

        setupSlidersAndChips();

        btnApply.setOnClickListener(v -> applyStagedWallpaper());
        btnReset.setOnClickListener(v -> confirmResetWallpaper());
    }

    private void loadInitialState() {
        ChatWallpaperModel active = isConversationMode
                ? ChatWallpaperManager.getEffectiveWallpaper(this, conversationKey)
                : ChatWallpaperManager.getGlobalWallpaper(this);

        stagedWallpaper = new ChatWallpaperModel(active);
        if (stagedWallpaper.getType() == ChatWallpaperModel.Type.CUSTOM_IMAGE) {
            customPhotoEntry = new ChatWallpaperModel(stagedWallpaper);
        }

        syncControlsFromStaged();
        refreshGrid();
        updateLivePreview();
    }

    private void setupSlidersAndChips() {
        if (cgPreviewMode != null) {
            cgPreviewMode.setOnCheckedStateChangeListener((group, checkedIds) -> {
                if (isSyncingControls || checkedIds.isEmpty()) return;
                previewDarkMode = checkedIds.get(0) == R.id.chip_preview_dark;
                updateLivePreview();
            });
        }

        if (btnResetAdjustments != null) {
            btnResetAdjustments.setOnClickListener(v -> {
                if (stagedWallpaper == null) return;
                stagedWallpaper.setLightDimOverlay(0f);
                stagedWallpaper.setDarkDimOverlay(0f);
                stagedWallpaper.setBrightness(1.0f);
                stagedWallpaper.setPatternIntensity(0.55f);
                syncControlsFromStaged();
                updateLivePreview();
                Toast.makeText(this, "Dimming and display sliders reset", Toast.LENGTH_SHORT).show();
            });
        }

        seekDimLight.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (isSyncingControls || stagedWallpaper == null) return;
                stagedWallpaper.setLightDimOverlay(progress / 100f);
                tvDimLightPct.setText(progress + "%");
                if (fromUser && previewDarkMode && chipPreviewLight != null) {
                    previewDarkMode = false;
                    chipPreviewLight.setChecked(true);
                }
                updateLivePreview();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekDimDark.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (isSyncingControls || stagedWallpaper == null) return;
                stagedWallpaper.setDarkDimOverlay(progress / 100f);
                tvDimDarkPct.setText(progress + "%");
                if (fromUser && !previewDarkMode && chipPreviewDark != null) {
                    previewDarkMode = true;
                    chipPreviewDark.setChecked(true);
                }
                updateLivePreview();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekBrightness.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (isSyncingControls || stagedWallpaper == null) return;
                // Map 0..80 -> 0.50 .. 1.30 (progress 50 = 1.00 = 100%)
                float brightness = 0.50f + (progress / 100f);
                stagedWallpaper.setBrightness(brightness);
                tvBrightnessPct.setText(Math.round(brightness * 100f) + "%");
                updateLivePreview();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekPatternIntensity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (isSyncingControls || stagedWallpaper == null) return;
                // Map 0..85 -> 0.15 .. 1.00
                float intensity = 0.15f + (progress / 100f);
                stagedWallpaper.setPatternIntensity(intensity);
                tvPatternIntensityPct.setText(Math.round(intensity * 100f) + "%");
                updateLivePreview();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        cgScaleMode.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (isSyncingControls || stagedWallpaper == null || checkedIds.isEmpty()) return;
            int id = checkedIds.get(0);
            if (id == R.id.chip_scale_fit_center) {
                stagedWallpaper.setScaleMode(ChatWallpaperModel.ScaleMode.FIT_CENTER);
            } else if (id == R.id.chip_scale_center) {
                stagedWallpaper.setScaleMode(ChatWallpaperModel.ScaleMode.CENTER);
            } else if (id == R.id.chip_scale_fill) {
                stagedWallpaper.setScaleMode(ChatWallpaperModel.ScaleMode.FILL);
            } else {
                stagedWallpaper.setScaleMode(ChatWallpaperModel.ScaleMode.CENTER_CROP);
            }
            updateLivePreview();
        });
    }

    private void syncControlsFromStaged() {
        if (stagedWallpaper == null) return;
        isSyncingControls = true;

        int lightDimPct = Math.round(stagedWallpaper.getLightDimOverlay() * 100f);
        seekDimLight.setProgress(lightDimPct);
        tvDimLightPct.setText(lightDimPct + "%");

        int darkDimPct = Math.round(stagedWallpaper.getDarkDimOverlay() * 100f);
        seekDimDark.setProgress(darkDimPct);
        tvDimDarkPct.setText(darkDimPct + "%");

        int brightProgress = Math.max(0, Math.min(80, Math.round((stagedWallpaper.getBrightness() - 0.50f) * 100f)));
        seekBrightness.setProgress(brightProgress);
        tvBrightnessPct.setText(Math.round(stagedWallpaper.getBrightness() * 100f) + "%");

        boolean isDoodle = stagedWallpaper.getType() == ChatWallpaperModel.Type.DOODLE;
        layoutPatternIntensity.setVisibility(isDoodle ? View.VISIBLE : View.GONE);
        if (isDoodle) {
            int pProg = Math.max(0, Math.min(85, Math.round((stagedWallpaper.getPatternIntensity() - 0.15f) * 100f)));
            seekPatternIntensity.setProgress(pProg);
            tvPatternIntensityPct.setText(Math.round(stagedWallpaper.getPatternIntensity() * 100f) + "%");
        }

        boolean isCustomImage = stagedWallpaper.getType() == ChatWallpaperModel.Type.CUSTOM_IMAGE;
        layoutScaleMode.setVisibility(isCustomImage ? View.VISIBLE : View.GONE);
        if (isCustomImage) {
            switch (stagedWallpaper.getScaleMode()) {
                case FIT_CENTER:
                    chipFitCenter.setChecked(true);
                    break;
                case CENTER:
                    chipCenter.setChecked(true);
                    break;
                case FILL:
                    chipFill.setChecked(true);
                    break;
                case CENTER_CROP:
                default:
                    chipCenterCrop.setChecked(true);
                    break;
            }
        }

        isSyncingControls = false;
    }

    private void refreshGrid() {
        List<ChatWallpaperModel> list = new ArrayList<>();
        if (ChatWallpaperModel.CATEGORY_MY_PHOTOS.equals(currentCategory)) {
            if (customPhotoEntry != null) {
                list.add(customPhotoEntry);
            }
            layoutMyPhotosEmpty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
        } else {
            layoutMyPhotosEmpty.setVisibility(View.GONE);
            list.addAll(WallpaperRepository.getWallpapersByCategory(currentCategory));
            if (ChatWallpaperModel.CATEGORY_ALL.equals(currentCategory) && customPhotoEntry != null) {
                list.add(0, customPhotoEntry);
            }
        }

        String selectedId = stagedWallpaper != null ? stagedWallpaper.getId() : "system_default";
        wallpaperAdapter.submitList(list, selectedId);
    }

    private void updateLivePreview() {
        ChatWallpaperManager.applyWallpaper(
                this,
                ivPreviewWallpaper,
                viewPreviewDim,
                layoutPreviewBgFallback,
                stagedWallpaper,
                previewDarkMode
        );
        ThemeManager.PaletteTokens tokens = ThemeManager.getPaletteTokens(
                this,
                com.zez.app.util.PreferencesHelper.getThemePalette(this),
                previewDarkMode,
                com.zez.app.util.PreferencesHelper.isDynamicColorEnabled(this)
        );
        int accent = com.zez.app.util.PreferencesHelper.getAccentColorInt(this);
        int onAccent = ThemeManager.getContrastTextColor(accent);
        if (previewIncomingBubble != null) {
            previewIncomingBubble.setBackgroundTintList(android.content.res.ColorStateList.valueOf(tokens.messageIncoming));
        }
        if (previewIncomingText != null) previewIncomingText.setTextColor(tokens.textPrimary);
        if (previewIncomingTime != null) previewIncomingTime.setTextColor(tokens.textSecondary);
        if (previewOutgoingBubble != null) {
            previewOutgoingBubble.setBackgroundTintList(android.content.res.ColorStateList.valueOf(accent));
        }
        if (previewOutgoingText != null) previewOutgoingText.setTextColor(onAccent);
        if (previewOutgoingTime != null) {
            previewOutgoingTime.setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(onAccent, 200));
        }
        if (previewInputBar != null) {
            previewInputBar.setBackgroundTintList(android.content.res.ColorStateList.valueOf(tokens.surface));
        }
        if (previewInputHint != null) previewInputHint.setTextColor(tokens.textMuted);
    }

    private void importSelectedPhoto(@NonNull Uri uri) {
        Toast.makeText(this, "Preparing photo...", Toast.LENGTH_SHORT).show();
        ChatWallpaperManager.importGalleryImage(this, uri, new ChatWallpaperManager.ImportCallback() {
            @Override
            public void onSuccess(@NonNull ChatWallpaperModel importedModel) {
                if (isFinishing() || isDestroyed()) return;
                float lightDim = stagedWallpaper != null ? stagedWallpaper.getLightDimOverlay() : 0f;
                float darkDim = stagedWallpaper != null ? stagedWallpaper.getDarkDimOverlay() : 0f;
                float brightness = stagedWallpaper != null ? stagedWallpaper.getBrightness() : 1f;
                importedModel.setLightDimOverlay(lightDim);
                importedModel.setDarkDimOverlay(darkDim);
                importedModel.setBrightness(brightness);

                customPhotoEntry = importedModel;
                stagedWallpaper = new ChatWallpaperModel(importedModel);
                currentCategory = ChatWallpaperModel.CATEGORY_MY_PHOTOS;
                categoryAdapter.setSelectedCategory(currentCategory);
                syncControlsFromStaged();
                refreshGrid();
                updateLivePreview();
            }

            @Override
            public void onError(@NonNull String message) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(WallpaperPickerActivity.this, message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void applyStagedWallpaper() {
        if (stagedWallpaper == null) return;
        if (isConversationMode) {
            ChatWallpaperManager.setConversationWallpaper(this, conversationKey, stagedWallpaper);
            Toast.makeText(this, "Wallpaper applied to this chat", Toast.LENGTH_SHORT).show();
        } else {
            ChatWallpaperManager.setGlobalWallpaper(this, stagedWallpaper);
            Toast.makeText(this, "Global wallpaper updated for all chats", Toast.LENGTH_SHORT).show();
        }
        setResult(RESULT_OK);
        finish();
    }

    private void confirmResetWallpaper() {
        String title = isConversationMode ? "Reset Chat Wallpaper?" : "Reset Global Wallpaper?";
        String msg = isConversationMode
                ? "This chat will return to using your global default wallpaper. Other custom chats will not be affected."
                : "This will reset your global default wallpaper to the theme default. Individual chat wallpapers will remain unchanged.";

        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setMessage(msg)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reset", (dialog, which) -> {
                    if (isConversationMode) {
                        ChatWallpaperManager.resetConversationWallpaper(this, conversationKey);
                        Toast.makeText(this, "Reset to global default wallpaper", Toast.LENGTH_SHORT).show();
                    } else {
                        ChatWallpaperManager.resetGlobalWallpaper(this);
                        Toast.makeText(this, "Global wallpaper reset to default", Toast.LENGTH_SHORT).show();
                    }
                    setResult(RESULT_OK);
                    finish();
                })
                .show();
    }
}

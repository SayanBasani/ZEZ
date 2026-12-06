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

    private SeekBar seekDim;
    private TextView tvDimPct;
    private SeekBar seekBrightness;
    private TextView tvBrightnessPct;
    private SeekBar seekPatternIntensity;
    private TextView tvPatternIntensityPct;
    private ChipGroup cgScaleMode;
    private Chip chipCenterCrop, chipFitCenter, chipCenter, chipFill;
    private MaterialButton btnApply;
    private MaterialButton btnReset;

    private WallpaperCategoryAdapter categoryAdapter;
    private WallpaperAdapter wallpaperAdapter;

    private ChatWallpaperModel stagedWallpaper;
    private ChatWallpaperModel customPhotoEntry;
    private String currentCategory = ChatWallpaperModel.CATEGORY_ALL;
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

        seekDim = findViewById(R.id.seek_wallpaper_dim);
        tvDimPct = findViewById(R.id.tv_wallpaper_dim_pct);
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
            float dim = stagedWallpaper != null ? stagedWallpaper.getDimOverlay() : 0f;
            float brightness = stagedWallpaper != null ? stagedWallpaper.getBrightness() : 1f;
            float intensity = stagedWallpaper != null ? stagedWallpaper.getPatternIntensity() : 0.55f;

            stagedWallpaper = new ChatWallpaperModel(selected);
            stagedWallpaper.setDimOverlay(dim);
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
        seekDim.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (isSyncingControls || stagedWallpaper == null) return;
                stagedWallpaper.setDimOverlay(progress / 100f);
                tvDimPct.setText(progress + "%");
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

        int dimPct = Math.round(stagedWallpaper.getDimOverlay() * 100f);
        seekDim.setProgress(dimPct);
        tvDimPct.setText(dimPct + "%");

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
                stagedWallpaper
        );
    }

    private void importSelectedPhoto(@NonNull Uri uri) {
        Toast.makeText(this, "Preparing photo...", Toast.LENGTH_SHORT).show();
        ChatWallpaperManager.importGalleryImage(this, uri, new ChatWallpaperManager.ImportCallback() {
            @Override
            public void onSuccess(@NonNull ChatWallpaperModel importedModel) {
                if (isFinishing() || isDestroyed()) return;
                float dim = stagedWallpaper != null ? stagedWallpaper.getDimOverlay() : 0f;
                float brightness = stagedWallpaper != null ? stagedWallpaper.getBrightness() : 1f;
                importedModel.setDimOverlay(dim);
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

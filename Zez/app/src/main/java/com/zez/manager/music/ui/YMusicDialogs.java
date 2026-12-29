package com.zez.manager.music.ui;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.zez.manager.R;
import com.zez.manager.music.model.MusicTrack;
import com.zez.manager.music.player.MusicAudioFxController;
import com.zez.manager.music.player.MusicPlayerManager;
import com.zez.manager.music.player.MusicPlayerService;
import com.zez.manager.music.util.MusicPlaylistManager;
import com.zez.manager.music.util.YouTubeApiHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Shared YMusicV4 Material 3 interactive sheets:
 * - Equalizer & AudioFX (9 presets, 5 bands, Bass Boost, Stereo Virtualizer)
 * - Playback Speed & Pitch control
 * - Sleep Timer (presets + custom slider + End of current track)
 * - Lyrics viewer (lrclib.net backed + copy/web fallback)
 * - Interactive Queue ("Up Next") with Auto-Play Radio switch, Move-Up & Remove
 * - Local Playlists manager
 */
public final class YMusicDialogs {

    private YMusicDialogs() {}

    public interface PlaylistSelectionCallback {
        void onPlaylistSelected(MusicPlaylistManager.MusicPlaylist playlist);
    }

    public static void showEqualizerSheet(Context context) {
        if (context == null) return;
        BottomSheetDialog dialog = new BottomSheetDialog(context, R.style.Theme_Zez_BottomSheetDialog);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_sheet_top_rounded);
        root.setPadding(dp(context, 20), dp(context, 14), dp(context, 20), dp(context, 24));

        // Handle
        View handle = new View(context);
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(context, 40), dp(context, 4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handle.setLayoutParams(handleLp);
        handle.setBackgroundResource(R.drawable.bg_pill_indicator);
        root.addView(handle);

        // Header + Master Switch
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, dp(context, 12), 0, dp(context, 8));

        TextView title = new TextView(context);
        title.setText("Equalizer & AudioFX");
        title.setTextSize(18f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(ContextCompat.getColor(context, R.color.theme_text_primary));
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(title);

        SwitchMaterial swEnabled = new SwitchMaterial(context);
        swEnabled.setChecked(MusicAudioFxController.isEnabled(context));
        header.addView(swEnabled);
        root.addView(header);

        // Preset selector horizontal chips
        HorizontalScrollView presetScroll = new HorizontalScrollView(context);
        presetScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout presetRow = new LinearLayout(context);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetRow.setPadding(0, dp(context, 4), 0, dp(context, 12));
        presetScroll.addView(presetRow);
        root.addView(presetScroll);

        String[] bandLabels = {"60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz"};
        final SeekBar[] bandBars = new SeekBar[bandLabels.length];
        final TextView[] bandValueTexts = new TextView[bandLabels.length];

        LinearLayout bandsContainer = new LinearLayout(context);
        bandsContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(bandsContainer);

        Runnable syncUiValues = () -> {
            float[] dbVals = MusicAudioFxController.getBandDbValues(context, bandLabels.length);
            for (int i = 0; i < bandLabels.length; i++) {
                int progress = Math.round((dbVals[i] + 12f) * 10f); // 0..240
                if (bandBars[i] != null) bandBars[i].setProgress(Math.max(0, Math.min(240, progress)));
                if (bandValueTexts[i] != null) {
                    bandValueTexts[i].setText(String.format(Locale.US, "%+.0f dB", dbVals[i]));
                }
            }
        };

        Runnable rebuildPresetChips = new Runnable() {
            @Override
            public void run() {
                presetRow.removeAllViews();
                int activeIdx = MusicAudioFxController.getPresetIndex(context);
                for (int i = 0; i < MusicAudioFxController.PRESET_NAMES.length; i++) {
                    final int idx = i;
                    TextView chip = new TextView(context);
                    chip.setText(MusicAudioFxController.PRESET_NAMES[i]);
                    chip.setTextSize(12f);
                    boolean isSel = i == activeIdx;
                    chip.setTypeface(null, isSel ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                    chip.setTextColor(isSel ? Color.WHITE : ContextCompat.getColor(context, R.color.theme_text_secondary));
                    chip.setBackgroundResource(isSel ? R.drawable.bg_mode_toggle_active : R.drawable.bg_mode_toggle_normal);
                    chip.setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.setMarginEnd(dp(context, 8));
                    chip.setLayoutParams(lp);
                    chip.setOnClickListener(v -> {
                        if (idx < MusicAudioFxController.PRESET_NAMES.length - 1) {
                            MusicAudioFxController.setPresetIndex(context, idx);
                            swEnabled.setChecked(true);
                            MusicPlayerManager.getInstance().notifyAudioFxChanged();
                            syncUiValues.run();
                            this.run();
                        }
                    });
                    presetRow.addView(chip);
                }
            }
        };
        rebuildPresetChips.run();

        for (int i = 0; i < bandLabels.length; i++) {
            final int bandIdx = i;
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(context, 4), 0, dp(context, 4));

            TextView lbl = new TextView(context);
            lbl.setText(bandLabels[i]);
            lbl.setTextSize(12f);
            lbl.setTextColor(ContextCompat.getColor(context, R.color.theme_text_secondary));
            lbl.setLayoutParams(new LinearLayout.LayoutParams(dp(context, 54), ViewGroup.LayoutParams.WRAP_CONTENT));
            row.addView(lbl);

            SeekBar sb = new SeekBar(context);
            sb.setMax(240);
            sb.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            bandBars[i] = sb;
            row.addView(sb);

            TextView valTv = new TextView(context);
            valTv.setTextSize(12f);
            valTv.setGravity(Gravity.END);
            valTv.setTextColor(ContextCompat.getColor(context, R.color.primary));
            valTv.setLayoutParams(new LinearLayout.LayoutParams(dp(context, 56), ViewGroup.LayoutParams.WRAP_CONTENT));
            bandValueTexts[i] = valTv;
            row.addView(valTv);

            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    float db = (progress / 10f) - 12f;
                    valTv.setText(String.format(Locale.US, "%+.0f dB", db));
                    MusicAudioFxController.setCustomBandDb(context, bandIdx, db);
                    swEnabled.setChecked(true);
                    MusicPlayerManager.getInstance().notifyAudioFxChanged();
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) { rebuildPresetChips.run(); }
            });
            bandsContainer.addView(row);
        }
        syncUiValues.run();

        // Bass Boost & Virtualizer
        addFxStrengthSlider(context, root, "Bass Boost", MusicAudioFxController.getBassBoost(context), (val) -> {
            MusicAudioFxController.setBassBoost(context, val);
            swEnabled.setChecked(true);
            MusicPlayerManager.getInstance().notifyAudioFxChanged();
        });
        addFxStrengthSlider(context, root, "Spatial Virtualizer", MusicAudioFxController.getVirtualizer(context), (val) -> {
            MusicAudioFxController.setVirtualizer(context, val);
            swEnabled.setChecked(true);
            MusicPlayerManager.getInstance().notifyAudioFxChanged();
        });

        swEnabled.setOnCheckedChangeListener((btn, isChecked) -> {
            MusicAudioFxController.setEnabled(context, isChecked);
            MusicPlayerManager.getInstance().notifyAudioFxChanged();
        });

        LinearLayout footer = new LinearLayout(context);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END);
        footer.setPadding(0, dp(context, 12), 0, 0);

        Button btnReset = new Button(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnReset.setText("Reset");
        btnReset.setOnClickListener(v -> {
            MusicAudioFxController.resetAll(context);
            swEnabled.setChecked(false);
            MusicPlayerManager.getInstance().notifyAudioFxChanged();
            dialog.dismiss();
            showEqualizerSheet(context);
        });
        footer.addView(btnReset);

        Button btnDone = new Button(context);
        btnDone.setText("Done");
        LinearLayout.LayoutParams doneLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        doneLp.setMarginStart(dp(context, 10));
        btnDone.setLayoutParams(doneLp);
        btnDone.setOnClickListener(v -> dialog.dismiss());
        footer.addView(btnDone);
        root.addView(footer);

        dialog.setContentView(root);
        dialog.show();
    }

    private interface IntConsumer { void accept(int value); }

    private static void addFxStrengthSlider(Context context, LinearLayout parent, String label, int currentVal, IntConsumer onChange) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(context, 8), 0, dp(context, 2));

        TextView lbl = new TextView(context);
        lbl.setText(label);
        lbl.setTextSize(13f);
        lbl.setTypeface(null, android.graphics.Typeface.BOLD);
        lbl.setTextColor(ContextCompat.getColor(context, R.color.theme_text_primary));
        lbl.setLayoutParams(new LinearLayout.LayoutParams(dp(context, 118), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(lbl);

        SeekBar sb = new SeekBar(context);
        sb.setMax(1000);
        sb.setProgress(Math.max(0, Math.min(1000, currentVal)));
        sb.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(sb);

        TextView pct = new TextView(context);
        pct.setText((currentVal / 10) + "%");
        pct.setTextSize(12f);
        pct.setGravity(Gravity.END);
        pct.setTextColor(ContextCompat.getColor(context, R.color.primary));
        pct.setLayoutParams(new LinearLayout.LayoutParams(dp(context, 44), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(pct);

        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                pct.setText((progress / 10) + "%");
                onChange.accept(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        parent.addView(row);
    }

    public static void showSpeedPitchSheet(Context context) {
        if (context == null) return;
        BottomSheetDialog dialog = new BottomSheetDialog(context, R.style.Theme_Zez_BottomSheetDialog);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_sheet_top_rounded);
        root.setPadding(dp(context, 20), dp(context, 14), dp(context, 20), dp(context, 24));

        View handle = new View(context);
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(context, 40), dp(context, 4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handle.setLayoutParams(handleLp);
        handle.setBackgroundResource(R.drawable.bg_pill_indicator);
        root.addView(handle);

        TextView title = new TextView(context);
        title.setText("Playback Speed & Pitch");
        title.setTextSize(18f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(ContextCompat.getColor(context, R.color.theme_text_primary));
        title.setPadding(0, dp(context, 12), 0, dp(context, 10));
        root.addView(title);

        final float[] speedRef = {MusicPlayerManager.getInstance().getPlaybackSpeed()};
        final float[] pitchRef = {MusicPlayerManager.getInstance().getPlaybackPitch()};

        TextView tvSpeed = new TextView(context);
        tvSpeed.setText(String.format(Locale.US, "Speed: %.2fx", speedRef[0]));
        tvSpeed.setTextSize(14f);
        tvSpeed.setTypeface(null, android.graphics.Typeface.BOLD);
        tvSpeed.setTextColor(ContextCompat.getColor(context, R.color.theme_text_primary));
        root.addView(tvSpeed);

        SeekBar sbSpeed = new SeekBar(context);
        sbSpeed.setMax(175); // 0.25 to 2.00
        sbSpeed.setProgress(Math.round((speedRef[0] - 0.25f) * 100f));
        sbSpeed.setPadding(0, dp(context, 6), 0, dp(context, 10));
        root.addView(sbSpeed);

        // Speed Preset Chips matching YMusicV4 AudioFxSheet
        HorizontalScrollView chipScroll = new HorizontalScrollView(context);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(context);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        float[] presets = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f};
        for (float spVal : presets) {
            TextView chip = new TextView(context);
            chip.setText(String.format(Locale.US, "%.2gx", spVal));
            chip.setTextSize(12f);
            boolean active = Math.abs(speedRef[0] - spVal) < 0.03f;
            chip.setTextColor(active ? Color.WHITE : ContextCompat.getColor(context, R.color.theme_text_secondary));
            chip.setBackgroundResource(active ? R.drawable.bg_mode_toggle_active : R.drawable.bg_mode_toggle_normal);
            chip.setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(context, 8));
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                speedRef[0] = spVal;
                sbSpeed.setProgress(Math.round((spVal - 0.25f) * 100f));
                tvSpeed.setText(String.format(Locale.US, "Speed: %.2fx", spVal));
                MusicPlayerManager.getInstance().setPlaybackSpeedAndPitch(speedRef[0], pitchRef[0]);
            });
            chipRow.addView(chip);
        }
        chipScroll.addView(chipRow);
        root.addView(chipScroll);

        TextView tvPitch = new TextView(context);
        tvPitch.setText(String.format(Locale.US, "Pitch: %.2fx", pitchRef[0]));
        tvPitch.setTextSize(14f);
        tvPitch.setTypeface(null, android.graphics.Typeface.BOLD);
        tvPitch.setTextColor(ContextCompat.getColor(context, R.color.theme_text_primary));
        tvPitch.setPadding(0, dp(context, 14), 0, dp(context, 4));
        root.addView(tvPitch);

        SeekBar sbPitch = new SeekBar(context);
        sbPitch.setMax(100); // 0.50 to 1.50
        sbPitch.setProgress(Math.round((pitchRef[0] - 0.5f) * 100f));
        root.addView(sbPitch);

        sbSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                speedRef[0] = 0.25f + (progress / 100f);
                tvSpeed.setText(String.format(Locale.US, "Speed: %.2fx", speedRef[0]));
                MusicPlayerManager.getInstance().setPlaybackSpeedAndPitch(speedRef[0], pitchRef[0]);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        sbPitch.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                pitchRef[0] = 0.5f + (progress / 100f);
                tvPitch.setText(String.format(Locale.US, "Pitch: %.2fx", pitchRef[0]));
                MusicPlayerManager.getInstance().setPlaybackSpeedAndPitch(speedRef[0], pitchRef[0]);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        LinearLayout footer = new LinearLayout(context);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END);
        footer.setPadding(0, dp(context, 16), 0, 0);

        Button btnReset = new Button(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnReset.setText("Reset (1.0x)");
        btnReset.setOnClickListener(v -> {
            speedRef[0] = 1.0f;
            pitchRef[0] = 1.0f;
            sbSpeed.setProgress(75);
            sbPitch.setProgress(50);
            tvSpeed.setText("Speed: 1.00x");
            tvPitch.setText("Pitch: 1.00x");
            MusicPlayerManager.getInstance().setPlaybackSpeedAndPitch(1.0f, 1.0f);
        });
        footer.addView(btnReset);

        Button btnOk = new Button(context);
        btnOk.setText("OK");
        LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        okLp.setMarginStart(dp(context, 10));
        btnOk.setLayoutParams(okLp);
        btnOk.setOnClickListener(v -> dialog.dismiss());
        footer.addView(btnOk);
        root.addView(footer);

        dialog.setContentView(root);
        dialog.show();
    }

    public static void showSleepTimerSheet(Context context) {
        if (context == null) return;
        String[] labels = {
                "15 minutes",
                "30 minutes",
                "45 minutes",
                "60 minutes",
                "90 minutes",
                "End of current song",
                "Turn off sleep timer"
        };
        long remMs = MusicPlayerManager.getInstance().getSleepTimerRemainingMs();
        String titleStr = remMs == -1L
                ? "Sleep Timer (Ends after track)"
                : (remMs > 0L ? String.format(Locale.US, "Sleep Timer (%d min left)", (remMs + 59999) / 60000) : "Sleep Timer");
        new MaterialAlertDialogBuilder(context)
                .setTitle(titleStr)
                .setItems(labels, (d, which) -> {
                    if (which == 0) MusicPlayerManager.getInstance().setSleepTimerMinutes(15);
                    else if (which == 1) MusicPlayerManager.getInstance().setSleepTimerMinutes(30);
                    else if (which == 2) MusicPlayerManager.getInstance().setSleepTimerMinutes(45);
                    else if (which == 3) MusicPlayerManager.getInstance().setSleepTimerMinutes(60);
                    else if (which == 4) MusicPlayerManager.getInstance().setSleepTimerMinutes(90);
                    else if (which == 5) MusicPlayerManager.getInstance().setSleepAfterCurrentTrack(true);
                    else MusicPlayerManager.getInstance().setSleepTimerMinutes(0);
                    Toast.makeText(context, which == 6 ? "Sleep timer turned off" : ("Sleep timer: " + labels[which]), Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    public static void showLyricsSheet(Context context, MusicTrack track) {
        if (context == null || track == null) return;
        BottomSheetDialog dialog = new BottomSheetDialog(context, R.style.Theme_Zez_BottomSheetDialog);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_sheet_top_rounded);
        root.setPadding(dp(context, 20), dp(context, 14), dp(context, 20), dp(context, 24));

        View handle = new View(context);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(context, 40), dp(context, 4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        handle.setLayoutParams(hLp);
        handle.setBackgroundResource(R.drawable.bg_pill_indicator);
        root.addView(handle);

        TextView tvTitle = new TextView(context);
        tvTitle.setText("Lyrics · " + track.getTitle());
        tvTitle.setTextSize(17f);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        tvTitle.setTextColor(ContextCompat.getColor(context, R.color.theme_text_primary));
        tvTitle.setPadding(0, dp(context, 12), 0, dp(context, 4));
        root.addView(tvTitle);

        TextView tvArtist = new TextView(context);
        tvArtist.setText(track.getArtist());
        tvArtist.setTextSize(12f);
        tvArtist.setTextColor(ContextCompat.getColor(context, R.color.theme_text_muted));
        tvArtist.setPadding(0, 0, 0, dp(context, 12));
        root.addView(tvArtist);

        ProgressBar pb = new ProgressBar(context);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(dp(context, 36), dp(context, 36));
        pbLp.gravity = Gravity.CENTER_HORIZONTAL;
        pb.setLayoutParams(pbLp);
        root.addView(pb);

        ScrollView scroll = new ScrollView(context);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 340)));
        TextView tvLyrics = new TextView(context);
        tvLyrics.setTextSize(15f);
        tvLyrics.setLineSpacing(0f, 1.35f);
        tvLyrics.setTextColor(ContextCompat.getColor(context, R.color.theme_text_primary));
        tvLyrics.setTextIsSelectable(true);
        scroll.addView(tvLyrics);
        scroll.setVisibility(View.GONE);
        root.addView(scroll);

        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, dp(context, 12), 0, 0);

        Button btnWeb = new Button(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnWeb.setText("Search Web");
        btnWeb.setOnClickListener(v -> {
            try {
                String q = Uri.encode(track.getTitle() + " " + track.getArtist() + " lyrics");
                context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + q)));
            } catch (Exception ignored) {}
        });
        actions.addView(btnWeb);

        Button btnCopy = new Button(context);
        btnCopy.setText("Copy");
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.setMarginStart(dp(context, 10));
        btnCopy.setLayoutParams(cLp);
        btnCopy.setEnabled(false);
        btnCopy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Lyrics", tvLyrics.getText()));
                Toast.makeText(context, "Lyrics copied", Toast.LENGTH_SHORT).show();
            }
        });
        actions.addView(btnCopy);
        root.addView(actions);

        dialog.setContentView(root);
        dialog.show();

        YouTubeApiHelper.getInstance().fetchLyrics(track.getTitle(), track.getArtist(), new YouTubeApiHelper.Callback<YouTubeApiHelper.LyricsResult>() {
            @Override
            public void onSuccess(YouTubeApiHelper.LyricsResult res) {
                pb.setVisibility(View.GONE);
                scroll.setVisibility(View.VISIBLE);
                String text = (res.plainLyrics != null && !res.plainLyrics.trim().isEmpty())
                        ? res.plainLyrics.trim()
                        : res.syncedLyrics.replaceAll("\\[\\d{2}:\\d{2}(\\.\\d{2,3})?\\]\\s*", "").trim();
                tvLyrics.setText(text.isEmpty() ? "No lyrics found." : text);
                btnCopy.setEnabled(!text.isEmpty());
            }

            @Override
            public void onError(Exception e) {
                pb.setVisibility(View.GONE);
                scroll.setVisibility(View.VISIBLE);
                tvLyrics.setText("Lyrics not found in offline lyrics catalog.\nTap \"Search Web\" below to look them up.");
            }
        });
    }

    public static void showAddToPlaylistDialog(Context context, MusicTrack track) {
        if (context == null || track == null) return;
        List<MusicPlaylistManager.MusicPlaylist> playlists = MusicPlaylistManager.getPlaylists(context);
        String[] labels = new String[playlists.size() + 1];
        labels[0] = "+ Create new playlist";
        for (int i = 0; i < playlists.size(); i++) {
            MusicPlaylistManager.MusicPlaylist p = playlists.get(i);
            int count = p.tracks != null ? p.tracks.size() : 0;
            labels[i + 1] = p.name + " (" + count + " songs)";
        }
        new MaterialAlertDialogBuilder(context)
                .setTitle("Add to Playlist")
                .setItems(labels, (d, which) -> {
                    if (which == 0) {
                        EditText input = new EditText(context);
                        input.setHint("Playlist name");
                        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
                        int pad = dp(context, 20);
                        LinearLayout box = new LinearLayout(context);
                        box.setPadding(pad, dp(context, 8), pad, 0);
                        box.addView(input, new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                        new MaterialAlertDialogBuilder(context)
                                .setTitle("New Playlist")
                                .setView(box)
                                .setPositiveButton("Create & Add", (d2, w2) -> {
                                    String name = input.getText().toString().trim();
                                    if (!name.isEmpty()) {
                                        MusicPlaylistManager.MusicPlaylist created = MusicPlaylistManager.createPlaylist(context, name);
                                        if (created != null) {
                                            MusicPlaylistManager.addTrackToPlaylist(context, created.id, track);
                                            Toast.makeText(context, "Added to \"" + name + "\"", Toast.LENGTH_SHORT).show();
                                        }
                                    }
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    } else {
                        MusicPlaylistManager.MusicPlaylist chosen = playlists.get(which - 1);
                        boolean added = MusicPlaylistManager.addTrackToPlaylist(context, chosen.id, track);
                        Toast.makeText(context, added ? "Added to " + chosen.name : "Already in " + chosen.name, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    public static void showQueueSheet(Context context) {
        if (context == null) return;
        BottomSheetDialog queueDialog = new BottomSheetDialog(context, R.style.Theme_Zez_BottomSheetDialog);
        View view = LayoutInflater.from(context).inflate(R.layout.bottom_sheet_queue, null);
        queueDialog.setContentView(view);

        TextView tvHeading = view.findViewById(R.id.tv_queue_heading);
        TextView tvEmpty = view.findViewById(R.id.tv_queue_empty);
        Button btnClear = view.findViewById(R.id.btn_queue_clear);
        SwitchMaterial swAutoRadio = view.findViewById(R.id.switch_queue_auto_radio);
        RecyclerView rvQueue = view.findViewById(R.id.rv_player_queue);

        if (swAutoRadio != null) {
            swAutoRadio.setChecked(MusicPlayerManager.getInstance().isAutoPlaySimilar());
            swAutoRadio.setOnCheckedChangeListener((b, checked) -> {
                MusicPlayerManager.getInstance().setAutoPlaySimilar(checked);
                Toast.makeText(context, checked ? "Auto-play similar songs ON" : "Auto-play similar songs OFF", Toast.LENGTH_SHORT).show();
            });
        }

        final QueueSheetAdapter adapter = new QueueSheetAdapter(context,
                idx -> {
                    queueDialog.dismiss();
                    MusicPlayerManager.getInstance().playQueueIndex(idx);
                },
                idx -> MusicPlayerManager.getInstance().removeFromQueue(idx),
                idx -> {
                    if (idx > 0) MusicPlayerManager.getInstance().moveQueueItem(idx, idx - 1);
                });

        rvQueue.setLayoutManager(new LinearLayoutManager(context));
        rvQueue.setAdapter(adapter);

        Runnable refreshQueue = () -> {
            List<MusicTrack> q = MusicPlayerManager.getInstance().getQueue();
            int cur = MusicPlayerManager.getInstance().getCurrentIndex();
            adapter.update(q, cur);
            if (q == null || q.isEmpty()) {
                tvEmpty.setVisibility(View.VISIBLE);
                rvQueue.setVisibility(View.GONE);
                tvHeading.setText("Up Next · Empty");
            } else {
                tvEmpty.setVisibility(View.GONE);
                rvQueue.setVisibility(View.VISIBLE);
                tvHeading.setText("Up Next (" + q.size() + ")");
            }
        };

        MusicPlayerManager.PlayerListener qListener = new MusicPlayerManager.PlayerListener() {
            @Override public void onTrackChanged(MusicTrack track) { refreshQueue.run(); }
            @Override public void onPlaybackStateChanged(boolean isPlaying, boolean isBuffering) {}
            @Override public void onProgressUpdate(int currentSeconds, int totalSeconds) {}
            @Override public void onError(String error) {}
            @Override public void onQueueChanged(List<MusicTrack> queue, int currentIndex) { refreshQueue.run(); }
        };

        MusicPlayerManager.getInstance().registerListener(qListener);
        queueDialog.setOnDismissListener(d -> MusicPlayerManager.getInstance().unregisterListener(qListener));

        btnClear.setOnClickListener(v -> {
            MusicPlayerManager.getInstance().clearQueue();
            Toast.makeText(context, "Cleared upcoming tracks", Toast.LENGTH_SHORT).show();
        });

        refreshQueue.run();
        queueDialog.show();
    }

    private static class QueueSheetAdapter extends RecyclerView.Adapter<QueueSheetAdapter.VH> {
        interface OnIntClick { void onClick(int position); }
        private final Context context;
        private final OnIntClick onPlay;
        private final OnIntClick onRemove;
        private final OnIntClick onMoveUp;
        private List<MusicTrack> items = new ArrayList<>();
        private int activeIndex = -1;

        QueueSheetAdapter(Context context, OnIntClick onPlay, OnIntClick onRemove, OnIntClick onMoveUp) {
            this.context = context;
            this.onPlay = onPlay;
            this.onRemove = onRemove;
            this.onMoveUp = onMoveUp;
        }

        void update(List<MusicTrack> newItems, int activeIdx) {
            items = newItems != null ? new ArrayList<>(newItems) : new ArrayList<>();
            activeIndex = activeIdx;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(context, 16), dp(context, 10), dp(context, 8), dp(context, 10));
            row.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new VH(row, context);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            MusicTrack t = items.get(position);
            boolean isCurrent = position == activeIndex;
            h.ivPlay.setVisibility(isCurrent ? View.VISIBLE : View.GONE);
            h.tvIdx.setVisibility(isCurrent ? View.GONE : View.VISIBLE);
            h.tvIdx.setText(String.valueOf(position + 1));
            h.tvIdx.setTextColor(ContextCompat.getColor(context, R.color.theme_text_muted));
            h.tvTitle.setText(t.getTitle());
            h.tvTitle.setTextColor(ContextCompat.getColor(context, isCurrent ? R.color.primary : R.color.theme_text_primary));
            h.tvSub.setText(t.getArtist() + " · " + t.getDuration());
            h.itemView.setBackgroundColor(isCurrent ? 0x14E53935 : Color.TRANSPARENT);

            h.itemView.setOnClickListener(v -> onPlay.onClick(h.getAdapterPosition()));
            h.btnUp.setVisibility(position > 0 && !isCurrent ? View.VISIBLE : View.INVISIBLE);
            h.btnUp.setOnClickListener(v -> onMoveUp.onClick(h.getAdapterPosition()));
            h.btnDel.setOnClickListener(v -> onRemove.onClick(h.getAdapterPosition()));
        }

        @Override
        public int getItemCount() { return items.size(); }

        static class VH extends RecyclerView.ViewHolder {
            final android.widget.ImageView ivPlay;
            final TextView tvIdx, tvTitle, tvSub;
            final ImageButton btnUp, btnDel;

            VH(LinearLayout row, Context ctx) {
                super(row);
                ivPlay = new android.widget.ImageView(ctx);
                ivPlay.setImageResource(R.drawable.ic_play_arrow);
                ivPlay.setColorFilter(ContextCompat.getColor(ctx, R.color.primary));
                ivPlay.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
                ivPlay.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, 28), dp(ctx, 20)));
                ivPlay.setVisibility(View.GONE);
                row.addView(ivPlay);

                tvIdx = new TextView(ctx);
                tvIdx.setTextSize(13f);
                tvIdx.setTypeface(null, android.graphics.Typeface.BOLD);
                tvIdx.setGravity(Gravity.CENTER);
                tvIdx.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, 28), ViewGroup.LayoutParams.WRAP_CONTENT));
                row.addView(tvIdx);

                LinearLayout info = new LinearLayout(ctx);
                info.setOrientation(LinearLayout.VERTICAL);
                info.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                info.setPadding(dp(ctx, 8), 0, dp(ctx, 8), 0);

                tvTitle = new TextView(ctx);
                tvTitle.setTextSize(14f);
                tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
                tvTitle.setMaxLines(1);
                tvTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
                info.addView(tvTitle);

                tvSub = new TextView(ctx);
                tvSub.setTextSize(12f);
                tvSub.setMaxLines(1);
                tvSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
                tvSub.setTextColor(ContextCompat.getColor(ctx, R.color.theme_text_muted));
                info.addView(tvSub);
                row.addView(info);

                btnUp = new ImageButton(ctx);
                btnUp.setImageResource(R.drawable.ic_chevron_up);
                btnUp.setBackgroundColor(Color.TRANSPARENT);
                btnUp.setColorFilter(ContextCompat.getColor(ctx, R.color.theme_icon_tint));
                btnUp.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36)));
                row.addView(btnUp);

                btnDel = new ImageButton(ctx);
                btnDel.setImageResource(R.drawable.ic_close);
                btnDel.setBackgroundColor(Color.TRANSPARENT);
                btnDel.setColorFilter(ContextCompat.getColor(ctx, R.color.theme_text_muted));
                btnDel.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36)));
                row.addView(btnDel);
            }
        }
    }

    public static void expandBottomSheet(BottomSheetDialog dialog) {
        if (dialog == null) return;
        View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet != null) {
            BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(sheet);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            behavior.setSkipCollapsed(true);
        }
    }

    private static int dp(Context ctx, int dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }
}

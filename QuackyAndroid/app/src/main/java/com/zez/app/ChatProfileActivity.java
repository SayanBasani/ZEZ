package com.zez.app;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;

import com.bumptech.glide.Glide;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.zez.app.model.ChatUser;
import com.zez.app.theme.ThemeManager;
import com.zez.app.util.ChatApiClient;
import com.zez.app.util.ChatPreferencesHelper;
import com.zez.app.util.PreferencesHelper;
import com.zez.app.wallpaper.WallpaperPickerActivity;

/**
 * Modern WhatsApp/Play Store style Profile & Chat Settings hub opened from Chats overflow menu.
 */
public class ChatProfileActivity extends AppCompatActivity {

    private static final String[] QUICK_STATUSES = new String[] {
            "Available",
            "Busy",
            "At work",
            "In a meeting",
            "Hey there! I am using Quacky"
    };

    private ImageView ivAvatar;
    private TextView tvHeroName;
    private EditText etName;
    private EditText etStatus;
    private TextView tvPhone;
    private TextView tvThemeModeValue;
    private MaterialButton btnSave;
    private ChipGroup cgQuickStatus;

    private ActivityResultLauncher<String> avatarPickerLauncher;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(ThemeManager.wrapContext(newBase));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat_profile);

        ivAvatar = findViewById(R.id.iv_profile_hero_avatar);
        tvHeroName = findViewById(R.id.tv_profile_hero_name);
        etName = findViewById(R.id.et_profile_name);
        etStatus = findViewById(R.id.et_profile_status);
        tvPhone = findViewById(R.id.tv_profile_phone);
        tvThemeModeValue = findViewById(R.id.tv_profile_theme_mode);
        btnSave = findViewById(R.id.btn_profile_save);
        cgQuickStatus = findViewById(R.id.cg_quick_status);

        avatarPickerLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(),
                uri -> {
                    if (uri != null) {
                        uploadAvatar(uri);
                    }
                }
        );

        ImageButton btnBack = findViewById(R.id.btn_profile_back);
        if (btnBack != null) {
            btnBack.setOnClickListener(v -> finish());
        }

        View btnPickPhoto = findViewById(R.id.btn_profile_pick_photo);
        if (btnPickPhoto != null) {
            btnPickPhoto.setOnClickListener(v -> avatarPickerLauncher.launch("image/*"));
        }

        if (ivAvatar != null) {
            ivAvatar.setOnClickListener(v -> {
                String avatarPath = ChatPreferencesHelper.getUserAvatar(this);
                if (avatarPath != null && !avatarPath.isEmpty()) {
                    String fullUrl = ChatApiClient.getAbsoluteMediaUrl(this, avatarPath);
                    Intent viewer = new Intent(this, ImageViewerActivity.class);
                    viewer.putExtra(ImageViewerActivity.EXTRA_URI, fullUrl);
                    viewer.putExtra(ImageViewerActivity.EXTRA_NAME, "Profile Photo");
                    viewer.putExtra(ImageViewerActivity.EXTRA_IS_PROFILE_VIEW, true);
                    viewer.putExtra(ImageViewerActivity.EXTRA_CAN_EDIT, true);
                    startActivity(viewer);
                } else {
                    avatarPickerLauncher.launch("image/*");
                }
            });
        }

        setupQuickStatusChips();

        if (btnSave != null) {
            btnSave.setOnClickListener(v -> saveProfile());
        }

        View rowWallpaper = findViewById(R.id.row_profile_wallpaper);
        if (rowWallpaper != null) {
            rowWallpaper.setOnClickListener(v ->
                    startActivity(new Intent(this, WallpaperPickerActivity.class)));
        }

        View rowLinkedDevices = findViewById(R.id.row_profile_linked_devices);
        if (rowLinkedDevices != null) {
            rowLinkedDevices.setOnClickListener(v ->
                    startActivity(new Intent(this, LinkedDevicesActivity.class)));
        }

        View rowThemeMode = findViewById(R.id.row_profile_theme_mode);
        if (rowThemeMode != null) {
            rowThemeMode.setOnClickListener(v -> showThemeModeChooser());
        }

        bindProfileData();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAvatarAndThemeLabel();
    }

    private void bindProfileData() {
        String name = ChatPreferencesHelper.getUserName(this);
        String status = ChatPreferencesHelper.getStatusMessage(this);
        String phone = ChatPreferencesHelper.getUserPhone(this);

        if (tvHeroName != null) {
            tvHeroName.setText(name != null && !name.isEmpty() ? name : "Quacky User");
        }
        if (etName != null) {
            etName.setText(name);
        }
        if (etStatus != null) {
            etStatus.setText(status);
        }
        if (tvPhone != null) {
            tvPhone.setText(phone != null && !phone.isEmpty() ? phone : "Not set");
        }
        refreshAvatarAndThemeLabel();
    }

    private void refreshAvatarAndThemeLabel() {
        String avatarPath = ChatPreferencesHelper.getUserAvatar(this);
        if (ivAvatar != null && avatarPath != null && !avatarPath.isEmpty()) {
            String fullUrl = ChatApiClient.getAbsoluteMediaUrl(this, avatarPath);
            Glide.with(this)
                    .load(fullUrl)
                    .placeholder(R.drawable.ic_person)
                    .error(R.drawable.ic_person)
                    .circleCrop()
                    .into(ivAvatar);
        }
        if (tvThemeModeValue != null) {
            tvThemeModeValue.setText(getThemeModeLabel(PreferencesHelper.getThemeMode(this)));
        }
    }

    private void setupQuickStatusChips() {
        if (cgQuickStatus == null) return;
        cgQuickStatus.removeAllViews();
        for (String preset : QUICK_STATUSES) {
            Chip chip = new Chip(this);
            chip.setText(preset);
            chip.setTextSize(12f);
            chip.setEnsureMinTouchTargetSize(false);
            chip.setOnClickListener(v -> {
                if (etStatus != null) {
                    etStatus.setText(preset);
                    etStatus.setSelection(preset.length());
                }
            });
            cgQuickStatus.addView(chip);
        }
    }

    private void saveProfile() {
        String newName = etName != null ? etName.getText().toString().trim() : "";
        String newStatus = etStatus != null ? etStatus.getText().toString().trim() : "";
        if (newName.isEmpty()) {
            if (etName != null) {
                etName.setError("Name cannot be empty");
                etName.requestFocus();
            }
            return;
        }
        if (newStatus.isEmpty()) {
            newStatus = "Available";
        }
        String userId = ChatPreferencesHelper.getUserId(this);
        ChatPreferencesHelper.saveUserName(this, newName);
        ChatPreferencesHelper.saveStatusMessage(this, newStatus);
        if (tvHeroName != null) {
            tvHeroName.setText(newName);
        }
        if (btnSave != null) {
            btnSave.setEnabled(false);
        }

        ChatApiClient.updateProfile(this, userId, newName, null, newStatus, new ChatApiClient.ChatCallback<ChatUser>() {
            @Override
            public void onSuccess(ChatUser user) {
                if (btnSave != null) btnSave.setEnabled(true);
                Toast.makeText(ChatProfileActivity.this, "Profile updated", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(String errorMessage) {
                if (btnSave != null) btnSave.setEnabled(true);
                Toast.makeText(ChatProfileActivity.this, "Saved locally (offline)", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void uploadAvatar(Uri uri) {
        String userId = ChatPreferencesHelper.getUserId(this);
        Toast.makeText(this, "Updating profile photo...", Toast.LENGTH_SHORT).show();
        ChatApiClient.uploadAvatar(this, uri, userId, new ChatApiClient.ChatCallback<String>() {
            @Override
            public void onSuccess(String relativeAvatarUrl) {
                ChatPreferencesHelper.saveUserAvatar(ChatProfileActivity.this, relativeAvatarUrl);
                Toast.makeText(ChatProfileActivity.this, "Profile photo updated", Toast.LENGTH_SHORT).show();
                refreshAvatarAndThemeLabel();
            }

            @Override
            public void onError(String errorMessage) {
                Toast.makeText(ChatProfileActivity.this, "Photo update failed: " + errorMessage, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showThemeModeChooser() {
        final String[] labels = new String[] { "Follow System", "Light", "Dark" };
        final int[] modes = new int[] {
                AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                AppCompatDelegate.MODE_NIGHT_NO,
                AppCompatDelegate.MODE_NIGHT_YES
        };
        int currentMode = PreferencesHelper.getThemeMode(this);
        int checked = 0;
        for (int i = 0; i < modes.length; i++) {
            if (modes[i] == currentMode) {
                checked = i;
                break;
            }
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Theme Mode")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    int chosen = modes[which];
                    PreferencesHelper.setThemeMode(this, chosen);
                    AppCompatDelegate.setDefaultNightMode(chosen);
                    dialog.dismiss();
                    recreate();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static String getThemeModeLabel(int mode) {
        if (mode == AppCompatDelegate.MODE_NIGHT_NO) return "Light";
        if (mode == AppCompatDelegate.MODE_NIGHT_YES) return "Dark";
        return "Follow System";
    }
}

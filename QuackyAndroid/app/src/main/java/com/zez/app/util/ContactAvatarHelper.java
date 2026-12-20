package com.zez.app.util;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.zez.app.R;

/**
 * Shared avatar binder that loads a circular profile photo via Glide or falls back
 * to deterministic colored initials (preserving clean visuals when no photo exists).
 */
public final class ContactAvatarHelper {

    private static final int[] AVATAR_COLORS = {
            0xFF2563EB, // Blue
            0xFF0D9488, // Teal
            0xFF7C3AED, // Violet
            0xFFDB2777, // Pink
            0xFFD97706, // Amber
            0xFF059669, // Emerald
            0xFF4F46E5, // Indigo
            0xFFE11D48  // Rose
    };

    private ContactAvatarHelper() {}

    public static void bindAvatar(@NonNull Context context,
                                  @NonNull ImageView ivAvatar,
                                  @Nullable TextView tvInitials,
                                  @Nullable String avatarUrl,
                                  @Nullable String displayName) {
        if (avatarUrl != null && !avatarUrl.trim().isEmpty()) {
            String fullUrl = ChatApiClient.getAbsoluteMediaUrl(context, avatarUrl.trim());
            ivAvatar.setImageTintList(null);
            ivAvatar.clearColorFilter();
            ivAvatar.setBackground(null);
            ivAvatar.setPadding(0, 0, 0, 0);
            if (tvInitials != null) {
                tvInitials.setVisibility(View.GONE);
            }
            Glide.with(context.getApplicationContext())
                    .load(fullUrl)
                    .circleCrop()
                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                    .placeholder(R.drawable.bg_circle_glass)
                    .error(R.drawable.bg_circle_glass)
                    .into(ivAvatar);
            return;
        }

        Glide.with(context.getApplicationContext()).clear(ivAvatar);
        ivAvatar.setImageDrawable(null);
        ivAvatar.setImageTintList(null);
        ivAvatar.clearColorFilter();
        ivAvatar.setBackgroundTintList(null);
        ivAvatar.setPadding(0, 0, 0, 0);
        GradientDrawable solidCircle = new GradientDrawable();
        solidCircle.setShape(GradientDrawable.OVAL);
        solidCircle.setColor(pickColor(displayName));
        ivAvatar.setBackground(solidCircle);

        if (tvInitials != null) {
            tvInitials.setText(extractInitials(displayName));
            tvInitials.setTextColor(Color.WHITE);
            tvInitials.setVisibility(View.VISIBLE);
        }
    }

    @NonNull
    public static String extractInitials(@Nullable String name) {
        if (name == null || name.trim().isEmpty()) return "?";
        String cleaned = name.replaceAll("\\([^)]*\\)", " ").trim();
        if (cleaned.isEmpty()) cleaned = name.trim();
        String[] parts = cleaned.split("\\s+");
        if (parts.length >= 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
            return (String.valueOf(parts[0].charAt(0)) + parts[1].charAt(0)).toUpperCase();
        }
        return String.valueOf(cleaned.charAt(0)).toUpperCase();
    }

    public static int pickColor(@Nullable String seed) {
        if (seed == null || seed.isEmpty()) return AVATAR_COLORS[0];
        int idx = Math.abs(seed.hashCode()) % AVATAR_COLORS.length;
        return AVATAR_COLORS[idx];
    }
}

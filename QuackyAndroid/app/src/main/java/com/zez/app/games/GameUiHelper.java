package com.zez.app.games;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.animation.OvershootInterpolator;

import androidx.annotation.NonNull;

import com.google.android.material.color.MaterialColors;
import com.zez.app.R;

/**
 * Shared UI styling and lightweight tactile animation helpers for QuackyAndroid games.
 * Uses semantic ?attr/colorTheme* tokens so all 8 palettes and Light/Dark modes stay consistent.
 */
public final class GameUiHelper {

    private GameUiHelper() {}

    public static void stylePlayerCard(@NonNull View card, boolean highlighted, int activeStrokeColor) {
        Context ctx = card.getContext();
        float density = ctx.getResources().getDisplayMetrics().density;
        int surface = MaterialColors.getColor(card, R.attr.colorThemeSurface, 0xFF1E293B);
        int bgDeep = MaterialColors.getColor(card, R.attr.colorThemeBackground, 0xFF0F172A);
        int border = MaterialColors.getColor(card, R.attr.colorThemeBorder, 0xFF334155);

        GradientDrawable gd = new GradientDrawable();
        gd.setColor(highlighted ? surface : bgDeep);
        gd.setCornerRadius(16f * density);
        int strokePx = Math.round((highlighted ? 2.5f : 1.0f) * density);
        gd.setStroke(strokePx, highlighted ? activeStrokeColor : border);
        card.setBackground(gd);

        card.animate()
                .scaleX(highlighted ? 1.03f : 0.98f)
                .scaleY(highlighted ? 1.03f : 0.98f)
                .alpha(highlighted ? 1.0f : 0.78f)
                .setDuration(180)
                .start();
    }

    public static void popMark(@NonNull View view) {
        view.setScaleX(0.55f);
        view.setScaleY(0.55f);
        view.setAlpha(0.5f);
        view.animate()
                .scaleX(1.0f)
                .scaleY(1.0f)
                .alpha(1.0f)
                .setDuration(220)
                .setInterpolator(new OvershootInterpolator(1.6f))
                .start();
    }

    public static void pulseWin(@NonNull View view) {
        view.animate()
                .scaleX(1.06f)
                .scaleY(1.06f)
                .setDuration(180)
                .withEndAction(() -> view.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .setDuration(180)
                        .start())
                .start();
    }
}

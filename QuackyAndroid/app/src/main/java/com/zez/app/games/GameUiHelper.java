package com.zez.app.games;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.animation.OvershootInterpolator;

import androidx.annotation.NonNull;

import com.google.android.material.color.MaterialColors;
import com.zez.app.R;

import java.util.WeakHashMap;

/**
 * Shared UI styling and lightweight tactile animation helpers for QuackyAndroid games.
 * Uses semantic ?attr/colorTheme* tokens and pooled GradientDrawables so every turn is allocation-free.
 */
public final class GameUiHelper {

    private static final WeakHashMap<View, GradientDrawable> CARD_BG_POOL = new WeakHashMap<>();

    private GameUiHelper() {}

    public static void stylePlayerCard(@NonNull View card, boolean highlighted, int activeStrokeColor) {
        Context ctx = card.getContext();
        float density = ctx.getResources().getDisplayMetrics().density;
        int surface = MaterialColors.getColor(card, R.attr.colorThemeSurface, 0xFF1E293B);
        int bgDeep = MaterialColors.getColor(card, R.attr.colorThemeBackground, 0xFF0F172A);
        int border = MaterialColors.getColor(card, R.attr.colorThemeBorder, 0xFF334155);

        GradientDrawable gd = CARD_BG_POOL.get(card);
        if (gd == null) {
            gd = new GradientDrawable();
            gd.setCornerRadius(16f * density);
            CARD_BG_POOL.put(card, gd);
            card.setBackgroundTintList(null);
            card.setBackground(gd);
        }
        gd.setColor(highlighted ? surface : bgDeep);
        int strokePx = Math.round((highlighted ? 2.5f : 1.0f) * density);
        gd.setStroke(strokePx, highlighted ? activeStrokeColor : border);

        float targetScale = highlighted ? 1.03f : 0.98f;
        float targetAlpha = highlighted ? 1.0f : 0.78f;
        if (Math.abs(card.getScaleX() - targetScale) > 0.005f || Math.abs(card.getAlpha() - targetAlpha) > 0.01f) {
            if (!ValueAnimator.areAnimatorsEnabled()) {
                card.setScaleX(targetScale);
                card.setScaleY(targetScale);
                card.setAlpha(targetAlpha);
            } else {
                card.animate()
                        .scaleX(targetScale)
                        .scaleY(targetScale)
                        .alpha(targetAlpha)
                        .setDuration(180)
                        .start();
            }
        }
    }

    public static void popMark(@NonNull View view) {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            view.setScaleX(1.0f);
            view.setScaleY(1.0f);
            view.setAlpha(1.0f);
            return;
        }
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
        if (!ValueAnimator.areAnimatorsEnabled()) return;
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

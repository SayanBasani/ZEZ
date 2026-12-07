package com.zez.app.theme;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Typeface;

import androidx.appcompat.app.AppCompatDelegate;

import com.google.android.material.color.DynamicColors;
import com.zez.app.R;
import com.zez.app.util.PreferencesHelper;

public final class ThemeManager {

    private ThemeManager() {}

    /**
     * Called once in Application.onCreate() to setup initial night mode & dynamic colors
     */
    public static void init(Application application) {
        int mode = PreferencesHelper.getThemeMode(application);
        AppCompatDelegate.setDefaultNightMode(mode);
    }

    /**
     * Applies the user selected palette theme to an Activity before setContentView.
     */
    public static void applyTheme(Activity activity) {
        applyTheme(activity, false);
    }

    /**
     * Applies the user selected palette theme to an Activity before setContentView.
     * @param isFullscreen Whether the activity is a fullscreen window (e.g. CallActivity, ImageViewerActivity)
     */
    public static void applyTheme(Activity activity, boolean isFullscreen) {
        int themeResId = getThemeResId(activity, isFullscreen);
        activity.setTheme(themeResId);

        if (!isFullscreen) {
            int fontOverlay = getFontOverlayResId(activity);
            if (fontOverlay != 0) {
                activity.getTheme().applyStyle(fontOverlay, true);
            }
        }

        if (PreferencesHelper.isDynamicColorEnabled(activity) && DynamicColors.isDynamicColorAvailable()) {
            DynamicColors.applyIfAvailable(activity);
        }

        if (activity.getWindow() != null) {
            int bg = resolveThemeColor(activity, R.attr.colorThemeBackground);
            activity.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(bg));

            if (!isFullscreen) {
                int surface = resolveThemeColor(activity, R.attr.colorThemeSurface);
                activity.getWindow().setStatusBarColor(surface);
                activity.getWindow().setNavigationBarColor(surface);

                boolean isDark = isDarkMode(activity);
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                    android.view.View decor = activity.getWindow().getDecorView();
                    int flags = decor.getSystemUiVisibility();
                    if (isDark) {
                        flags &= ~android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                            flags &= ~android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                        }
                    } else {
                        flags |= android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                            flags |= android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                        }
                    }
                    decor.setSystemUiVisibility(flags);
                }
            }
        }
    }

    /**
     * Returns the style overlay for the user's selected font family.
     */
    /**
     * Wraps an Activity's base context with the user's persisted global font scale.
     */
    public static Context wrapContext(Context newBase) {
        float fontScale = PreferencesHelper.getFontScale(newBase);
        Configuration config = new Configuration(newBase.getResources().getConfiguration());
        if (Math.abs(config.fontScale - fontScale) < 0.001f) {
            return newBase;
        }
        config.fontScale = fontScale;
        return newBase.createConfigurationContext(config);
    }

    /**
     * Resolves a Typeface for one of the 9 supported system font family identifiers.
     */
    public static Typeface getTypefaceForFamily(String family) {
        if (family == null) return Typeface.SANS_SERIF;
        switch (family) {
            case PreferencesHelper.FONT_FAMILY_LIGHT:
                return Typeface.create("sans-serif-light", Typeface.NORMAL);
            case PreferencesHelper.FONT_FAMILY_CONDENSED:
                return Typeface.create("sans-serif-condensed", Typeface.NORMAL);
            case PreferencesHelper.FONT_FAMILY_MEDIUM:
                return Typeface.create("sans-serif-medium", Typeface.NORMAL);
            case PreferencesHelper.FONT_FAMILY_BLACK:
                return Typeface.create("sans-serif-black", Typeface.NORMAL);
            case PreferencesHelper.FONT_FAMILY_SERIF:
                return Typeface.SERIF;
            case PreferencesHelper.FONT_FAMILY_MONOSPACE:
                return Typeface.MONOSPACE;
            case PreferencesHelper.FONT_FAMILY_CASUAL:
                return Typeface.create("casual", Typeface.NORMAL);
            case PreferencesHelper.FONT_FAMILY_CURSIVE:
                return Typeface.create("cursive", Typeface.NORMAL);
            case PreferencesHelper.FONT_FAMILY_SANS:
            default:
                return Typeface.SANS_SERIF;
        }
    }

    public static int getFontOverlayResId(Context context) {
        return getFontOverlayResIdForFamily(PreferencesHelper.getFontFamily(context));
    }

    public static int getFontOverlayResIdForFamily(String family) {
        if (family == null) return R.style.ThemeOverlay_Zez_Font_Sans;
        switch (family) {
            case PreferencesHelper.FONT_FAMILY_LIGHT:
                return R.style.ThemeOverlay_Zez_Font_Light;
            case PreferencesHelper.FONT_FAMILY_CONDENSED:
                return R.style.ThemeOverlay_Zez_Font_Condensed;
            case PreferencesHelper.FONT_FAMILY_MEDIUM:
                return R.style.ThemeOverlay_Zez_Font_Medium;
            case PreferencesHelper.FONT_FAMILY_BLACK:
                return R.style.ThemeOverlay_Zez_Font_Black;
            case PreferencesHelper.FONT_FAMILY_SERIF:
                return R.style.ThemeOverlay_Zez_Font_Serif;
            case PreferencesHelper.FONT_FAMILY_MONOSPACE:
                return R.style.ThemeOverlay_Zez_Font_Monospace;
            case PreferencesHelper.FONT_FAMILY_CASUAL:
                return R.style.ThemeOverlay_Zez_Font_Casual;
            case PreferencesHelper.FONT_FAMILY_CURSIVE:
                return R.style.ThemeOverlay_Zez_Font_Cursive;
            case PreferencesHelper.FONT_FAMILY_SANS:
            default:
                return R.style.ThemeOverlay_Zez_Font_Sans;
        }
    }

    /**
     * Resolves an attribute color dynamically from the current theme.
     */
    public static int resolveThemeColor(Context context, int attrResId) {
        if (context == null) return android.graphics.Color.parseColor("#22C55E");
        android.util.TypedValue typedValue = new android.util.TypedValue();
        if (context.getTheme() != null && context.getTheme().resolveAttribute(attrResId, typedValue, true)) {
            return typedValue.data;
        }
        return androidx.core.content.ContextCompat.getColor(context, R.color.primary);
    }

    /**
     * Gets the primary accent color of the currently selected theme.
     */
    public static int getPrimaryColor(Context context) {
        return resolveThemeColor(context, R.attr.colorThemePrimary);
    }

    /**
     * Gets a subtle semi-transparent primary highlight color for selection rows.
     */
    public static int getSelectionHighlightColor(Context context) {
        int primary = getPrimaryColor(context);
        return android.graphics.Color.argb(0x2E, android.graphics.Color.red(primary), android.graphics.Color.green(primary), android.graphics.Color.blue(primary));
    }

    /**
     * Resolves the theme resource ID based on user preferences.
     */
    public static int getThemeResId(Context context, boolean isFullscreen) {
        if (isFullscreen) {
            return R.style.Theme_Zez_Fullscreen;
        }

        String palette = PreferencesHelper.getThemePalette(context);
        if (palette == null) {
            palette = PreferencesHelper.PALETTE_GRAPHITE;
        }

        switch (palette) {
            case PreferencesHelper.PALETTE_ARCTIC:
                return R.style.Theme_Zez_Arctic;
            case PreferencesHelper.PALETTE_MIDNIGHT:
                return R.style.Theme_Zez_Midnight;
            case PreferencesHelper.PALETTE_AMOLED:
                return R.style.Theme_Zez_Amoled;
            case PreferencesHelper.PALETTE_OCEAN:
                return R.style.Theme_Zez_Ocean;
            case PreferencesHelper.PALETTE_SAGE:
                return R.style.Theme_Zez_Sage;
            case PreferencesHelper.PALETTE_SUNSET:
                return R.style.Theme_Zez_Sunset;
            case PreferencesHelper.PALETTE_ROSE:
                return R.style.Theme_Zez_Rose;
            case PreferencesHelper.PALETTE_GRAPHITE:
            default:
                return R.style.Theme_Zez_Graphite;
        }
    }

    /**
     * Changes appearance mode (System Default, Light, Dark).
     */
    public static void setAppearanceMode(Activity activity, int mode) {
        PreferencesHelper.setThemeMode(activity, mode);
        AppCompatDelegate.setDefaultNightMode(mode);
    }

    /**
     * Changes color palette and recreates activity smoothly.
     */
    public static void setPalette(Activity activity, String palette) {
        PreferencesHelper.setThemePalette(activity, palette);
        activity.recreate();
    }

    /**
     * Toggles Dynamic Colors (Material You) on Android 12+.
     */
    public static void setDynamicColors(Activity activity, boolean enabled) {
        PreferencesHelper.setDynamicColorEnabled(activity, enabled);
        activity.recreate();
    }

    /**
     * Resets appearance to System Default, Graphite palette, Dynamic Colors Off.
     */
    public static void resetAppearance(Activity activity) {
        PreferencesHelper.resetAppearance(activity);
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        activity.recreate();
    }

    /**
     * Checks if current context is currently rendering dark mode.
     */
    public static boolean isDarkMode(Context context) {
        int currentNightMode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return currentNightMode == Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * Checks if dynamic color is supported on this Android OS version (Android 12+ / API 31+).
     */
    public static boolean isDynamicColorSupported() {
        return DynamicColors.isDynamicColorAvailable();
    }

    /**
     * Returns an accessible foreground text color (dark ink or white) for a given background color.
     */
    public static int getContrastTextColor(int backgroundColor) {
        double luminance = androidx.core.graphics.ColorUtils.calculateLuminance(backgroundColor);
        return luminance > 0.42 ? android.graphics.Color.parseColor("#0F172A") : android.graphics.Color.WHITE;
    }

    /**
     * Centralized semantic color tokens for any palette + light/dark mode (+ optional Material You).
     */
    public static final class PaletteTokens {
        public final int background;
        public final int surface;
        public final int surfaceVariant;
        public final int border;
        public final int primary;
        public final int onPrimary;
        public final int accent;
        public final int textPrimary;
        public final int textSecondary;
        public final int textMuted;
        public final int messageOutgoing;
        public final int messageIncoming;
        public final int success;

        PaletteTokens(int background, int surface, int surfaceVariant, int border,
                      int primary, int onPrimary, int accent,
                      int textPrimary, int textSecondary, int textMuted,
                      int messageOutgoing, int messageIncoming, int success) {
            this.background = background;
            this.surface = surface;
            this.surfaceVariant = surfaceVariant;
            this.border = border;
            this.primary = primary;
            this.onPrimary = onPrimary;
            this.accent = accent;
            this.textPrimary = textPrimary;
            this.textSecondary = textSecondary;
            this.textMuted = textMuted;
            this.messageOutgoing = messageOutgoing;
            this.messageIncoming = messageIncoming;
            this.success = success;
        }
    }

    public static PaletteTokens getPaletteTokens(Context baseContext, String palette, boolean isNight, boolean useDynamic) {
        Configuration cfg = new Configuration(baseContext.getResources().getConfiguration());
        cfg.uiMode = (cfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (isNight ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        Context modeCtx = baseContext.createConfigurationContext(cfg);

        int bgRes, surfRes, varRes, bdrRes, priRes, accRes, tpRes, tsRes, tmRes;
        String key = palette != null ? palette : PreferencesHelper.PALETTE_GRAPHITE;
        if (isNight) {
            switch (key) {
                case PreferencesHelper.PALETTE_ARCTIC:
                    bgRes = R.color.arctic_dark_bg; surfRes = R.color.arctic_dark_surface; varRes = R.color.arctic_dark_surface_variant;
                    bdrRes = R.color.arctic_dark_border; priRes = R.color.arctic_dark_primary; accRes = R.color.arctic_dark_accent;
                    tpRes = R.color.arctic_dark_text_primary; tsRes = R.color.arctic_dark_text_secondary; tmRes = R.color.arctic_dark_text_muted;
                    break;
                case PreferencesHelper.PALETTE_MIDNIGHT:
                    bgRes = R.color.midnight_dark_bg; surfRes = R.color.midnight_dark_surface; varRes = R.color.midnight_dark_surface_variant;
                    bdrRes = R.color.midnight_dark_border; priRes = R.color.midnight_dark_primary; accRes = R.color.midnight_dark_accent;
                    tpRes = R.color.midnight_dark_text_primary; tsRes = R.color.midnight_dark_text_secondary; tmRes = R.color.midnight_dark_text_muted;
                    break;
                case PreferencesHelper.PALETTE_AMOLED:
                    bgRes = R.color.amoled_dark_bg; surfRes = R.color.amoled_dark_surface; varRes = R.color.amoled_dark_surface_variant;
                    bdrRes = R.color.amoled_dark_border; priRes = R.color.amoled_dark_primary; accRes = R.color.amoled_dark_accent;
                    tpRes = R.color.amoled_dark_text_primary; tsRes = R.color.amoled_dark_text_secondary; tmRes = R.color.amoled_dark_text_muted;
                    break;
                case PreferencesHelper.PALETTE_OCEAN:
                    bgRes = R.color.ocean_dark_bg; surfRes = R.color.ocean_dark_surface; varRes = R.color.ocean_dark_surface_variant;
                    bdrRes = R.color.ocean_dark_border; priRes = R.color.ocean_dark_primary; accRes = R.color.ocean_dark_accent;
                    tpRes = R.color.ocean_dark_text_primary; tsRes = R.color.ocean_dark_text_secondary; tmRes = R.color.ocean_dark_text_muted;
                    break;
                case PreferencesHelper.PALETTE_SAGE:
                    bgRes = R.color.sage_dark_bg; surfRes = R.color.sage_dark_surface; varRes = R.color.sage_dark_surface_variant;
                    bdrRes = R.color.sage_dark_border; priRes = R.color.sage_dark_primary; accRes = R.color.sage_dark_accent;
                    tpRes = R.color.sage_dark_text_primary; tsRes = R.color.sage_dark_text_secondary; tmRes = R.color.sage_dark_text_muted;
                    break;
                case PreferencesHelper.PALETTE_SUNSET:
                    bgRes = R.color.sunset_dark_bg; surfRes = R.color.sunset_dark_surface; varRes = R.color.sunset_dark_surface_variant;
                    bdrRes = R.color.sunset_dark_border; priRes = R.color.sunset_dark_primary; accRes = R.color.sunset_dark_accent;
                    tpRes = R.color.sunset_dark_text_primary; tsRes = R.color.sunset_dark_text_secondary; tmRes = R.color.sunset_dark_text_muted;
                    break;
                case PreferencesHelper.PALETTE_ROSE:
                    bgRes = R.color.rose_dark_bg; surfRes = R.color.rose_dark_surface; varRes = R.color.rose_dark_surface_variant;
                    bdrRes = R.color.rose_dark_border; priRes = R.color.rose_dark_primary; accRes = R.color.rose_dark_accent;
                    tpRes = R.color.rose_dark_text_primary; tsRes = R.color.rose_dark_text_secondary; tmRes = R.color.rose_dark_text_muted;
                    break;
                case PreferencesHelper.PALETTE_GRAPHITE:
                default:
                    bgRes = R.color.graphite_dark_bg; surfRes = R.color.graphite_dark_surface; varRes = R.color.graphite_dark_surface_variant;
                    bdrRes = R.color.graphite_dark_border; priRes = R.color.graphite_dark_primary; accRes = R.color.graphite_dark_accent;
                    tpRes = R.color.graphite_dark_text_primary; tsRes = R.color.graphite_dark_text_secondary; tmRes = R.color.graphite_dark_text_muted;
                    break;
            }
        } else {
            switch (key) {
                case PreferencesHelper.PALETTE_ARCTIC:
                    bgRes = R.color.arctic_light_bg; surfRes = R.color.arctic_light_surface; varRes = R.color.arctic_light_surface_variant;
                    bdrRes = R.color.arctic_light_border; priRes = R.color.arctic_light_primary; accRes = R.color.arctic_light_accent;
                    tpRes = R.color.arctic_light_text_primary; tsRes = R.color.arctic_light_text_secondary; tmRes = R.color.arctic_light_text_muted;
                    break;
                case PreferencesHelper.PALETTE_MIDNIGHT:
                    bgRes = R.color.midnight_light_bg; surfRes = R.color.midnight_light_surface; varRes = R.color.midnight_light_surface_variant;
                    bdrRes = R.color.midnight_light_border; priRes = R.color.midnight_light_primary; accRes = R.color.midnight_light_accent;
                    tpRes = R.color.midnight_light_text_primary; tsRes = R.color.midnight_light_text_secondary; tmRes = R.color.midnight_light_text_muted;
                    break;
                case PreferencesHelper.PALETTE_AMOLED:
                    bgRes = R.color.amoled_light_bg; surfRes = R.color.amoled_light_surface; varRes = R.color.amoled_light_surface_variant;
                    bdrRes = R.color.amoled_light_border; priRes = R.color.amoled_light_primary; accRes = R.color.amoled_light_accent;
                    tpRes = R.color.amoled_light_text_primary; tsRes = R.color.amoled_light_text_secondary; tmRes = R.color.amoled_light_text_muted;
                    break;
                case PreferencesHelper.PALETTE_OCEAN:
                    bgRes = R.color.ocean_light_bg; surfRes = R.color.ocean_light_surface; varRes = R.color.ocean_light_surface_variant;
                    bdrRes = R.color.ocean_light_border; priRes = R.color.ocean_light_primary; accRes = R.color.ocean_light_accent;
                    tpRes = R.color.ocean_light_text_primary; tsRes = R.color.ocean_light_text_secondary; tmRes = R.color.ocean_light_text_muted;
                    break;
                case PreferencesHelper.PALETTE_SAGE:
                    bgRes = R.color.sage_light_bg; surfRes = R.color.sage_light_surface; varRes = R.color.sage_light_surface_variant;
                    bdrRes = R.color.sage_light_border; priRes = R.color.sage_light_primary; accRes = R.color.sage_light_accent;
                    tpRes = R.color.sage_light_text_primary; tsRes = R.color.sage_light_text_secondary; tmRes = R.color.sage_light_text_muted;
                    break;
                case PreferencesHelper.PALETTE_SUNSET:
                    bgRes = R.color.sunset_light_bg; surfRes = R.color.sunset_light_surface; varRes = R.color.sunset_light_surface_variant;
                    bdrRes = R.color.sunset_light_border; priRes = R.color.sunset_light_primary; accRes = R.color.sunset_light_accent;
                    tpRes = R.color.sunset_light_text_primary; tsRes = R.color.sunset_light_text_secondary; tmRes = R.color.sunset_light_text_muted;
                    break;
                case PreferencesHelper.PALETTE_ROSE:
                    bgRes = R.color.rose_light_bg; surfRes = R.color.rose_light_surface; varRes = R.color.rose_light_surface_variant;
                    bdrRes = R.color.rose_light_border; priRes = R.color.rose_light_primary; accRes = R.color.rose_light_accent;
                    tpRes = R.color.rose_light_text_primary; tsRes = R.color.rose_light_text_secondary; tmRes = R.color.rose_light_text_muted;
                    break;
                case PreferencesHelper.PALETTE_GRAPHITE:
                default:
                    bgRes = R.color.graphite_light_bg; surfRes = R.color.graphite_light_surface; varRes = R.color.graphite_light_surface_variant;
                    bdrRes = R.color.graphite_light_border; priRes = R.color.graphite_light_primary; accRes = R.color.graphite_light_accent;
                    tpRes = R.color.graphite_light_text_primary; tsRes = R.color.graphite_light_text_secondary; tmRes = R.color.graphite_light_text_muted;
                    break;
            }
        }

        int bg = androidx.core.content.ContextCompat.getColor(modeCtx, bgRes);
        int surf = androidx.core.content.ContextCompat.getColor(modeCtx, surfRes);
        int var = androidx.core.content.ContextCompat.getColor(modeCtx, varRes);
        int bdr = androidx.core.content.ContextCompat.getColor(modeCtx, bdrRes);
        int pri = androidx.core.content.ContextCompat.getColor(modeCtx, priRes);
        int acc = androidx.core.content.ContextCompat.getColor(modeCtx, accRes);
        int tp = androidx.core.content.ContextCompat.getColor(modeCtx, tpRes);
        int ts = androidx.core.content.ContextCompat.getColor(modeCtx, tsRes);
        int tm = androidx.core.content.ContextCompat.getColor(modeCtx, tmRes);
        int success = androidx.core.content.ContextCompat.getColor(modeCtx, R.color.theme_success);

        if (useDynamic && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            try {
                pri = androidx.core.content.ContextCompat.getColor(modeCtx,
                        isNight ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
                acc = androidx.core.content.ContextCompat.getColor(modeCtx,
                        isNight ? android.R.color.system_accent2_200 : android.R.color.system_accent2_500);
            } catch (Exception ignored) {}
        }

        return new PaletteTokens(
                bg, surf, var, bdr,
                pri, android.graphics.Color.WHITE, acc,
                tp, ts, tm,
                pri, var, success
        );
    }
}

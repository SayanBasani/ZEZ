package com.zez.app.wallpaper;

/**
 * Pure-Java non-destructive theme adaptation helpers for chat wallpapers.
 * Keeps original wallpaper assets and user preferences intact while adapting
 * light-mode colors, brightness, and dim scrims for Dark Mode readability.
 */
public final class WallpaperThemeAdapter {

    private WallpaperThemeAdapter() {}

    /**
     * Adapts a light-mode wallpaper primary ARGB color for Dark Mode
     * by preserving hue while clamping HSL lightness into [0.10, 0.20] (never flat black).
     */
    public static int adaptColorForDarkMode(int argb) {
        float[] hsl = rgbToHsl(argb);
        hsl[1] = Math.min(hsl[1], 0.42f);
        if (hsl[2] > 0.22f) {
            hsl[2] = 0.11f + (hsl[2] - 0.22f) * 0.08f;
        }
        hsl[2] = Math.max(0.10f, Math.min(0.20f, hsl[2]));
        return hslToRgb(argb >>> 24, hsl);
    }

    /**
     * Adapts a pattern/secondary ARGB color for Dark Mode so details stay subtly
     * recognizable without competing with foreground message bubbles.
     */
    public static int adaptPatternAccentForDarkMode(int argb) {
        float[] hsl = rgbToHsl(argb);
        hsl[1] = Math.min(hsl[1], 0.45f);
        if (hsl[2] > 0.38f) {
            hsl[2] = 0.22f + (hsl[2] - 0.38f) * 0.16f;
        }
        hsl[2] = Math.max(0.18f, Math.min(0.34f, hsl[2]));
        return hslToRgb(argb >>> 24, hsl);
    }

    /**
     * Returns the dedicated Light/Dark variant wallpaper ID when a paired preset exists, or null.
     */
    public static String resolveVariantId(String wallpaperId, boolean isDarkMode) {
        if (wallpaperId == null) return null;
        if (isDarkMode) {
            switch (wallpaperId) {
                case "doodle_classic_sand": return "doodle_classic_dark";
                case "solid_soft_white": return "solid_charcoal";
                case "solid_cream": return "solid_espresso";
                case "grad_morning": return "grad_twilight";
                case "minimal_paper": return "minimal_horizon";
                case "theme_messenger_classic": return "theme_messenger_dark";
                case "theme_instagram_berry": return "theme_instagram_berry_dark";
                case "theme_instagram_sunset": return "theme_instagram_sunset_dark";
                case "theme_ocean_breeze": return "theme_ocean_breeze_dark";
                default: return null;
            }
        } else {
            switch (wallpaperId) {
                case "doodle_classic_dark": return "doodle_classic_sand";
                case "solid_charcoal": return "solid_soft_white";
                case "solid_espresso": return "solid_cream";
                case "grad_twilight": return "grad_morning";
                case "minimal_horizon": return "minimal_paper";
                case "theme_messenger_dark": return "theme_messenger_classic";
                case "theme_instagram_berry_dark": return "theme_instagram_berry";
                case "theme_instagram_sunset_dark": return "theme_instagram_sunset";
                case "theme_ocean_breeze_dark": return "theme_ocean_breeze";
                default: return null;
            }
        }
    }

    /**
     * Adapts a dark-mode wallpaper primary ARGB color for Light Mode
     * by preserving hue while lifting HSL lightness into [0.82, 0.93] (never harsh black).
     */
    public static int adaptColorForLightMode(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        if (r < 12 && g < 12 && b < 12) {
            return 0xFFE8ECF2;
        }
        float[] hsl = rgbToHsl(argb);
        hsl[1] = Math.min(hsl[1], 0.36f);
        if (hsl[2] < 0.78f) {
            hsl[2] = 0.84f + hsl[2] * 0.10f;
        }
        hsl[2] = Math.max(0.82f, Math.min(0.93f, hsl[2]));
        return hslToRgb(argb >>> 24, hsl);
    }

    /**
     * Adapts a dark pattern/secondary ARGB color for Light Mode so details remain
     * crisp and legible without overpowering foreground bubbles.
     */
    public static int adaptPatternAccentForLightMode(int argb) {
        float[] hsl = rgbToHsl(argb);
        hsl[1] = Math.min(hsl[1], 0.55f);
        if (hsl[2] < 0.40f) {
            hsl[2] = 0.48f + hsl[2] * 0.30f;
        }
        hsl[2] = Math.max(0.42f, Math.min(0.68f, hsl[2]));
        return hslToRgb(argb >>> 24, hsl);
    }

    public static float computeEffectiveDim(float userDim, boolean isDarkMode, boolean isLightWallpaper, ChatWallpaperModel.Type type) {
        if (!isDarkMode) return userDim;
        if (type == ChatWallpaperModel.Type.CUSTOM_IMAGE) {
            return Math.max(userDim, 0.22f);
        }
        return isLightWallpaper ? Math.max(userDim, 0.08f) : userDim;
    }

    public static float computeEffectiveBrightness(float userBrightness, boolean isDarkMode, ChatWallpaperModel.Type type) {
        if (!isDarkMode) return userBrightness;
        if (type == ChatWallpaperModel.Type.CUSTOM_IMAGE) {
            return Math.min(userBrightness, 0.65f);
        }
        return userBrightness;
    }

    static float[] rgbToHsl(int argb) {
        float r = ((argb >> 16) & 0xFF) / 255f;
        float g = ((argb >> 8) & 0xFF) / 255f;
        float b = (argb & 0xFF) / 255f;

        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float l = (max + min) / 2f;
        float h = 0f;
        float s = 0f;

        if (max != min) {
            float d = max - min;
            s = l > 0.5f ? d / (2f - max - min) : d / (max + min);
            if (max == r) {
                h = (g - b) / d + (g < b ? 6f : 0f);
            } else if (max == g) {
                h = (b - r) / d + 2f;
            } else {
                h = (r - g) / d + 4f;
            }
            h /= 6f;
        }
        return new float[]{h, s, l};
    }

    static int hslToRgb(int alpha, float[] hsl) {
        float h = hsl[0];
        float s = hsl[1];
        float l = hsl[2];
        float r, g, b;
        if (s == 0f) {
            r = g = b = l;
        } else {
            float q = l < 0.5f ? l * (1f + s) : l + s - l * s;
            float p = 2f * l - q;
            r = hue2rgb(p, q, h + 1f / 3f);
            g = hue2rgb(p, q, h);
            b = hue2rgb(p, q, h - 1f / 3f);
        }
        int ri = Math.max(0, Math.min(255, Math.round(r * 255f)));
        int gi = Math.max(0, Math.min(255, Math.round(g * 255f)));
        int bi = Math.max(0, Math.min(255, Math.round(b * 255f)));
        return ((alpha & 0xFF) << 24) | (ri << 16) | (gi << 8) | bi;
    }

    private static float hue2rgb(float p, float q, float t) {
        if (t < 0f) t += 1f;
        if (t > 1f) t -= 1f;
        if (t < 1f / 6f) return p + (q - p) * 6f * t;
        if (t < 1f / 2f) return q;
        if (t < 2f / 3f) return p + (q - p) * (2f / 3f - t) * 6f;
        return p;
    }
}

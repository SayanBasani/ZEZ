package com.zez.app.wallpaper;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ChatWallpaperThemeTest {

    @Test
    public void lightWallpaperAdaptsToLowGlareDarkSurfaceWithoutPureBlack() {
        int sand = 0xFFEFEAE2; // #EFEAE2
        int adapted = WallpaperThemeAdapter.adaptColorForDarkMode(sand);
        int r = (adapted >> 16) & 0xFF;
        int g = (adapted >> 8) & 0xFF;
        int b = adapted & 0xFF;
        // Must be dark enough for Dark Mode readability, yet never pure black (#000000)
        assertTrue("Adapted R should be > 15", r > 15);
        assertTrue("Adapted R should be < 70", r < 70);
        assertTrue("Adapted G should be > 15 && < 70", g > 15 && g < 70);
        assertTrue("Adapted B should be > 15 && < 70", b > 15 && b < 70);
    }

    @Test
    public void darkWallpaperAdaptsToDaylightSurfaceWithoutHarshBlack() {
        int amoled = 0xFF000000;
        int adaptedAmoled = WallpaperThemeAdapter.adaptColorForLightMode(amoled);
        assertEquals(0xFFE8ECF2, adaptedAmoled);

        int deepOcean = 0xFF0F2027;
        int adaptedOcean = WallpaperThemeAdapter.adaptColorForLightMode(deepOcean);
        int r = (adaptedOcean >> 16) & 0xFF;
        int g = (adaptedOcean >> 8) & 0xFF;
        int b = adaptedOcean & 0xFF;
        assertTrue("Light-adapted R should be bright (> 190)", r > 190);
        assertTrue("Light-adapted G should be bright (> 190)", g > 190);
        assertTrue("Light-adapted B should be bright (> 190)", b > 190);
    }

    @Test
    public void patternAccentAdaptsBidirectionally() {
        int lightPattern = 0xFFB8AFA3;
        int darkPattern = WallpaperThemeAdapter.adaptPatternAccentForDarkMode(lightPattern);
        int rD = (darkPattern >> 16) & 0xFF;
        assertTrue("Dark pattern accent should stay subdued (< 110)", rD < 110);

        int darkSky = 0xFF1E293B;
        int lightSky = WallpaperThemeAdapter.adaptPatternAccentForLightMode(darkSky);
        int bL = lightSky & 0xFF;
        assertTrue("Light pattern accent should lift for daylight (> 100)", bL > 100);
    }

    @Test
    public void dedicatedLightDarkVariantPairs_resolveSymmetrically() {
        assertEquals("doodle_classic_dark", WallpaperThemeAdapter.resolveVariantId("doodle_classic_sand", true));
        assertEquals("doodle_classic_sand", WallpaperThemeAdapter.resolveVariantId("doodle_classic_dark", false));
        assertEquals("solid_charcoal", WallpaperThemeAdapter.resolveVariantId("solid_soft_white", true));
        assertEquals("solid_soft_white", WallpaperThemeAdapter.resolveVariantId("solid_charcoal", false));
        assertEquals("grad_twilight", WallpaperThemeAdapter.resolveVariantId("grad_morning", true));
        assertEquals("grad_morning", WallpaperThemeAdapter.resolveVariantId("grad_twilight", false));
        assertEquals("theme_messenger_dark", WallpaperThemeAdapter.resolveVariantId("theme_messenger_classic", true));
        assertEquals("theme_messenger_classic", WallpaperThemeAdapter.resolveVariantId("theme_messenger_dark", false));
        assertEquals("theme_instagram_berry_dark", WallpaperThemeAdapter.resolveVariantId("theme_instagram_berry", true));
        assertEquals("theme_instagram_berry", WallpaperThemeAdapter.resolveVariantId("theme_instagram_berry_dark", false));
        assertEquals("theme_instagram_sunset_dark", WallpaperThemeAdapter.resolveVariantId("theme_instagram_sunset", true));
        assertEquals("theme_ocean_breeze_dark", WallpaperThemeAdapter.resolveVariantId("theme_ocean_breeze", true));
        assertNull(WallpaperThemeAdapter.resolveVariantId("custom_123", true));
    }

    @Test
    public void effectiveDimAndBrightness_preserveLightModeAndAdaptDarkMode() {
        assertEquals(0.0f, WallpaperThemeAdapter.computeEffectiveDim(0.0f, false, true, ChatWallpaperModel.Type.DOODLE), 0.001f);
        assertEquals(0.35f, WallpaperThemeAdapter.computeEffectiveDim(0.35f, false, true, ChatWallpaperModel.Type.CUSTOM_IMAGE), 0.001f);
        assertEquals(1.0f, WallpaperThemeAdapter.computeEffectiveBrightness(1.0f, false, ChatWallpaperModel.Type.CUSTOM_IMAGE), 0.001f);

        assertTrue(WallpaperThemeAdapter.computeEffectiveDim(0.0f, true, true, ChatWallpaperModel.Type.CUSTOM_IMAGE) >= 0.22f);
        assertTrue(WallpaperThemeAdapter.computeEffectiveBrightness(1.0f, true, ChatWallpaperModel.Type.CUSTOM_IMAGE) <= 0.65f);
    }
}

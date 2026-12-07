package com.zez.app.wallpaper;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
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
    public void effectiveDimAndBrightness_preserveLightModeAndAdaptDarkMode() {
        assertEquals(0.0f, WallpaperThemeAdapter.computeEffectiveDim(0.0f, false, true, ChatWallpaperModel.Type.DOODLE), 0.001f);
        assertEquals(1.0f, WallpaperThemeAdapter.computeEffectiveBrightness(1.0f, false, ChatWallpaperModel.Type.CUSTOM_IMAGE), 0.001f);

        assertTrue(WallpaperThemeAdapter.computeEffectiveDim(0.0f, true, true, ChatWallpaperModel.Type.CUSTOM_IMAGE) >= 0.25f);
        assertTrue(WallpaperThemeAdapter.computeEffectiveBrightness(1.0f, true, ChatWallpaperModel.Type.CUSTOM_IMAGE) <= 0.60f);
    }
}

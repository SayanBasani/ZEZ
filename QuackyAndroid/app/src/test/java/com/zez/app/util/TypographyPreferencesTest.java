package com.zez.app.util;

import com.zez.app.R;
import com.zez.app.theme.ThemeManager;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class TypographyPreferencesTest {

    @Test
    public void clampFontScale_enforces10To28SpBounds() {
        float minExpected = 10f / 14f;
        float maxExpected = 28f / 14f;

        assertEquals(minExpected, PreferencesHelper.clampFontScale(0.3f), 0.001f);
        assertEquals(maxExpected, PreferencesHelper.clampFontScale(3.5f), 0.001f);
        assertEquals(1.0f, PreferencesHelper.clampFontScale(Float.NaN), 0.001f);
        assertEquals(1.0f, PreferencesHelper.clampFontScale(Float.POSITIVE_INFINITY), 0.001f);
        assertEquals(1.15f, PreferencesHelper.clampFontScale(1.15f), 0.001f);
    }

    @Test
    public void baseSpAndScaleConversions_roundTripAccurately() {
        assertEquals(10f / 14f, PreferencesHelper.baseSpToScale(5f), 0.001f);
        assertEquals(2.0f, PreferencesHelper.baseSpToScale(40f), 0.001f);
        assertEquals(14, PreferencesHelper.scaleToBaseSp(PreferencesHelper.FONT_SCALE_DEFAULT));
        assertEquals(12, PreferencesHelper.scaleToBaseSp(PreferencesHelper.FONT_SCALE_SMALL));
        assertEquals(16, PreferencesHelper.scaleToBaseSp(PreferencesHelper.FONT_SCALE_LARGE));
        assertEquals(18, PreferencesHelper.scaleToBaseSp(PreferencesHelper.FONT_SCALE_HUGE));
        assertEquals(28, PreferencesHelper.scaleToBaseSp(2.0f));
    }

    @Test
    public void allNineFontFamilies_mapToDistinctThemeOverlays() {
        String[] families = {
                PreferencesHelper.FONT_FAMILY_SANS,
                PreferencesHelper.FONT_FAMILY_LIGHT,
                PreferencesHelper.FONT_FAMILY_CONDENSED,
                PreferencesHelper.FONT_FAMILY_MEDIUM,
                PreferencesHelper.FONT_FAMILY_BLACK,
                PreferencesHelper.FONT_FAMILY_SERIF,
                PreferencesHelper.FONT_FAMILY_MONOSPACE,
                PreferencesHelper.FONT_FAMILY_CASUAL,
                PreferencesHelper.FONT_FAMILY_CURSIVE
        };
        int[] overlays = new int[families.length];
        for (int i = 0; i < families.length; i++) {
            overlays[i] = ThemeManager.getFontOverlayResIdForFamily(families[i]);
            assertNotEquals("Overlay must be non-zero for " + families[i], 0, overlays[i]);
            for (int j = 0; j < i; j++) {
                assertNotEquals("Overlays must be distinct for " + families[i] + " and " + families[j],
                        overlays[j], overlays[i]);
            }
        }
        assertEquals(R.style.ThemeOverlay_Zez_Font_Sans, ThemeManager.getFontOverlayResIdForFamily(null));
        assertEquals(R.style.ThemeOverlay_Zez_Font_Sans, ThemeManager.getFontOverlayResIdForFamily("unknown"));
    }
}

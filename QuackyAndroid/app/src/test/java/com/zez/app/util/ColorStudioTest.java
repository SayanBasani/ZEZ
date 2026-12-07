package com.zez.app.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class ColorStudioTest {

    @Test
    public void normalizeHexColor_validatesAndNormalizesSixDigitHex() {
        assertEquals("#2563EB", PreferencesHelper.normalizeHexColor("#2563eb"));
        assertEquals("#10B981", PreferencesHelper.normalizeHexColor(" 10b981 "));
        assertEquals("#FFFFFF", PreferencesHelper.normalizeHexColor("ffffff"));
        assertEquals("#000000", PreferencesHelper.normalizeHexColor("#000000"));
    }

    @Test
    public void normalizeHexColor_rejectsInvalidHexInputs() {
        assertNull(PreferencesHelper.normalizeHexColor(null));
        assertNull(PreferencesHelper.normalizeHexColor(""));
        assertNull(PreferencesHelper.normalizeHexColor("   "));
        assertNull(PreferencesHelper.normalizeHexColor("#123"));
        assertNull(PreferencesHelper.normalizeHexColor("#1234567"));
        assertNull(PreferencesHelper.normalizeHexColor("#GGGGGG"));
        assertNull(PreferencesHelper.normalizeHexColor("notacolor"));
    }
}

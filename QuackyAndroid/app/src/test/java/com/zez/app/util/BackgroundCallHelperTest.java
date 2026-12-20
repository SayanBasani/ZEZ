package com.zez.app.util;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BackgroundCallHelperTest {

    @Test
    public void computeReadinessSummary_requiresRegistrationAndListener() {
        BackgroundCallHelper.ReadinessStatus unregistered =
                BackgroundCallHelper.computeReadinessSummary(false, true, true, true, true);
        assertFalse(unregistered.ready);
        assertTrue(unregistered.summary.contains("Sign in"));

        BackgroundCallHelper.ReadinessStatus paused =
                BackgroundCallHelper.computeReadinessSummary(true, false, true, true, true);
        assertFalse(paused.ready);
        assertTrue(paused.summary.contains("paused"));
    }

    @Test
    public void computeReadinessSummary_checksPermissionsAndBatteryOptimization() {
        BackgroundCallHelper.ReadinessStatus missingNotif =
                BackgroundCallHelper.computeReadinessSummary(true, true, false, true, true);
        assertFalse(missingNotif.ready);

        BackgroundCallHelper.ReadinessStatus missingFullScreen =
                BackgroundCallHelper.computeReadinessSummary(true, true, true, true, false);
        assertFalse(missingFullScreen.ready);
        assertTrue(missingFullScreen.summary.contains("Full-Screen"));

        BackgroundCallHelper.ReadinessStatus missingBattery =
                BackgroundCallHelper.computeReadinessSummary(true, true, true, false, true);
        assertFalse(missingBattery.ready);
        assertTrue(missingBattery.summary.contains("battery"));

        BackgroundCallHelper.ReadinessStatus allReady =
                BackgroundCallHelper.computeReadinessSummary(true, true, true, true, true);
        assertTrue(allReady.ready);
        assertTrue(allReady.summary.contains("closed"));
    }
}

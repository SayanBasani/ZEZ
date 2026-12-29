package com.zez.manager;

import com.zez.manager.alarm.model.AlarmItem;
import com.zez.manager.alarm.util.AlarmHelper;

import org.junit.Test;

import java.util.Arrays;
import java.util.Calendar;

import static org.junit.Assert.*;

/**
 * Unit tests for Phase 6.0 Alarm countdown and selection helpers.
 */
public class Phase6AlarmHelperTest {

    @Test
    public void countdownFormatting_formatsMinutesHoursAndDaysCleanly() {
        long now = 1_700_000_000_000L;
        assertEquals("Rings in less than 1 min", AlarmHelper.formatCountdown(now + 30_000L, now));
        assertEquals("Rings in 45 min", AlarmHelper.formatCountdown(now + 45 * 60_000L, now));
        assertEquals("Rings in 5 hr 15 min", AlarmHelper.formatCountdown(now + (5 * 60 + 15) * 60_000L, now));
        assertEquals("5h 15m", AlarmHelper.formatShortCountdown(now + (5 * 60 + 15) * 60_000L, now));
    }

    @Test
    public void findNextEnabledAlarm_ignoresDisabledAndPicksSoonest() {
        Calendar soonCal = Calendar.getInstance();
        soonCal.add(Calendar.MINUTE, 10);
        Calendar laterCal = Calendar.getInstance();
        laterCal.add(Calendar.HOUR_OF_DAY, 3);

        AlarmItem disabledSoon = new AlarmItem(1L, soonCal.get(Calendar.HOUR_OF_DAY),
                soonCal.get(Calendar.MINUTE), "Disabled", false, true, "", "", new boolean[7]);
        AlarmItem activeLater = new AlarmItem(2L, laterCal.get(Calendar.HOUR_OF_DAY),
                laterCal.get(Calendar.MINUTE), "Later", true, true, "", "", new boolean[7]);
        AlarmItem activeSoon = new AlarmItem(3L, soonCal.get(Calendar.HOUR_OF_DAY),
                soonCal.get(Calendar.MINUTE), "Soonest", true, true, "", "", new boolean[7]);

        AlarmItem next = AlarmHelper.findNextEnabledAlarm(Arrays.asList(disabledSoon, activeLater, activeSoon));
        assertNotNull(next);
        assertEquals(3L, next.id);

        assertNull(AlarmHelper.findNextEnabledAlarm(Arrays.asList(disabledSoon)));
    }

    @Test
    public void parseAlarmsJson_emptyOrMissingReturnsNoPreSetupAlarms() {
        assertTrue(AlarmHelper.parseAlarmsJson(null).isEmpty());
        assertTrue(AlarmHelper.parseAlarmsJson("").isEmpty());
        assertTrue(AlarmHelper.parseAlarmsJson("   ").isEmpty());
        assertTrue(AlarmHelper.parseAlarmsJson("[]").isEmpty());
    }
}

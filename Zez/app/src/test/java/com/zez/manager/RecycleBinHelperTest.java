package com.zez.manager;

import com.zez.manager.gallery.util.RecycleBinHelper;

import org.junit.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;

public class RecycleBinHelperTest {

    @Test
    public void calculateDaysRemaining_freshAndBoundaryCases() {
        long now = 1_700_000_000_000L;
        assertEquals(RecycleBinHelper.RETENTION_DAYS,
                RecycleBinHelper.calculateDaysRemaining(now, now));
        assertEquals(RecycleBinHelper.RETENTION_DAYS,
                RecycleBinHelper.calculateDaysRemaining(0L, now));
        assertEquals(RecycleBinHelper.RETENTION_DAYS,
                RecycleBinHelper.calculateDaysRemaining(now + 10_000L, now));
    }

    @Test
    public void calculateDaysRemaining_elapsedDaysClampedAtZero() {
        long deleted = 1_700_000_000_000L;
        assertEquals(20, RecycleBinHelper.calculateDaysRemaining(
                deleted, deleted + TimeUnit.DAYS.toMillis(10)));
        assertEquals(1, RecycleBinHelper.calculateDaysRemaining(
                deleted, deleted + TimeUnit.DAYS.toMillis(29)));
        assertEquals(0, RecycleBinHelper.calculateDaysRemaining(
                deleted, deleted + TimeUnit.DAYS.toMillis(30)));
        assertEquals(0, RecycleBinHelper.calculateDaysRemaining(
                deleted, deleted + TimeUnit.DAYS.toMillis(45)));
    }

    @Test
    public void formatDaysRemainingBadge_matchesRetentionLabels() {
        long deleted = 1_700_000_000_000L;
        assertEquals("30d", RecycleBinHelper.formatDaysRemainingBadge(deleted, deleted));
        assertEquals("12d", RecycleBinHelper.formatDaysRemainingBadge(
                deleted, deleted + TimeUnit.DAYS.toMillis(18)));
        assertEquals("1d", RecycleBinHelper.formatDaysRemainingBadge(
                deleted, deleted + TimeUnit.DAYS.toMillis(29)));
        assertEquals("Today", RecycleBinHelper.formatDaysRemainingBadge(
                deleted, deleted + TimeUnit.DAYS.toMillis(30)));
        assertEquals("Today", RecycleBinHelper.formatDaysRemainingBadge(
                deleted, deleted + TimeUnit.DAYS.toMillis(35)));
    }

    @Test
    public void parseRecycledItemsJson_handlesCorruptNullAndMissingNames() {
        assertEquals(0, RecycleBinHelper.parseRecycledItemsJson(null).size());
        assertEquals(0, RecycleBinHelper.parseRecycledItemsJson("   ").size());
        assertEquals(0, RecycleBinHelper.parseRecycledItemsJson("{not-valid-json").size());

        String mixedJson = "[null, {\"mediaId\": 10, \"uriString\": \"\"}, {\"mediaId\": 42, \"uriString\": \"content://media/external/images/42\", \"deletedTime\": 1700000000000}]";
        java.util.List<RecycleBinHelper.RecycledItem> items = RecycleBinHelper.parseRecycledItemsJson(mixedJson);
        assertEquals(1, items.size());
        assertEquals(42L, items.get(0).mediaId);
        assertEquals("Media_42", items.get(0).name);
    }
}

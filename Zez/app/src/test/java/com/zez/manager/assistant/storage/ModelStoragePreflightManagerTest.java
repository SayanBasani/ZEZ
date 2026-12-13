package com.zez.manager.assistant.storage;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ModelStoragePreflightManagerTest {

    private static final long MB = 1024L * 1024L;
    private static final long GB = 1024L * MB;

    @Test
    public void sufficientStorage_allowsInstallation() {
        ModelStoragePreflightManager mgr = new ModelStoragePreflightManager(() -> 6L * GB);
        ModelStoragePreflightManager.PreflightRequest req =
                new ModelStoragePreflightManager.PreflightRequest(
                        "sample-model", "1.0.0", 1200L * MB, 1500L * MB, 500L * MB, 1024L * MB);

        ModelStoragePreflightManager.PreflightResult res = mgr.evaluate(req, 10_000L);
        assertTrue(res.canProceed);
        assertEquals(4224L * MB, res.requiredStorageBytes);
        assertEquals(6L * GB, res.availableStorageBytes);
        assertEquals(0L, res.shortageBytes);
        assertNull(res.rejectionReason);
        assertTrue(res.validationErrors.isEmpty());
    }

    @Test
    public void insufficientStorage_blocksWithExactShortage() {
        ModelStoragePreflightManager mgr = new ModelStoragePreflightManager(() -> 2L * GB);
        ModelStoragePreflightManager.PreflightRequest req =
                new ModelStoragePreflightManager.PreflightRequest(
                        "sample-model", "1.0.0", 1000L * MB, 1200L * MB, 400L * MB, 512L * MB);

        ModelStoragePreflightManager.PreflightResult res = mgr.evaluate(req, 10_000L);
        assertFalse(res.canProceed);
        assertEquals(3112L * MB, res.requiredStorageBytes);
        assertEquals((3112L - 2048L) * MB, res.shortageBytes);
        assertNotNull(res.rejectionReason);
    }

    @Test
    public void exactStorageBoundary_allowsInstallation() {
        long exact = 1000L * MB + 1200L * MB + 300L * MB + 500L * MB;
        ModelStoragePreflightManager mgr = new ModelStoragePreflightManager(() -> exact);
        ModelStoragePreflightManager.PreflightRequest req =
                new ModelStoragePreflightManager.PreflightRequest(
                        "sample-model", "1.0.0", 1000L * MB, 1200L * MB, 300L * MB, 500L * MB);

        ModelStoragePreflightManager.PreflightResult res = mgr.evaluate(req, 10_000L);
        assertTrue(res.canProceed);
        assertEquals(0L, res.shortageBytes);
    }

    @Test
    public void tempSpaceAndSafetyMargin_areIncludedInRequiredSpace() {
        ModelStoragePreflightManager mgr = new ModelStoragePreflightManager(() -> 1500L * MB);
        // Download (500) + Installed (500) = 1000, but + Temp (400) + Margin (200) = 1600 > 1500
        ModelStoragePreflightManager.PreflightRequest req =
                new ModelStoragePreflightManager.PreflightRequest(
                        "sample-model", "1.0.0", 500L * MB, 500L * MB, 400L * MB, 200L * MB);

        ModelStoragePreflightManager.PreflightResult res = mgr.evaluate(req, 10_000L);
        assertFalse(res.canProceed);
        assertEquals(1600L * MB, res.requiredStorageBytes);
        assertEquals(100L * MB, res.shortageBytes);
    }

    @Test
    public void negativeZeroAndMissingInputs_areRejectedSafely() {
        ModelStoragePreflightManager mgr = new ModelStoragePreflightManager(() -> 10L * GB);

        assertFalse(mgr.evaluate(null, 10_000L).canProceed);

        // Zero download size
        assertFalse(mgr.evaluate(new ModelStoragePreflightManager.PreflightRequest(
                "m", "1", 0L, 100L, 10L, 10L), 10_000L).canProceed);

        // Zero installed size
        assertFalse(mgr.evaluate(new ModelStoragePreflightManager.PreflightRequest(
                "m", "1", 100L, 0L, 10L, 10L), 10_000L).canProceed);

        // Negative sizes
        assertFalse(mgr.evaluate(new ModelStoragePreflightManager.PreflightRequest(
                "m", "1", -1L, 100L, -5L, -10L), 10_000L).canProceed);

        // Missing modelId / version
        ModelStoragePreflightManager.PreflightResult missingMeta = mgr.evaluate(
                new ModelStoragePreflightManager.PreflightRequest("  ", "", 100L, 100L, 0L, 0L), 10_000L);
        assertFalse(missingMeta.canProceed);
        assertEquals(2, missingMeta.validationErrors.size());
    }

    @Test
    public void integerOverflow_andUnavailableStorage_areBlocked() {
        ModelStoragePreflightManager mgr = new ModelStoragePreflightManager(() -> Long.MAX_VALUE);
        ModelStoragePreflightManager.PreflightRequest overflowReq =
                new ModelStoragePreflightManager.PreflightRequest(
                        "m", "1", Long.MAX_VALUE - 10L, 100L, 0L, 0L);

        ModelStoragePreflightManager.PreflightResult overflowRes = mgr.evaluate(overflowReq, 10_000L);
        assertFalse(overflowRes.canProceed);
        assertTrue(overflowRes.needsRefresh);

        ModelStoragePreflightManager unavailMgr = new ModelStoragePreflightManager(() -> -1L);
        ModelStoragePreflightManager.PreflightResult unavailRes = unavailMgr.evaluate(
                new ModelStoragePreflightManager.PreflightRequest("m", "1", 100L, 100L, 0L, 0L), 10_000L);
        assertFalse(unavailRes.canProceed);
        assertTrue(unavailRes.needsRefresh);
    }

    @Test
    public void storageChangingBetweenChecks_triggersRefreshAndBlocks() {
        AtomicLong available = new AtomicLong(5L * GB);
        ModelStoragePreflightManager mgr = new ModelStoragePreflightManager(available::get, 60_000L);
        ModelStoragePreflightManager.PreflightRequest req =
                new ModelStoragePreflightManager.PreflightRequest(
                        "m", "1", 1L * GB, 1L * GB, 512L * MB, 512L * MB);

        ModelStoragePreflightManager.PreflightResult first = mgr.evaluate(req, 10_000L);
        assertTrue(first.canProceed);

        // Another app consumes storage before final install recheck
        available.set(2L * GB);
        ModelStoragePreflightManager.PreflightResult second = mgr.recheckIfNeeded(req, first, 15_000L);
        assertFalse(second.canProceed);
        assertEquals(1L * GB, second.shortageBytes);

        // Stale timestamp also forces recheck
        available.set(5L * GB);
        assertTrue(first.isStale(100_000L, 60_000L));
        ModelStoragePreflightManager.PreflightResult refreshed = mgr.recheckIfNeeded(req, first, 100_000L);
        assertTrue(refreshed.canProceed);
    }
}

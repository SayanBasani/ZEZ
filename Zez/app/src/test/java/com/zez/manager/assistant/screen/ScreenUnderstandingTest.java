package com.zez.manager.assistant.screen;

import com.zez.manager.assistant.accessibility.AccessibilityState;
import com.zez.manager.assistant.accessibility.DefaultAccessibilityContextProvider;
import com.zez.manager.assistant.accessibility.ScreenNodeInfo;
import com.zez.manager.assistant.privacy.ScreenContextSession;
import com.zez.manager.assistant.privacy.ScreenPrivacyFilter;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for Phase 11 consent-based screen understanding, privacy filtering,
 * context expiration/disposal, and Accessibility state handling.
 * Note: Uses a fake {@link ScreenCaptureBridge}; real MediaProjection UI requires emulator/device testing.
 */
public class ScreenUnderstandingTest {

    @Test
    public void handlesConsentStatesDenialRevocationDuplicateAndStop() {
        FakeScreenCaptureBridge bridge = new FakeScreenCaptureBridge(true);
        ScreenCaptureCoordinator coord = new ScreenCaptureCoordinator(bridge);

        assertEquals(ScreenCaptureState.PERMISSION_NOT_GRANTED, coord.getState());
        assertTrue(coord.beginConsentRequest());

        // Denial
        coord.onConsentResult(false, 0, null, 1000L);
        assertEquals(ScreenCaptureState.CAPTURE_DENIED, coord.getState());
        assertNull(coord.getActiveSession(1000L));

        // Approved capture -> in progress -> blocks duplicate -> completes
        assertTrue(coord.beginConsentRequest());
        coord.onConsentResult(true, -1, new Object(), 2000L);
        assertEquals(ScreenCaptureState.CAPTURE_IN_PROGRESS, coord.getState());
        assertFalse("Duplicate capture must be blocked", coord.beginConsentRequest());

        bridge.lastCallback.onFrameCaptured(1080, 2400, Collections.emptyList(), false);
        assertEquals(ScreenCaptureState.CAPTURE_COMPLETED, coord.getState());
        assertNotNull(coord.getActiveSession(2100L));

        // Revocation clears context
        bridge.lastCallback.onProjectionRevoked();
        assertEquals(ScreenCaptureState.CAPTURE_REVOKED, coord.getState());
        assertNull(coord.getActiveSession(2200L));

        // Stop & lifecycle termination
        coord.beginConsentRequest();
        coord.onConsentResult(true, -1, new Object(), 3000L);
        coord.onLifecycleTerminated();
        assertEquals(ScreenCaptureState.PERMISSION_GRANTED_INACTIVE, coord.getState());
        assertTrue(bridge.stopped);
        assertNull(coord.getActiveSession(3100L));
    }

    @Test
    public void expiresAndDisposesEphemeralContextWithoutPersistence() {
        ScreenContextSession session = new ScreenContextSession("Visible text", 1000L, 5000L);
        assertEquals("Visible text", session.getSummaryText(2000L));
        assertFalse(session.isExpired(2000L));

        // Expired after TTL
        assertTrue(session.isExpired(7000L));
        assertEquals("", session.getSummaryText(7000L));

        // Explicit disposal wipes text
        ScreenContextSession session2 = new ScreenContextSession("Sensitive", 1000L, 60_000L);
        session2.dispose();
        assertTrue(session2.isDisposed());
        assertEquals("", session2.getSummaryText(1500L));
    }

    @Test
    public void privacyFilterExcludesPasswordsSensitiveInputsSecureWindowsAndSystemUi() {
        List<ScreenNodeInfo> nodes = Arrays.asList(
                new ScreenNodeInfo("com.zez.manager", "TextView", "Welcome to ZEZ", false, false, false),
                new ScreenNodeInfo("com.zez.manager", "EditText", "hunter2", true, false, false),
                new ScreenNodeInfo("com.zez.manager", "EditText", "1234", false, true, false),
                new ScreenNodeInfo("com.zez.manager", "TextView", "Your OTP is 8842", false, false, false),
                new ScreenNodeInfo("com.android.systemui", "TextView", "Private notification", false, false, false)
        );
        ScreenPrivacyFilter.FilterOutcome outcome = ScreenPrivacyFilter.filterNodes(nodes, false);
        assertFalse(outcome.blockedFailClosed);
        assertEquals(1, outcome.safeLines.size());
        assertEquals("Welcome to ZEZ", outcome.safeLines.get(0));

        // Protected FLAG_SECURE window fails closed
        ScreenPrivacyFilter.FilterOutcome secureOutcome = ScreenPrivacyFilter.filterNodes(
                Collections.singletonList(new ScreenNodeInfo("com.bank", "Surface", "Balance", false, false, true)),
                false);
        assertTrue(secureOutcome.blockedFailClosed);
        assertTrue(secureOutcome.safeLines.isEmpty());

        // Unknown sensitivity fails closed
        ScreenPrivacyFilter.FilterOutcome unknownOutcome = ScreenPrivacyFilter.filterNodes(nodes, true);
        assertTrue(unknownOutcome.blockedFailClosed);
    }

    @Test
    public void unavailableBridgeAndAccessibilityStatesHandledSafely() {
        ScreenCaptureCoordinator unavailable = new ScreenCaptureCoordinator(new FakeScreenCaptureBridge(false));
        assertEquals(ScreenCaptureState.CAPTURE_UNAVAILABLE, unavailable.getState());
        assertFalse(unavailable.beginConsentRequest());

        DefaultAccessibilityContextProvider acc = new DefaultAccessibilityContextProvider(null);
        assertEquals(AccessibilityState.UNAVAILABLE, acc.getAccessibilityState());
        assertFalse(acc.isServiceEnabled());
        assertTrue(acc.extractVisibleNodes().isEmpty());
    }

    private static final class FakeScreenCaptureBridge implements ScreenCaptureBridge {
        final boolean supported;
        Callback lastCallback;
        boolean stopped;

        FakeScreenCaptureBridge(boolean supported) {
            this.supported = supported;
        }

        @Override
        public boolean isCaptureSupported() {
            return supported;
        }

        @Override
        public boolean startSingleFrameCapture(int resultCode, Object consentData, Callback callback) {
            this.lastCallback = callback;
            this.stopped = false;
            return supported;
        }

        @Override
        public void stopCapture() {
            this.stopped = true;
        }
    }
}

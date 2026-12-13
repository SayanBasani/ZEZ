package com.zez.manager.assistant.screen;

import com.zez.manager.assistant.accessibility.ScreenNodeInfo;
import com.zez.manager.assistant.privacy.ScreenContextSession;
import com.zez.manager.assistant.privacy.ScreenPrivacyFilter;

import java.util.List;

/**
 * Pure-Java lifecycle coordinator for consent-based, session-scoped screen understanding.
 * Enforces explicit user consent, duplicate-request blocking, fail-closed privacy filtering,
 * and automatic context disposal on stop, revocation, or Activity termination.
 */
public final class ScreenCaptureCoordinator {
    private final ScreenCaptureBridge bridge;
    private ScreenCaptureState state;
    private ScreenContextSession activeSession;
    private String lastStatusMessage;
    private boolean cancelled;

    public ScreenCaptureCoordinator(ScreenCaptureBridge bridge) {
        this.bridge = bridge;
        this.state = (bridge != null && bridge.isCaptureSupported())
                ? ScreenCaptureState.PERMISSION_NOT_GRANTED
                : ScreenCaptureState.CAPTURE_UNAVAILABLE;
        this.lastStatusMessage = defaultMessageForState(this.state);
    }

    public synchronized ScreenCaptureState getState() {
        return state;
    }

    public synchronized String getStatusMessage() {
        return lastStatusMessage;
    }

    public synchronized ScreenContextSession getActiveSession(long nowMs) {
        if (activeSession == null) return null;
        if (activeSession.isDisposed() || activeSession.isExpired(nowMs)) {
            disposeContext();
            return null;
        }
        return activeSession;
    }

    public synchronized boolean beginConsentRequest() {
        if (bridge == null || !bridge.isCaptureSupported()) {
            state = ScreenCaptureState.CAPTURE_UNAVAILABLE;
            lastStatusMessage = "Screen capture is unavailable on this device.";
            return false;
        }
        if (state == ScreenCaptureState.CAPTURE_IN_PROGRESS) {
            return false; // Block duplicate concurrent requests
        }
        disposeContext();
        cancelled = false;
        return true;
    }

    public synchronized void onConsentResult(boolean granted, int resultCode, Object consentData, long nowMs) {
        if (cancelled) {
            state = ScreenCaptureState.PERMISSION_NOT_GRANTED;
            lastStatusMessage = "Screen capture cancelled.";
            return;
        }
        if (!granted || consentData == null) {
            state = ScreenCaptureState.CAPTURE_DENIED;
            lastStatusMessage = "Screen capture permission was denied.";
            return;
        }
        if (bridge == null || !bridge.isCaptureSupported()) {
            state = ScreenCaptureState.CAPTURE_UNAVAILABLE;
            lastStatusMessage = "Screen capture is unavailable.";
            return;
        }

        state = ScreenCaptureState.CAPTURE_IN_PROGRESS;
        lastStatusMessage = "Capturing current screen temporarily...";
        boolean started = bridge.startSingleFrameCapture(resultCode, consentData, new ScreenCaptureBridge.Callback() {
            @Override
            public void onFrameCaptured(int width, int height, List<ScreenNodeInfo> extractedNodes, boolean sensitivityUnknown) {
                handleFrameCaptured(width, height, extractedNodes, sensitivityUnknown, nowMs);
            }

            @Override
            public void onCaptureFailed(String reason) {
                handleCaptureFailed(reason);
            }

            @Override
            public void onProjectionRevoked() {
                handleProjectionRevoked();
            }
        });

        if (!started) {
            state = ScreenCaptureState.CAPTURE_UNAVAILABLE;
            lastStatusMessage = "Could not start screen capture session.";
        }
    }

    synchronized void handleFrameCaptured(
            int width,
            int height,
            List<ScreenNodeInfo> extractedNodes,
            boolean sensitivityUnknown,
            long nowMs) {
        if (cancelled) {
            disposeContext();
            state = ScreenCaptureState.PERMISSION_NOT_GRANTED;
            lastStatusMessage = "Screen capture cancelled.";
            return;
        }

        ScreenPrivacyFilter.FilterOutcome filtered = ScreenPrivacyFilter.filterNodes(extractedNodes, sensitivityUnknown);
        if (filtered.blockedFailClosed) {
            disposeContext();
            state = ScreenCaptureState.CAPTURE_COMPLETED;
            lastStatusMessage = filtered.blockReason + " Processing unavailable because no local AI runtime is installed.";
            return;
        }

        String summary = "Captured ephemeral frame (" + width + "x" + height + ").";
        if (!filtered.safeLines.isEmpty()) {
            summary += " Visible lines: " + filtered.safeLines.size() + ".";
        }
        activeSession = new ScreenContextSession(summary, nowMs, ScreenContextSession.DEFAULT_TTL_MS);
        state = ScreenCaptureState.CAPTURE_COMPLETED;
        lastStatusMessage = summary + " Local AI interpretation is unavailable (no model installed).";
    }

    synchronized void handleCaptureFailed(String reason) {
        disposeContext();
        state = ScreenCaptureState.CAPTURE_UNAVAILABLE;
        lastStatusMessage = reason != null ? reason : "Screen capture failed.";
    }

    synchronized void handleProjectionRevoked() {
        disposeContext();
        state = ScreenCaptureState.CAPTURE_REVOKED;
        lastStatusMessage = "Screen capture permission was revoked.";
    }

    public synchronized void stopCapture() {
        cancelled = true;
        if (bridge != null) {
            bridge.stopCapture();
        }
        disposeContext();
        if (state == ScreenCaptureState.CAPTURE_IN_PROGRESS || state == ScreenCaptureState.CAPTURE_COMPLETED) {
            state = ScreenCaptureState.PERMISSION_GRANTED_INACTIVE;
            lastStatusMessage = "Screen capture stopped and temporary context disposed.";
        }
    }

    public synchronized void disposeContext() {
        if (activeSession != null) {
            activeSession.dispose();
            activeSession = null;
        }
    }

    public synchronized void onLifecycleTerminated() {
        stopCapture();
    }

    private static String defaultMessageForState(ScreenCaptureState s) {
        if (s == ScreenCaptureState.CAPTURE_UNAVAILABLE) {
            return "Screen capture is unavailable on this device.";
        }
        return "Screen capture inactive. Tap Screen to request one-time consent.";
    }
}

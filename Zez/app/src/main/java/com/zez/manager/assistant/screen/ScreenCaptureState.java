package com.zez.manager.assistant.screen;

/**
 * Explicit UI & lifecycle states for consent-based screen understanding.
 */
public enum ScreenCaptureState {
    PERMISSION_NOT_GRANTED,
    PERMISSION_GRANTED_INACTIVE,
    CAPTURE_IN_PROGRESS,
    CAPTURE_COMPLETED,
    CAPTURE_DENIED,
    CAPTURE_REVOKED,
    CAPTURE_UNAVAILABLE
}

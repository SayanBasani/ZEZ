package com.zez.manager.assistant.screen;

import com.zez.manager.assistant.privacy.ScreenContextSession;

/**
 * Result of a user-initiated screen capture operation.
 */
public final class ScreenCaptureResult {
    public final ScreenCaptureState state;
    public final ScreenContextSession session;
    public final String statusMessage;
    public final boolean runtimeInterpretationAvailable;

    public ScreenCaptureResult(
            ScreenCaptureState state,
            ScreenContextSession session,
            String statusMessage,
            boolean runtimeInterpretationAvailable) {
        this.state = state;
        this.session = session;
        this.statusMessage = statusMessage != null ? statusMessage : "";
        this.runtimeInterpretationAvailable = runtimeInterpretationAvailable;
    }
}

package com.zez.manager.assistant.screen;

import com.zez.manager.assistant.accessibility.ScreenNodeInfo;

import java.util.List;

/**
 * Platform abstraction over Android MediaProjection consent & single-frame capture.
 */
public interface ScreenCaptureBridge {
    interface Callback {
        void onFrameCaptured(int width, int height, List<ScreenNodeInfo> extractedNodes, boolean sensitivityUnknown);

        void onCaptureFailed(String reason);

        void onProjectionRevoked();
    }

    boolean isCaptureSupported();

    boolean startSingleFrameCapture(int resultCode, Object consentData, Callback callback);

    void stopCapture();
}

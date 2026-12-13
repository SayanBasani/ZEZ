package com.zez.manager.assistant.accessibility;

import java.util.List;

/**
 * Optional, separately controlled interface for user-requested Accessibility screen context.
 * Never collects keystrokes, never runs continuously, and never executes autonomous UI actions.
 */
public interface AccessibilityContextProvider {
    AccessibilityState getAccessibilityState();

    boolean isServiceEnabled();

    List<ScreenNodeInfo> extractVisibleNodes();

    boolean openAccessibilitySettings();
}

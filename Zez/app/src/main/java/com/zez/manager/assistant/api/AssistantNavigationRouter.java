package com.zez.manager.assistant.api;

import android.content.Intent;

import com.zez.manager.R;

/**
 * Explicit allowlisted internal navigation router for ZEZ tabs and Assistant launch.
 * Rejects arbitrary or unknown tab/route extras.
 */
public final class AssistantNavigationRouter {
    public static final String EXTRA_OPEN_TAB = "extra_open_tab";
    public static final int INVALID_TAB = 0;

    private AssistantNavigationRouter() {}

    public static int resolveAllowlistedTabId(Intent intent) {
        if (intent == null || !intent.hasExtra(EXTRA_OPEN_TAB)) {
            return INVALID_TAB;
        }
        int requested = intent.getIntExtra(EXTRA_OPEN_TAB, INVALID_TAB);
        if (requested == R.id.nav_music
                || requested == R.id.nav_alarms
                || requested == R.id.nav_gallery
                || requested == R.id.nav_settings
                || requested == R.id.nav_assistant) {
            return requested;
        }
        return INVALID_TAB;
    }

    public static boolean isMainTab(int tabId) {
        return tabId == R.id.nav_music
                || tabId == R.id.nav_alarms
                || tabId == R.id.nav_gallery
                || tabId == R.id.nav_settings;
    }
}

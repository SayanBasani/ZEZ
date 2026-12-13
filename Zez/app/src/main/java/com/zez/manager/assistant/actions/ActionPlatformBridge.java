package com.zez.manager.assistant.actions;

import java.util.List;

/**
 * Clean abstraction over Android Context, PackageManager, ContentResolver, and Intents.
 * Prevents the reasoning layer from directly accessing Android system APIs.
 */
public interface ActionPlatformBridge {
    boolean hasPermission(String permission);

    int getAndroidSdkInt();

    /**
     * Resolves a user-facing app name to a launchable package name via PackageManager,
     * or returns {@code null} if missing or ambiguous.
     */
    String resolveLaunchablePackageByAppName(String appName);

    List<ContactCandidate> searchContactsByName(String nameQuery);

    boolean isPackageInstalled(String packageName);

    boolean launchApp(String packageName);

    boolean navigateZezScreen(String screenKey);

    /**
     * Opens the system dialer with {@code Intent.ACTION_DIAL}. Never places direct calls.
     */
    boolean openDialer(String phoneNumber);

    /**
     * Opens a user-reviewed SMS draft via {@code Intent.ACTION_SENDTO} ({@code smsto:}).
     */
    boolean openSmsDraft(String phoneNumber, String messageBody);

    /**
     * Opens a user-reviewed WhatsApp draft handoff. Never automates the Send button.
     */
    boolean openWhatsAppDraft(String phoneNumber, String messageBody);

    boolean openAndroidSettings(String settingsKey);

    boolean createZezAlarm(int hour, int minute, String label);

    default boolean openRecentlyDeletedScreen() {
        return false;
    }
}

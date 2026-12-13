package com.zez.manager.assistant.accessibility;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.text.TextUtils;

import java.util.Collections;
import java.util.List;

/**
 * Default {@link AccessibilityContextProvider} that inspects system settings without
 * enabling Accessibility programmatically or declaring an always-on background service.
 */
public final class DefaultAccessibilityContextProvider implements AccessibilityContextProvider {
    private final Context appContext;
    private volatile boolean wasPreviouslyEnabled;

    public DefaultAccessibilityContextProvider(Context context) {
        this.appContext = context != null ? context.getApplicationContext() : null;
    }

    @Override
    public AccessibilityState getAccessibilityState() {
        if (appContext == null) {
            return AccessibilityState.UNAVAILABLE;
        }
        boolean enabled = isServiceEnabled();
        if (enabled) {
            wasPreviouslyEnabled = true;
            return AccessibilityState.ENABLED_IDLE;
        }
        return wasPreviouslyEnabled ? AccessibilityState.REVOKED : AccessibilityState.DISABLED;
    }

    @Override
    public boolean isServiceEnabled() {
        if (appContext == null) return false;
        try {
            int accEnabled = Settings.Secure.getInt(
                    appContext.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED,
                    0);
            if (accEnabled != 1) {
                return false;
            }
            String enabledServices = Settings.Secure.getString(
                    appContext.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (TextUtils.isEmpty(enabledServices)) {
                return false;
            }
            String myPkg = appContext.getPackageName();
            TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
            splitter.setString(enabledServices);
            while (splitter.hasNext()) {
                ComponentName cn = ComponentName.unflattenFromString(splitter.next());
                if (cn != null && myPkg.equals(cn.getPackageName())) {
                    return true;
                }
            }
        } catch (Exception ignored) {
            return false;
        }
        return false;
    }

    @Override
    public List<ScreenNodeInfo> extractVisibleNodes() {
        // No background AccessibilityService is declared in this phase; returns empty safely.
        return Collections.emptyList();
    }

    @Override
    public boolean openAccessibilitySettings() {
        if (appContext == null) return false;
        try {
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            appContext.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException ex) {
            return false;
        }
    }
}

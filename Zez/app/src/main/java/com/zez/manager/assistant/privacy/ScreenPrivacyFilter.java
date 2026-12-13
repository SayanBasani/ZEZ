package com.zez.manager.assistant.privacy;

import com.zez.manager.assistant.accessibility.ScreenNodeInfo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Fail-closed privacy filter for screen-understanding context.
 * Excludes passwords, sensitive inputs, FLAG_SECURE/protected windows, and notification shade content.
 */
public final class ScreenPrivacyFilter {
    private static final Set<String> SENSITIVE_KEYWORDS = new HashSet<>(Arrays.asList(
            "password", "passcode", "pin", "otp", "cvv", "cvc",
            "credit card", "debit card", "card number", "ssn",
            "secret", "private key", "bearer ", "api_key"
    ));

    private static final Set<String> EXCLUDED_PACKAGES = new HashSet<>(Arrays.asList(
            "com.android.systemui",
            "com.android.keyguard"
    ));

    private ScreenPrivacyFilter() {}

    public static final class FilterOutcome {
        public final boolean blockedFailClosed;
        public final String blockReason;
        public final List<String> safeLines;

        public FilterOutcome(boolean blockedFailClosed, String blockReason, List<String> safeLines) {
            this.blockedFailClosed = blockedFailClosed;
            this.blockReason = blockReason;
            this.safeLines = safeLines;
        }
    }

    public static FilterOutcome filterNodes(List<ScreenNodeInfo> nodes, boolean windowSensitivityUnknown) {
        if (windowSensitivityUnknown) {
            return new FilterOutcome(
                    true,
                    "Screen sensitivity could not be verified; failing closed.",
                    new ArrayList<>());
        }
        if (nodes == null || nodes.isEmpty()) {
            return new FilterOutcome(false, null, new ArrayList<>());
        }

        List<String> safeLines = new ArrayList<>();
        for (ScreenNodeInfo node : nodes) {
            if (node == null) continue;
            if (node.isSecureWindow) {
                return new FilterOutcome(
                        true,
                        "Protected or FLAG_SECURE window excluded.",
                        new ArrayList<>());
            }
            if (EXCLUDED_PACKAGES.contains(node.packageName)) {
                continue;
            }
            if (node.isPassword || node.isSensitiveInput) {
                continue;
            }
            String text = node.text != null ? node.text.trim() : "";
            if (text.isEmpty() || containsSensitivePattern(text)) {
                continue;
            }
            safeLines.add(text);
        }
        return new FilterOutcome(false, null, safeLines);
    }

    private static boolean containsSensitivePattern(String text) {
        String lower = text.toLowerCase(Locale.US);
        for (String kw : SENSITIVE_KEYWORDS) {
            if (lower.contains(kw)) {
                return true;
            }
        }
        return false;
    }
}

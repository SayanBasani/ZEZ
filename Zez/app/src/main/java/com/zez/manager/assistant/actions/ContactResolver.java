package com.zez.manager.assistant.actions;

import java.util.Collections;
import java.util.List;

/**
 * Trusted Android contact resolution. Never allows the LLM to invent phone numbers or contact IDs.
 */
public final class ContactResolver {
    public static final String PERMISSION_READ_CONTACTS = "android.permission.READ_CONTACTS";

    private final ActionPlatformBridge platformBridge;

    public ContactResolver(ActionPlatformBridge platformBridge) {
        this.platformBridge = platformBridge;
    }

    public ContactResolutionResult resolve(String naturalLanguageTarget) {
        if (platformBridge == null) {
            return ContactResolutionResult.permissionDenied();
        }
        if (!platformBridge.hasPermission(PERMISSION_READ_CONTACTS)) {
            return ContactResolutionResult.permissionDenied();
        }
        if (naturalLanguageTarget == null || naturalLanguageTarget.trim().isEmpty()) {
            return ContactResolutionResult.notFound();
        }

        try {
            List<ContactCandidate> matches = platformBridge.searchContactsByName(naturalLanguageTarget.trim());
            if (matches == null || matches.isEmpty()) {
                return ContactResolutionResult.notFound();
            }
            if (matches.size() == 1) {
                ContactCandidate only = matches.get(0);
                if (only == null || only.phoneNumber.isEmpty()) {
                    return ContactResolutionResult.notFound();
                }
                return ContactResolutionResult.single(only);
            }
            return ContactResolutionResult.ambiguous(matches);
        } catch (SecurityException se) {
            return ContactResolutionResult.permissionDenied();
        }
    }
}

package com.zez.manager.assistant.actions;

/**
 * Trusted contact match returned by Android contact resolution.
 */
public final class ContactCandidate {
    public final String displayName;
    public final String phoneNumber;

    public ContactCandidate(String displayName, String phoneNumber) {
        this.displayName = displayName != null ? displayName.trim() : "";
        this.phoneNumber = phoneNumber != null ? phoneNumber.trim() : "";
    }
}

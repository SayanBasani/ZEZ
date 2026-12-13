package com.zez.manager.assistant.actions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Result of resolving a natural-language contact target against trusted Android contacts.
 */
public final class ContactResolutionResult {
    public enum Status {
        FOUND_SINGLE,
        AMBIGUOUS,
        NOT_FOUND,
        PERMISSION_DENIED
    }

    public final Status status;
    public final ContactCandidate singleMatch;
    public final List<ContactCandidate> candidates;

    private ContactResolutionResult(Status status, ContactCandidate singleMatch, List<ContactCandidate> candidates) {
        this.status = status;
        this.singleMatch = singleMatch;
        this.candidates = candidates != null
                ? Collections.unmodifiableList(new ArrayList<>(candidates))
                : Collections.emptyList();
    }

    public static ContactResolutionResult single(ContactCandidate candidate) {
        return new ContactResolutionResult(Status.FOUND_SINGLE, candidate, Collections.singletonList(candidate));
    }

    public static ContactResolutionResult ambiguous(List<ContactCandidate> candidates) {
        return new ContactResolutionResult(Status.AMBIGUOUS, null, candidates);
    }

    public static ContactResolutionResult notFound() {
        return new ContactResolutionResult(Status.NOT_FOUND, null, Collections.emptyList());
    }

    public static ContactResolutionResult permissionDenied() {
        return new ContactResolutionResult(Status.PERMISSION_DENIED, null, Collections.emptyList());
    }
}

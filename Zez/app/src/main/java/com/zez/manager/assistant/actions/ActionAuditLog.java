package com.zez.manager.assistant.actions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Minimal, privacy-preserving action audit log.
 * Records only action type, timestamp, outcome, and failure category—never PII or message bodies.
 */
public final class ActionAuditLog {
    public static final class Entry {
        public final ActionType actionType;
        public final long timestampMs;
        public final String outcome;
        public final String failureCategory;

        public Entry(ActionType actionType, long timestampMs, String outcome, String failureCategory) {
            this.actionType = actionType;
            this.timestampMs = timestampMs;
            this.outcome = outcome != null ? outcome : "";
            this.failureCategory = failureCategory != null ? failureCategory : "";
        }
    }

    private final List<Entry> entries = new ArrayList<>();

    public synchronized void record(ActionType actionType, long timestampMs, String outcome, String failureCategory) {
        entries.add(new Entry(actionType, timestampMs, outcome, failureCategory));
    }

    public synchronized List<Entry> getEntries() {
        return Collections.unmodifiableList(new ArrayList<>(entries));
    }
}

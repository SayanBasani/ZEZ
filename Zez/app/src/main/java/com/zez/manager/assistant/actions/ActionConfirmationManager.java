package com.zez.manager.assistant.actions;

import java.util.HashMap;
import java.util.Map;

/**
 * Manages explicit user confirmation bound to exact {@link ValidatedAction#actionHash}.
 * Prevents stale, modified, cancelled, or duplicate executions.
 */
public final class ActionConfirmationManager {
    public enum State {
        PENDING,
        CONFIRMED,
        CANCELLED,
        EXECUTED
    }

    private static final class Record {
        final ValidatedAction action;
        State state;

        Record(ValidatedAction action, State state) {
            this.action = action;
            this.state = state;
        }
    }

    private final Map<String, Record> records = new HashMap<>();

    public synchronized void registerPending(ValidatedAction action) {
        if (action == null) return;
        records.put(action.actionHash, new Record(action, State.PENDING));
    }

    public synchronized boolean confirm(String actionHash, long nowMs) {
        Record rec = records.get(actionHash);
        if (rec == null || rec.state != State.PENDING) {
            return false;
        }
        if (rec.action.isStale(nowMs)) {
            return false;
        }
        rec.state = State.CONFIRMED;
        return true;
    }

    public synchronized boolean cancel(String actionHash) {
        Record rec = records.get(actionHash);
        if (rec == null || rec.state == State.EXECUTED) {
            return false;
        }
        rec.state = State.CANCELLED;
        return true;
    }

    public synchronized boolean canExecute(ValidatedAction action, long nowMs) {
        if (action == null || action.isStale(nowMs)) {
            return false;
        }
        Record rec = records.get(action.actionHash);
        if (rec == null) {
            return !action.requiresConfirmation();
        }
        if (rec.state == State.EXECUTED || rec.state == State.CANCELLED) {
            return false;
        }
        if (action.requiresConfirmation()) {
            return rec.state == State.CONFIRMED;
        }
        return true;
    }

    public synchronized void markExecuted(String actionHash, ValidatedAction action) {
        if (actionHash == null) return;
        Record rec = records.get(actionHash);
        if (rec != null) {
            rec.state = State.EXECUTED;
        } else if (action != null) {
            records.put(actionHash, new Record(action, State.EXECUTED));
        }
    }

    public synchronized State getState(String actionHash) {
        Record rec = records.get(actionHash);
        return rec != null ? rec.state : null;
    }
}

package com.zez.manager.assistant.privacy;

/**
 * Ephemeral, in-memory-only container for user-initiated screen context.
 * Never persisted to SQLite, shared storage, or backups; disposed after session or expiry.
 */
public final class ScreenContextSession {
    public static final long DEFAULT_TTL_MS = 60_000L;

    private String summaryText;
    private final long capturedAtMs;
    private final long ttlMs;
    private boolean disposed;

    public ScreenContextSession(String summaryText, long capturedAtMs, long ttlMs) {
        this.summaryText = summaryText != null ? summaryText : "";
        this.capturedAtMs = capturedAtMs;
        this.ttlMs = ttlMs > 0L ? ttlMs : DEFAULT_TTL_MS;
        this.disposed = false;
    }

    public synchronized String getSummaryText(long nowMs) {
        if (disposed || isExpired(nowMs)) {
            return "";
        }
        return summaryText;
    }

    public synchronized boolean isExpired(long nowMs) {
        return nowMs < capturedAtMs || (nowMs - capturedAtMs) > ttlMs;
    }

    public synchronized boolean isDisposed() {
        return disposed;
    }

    public synchronized void dispose() {
        summaryText = "";
        disposed = true;
    }
}

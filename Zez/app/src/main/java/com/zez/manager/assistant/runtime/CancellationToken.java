package com.zez.manager.assistant.runtime;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe cooperative cancellation token for assistant reasoning requests.
 */
public final class CancellationToken {
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    public void cancel() {
        cancelled.set(true);
    }

    public boolean isCancelled() {
        return cancelled.get();
    }
}

package com.zez.manager.assistant.recovery;

/**
 * Lifecycle state of an item in ZEZ Recently Deleted.
 * Note: Phase 12 has no automatic trash expiry.
 */
public enum RecoveryState {
    IN_VAULT,
    RESTORED,
    PERMANENTLY_DELETED,
    FAILED
}

package com.zez.manager.assistant.recovery;

/**
 * Structured result for trash, restore, and permanent deletion operations.
 */
public final class RecoveryOperationResult {
    public enum Status {
        SUCCESS,
        CONFIRMATION_REQUIRED,
        PERMISSION_DENIED,
        DESTINATION_UNAVAILABLE,
        SOURCE_NOT_FOUND,
        CHECKSUM_MISMATCH,
        DUPLICATE_BLOCKED,
        STORAGE_UNAVAILABLE,
        FAILED
    }

    public final Status status;
    public final TrashItemMetadata item;
    public final String resolvedDestination;
    public final String message;

    public RecoveryOperationResult(
            Status status,
            TrashItemMetadata item,
            String resolvedDestination,
            String message) {
        this.status = status;
        this.item = item;
        this.resolvedDestination = resolvedDestination;
        this.message = message != null ? message : "";
    }

    public boolean isSuccess() {
        return status == Status.SUCCESS;
    }

    public static RecoveryOperationResult ok(TrashItemMetadata item, String dest, String msg) {
        return new RecoveryOperationResult(Status.SUCCESS, item, dest, msg);
    }

    public static RecoveryOperationResult fail(Status status, TrashItemMetadata item, String msg) {
        return new RecoveryOperationResult(status, item, null, msg);
    }
}

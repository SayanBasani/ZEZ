package com.zez.manager.assistant.recovery;

/**
 * Metadata record for a file managed inside ZEZ Recently Deleted.
 * Stored separately from vault file contents.
 */
public final class TrashItemMetadata {
    public final String itemId;
    public final String originalFileName;
    public final String originalUriOrPath;
    public final String vaultFilePath;
    public final String mimeType;
    public final long fileSizeBytes;
    public final long deletedAtMs;
    public final String originalLocationLabel;
    public final String sha256Checksum;
    public final RecoveryState state;

    public TrashItemMetadata(
            String itemId,
            String originalFileName,
            String originalUriOrPath,
            String vaultFilePath,
            String mimeType,
            long fileSizeBytes,
            long deletedAtMs,
            String originalLocationLabel,
            String sha256Checksum,
            RecoveryState state) {
        this.itemId = itemId != null ? itemId : "";
        this.originalFileName = originalFileName != null ? originalFileName : "unnamed";
        this.originalUriOrPath = originalUriOrPath != null ? originalUriOrPath : "";
        this.vaultFilePath = vaultFilePath != null ? vaultFilePath : "";
        this.mimeType = mimeType != null ? mimeType : "application/octet-stream";
        this.fileSizeBytes = Math.max(0L, fileSizeBytes);
        this.deletedAtMs = deletedAtMs;
        this.originalLocationLabel = originalLocationLabel != null ? originalLocationLabel : "Unknown";
        this.sha256Checksum = sha256Checksum != null ? sha256Checksum : "";
        this.state = state != null ? state : RecoveryState.IN_VAULT;
    }

    public TrashItemMetadata withState(RecoveryState nextState) {
        return new TrashItemMetadata(
                itemId,
                originalFileName,
                originalUriOrPath,
                vaultFilePath,
                mimeType,
                fileSizeBytes,
                deletedAtMs,
                originalLocationLabel,
                sha256Checksum,
                nextState);
    }
}

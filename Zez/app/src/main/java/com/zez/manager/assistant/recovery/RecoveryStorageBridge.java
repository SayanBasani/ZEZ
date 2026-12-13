package com.zez.manager.assistant.recovery;

/**
 * Abstraction over file/SAF storage operations for safe Recently Deleted vaulting,
 * integrity verification, collision-safe restoration, and permanent deletion.
 */
public interface RecoveryStorageBridge {
    boolean hasStorageAccess(String uriOrPath);

    boolean isVaultStorageAvailable();

    default boolean hasSufficientVaultSpace(long requiredBytes) {
        return true;
    }

    boolean exists(String uriOrPath);

    long getFileSize(String uriOrPath);

    String computeSha256(String uriOrPath);

    String createVaultTempPath(String itemId, String originalFileName);

    String finalizeVaultPath(String tempVaultPath, String itemId, String originalFileName);

    boolean copyFile(String sourceUriOrPath, String destUriOrPath);

    boolean deleteFile(String uriOrPath);

    boolean isDestinationDirectoryAvailable(String targetDirOrSafUri);

    /**
     * Resolves a non-overwriting destination URI/path inside {@code targetDirOrSafUri},
     * using {@code base_restored_N.ext} if {@code desiredFileName} already exists.
     */
    String resolveNonOverwritingDestination(String targetDirOrSafUri, String desiredFileName);

    String getParentLocation(String uriOrPath);
}

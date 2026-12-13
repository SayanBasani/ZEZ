package com.zez.manager.assistant.recovery;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Coordinates safe trash vaulting, SHA-256 integrity verification, collision-free restoration,
 * and confirmation-gated permanent deletion. Never expires items automatically.
 */
public final class RecoveryManager {
    private final TrashRepository repository;
    private final RecoveryStorageBridge bridge;

    public RecoveryManager(TrashRepository repository, RecoveryStorageBridge bridge) {
        this.repository = repository;
        this.bridge = bridge;
    }

    public synchronized RecoveryOperationResult moveToTrash(
            String sourceUriOrPath,
            String fileName,
            String mimeType,
            String originalLocationLabel,
            long nowMs) {
        if (repository == null || bridge == null || sourceUriOrPath == null || sourceUriOrPath.trim().isEmpty()) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.FAILED, null, "Invalid source or storage unavailable.");
        }
        if (!bridge.isVaultStorageAvailable()) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.STORAGE_UNAVAILABLE, null, "Vault storage is unavailable.");
        }
        if (!bridge.hasStorageAccess(sourceUriOrPath)) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.PERMISSION_DENIED, null, "Storage permission denied or revoked.");
        }
        if (!bridge.exists(sourceUriOrPath)) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.SOURCE_NOT_FOUND, null, "Source file no longer exists.");
        }
        if (repository.findActiveByOriginalUri(sourceUriOrPath) != null) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.DUPLICATE_BLOCKED, null, "Item is already in Recently Deleted.");
        }

        String sourceChecksum = bridge.computeSha256(sourceUriOrPath);
        long size = bridge.getFileSize(sourceUriOrPath);
        if (sourceChecksum == null || sourceChecksum.isEmpty()) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.FAILED, null, "Could not verify source file checksum.");
        }
        if (!bridge.hasSufficientVaultSpace(size)) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.STORAGE_UNAVAILABLE,
                    null,
                    "Insufficient storage in ZEZ vault; original preserved.");
        }

        String itemId = "trash_" + UUID.randomUUID().toString();
        String safeName = (fileName != null && !fileName.trim().isEmpty()) ? fileName.trim() : "recovered_file";
        String tempVaultPath = bridge.createVaultTempPath(itemId, safeName);
        if (tempVaultPath == null || !bridge.copyFile(sourceUriOrPath, tempVaultPath)) {
            if (tempVaultPath != null) bridge.deleteFile(tempVaultPath);
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.FAILED, null, "Failed to copy file to vault; original preserved.");
        }

        String vaultChecksum = bridge.computeSha256(tempVaultPath);
        if (!sourceChecksum.equals(vaultChecksum)) {
            bridge.deleteFile(tempVaultPath);
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.CHECKSUM_MISMATCH,
                    null,
                    "Vault copy checksum mismatch; original preserved.");
        }

        String finalVaultPath = bridge.finalizeVaultPath(tempVaultPath, itemId, safeName);
        if (finalVaultPath == null) {
            bridge.deleteFile(tempVaultPath);
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.FAILED, null, "Could not finalize vault item; original preserved.");
        }

        TrashItemMetadata meta = new TrashItemMetadata(
                itemId,
                safeName,
                sourceUriOrPath,
                finalVaultPath,
                mimeType,
                size,
                nowMs,
                originalLocationLabel != null ? originalLocationLabel : bridge.getParentLocation(sourceUriOrPath),
                sourceChecksum,
                RecoveryState.IN_VAULT);

        if (!repository.insert(meta)) {
            bridge.deleteFile(finalVaultPath);
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.FAILED, null, "Failed to save trash metadata; original preserved.");
        }

        // Remove original only after vault copy + metadata are verified
        bridge.deleteFile(sourceUriOrPath);
        return RecoveryOperationResult.ok(meta, finalVaultPath, "Moved safely to Recently Deleted.");
    }

    public synchronized RecoveryOperationResult restoreItem(
            String itemId,
            String overrideTargetDirOrSafUri) {
        if (repository == null || bridge == null || itemId == null) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.FAILED, null, "Recovery unavailable.");
        }
        TrashItemMetadata item = repository.getById(itemId);
        if (item == null) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.SOURCE_NOT_FOUND, null, "Trash item not found.");
        }
        if (item.state != RecoveryState.IN_VAULT) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.DUPLICATE_BLOCKED, item, "Item was already restored or deleted.");
        }
        if (!bridge.exists(item.vaultFilePath)) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.SOURCE_NOT_FOUND, item, "Vault file is missing.");
        }
        String vaultChecksum = bridge.computeSha256(item.vaultFilePath);
        if (!item.sha256Checksum.equals(vaultChecksum)) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.CHECKSUM_MISMATCH,
                    item,
                    "Vault file integrity check failed; vault copy preserved.");
        }

        String targetDir = (overrideTargetDirOrSafUri != null && !overrideTargetDirOrSafUri.trim().isEmpty())
                ? overrideTargetDirOrSafUri.trim()
                : bridge.getParentLocation(item.originalUriOrPath);
        if (targetDir == null || !bridge.isDestinationDirectoryAvailable(targetDir)) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.DESTINATION_UNAVAILABLE,
                    item,
                    "Original destination is unavailable. Choose an alternative folder.");
        }
        if (!bridge.hasStorageAccess(targetDir)) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.PERMISSION_DENIED,
                    item,
                    "Destination permission denied or revoked.");
        }

        String destPath = bridge.resolveNonOverwritingDestination(targetDir, item.originalFileName);
        if (destPath == null || !bridge.copyFile(item.vaultFilePath, destPath)) {
            if (destPath != null) bridge.deleteFile(destPath);
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.FAILED,
                    item,
                    "Restore copy failed; vault copy preserved.");
        }

        String restoredChecksum = bridge.computeSha256(destPath);
        if (!item.sha256Checksum.equals(restoredChecksum)) {
            bridge.deleteFile(destPath);
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.CHECKSUM_MISMATCH,
                    item,
                    "Restored file integrity check failed; vault copy preserved.");
        }

        if (!repository.updateState(item.itemId, RecoveryState.RESTORED)) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.FAILED, item, "Failed to update recovery metadata.");
        }
        bridge.deleteFile(item.vaultFilePath);
        return RecoveryOperationResult.ok(item.withState(RecoveryState.RESTORED), destPath, "Restored safely.");
    }

    public synchronized List<RecoveryOperationResult> restoreBulk(
            List<String> itemIds,
            String overrideTargetDirOrSafUri) {
        List<RecoveryOperationResult> results = new ArrayList<>();
        if (itemIds == null) return results;
        for (String id : itemIds) {
            results.add(restoreItem(id, overrideTargetDirOrSafUri));
        }
        return results;
    }

    public synchronized RecoveryOperationResult permanentlyDelete(
            String itemId,
            boolean explicitUserConfirmed) {
        if (!explicitUserConfirmed) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.CONFIRMATION_REQUIRED,
                    null,
                    "Explicit confirmation is required before permanent deletion.");
        }
        if (repository == null || bridge == null || itemId == null) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.FAILED, null, "Recovery unavailable.");
        }
        TrashItemMetadata item = repository.getById(itemId);
        if (item == null) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.SOURCE_NOT_FOUND, null, "Trash item not found.");
        }
        if (item.state != RecoveryState.IN_VAULT) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.DUPLICATE_BLOCKED, item, "Item is no longer in vault.");
        }
        if (bridge.exists(item.vaultFilePath) && !bridge.deleteFile(item.vaultFilePath)) {
            return RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.FAILED,
                    item,
                    "Could not delete vault file; metadata preserved.");
        }
        repository.updateState(item.itemId, RecoveryState.PERMANENTLY_DELETED);
        return RecoveryOperationResult.ok(
                item.withState(RecoveryState.PERMANENTLY_DELETED), null, "Permanently deleted.");
    }

    public synchronized List<RecoveryOperationResult> permanentlyDeleteBulk(
            List<String> itemIds,
            boolean explicitUserConfirmed,
            boolean bulkReconfirmed) {
        List<RecoveryOperationResult> results = new ArrayList<>();
        if (itemIds == null || itemIds.isEmpty()) return results;
        if (!explicitUserConfirmed || !bulkReconfirmed) {
            results.add(RecoveryOperationResult.fail(
                    RecoveryOperationResult.Status.CONFIRMATION_REQUIRED,
                    null,
                    "Bulk permanent deletion requires explicit confirmation and reconfirmation."));
            return results;
        }
        for (String id : itemIds) {
            results.add(permanentlyDelete(id, true));
        }
        return results;
    }

    public synchronized List<TrashItemMetadata> listActiveTrashItems() {
        return repository != null ? repository.listActive() : new ArrayList<>();
    }

    public static String buildNonOverwritingFileName(String desiredFileName, int attemptIndex) {
        if (attemptIndex <= 0) return desiredFileName;
        int dot = desiredFileName.lastIndexOf('.');
        if (dot > 0 && dot < desiredFileName.length() - 1) {
            String base = desiredFileName.substring(0, dot);
            String ext = desiredFileName.substring(dot);
            return base + "_restored_" + attemptIndex + ext;
        }
        return desiredFileName + "_restored_" + attemptIndex;
    }
}

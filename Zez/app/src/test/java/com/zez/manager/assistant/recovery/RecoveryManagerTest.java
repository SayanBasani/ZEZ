package com.zez.manager.assistant.recovery;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Comprehensive unit tests for Phase 12 safe Recently Deleted & file recovery.
 */
public class RecoveryManagerTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private File sourceDir;
    private File vaultDir;
    private File metaFile;
    private TestStorageBridge bridge;
    private JsonFileTrashRepository repository;
    private RecoveryManager manager;

    @Before
    public void setUp() throws Exception {
        sourceDir = tempFolder.newFolder("source");
        vaultDir = tempFolder.newFolder("vault");
        metaFile = new File(tempFolder.getRoot(), "recently_deleted_meta.json");
        bridge = new TestStorageBridge(vaultDir);
        repository = new JsonFileTrashRepository(metaFile);
        manager = new RecoveryManager(repository, bridge);
    }

    @Test
    public void trashRestoreCollisionAndMetadataConsistency() throws Exception {
        File src = createFile(sourceDir, "photo.jpg", "synthetic-image-bytes-123");
        String origHash = bridge.computeSha256(src.getAbsolutePath());

        RecoveryOperationResult trashed = manager.moveToTrash(
                src.getAbsolutePath(), "photo.jpg", "image/jpeg", "Pictures", 1000L);
        assertTrue(trashed.isSuccess());
        assertFalse("Original must be removed only after vault verification", src.exists());
        assertEquals(1, manager.listActiveTrashItems().size());

        // Duplicate trash blocked
        assertEquals(RecoveryOperationResult.Status.SOURCE_NOT_FOUND,
                manager.moveToTrash(src.getAbsolutePath(), "photo.jpg", "image/jpeg", "Pictures", 1100L).status);

        // Create conflicting file at original destination
        createFile(sourceDir, "photo.jpg", "existing-newer-file");

        RecoveryOperationResult restored = manager.restoreItem(trashed.item.itemId, null);
        assertTrue(restored.isSuccess());
        assertTrue(restored.resolvedDestination.endsWith("photo_restored_1.jpg"));
        assertEquals(origHash, bridge.computeSha256(restored.resolvedDestination));
        assertEquals("existing-newer-file", readText(new File(sourceDir, "photo.jpg")));
        assertTrue(manager.listActiveTrashItems().isEmpty());

        // Duplicate restore blocked
        assertEquals(RecoveryOperationResult.Status.DUPLICATE_BLOCKED,
                manager.restoreItem(trashed.item.itemId, null).status);
    }

    @Test
    public void failedCopyChecksumMismatchAndPartialFailurePreserveOriginal() throws Exception {
        File src = createFile(sourceDir, "doc.pdf", "important-doc-bytes");

        bridge.failCopy = true;
        RecoveryOperationResult copyFail = manager.moveToTrash(
                src.getAbsolutePath(), "doc.pdf", "application/pdf", "Docs", 1000L);
        assertFalse(copyFail.isSuccess());
        assertTrue("Original must be preserved on copy failure", src.exists());
        assertTrue("No misleading metadata on failure", manager.listActiveTrashItems().isEmpty());

        bridge.failCopy = false;
        bridge.corruptCopiedChecksum = true;
        RecoveryOperationResult checksumFail = manager.moveToTrash(
                src.getAbsolutePath(), "doc.pdf", "application/pdf", "Docs", 2000L);
        assertEquals(RecoveryOperationResult.Status.CHECKSUM_MISMATCH, checksumFail.status);
        assertTrue("Original must be preserved on checksum mismatch", src.exists());
        assertTrue(manager.listActiveTrashItems().isEmpty());
    }

    @Test
    public void permissionDenialUnavailableDestinationAndPermanentDeleteSafety() throws Exception {
        File src = createFile(sourceDir, "note.txt", "note-content");

        // Permission denied
        bridge.allowAccess = false;
        assertEquals(RecoveryOperationResult.Status.PERMISSION_DENIED,
                manager.moveToTrash(src.getAbsolutePath(), "note.txt", "text/plain", "Notes", 1000L).status);
        assertTrue(src.exists());

        bridge.allowAccess = true;
        RecoveryOperationResult trashed = manager.moveToTrash(
                src.getAbsolutePath(), "note.txt", "text/plain", "Notes", 1000L);
        assertTrue(trashed.isSuccess());

        // Destination unavailable preserves vault copy
        bridge.destAvailable = false;
        assertEquals(RecoveryOperationResult.Status.DESTINATION_UNAVAILABLE,
                manager.restoreItem(trashed.item.itemId, null).status);
        assertEquals(1, manager.listActiveTrashItems().size());

        // Permanent deletion requires confirmation
        assertEquals(RecoveryOperationResult.Status.CONFIRMATION_REQUIRED,
                manager.permanentlyDelete(trashed.item.itemId, false).status);
        assertEquals(1, manager.listActiveTrashItems().size());

        // Delete failure preserves metadata
        bridge.failDelete = true;
        assertEquals(RecoveryOperationResult.Status.FAILED,
                manager.permanentlyDelete(trashed.item.itemId, true).status);
        assertEquals(1, manager.listActiveTrashItems().size());

        // Confirmed delete succeeds
        bridge.failDelete = false;
        assertTrue(manager.permanentlyDelete(trashed.item.itemId, true).isSuccess());
        assertTrue(manager.listActiveTrashItems().isEmpty());
    }

    @Test
    public void bulkOperationsRequireReconfirmationAndNoAutomaticExpiry() throws Exception {
        File f1 = createFile(sourceDir, "a.txt", "alpha");
        File f2 = createFile(sourceDir, "b.txt", "beta");
        TrashItemMetadata m1 = manager.moveToTrash(f1.getAbsolutePath(), "a.txt", "text/plain", "Src", 1L).item;
        TrashItemMetadata m2 = manager.moveToTrash(f2.getAbsolutePath(), "b.txt", "text/plain", "Src", 2L).item;

        // Reload repository to confirm persistence & no automatic expiry
        RecoveryManager reloaded = new RecoveryManager(new JsonFileTrashRepository(metaFile), bridge);
        assertEquals(2, reloaded.listActiveTrashItems().size());

        List<String> ids = Arrays.asList(m1.itemId, m2.itemId);
        List<RecoveryOperationResult> blocked = reloaded.permanentlyDeleteBulk(ids, true, false);
        assertEquals(RecoveryOperationResult.Status.CONFIRMATION_REQUIRED, blocked.get(0).status);
        assertEquals(2, reloaded.listActiveTrashItems().size());

        List<RecoveryOperationResult> deleted = reloaded.permanentlyDeleteBulk(ids, true, true);
        assertEquals(2, deleted.size());
        assertTrue(deleted.get(0).isSuccess());
        assertTrue(deleted.get(1).isSuccess());
        assertTrue(reloaded.listActiveTrashItems().isEmpty());
    }

    @Test
    public void recoversFromCorruptedMetadataViaBackupAndHandlesInsufficientSpaceAndVaultCorruption() throws Exception {
        File f1 = createFile(sourceDir, "first.txt", "one");
        File f2 = createFile(sourceDir, "second.txt", "two");
        TrashItemMetadata m1 = manager.moveToTrash(f1.getAbsolutePath(), "first.txt", "text/plain", "Src", 10L).item;
        TrashItemMetadata m2 = manager.moveToTrash(f2.getAbsolutePath(), "second.txt", "text/plain", "Src", 20L).item;
        assertNotNull(m1);
        assertNotNull(m2);

        // Corrupt primary metadata file; .bak from previous save should still hold m1
        try (FileOutputStream fos = new FileOutputStream(metaFile, false)) {
            fos.write("{corrupt-json".getBytes(StandardCharsets.UTF_8));
        }
        JsonFileTrashRepository recoveredRepo = new JsonFileTrashRepository(metaFile);
        List<TrashItemMetadata> recovered = recoveredRepo.listActive();
        assertEquals(1, recovered.size());
        assertEquals(m1.itemId, recovered.get(0).itemId);
        assertTrue("Corrupt file preserved for inspection", new File(metaFile.getAbsolutePath() + ".corrupt").exists());

        // Insufficient vault space rejects moveToTrash and preserves original
        File f3 = createFile(sourceDir, "big.bin", "bigdata");
        bridge.sufficientSpace = false;
        assertEquals(RecoveryOperationResult.Status.STORAGE_UNAVAILABLE,
                manager.moveToTrash(f3.getAbsolutePath(), "big.bin", "application/octet-stream", "Src", 30L).status);
        assertTrue(f3.exists());
        bridge.sufficientSpace = true;

        // Restore checksum mismatch deletes destination and preserves vault copy
        bridge.corruptCopiedChecksum = true;
        RecoveryOperationResult restoreMismatch = manager.restoreItem(m1.itemId, null);
        assertEquals(RecoveryOperationResult.Status.CHECKSUM_MISMATCH, restoreMismatch.status);
        assertTrue(new File(m1.vaultFilePath).exists());
        bridge.corruptCopiedChecksum = false;

        // Missing vault content
        new File(m1.vaultFilePath).delete();
        assertEquals(RecoveryOperationResult.Status.SOURCE_NOT_FOUND,
                manager.restoreItem(m1.itemId, null).status);
    }

    private File createFile(File dir, String name, String content) throws Exception {
        File f = new File(dir, name);
        try (FileOutputStream fos = new FileOutputStream(f, false)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
        }
        return f;
    }

    private String readText(File f) throws Exception {
        byte[] buf = new byte[(int) f.length()];
        try (FileInputStream fis = new FileInputStream(f)) {
            fis.read(buf);
        }
        return new String(buf, StandardCharsets.UTF_8);
    }

    private static final class TestStorageBridge implements RecoveryStorageBridge {
        final File vaultDir;
        boolean allowAccess = true;
        boolean destAvailable = true;
        boolean failCopy = false;
        boolean failDelete = false;
        boolean corruptCopiedChecksum = false;
        boolean sufficientSpace = true;

        TestStorageBridge(File vaultDir) {
            this.vaultDir = vaultDir;
        }

        @Override public boolean hasStorageAccess(String uriOrPath) { return allowAccess; }
        @Override public boolean isVaultStorageAvailable() { return vaultDir.exists(); }
        @Override public boolean hasSufficientVaultSpace(long requiredBytes) { return sufficientSpace; }
        @Override public boolean exists(String uriOrPath) { return new File(uriOrPath).exists(); }
        @Override public long getFileSize(String uriOrPath) { return new File(uriOrPath).length(); }

        @Override
        public String computeSha256(String uriOrPath) {
            try (FileInputStream fis = new FileInputStream(new File(uriOrPath))) {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                byte[] b = new byte[4096];
                int r;
                while ((r = fis.read(b)) != -1) md.update(b, 0, r);
                StringBuilder sb = new StringBuilder();
                for (byte x : md.digest()) sb.append(String.format("%02x", x));
                return sb.toString();
            } catch (Exception e) {
                return "";
            }
        }

        @Override
        public String createVaultTempPath(String itemId, String originalFileName) {
            return new File(vaultDir, itemId + ".tmp").getAbsolutePath();
        }

        @Override
        public String finalizeVaultPath(String tempVaultPath, String itemId, String originalFileName) {
            File dest = new File(vaultDir, itemId + "_" + originalFileName);
            return new File(tempVaultPath).renameTo(dest) ? dest.getAbsolutePath() : null;
        }

        @Override
        public boolean copyFile(String src, String dst) {
            if (failCopy) return false;
            try (FileInputStream in = new FileInputStream(new File(src));
                 FileOutputStream out = new FileOutputStream(new File(dst), false)) {
                byte[] b = new byte[4096];
                int r;
                while ((r = in.read(b)) != -1) out.write(b, 0, r);
                if (corruptCopiedChecksum) out.write('X');
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @Override
        public boolean deleteFile(String uriOrPath) {
            if (failDelete) return false;
            return new File(uriOrPath).delete();
        }

        @Override public boolean isDestinationDirectoryAvailable(String target) { return destAvailable && new File(target).isDirectory(); }

        @Override
        public String resolveNonOverwritingDestination(String targetDir, String desiredFileName) {
            for (int i = 0; i < 100; i++) {
                File f = new File(targetDir, RecoveryManager.buildNonOverwritingFileName(desiredFileName, i));
                if (!f.exists()) return f.getAbsolutePath();
            }
            return null;
        }

        @Override
        public String getParentLocation(String uriOrPath) {
            return new File(uriOrPath).getParent();
        }
    }
}

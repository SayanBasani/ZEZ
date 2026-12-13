package com.zez.manager.assistant.storage;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link AssistantStoragePaths} temporary staging cleanup.
 */
public class AssistantStoragePathsTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void cleanupIncompleteTempFilesRemovesStagingFilesWithoutTouchingModelsDir() throws IOException {
        File assistantRoot = tempFolder.newFolder("assistant");
        File modelsDir = new File(assistantRoot, AssistantStoragePaths.MODELS_SUBDIR);
        File tempDir = new File(assistantRoot, AssistantStoragePaths.TEMP_DOWNLOADS_SUBDIR);
        assertTrue(modelsDir.mkdirs());
        assertTrue(tempDir.mkdirs());

        File validModel = new File(modelsDir, "valid-model.gguf");
        assertTrue(validModel.createNewFile());

        File partialDownload = new File(tempDir, "model.part");
        File nestedExtractDir = new File(tempDir, "extract_staging");
        assertTrue(partialDownload.createNewFile());
        assertTrue(nestedExtractDir.mkdirs());
        assertTrue(new File(nestedExtractDir, "chunk.bin").createNewFile());

        int removed = AssistantStoragePaths.cleanupIncompleteTempFiles(tempDir);

        assertEquals(2, removed);
        assertTrue(tempDir.exists());
        assertFalse(partialDownload.exists());
        assertFalse(nestedExtractDir.exists());
        assertTrue("Valid installed models must never be deleted", validModel.exists());
    }

    @Test
    public void cleanupIncompleteTempFilesHandlesNullOrMissingDirSafely() {
        assertEquals(0, AssistantStoragePaths.cleanupIncompleteTempFiles(null));
        assertEquals(0, AssistantStoragePaths.cleanupIncompleteTempFiles(new File(tempFolder.getRoot(), "missing")));
    }
}

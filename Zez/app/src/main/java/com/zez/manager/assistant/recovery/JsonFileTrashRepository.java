package com.zez.manager.assistant.recovery;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * JSON-file-backed {@link TrashRepository} stored in ZEZ app-private storage,
 * keeping metadata separate from vault binary files without adding another SQLite database.
 */
public final class JsonFileTrashRepository implements TrashRepository {
    private static final Type LIST_TYPE = new TypeToken<List<TrashItemMetadata>>() {}.getType();
    private final File metadataFile;
    private final Gson gson = new GsonBuilder().create();

    public JsonFileTrashRepository(File metadataFile) {
        this.metadataFile = metadataFile;
    }

    @Override
    public synchronized boolean insert(TrashItemMetadata item) {
        if (item == null || item.itemId.isEmpty()) return false;
        List<TrashItemMetadata> all = loadAllInternal();
        for (TrashItemMetadata existing : all) {
            if (existing.itemId.equals(item.itemId)) {
                return false; // Duplicate ID protection
            }
            if (existing.state == RecoveryState.IN_VAULT
                    && !item.originalUriOrPath.isEmpty()
                    && existing.originalUriOrPath.equals(item.originalUriOrPath)) {
                return false; // Duplicate active item protection
            }
        }
        all.add(item);
        return saveAllInternal(all);
    }

    @Override
    public synchronized TrashItemMetadata getById(String itemId) {
        if (itemId == null) return null;
        for (TrashItemMetadata item : loadAllInternal()) {
            if (itemId.equals(item.itemId)) {
                return item;
            }
        }
        return null;
    }

    @Override
    public synchronized TrashItemMetadata findActiveByOriginalUri(String originalUriOrPath) {
        if (originalUriOrPath == null || originalUriOrPath.isEmpty()) return null;
        for (TrashItemMetadata item : loadAllInternal()) {
            if (item.state == RecoveryState.IN_VAULT && originalUriOrPath.equals(item.originalUriOrPath)) {
                return item;
            }
        }
        return null;
    }

    @Override
    public synchronized List<TrashItemMetadata> listActive() {
        List<TrashItemMetadata> out = new ArrayList<>();
        for (TrashItemMetadata item : loadAllInternal()) {
            if (item.state == RecoveryState.IN_VAULT) {
                out.add(item);
            }
        }
        return Collections.unmodifiableList(out);
    }

    @Override
    public synchronized List<TrashItemMetadata> listAll() {
        return Collections.unmodifiableList(loadAllInternal());
    }

    @Override
    public synchronized boolean updateState(String itemId, RecoveryState newState) {
        if (itemId == null || newState == null) return false;
        List<TrashItemMetadata> all = loadAllInternal();
        boolean updated = false;
        for (int i = 0; i < all.size(); i++) {
            if (itemId.equals(all.get(i).itemId)) {
                all.set(i, all.get(i).withState(newState));
                updated = true;
                break;
            }
        }
        return updated && saveAllInternal(all);
    }

    @Override
    public synchronized boolean removeRecord(String itemId) {
        if (itemId == null) return false;
        List<TrashItemMetadata> all = loadAllInternal();
        boolean removed = all.removeIf(item -> itemId.equals(item.itemId));
        return removed && saveAllInternal(all);
    }

    private List<TrashItemMetadata> loadAllInternal() {
        if (metadataFile == null) {
            return new ArrayList<>();
        }
        if (metadataFile.exists()) {
            try (FileReader reader = new FileReader(metadataFile)) {
                List<TrashItemMetadata> parsed = gson.fromJson(reader, LIST_TYPE);
                if (parsed != null) {
                    return new ArrayList<>(parsed);
                }
            } catch (Exception ex) {
                // Preserve corrupted file for inspection before falling back to backup
                File corruptCopy = new File(metadataFile.getAbsolutePath() + ".corrupt");
                if (!corruptCopy.exists()) {
                    metadataFile.renameTo(corruptCopy);
                }
            }
        }
        File backup = new File(metadataFile.getAbsolutePath() + ".bak");
        if (backup.exists()) {
            try (FileReader reader = new FileReader(backup)) {
                List<TrashItemMetadata> parsed = gson.fromJson(reader, LIST_TYPE);
                if (parsed != null) {
                    return new ArrayList<>(parsed);
                }
            } catch (Exception ignored) {}
        }
        return new ArrayList<>();
    }

    private boolean saveAllInternal(List<TrashItemMetadata> items) {
        if (metadataFile == null) return false;
        File parent = metadataFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            return false;
        }
        File tmp = new File(metadataFile.getAbsolutePath() + ".tmp");
        try (FileWriter writer = new FileWriter(tmp, false)) {
            gson.toJson(items, LIST_TYPE, writer);
            writer.flush();
        } catch (Exception ex) {
            tmp.delete();
            return false;
        }
        if (metadataFile.exists()) {
            File backup = new File(metadataFile.getAbsolutePath() + ".bak");
            if (backup.exists()) {
                backup.delete();
            }
            metadataFile.renameTo(backup);
        }
        if (!tmp.renameTo(metadataFile)) {
            try (FileWriter direct = new FileWriter(metadataFile, false)) {
                gson.toJson(items, LIST_TYPE, direct);
                direct.flush();
                tmp.delete();
                return true;
            } catch (Exception ex) {
                tmp.delete();
                return false;
            }
        }
        return true;
    }
}

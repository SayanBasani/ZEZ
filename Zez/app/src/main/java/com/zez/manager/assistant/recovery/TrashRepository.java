package com.zez.manager.assistant.recovery;

import java.util.List;

/**
 * Persistence abstraction for Recently Deleted metadata, separate from vault file contents.
 */
public interface TrashRepository {
    boolean insert(TrashItemMetadata item);

    TrashItemMetadata getById(String itemId);

    TrashItemMetadata findActiveByOriginalUri(String originalUriOrPath);

    List<TrashItemMetadata> listActive();

    List<TrashItemMetadata> listAll();

    boolean updateState(String itemId, RecoveryState newState);

    boolean removeRecord(String itemId);
}

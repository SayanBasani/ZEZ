package com.zez.manager.assistant.storage;

import com.zez.manager.assistant.config.AssistantConfig;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java storage preflight gate for future ZEZ Assistant model installations.
 *
 * <p>Evaluates whether internal storage can safely accommodate:
 * {@code Required Space = Download Size + Installed Size + Temporary Space + Safety Margin}
 * using overflow-safe arithmetic. Never deletes user files or existing models.
 */
public final class ModelStoragePreflightManager {

    public interface StorageAvailabilityProvider {
        /**
         * @return available internal storage bytes, or {@code -1L} if unavailable.
         */
        long getAvailableBytes();
    }

    public static final class PreflightRequest {
        public final String modelId;
        public final String modelVersion;
        public final long downloadSizeBytes;
        public final long expectedInstalledSizeBytes;
        public final long tempExtractionSpaceBytes;
        public final long safetyMarginBytes;

        public PreflightRequest(
                String modelId,
                String modelVersion,
                long downloadSizeBytes,
                long expectedInstalledSizeBytes,
                long tempExtractionSpaceBytes,
                long safetyMarginBytes) {
            this.modelId = modelId;
            this.modelVersion = modelVersion;
            this.downloadSizeBytes = downloadSizeBytes;
            this.expectedInstalledSizeBytes = expectedInstalledSizeBytes;
            this.tempExtractionSpaceBytes = tempExtractionSpaceBytes;
            this.safetyMarginBytes = safetyMarginBytes;
        }
    }

    public static final class PreflightResult {
        public final boolean canProceed;
        public final long availableStorageBytes;
        public final long requiredStorageBytes;
        public final long shortageBytes;
        public final List<String> validationErrors;
        public final String rejectionReason;
        public final boolean needsRefresh;
        public final long checkedAtMs;

        public PreflightResult(
                boolean canProceed,
                long availableStorageBytes,
                long requiredStorageBytes,
                long shortageBytes,
                List<String> validationErrors,
                String rejectionReason,
                boolean needsRefresh,
                long checkedAtMs) {
            this.canProceed = canProceed;
            this.availableStorageBytes = availableStorageBytes;
            this.requiredStorageBytes = requiredStorageBytes;
            this.shortageBytes = shortageBytes;
            this.validationErrors = validationErrors != null
                    ? Collections.unmodifiableList(new ArrayList<>(validationErrors))
                    : Collections.emptyList();
            this.rejectionReason = rejectionReason;
            this.needsRefresh = needsRefresh;
            this.checkedAtMs = checkedAtMs;
        }

        public boolean isStale(long nowMs, long maxAgeMs) {
            if (needsRefresh) return true;
            if (maxAgeMs <= 0L) return true;
            return nowMs < checkedAtMs || (nowMs - checkedAtMs) > maxAgeMs;
        }
    }

    private final StorageAvailabilityProvider storageProvider;
    private final long maxResultAgeMs;

    public ModelStoragePreflightManager(StorageAvailabilityProvider storageProvider) {
        this(storageProvider, AssistantConfig.DEFAULT_PREFLIGHT_MAX_AGE_MS);
    }

    public ModelStoragePreflightManager(StorageAvailabilityProvider storageProvider, long maxResultAgeMs) {
        this.storageProvider = storageProvider;
        this.maxResultAgeMs = maxResultAgeMs > 0L ? maxResultAgeMs : AssistantConfig.DEFAULT_PREFLIGHT_MAX_AGE_MS;
    }

    /**
     * Evaluates storage feasibility at {@code nowMs}. Does not modify any storage.
     */
    public PreflightResult evaluate(PreflightRequest request, long nowMs) {
        List<String> errors = new ArrayList<>();

        if (request == null) {
            errors.add("Preflight request is missing.");
            return rejected(-1L, 0L, 0L, errors, "Invalid request: request is null.", true, nowMs);
        }
        if (request.modelId == null || request.modelId.trim().isEmpty()) {
            errors.add("Model identifier is missing.");
        }
        if (request.modelVersion == null || request.modelVersion.trim().isEmpty()) {
            errors.add("Model version is missing.");
        }
        if (request.downloadSizeBytes <= 0L) {
            errors.add("Verified download size must be greater than zero.");
        }
        if (request.expectedInstalledSizeBytes <= 0L) {
            errors.add("Expected installed size must be greater than zero.");
        }
        if (request.tempExtractionSpaceBytes < 0L) {
            errors.add("Temporary extraction space cannot be negative.");
        }
        if (request.safetyMarginBytes < 0L) {
            errors.add("Safety margin cannot be negative.");
        }

        long available = storageProvider != null ? storageProvider.getAvailableBytes() : -1L;
        if (available < 0L) {
            errors.add("Target filesystem storage information is unavailable.");
        }

        long required = 0L;
        boolean overflow = false;
        if (request.downloadSizeBytes > 0L
                && request.expectedInstalledSizeBytes > 0L
                && request.tempExtractionSpaceBytes >= 0L
                && request.safetyMarginBytes >= 0L) {
            try {
                long step1 = Math.addExact(request.downloadSizeBytes, request.expectedInstalledSizeBytes);
                long step2 = Math.addExact(step1, request.tempExtractionSpaceBytes);
                required = Math.addExact(step2, request.safetyMarginBytes);
            } catch (ArithmeticException ex) {
                overflow = true;
                errors.add("Required storage calculation overflowed 64-bit bounds.");
            }
        }

        if (!errors.isEmpty() || overflow) {
            String reason = errors.isEmpty()
                    ? "Storage requirement overflow."
                    : String.join(" ", errors);
            return rejected(available, required, 0L, errors, reason, true, nowMs);
        }

        if (available < required) {
            long shortage = required - available;
            String reason = "Insufficient internal storage: need " + required
                    + " bytes, available " + available + " bytes (short by " + shortage + " bytes).";
            return rejected(available, required, shortage, Collections.emptyList(), reason, false, nowMs);
        }

        return new PreflightResult(true, available, required, 0L, Collections.emptyList(), null, false, nowMs);
    }

    /**
     * Re-evaluates storage when an existing result is stale or storage may have changed.
     */
    public PreflightResult recheckIfNeeded(PreflightRequest request, PreflightResult previous, long nowMs) {
        if (previous == null || previous.isStale(nowMs, maxResultAgeMs)) {
            return evaluate(request, nowMs);
        }
        long currentAvailable = storageProvider != null ? storageProvider.getAvailableBytes() : -1L;
        if (currentAvailable != previous.availableStorageBytes) {
            return evaluate(request, nowMs);
        }
        return previous;
    }

    private static PreflightResult rejected(
            long available,
            long required,
            long shortage,
            List<String> errors,
            String reason,
            boolean needsRefresh,
            long checkedAtMs) {
        return new PreflightResult(false, available, required, shortage, errors, reason, needsRefresh, checkedAtMs);
    }
}

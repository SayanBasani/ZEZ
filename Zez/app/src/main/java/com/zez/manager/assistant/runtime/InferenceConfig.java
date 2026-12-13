package com.zez.manager.assistant.runtime;

/**
 * Immutable inference configuration bounded by target device profile.
 */
public final class InferenceConfig {
    public final int contextLength;
    public final int threadCount;
    public final int maxOutputTokens;
    public final float temperature;
    public final DeviceProfile deviceProfile;
    public final boolean unloadAfterTurn;

    public InferenceConfig(
            int contextLength,
            int threadCount,
            int maxOutputTokens,
            float temperature,
            DeviceProfile deviceProfile,
            boolean unloadAfterTurn) {
        this.contextLength = Math.max(512, contextLength);
        this.threadCount = Math.max(1, threadCount);
        this.maxOutputTokens = Math.max(64, maxOutputTokens);
        this.temperature = Math.max(0.0f, Math.min(1.5f, temperature));
        this.deviceProfile = deviceProfile != null ? deviceProfile : DeviceProfile.LOW_4GB;
        this.unloadAfterTurn = unloadAfterTurn;
    }

    public static InferenceConfig forDeviceProfile(DeviceProfile profile) {
        if (profile == DeviceProfile.MID_8GB) {
            return new InferenceConfig(4096, 4, 512, 0.3f, DeviceProfile.MID_8GB, false);
        }
        if (profile == DeviceProfile.ENTRY_6GB) {
            return new InferenceConfig(2048, 4, 384, 0.3f, DeviceProfile.ENTRY_6GB, false);
        }
        return new InferenceConfig(2048, 2, 256, 0.2f, DeviceProfile.LOW_4GB, true);
    }
}

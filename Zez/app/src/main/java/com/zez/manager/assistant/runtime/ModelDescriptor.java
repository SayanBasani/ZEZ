package com.zez.manager.assistant.runtime;

/**
 * Descriptor for a locally installed offline LLM model package.
 */
public final class ModelDescriptor {
    public final String modelId;
    public final String version;
    public final String filePath;
    public final String format;
    public final boolean compatible;

    public ModelDescriptor(
            String modelId,
            String version,
            String filePath,
            String format,
            boolean compatible) {
        this.modelId = modelId != null ? modelId : "";
        this.version = version != null ? version : "";
        this.filePath = filePath != null ? filePath : "";
        this.format = format != null ? format : "";
        this.compatible = compatible;
    }
}

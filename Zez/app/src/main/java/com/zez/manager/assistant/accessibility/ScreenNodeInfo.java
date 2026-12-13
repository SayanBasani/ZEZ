package com.zez.manager.assistant.accessibility;

/**
 * Minimal immutable UI node metadata for privacy-filtered screen understanding.
 * Contains no input-event or autonomous-action capabilities.
 */
public final class ScreenNodeInfo {
    public final String packageName;
    public final String className;
    public final String text;
    public final boolean isPassword;
    public final boolean isSensitiveInput;
    public final boolean isSecureWindow;

    public ScreenNodeInfo(
            String packageName,
            String className,
            String text,
            boolean isPassword,
            boolean isSensitiveInput,
            boolean isSecureWindow) {
        this.packageName = packageName != null ? packageName : "";
        this.className = className != null ? className : "";
        this.text = text != null ? text : "";
        this.isPassword = isPassword;
        this.isSensitiveInput = isSensitiveInput;
        this.isSecureWindow = isSecureWindow;
    }
}

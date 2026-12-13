package com.zez.manager.assistant.reasoning;

/**
 * Supported assistant languages and script-based detection helper.
 * Preserves the original user text untouched and respects explicit overrides.
 */
public enum AssistantLanguage {
    ENGLISH("en"),
    HINDI("hi"),
    BENGALI("bn"),
    MIXED("und"),
    UNKNOWN("und");

    public final String tag;

    AssistantLanguage(String tag) {
        this.tag = tag;
    }

    /**
     * Resolves language from explicit override or Unicode script heuristics.
     * Does not claim 100% accuracy for Romanized Hindi/Bengali; returns {@link #ENGLISH}
     * or {@link #MIXED} safely when scripts are mixed.
     */
    public static AssistantLanguage detect(String text, AssistantLanguage explicitOverride) {
        if (explicitOverride != null
                && explicitOverride != UNKNOWN
                && explicitOverride != MIXED) {
            return explicitOverride;
        }
        if (text == null || text.trim().isEmpty()) {
            return UNKNOWN;
        }

        int latinCount = 0;
        int devanagariCount = 0;
        int bengaliCount = 0;

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
                latinCount++;
            } else if (c >= '\u0900' && c <= '\u097F') {
                devanagariCount++;
            } else if (c >= '\u0980' && c <= '\u09FF') {
                bengaliCount++;
            }
        }

        int scriptsPresent = (latinCount > 0 ? 1 : 0)
                + (devanagariCount > 0 ? 1 : 0)
                + (bengaliCount > 0 ? 1 : 0);

        if (scriptsPresent == 0) {
            return UNKNOWN;
        }
        if (scriptsPresent > 1) {
            return MIXED;
        }
        if (devanagariCount > 0) {
            return HINDI;
        }
        if (bengaliCount > 0) {
            return BENGALI;
        }
        return ENGLISH;
    }

    public static AssistantLanguage fromTag(String tag) {
        if (tag == null) return UNKNOWN;
        String norm = tag.trim().toLowerCase();
        if ("en".equals(norm)) return ENGLISH;
        if ("hi".equals(norm)) return HINDI;
        if ("bn".equals(norm)) return BENGALI;
        if ("mixed".equals(norm)) return MIXED;
        return UNKNOWN;
    }
}

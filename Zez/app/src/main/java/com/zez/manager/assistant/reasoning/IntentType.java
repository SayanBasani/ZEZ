package com.zez.manager.assistant.reasoning;

/**
 * Classified user intent categories. Phase 8 proposes actions only; it never executes them.
 */
public enum IntentType {
    GENERAL_QUESTION,
    OPEN_APP,
    CALL_CONTACT,
    DRAFT_MESSAGE,
    CHANGE_SETTING,
    SEARCH_HISTORY,
    CLARIFICATION_NEEDED,
    UNSUPPORTED_ACTION,
    UNKNOWN
}

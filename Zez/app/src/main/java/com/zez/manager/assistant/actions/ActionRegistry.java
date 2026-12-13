package com.zez.manager.assistant.actions;

import com.zez.manager.assistant.reasoning.IntentType;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Explicit allowlist mapping {@link IntentType} and action identifiers to {@link ActionType}
 * and their mandatory {@link ConfirmationTier}.
 */
public final class ActionRegistry {
    private static final Map<ActionType, ConfirmationTier> ALLOWLIST;

    static {
        EnumMap<ActionType, ConfirmationTier> map = new EnumMap<>(ActionType.class);
        map.put(ActionType.ZEZ_NAVIGATE, ConfirmationTier.LOW_IMPACT_SAFE);
        map.put(ActionType.OPEN_ANDROID_SETTINGS, ConfirmationTier.LOW_IMPACT_SAFE);
        map.put(ActionType.SEARCH_HISTORY, ConfirmationTier.LOW_IMPACT_SAFE);
        map.put(ActionType.OPEN_APP, ConfirmationTier.EXTERNAL_HANDOFF_REVIEW);
        map.put(ActionType.DIAL_CONTACT, ConfirmationTier.SENSITIVE_EXPLICIT_CONFIRM);
        map.put(ActionType.DRAFT_SMS, ConfirmationTier.SENSITIVE_EXPLICIT_CONFIRM);
        map.put(ActionType.DRAFT_WHATSAPP, ConfirmationTier.SENSITIVE_EXPLICIT_CONFIRM);
        map.put(ActionType.CREATE_ALARM, ConfirmationTier.SENSITIVE_EXPLICIT_CONFIRM);
        map.put(ActionType.VIEW_RECENTLY_DELETED, ConfirmationTier.LOW_IMPACT_SAFE);
        map.put(ActionType.RESTORE_TRASH_ITEM, ConfirmationTier.SENSITIVE_EXPLICIT_CONFIRM);
        map.put(ActionType.PERMANENTLY_DELETE_TRASH_ITEM, ConfirmationTier.SENSITIVE_EXPLICIT_CONFIRM);
        ALLOWLIST = Collections.unmodifiableMap(map);
    }

    private ActionRegistry() {}

    public static boolean isAllowlisted(ActionType actionType) {
        return actionType != null && ALLOWLIST.containsKey(actionType);
    }

    public static ConfirmationTier getConfirmationTier(ActionType actionType) {
        if (actionType == null || !ALLOWLIST.containsKey(actionType)) {
            return ConfirmationTier.DESTRUCTIVE_OR_UNSUPPORTED;
        }
        return ALLOWLIST.get(actionType);
    }

    public static ActionType resolveActionType(IntentType intentType, Map<String, String> parameters) {
        if (intentType == null) return null;
        switch (intentType) {
            case OPEN_APP:
                if (parameters != null && "RECENTLY_DELETED".equalsIgnoreCase(parameters.get("zezScreen"))) {
                    return ActionType.VIEW_RECENTLY_DELETED;
                }
                if (parameters != null && parameters.containsKey("zezScreen")) {
                    return ActionType.ZEZ_NAVIGATE;
                }
                return ActionType.OPEN_APP;
            case CALL_CONTACT:
                return ActionType.DIAL_CONTACT;
            case DRAFT_MESSAGE:
                String channel = parameters != null ? parameters.get("channel") : null;
                if ("whatsapp".equalsIgnoreCase(channel)) {
                    return ActionType.DRAFT_WHATSAPP;
                }
                return ActionType.DRAFT_SMS;
            case CHANGE_SETTING:
                if (parameters != null && parameters.containsKey("alarmHour")) {
                    return ActionType.CREATE_ALARM;
                }
                return ActionType.OPEN_ANDROID_SETTINGS;
            case SEARCH_HISTORY:
                return ActionType.SEARCH_HISTORY;
            default:
                return null;
        }
    }
}

package com.zez.manager.assistant.actions;

import java.util.Map;

/**
 * Trusted Android action executor. Only executes allowlisted, validated actions
 * that satisfy {@link ActionConfirmationManager}.
 */
public final class ActionExecutor {
    private final ActionPlatformBridge platformBridge;
    private final ActionConfirmationManager confirmationManager;
    private final ActionAuditLog auditLog;

    public ActionExecutor(
            ActionPlatformBridge platformBridge,
            ActionConfirmationManager confirmationManager,
            ActionAuditLog auditLog) {
        this.platformBridge = platformBridge;
        this.confirmationManager = confirmationManager;
        this.auditLog = auditLog;
    }

    public ActionExecutionResult execute(ValidatedAction action, long nowMs) {
        if (action == null || !ActionRegistry.isAllowlisted(action.actionType)) {
            record(null, nowMs, "REJECTED", "UNSUPPORTED_ACTION");
            return ActionExecutionResult.failure(
                    ActionExecutionResult.Outcome.UNSUPPORTED, null, "Action is not allowlisted.");
        }
        if (platformBridge == null) {
            record(action.actionType, nowMs, "FAILED", "BRIDGE_UNAVAILABLE");
            return ActionExecutionResult.failure(
                    ActionExecutionResult.Outcome.FAILED, action.actionType, "Platform bridge unavailable.");
        }
        if (action.isStale(nowMs)) {
            record(action.actionType, nowMs, "REJECTED", "STALE_PROPOSAL");
            return ActionExecutionResult.failure(
                    ActionExecutionResult.Outcome.STALE_OR_MODIFIED, action.actionType, "Action proposal expired.");
        }

        if (confirmationManager != null) {
            ActionConfirmationManager.State state = confirmationManager.getState(action.actionHash);
            if (state == ActionConfirmationManager.State.EXECUTED) {
                record(action.actionType, nowMs, "BLOCKED", "DUPLICATE_EXECUTION");
                return ActionExecutionResult.failure(
                        ActionExecutionResult.Outcome.DUPLICATE_BLOCKED, action.actionType, "Action already executed.");
            }
            if (state == ActionConfirmationManager.State.CANCELLED) {
                record(action.actionType, nowMs, "CANCELLED", "USER_CANCELLED");
                return ActionExecutionResult.failure(
                        ActionExecutionResult.Outcome.CANCELLED, action.actionType, "Action was cancelled.");
            }
            if (!confirmationManager.canExecute(action, nowMs)) {
                if (action.requiresConfirmation()) {
                    confirmationManager.registerPending(action);
                    record(action.actionType, nowMs, "PENDING", "CONFIRMATION_REQUIRED");
                    return ActionExecutionResult.failure(
                            ActionExecutionResult.Outcome.CONFIRMATION_REQUIRED,
                            action.actionType,
                            "User confirmation required before executing.");
                }
                record(action.actionType, nowMs, "REJECTED", "STALE_OR_MODIFIED");
                return ActionExecutionResult.failure(
                        ActionExecutionResult.Outcome.STALE_OR_MODIFIED,
                        action.actionType,
                        "Action confirmation invalid or stale.");
            }
        } else if (action.requiresConfirmation()) {
            record(action.actionType, nowMs, "BLOCKED", "NO_CONFIRMATION_MANAGER");
            return ActionExecutionResult.failure(
                    ActionExecutionResult.Outcome.CONFIRMATION_REQUIRED,
                    action.actionType,
                    "Confirmation manager required.");
        }

        boolean ok;
        try {
            ok = dispatch(action);
        } catch (SecurityException se) {
            record(action.actionType, nowMs, "FAILED", "PERMISSION_DENIED");
            return ActionExecutionResult.failure(
                    ActionExecutionResult.Outcome.PERMISSION_DENIED,
                    action.actionType,
                    "Required permission was denied or revoked.");
        } catch (Exception ex) {
            record(action.actionType, nowMs, "FAILED", ex.getClass().getSimpleName());
            return ActionExecutionResult.failure(
                    ActionExecutionResult.Outcome.FAILED,
                    action.actionType,
                    "Action execution failed: " + ex.getClass().getSimpleName());
        }

        if (!ok) {
            ActionExecutionResult.Outcome failOutcome = action.actionType == ActionType.OPEN_APP
                    || action.actionType == ActionType.DRAFT_WHATSAPP
                    ? ActionExecutionResult.Outcome.MISSING_APP
                    : ActionExecutionResult.Outcome.FAILED;
            record(action.actionType, nowMs, "FAILED", failOutcome.name());
            return ActionExecutionResult.failure(failOutcome, action.actionType, "Destination activity or handler unavailable.");
        }

        if (confirmationManager != null) {
            confirmationManager.markExecuted(action.actionHash, action);
        }
        record(action.actionType, nowMs, "SUCCESS", "");
        return ActionExecutionResult.success(action.actionType, "Action launched safely.");
    }

    private boolean dispatch(ValidatedAction action) {
        Map<String, String> p = action.validatedParameters;
        switch (action.actionType) {
            case ZEZ_NAVIGATE:
                return platformBridge.navigateZezScreen(p.get("zezScreen"));
            case OPEN_APP:
                return platformBridge.launchApp(p.get("resolvedPackage"));
            case DIAL_CONTACT:
                return platformBridge.openDialer(p.get("phoneNumber"));
            case DRAFT_SMS:
                return platformBridge.openSmsDraft(p.get("phoneNumber"), p.get("messageBody"));
            case DRAFT_WHATSAPP:
                return platformBridge.openWhatsAppDraft(p.get("phoneNumber"), p.get("messageBody"));
            case OPEN_ANDROID_SETTINGS:
                return platformBridge.openAndroidSettings(p.get("settingsKey"));
            case CREATE_ALARM:
                int hour = Integer.parseInt(p.get("alarmHour"));
                int minute = Integer.parseInt(p.get("alarmMinute"));
                return platformBridge.createZezAlarm(hour, minute, p.get("alarmLabel"));
            case SEARCH_HISTORY:
                return true;
            case VIEW_RECENTLY_DELETED:
                return platformBridge.openRecentlyDeletedScreen();
            default:
                return false;
        }
    }

    private void record(ActionType type, long nowMs, String outcome, String category) {
        if (auditLog != null) {
            auditLog.record(type, nowMs, outcome, category);
        }
    }
}

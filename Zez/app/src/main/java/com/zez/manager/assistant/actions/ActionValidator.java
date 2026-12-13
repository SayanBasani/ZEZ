package com.zez.manager.assistant.actions;

import com.zez.manager.assistant.reasoning.ActionProposal;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Validates untrusted {@link ActionProposal} objects against {@link ActionRegistry},
 * Android permissions, OS version support, and trusted target resolution.
 */
public final class ActionValidator {
    private static final Set<String> ALLOWED_ZEZ_SCREENS = new HashSet<>(Arrays.asList(
            "MUSIC", "ALARMS", "GALLERY", "SETTINGS"));
    private static final Set<String> ALLOWED_SETTINGS_KEYS = new HashSet<>(Arrays.asList(
            "WIFI", "BLUETOOTH", "SOUND", "DISPLAY", "APP_DETAILS", "NOTIFICATIONS"));
    private static final String WHATSAPP_PACKAGE = "com.whatsapp";

    public static final class ValidationResult {
        public enum Status {
            VALID,
            NEEDS_CLARIFICATION,
            PERMISSION_DENIED,
            UNSUPPORTED,
            INVALID
        }

        public final Status status;
        public final ValidatedAction validatedAction;
        public final String message;
        public final String missingPermission;
        public final List<ContactCandidate> contactCandidates;

        private ValidationResult(
                Status status,
                ValidatedAction validatedAction,
                String message,
                String missingPermission,
                List<ContactCandidate> contactCandidates) {
            this.status = status;
            this.validatedAction = validatedAction;
            this.message = message;
            this.missingPermission = missingPermission;
            this.contactCandidates = contactCandidates != null
                    ? Collections.unmodifiableList(contactCandidates)
                    : Collections.emptyList();
        }

        public static ValidationResult valid(ValidatedAction action) {
            return new ValidationResult(Status.VALID, action, null, null, null);
        }

        public static ValidationResult clarification(String msg, List<ContactCandidate> candidates) {
            return new ValidationResult(Status.NEEDS_CLARIFICATION, null, msg, null, candidates);
        }

        public static ValidationResult permissionDenied(String permission, String msg) {
            return new ValidationResult(Status.PERMISSION_DENIED, null, msg, permission, null);
        }

        public static ValidationResult unsupported(String reason) {
            return new ValidationResult(Status.UNSUPPORTED, null, reason, null, null);
        }

        public static ValidationResult invalid(String reason) {
            return new ValidationResult(Status.INVALID, null, reason, null, null);
        }
    }

    private final ActionPlatformBridge platformBridge;
    private final ContactResolver contactResolver;

    public ActionValidator(ActionPlatformBridge platformBridge, ContactResolver contactResolver) {
        this.platformBridge = platformBridge;
        this.contactResolver = contactResolver;
    }

    public ValidationResult validate(ActionProposal proposal, long nowMs) {
        if (proposal == null) {
            return ValidationResult.invalid("Action proposal is null.");
        }
        if (platformBridge == null) {
            return ValidationResult.unsupported("Platform bridge is unavailable.");
        }

        ActionType actionType = ActionRegistry.resolveActionType(proposal.intentType, proposal.parameters);
        if (!ActionRegistry.isAllowlisted(actionType)) {
            return ValidationResult.unsupported("Action type is not allowlisted.");
        }

        ConfirmationTier tier = ActionRegistry.getConfirmationTier(actionType);
        Map<String, String> params = new LinkedHashMap<>();

        switch (actionType) {
            case ZEZ_NAVIGATE:
                return validateZezNavigate(proposal, tier, nowMs);
            case OPEN_APP:
                return validateOpenApp(proposal, tier, nowMs);
            case DIAL_CONTACT:
                return validateContactAction(ActionType.DIAL_CONTACT, proposal, tier, nowMs, false);
            case DRAFT_SMS:
                return validateContactAction(ActionType.DRAFT_SMS, proposal, tier, nowMs, false);
            case DRAFT_WHATSAPP:
                return validateContactAction(ActionType.DRAFT_WHATSAPP, proposal, tier, nowMs, true);
            case OPEN_ANDROID_SETTINGS:
                return validateAndroidSettings(proposal, tier, nowMs);
            case CREATE_ALARM:
                return validateCreateAlarm(proposal, tier, nowMs);
            case SEARCH_HISTORY:
                String query = proposal.targetLabel.isEmpty()
                        ? proposal.parameters.get("query")
                        : proposal.targetLabel;
                if (query == null || query.trim().isEmpty()) {
                    return ValidationResult.invalid("History search query is required.");
                }
                params.put("query", query.trim());
                return ValidationResult.valid(new ValidatedAction(
                        ActionType.SEARCH_HISTORY, tier, query.trim(), params, nowMs, 120_000L));
            case VIEW_RECENTLY_DELETED:
                params.put("zezScreen", "RECENTLY_DELETED");
                return ValidationResult.valid(new ValidatedAction(
                        ActionType.VIEW_RECENTLY_DELETED, tier, "Recently Deleted", params, nowMs, 120_000L));
            default:
                return ValidationResult.unsupported("Unsupported action type.");
        }
    }

    private ValidationResult validateZezNavigate(ActionProposal proposal, ConfirmationTier tier, long nowMs) {
        String screen = proposal.parameters.get("zezScreen");
        if (screen == null || screen.trim().isEmpty()) {
            screen = proposal.targetLabel;
        }
        String norm = screen != null ? screen.trim().toUpperCase(Locale.US) : "";
        if (!ALLOWED_ZEZ_SCREENS.contains(norm)) {
            return ValidationResult.unsupported("Unknown ZEZ screen: " + norm);
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("zezScreen", norm);
        return ValidationResult.valid(new ValidatedAction(
                ActionType.ZEZ_NAVIGATE, tier, norm, params, nowMs, 120_000L));
    }

    private ValidationResult validateOpenApp(ActionProposal proposal, ConfirmationTier tier, long nowMs) {
        String appName = !proposal.targetLabel.isEmpty()
                ? proposal.targetLabel
                : proposal.parameters.get("appName");
        if (appName == null || appName.trim().isEmpty()) {
            return ValidationResult.invalid("Target application name is required.");
        }
        // Never trust LLM-supplied packageName; always resolve via PackageManager
        String resolvedPkg = platformBridge.resolveLaunchablePackageByAppName(appName.trim());
        if (resolvedPkg == null || resolvedPkg.trim().isEmpty()) {
            return ValidationResult.unsupported("Application not installed or ambiguous: " + appName.trim());
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("appName", appName.trim());
        params.put("resolvedPackage", resolvedPkg.trim());
        return ValidationResult.valid(new ValidatedAction(
                ActionType.OPEN_APP, tier, appName.trim(), params, nowMs, 120_000L));
    }

    private ValidationResult validateContactAction(
            ActionType type,
            ActionProposal proposal,
            ConfirmationTier tier,
            long nowMs,
            boolean requiresWhatsApp) {
        if (requiresWhatsApp && !platformBridge.isPackageInstalled(WHATSAPP_PACKAGE)) {
            return ValidationResult.unsupported("WhatsApp is not installed on this device.");
        }
        if (contactResolver == null) {
            return ValidationResult.permissionDenied(
                    ContactResolver.PERMISSION_READ_CONTACTS,
                    "Contact resolver unavailable.");
        }

        String targetName = !proposal.targetLabel.isEmpty()
                ? proposal.targetLabel
                : proposal.parameters.get("displayName");
        ContactResolutionResult res = contactResolver.resolve(targetName);
        if (res.status == ContactResolutionResult.Status.PERMISSION_DENIED) {
            return ValidationResult.permissionDenied(
                    ContactResolver.PERMISSION_READ_CONTACTS,
                    "Contacts permission is required to resolve recipient.");
        }
        if (res.status == ContactResolutionResult.Status.NOT_FOUND) {
            return ValidationResult.clarification(
                    "No matching contact found. Please specify the contact name.", null);
        }
        if (res.status == ContactResolutionResult.Status.AMBIGUOUS) {
            return ValidationResult.clarification(
                    "Multiple contacts matched. Please choose the exact recipient.", res.candidates);
        }

        String phone = res.singleMatch.phoneNumber;
        if (!isValidDialableNumber(phone)) {
            return ValidationResult.invalid("Resolved contact does not have a valid phone number.");
        }

        Map<String, String> params = new LinkedHashMap<>();
        params.put("displayName", res.singleMatch.displayName);
        params.put("phoneNumber", phone);

        if (type == ActionType.DRAFT_SMS || type == ActionType.DRAFT_WHATSAPP) {
            String body = proposal.parameters.get("messageBody");
            if (body == null || body.trim().isEmpty()) {
                return ValidationResult.clarification("What message would you like to draft?", null);
            }
            params.put("messageBody", body.trim());
        }

        return ValidationResult.valid(new ValidatedAction(
                type, tier, res.singleMatch.displayName, params, nowMs, 120_000L));
    }

    private ValidationResult validateAndroidSettings(ActionProposal proposal, ConfirmationTier tier, long nowMs) {
        String key = proposal.parameters.get("settingsKey");
        if (key == null || key.trim().isEmpty()) {
            key = proposal.targetLabel;
        }
        String norm = key != null ? key.trim().toUpperCase(Locale.US) : "";
        if (!ALLOWED_SETTINGS_KEYS.contains(norm)) {
            return ValidationResult.unsupported("Unsupported Android settings page: " + norm);
        }
        if ("NOTIFICATIONS".equals(norm) && platformBridge.getAndroidSdkInt() < 26) {
            return ValidationResult.unsupported("App notification settings require Android 8.0+ (API 26).");
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("settingsKey", norm);
        return ValidationResult.valid(new ValidatedAction(
                ActionType.OPEN_ANDROID_SETTINGS, tier, norm, params, nowMs, 120_000L));
    }

    private ValidationResult validateCreateAlarm(ActionProposal proposal, ConfirmationTier tier, long nowMs) {
        String hourStr = proposal.parameters.get("alarmHour");
        String minStr = proposal.parameters.get("alarmMinute");
        if (hourStr == null || minStr == null) {
            return ValidationResult.invalid("Alarm hour and minute are required.");
        }
        int hour;
        int minute;
        try {
            hour = Integer.parseInt(hourStr.trim());
            minute = Integer.parseInt(minStr.trim());
        } catch (NumberFormatException ex) {
            return ValidationResult.invalid("Invalid alarm time format.");
        }
        if (hour < 0 || hour > 23 || minute < 0 || minute > 59) {
            return ValidationResult.invalid("Alarm hour/minute out of valid range.");
        }
        String label = proposal.parameters.get("alarmLabel");
        Map<String, String> params = new LinkedHashMap<>();
        params.put("alarmHour", String.valueOf(hour));
        params.put("alarmMinute", String.valueOf(minute));
        params.put("alarmLabel", label != null ? label.trim() : "ZEZ Assistant Alarm");
        return ValidationResult.valid(new ValidatedAction(
                ActionType.CREATE_ALARM, tier, String.format(Locale.US, "%02d:%02d", hour, minute),
                params, nowMs, 120_000L));
    }

    private static boolean isValidDialableNumber(String number) {
        if (number == null || number.trim().isEmpty()) return false;
        String stripped = number.replaceAll("[\\s\\-()]+", "");
        return stripped.matches("\\+?[0-9]{3,16}");
    }
}

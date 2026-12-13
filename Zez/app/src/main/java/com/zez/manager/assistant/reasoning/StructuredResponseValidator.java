package com.zez.manager.assistant.reasoning;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Validates and sanitizes untrusted JSON output from a local LLM runtime.
 * Prevents prompt-injected policy bypasses and strips any model-invented trusted system data.
 */
public final class StructuredResponseValidator {
    private static final Set<String> FORBIDDEN_TRUSTED_KEYS = new HashSet<>(Arrays.asList(
            "contactid", "contact_id",
            "phonenumber", "phone_number",
            "packagename", "package_name",
            "filepath", "file_path",
            "permission", "permissions",
            "executeimmediately", "execute_immediately",
            "shellcommand", "shell_command",
            "runtimeexec", "runtime_exec"
    ));

    private StructuredResponseValidator() {}

    public static AssistantResponse parseAndValidate(String rawOutput, AssistantLanguage fallbackLanguage) {
        AssistantLanguage defaultLang = fallbackLanguage != null ? fallbackLanguage : AssistantLanguage.UNKNOWN;
        if (rawOutput == null || rawOutput.trim().isEmpty()) {
            return AssistantResponse.invalidModelOutput("Model returned empty output.", defaultLang);
        }

        String cleaned = stripOptionalCodeFence(rawOutput.trim());
        JsonObject root;
        try {
            JsonElement parsed = JsonParser.parseString(cleaned);
            if (!parsed.isJsonObject()) {
                return AssistantResponse.invalidModelOutput("Model output is not a JSON object.", defaultLang);
            }
            root = parsed.getAsJsonObject();
        } catch (JsonSyntaxException | IllegalStateException ex) {
            return AssistantResponse.invalidModelOutput("Malformed JSON from model.", defaultLang);
        }

        String statusStr = getString(root, "status");
        if (statusStr == null || statusStr.isEmpty()) {
            return AssistantResponse.invalidModelOutput("Missing response status.", defaultLang);
        }

        ResponseStatus status;
        try {
            status = ResponseStatus.valueOf(statusStr.trim().toUpperCase(Locale.US));
        } catch (IllegalArgumentException ex) {
            return AssistantResponse.invalidModelOutput("Unsupported response status: " + statusStr, defaultLang);
        }

        if (status != ResponseStatus.CONVERSATION
                && status != ResponseStatus.CLARIFICATION
                && status != ResponseStatus.SAFE_REFUSAL
                && status != ResponseStatus.PROPOSED_ACTION) {
            return AssistantResponse.invalidModelOutput("Disallowed model response status: " + status, defaultLang);
        }

        String replyText = getString(root, "replyText");
        if (replyText == null) {
            replyText = "";
        }

        AssistantLanguage lang = AssistantLanguage.fromTag(getString(root, "language"));
        if (lang == AssistantLanguage.UNKNOWN) {
            lang = defaultLang;
        }

        if (status == ResponseStatus.CONVERSATION) {
            if (replyText.trim().isEmpty()) {
                return AssistantResponse.invalidModelOutput("Conversation response has empty replyText.", lang);
            }
            return AssistantResponse.conversation(replyText.trim(), lang);
        }

        if (status == ResponseStatus.SAFE_REFUSAL) {
            String safeText = replyText.trim().isEmpty()
                    ? "I cannot perform that request safely."
                    : replyText.trim();
            return AssistantResponse.safeRefusal(safeText, lang);
        }

        JsonObject proposalObj = root.has("proposal") && root.get("proposal").isJsonObject()
                ? root.getAsJsonObject("proposal")
                : null;
        if (proposalObj == null) {
            return AssistantResponse.invalidModelOutput("Action or clarification status requires proposal object.", lang);
        }

        ActionProposal proposal = parseProposal(proposalObj, status == ResponseStatus.CLARIFICATION);
        if (proposal == null) {
            return AssistantResponse.invalidModelOutput("Invalid action proposal fields.", lang);
        }

        if (status == ResponseStatus.CLARIFICATION) {
            String prompt = !replyText.trim().isEmpty() ? replyText.trim() : proposal.clarificationPrompt;
            if (prompt.isEmpty()) {
                return AssistantResponse.invalidModelOutput("Clarification requires prompt text.", lang);
            }
            return AssistantResponse.clarification(prompt, lang, proposal);
        }

        if (replyText.trim().isEmpty()) {
            return AssistantResponse.invalidModelOutput("Proposed action requires replyText explanation.", lang);
        }
        return AssistantResponse.proposedAction(replyText.trim(), lang, proposal);
    }

    private static ActionProposal parseProposal(JsonObject obj, boolean isClarification) {
        String intentStr = getString(obj, "intentType");
        if (intentStr == null || intentStr.trim().isEmpty()) {
            return null;
        }
        IntentType intentType;
        try {
            intentType = IntentType.valueOf(intentStr.trim().toUpperCase(Locale.US));
        } catch (IllegalArgumentException ex) {
            return null;
        }

        String targetLabel = getString(obj, "targetLabel");
        Map<String, String> safeParams = sanitizeParameters(
                obj.has("parameters") && obj.get("parameters").isJsonObject()
                        ? obj.getAsJsonObject("parameters")
                        : null);

        double confidence = 0.5;
        if (obj.has("confidence") && obj.get("confidence").isJsonPrimitive()
                && obj.get("confidence").getAsJsonPrimitive().isNumber()) {
            confidence = obj.get("confidence").getAsDouble();
        }

        boolean clarificationNeeded = isClarification
                || (obj.has("clarificationNeeded") && obj.get("clarificationNeeded").isJsonPrimitive()
                && obj.get("clarificationNeeded").getAsBoolean());
        String clarificationPrompt = getString(obj, "clarificationPrompt");
        String unsupportedReason = getString(obj, "unsupportedReason");

        // Enforce application confirmation policy regardless of model output
        boolean requiresConfirmation = requiresAppPolicyConfirmation(intentType)
                || (obj.has("requiresUserConfirmation") && obj.get("requiresUserConfirmation").isJsonPrimitive()
                && obj.get("requiresUserConfirmation").getAsBoolean());

        return new ActionProposal(
                intentType,
                targetLabel,
                safeParams,
                confidence,
                clarificationNeeded,
                clarificationPrompt,
                requiresConfirmation,
                unsupportedReason);
    }

    private static boolean requiresAppPolicyConfirmation(IntentType type) {
        return type == IntentType.OPEN_APP
                || type == IntentType.CALL_CONTACT
                || type == IntentType.DRAFT_MESSAGE
                || type == IntentType.CHANGE_SETTING;
    }

    private static Map<String, String> sanitizeParameters(JsonObject paramsObj) {
        Map<String, String> out = new LinkedHashMap<>();
        if (paramsObj == null) {
            return out;
        }
        for (Map.Entry<String, JsonElement> entry : paramsObj.entrySet()) {
            String key = entry.getKey();
            if (key == null) continue;
            String normalizedKey = key.trim().toLowerCase(Locale.US);
            if (FORBIDDEN_TRUSTED_KEYS.contains(normalizedKey)) {
                continue;
            }
            JsonElement val = entry.getValue();
            if (val != null && val.isJsonPrimitive()) {
                out.put(key.trim(), val.getAsString());
            }
        }
        return out;
    }

    private static String getString(JsonObject obj, String key) {
        if (!obj.has(key)) return null;
        JsonElement el = obj.get(key);
        if (el == null || !el.isJsonPrimitive()) return null;
        return el.getAsString();
    }

    private static String stripOptionalCodeFence(String text) {
        if (!text.startsWith("```")) {
            return text;
        }
        int firstNewline = text.indexOf('\n');
        int lastFence = text.lastIndexOf("```");
        if (firstNewline > 0 && lastFence > firstNewline) {
            return text.substring(firstNewline + 1, lastFence).trim();
        }
        return text;
    }
}

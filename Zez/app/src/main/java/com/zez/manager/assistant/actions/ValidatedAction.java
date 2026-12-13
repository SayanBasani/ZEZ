package com.zez.manager.assistant.actions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Immutable validated action bound to exact parameters and a deterministic hash.
 * Any modification to action parameters produces a different hash and invalidates confirmation.
 */
public final class ValidatedAction {
    public final ActionType actionType;
    public final ConfirmationTier confirmationTier;
    public final String resolvedTarget;
    public final Map<String, String> validatedParameters;
    public final long createdAtMs;
    public final long ttlMs;
    public final String actionHash;

    public ValidatedAction(
            ActionType actionType,
            ConfirmationTier confirmationTier,
            String resolvedTarget,
            Map<String, String> validatedParameters,
            long createdAtMs,
            long ttlMs) {
        this.actionType = actionType;
        this.confirmationTier = confirmationTier;
        this.resolvedTarget = resolvedTarget != null ? resolvedTarget : "";
        this.validatedParameters = validatedParameters != null
                ? Collections.unmodifiableMap(new LinkedHashMap<>(validatedParameters))
                : Collections.emptyMap();
        this.createdAtMs = createdAtMs;
        this.ttlMs = ttlMs > 0L ? ttlMs : 120_000L;
        this.actionHash = computeHash(this.actionType, this.resolvedTarget, this.validatedParameters);
    }

    public boolean requiresConfirmation() {
        return confirmationTier != ConfirmationTier.LOW_IMPACT_SAFE;
    }

    public boolean isStale(long nowMs) {
        return nowMs < createdAtMs || (nowMs - createdAtMs) > ttlMs;
    }

    private static String computeHash(ActionType type, String target, Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        sb.append(type != null ? type.name() : "NULL").append('|').append(target).append('|');
        TreeMap<String, String> sorted = new TreeMap<>(params);
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            sb.append(e.getKey()).append('=').append(e.getValue()).append(';');
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            return sb.toString();
        }
    }
}

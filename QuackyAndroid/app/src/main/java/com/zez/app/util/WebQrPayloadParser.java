package com.zez.app.util;

import java.net.URLDecoder;

/**
 * Pure Java parser for Quacky Web QR pairing payloads (`quacky://link?cid=<uuid>&n=<nonce>`).
 * Kept free of Android framework dependencies for fast JVM unit testing.
 */
public final class WebQrPayloadParser {

    public static final class QrPairChallenge {
        public final String challengeId;
        public final String nonce;

        public QrPairChallenge(String challengeId, String nonce) {
            this.challengeId = challengeId;
            this.nonce = nonce;
        }
    }

    private WebQrPayloadParser() {}

    public static QrPairChallenge parse(String rawQr) {
        if (rawQr == null) return null;
        String trimmed = rawQr.trim();
        if (!trimmed.startsWith("quacky://link?") && !trimmed.startsWith("quacky://link/?")) {
            return null;
        }
        int qIdx = trimmed.indexOf('?');
        if (qIdx < 0 || qIdx >= trimmed.length() - 1) return null;
        String query = trimmed.substring(qIdx + 1);
        String cid = null;
        String nonce = null;
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            String k = pair.substring(0, eq);
            String v = pair.substring(eq + 1);
            try {
                v = URLDecoder.decode(v, "UTF-8");
            } catch (Exception ignored) {}
            if ("cid".equals(k)) cid = v.trim();
            else if ("n".equals(k)) nonce = v.trim();
        }
        if (cid == null || nonce == null || nonce.length() < 8) return null;
        if (!cid.matches("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")) {
            return null;
        }
        return new QrPairChallenge(cid, nonce);
    }
}

package com.zez.app.util;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import java.net.URLDecoder;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Pure Java parser & pixel decoder for Quacky Web QR pairing payloads (`quacky://link?cid=<uuid>&n=<nonce>`).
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

    /**
     * Decodes a QR code string from ARGB pixels using ZXing. Returns null if no QR code is detected.
     */
    public static String decodeQrFromArgbPixels(int[] pixels, int width, int height) {
        if (pixels == null || width <= 0 || height <= 0 || pixels.length < width * height) {
            return null;
        }
        try {
            RGBLuminanceSource source = new RGBLuminanceSource(width, height, pixels);
            BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(source));
            MultiFormatReader reader = new MultiFormatReader();
            Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
            hints.put(DecodeHintType.POSSIBLE_FORMATS, Collections.singletonList(BarcodeFormat.QR_CODE));
            hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
            reader.setHints(hints);
            Result result = reader.decode(bitmap);
            return result != null ? result.getText() : null;
        } catch (Exception ignored) {
            return null;
        }
    }
}

package com.zez.app.util;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.LuminanceSource;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeWriter;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class WebQrLoginTest {

    @Test
    public void parseWebQrPayload_acceptsValidQuackyLinkAndDecodesParameters() {
        String cid = "550e8400-e29b-41d4-a716-446655440000";
        String nonce = "AbCdEfGhIjKlMnOpQrStUv";
        WebQrPayloadParser.QrPairChallenge parsed = WebQrPayloadParser.parse(
                "quacky://link?cid=" + cid + "&n=" + nonce
        );
        assertNotNull(parsed);
        assertEquals(cid, parsed.challengeId);
        assertEquals(nonce, parsed.nonce);
    }

    @Test
    public void parseWebQrPayload_rejectsInvalidOrNonQuackyPayloads() {
        assertNull(WebQrPayloadParser.parse(null));
        assertNull(WebQrPayloadParser.parse(""));
        assertNull(WebQrPayloadParser.parse("https://example.com/link?cid=550e8400-e29b-41d4-a716-446655440000&n=AbCdEfGhIj"));
        assertNull(WebQrPayloadParser.parse("quacky://link?cid=not-a-uuid&n=AbCdEfGhIj"));
        assertNull(WebQrPayloadParser.parse("quacky://link?cid=550e8400-e29b-41d4-a716-446655440000&n=short"));
    }

    @Test
    public void zxingCore_roundTripsQuackyQrPayloadCleanly() throws Exception {
        String payload = "quacky://link?cid=550e8400-e29b-41d4-a716-446655440000&n=AbCdEfGhIjKlMnOp1234";
        BitMatrix matrix = new QRCodeWriter().encode(payload, com.google.zxing.BarcodeFormat.QR_CODE, 240, 240);
        int w = matrix.getWidth();
        int h = matrix.getHeight();
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                pixels[y * w + x] = matrix.get(x, y) ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        LuminanceSource src = new RGBLuminanceSource(w, h, pixels);
        Result decoded = new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(src)));
        assertEquals(payload, decoded.getText());
        WebQrPayloadParser.QrPairChallenge challenge = WebQrPayloadParser.parse(decoded.getText());
        assertNotNull(challenge);
        assertEquals("550e8400-e29b-41d4-a716-446655440000", challenge.challengeId);
    }

    @Test
    public void decodeQrFromArgbPixels_roundTripsAndRejectsEmptyOrInvalidImages() throws Exception {
        String payload = "quacky://link?cid=550e8400-e29b-41d4-a716-446655440000&n=XyZ123456789AbCd";
        BitMatrix matrix = new QRCodeWriter().encode(payload, com.google.zxing.BarcodeFormat.QR_CODE, 220, 220);
        int w = matrix.getWidth();
        int h = matrix.getHeight();
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                pixels[y * w + x] = matrix.get(x, y) ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        String decoded = WebQrPayloadParser.decodeQrFromArgbPixels(pixels, w, h);
        assertEquals(payload, decoded);
        assertNotNull(WebQrPayloadParser.parse(decoded));

        // Blank white image returns null safely without throwing
        int[] blank = new int[64 * 64];
        java.util.Arrays.fill(blank, 0xFFFFFFFF);
        assertNull(WebQrPayloadParser.decodeQrFromArgbPixels(blank, 64, 64));
        assertNull(WebQrPayloadParser.decodeQrFromArgbPixels(null, 0, 0));
    }
}

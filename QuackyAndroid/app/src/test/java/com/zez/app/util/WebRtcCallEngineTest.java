package com.zez.app.util;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WebRtcCallEngineTest {

    @Test
    public void parseIceConfigJson_parsesTurnAndIncludesDefaultStunFallback() {
        String json = "{"
                + "\"iceTransportPolicy\":\"all\","
                + "\"iceServers\":["
                + "  {\"urls\":[\"turn:turn.example.com:3478\",\"turns:turn.example.com:5349\"],\"username\":\"quack\",\"credential\":\"secret\"},"
                + "  {\"urls\":\"https://invalid.example.com/not-ice\"}"
                + "]"
                + "}";

        WebRtcCallEngine.ParsedIceConfig parsed = WebRtcCallEngine.parseIceConfigJson(json);
        assertFalse(parsed.relayOnly);
        assertEquals(2, parsed.servers.size());

        WebRtcCallEngine.IceServerConfig turn = parsed.servers.get(0);
        assertEquals(2, turn.urls.size());
        assertEquals("quack", turn.username);
        assertEquals("secret", turn.credential);

        WebRtcCallEngine.IceServerConfig stun = parsed.servers.get(1);
        assertTrue(stun.urls.contains("stun:stun.l.google.com:19302"));
        assertTrue(stun.urls.contains("stun:stun.cloudflare.com:3478"));
    }

    @Test
    public void parseIceConfigJson_handlesMalformedAndRelayPolicyGracefully() {
        WebRtcCallEngine.ParsedIceConfig bad = WebRtcCallEngine.parseIceConfigJson("{not-valid-json");
        assertFalse(bad.relayOnly);
        assertEquals(1, bad.servers.size());

        WebRtcCallEngine.ParsedIceConfig relay = WebRtcCallEngine.parseIceConfigJson("{\"iceTransportPolicy\":\"relay\"}");
        assertTrue(relay.relayOnly);
        assertEquals(1, relay.servers.size());
    }

    @Test
    public void chooseBestCaptureSize_prefers720pWithinBounds() {
        List<int[]> formats = Arrays.asList(
                new int[]{320, 240},
                new int[]{640, 480},
                new int[]{1280, 720},
                new int[]{1920, 1080}
        );
        int[] chosen = WebRtcCallEngine.chooseBestCaptureSize(formats);
        assertEquals(1280, chosen[0]);
        assertEquals(720, chosen[1]);

        int[] fallback = WebRtcCallEngine.chooseBestCaptureSize(Collections.emptyList());
        assertEquals(640, fallback[0]);
        assertEquals(480, fallback[1]);
    }

    @Test
    public void isValidIceUri_validatesSchemesStrictly() {
        assertTrue(WebRtcCallEngine.isValidIceUri("stun:stun.l.google.com:19302"));
        assertTrue(WebRtcCallEngine.isValidIceUri("turns:relay.example.com:5349?transport=tcp"));
        assertFalse(WebRtcCallEngine.isValidIceUri("https://example.com"));
        assertFalse(WebRtcCallEngine.isValidIceUri(null));
    }
}

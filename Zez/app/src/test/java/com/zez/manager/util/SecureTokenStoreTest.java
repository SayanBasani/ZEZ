package com.zez.manager.util;

import org.junit.Test;
import static org.junit.Assert.*;

public class SecureTokenStoreTest {
    @Test
    public void decryptRejectsPlaintextOrMalformedPayloads() {
        assertNull(SecureTokenStore.decrypt(null));
        assertNull(SecureTokenStore.decrypt("plain-legacy-token"));
        assertNull(SecureTokenStore.decrypt("enc_v1:malformed"));
    }
}

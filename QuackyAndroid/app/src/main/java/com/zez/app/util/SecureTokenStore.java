package com.zez.app.util;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Hardware-backed AndroidKeyStore AES-GCM protector for device tokens stored in SharedPreferences.
 * Transparently migrates legacy plaintext tokens on first read without breaking existing sessions.
 */
public final class SecureTokenStore {

    private static final String KEY_ALIAS = "zez_device_token_aes_v1";
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String PREFIX = "enc_v1:";
    private static final int GCM_TAG_BITS = 128;

    private SecureTokenStore() {}

    public static void saveToken(SharedPreferences prefs, String key, String plainToken) {
        if (prefs == null || key == null) return;
        if (plainToken == null || plainToken.isEmpty()) {
            prefs.edit().remove(key).apply();
            return;
        }
        String encrypted = encrypt(plainToken);
        prefs.edit().putString(key, encrypted != null ? encrypted : plainToken).apply();
    }

    public static String readToken(SharedPreferences prefs, String key) {
        if (prefs == null || key == null) return null;
        String stored = prefs.getString(key, null);
        if (stored == null || stored.isEmpty()) return null;

        if (!stored.startsWith(PREFIX)) {
            // Migrate legacy plaintext token in-place without invalidating session
            String migrated = encrypt(stored);
            if (migrated != null) {
                prefs.edit().putString(key, migrated).apply();
            }
            return stored;
        }
        return decrypt(stored);
    }

    private static SecretKey getOrCreateKey() throws Exception {
        KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE);
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            KeyStore.Entry entry = ks.getEntry(KEY_ALIAS, null);
            if (entry instanceof KeyStore.SecretKeyEntry) {
                return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
            }
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
        kg.init(new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
        )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }

    static String encrypt(String plain) {
        try {
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] ct = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return PREFIX
                    + Base64.encodeToString(iv, Base64.NO_WRAP)
                    + ":"
                    + Base64.encodeToString(ct, Base64.NO_WRAP);
        } catch (Throwable ignored) {
            // Fallback when AndroidKeyStore is unavailable (e.g. JVM unit tests)
            return null;
        }
    }

    static String decrypt(String encoded) {
        try {
            if (encoded == null || !encoded.startsWith(PREFIX)) return null;
            String rest = encoded.substring(PREFIX.length());
            int sep = rest.indexOf(':');
            if (sep <= 0) return null;
            byte[] iv = Base64.decode(rest.substring(0, sep), Base64.NO_WRAP);
            byte[] ct = Base64.decode(rest.substring(sep + 1), Base64.NO_WRAP);
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] pt = cipher.doFinal(ct);
            return new String(pt, StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return null;
        }
    }
}

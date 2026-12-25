package dev.entrynav2.miniaa;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Keep the root password encrypted with a key that stays in Android Keystore. */
final class SavedPassword {
    private static final String KEY_ALIAS = "mini-aa-ssh-password";
    private static final String KEY_IV = "password_iv";
    private static final String KEY_DATA = "password_data";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int TAG_BITS = 128;

    private SavedPassword() {}

    static String load(SharedPreferences prefs) {
        final String iv = prefs.getString(KEY_IV, null);
        final String data = prefs.getString(KEY_DATA, null);
        if (iv == null || data == null) {
            return null;
        }
        try {
            final Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    key(),
                    new GCMParameterSpec(TAG_BITS, Base64.decode(iv, Base64.NO_WRAP)));
            final byte[] plain = cipher.doFinal(Base64.decode(data, Base64.NO_WRAP));
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            clear(prefs);
            return null;
        }
    }

    static boolean save(SharedPreferences prefs, String password) {
        if (password.isEmpty()) {
            clear(prefs);
            return true;
        }
        try {
            final Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key());
            final byte[] encrypted = cipher.doFinal(password.getBytes(StandardCharsets.UTF_8));
            return prefs.edit()
                    .putString(KEY_IV, Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                    .putString(KEY_DATA, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                    .commit();
        } catch (Exception e) {
            clear(prefs);
            return false;
        }
    }

    static void clear(SharedPreferences prefs) {
        prefs.edit().remove(KEY_IV).remove(KEY_DATA).apply();
    }

    private static SecretKey key() throws Exception {
        final KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        final Key key = keyStore.getKey(KEY_ALIAS, null);
        if (key instanceof SecretKey) {
            return (SecretKey) key;
        }
        final KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(
                        KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }
}

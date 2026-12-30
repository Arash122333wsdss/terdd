package com.voltex.hub;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.security.SecureRandom;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public class PinCrypto {
    private static final String PREFS = "voltex_sec_prefs";
    private static final String KEY_HASH = "pin_hash";
    private static final String KEY_SALT = "pin_salt";
    private static final int ITERATIONS = 10000;
    private static final int KEY_LENGTH = 256;

    public static void ensureDefaultPin(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.contains(KEY_HASH)) {
            setPin(context, "1234");
        }
    }

    public static void setPin(Context context, String pin) {
        try {
            byte[] salt = new byte[16];
            new SecureRandom().nextBytes(salt);
            String hash = hash(pin, salt);
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
                    .putString(KEY_HASH, hash)
                    .apply();
        } catch (Exception ignored) {
        }
    }

    public static boolean verifyPin(Context context, String inputPin) {
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String saltStr = prefs.getString(KEY_SALT, null);
            String storedHash = prefs.getString(KEY_HASH, null);
            if (saltStr == null || storedHash == null) return false;
            byte[] salt = Base64.decode(saltStr, Base64.NO_WRAP);
            String candidate = hash(inputPin, salt);
            return storedHash.equals(candidate);
        } catch (Exception e) {
            return false;
        }
    }

    private static String hash(String pin, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, KEY_LENGTH);
        SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
        byte[] bytes = skf.generateSecret(spec).getEncoded();
        return Base64.encodeToString(bytes, Base64.NO_WRAP);
    }
}

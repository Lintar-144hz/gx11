package com.termux.x11.sysint;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

public final class SysIntTokenStore {
    private static final String PREF_FILE = "sysint_security";
    private static final String KEY_TOKEN = "bridge_bearer_token";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final SharedPreferences prefs;

    public SysIntTokenStore(@NonNull Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE);
    }

    @NonNull
    public synchronized String getOrCreateToken() {
        String existing = prefs.getString(KEY_TOKEN, null);
        if (existing != null && existing.length() >= 32) {
            return existing;
        }
        return rotateToken();
    }

    @NonNull
    public synchronized String rotateToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        String token = sb.toString();
        prefs.edit().putString(KEY_TOKEN, token).apply();
        return token;
    }

    public synchronized boolean isValidToken(@Nullable String candidate) {
        if (candidate == null || candidate.isEmpty()) {
            return false;
        }
        String expected = getOrCreateToken();
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                candidate.getBytes(StandardCharsets.UTF_8)
        );
    }
}

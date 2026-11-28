package com.hex.coder;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import java.io.IOException;
import java.security.GeneralSecurityException;

/** Encrypted storage for API keys and provider settings (Android Keystore backed). */
public final class SecureStore {

    private final SharedPreferences prefs;

    public SecureStore(Context context) {
        try {
            MasterKey masterKey = new MasterKey.Builder(context.getApplicationContext())
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();
            prefs = EncryptedSharedPreferences.create(
                    context.getApplicationContext(),
                    "hexcoder_secure",
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("Secure storage unavailable", e);
        }
    }

    public String getProvider() {
        return prefs.getString("provider", "anthropic");
    }

    public String getKey(String providerId) {
        return prefs.getString("key_" + providerId, "");
    }

    public String getModel(String providerId, String fallback) {
        String model = prefs.getString("model_" + providerId, "");
        return model.isEmpty() ? fallback : model;
    }

    public void save(String providerId, String key, String model) {
        prefs.edit()
                .putString("provider", providerId)
                .putString("key_" + providerId, key)
                .putString("model_" + providerId, model)
                .apply();
    }
}

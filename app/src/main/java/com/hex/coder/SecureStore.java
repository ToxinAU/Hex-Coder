package com.hex.coder;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;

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

    public String githubToken() {
        return prefs.getString("gh_token", "");
    }

    public String githubRepo() {
        return prefs.getString("gh_repo", "");
    }

    public String githubBranch() {
        return prefs.getString("gh_branch", "main");
    }

    public void saveGithub(String token, String repo, String branch) {
        prefs.edit().putString("gh_token", token).putString("gh_repo", repo)
                .putString("gh_branch", branch).apply();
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

    /** Custom OpenAI-compatible providers as {id, label, url}. */
    public List<String[]> customProviders() {
        List<String[]> out = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs.getString("custom_providers", "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                out.add(new String[]{o.getString("id"), o.getString("label"), o.getString("url")});
            }
        } catch (JSONException e) {
            // treat as empty
        }
        return out;
    }

    /** Adds a custom provider and returns its id. */
    public String addCustom(String label, String url) {
        String id = "custom" + System.currentTimeMillis();
        JSONArray array = new JSONArray();
        try {
            for (String[] c : customProviders()) {
                array.put(new JSONObject().put("id", c[0]).put("label", c[1]).put("url", c[2]));
            }
            array.put(new JSONObject().put("id", id).put("label", label).put("url", url));
        } catch (JSONException e) {
            return null;
        }
        prefs.edit().putString("custom_providers", array.toString()).apply();
        return id;
    }

    public void removeCustom(String id) {
        JSONArray array = new JSONArray();
        try {
            for (String[] c : customProviders()) {
                if (c[0].equals(id)) continue;
                array.put(new JSONObject().put("id", c[0]).put("label", c[1]).put("url", c[2]));
            }
        } catch (JSONException e) {
            return;
        }
        SharedPreferences.Editor editor = prefs.edit()
                .putString("custom_providers", array.toString())
                .remove("key_" + id)
                .remove("model_" + id);
        if (id.equals(getProvider())) editor.putString("provider", "anthropic");
        editor.apply();
    }

    public void save(String providerId, String key, String model) {
        prefs.edit()
                .putString("provider", providerId)
                .putString("key_" + providerId, key)
                .putString("model_" + providerId, model)
                .apply();
    }
}

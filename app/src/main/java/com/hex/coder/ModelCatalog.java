package com.hex.coder;

import com.hex.coder.ai.Providers;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Asks a provider which models an API key can use. Blocks, so call it off the UI thread. */
final class ModelCatalog {

    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build();

    private ModelCatalog() {
    }

    /** customChatUrl is only used for custom providers (their chat completions URL). */
    static List<String> fetch(String providerId, String customChatUrl, String key) throws IOException {
        Request.Builder request = new Request.Builder();
        String url;
        switch (providerId) {
            case "anthropic":
                url = "https://api.anthropic.com/v1/models?limit=100";
                request.header("x-api-key", key).header("anthropic-version", "2023-06-01");
                break;
            case "openai":
                url = "https://api.openai.com/v1/models";
                request.header("Authorization", "Bearer " + key);
                break;
            case "gemini":
                url = "https://generativelanguage.googleapis.com/v1beta/openai/models";
                request.header("Authorization", "Bearer " + key);
                break;
            case "openrouter":
                url = "https://openrouter.ai/api/v1/models";
                if (!key.isEmpty()) request.header("Authorization", "Bearer " + key);
                break;
            default: {
                String chat = Providers.normalizeUrl(customChatUrl == null ? "" : customChatUrl);
                url = chat.substring(0, chat.length() - "/chat/completions".length()) + "/models";
                if (!key.isEmpty()) request.header("Authorization", "Bearer " + key);
                break;
            }
        }
        try (Response response = CLIENT.newCall(request.url(url).build()).execute()) {
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) {
                throw new IOException("HTTP " + response.code());
            }
            return parse(body.string(), providerId);
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid URL");
        }
    }

    private static List<String> parse(String json, String providerId) throws IOException {
        TreeSet<String> ids = new TreeSet<>();
        try {
            JSONObject root = new JSONObject(json);
            JSONArray array = root.optJSONArray("data");
            if (array == null) array = root.optJSONArray("models");
            if (array == null) throw new IOException("No model list in the answer");
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                String id = item.optString("id", item.optString("name", ""));
                if (id.startsWith("models/")) id = id.substring("models/".length());
                if (id.isEmpty()) continue;
                String lower = id.toLowerCase(Locale.ROOT);
                if (providerId.equals("openai") && (lower.contains("embedding")
                        || lower.contains("whisper") || lower.contains("tts")
                        || lower.contains("dall-e") || lower.contains("moderation"))) {
                    continue;
                }
                ids.add(id);
            }
        } catch (JSONException e) {
            throw new IOException("Unexpected answer from the server");
        }
        List<String> out = new ArrayList<>(ids);
        Collections.sort(out);
        return out;
    }
}

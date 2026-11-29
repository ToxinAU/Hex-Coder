package com.hex.coder.ai;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;

/** Any OpenAI-compatible chat completions endpoint (OpenAI, OpenRouter, Gemini, ...). */
public final class OpenAiCompatProvider extends SseProvider {

    private final String url;

    public OpenAiCompatProvider(String url) {
        this.url = url;
    }

    @Override
    protected Request buildRequest(List<Message> history, String systemPrompt,
                                   String model, String apiKey) throws Exception {
        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "system").put("content", systemPrompt));
        for (Message m : history) {
            messages.put(new JSONObject().put("role", m.role).put("content", m.content));
        }
        JSONObject body = new JSONObject()
                .put("model", model)
                .put("stream", true)
                .put("messages", messages);
        Request.Builder request = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), MediaType.parse("application/json")));
        if (!apiKey.isEmpty()) request.header("Authorization", "Bearer " + apiKey);
        return request.build();
    }

    @Override
    protected String tokenFrom(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        JSONArray choices = o.optJSONArray("choices");
        if (choices == null || choices.length() == 0) return null;
        JSONObject delta = choices.getJSONObject(0).optJSONObject("delta");
        if (delta == null || delta.isNull("content")) return null;
        return delta.optString("content", null);
    }
}

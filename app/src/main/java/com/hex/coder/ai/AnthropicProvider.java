package com.hex.coder.ai;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;

/** Claude via the Anthropic Messages API. */
public final class AnthropicProvider extends SseProvider {

    private static final String URL = "https://api.anthropic.com/v1/messages";

    @Override
    protected Request buildRequest(List<Message> history, String systemPrompt,
                                   String model, String apiKey) throws Exception {
        JSONArray messages = new JSONArray();
        for (Message m : history) {
            messages.put(new JSONObject().put("role", m.role).put("content", m.content));
        }
        JSONObject body = new JSONObject()
                .put("model", model)
                .put("max_tokens", 4096)
                .put("stream", true)
                .put("system", systemPrompt)
                .put("messages", messages);
        return new Request.Builder()
                .url(URL)
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
                .post(RequestBody.create(body.toString(), MediaType.parse("application/json")))
                .build();
    }

    @Override
    protected String tokenFrom(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        String type = o.optString("type");
        if ("error".equals(type)) {
            JSONObject err = o.optJSONObject("error");
            throw new IllegalStateException(err != null ? err.optString("message") : "API error");
        }
        if (!"content_block_delta".equals(type)) return null;
        JSONObject delta = o.optJSONObject("delta");
        if (delta == null || delta.isNull("text")) return null;
        return delta.getString("text");
    }
}

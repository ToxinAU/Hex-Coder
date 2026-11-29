package com.hex.coder.ai;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLException;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSource;

/** Shared server-sent-events streaming logic. Subclasses build the request and parse tokens. */
abstract class SseProvider implements AiProvider {

    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(45, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .build();

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Call call;

    protected abstract Request buildRequest(List<Message> history, String systemPrompt,
                                            String model, String apiKey) throws Exception;

    /** Returns the text chunk contained in one SSE data payload, or null if there is none. */
    protected abstract String tokenFrom(String json) throws Exception;

    @Override
    public void stream(List<Message> history, String systemPrompt, String model,
                       String apiKey, StreamCallback cb) {
        Request request;
        try {
            request = buildRequest(history, systemPrompt, model, apiKey);
        } catch (Exception e) {
            cb.onError(String.valueOf(e.getMessage()));
            return;
        }
        Call c = CLIENT.newCall(request);
        call = c;
        c.enqueue(new okhttp3.Callback() {
            @Override
            public void onFailure(Call c, IOException e) {
                if (!c.isCanceled()) postError(cb, describe(e));
            }

            @Override
            public void onResponse(Call c, Response response) {
                try (ResponseBody body = response.body()) {
                    if (!response.isSuccessful()) {
                        String text = body != null ? body.string() : "";
                        postError(cb, "HTTP " + response.code() + ": " + errorMessage(text));
                        return;
                    }
                    if (body == null) {
                        postError(cb, "Empty response");
                        return;
                    }
                    BufferedSource source = body.source();
                    String line;
                    while ((line = source.readUtf8Line()) != null) {
                        if (!line.startsWith("data:")) continue;
                        String data = line.substring(5).trim();
                        if (data.isEmpty() || data.equals("[DONE]")) continue;
                        String token = tokenFrom(data);
                        if (token != null && !token.isEmpty()) {
                            main.post(() -> cb.onToken(token));
                        }
                    }
                    main.post(cb::onDone);
                } catch (Exception e) {
                    if (!c.isCanceled()) postError(cb, describe(e));
                }
            }
        });
    }

    @Override
    public void cancel() {
        Call c = call;
        if (c != null) c.cancel();
    }

    /** Turns a network exception into a sentence a person can act on. */
    private static String describe(Exception e) {
        if (e instanceof SocketTimeoutException) {
            return "The request timed out. Check your internet connection or VPN and try again.";
        }
        if (e instanceof UnknownHostException) {
            return "Cannot reach the server. Check your internet connection and the provider URL.";
        }
        if (e instanceof ConnectException) {
            return "Could not connect to the server. Check the provider URL and your connection.";
        }
        if (e instanceof SSLException) {
            return "The secure connection failed. Check the URL and your phone's date and time.";
        }
        String message = e.getMessage();
        String lower = message == null ? "" : message.toLowerCase();
        if (e instanceof SocketException || lower.contains("abort") || lower.contains("reset")
                || lower.contains("broken pipe") || lower.contains("unexpected end of stream")
                || lower.contains("connection closed") || lower.contains("stream was reset")) {
            return "The connection was interrupted. This usually happens when the phone sleeps or "
                    + "changes network. The app retries by itself; for long tasks allow background "
                    + "activity in More, Settings.";
        }
        return message == null || message.isEmpty() ? e.getClass().getSimpleName() : message;
    }

    /** Pulls the readable message out of a JSON error body (OpenAI, Gemini, Anthropic styles). */
    private static String errorMessage(String body) {
        try {
            Object parsed = new JSONTokener(body).nextValue();
            JSONObject obj = null;
            if (parsed instanceof JSONArray && ((JSONArray) parsed).length() > 0) {
                obj = ((JSONArray) parsed).optJSONObject(0);
            } else if (parsed instanceof JSONObject) {
                obj = (JSONObject) parsed;
            }
            if (obj != null) {
                JSONObject err = obj.optJSONObject("error");
                if (err != null && !err.optString("message").isEmpty()) return err.optString("message");
                if (!obj.optString("message").isEmpty()) return obj.optString("message");
                if (obj.opt("error") instanceof String) return obj.getString("error");
            }
        } catch (JSONException ignored) {
            // not JSON, use the text
        }
        String text = body.trim();
        return text.length() > 300 ? text.substring(0, 300) : text;
    }

    private void postError(StreamCallback cb, String message) {
        main.post(() -> cb.onError(message == null ? "Unknown error" : message));
    }
}

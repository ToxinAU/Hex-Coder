package com.hex.coder.ai;

import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSource;

/** Shared server-sent-events streaming logic. Subclasses build the request and parse tokens. */
abstract class SseProvider implements AiProvider {

    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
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
                if (!c.isCanceled()) postError(cb, e.getMessage());
            }

            @Override
            public void onResponse(Call c, Response response) {
                try (ResponseBody body = response.body()) {
                    if (!response.isSuccessful()) {
                        String text = body != null ? body.string() : "";
                        if (text.length() > 400) text = text.substring(0, 400);
                        postError(cb, "HTTP " + response.code() + " " + text);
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
                    if (!c.isCanceled()) postError(cb, e.getMessage());
                }
            }
        });
    }

    @Override
    public void cancel() {
        Call c = call;
        if (c != null) c.cancel();
    }

    private void postError(StreamCallback cb, String message) {
        main.post(() -> cb.onError(message == null ? "Unknown error" : message));
    }
}

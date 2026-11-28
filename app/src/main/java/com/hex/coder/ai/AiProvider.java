package com.hex.coder.ai;

import java.util.List;

/** A chat-completion backend that streams its reply token by token. */
public interface AiProvider {

    /** All callbacks are delivered on the main thread. */
    interface StreamCallback {
        void onToken(String token);

        void onDone();

        void onError(String message);
    }

    void stream(List<Message> history, String systemPrompt, String model,
                String apiKey, StreamCallback callback);

    void cancel();
}

package com.hex.coder;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.hex.coder.ai.AiProvider;
import com.hex.coder.ai.Message;
import com.hex.coder.ai.Providers;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    private static final String SYSTEM_PROMPT =
            "You are Hex Coder, an AI coding assistant inside an Android app. Be concise. "
                    + "Put code in fenced blocks and start each block with a comment naming "
                    + "the file, for example // index.html.";

    private final List<Message> history = new ArrayList<>();
    private LinearLayout messages;
    private ScrollView scroll;
    private EditText input;
    private MaterialButton sendButton;
    private SecureStore store;
    private AiProvider provider;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        messages = findViewById(R.id.messages);
        scroll = findViewById(R.id.scroll);
        input = findViewById(R.id.input);
        sendButton = findViewById(R.id.btnSend);
        store = new SecureStore(this);

        findViewById(R.id.btnSettings).setOnClickListener(
                v -> startActivity(new Intent(this, SettingsActivity.class)));
        sendButton.setOnClickListener(v -> {
            if (busy) {
                if (provider != null) provider.cancel();
            } else {
                send();
            }
        });
    }

    private void send() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return;

        String providerId = store.getProvider();
        String key = store.getKey(providerId);
        if (key.isEmpty()) {
            Toast.makeText(this, "Add your API key first", Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        Providers.Info info = Providers.get(providerId);
        String model = store.getModel(providerId, info.defaultModel);

        input.setText("");
        history.add(new Message("user", text));
        addBubble(text, true);
        Reply reply = new Reply(addBubble("…", false), text);
        setBusy(true);

        provider = info.create();
        provider.stream(new ArrayList<>(history), SYSTEM_PROMPT, model, key, reply);
    }

    /** Collects one streamed assistant reply and updates its bubble. */
    private final class Reply implements AiProvider.StreamCallback {
        private final TextView view;
        private final String prompt;
        private final StringBuilder buffer = new StringBuilder();
        private boolean finished;

        Reply(TextView view, String prompt) {
            this.view = view;
            this.prompt = prompt;
        }

        @Override
        public void onToken(String token) {
            if (finished) return;
            buffer.append(token);
            view.setText(buffer);
            scrollToBottom();
        }

        @Override
        public void onDone() {
            finish(null);
        }

        @Override
        public void onError(String message) {
            finish(message);
        }

        private void finish(String error) {
            if (finished) return;
            finished = true;
            if (buffer.length() > 0) {
                history.add(new Message("assistant", buffer.toString()));
                if (error != null) view.append("\n\n[" + error + "]");
            } else if (error != null) {
                // Nothing was produced: drop the question so the user can retry it.
                history.remove(history.size() - 1);
                view.setText("Error: " + error);
                input.setText(prompt);
            } else {
                history.remove(history.size() - 1);
                view.setText("(no reply)");
            }
            setBusy(false);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (provider != null) provider.cancel();
    }

    private void setBusy(boolean value) {
        busy = value;
        sendButton.setText(value ? "Stop" : "Send");
    }

    private TextView addBubble(String text, boolean user) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(15);
        tv.setTextIsSelectable(true);
        tv.setTextColor(getColor(user ? R.color.bubble_user_text : R.color.text));
        tv.setBackgroundResource(user ? R.drawable.bubble_user : R.drawable.bubble_ai);
        int pad = dp(12);
        tv.setPadding(pad, pad, pad, pad);
        tv.setMaxWidth(dp(560));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = user ? Gravity.END : Gravity.START;
        lp.topMargin = dp(8);
        messages.addView(tv, lp);
        scrollToBottom();
        return tv;
    }

    private void scrollToBottom() {
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

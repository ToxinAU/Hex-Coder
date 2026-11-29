package com.hex.coder;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.hex.coder.ai.AiProvider;
import com.hex.coder.ai.Message;
import com.hex.coder.ai.Providers;

import org.json.JSONException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends AppCompatActivity {

    private static final String SYSTEM_PROMPT =
            "You are Hex Coder, an AI coding assistant inside an Android app. Be concise. "
                    + "Put code in fenced blocks and start each block with a comment naming "
                    + "the file, for example // index.html. For web pages, write self-contained "
                    + "HTML, CSS and JavaScript that runs without any build step. "
                    + "The user's project files are listed below. When you create or change a file, "
                    + "output the COMPLETE new content of that file in a fenced code block whose "
                    + "first line is a comment with the file path. Never output partial files. "
                    + "If you need to see a file whose content is not included, reply with ONLY "
                    + "lines of the form '@read path/to/file' (one per line) and nothing else; the "
                    + "app will send you those files.";
    private static final String AGENT_PROMPT =
            "AGENT MODE: you work like an autonomous coding agent inside the user's project and "
                    + "may take many steps. Your file changes are applied automatically. Tools, one "
                    + "per line, never inside code blocks: "
                    + "(1) create or fully replace a file: a fenced code block whose first line is a "
                    + "comment with the path, containing the COMPLETE file; "
                    + "(2) change part of a file: '@edit path/to/file', then '<<<<<<< SEARCH', the exact "
                    + "existing text (enough lines to be unique), '=======', the new text, "
                    + "'>>>>>>> REPLACE' (repeat the @edit line for every change); "
                    + "(3) '@delete path', '@move from to', '@mkdir path'; "
                    + "(4) look around: '@read path', '@list' or '@list folder', '@search text'; "
                    + "(5) '@run path' runs a .py, .js or .php file (30 s limit) and returns its output. "
                    + "After each step you get the results and continue on your own. For a big task "
                    + "start with a short numbered plan, then do the steps. Do not ask for permission, "
                    + "just do the work. When the whole task is finished, put a line containing only "
                    + "@done at the end of your reply, after a short summary.";
    private static final int CONTEXT_CHARS = 40000;
    private static final int MAX_AUTO_READS = 3;
    private static final int MAX_RESUMES = 8;
    private static final int MAX_AGENT_STEPS = 25;
    private static final int MAX_READ_CHARS = 60000;
    private static final Pattern READ_LINE = Pattern.compile("^@read\\s+(\\S.*)$");

    private static final String[] SUGGESTIONS = {
            "A todo app in HTML, CSS and JavaScript",
            "A landing page for my portfolio",
            "A calculator with a clean dark theme"
    };

    private static final Pattern INLINE = Pattern.compile("`([^`\\n]+)`|\\*\\*([^*\\n]+)\\*\\*");

    private final List<Message> history = new ArrayList<>();
    private LinearLayout messages;
    private ScrollView scroll;
    private View emptyState;
    private EditText input;
    private ImageButton sendButton;
    private SecureStore store;
    private ProjectStore projects;
    private TextView projectLabel;
    private AiProvider provider;
    private Reply active;
    private boolean busy;
    private int resumes;
    private int agentSteps;
    private int agentGen;
    private long lastCheckpoint;
    private final Handler retryHandler = new Handler(Looper.getMainLooper());
    private int autoReads;
    private String lastUserPrompt = "";
    private ChatStore chats;
    private SharedPreferences uiPrefs;
    private boolean agent;
    private TextView btnAgent;
    private View keyButton;
    private TextView agentHint;
    private String chatId;

    private final ActivityResultLauncher<Intent> historyLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
                if (r.getResultCode() != RESULT_OK || r.getData() == null) return;
                String id = r.getData().getStringExtra(HistoryActivity.EXTRA_ID);
                if (id != null) loadChat(id);
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        messages = findViewById(R.id.messages);
        scroll = findViewById(R.id.scroll);
        emptyState = findViewById(R.id.emptyState);
        projectLabel = findViewById(R.id.projectLabel);
        input = findViewById(R.id.input);
        sendButton = findViewById(R.id.btnSend);
        store = new SecureStore(this);
        projects = new ProjectStore(this);
        chats = new ChatStore(this);
        setupAgentChip();
        keyButton = findViewById(R.id.btnAddKey);
        keyButton.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));

        findViewById(R.id.btnNew).setOnClickListener(v -> newChat());
        findViewById(R.id.btnFiles).setOnClickListener(
                v -> startActivity(new Intent(this, FilesActivity.class)));
        findViewById(R.id.btnMore).setOnClickListener(v -> {
            PopupMenu menu = new PopupMenu(this, v);
            menu.getMenu().add(0, 4, 0, "Regenerate last reply");
            menu.getMenu().add(0, 1, 1, "History");
            menu.getMenu().add(0, 2, 2, "Settings");
            menu.getMenu().add(0, 3, 3, "Runtimes");
            menu.setOnMenuItemClickListener(item -> {
                switch (item.getItemId()) {
                    case 4:
                        regenerate();
                        break;
                    case 1:
                        historyLauncher.launch(new Intent(this, HistoryActivity.class));
                        break;
                    case 2:
                        startActivity(new Intent(this, SettingsActivity.class));
                        break;
                    default:
                        startActivity(new Intent(this, RuntimesActivity.class));
                        break;
                }
                return true;
            });
            menu.show();
        });
        sendButton.setOnClickListener(v -> {
            if (busy) {
                stop();
            } else {
                send();
            }
        });
        buildSuggestions();
    }

    @Override
    protected void onResume() {
        super.onResume();
        String providerId = store.getProvider();
        Providers.Info info = Providers.get(providerId, store.customProviders());
        projectLabel.setText(projects.current() + "  \u00b7  "
                + store.getModel(providerId, info.defaultModel));
        keyButton.setVisibility(store.getKey(providerId).isEmpty() && !info.custom
                ? View.VISIBLE : View.GONE);
        updateAgentChip();
    }

    private void setupAgentChip() {
        uiPrefs = getSharedPreferences("hexcoder", MODE_PRIVATE);
        agent = uiPrefs.getBoolean("agent", false);
        btnAgent = findViewById(R.id.btnAgent);
        agentHint = findViewById(R.id.agentHint);
        btnAgent.setOnClickListener(v -> {
            if (agent) {
                setAgent(false);
            } else if (uiPrefs.getBoolean("agent_seen", false)) {
                setAgent(true);
            } else {
                new AlertDialog.Builder(this)
                        .setTitle("Turn on Agent mode?")
                        .setMessage("The AI will create, edit and delete files in the current "
                                + "project (" + projects.current() + ") on its own. Every reply "
                                + "shows what changed and has an Undo button.")
                        .setPositiveButton("Turn on", (d, w) -> {
                            uiPrefs.edit().putBoolean("agent_seen", true).apply();
                            setAgent(true);
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        });
        updateAgentChip();
    }

    private void setAgent(boolean on) {
        agent = on;
        uiPrefs.edit().putBoolean("agent", on).apply();
        updateAgentChip();
        if (on) askBackground();
    }

    /** Offers the background permission once, so long agent tasks survive a sleeping screen. */
    private void askBackground() {
        if (Battery.isAllowed(this) || uiPrefs.getBoolean("battery_asked", false)) return;
        uiPrefs.edit().putBoolean("battery_asked", true).apply();
        new AlertDialog.Builder(this)
                .setTitle("Keep working in the background?")
                .setMessage("Android can cut the connection when the screen is off, which stops long "
                        + "agent tasks. Allow Hex Coder to run in the background so they keep going.")
                .setPositiveButton("Allow", (d, w) -> Battery.request(this))
                .setNegativeButton("Not now", null)
                .show();
    }

    private void updateAgentChip() {
        if (btnAgent == null) return;
        btnAgent.setBackgroundResource(agent ? R.drawable.chip_on_bg : R.drawable.input_bg);
        btnAgent.setTextColor(getColor(agent ? R.color.bubble_user_text : R.color.text));
        btnAgent.setText(agent ? "Agent on" : "Agent off");
        agentHint.setText(agent ? "Edits files in " + projects.current() + " automatically"
                : "Turn on to let the AI edit your files");
    }

    private void buildSuggestions() {
        LinearLayout box = findViewById(R.id.suggestions);
        for (String suggestion : SUGGESTIONS) {
            TextView chip = new TextView(this);
            chip.setText(suggestion);
            chip.setTextSize(14);
            chip.setTextColor(getColor(R.color.text));
            chip.setBackgroundResource(R.drawable.input_bg);
            chip.setPadding(dp(14), dp(12), dp(14), dp(12));
            chip.setOnClickListener(v -> {
                input.setText(suggestion);
                input.setSelection(suggestion.length());
                input.requestFocus();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(8);
            box.addView(chip, lp);
        }
    }

    private void newChat() {
        stop();
        chatId = null;
        history.clear();
        messages.removeAllViews();
        emptyState.setVisibility(View.VISIBLE);
    }

    private void stop() {
        agentGen++;
        retryHandler.removeCallbacksAndMessages(null);
        if (provider != null) provider.cancel();
        if (active != null) {
            active.finish(null);
        } else if (busy) {
            setBusy(false);
        }
    }

    private void send() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return;

        String providerId = store.getProvider();
        Providers.Info chosen = Providers.get(providerId, store.customProviders());
        String key = store.getKey(providerId);
        if (key.isEmpty() && !chosen.custom) {
            Toast.makeText(this, "Add your API key first", Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        if (store.getModel(providerId, chosen.defaultModel).isEmpty()) {
            Toast.makeText(this, "Set a model name first", Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }

        emptyState.setVisibility(View.GONE);
        input.setText("");
        autoReads = 0;
        resumes = 0;
        agentSteps = 0;
        lastUserPrompt = text;
        history.add(new Message("user", text));
        if (chatId == null) chatId = String.valueOf(System.currentTimeMillis());
        saveChat();
        messages.addView(newBubble(text, true), bubbleParams(true));
        startStream(text);
    }

    private void saveChat() {
        saveChat(null);
    }

    /** Saves the chat. partial is an unfinished AI reply, kept as a checkpoint. */
    private void saveChat(String partial) {
        if (chatId == null || history.isEmpty()) return;
        String title = "Chat";
        for (Message m : history) {
            if (m.role.equals("user") && !isInternal(m.content)) {
                title = m.content.replace('\n', ' ').trim();
                break;
            }
        }
        if (title.length() > 60) title = title.substring(0, 60) + "…";
        List<Message> toSave = history;
        if (partial != null && !partial.isEmpty()) {
            toSave = new ArrayList<>(history);
            toSave.add(new Message("assistant", partial));
        }
        try {
            chats.save(chatId, title, toSave);
        } catch (IOException | JSONException e) {
            // history is a convenience, never block the chat on it
        }
    }

    private void loadChat(String id) {
        stop();
        List<Message> loaded;
        try {
            loaded = chats.load(id);
        } catch (IOException | JSONException e) {
            Toast.makeText(this, "Could not open this chat", Toast.LENGTH_SHORT).show();
            return;
        }
        history.clear();
        history.addAll(loaded);
        renderHistory();
        chatId = id;
    }

    /** Rebuilds the chat screen from the history. */
    private void renderHistory() {
        messages.removeAllViews();
        emptyState.setVisibility(history.isEmpty() ? View.VISIBLE : View.GONE);
        for (Message m : history) {
            if (m.role.equals("user")) {
                if (isInternal(m.content)) continue;
                lastUserPrompt = m.content;
                messages.addView(newBubble(m.content, true), bubbleParams(true));
            } else {
                List<String> reads = parseReads(m.content);
                if (reads != null) {
                    messages.addView(newBubble("Reading " + TextUtils.join(", ", reads) + "…", false),
                            bubbleParams(false));
                } else {
                    insertAssistant(m.content, messages.getChildCount());
                }
            }
        }
        scrollToBottom();
    }

    /** Drops the last AI reply and asks again. */
    private void regenerate() {
        if (busy) return;
        int lastUser = -1;
        for (int i = history.size() - 1; i >= 0; i--) {
            Message m = history.get(i);
            if (m.role.equals("user") && !isInternal(m.content)) {
                lastUser = i;
                break;
            }
        }
        if (lastUser < 0) {
            Toast.makeText(this, "Nothing to regenerate yet", Toast.LENGTH_SHORT).show();
            return;
        }
        while (history.size() > lastUser + 1) history.remove(history.size() - 1);
        lastUserPrompt = history.get(lastUser).content;
        autoReads = 0;
        resumes = 0;
        agentSteps = 0;
        renderHistory();
        startStream(lastUserPrompt);
    }

    /** Sends the current history to the AI and streams the reply into a new bubble. */
    private void startStream(String prompt) {
        String providerId = store.getProvider();
        Providers.Info info = Providers.get(providerId, store.customProviders());
        String key = store.getKey(providerId);
        String model = store.getModel(providerId, info.defaultModel);

        TextView streaming = newBubble("…", false);
        messages.addView(streaming, bubbleParams(false));
        scrollToBottom();

        active = new Reply(streaming, prompt);
        setBusy(true);
        provider = info.create();
        String system = SYSTEM_PROMPT + (agent ? " " + AGENT_PROMPT : "") + "\n\n"
                + projects.snapshot(projects.current(), CONTEXT_CHARS, lastUserPrompt);
        provider.stream(new ArrayList<>(history), system, model, key, active);
    }

    /** Returns the paths if the whole reply is a list of "@read path" lines, else null. */
    private static List<String> parseReads(String reply) {
        List<String> paths = new ArrayList<>();
        for (String line : reply.trim().split("\\n")) {
            Matcher m = READ_LINE.matcher(line.trim());
            if (!m.matches()) return null;
            paths.add(m.group(1).trim().replace("`", ""));
            if (paths.size() > 8) break;
        }
        return paths.isEmpty() ? null : paths;
    }

    private String readFiles(List<String> paths) {
        StringBuilder sb = new StringBuilder("Requested files:\n");
        String project = projects.current();
        for (String path : paths) {
            sb.append("\n=== ").append(path).append(" ===\n");
            if (!ProjectStore.validFileName(path)) {
                sb.append("(invalid path)\n");
                continue;
            }
            try {
                String content = projects.read(project, path);
                if (content.length() > MAX_READ_CHARS) {
                    content = content.substring(0, MAX_READ_CHARS) + "\n(truncated)";
                }
                sb.append(content).append('\n');
            } catch (IOException e) {
                sb.append("(cannot read: ").append(e.getMessage()).append(")\n");
            }
        }
        return sb.toString();
    }

    /** Collects one streamed assistant reply. While streaming it shows plain text. */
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
            long now = System.currentTimeMillis();
            if (now - lastCheckpoint > 3000) {
                lastCheckpoint = now;
                saveChat(buffer.toString());
            }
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

        void finish(String error) {
            if (finished) return;
            finished = true;
            if (active == this) active = null;
            boolean cutOff = error != null;
            if (buffer.length() > 0) {
                String text = buffer.toString();
                history.add(new Message("assistant", text));
                if (!cutOff && !agent) {
                    List<String> reads = parseReads(text);
                    if (reads != null && autoReads < MAX_AUTO_READS) {
                        autoReads++;
                        view.setText("Reading " + TextUtils.join(", ", reads) + "…");
                        history.add(new Message("user", readFiles(reads)));
                        saveChat();
                        startStream("");
                        return;
                    }
                }
                renderReply(view, text);
                if (cutOff) {
                    messages.addView(newBubble(friendlyError(error), false), bubbleParams(false));
                }
                // Keep everything that was completed, even if the connection broke half way.
                if (agent && runAgent(text, !cutOff)) return;
                if (cutOff && resumeAfterCutOff(error)) return;
            } else {
                if (cutOff && retryEmpty(this, error)) return;
                // Nothing was produced: drop the question so it can be retried.
                history.remove(history.size() - 1);
                if (cutOff) {
                    view.setText(friendlyError(error));
                    if (!prompt.isEmpty()) input.setText(prompt);
                } else {
                    view.setText("(no reply)");
                }
            }
            saveChat();
            setBusy(false);
        }
    }

    private static boolean isRetryable(String error) {
        return !error.startsWith("HTTP 4");
    }

    /** True for messages the app sends on its own, which are not shown as chat bubbles. */
    private static boolean isInternal(String content) {
        return content.startsWith("Requested files:\n")
                || content.startsWith("Agent step results")
                || content.startsWith("Some of your changes could not be applied")
                || content.startsWith("Your previous reply was cut off");
    }

    /** The connection broke before any text arrived: try again in a moment. */
    /** Retries after a growing delay, and waits for the network to come back first. */
    private void scheduleRetry(Runnable action) {
        long delay = Math.min(30000L, 2000L << Math.min(resumes, 4));
        retryHandler.postDelayed(new Runnable() {
            private long waited;

            @Override
            public void run() {
                if (!Net.isOnline(MainActivity.this) && waited < 10 * 60 * 1000L) {
                    waited += 3000;
                    retryHandler.postDelayed(this, 3000);
                    return;
                }
                action.run();
            }
        }, delay);
    }

    private boolean retryEmpty(Reply reply, String error) {
        if (!isRetryable(error) || resumes >= MAX_RESUMES) return false;
        resumes++;
        messages.removeView(reply.view);
        String prompt = reply.prompt;
        scheduleRetry(() -> startStream(prompt));
        return true;
    }

    /** The connection broke mid-reply: ask the AI to continue where it stopped. */
    private boolean resumeAfterCutOff(String error) {
        if (!isRetryable(error) || resumes >= MAX_RESUMES) return false;
        resumes++;
        history.add(new Message("user", "Your previous reply was cut off by a connection problem. "
                + "Continue exactly where you stopped. Do not repeat anything that is already complete."));
        saveChat();
        scheduleRetry(() -> startStream(""));
        return true;
    }

    /** Replaces the streaming bubble with formatted prose bubbles and code cards. */
    private void renderReply(TextView streaming, String reply) {
        int index = messages.indexOfChild(streaming);
        if (index < 0) return;
        messages.removeViewAt(index);
        insertAssistant(reply, index);
    }

    /** Adds prose bubbles and code cards for an assistant reply at the given position. */
    private void insertAssistant(String reply, int index) {
        List<CodeBlocks.Segment> named = new ArrayList<>();
        for (CodeBlocks.Segment seg : CodeBlocks.split(reply)) {
            if (seg.isCode) {
                messages.addView(newCodeCard(seg), index++, codeParams());
                if (seg.name != null) named.add(seg);
            } else {
                String prose = AgentEngine.stripEdits(seg.text).trim();
                if (!prose.isEmpty()) {
                    messages.addView(newBubble(format(prose), false), index++, bubbleParams(false));
                }
            }
        }
        if (named.size() > 1) {
            MaterialButton all = new MaterialButton(this, null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle);
            all.setAllCaps(false);
            all.setText("Save all " + named.size() + " files");
            all.setOnClickListener(v -> {
                List<Change> changes = new ArrayList<>();
                for (CodeBlocks.Segment s : named) changes.add(new Change(s.name, s.text));
                saveWithReview(changes, null);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(8);
            messages.addView(all, index, lp);
        }
        scrollToBottom();
    }

    private View newCodeCard(CodeBlocks.Segment seg) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.code_card);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(2), dp(4), 0);

        boolean editBlock = seg.text.contains("<<<<<<< SEARCH");
        TextView label = new TextView(this);
        label.setText(editBlock ? "edit" : seg.name != null ? seg.name
                : (seg.lang.isEmpty() ? "code" : seg.lang));
        label.setTextSize(12);
        label.setTypeface(Typeface.MONOSPACE);
        label.setTextColor(getColor(R.color.text_secondary));
        header.addView(label, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (!editBlock && seg.name != null && Run.isRunnable(seg.name)) {
            header.addView(newAction("Run", v -> {
                saveWithReview(Collections.singletonList(new Change(seg.name, seg.text)),
                        () -> startActivity(Run.intentFor(this, seg.name)));
            }));
        }
        header.addView(newAction("Copy", v -> copyCode(seg.text)));
        if (!editBlock) header.addView(newAction("Save", v -> saveCode(seg)));
        card.addView(header);

        TextView code = new TextView(this);
        code.setText(seg.text.replaceAll("\\s+$", ""));
        code.setTypeface(Typeface.MONOSPACE);
        code.setTextSize(13);
        code.setTextColor(getColor(R.color.text));
        code.setTextIsSelectable(true);
        code.setPadding(dp(12), dp(4), dp(12), dp(12));
        HorizontalScrollView sideScroll = new HorizontalScrollView(this);
        sideScroll.setHorizontalScrollBarEnabled(false);
        sideScroll.addView(code);
        card.addView(sideScroll);
        return card;
    }

    private TextView newAction(String label, View.OnClickListener listener) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(13);
        tv.setTextColor(getColor(R.color.accent));
        tv.setPadding(dp(10), dp(8), dp(10), dp(8));
        TypedValue out = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, out, true)) {
            tv.setBackgroundResource(out.resourceId);
        }
        tv.setOnClickListener(listener);
        return tv;
    }

    private void copyCode(String code) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("code", code));
            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
        }
    }

    private void saveCode(CodeBlocks.Segment seg) {
        if (seg.name != null) {
            saveWithReview(Collections.singletonList(new Change(seg.name, seg.text)), null);
        } else {
            Dialogs.prompt(this, "File name", "index.html", guessName(seg.lang),
                    name -> saveWithReview(
                            Collections.singletonList(new Change(name, seg.text)), null));
        }
    }

    private static final class Change {
        final String name;
        final String code;

        Change(String name, String code) {
            this.name = name;
            this.code = code;
        }
    }

    /** Saves the files. Files that already exist and would change are shown as a diff first. */
    private void saveWithReview(List<Change> changes, Runnable afterSave) {
        String project = projects.current();
        SpannableStringBuilder diffText = new SpannableStringBuilder();
        int changed = 0;
        for (Change c : changes) {
            if (!ProjectStore.validFileName(c.name)) {
                Toast.makeText(this, "Invalid file name: " + c.name, Toast.LENGTH_SHORT).show();
                return;
            }
            if (!projects.exists(project, c.name)) continue;
            String old;
            try {
                old = projects.read(project, c.name);
            } catch (IOException e) {
                continue;
            }
            if (old.equals(c.code)) continue;
            appendDiff(diffText, c.name, DiffUtil.diff(old, c.code));
            changed++;
        }
        if (changed == 0) {
            writeChanges(changes, afterSave);
            return;
        }

        TextView body = new TextView(this);
        body.setTypeface(Typeface.MONOSPACE);
        body.setTextSize(12);
        body.setTextColor(getColor(R.color.text));
        body.setText(diffText);
        body.setPadding(dp(16), dp(8), dp(16), dp(8));
        HorizontalScrollView side = new HorizontalScrollView(this);
        side.addView(body);
        ScrollView vertical = new ScrollView(this);
        vertical.addView(side);

        new AlertDialog.Builder(this)
                .setTitle(changed == 1 ? "Update this file?" : "Overwrite " + changed + " files?")
                .setView(vertical)
                .setPositiveButton("Apply", (d, w) -> writeChanges(changes, afterSave))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void writeChanges(List<Change> changes, Runnable afterSave) {
        String project = projects.current();
        int saved = 0;
        String last = "";
        for (Change c : changes) {
            try {
                projects.write(project, c.name, c.code);
                saved++;
                last = c.name;
            } catch (IOException e) {
                Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
        if (saved == 0) return;
        Toast.makeText(this, saved == 1 ? "Saved " + last + " in " + project
                : "Saved " + saved + " files in " + project, Toast.LENGTH_SHORT).show();
        if (afterSave != null) afterSave.run();
    }

    private void appendDiff(SpannableStringBuilder sb, String name, DiffUtil.Result r) {
        int start = sb.length();
        sb.append("▸ ").append(name).append("   +").append(String.valueOf(r.added))
                .append(" −").append(String.valueOf(r.removed)).append('\n');
        sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length() - 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        for (String line : r.lines) {
            char kind = line.charAt(0);
            int lineStart = sb.length();
            if (kind == '~') {
                sb.append("  …");
            } else {
                sb.append(kind).append(' ').append(line, 1, line.length());
            }
            int lineEnd = sb.length();
            sb.append('\n');
            if (kind == '+' || kind == '-') {
                int color = getColor(kind == '+' ? R.color.diff_add_bg : R.color.diff_del_bg);
                sb.setSpan(new BackgroundColorSpan(color), lineStart, lineEnd,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        sb.append('\n');
    }

    /** Turns "HTTP 400: message" into advice plus the provider's own message. */
    private static String friendlyError(String error) {
        if (!error.startsWith("HTTP ")) return error;
        String detail = error.contains(": ") ? error.substring(error.indexOf(": ") + 2) : error;
        if (error.startsWith("HTTP 401") || error.startsWith("HTTP 403")) {
            return "The API key was rejected. Check it in More, Settings.\n\n" + detail;
        }
        if (error.startsWith("HTTP 404")) {
            return "Model or endpoint not found. Check the model name and URL in More, Settings.\n\n"
                    + detail;
        }
        if (error.startsWith("HTTP 429")) {
            return "Rate limit or quota reached. Wait a moment or check your plan.\n\n" + detail;
        }
        if (error.startsWith("HTTP 400")) {
            return "The provider rejected this request. A different model may fix it "
                    + "(More, Settings).\n\n" + detail;
        }
        return error;
    }

    private static String guessName(String lang) {
        switch (lang.toLowerCase()) {
            case "html":
                return "index.html";
            case "css":
                return "style.css";
            case "js":
            case "javascript":
                return "script.js";
            case "php":
                return "index.php";
            case "py":
            case "python":
                return "main.py";
            case "json":
                return "data.json";
            default:
                return "";
        }
    }

    /** Minimal markdown: `inline code` and **bold**. */
    private CharSequence format(String text) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        Matcher m = INLINE.matcher(text);
        int last = 0;
        while (m.find()) {
            sb.append(text, last, m.start());
            int start = sb.length();
            if (m.group(1) != null) {
                sb.append(m.group(1));
                sb.setSpan(new TypefaceSpan("monospace"), start, sb.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new BackgroundColorSpan(getColor(R.color.divider)), start, sb.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                sb.append(m.group(2));
                sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            last = m.end();
        }
        sb.append(text, last, text.length());
        return sb;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // A running reply keeps going in the background and is saved when it finishes.
        if (!busy) {
            retryHandler.removeCallbacksAndMessages(null);
            if (provider != null) provider.cancel();
        }
    }

    /**
     * One agent step: carries out the AI's actions, then (when allowed) sends the results back so
     * it continues on its own until it says @done. Returns true if another step was started.
     */
    private boolean runAgent(String reply, boolean allowContinue) {
        AgentEngine.Tools tools = AgentEngine.parseTools(reply);
        List<AgentEngine.Op> ops = AgentEngine.parse(reply);
        if (ops.isEmpty() && !tools.hasObservations()) return false;
        String project = projects.current();
        AgentEngine.Result result = AgentEngine.apply(projects, project, ops);
        result.notes.addAll(tools.labels());
        messages.addView(newAgentCard(project, result), codeParams());
        scrollToBottom();

        boolean needsMore = tools.hasObservations() || !result.failed.isEmpty();
        if (!allowContinue || (tools.done && !needsMore)) return false;
        if (agentSteps >= MAX_AGENT_STEPS) {
            messages.addView(newBubble("Stopped after " + MAX_AGENT_STEPS
                    + " steps. Write \"continue\" to go on.", false), bubbleParams(false));
            return false;
        }
        agentSteps++;
        agentHint.setText("Working\u2026 step " + agentSteps);
        final int gen = agentGen;
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            String observed = tools.hasObservations()
                    ? AgentEngine.observe(app, projects, project, tools) : "";
            String report = AgentEngine.stepReport(projects, project, result, observed);
            runOnUiThread(() -> {
                if (gen != agentGen) return;
                history.add(new Message("user", report));
                saveChat();
                startStream("");
            });
        }, "hexcoder-agent-step").start();
        return true;
    }

    private View newAgentCard(String project, AgentEngine.Result result) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.code_card);
        card.setPadding(dp(12), dp(10), dp(12), dp(4));

        TextView title = new TextView(this);
        title.setTextSize(13);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(getColor(R.color.text));
        String summary;
        if (result.done.isEmpty() && result.failed.isEmpty()) {
            summary = "looking around";
        } else {
            summary = result.done.size() + " change" + (result.done.size() == 1 ? "" : "s");
            if (!result.failed.isEmpty()) summary += ", " + result.failed.size() + " failed";
        }
        title.setText("Agent  \u2022  " + summary);
        card.addView(title);

        for (String note : result.notes) {
            card.addView(agentLine("\u2022 " + note, R.color.text_secondary));
        }
        for (String line : result.done) card.addView(agentLine("\u2713 " + line, R.color.text_secondary));
        for (String line : result.failed) card.addView(agentLine("\u2717 " + line, R.color.danger));

        String runPath = null;
        for (String path : result.touched) {
            if (Run.isRunnable(path)) {
                runPath = path;
                break;
            }
        }
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(4), 0, 0);
        if (!result.undo.isEmpty()) {
            actions.addView(newAction("Undo", v -> {
                result.undo.restore(projects, project);
                title.setText("Agent  \u2022  changes undone");
                card.removeView(actions);
                Toast.makeText(this, "Changes undone", Toast.LENGTH_SHORT).show();
            }));
        }
        if (runPath != null) {
            String path = runPath;
            actions.addView(newAction("Run", v -> startActivity(Run.intentFor(this, path))));
        }
        if (actions.getChildCount() > 0) card.addView(actions);
        return card;
    }

    private TextView agentLine(String text, int colorRes) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setTextColor(getColor(colorRes));
        tv.setPadding(0, dp(3), 0, 0);
        return tv;
    }

    private void setBusy(boolean value) {
        if (value && !busy) WorkService.start(getApplicationContext());
        if (!value && busy) WorkService.stop(getApplicationContext());
        busy = value;
        sendButton.setImageResource(value ? R.drawable.ic_stop : R.drawable.ic_send);
        sendButton.setContentDescription(value ? "Stop" : "Send");
        if (!value) updateAgentChip();
    }

    private TextView newBubble(CharSequence text, boolean user) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(15);
        tv.setLineSpacing(0, 1.1f);
        tv.setTextIsSelectable(true);
        tv.setTextColor(getColor(user ? R.color.bubble_user_text : R.color.text));
        tv.setBackgroundResource(user ? R.drawable.bubble_user : R.drawable.bubble_ai);
        tv.setPadding(dp(14), dp(10), dp(14), dp(10));
        tv.setMaxWidth(Math.min(dp(560),
                (int) (getResources().getDisplayMetrics().widthPixels * 0.86f)));
        return tv;
    }

    private LinearLayout.LayoutParams bubbleParams(boolean user) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = user ? Gravity.END : Gravity.START;
        lp.topMargin = dp(8);
        return lp;
    }

    private LinearLayout.LayoutParams codeParams() {
        int width = Math.min(getResources().getDisplayMetrics().widthPixels - dp(24), dp(720));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                width, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.START;
        lp.topMargin = dp(8);
        return lp;
    }

    private void scrollToBottom() {
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

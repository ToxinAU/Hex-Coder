package com.hex.coder;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.hex.coder.ai.AiProvider;
import com.hex.coder.ai.Message;
import com.hex.coder.ai.Providers;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * An agent run without a chat screen, used by the editor's AI bar. It works like the chat's agent
 * mode: the AI changes files, looks around and runs scripts, step by step, until it says @done.
 * Everything is reported through the Listener on the main thread.
 */
final class AgentSession {

    interface Listener {
        void onStatus(String text);

        /** The AI's own words from a reply (code and tool lines removed). */
        void onMessage(String prose);

        /** A step changed (or tried to change) files. */
        void onStep(AgentEngine.Result result);

        /** The run ended. error is null when the AI finished or the person stopped it. */
        void onFinished(String error);
    }

    private static final int MAX_STEPS = 25;
    private static final int MAX_RETRIES = 5;
    private static final int CONTEXT_CHARS = 40000;
    private static final Pattern TOOL_LINE = Pattern.compile(
            "(?m)^@(read|list|search|run|move|mkdir|done).*$");

    private final Context app;
    private final ProjectStore projects;
    private final SecureStore store;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Message> history = new ArrayList<>();
    private final List<AgentEngine.Result> results = new ArrayList<>();
    private Listener listener;
    private AiProvider provider;
    private boolean running;
    private int steps;
    private int retries;
    private int gen;
    private String project = "";
    private String openFile = "";
    private String hint = "";
    private long lastStatus;

    AgentSession(Context context) {
        app = context.getApplicationContext();
        projects = new ProjectStore(app);
        store = new SecureStore(app);
    }

    void setListener(Listener l) {
        listener = l;
    }

    boolean isRunning() {
        return running;
    }

    boolean hasChanges() {
        for (AgentEngine.Result r : results) {
            if (!r.undo.isEmpty()) return true;
        }
        return false;
    }

    void undoAll() {
        for (int i = results.size() - 1; i >= 0; i--) results.get(i).undo.restore(projects, project);
        results.clear();
    }

    /** Starts a run for the given instruction. openFilePath is the file shown in the editor. */
    void send(String text, String openFilePath) {
        if (running) return;
        String providerId = store.getProvider();
        Providers.Info info = Providers.get(providerId, store.customProviders());
        if (store.getKey(providerId).isEmpty() && !info.custom) {
            if (listener != null) listener.onFinished("Add your API key first (More, Settings).");
            return;
        }
        if (store.getModel(providerId, info.defaultModel).isEmpty()) {
            if (listener != null) listener.onFinished("Pick a model first (tap the model button).");
            return;
        }
        project = projects.current();
        openFile = openFilePath == null ? "" : openFilePath;
        hint = text + " " + openFile;
        history.add(new Message("user", text));
        results.clear();
        steps = 0;
        retries = 0;
        running = true;
        gen++;
        WorkService.start(app);
        status("Thinking\u2026");
        startStream();
    }

    void stop() {
        if (!running) return;
        gen++;
        main.removeCallbacksAndMessages(null);
        if (provider != null) provider.cancel();
        finish(null);
    }

    // ---------- one request ----------

    private void startStream() {
        String providerId = store.getProvider();
        Providers.Info info = Providers.get(providerId, store.customProviders());
        String key = store.getKey(providerId);
        String model = store.getModel(providerId, info.defaultModel);
        final int myGen = gen;
        final StringBuilder buffer = new StringBuilder();
        String system = Prompts.SYSTEM + " " + Prompts.AGENT + " The user is editing the file "
                + openFile + " right now; prefer changing that file.\n\n"
                + projects.snapshot(project, CONTEXT_CHARS, hint);
        provider = info.create();
        provider.stream(new ArrayList<>(history), system, model, key, new AiProvider.StreamCallback() {
            @Override
            public void onToken(String token) {
                if (myGen != gen) return;
                buffer.append(token);
                status("Writing\u2026 " + buffer.length() + " characters");
            }

            @Override
            public void onDone() {
                if (myGen == gen) handleReply(buffer.toString(), null);
            }

            @Override
            public void onError(String message) {
                if (myGen == gen) handleReply(buffer.toString(), message);
            }
        });
    }

    private void handleReply(String text, String error) {
        boolean cutOff = error != null;
        if (!text.isEmpty()) {
            history.add(new Message("assistant", text));
            String prose = prose(text);
            if (!prose.isEmpty() && listener != null) listener.onMessage(prose);
        }

        AgentEngine.Tools tools = AgentEngine.parseTools(text);
        List<AgentEngine.Op> ops = AgentEngine.parse(text);
        AgentEngine.Result result = new AgentEngine.Result();
        if (!ops.isEmpty()) {
            result = AgentEngine.apply(projects, project, ops);
            results.add(result);
            if (listener != null) listener.onStep(result);
        }

        if (cutOff) {
            if (!error.startsWith("HTTP 4") && retries < MAX_RETRIES) {
                retries++;
                if (!text.isEmpty()) {
                    history.add(new Message("user", "Your previous reply was cut off by a connection "
                            + "problem. Continue exactly where you stopped. Do not repeat anything "
                            + "that is already complete."));
                }
                status("Connection lost, retrying\u2026");
                scheduleRetry(this::startStream);
                return;
            }
            finish(friendly(error));
            return;
        }

        boolean needsMore = tools.hasObservations() || !result.failed.isEmpty();
        if (ops.isEmpty() && !tools.hasObservations()) {
            finish(null);
            return;
        }
        if (tools.done && !needsMore) {
            finish(null);
            return;
        }
        if (steps >= MAX_STEPS) {
            finish("Stopped after " + MAX_STEPS + " steps.");
            return;
        }
        steps++;
        status("Step " + steps + "\u2026");
        final int myGen = gen;
        final AgentEngine.Result stepResult = result;
        new Thread(() -> {
            String observed = tools.hasObservations()
                    ? AgentEngine.observe(app, projects, project, tools) : "";
            String report = AgentEngine.stepReport(projects, project, stepResult, observed);
            main.post(() -> {
                if (myGen != gen) return;
                history.add(new Message("user", report));
                startStream();
            });
        }, "hexcoder-session-step").start();
    }

    private void scheduleRetry(Runnable action) {
        long delay = Math.min(30000L, 2000L << Math.min(retries, 4));
        final int myGen = gen;
        main.postDelayed(new Runnable() {
            private long waited;

            @Override
            public void run() {
                if (myGen != gen) return;
                if (!Net.isOnline(app) && waited < 10 * 60 * 1000L) {
                    waited += 3000;
                    main.postDelayed(this, 3000);
                    return;
                }
                action.run();
            }
        }, delay);
    }

    private void finish(String error) {
        running = false;
        WorkService.stop(app);
        if (listener != null) listener.onFinished(error);
    }

    private void status(String text) {
        long now = System.currentTimeMillis();
        if (now - lastStatus < 250) return;
        lastStatus = now;
        if (listener != null) listener.onStatus(text);
    }

    private static String friendly(String error) {
        if (!error.startsWith("HTTP ")) return error;
        String detail = error.contains(": ") ? error.substring(error.indexOf(": ") + 2) : error;
        if (error.startsWith("HTTP 401") || error.startsWith("HTTP 403")) {
            return "The API key was rejected. " + detail;
        }
        if (error.startsWith("HTTP 404")) return "Model or endpoint not found. " + detail;
        if (error.startsWith("HTTP 429")) return "Rate limit or quota reached. " + detail;
        return detail;
    }

    /** The AI's words without code blocks, edit blocks and tool lines. */
    static String prose(String reply) {
        StringBuilder sb = new StringBuilder();
        for (CodeBlocks.Segment seg : CodeBlocks.split(reply)) {
            if (!seg.isCode) sb.append(AgentEngine.stripEdits(seg.text)).append('\n');
        }
        return TOOL_LINE.matcher(sb).replaceAll("").trim();
    }
}

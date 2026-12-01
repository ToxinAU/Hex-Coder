package com.hex.coder;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * A small terminal for the current project. Each command runs in the Android shell with the
 * project folder as the working directory; php, node, python and pip work once their runtimes
 * are installed. While a command runs, what you type is sent to it as input.
 */
public class TerminalActivity extends AppCompatActivity {

    private static final int MAX_OUTPUT = 200000;
    private static final int MAX_HISTORY = 30;
    private static final Pattern ANSI = Pattern.compile("\u001B\\[[;?\\d]*[A-Za-z]");
    private static final String HELP = "Commands: cd <folder>, clear, history, exit, help.\n"
            + "Anything else runs in the Android shell (ls, cat, cp, mv, rm, mkdir, grep, ...).\n"
            + "php, node, python and pip work when their runtime is installed (More, Runtimes).\n"
            + "While a program runs, what you type is sent to it as input.\n\n";

    private TextView output;
    private TextView prompt;
    private ScrollView scroll;
    private EditText input;
    private View btnStop;
    private SharedPreferences prefs;
    private File root;
    private File cwd;
    private volatile Process process;
    private volatile boolean running;
    private boolean destroyed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_terminal);
        Ui.bindBack(this);

        output = findViewById(R.id.termOutput);
        prompt = findViewById(R.id.termPrompt);
        scroll = findViewById(R.id.termScroll);
        input = findViewById(R.id.termInput);
        btnStop = findViewById(R.id.btnTermStop);
        prefs = getSharedPreferences("hexcoder", MODE_PRIVATE);

        ProjectStore store = new ProjectStore(this);
        root = store.projectDir(store.current());
        cwd = root;
        RuntimeEnv.installShims(this);

        RuntimeManager runtimes = new RuntimeManager(this);
        StringBuilder installed = new StringBuilder();
        for (String id : new String[]{"php", "node", "python"}) {
            String version = runtimes.installedVersion(id);
            if (version != null) installed.append(installed.length() > 0 ? ", " : "")
                    .append(id).append(' ').append(version);
        }
        append("Hex Coder terminal  \u2022  project " + store.current() + "\n"
                + (installed.length() == 0 ? "No runtimes installed yet (More, Runtimes).\n"
                : "Runtimes: " + installed + "\n")
                + "Type help for the commands.\n\n");
        updatePrompt();

        findViewById(R.id.btnTermSend).setOnClickListener(v -> submit());
        input.setOnEditorActionListener((v, actionId, event) -> {
            submit();
            return true;
        });
        btnStop.setOnClickListener(v -> {
            Process p = process;
            if (p != null) p.destroy();
        });
        findViewById(R.id.btnTermClear).setOnClickListener(v -> output.setText(""));
        findViewById(R.id.btnTermHistory).setOnClickListener(v -> showHistory());
    }

    private void submit() {
        String line = input.getText().toString();
        input.setText("");
        if (running) {
            sendInput(line);
        } else if (!line.trim().isEmpty()) {
            run(line.trim());
        }
    }

    private void run(String command) {
        append(prompt.getText() + " " + command + "\n");
        remember(command);
        String[] parts = command.split("\\s+", 2);
        switch (parts[0]) {
            case "clear":
                output.setText("");
                return;
            case "exit":
                finish();
                return;
            case "help":
                append(HELP);
                return;
            case "history":
                for (String h : history()) append("  " + h + "\n");
                return;
            case "cd":
                changeDirectory(parts.length > 1 ? parts[1].trim() : "");
                return;
            default:
                execute(command, parts[0]);
        }
    }

    private void changeDirectory(String arg) {
        if (arg.isEmpty() || arg.equals("~")) {
            cwd = root;
        } else {
            File target = arg.startsWith("/") ? new File(arg) : new File(cwd, arg);
            try {
                target = target.getCanonicalFile();
            } catch (IOException e) {
                append("cd: " + e.getMessage() + "\n");
                return;
            }
            if (target.isDirectory()) {
                cwd = target;
            } else {
                append("cd: no such folder: " + arg + "\n");
            }
        }
        updatePrompt();
    }

    private void execute(String command, String head) {
        setRunning(true);
        final Context app = getApplicationContext();
        new Thread(() -> {
            try {
                if (head.equals("pip") || head.equals("pip3")) {
                    PipManager.ensurePip(app, this::append);
                }
                ProcessBuilder pb = new ProcessBuilder("/system/bin/sh", "-c", command);
                pb.directory(cwd);
                pb.redirectErrorStream(true);
                Map<String, String> env = pb.environment();
                String oldPath = env.get("PATH");
                env.put("PATH", RuntimeEnv.shimDir(app).getAbsolutePath() + ":"
                        + (oldPath == null || oldPath.isEmpty() ? "/system/bin:/system/xbin" : oldPath));
                env.put("HOME", root.getAbsolutePath());
                env.put("TMPDIR", app.getCacheDir().getAbsolutePath());
                env.put("TERM", "dumb");
                Process p = pb.start();
                process = p;
                try (BufferedReader in = new BufferedReader(
                        new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    char[] buf = new char[2048];
                    int n;
                    while ((n = in.read(buf)) != -1) append(new String(buf, 0, n));
                }
                append("[exit " + p.waitFor() + "]\n");
            } catch (IOException e) {
                append("error: " + e.getMessage() + "\n");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            runOnUiThread(() -> {
                process = null;
                setRunning(false);
            });
        }, "hexcoder-terminal").start();
    }

    /** Sends a line to the running program's standard input. */
    private void sendInput(String line) {
        Process p = process;
        if (p == null) return;
        append(line + "\n");
        new Thread(() -> {
            try {
                OutputStream os = p.getOutputStream();
                os.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                os.flush();
            } catch (IOException ignored) {
                // the program has ended
            }
        }, "hexcoder-terminal-input").start();
    }

    private void append(String text) {
        String clean = ANSI.matcher(text.replace("\r\n", "\n").replace("\r", "")).replaceAll("");
        runOnUiThread(() -> {
            if (destroyed) return;
            output.append(clean);
            if (output.length() > MAX_OUTPUT) {
                CharSequence all = output.getText();
                output.setText(all.subSequence(all.length() - MAX_OUTPUT / 2, all.length()));
            }
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    private void setRunning(boolean value) {
        running = value;
        btnStop.setVisibility(value ? View.VISIBLE : View.GONE);
        input.setHint(value ? "input for the program" : "command");
    }

    private void updatePrompt() {
        String text;
        try {
            String base = root.getCanonicalPath();
            String path = cwd.getCanonicalPath();
            if (path.equals(base)) {
                text = "~";
            } else if (path.startsWith(base + File.separator)) {
                text = "~" + path.substring(base.length());
            } else {
                text = path;
            }
        } catch (IOException e) {
            text = cwd.getPath();
        }
        prompt.setText(text + " $");
    }

    // ---------- command history ----------

    private List<String> history() {
        String saved = prefs.getString("terminal_history", "");
        List<String> out = new ArrayList<>();
        if (!saved.isEmpty()) out.addAll(Arrays.asList(saved.split("\n")));
        return out;
    }

    private void remember(String command) {
        List<String> list = history();
        list.remove(command);
        list.add(0, command);
        while (list.size() > MAX_HISTORY) list.remove(list.size() - 1);
        prefs.edit().putString("terminal_history", TextUtilsJoin.join("\n", list)).apply();
    }

    private void showHistory() {
        List<String> list = history();
        if (list.isEmpty()) {
            Toast.makeText(this, "No commands yet", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Command history")
                .setItems(list.toArray(new String[0]), (d, which) -> {
                    input.setText(list.get(which));
                    input.setSelection(input.length());
                })
                .show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        destroyed = true;
        Process p = process;
        if (p != null) p.destroy();
    }

    /** android.text.TextUtils.join, kept local so this file reads on its own. */
    private static final class TextUtilsJoin {
        static String join(String sep, List<String> items) {
            return android.text.TextUtils.join(sep, items);
        }
    }
}

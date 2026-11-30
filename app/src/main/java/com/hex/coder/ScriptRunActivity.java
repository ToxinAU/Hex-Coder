package com.hex.coder;

import android.content.Intent;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Runs a script (Python for now) with an installed runtime and shows its output live. */
public class ScriptRunActivity extends AppCompatActivity {

    public static final String EXTRA_PATH = "path";
    private static final int MAX_OUTPUT_CHARS = 200000;

    private TextView output;
    private ScrollView scroll;
    private ImageButton btnRunStop;
    private EditText stdin;
    private File exe;
    private File home;
    private File workDir;
    private String path;
    private volatile Process process;
    private volatile boolean running;
    private boolean destroyed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_script_run);
        Ui.bindBack(this);

        path = getIntent().getStringExtra(EXTRA_PATH);
        output = findViewById(R.id.output);
        scroll = findViewById(R.id.outputScroll);
        btnRunStop = findViewById(R.id.btnRunStop);
        stdin = findViewById(R.id.stdinInput);
        findViewById(R.id.btnStdin).setOnClickListener(v -> sendInput());
        stdin.setOnEditorActionListener((v, actionId, event) -> {
            sendInput();
            return true;
        });
        ((TextView) findViewById(R.id.scriptTitle)).setText(path);

        ProjectStore store = new ProjectStore(this);
        workDir = store.projectDir(store.current());
        RuntimeManager runtimes = new RuntimeManager(this);
        exe = runtimes.executable("python");
        home = runtimes.home("python");
        if (path == null || exe == null) {
            Toast.makeText(this, "Install the Python runtime first", Toast.LENGTH_LONG).show();
            startActivity(new Intent(this, RuntimesActivity.class));
            finish();
            return;
        }

        btnRunStop.setOnClickListener(v -> {
            if (running) {
                Process p = process;
                if (p != null) p.destroy();
            } else {
                start();
            }
        });
        start();
    }

    private void start() {
        output.setText("");
        setRunning(true);
        new Thread(() -> {
            int code = -1;
            try {
                List<String> command = new ArrayList<>();
                command.add(exe.getAbsolutePath());
                command.add("-u");
                command.add(path);
                ProcessBuilder pb = new ProcessBuilder(command);
                pb.directory(workDir);
                pb.redirectErrorStream(true);
                Map<String, String> env = pb.environment();
                String libs = new File(home, "lib").getAbsolutePath();
                String old = env.get("LD_LIBRARY_PATH");
                env.put("LD_LIBRARY_PATH", old == null || old.isEmpty() ? libs : libs + ":" + old);
                env.put("PYTHONHOME", home.getAbsolutePath());
                env.put("PYTHONDONTWRITEBYTECODE", "1");
                env.put("PYTHONPATH", PipManager.pylibs(getApplicationContext()).getAbsolutePath());
                env.put("HOME", workDir.getAbsolutePath());
                RuntimeEnv.common(env, getApplicationContext(), home);
                Process p = pb.start();
                process = p;
                try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line;
                    while ((line = in.readLine()) != null) append(line + "\n");
                }
                code = p.waitFor();
            } catch (IOException e) {
                append("Could not start: " + e.getMessage() + "\n");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            int finalCode = code;
            append("\n[finished, exit code " + finalCode + "]\n");
            runOnUiThread(() -> {
                setRunning(false);
                offerInstall();
            });
        }, "hexcoder-script").start();
    }

    /** Sends a line to the program's standard input, so input() works. */
    private void sendInput() {
        Process p = process;
        if (p == null || !running) return;
        String text = stdin.getText().toString();
        stdin.setText("");
        append(text + "\n");
        new Thread(() -> {
            try {
                OutputStream os = p.getOutputStream();
                os.write((text + "\n").getBytes(StandardCharsets.UTF_8));
                os.flush();
            } catch (IOException ignored) {
                // the program has already ended
            }
        }, "hexcoder-stdin").start();
    }

    /** A missing Python module is the most common failure: offer to install it with pip. */
    private void offerInstall() {
        String module = PipManager.missingModule(output.getText().toString());
        if (module == null || destroyed) return;
        String pkg = PipManager.pipNameFor(module);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Install " + pkg + "?")
                .setMessage("The script needs the module \"" + module + "\". Install it with pip, "
                        + "then run the script again.")
                .setPositiveButton("Install", (d, w) -> startActivity(
                        new Intent(this, PackagesActivity.class)
                                .putExtra(PackagesActivity.EXTRA_INSTALL, pkg)))
                .setNegativeButton("Not now", null)
                .show();
    }

    private void append(String text) {
        runOnUiThread(() -> {
            if (destroyed) return;
            output.append(text);
            if (output.length() > MAX_OUTPUT_CHARS) {
                CharSequence all = output.getText();
                output.setText(all.subSequence(all.length() - MAX_OUTPUT_CHARS / 2, all.length()));
            }
            scroll.post(() -> scroll.fullScroll(ScrollView.FOCUS_DOWN));
        });
    }

    private void setRunning(boolean value) {
        running = value;
        btnRunStop.setImageResource(value ? R.drawable.ic_stop_text : R.drawable.ic_refresh);
        btnRunStop.setContentDescription(value ? "Stop" : "Run again");
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        destroyed = true;
        Process p = process;
        if (p != null) p.destroy();
    }
}

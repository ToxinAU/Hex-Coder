package com.hex.coder;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Runs the current project in a WebView, served locally (static server, or PHP if installed). */
public class PreviewActivity extends AppCompatActivity {

    public static final String EXTRA_PATH = "path";

    private WebView web;
    private LocalServer staticServer;
    private RuntimeProcess runtimeProcess;
    private TextView console;
    private ScrollView consolePanel;
    private TextView btnConsole;
    private int logCount;
    private boolean destroyed;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_preview);
        Ui.bindBack(this);

        ProjectStore store = new ProjectStore(this);
        String project = store.current();
        List<String> files = store.listFiles(project);
        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (path == null) path = findEntry(files);
        if (path == null) {
            Toast.makeText(this, "Add an index.html first", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        ((TextView) findViewById(R.id.previewTitle)).setText(path);
        console = findViewById(R.id.console);
        consolePanel = findViewById(R.id.consolePanel);
        btnConsole = findViewById(R.id.btnConsole);
        web = findViewById(R.id.web);

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                String source = m.sourceId() == null ? "" : m.sourceId();
                int slash = source.lastIndexOf('/');
                if (slash >= 0) source = source.substring(slash + 1);
                appendLog(m.messageLevel() + "  " + m.message()
                        + (source.isEmpty() ? "" : "  (" + source + ":" + m.lineNumber() + ")"),
                        m.messageLevel() == ConsoleMessage.MessageLevel.ERROR);
                return true;
            }
        });
        findViewById(R.id.btnReload).setOnClickListener(v -> {
            clearLog();
            web.reload();
        });
        btnConsole.setOnClickListener(v -> toggleConsole());

        boolean hasPhp = path.toLowerCase().endsWith(".php");
        for (String f : files) {
            if (f.toLowerCase().endsWith(".php")) hasPhp = true;
        }
        RuntimeManager runtimes = new RuntimeManager(this);
        File php = runtimes.executable("php");
        File node = runtimes.executable("node");
        File docRoot = store.projectDir(project);

        if (isNodeEntry(path)) {
            if (node == null) {
                needRuntime("Node.js");
                return;
            }
            String script = path;
            startRuntime(runtimes.home("node"), docRoot,
                    port -> Arrays.asList(node.getAbsolutePath(), script),
                    new HashMap<>(), "");
        } else if (hasPhp && php != null) {
            Map<String, String> env = new HashMap<>();
            env.put("PHPRC", runtimes.home("php").getAbsolutePath());
            String target = path;
            startRuntime(runtimes.home("php"), docRoot,
                    port -> Arrays.asList(php.getAbsolutePath(), "-S", "127.0.0.1:" + port,
                            "-t", docRoot.getAbsolutePath()),
                    env, target);
        } else if (path.toLowerCase().endsWith(".php")) {
            needRuntime("PHP");
        } else {
            staticServer = new LocalServer(store.projectDir(project));
            try {
                load(staticServer.start(), path);
            } catch (IOException e) {
                Toast.makeText(this, "Cannot start preview server", Toast.LENGTH_LONG).show();
                finish();
            }
        }
    }

    private static boolean isNodeEntry(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        return name.equals("server.js") || name.equals("app.js") || name.equals("index.js");
    }

    private void needRuntime(String name) {
        Toast.makeText(this, "Install the " + name + " runtime first", Toast.LENGTH_LONG).show();
        startActivity(new Intent(this, RuntimesActivity.class));
        finish();
    }

    private void startRuntime(File home, File docRoot, RuntimeProcess.CommandBuilder command,
                              Map<String, String> env, String path) {
        runtimeProcess = new RuntimeProcess();
        appendLog("Starting server…", false);
        new Thread(() -> {
            try {
                int port = runtimeProcess.start(home, docRoot, command, env,
                        line -> runOnUiThread(() -> appendLog(line, false)));
                runOnUiThread(() -> {
                    if (!destroyed) load(port, path);
                });
            } catch (IOException e) {
                runOnUiThread(() -> {
                    if (destroyed) return;
                    Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                    appendLog(String.valueOf(e.getMessage()), true);
                });
            }
        }, "hexcoder-php-start").start();
    }

    private void load(int port, String path) {
        web.loadUrl("http://127.0.0.1:" + port + "/" + path);
    }

    private static String findEntry(List<String> files) {
        if (files.contains("index.html")) return "index.html";
        if (files.contains("index.php")) return "index.php";
        for (String f : files) {
            String n = f.toLowerCase();
            if (n.endsWith(".html") || n.endsWith(".htm")) return f;
        }
        for (String name : new String[]{"server.js", "app.js", "index.js"}) {
            if (files.contains(name)) return name;
        }
        return null;
    }

    private void appendLog(String line, boolean error) {
        console.append(line + "\n");
        logCount++;
        btnConsole.setText("Console (" + logCount + ")");
        if (error) consolePanel.setVisibility(View.VISIBLE);
        consolePanel.post(() -> consolePanel.fullScroll(View.FOCUS_DOWN));
    }

    private void clearLog() {
        console.setText("");
        logCount = 0;
        btnConsole.setText("Console");
    }

    private void toggleConsole() {
        consolePanel.setVisibility(
                consolePanel.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        destroyed = true;
        if (web != null) web.destroy();
        if (staticServer != null) staticServer.stop();
        if (runtimeProcess != null) runtimeProcess.stop();
    }
}

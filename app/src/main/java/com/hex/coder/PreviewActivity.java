package com.hex.coder;

import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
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
import java.util.List;

/**
 * Runs the current project on a local server (static files, PHP or Node) and shows it in a
 * WebView. The address is shown so it can be copied or opened in the phone's browser; the
 * server keeps running in the background until it is stopped.
 */
public class PreviewActivity extends AppCompatActivity implements ServerHost.Listener {

    public static final String EXTRA_PATH = "path";

    private WebView web;
    private TextView console;
    private TextView btnConsole;
    private TextView urlText;
    private TextView lanText;
    private ScrollView consolePanel;
    private int logCount;
    private String loadPath = "";
    private String currentUrl = "";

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
        urlText = findViewById(R.id.urlText);
        lanText = findViewById(R.id.lanText);
        web = findViewById(R.id.web);

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                showUrl(url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                showUrl(url);
            }
        });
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
        findViewById(R.id.btnCopyUrl).setOnClickListener(v -> copy(currentUrl));
        lanText.setOnClickListener(v -> copy(String.valueOf(lanText.getTag())));
        findViewById(R.id.btnOpenBrowser).setOnClickListener(v -> openInBrowser());
        findViewById(R.id.btnStopServer).setOnClickListener(v -> {
            ServerHost.stop(this);
            Toast.makeText(this, "Server stopped", Toast.LENGTH_SHORT).show();
            finish();
        });

        RuntimeManager runtimes = new RuntimeManager(this);
        File php = runtimes.executable("php");
        File node = runtimes.executable("node");
        File docRoot = store.projectDir(project);
        boolean hasPhp = path.toLowerCase().endsWith(".php");
        for (String f : files) {
            if (f.toLowerCase().endsWith(".php")) hasPhp = true;
        }

        ServerHost.Config config;
        if (isNodeEntry(path)) {
            if (node == null) {
                needRuntime("Node.js");
                return;
            }
            config = ServerHost.Config.node(docRoot, node, runtimes.home("node"), path);
            loadPath = "";
        } else if (hasPhp && php != null) {
            config = ServerHost.Config.php(docRoot, php, runtimes.home("php"));
            loadPath = path;
        } else if (path.toLowerCase().endsWith(".php")) {
            needRuntime("PHP");
            return;
        } else {
            config = ServerHost.Config.staticSite(docRoot);
            loadPath = path;
        }

        SharedPreferences prefs = getSharedPreferences("hexcoder", MODE_PRIVATE);
        urlText.setText("Starting server…");
        ServerHost.attach(this);
        ServerHost.start(this, config, prefs.getInt("server_port", 8080),
                prefs.getBoolean("server_lan", false));
    }

    // ---------- ServerHost.Listener ----------

    @Override
    public void onReady(String baseUrl) {
        web.loadUrl(baseUrl + "/" + loadPath);
        String lan = ServerHost.lanUrl();
        if (lan != null) {
            String full = lan + "/" + loadPath;
            lanText.setText("Wi-Fi: " + full + "  (tap to copy)");
            lanText.setTag(full);
            lanText.setVisibility(View.VISIBLE);
        } else {
            lanText.setVisibility(View.GONE);
        }
    }

    @Override
    public void onError(String message) {
        urlText.setText("Server not running");
        appendLog(message, true);
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    @Override
    public void onLog(String line) {
        appendLog(line, false);
    }

    // ---------- helpers ----------

    private void showUrl(String url) {
        if (url == null || !url.startsWith("http")) return;
        currentUrl = url;
        urlText.setText(url);
    }

    private void copy(String text) {
        if (text == null || text.isEmpty() || text.equals("null")) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("url", text));
            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
        }
    }

    private void openInBrowser() {
        if (currentUrl.isEmpty()) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No browser found", Toast.LENGTH_SHORT).show();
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
        ServerHost.detach(this);
        if (web != null) web.destroy();
    }
}

package com.hex.coder;

import android.annotation.SuppressLint;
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

import java.io.IOException;
import java.util.List;

/** Runs the current project in a WebView, served from a local server. */
public class PreviewActivity extends AppCompatActivity {

    public static final String EXTRA_PATH = "path";

    private WebView web;
    private LocalServer server;
    private TextView console;
    private ScrollView consolePanel;
    private TextView btnConsole;
    private int logCount;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_preview);

        ProjectStore store = new ProjectStore(this);
        String project = store.current();
        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (path == null) path = findEntry(store.listFiles(project));
        if (path == null) {
            Toast.makeText(this, "Add an index.html first", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        server = new LocalServer(store.projectDir(project));
        int port;
        try {
            port = server.start();
        } catch (IOException e) {
            Toast.makeText(this, "Cannot start preview server", Toast.LENGTH_LONG).show();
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
                addLog(m);
                return true;
            }
        });

        findViewById(R.id.btnReload).setOnClickListener(v -> {
            clearLog();
            web.reload();
        });
        btnConsole.setOnClickListener(v -> toggleConsole());

        web.loadUrl("http://127.0.0.1:" + port + "/" + path);
    }

    private static String findEntry(List<String> files) {
        if (files.contains("index.html")) return "index.html";
        for (String f : files) {
            String n = f.toLowerCase();
            if (n.endsWith(".html") || n.endsWith(".htm")) return f;
        }
        return null;
    }

    private void addLog(ConsoleMessage m) {
        String source = m.sourceId() == null ? "" : m.sourceId();
        int slash = source.lastIndexOf('/');
        if (slash >= 0) source = source.substring(slash + 1);
        console.append(m.messageLevel() + "  " + m.message()
                + (source.isEmpty() ? "" : "  (" + source + ":" + m.lineNumber() + ")") + "\n");
        logCount++;
        btnConsole.setText("Console (" + logCount + ")");
        if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
            consolePanel.setVisibility(View.VISIBLE);
        }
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
        if (web != null) web.destroy();
        if (server != null) server.stop();
    }
}

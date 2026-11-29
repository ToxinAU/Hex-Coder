package com.hex.coder;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.IOException;

public class EditorActivity extends AppCompatActivity {

    public static final String EXTRA_PATH = "path";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ProjectStore store;
    private String project;
    private String path;
    private EditText editor;
    private TextView gutter;
    private SyntaxHighlighter highlighter;
    private String savedText;
    private int gutterLines = -1;

    private final Runnable highlightTask = () -> highlighter.apply(editor.getText());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_editor);
        Ui.bindBack(this);

        store = new ProjectStore(this);
        project = store.current();
        path = getIntent().getStringExtra(EXTRA_PATH);
        editor = findViewById(R.id.editor);
        gutter = findViewById(R.id.gutter);
        ((TextView) findViewById(R.id.fileTitle)).setText(path);

        try {
            savedText = store.read(project, path);
        } catch (IOException | RuntimeException e) {
            Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        // Lines never wrap: the editor scrolls sideways, so line numbers stay aligned.
        int width = getResources().getDisplayMetrics().widthPixels;
        editor.setMinWidth(width - Math.round(56 * getResources().getDisplayMetrics().density));

        highlighter = new SyntaxHighlighter(this, path);
        if (savedInstanceState == null) editor.setText(savedText);
        highlighter.apply(editor.getText());
        updateGutter(editor.getText());
        editor.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateGutter(s);
                handler.removeCallbacks(highlightTask);
                handler.postDelayed(highlightTask, 250);
            }
        });

        String lower = path.toLowerCase();
        String leaf = lower.substring(lower.lastIndexOf('/') + 1);
        if (lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".php")
                || leaf.equals("server.js") || leaf.equals("app.js") || leaf.equals("index.js")) {
            View run = findViewById(R.id.btnRun);
            run.setVisibility(View.VISIBLE);
            run.setOnClickListener(v -> {
                if (!save()) return;
                Intent intent = new Intent(this, PreviewActivity.class);
                intent.putExtra(PreviewActivity.EXTRA_PATH, path);
                startActivity(intent);
            });
        }

        findViewById(R.id.btnSave).setOnClickListener(v -> {
            if (save()) Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
        });
    }

    private void updateGutter(CharSequence text) {
        int lines = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') lines++;
        }
        if (lines == gutterLines) return;
        gutterLines = lines;
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= lines; i++) {
            if (i > 1) sb.append('\n');
            sb.append(i);
        }
        gutter.setText(sb);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (savedText != null) save();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
    }

    private boolean save() {
        String text = editor.getText().toString();
        if (text.equals(savedText)) return true;
        try {
            store.write(project, path, text);
            savedText = text;
            return true;
        } catch (IOException e) {
            Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return false;
        }
    }
}

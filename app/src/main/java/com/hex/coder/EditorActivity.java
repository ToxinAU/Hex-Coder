package com.hex.coder;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.IOException;

public class EditorActivity extends AppCompatActivity {

    public static final String EXTRA_PATH = "path";

    private ProjectStore store;
    private String project;
    private String path;
    private EditText editor;
    private String savedText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_editor);

        store = new ProjectStore(this);
        project = store.current();
        path = getIntent().getStringExtra(EXTRA_PATH);
        editor = findViewById(R.id.editor);
        ((TextView) findViewById(R.id.fileTitle)).setText(path);

        try {
            savedText = store.read(project, path);
        } catch (IOException | RuntimeException e) {
            Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (savedInstanceState == null) editor.setText(savedText);

        String lower = path.toLowerCase();
        if (lower.endsWith(".html") || lower.endsWith(".htm")) {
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

    @Override
    protected void onPause() {
        super.onPause();
        if (savedText != null) save();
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

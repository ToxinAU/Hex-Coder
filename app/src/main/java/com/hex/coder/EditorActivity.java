package com.hex.coder;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.Selection;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import java.io.IOException;
import java.util.List;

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
    private AgentSession session;
    private boolean agentBusy;
    private int indentAt = -1;
    private boolean applyingIndent;

    private final Runnable highlightTask = () -> highlighter.apply(editor.getText());
    private final Runnable autosaveTask = () -> {
        if (savedText != null && !agentBusy) save();
    };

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
        int textSize = getSharedPreferences("hexcoder", MODE_PRIVATE).getInt("editor_size", 14);
        editor.setTextSize(textSize);
        gutter.setTextSize(textSize);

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
                indentAt = (!applyingIndent && before == 0 && count == 1 && s.charAt(start) == '\n')
                        ? start : -1;
            }

            @Override
            public void afterTextChanged(Editable s) {
                autoIndent(s);
                updateGutter(s);
                handler.removeCallbacks(highlightTask);
                handler.postDelayed(highlightTask, 250);
                handler.removeCallbacks(autosaveTask);
                handler.postDelayed(autosaveTask, 1500);
            }
        });

        String lower = path.toLowerCase();
        if (Run.isRunnable(path)) {
            View run = findViewById(R.id.btnRun);
            run.setVisibility(View.VISIBLE);
            run.setOnClickListener(v -> {
                if (!save()) return;
                startActivity(Run.intentFor(this, path));
            });
        }

        buildSymbolBar();
        setupAgent();
        findViewById(R.id.btnFind).setOnClickListener(v -> showFind());
        findViewById(R.id.btnSave).setOnClickListener(v -> {
            if (save()) Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
        });
    }

    /** After Enter, keeps the previous line's indentation (and adds two spaces after { ( [ :). */
    private void autoIndent(Editable s) {
        if (indentAt < 0 || applyingIndent) return;
        int newline = indentAt;
        indentAt = -1;
        applyingIndent = true;
        try {
            String text = s.toString();
            int lineStart = text.lastIndexOf('\n', newline - 1) + 1;
            StringBuilder indent = new StringBuilder();
            for (int i = lineStart; i < newline; i++) {
                char c = text.charAt(i);
                if (c != ' ' && c != '\t') break;
                indent.append(c);
            }
            char last = newline > 0 ? text.charAt(newline - 1) : ' ';
            if (last == '{' || last == '(' || last == '[' || last == ':') indent.append("  ");
            if (indent.length() > 0) {
                s.insert(newline + 1, indent);
                Selection.setSelection(s, newline + 1 + indent.length());
            }
        } finally {
            applyingIndent = false;
        }
    }

    // ---------- AI bar ----------

    private void setupAgent() {
        SecureStore secure = new SecureStore(this);
        TextView btnModel = findViewById(R.id.btnModel);
        Runnable refreshModel = () -> {
            String providerId = secure.getProvider();
            String model = secure.getModel(providerId,
                    com.hex.coder.ai.Providers.get(providerId, secure.customProviders()).defaultModel);
            int slash = model.lastIndexOf('/');
            btnModel.setText((slash >= 0 ? model.substring(slash + 1) : model) + " \u25be");
        };
        refreshModel.run();
        btnModel.setOnClickListener(v -> ModelPicker.show(this, secure, refreshModel));

        EditText input = findViewById(R.id.agentInput);
        android.widget.ImageButton send = findViewById(R.id.btnAgentSend);
        View statusRow = findViewById(R.id.agentStatusRow);
        TextView status = findViewById(R.id.agentStatus);
        View undo = findViewById(R.id.btnAgentUndo);
        View symbols = findViewById(R.id.symbolWrap);

        // The symbol bar belongs to the editor, so hide it while typing to the AI.
        input.setOnFocusChangeListener((v, hasFocus) ->
                symbols.setVisibility(hasFocus ? View.GONE : View.VISIBLE));

        session = new AgentSession(this);
        session.setListener(new AgentSession.Listener() {
            @Override
            public void onStatus(String text) {
                statusRow.setVisibility(View.VISIBLE);
                status.setText(text);
            }

            @Override
            public void onMessage(String prose) {
                statusRow.setVisibility(View.VISIBLE);
                status.setText(prose);
            }

            @Override
            public void onStep(AgentEngine.Result result) {
                reloadFromDisk();
                StringBuilder sb = new StringBuilder();
                for (String d : result.done) sb.append("\u2713 ").append(d).append('\n');
                for (String f : result.failed) sb.append("\u2717 ").append(f).append('\n');
                statusRow.setVisibility(View.VISIBLE);
                status.setText(sb.toString().trim());
            }

            @Override
            public void onFinished(String error) {
                agentBusy = false;
                send.setImageResource(R.drawable.ic_send);
                reloadFromDisk();
                statusRow.setVisibility(View.VISIBLE);
                if (error != null) status.setText(error);
                undo.setVisibility(session.hasChanges() ? View.VISIBLE : View.GONE);
            }
        });

        undo.setOnClickListener(v -> {
            session.undoAll();
            reloadFromDisk();
            undo.setVisibility(View.GONE);
            status.setText("Changes undone");
        });
        send.setOnClickListener(v -> {
            if (agentBusy) {
                session.stop();
                return;
            }
            String text = input.getText().toString().trim();
            if (text.isEmpty()) return;
            if (!save()) return;
            input.setText("");
            undo.setVisibility(View.GONE);
            agentBusy = true;
            send.setImageResource(R.drawable.ic_stop);
            session.send(text, path);
        });
    }

    /** Shows what the AI wrote: reloads the open file if it changed on disk. */
    private void reloadFromDisk() {
        try {
            String text = store.read(project, path);
            if (text.equals(editor.getText().toString())) {
                savedText = text;
                return;
            }
            int cursor = Math.min(Math.max(editor.getSelectionStart(), 0), text.length());
            editor.setText(text);
            savedText = text;
            editor.setSelection(cursor);
            highlighter.apply(editor.getText());
            updateGutter(editor.getText());
        } catch (IOException e) {
            Toast.makeText(this, "This file was removed or moved by the AI", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    // ---------- symbol bar ----------

    private void buildSymbolBar() {
        LinearLayout bar = findViewById(R.id.symbols);
        addKey(bar, "Undo", () -> editor.onTextContextMenuItem(android.R.id.undo));
        addKey(bar, "Redo", () -> editor.onTextContextMenuItem(android.R.id.redo));
        String[][] keys = {
                {"Tab", "  ", "0"}, {"{ }", "{}", "1"}, {"( )", "()", "1"}, {"[ ]", "[]", "1"},
                {"< >", "<>", "1"}, {"\"", "\"\"", "1"}, {"'", "''", "1"}, {";", ";", "0"},
                {":", ":", "0"}, {"=", "=", "0"}, {"/", "/", "0"}, {"$", "$", "0"}, {"#", "#", "0"},
                {"!", "!", "0"}, {"&", "&", "0"}, {"|", "|", "0"}, {"_", "_", "0"}, {"-", "-", "0"},
                {"+", "+", "0"}, {"*", "*", "0"}, {"\\", "\\", "0"}
        };
        for (String[] key : keys) {
            addKey(bar, key[0], () -> insertText(key[1], Integer.parseInt(key[2])));
        }
    }

    private void addKey(LinearLayout bar, String label, Runnable action) {
        TextView key = new TextView(this);
        key.setText(label);
        key.setTextSize(15);
        key.setTypeface(Typeface.MONOSPACE);
        key.setTextColor(getColor(R.color.text));
        key.setGravity(Gravity.CENTER);
        key.setMinWidth(dp(44));
        key.setPadding(dp(10), 0, dp(10), 0);
        TypedValue out = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, out, true)) {
            key.setBackgroundResource(out.resourceId);
        }
        key.setOnClickListener(v -> action.run());
        bar.addView(key, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
    }

    /** Inserts text at the cursor (replacing a selection); back moves the cursor left afterwards. */
    private void insertText(String text, int back) {
        int a = Math.max(editor.getSelectionStart(), 0);
        int b = Math.max(editor.getSelectionEnd(), 0);
        int start = Math.min(a, b);
        editor.getText().replace(start, Math.max(a, b), text);
        editor.setSelection(start + text.length() - back);
    }

    // ---------- find and replace ----------

    private void showFind() {
        EditText find = new EditText(this);
        find.setHint("Find");
        find.setSingleLine(true);
        EditText replace = new EditText(this);
        replace.setHint("Replace with");
        replace.setSingleLine(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), 0);
        box.addView(find);
        box.addView(replace);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Find and replace")
                .setView(box)
                .setPositiveButton("Find next", null)
                .setNeutralButton("Replace all", null)
                .setNegativeButton("Close", null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(
                v -> findNext(find.getText().toString()));
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(
                v -> replaceAll(find.getText().toString(), replace.getText().toString()));
    }

    private void findNext(String query) {
        if (query.isEmpty()) return;
        String text = editor.getText().toString();
        int from = Math.max(editor.getSelectionEnd(), 0);
        int at = text.indexOf(query, from);
        if (at < 0) at = text.indexOf(query);
        if (at < 0) {
            Toast.makeText(this, "Not found", Toast.LENGTH_SHORT).show();
            return;
        }
        editor.setSelection(at, at + query.length());
        int line = 1;
        for (int i = 0; i < at; i++) {
            if (text.charAt(i) == '\n') line++;
        }
        Toast.makeText(this, "Line " + line, Toast.LENGTH_SHORT).show();
    }

    private void replaceAll(String query, String with) {
        if (query.isEmpty()) return;
        String text = editor.getText().toString();
        int count = 0;
        for (int at = text.indexOf(query); at >= 0; at = text.indexOf(query, at + query.length())) {
            count++;
        }
        if (count == 0) {
            Toast.makeText(this, "Not found", Toast.LENGTH_SHORT).show();
            return;
        }
        editor.setText(text.replace(query, with));
        Toast.makeText(this, "Replaced " + count, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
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
        if (session != null) session.setListener(null);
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

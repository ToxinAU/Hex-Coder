package com.hex.coder;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Install, list and remove Python packages (pip). */
public class PackagesActivity extends AppCompatActivity {

    public static final String EXTRA_INSTALL = "install";

    private static final String[] RECOMMENDED = {"requests", "flask", "beautifulsoup4", "rich",
            "pyyaml", "jinja2", "python-dotenv", "click", "httpx", "colorama"};

    private final List<String[]> installed = new ArrayList<>();
    private final AtomicReference<Process> process = new AtomicReference<>();
    private ArrayAdapter<String[]> adapter;
    private EditText input;
    private MaterialButton btnInstall;
    private TextView logText;
    private ScrollView logScroll;
    private volatile boolean running;
    private boolean destroyed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_packages);
        Ui.bindBack(this);

        input = findViewById(R.id.pkgInput);
        btnInstall = findViewById(R.id.btnInstall);
        logText = findViewById(R.id.logText);
        logScroll = findViewById(R.id.logScroll);
        ListView list = findViewById(R.id.pkgList);
        list.setEmptyView(findViewById(R.id.pkgEmpty));

        adapter = new ArrayAdapter<String[]>(this, R.layout.item_file2, R.id.fileName, installed) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View row = super.getView(position, convertView, parent);
                ((TextView) row.findViewById(R.id.fileName)).setText(installed.get(position)[0]);
                ((TextView) row.findViewById(R.id.fileInfo)).setText(installed.get(position)[1]);
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            String name = installed.get(position)[0];
            new AlertDialog.Builder(this)
                    .setTitle("Remove " + name + "?")
                    .setPositiveButton("Remove", (d, w) -> {
                        Toast.makeText(this, PipManager.uninstall(this, name)
                                ? "Removed " + name : "Could not remove " + name,
                                Toast.LENGTH_SHORT).show();
                        refreshInstalled();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            return true;
        });

        LinearLayout chips = findViewById(R.id.chips);
        for (String name : RECOMMENDED) {
            TextView chip = new TextView(this);
            chip.setText(name);
            chip.setTextSize(13);
            chip.setTextColor(getColor(R.color.text));
            chip.setBackgroundResource(R.drawable.input_bg);
            chip.setPadding(dp(12), dp(6), dp(12), dp(6));
            chip.setOnClickListener(v -> {
                String current = input.getText().toString().trim();
                input.setText(current.isEmpty() ? name : current + " " + name);
                input.setSelection(input.length());
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(8));
            chips.addView(chip, lp);
        }

        btnInstall.setOnClickListener(v -> {
            if (running) {
                Process p = process.get();
                if (p != null) p.destroy();
            } else {
                installFromInput();
            }
        });
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (!running) installFromInput();
            return true;
        });

        ProjectStore store = new ProjectStore(this);
        File req = new File(store.projectDir(store.current()), "requirements.txt");
        View btnReq = findViewById(R.id.btnReq);
        if (req.isFile()) {
            btnReq.setVisibility(View.VISIBLE);
            btnReq.setOnClickListener(v -> {
                if (!running) runPip(PipManager.installArgs(this, null, req));
            });
        }

        refreshInstalled();
        String preset = getIntent().getStringExtra(EXTRA_INSTALL);
        if (preset != null) {
            input.setText(preset);
            installFromInput();
        }
    }

    private void installFromInput() {
        List<String> specs = new ArrayList<>();
        for (String token : input.getText().toString().split("[\\s,]+")) {
            if (token.isEmpty()) continue;
            if (!PipManager.validPackage(token)) {
                Toast.makeText(this, "Not a valid package name: " + token, Toast.LENGTH_SHORT).show();
                return;
            }
            specs.add(token);
        }
        if (specs.isEmpty()) return;
        runPip(PipManager.installArgs(this, specs, null));
    }

    private void runPip(List<String> args) {
        setRunning(true);
        logText.setText("");
        new Thread(() -> {
            try {
                int code = PipManager.runPip(getApplicationContext(), args, this::append, process);
                append("\n" + (code == 0 ? "Done." : "pip stopped with exit code " + code + ".") + "\n");
            } catch (IOException e) {
                append("\n" + e.getMessage() + "\n");
            }
            runOnUiThread(() -> {
                setRunning(false);
                refreshInstalled();
            });
        }, "hexcoder-pip").start();
    }

    private void append(String text) {
        runOnUiThread(() -> {
            if (destroyed) return;
            logText.append(text);
            logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    private void setRunning(boolean value) {
        running = value;
        btnInstall.setText(value ? "Stop" : "Install");
    }

    private void refreshInstalled() {
        installed.clear();
        installed.addAll(PipManager.installed(this));
        adapter.notifyDataSetChanged();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        destroyed = true;
    }
}

package com.hex.coder;

import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;

import java.util.List;

/** Lists the runtimes published in runtimes.json and installs or removes them. */
public class RuntimesActivity extends AppCompatActivity {

    private RuntimeManager manager;
    private LinearLayout list;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_runtimes);
        Ui.bindBack(this);
        manager = new RuntimeManager(this);
        list = findViewById(R.id.runtimeList);
        status = findViewById(R.id.status);

        status.setText("Loading…");
        manager.fetchManifest(new RuntimeManager.ManifestCallback() {
            @Override
            public void onResult(List<RuntimeManager.Info> runtimes) {
                status.setText(runtimes.isEmpty()
                        ? "No runtimes are published yet. On GitHub open Actions, choose \"Build runtimes\" "
                                + "and tap Run workflow, then come back here." : "");
                for (RuntimeManager.Info info : runtimes) addRow(info);
            }

            @Override
            public void onError(String message) {
                status.setText("Could not load the runtime list: " + message);
            }
        });
    }

    private void addRow(RuntimeManager.Info info) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setText(info.name + " " + info.version);
        name.setTextSize(16);
        name.setTextColor(getColor(R.color.text));
        TextView state = new TextView(this);
        state.setTextSize(13);
        state.setTextColor(getColor(R.color.text_secondary));
        text.addView(name);
        text.addView(state);
        row.addView(text, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        MaterialButton button = new MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        button.setAllCaps(false);
        row.addView(button);
        list.addView(row);

        refreshRow(info, state, button);
    }

    private void refreshRow(RuntimeManager.Info info, TextView state, MaterialButton button) {
        String installed = manager.installedVersion(info.id);
        button.setEnabled(true);
        if (installed != null) {
            state.setText("Installed (" + installed + ")");
            button.setText("Remove");
            button.setOnClickListener(v -> {
                manager.uninstall(info.id);
                refreshRow(info, state, button);
            });
        } else {
            state.setText("Not installed");
            button.setText("Install");
            button.setOnClickListener(v -> install(info, state, button));
        }
    }

    private void install(RuntimeManager.Info info, TextView state, MaterialButton button) {
        button.setEnabled(false);
        button.setText("0%");
        manager.install(info, new RuntimeManager.InstallListener() {
            @Override
            public void onProgress(int percent) {
                button.setText(percent + "%");
            }

            @Override
            public void onDone() {
                refreshRow(info, state, button);
            }

            @Override
            public void onError(String message) {
                Toast.makeText(RuntimesActivity.this, message, Toast.LENGTH_LONG).show();
                refreshRow(info, state, button);
            }
        });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

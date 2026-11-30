package com.hex.coder;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;

import com.google.android.material.button.MaterialButton;
import com.hex.coder.ai.Providers;

import java.util.ArrayList;
import java.util.List;

public class SettingsActivity extends AppCompatActivity {

    private SecureStore store;
    private List<Providers.Info> providers;
    private Spinner spinner;
    private EditText etKey;
    private EditText etModel;
    private View btnRemove;
    private EditText etPort;
    private SwitchCompat swLan;
    private MaterialButton btnBattery;
    private SharedPreferences prefs;
    private Spinner spTheme;
    private Spinner spTextSize;
    private static final int[] TEXT_SIZES = {12, 13, 14, 16, 18, 20};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        Ui.bindBack(this);

        store = new SecureStore(this);
        spinner = findViewById(R.id.spProvider);
        etKey = findViewById(R.id.etKey);
        etModel = findViewById(R.id.etModel);
        btnRemove = findViewById(R.id.btnRemoveProvider);
        etPort = findViewById(R.id.etPort);
        btnBattery = findViewById(R.id.btnBattery);
        btnBattery.setOnClickListener(v -> Battery.request(this));
        swLan = findViewById(R.id.swLan);
        prefs = getSharedPreferences("hexcoder", MODE_PRIVATE);
        etPort.setText(String.valueOf(prefs.getInt("server_port", 8080)));
        swLan.setChecked(prefs.getBoolean("server_lan", false));

        spTheme = findViewById(R.id.spTheme);
        spTheme.setAdapter(simpleAdapter(new String[]{"Follow system", "Light", "Dark"}));
        spTheme.setSelection(prefs.getInt("theme", 0));
        spTextSize = findViewById(R.id.spTextSize);
        String[] sizeLabels = new String[TEXT_SIZES.length];
        int sizeIndex = 2;
        for (int i = 0; i < TEXT_SIZES.length; i++) {
            sizeLabels[i] = TEXT_SIZES[i] + " sp";
            if (TEXT_SIZES[i] == prefs.getInt("editor_size", 14)) sizeIndex = i;
        }
        spTextSize.setAdapter(simpleAdapter(sizeLabels));
        spTextSize.setSelection(sizeIndex);

        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                load(providers.get(position));
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        reloadProviders(store.getProvider());

        findViewById(R.id.btnPickModel).setOnClickListener(v -> {
            Providers.Info info = providers.get(spinner.getSelectedItemPosition());
            ModelPicker.pick(this, info, etKey.getText().toString().trim(),
                    ModelPicker.customUrl(store, info.id), model -> etModel.setText(model));
        });
        findViewById(R.id.btnSave).setOnClickListener(v -> save());
        findViewById(R.id.btnRuntimes).setOnClickListener(
                v -> startActivity(new Intent(this, RuntimesActivity.class)));
        findViewById(R.id.btnAddCustom).setOnClickListener(v -> addCustom());
        btnRemove.setOnClickListener(v -> removeCustom());
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean allowed = Battery.isAllowed(this);
        btnBattery.setText(allowed ? "Background activity allowed" : "Allow background activity");
        btnBattery.setEnabled(!allowed);
    }

    private ArrayAdapter<String> simpleAdapter(String[] items) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return adapter;
    }

    private void reloadProviders(String selectId) {
        providers = Providers.all(store.customProviders());
        List<String> labels = new ArrayList<>();
        int selected = 0;
        for (int i = 0; i < providers.size(); i++) {
            labels.add(providers.get(i).label);
            if (providers.get(i).id.equals(selectId)) selected = i;
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(selected);
        load(providers.get(selected));
    }

    private void load(Providers.Info info) {
        etKey.setText(store.getKey(info.id));
        etModel.setText(store.getModel(info.id, info.defaultModel));
        etModel.setHint(info.custom ? "Model name, e.g. llama3" : info.defaultModel);
        etKey.setHint(info.custom ? "Optional for local servers" : "");
        btnRemove.setVisibility(info.custom ? View.VISIBLE : View.GONE);
    }

    private void save() {
        Providers.Info info = providers.get(spinner.getSelectedItemPosition());
        String model = etModel.getText().toString().trim();
        if (model.isEmpty()) model = info.defaultModel;
        if (model.isEmpty()) {
            Toast.makeText(this, "Enter a model name", Toast.LENGTH_SHORT).show();
            return;
        }
        int port;
        try {
            port = Integer.parseInt(etPort.getText().toString().trim());
        } catch (NumberFormatException e) {
            port = 0;
        }
        if (port < 1024 || port > 65535) {
            Toast.makeText(this, "Port must be between 1024 and 65535", Toast.LENGTH_SHORT).show();
            return;
        }
        int theme = spTheme.getSelectedItemPosition();
        prefs.edit().putInt("server_port", port).putBoolean("server_lan", swLan.isChecked())
                .putInt("theme", theme)
                .putInt("editor_size", TEXT_SIZES[spTextSize.getSelectedItemPosition()])
                .apply();
        AppCompatDelegate.setDefaultNightMode(HexApp.nightMode(theme));
        store.save(info.id, etKey.getText().toString().trim(), model);
        Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void addCustom() {
        Dialogs.prompt2(this, "Custom provider (OpenAI-compatible)", "Name, e.g. My server",
                "URL, e.g. https://api.example.com/v1", (name, url) -> {
                    if (!url.startsWith("http://") && !url.startsWith("https://")) {
                        Toast.makeText(this, "The URL must start with http:// or https://",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    String id = store.addCustom(name, url);
                    if (id != null) reloadProviders(id);
                });
    }

    private void removeCustom() {
        Providers.Info info = providers.get(spinner.getSelectedItemPosition());
        if (!info.custom) return;
        new AlertDialog.Builder(this)
                .setTitle("Remove " + info.label + "?")
                .setPositiveButton("Remove", (d, w) -> {
                    store.removeCustom(info.id);
                    reloadProviders(store.getProvider());
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}

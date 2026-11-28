package com.hex.coder;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.hex.coder.ai.Providers;

import java.util.ArrayList;
import java.util.List;

public class SettingsActivity extends AppCompatActivity {

    private SecureStore store;
    private List<Providers.Info> providers;
    private Spinner spinner;
    private EditText etKey;
    private EditText etModel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        store = new SecureStore(this);
        providers = Providers.all();
        spinner = findViewById(R.id.spProvider);
        etKey = findViewById(R.id.etKey);
        etModel = findViewById(R.id.etModel);

        List<String> labels = new ArrayList<>();
        int selected = 0;
        for (int i = 0; i < providers.size(); i++) {
            labels.add(providers.get(i).label);
            if (providers.get(i).id.equals(store.getProvider())) selected = i;
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(selected);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                load(providers.get(position));
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        findViewById(R.id.btnRuntimes).setOnClickListener(
                v -> startActivity(new Intent(this, RuntimesActivity.class)));

        findViewById(R.id.btnSave).setOnClickListener(v -> {
            Providers.Info info = providers.get(spinner.getSelectedItemPosition());
            String model = etModel.getText().toString().trim();
            store.save(info.id, etKey.getText().toString().trim(),
                    model.isEmpty() ? info.defaultModel : model);
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
            finish();
        });
    }

    private void load(Providers.Info info) {
        etKey.setText(store.getKey(info.id));
        etModel.setText(store.getModel(info.id, info.defaultModel));
    }
}

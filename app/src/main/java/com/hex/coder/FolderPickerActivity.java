package com.hex.coder;

import android.content.Intent;
import android.os.Bundle;
import android.os.Environment;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Simple folder browser for the device's shared storage. Returns the chosen path. */
public class FolderPickerActivity extends AppCompatActivity {

    public static final String EXTRA_PATH = "path";
    private static final String UP = "..";

    private File storageRoot;
    private File current;
    private TextView pathView;
    private TextView emptyView;
    private ArrayAdapter<String> adapter;
    private final List<String> rows = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_folder_picker);
        Ui.bindBack(this);

        storageRoot = Environment.getExternalStorageDirectory();
        current = storageRoot;
        pathView = findViewById(R.id.pickerPath);
        emptyView = findViewById(R.id.pickerEmpty);
        ListView list = findViewById(R.id.pickerList);
        adapter = new ArrayAdapter<>(this, R.layout.item_file, rows);
        list.setAdapter(adapter);
        list.setEmptyView(emptyView);

        list.setOnItemClickListener((parent, view, position, id) -> {
            String row = rows.get(position);
            if (row.equals(UP)) {
                File parent2 = current.getParentFile();
                if (parent2 != null && !current.equals(storageRoot)) show(parent2);
            } else {
                show(new File(current, row));
            }
        });

        findViewById(R.id.btnNewFolder).setOnClickListener(v ->
                Dialogs.prompt(this, "New folder", "my-app", "", name -> {
                    File dir = new File(current, name);
                    if (name.contains("/") || !dir.mkdirs()) {
                        Toast.makeText(this, "Could not create folder", Toast.LENGTH_SHORT).show();
                    }
                    show(current);
                }));
        findViewById(R.id.btnSelect).setOnClickListener(v -> {
            Intent result = new Intent();
            result.putExtra(EXTRA_PATH, current.getAbsolutePath());
            setResult(RESULT_OK, result);
            finish();
        });

        show(current);
    }

    private void show(File dir) {
        current = dir;
        pathView.setText(dir.getAbsolutePath());
        rows.clear();
        File[] children = dir.listFiles();
        if (!dir.equals(storageRoot)) rows.add(UP);
        if (children == null) {
            emptyView.setText("Cannot read this folder.\nCheck the file access permission.");
        } else {
            emptyView.setText("No folders here.");
            File[] dirs = Arrays.stream(children)
                    .filter(f -> f.isDirectory() && !f.getName().startsWith("."))
                    .toArray(File[]::new);
            Arrays.sort(dirs, (a, b) ->
                    a.getName().toLowerCase(Locale.ROOT).compareTo(b.getName().toLowerCase(Locale.ROOT)));
            for (File d : dirs) rows.add(d.getName());
        }
        adapter.notifyDataSetChanged();
    }

    @Override
    public void onBackPressed() {
        File parent = current.getParentFile();
        if (parent != null && !current.equals(storageRoot)) {
            show(parent);
        } else {
            super.onBackPressed();
        }
    }
}

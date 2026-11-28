package com.hex.coder;

import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class FilesActivity extends AppCompatActivity {

    private ProjectStore store;
    private TextView projectName;
    private ArrayAdapter<String> adapter;
    private final List<String> files = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_files);

        store = new ProjectStore(this);
        projectName = findViewById(R.id.projectName);
        ListView list = findViewById(R.id.fileList);
        adapter = new ArrayAdapter<>(this, R.layout.item_file, files);
        list.setAdapter(adapter);
        list.setEmptyView(findViewById(R.id.empty));

        list.setOnItemClickListener((parent, view, position, id) -> {
            Intent intent = new Intent(this, EditorActivity.class);
            intent.putExtra(EditorActivity.EXTRA_PATH, files.get(position));
            startActivity(intent);
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            confirmDelete(files.get(position));
            return true;
        });

        findViewById(R.id.btnProjects).setOnClickListener(v -> showProjects());
        findViewById(R.id.btnNewFile).setOnClickListener(v -> newFile());
        findViewById(R.id.btnRun).setOnClickListener(
                v -> startActivity(new Intent(this, PreviewActivity.class)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        String project = store.current();
        projectName.setText(project);
        files.clear();
        files.addAll(store.listFiles(project));
        adapter.notifyDataSetChanged();
    }

    private void showProjects() {
        List<String> projects = store.listProjects();
        String[] items = new String[projects.size() + 1];
        for (int i = 0; i < projects.size(); i++) items[i] = projects.get(i);
        items[projects.size()] = "+ New project";
        new AlertDialog.Builder(this)
                .setTitle("Projects")
                .setItems(items, (d, which) -> {
                    if (which == projects.size()) {
                        Dialogs.prompt(this, "New project", "my-app", "", name -> {
                            if (!store.createProject(name)) {
                                toast("Invalid or existing project name");
                            }
                            refresh();
                        });
                    } else {
                        store.setCurrent(projects.get(which));
                        refresh();
                    }
                })
                .show();
    }

    private void newFile() {
        Dialogs.prompt(this, "New file", "index.html", "", name -> {
            String project = store.current();
            if (!ProjectStore.validFileName(name)) {
                toast("Invalid file name");
            } else if (store.exists(project, name)) {
                toast("File already exists");
            } else {
                try {
                    store.write(project, name, "");
                } catch (IOException e) {
                    toast(String.valueOf(e.getMessage()));
                }
                refresh();
            }
        });
    }

    private void confirmDelete(String path) {
        new AlertDialog.Builder(this)
                .setTitle("Delete " + path + "?")
                .setPositiveButton("Delete", (d, w) -> {
                    try {
                        store.delete(store.current(), path);
                    } catch (IOException e) {
                        toast(String.valueOf(e.getMessage()));
                    }
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}

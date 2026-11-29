package com.hex.coder;

import android.content.Intent;
import android.os.Bundle;
import android.os.Environment;
import android.os.Build;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class FilesActivity extends AppCompatActivity {

    private ProjectStore store;
    private TextView projectName;
    private ArrayAdapter<String> adapter;
    private final List<String> files = new ArrayList<>();

    private final ActivityResultLauncher<android.content.Intent> folderPicker =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK || result.getData() == null) return;
                String path = result.getData().getStringExtra(FolderPickerActivity.EXTRA_PATH);
                if (path != null) {
                    store.addExternal(new File(path));
                    refresh();
                }
            });

    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), r -> {
                if (StorageAccess.has(this)) {
                    openFolder();
                } else {
                    toast("File access was not allowed");
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_files);
        Ui.bindBack(this);

        store = new ProjectStore(this);
        projectName = findViewById(R.id.projectName);
        ListView list = findViewById(R.id.fileList);
        adapter = new ArrayAdapter<>(this, R.layout.item_file, files);
        list.setAdapter(adapter);
        list.setEmptyView(findViewById(R.id.empty));

        list.setOnItemClickListener((parent, view, position, id) -> {
            if (!ProjectStore.isTextFile(files.get(position))) {
                toast("This file type cannot be edited here");
                return;
            }
            Intent intent = new Intent(this, EditorActivity.class);
            intent.putExtra(EditorActivity.EXTRA_PATH, files.get(position));
            startActivity(intent);
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            confirmDelete(files.get(position));
            return true;
        });

        findViewById(R.id.btnProjects).setOnClickListener(v -> showProjects());
        projectName.setOnClickListener(v -> showProjects());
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
        List<String> labels = new ArrayList<>();
        for (String p : projects) labels.add(store.isExternal(p) ? p + "  (device folder)" : p);
        labels.add("+ New project");
        labels.add("+ Open folder from phone");
        boolean canForget = store.isExternal(store.current());
        if (canForget) labels.add("Remove current folder from list");
        new AlertDialog.Builder(this)
                .setTitle("Projects")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    if (which == projects.size()) {
                        Dialogs.prompt(this, "New project", "my-app", "", name -> {
                            if (!store.createProject(name)) {
                                toast("Invalid or existing project name");
                            }
                            refresh();
                        });
                    } else if (which == projects.size() + 1) {
                        openFolder();
                    } else if (canForget && which == projects.size() + 2) {
                        store.forgetExternal(store.current());
                        refresh();
                    } else {
                        store.setCurrent(projects.get(which));
                        refresh();
                    }
                })
                .show();
    }

    private void openFolder() {
        if (!StorageAccess.has(this)) {
            StorageAccess.request(this, permissionLauncher);
            return;
        }
        folderPicker.launch(new Intent(this, FolderPickerActivity.class));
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

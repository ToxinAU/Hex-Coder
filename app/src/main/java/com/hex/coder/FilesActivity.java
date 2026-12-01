package com.hex.coder;

import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class FilesActivity extends AppCompatActivity {

    private ProjectStore store;
    private TextView projectName;
    private ArrayAdapter<String> adapter;
    private final List<String> files = new ArrayList<>();

    private final ActivityResultLauncher<Intent> folderPicker =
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

    private final ActivityResultLauncher<String[]> zipPicker =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) importZip(uri);
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_files);
        Ui.bindBack(this);

        store = new ProjectStore(this);
        projectName = findViewById(R.id.projectName);
        ListView list = findViewById(R.id.fileList);
        adapter = new ArrayAdapter<String>(this, R.layout.item_file2, R.id.fileName, files) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View row = super.getView(position, convertView, parent);
                String path = files.get(position);
                int slash = path.lastIndexOf('/');
                ((TextView) row.findViewById(R.id.fileName)).setText(path.substring(slash + 1));
                String size = formatSize(store.size(store.current(), path));
                String dir = slash < 0 ? "" : path.substring(0, slash + 1);
                ((TextView) row.findViewById(R.id.fileInfo))
                        .setText(dir.isEmpty() ? size : dir + "   " + size);
                return row;
            }
        };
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
            showFileMenu(files.get(position));
            return true;
        });

        findViewById(R.id.btnProjects).setOnClickListener(v -> showProjects());
        projectName.setOnClickListener(v -> showProjects());
        findViewById(R.id.btnNewFile).setOnClickListener(v -> newFile());
        findViewById(R.id.btnFilesMore).setOnClickListener(this::showProjectMenu);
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

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0);
    }

    // ---------- projects ----------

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
                        newProject();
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

    private void newProject() {
        Dialogs.prompt(this, "New project", "my-app", "", name ->
                new AlertDialog.Builder(this)
                        .setTitle("Start from")
                        .setItems(Templates.NAMES, (d, which) -> {
                            if (!store.createProject(name)) {
                                toast("Invalid or existing project name");
                                return;
                            }
                            for (Map.Entry<String, String> e : Templates.files(which).entrySet()) {
                                try {
                                    store.write(name, e.getKey(), e.getValue());
                                } catch (IOException ex) {
                                    toast(String.valueOf(ex.getMessage()));
                                }
                            }
                            refresh();
                        })
                        .show());
    }

    private void showProjectMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, "Export project as zip");
        menu.getMenu().add(0, 2, 1, "Import project from zip");
        menu.getMenu().add(0, 4, 2, "Push to GitHub");
        menu.getMenu().add(0, 5, 3, "Pull from GitHub as new project");
        menu.getMenu().add(0, 6, 4, "GitHub settings");
        if (!store.isExternal(store.current())) menu.getMenu().add(0, 3, 9, "Delete this project");
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    exportProject();
                    break;
                case 2:
                    zipPicker.launch(new String[]{"application/zip", "application/x-zip-compressed",
                            "application/octet-stream"});
                    break;
                case 4:
                    pushToGithub();
                    break;
                case 5:
                    pullFromGithub();
                    break;
                case 6:
                    editGithub(null);
                    break;
                default:
                    confirmDeleteProject();
                    break;
            }
            return true;
        });
        menu.show();
    }

    // ---------- GitHub ----------

    private GitHubSync.Config githubConfig() {
        SecureStore secure = new SecureStore(this);
        String token = secure.githubToken();
        String repo = secure.githubRepo();
        String branch = secure.githubBranch();
        if (token.isEmpty() || repo.isEmpty()) return null;
        return new GitHubSync.Config(token, repo, branch.isEmpty() ? "main" : branch);
    }

    private void editGithub(Runnable afterSave) {
        SecureStore secure = new SecureStore(this);
        Dialogs.promptFields(this, "GitHub",
                new String[]{"Token (Contents: read and write)", "Repository, e.g. owner/name",
                        "Branch, e.g. main"},
                new boolean[]{true, false, false},
                new String[]{secure.githubToken(), secure.githubRepo(), secure.githubBranch()},
                v -> {
                    String branch = v[2].isEmpty() ? "main" : v[2];
                    if (v[0].isEmpty() || !v[1].matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")
                            || !branch.matches("[A-Za-z0-9._/-]+")) {
                        toast("Enter a token, a repository like owner/name and a branch");
                        return;
                    }
                    secure.saveGithub(v[0], v[1], branch);
                    toast("GitHub settings saved");
                    if (afterSave != null) afterSave.run();
                });
    }

    private void pushToGithub() {
        GitHubSync.Config config = githubConfig();
        if (config == null) {
            editGithub(this::pushToGithub);
            return;
        }
        Dialogs.prompt(this, "Commit message to " + config.repo, "Update from Hex Coder",
                "Update from Hex Coder", message -> {
                    toast("Pushing\u2026");
                    String project = store.current();
                    new Thread(() -> {
                        String result;
                        try {
                            result = GitHubSync.push(store, project, config, message);
                        } catch (IOException e) {
                            result = "Push failed: " + e.getMessage();
                        }
                        String shown = result;
                        runOnUiThread(() -> showResult("GitHub", shown));
                    }, "hexcoder-push").start();
                });
    }

    private void pullFromGithub() {
        GitHubSync.Config config = githubConfig();
        if (config == null) {
            editGithub(this::pullFromGithub);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Pull " + config.repo + " (" + config.branch + ")?")
                .setMessage("The repository is downloaded as a new project. Your current project "
                        + "is not changed.")
                .setPositiveButton("Pull", (d, w) -> {
                    toast("Downloading\u2026");
                    new Thread(() -> {
                        String result;
                        try {
                            File zip = GitHubSync.downloadZip(config, getCacheDir());
                            try (InputStream in = new java.io.FileInputStream(zip)) {
                                String name = config.repo.substring(config.repo.indexOf('/') + 1);
                                result = "Imported as project " + ProjectZip.importZip(
                                        store, in, name, getCacheDir());
                            } finally {
                                zip.delete();
                            }
                        } catch (IOException e) {
                            result = "Pull failed: " + e.getMessage();
                        }
                        String shown = result;
                        runOnUiThread(() -> {
                            refresh();
                            showResult("GitHub", shown);
                        });
                    }, "hexcoder-pull").start();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showResult(String title, String message) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    private void exportProject() {
        try {
            File zip = ProjectZip.export(store, store.current(), new File(getCacheDir(), "exports"));
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", zip);
            Intent send = new Intent(Intent.ACTION_SEND)
                    .setType("application/zip")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "Share " + zip.getName()));
        } catch (IOException | IllegalArgumentException e) {
            toast("Export failed: " + e.getMessage());
        }
    }

    private void importZip(Uri uri) {
        String name = null;
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int col = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (col >= 0) name = c.getString(col);
            }
        } catch (RuntimeException ignored) {
            // fall back to a default name
        }
        String suggested = name;
        toast("Importing…");
        new Thread(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException("Cannot open the file");
                String project = ProjectZip.importZip(store, in, suggested, getCacheDir());
                runOnUiThread(() -> {
                    toast("Imported as " + project);
                    refresh();
                });
            } catch (IOException e) {
                runOnUiThread(() -> toast("Import failed: " + e.getMessage()));
            }
        }, "hexcoder-import").start();
    }

    private void confirmDeleteProject() {
        String project = store.current();
        new AlertDialog.Builder(this)
                .setTitle("Delete " + project + "?")
                .setMessage("All files in this project will be removed from the app.")
                .setPositiveButton("Delete", (d, w) -> {
                    if (!store.deleteProject(project)) toast("The last project cannot be deleted");
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void openFolder() {
        if (!StorageAccess.has(this)) {
            StorageAccess.request(this, permissionLauncher);
            return;
        }
        folderPicker.launch(new Intent(this, FolderPickerActivity.class));
    }

    // ---------- files ----------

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

    private void showFileMenu(String path) {
        new AlertDialog.Builder(this)
                .setTitle(path)
                .setItems(new String[]{"Rename or move", "Duplicate", "Delete", "Copy path"},
                        (d, which) -> {
                            switch (which) {
                                case 0:
                                    renameFile(path);
                                    break;
                                case 1:
                                    duplicateFile(path);
                                    break;
                                case 2:
                                    confirmDelete(path);
                                    break;
                                default:
                                    android.content.ClipboardManager cm =
                                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                                    if (cm != null) {
                                        cm.setPrimaryClip(android.content.ClipData.newPlainText("path", path));
                                        toast("Copied");
                                    }
                                    break;
                            }
                        })
                .show();
    }

    private void renameFile(String path) {
        Dialogs.prompt(this, "Rename or move", path, path, target -> {
            if (!ProjectStore.validFileName(target)) {
                toast("Invalid file name");
                return;
            }
            try {
                if (!store.rename(store.current(), path, target)) toast("That file already exists");
            } catch (IOException e) {
                toast(String.valueOf(e.getMessage()));
            }
            refresh();
        });
    }

    private void duplicateFile(String path) {
        int dot = path.lastIndexOf('.');
        int slash = path.lastIndexOf('/');
        String copyName = dot > slash + 1
                ? path.substring(0, dot) + "-copy" + path.substring(dot) : path + "-copy";
        String project = store.current();
        try {
            if (store.exists(project, copyName)) {
                toast("A copy already exists");
            } else {
                store.copy(project, path, copyName);
            }
        } catch (IOException e) {
            toast(String.valueOf(e.getMessage()));
        }
        refresh();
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

package com.hex.coder;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/** Projects and files stored in the app's private storage: filesDir/projects/&lt;project&gt;/... */
public final class ProjectStore {

    private static final Pattern PROJECT_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,39}");
    private static final Pattern FILE_PATH = Pattern.compile("[A-Za-z0-9._/-]{1,120}");
    private static final long MAX_READ_BYTES = 1024 * 1024;

    private final File root;
    private final SharedPreferences prefs;

    public ProjectStore(Context context) {
        root = new File(context.getFilesDir(), "projects");
        prefs = context.getSharedPreferences("hexcoder", Context.MODE_PRIVATE);
        root.mkdirs();
        if (listProjects().isEmpty()) createProject("my-project");
    }

    public static boolean validFileName(String path) {
        if (path == null || !FILE_PATH.matcher(path).matches()) return false;
        if (path.startsWith("/") || path.endsWith("/")) return false;
        for (String part : path.split("/")) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) return false;
        }
        return true;
    }

    public List<String> listProjects() {
        List<String> names = new ArrayList<>();
        File[] dirs = root.listFiles();
        if (dirs != null) {
            for (File d : dirs) {
                if (d.isDirectory()) names.add(d.getName());
            }
        }
        Collections.sort(names);
        return names;
    }

    public String current() {
        String name = prefs.getString("project", null);
        if (name == null || !new File(root, name).isDirectory()) {
            name = listProjects().get(0);
            setCurrent(name);
        }
        return name;
    }

    public void setCurrent(String name) {
        prefs.edit().putString("project", name).apply();
    }

    /** Returns false if the name is invalid or already exists. Selects the new project. */
    public boolean createProject(String name) {
        if (!PROJECT_NAME.matcher(name).matches()) return false;
        File dir = new File(root, name);
        if (dir.exists() || !dir.mkdirs()) return false;
        setCurrent(name);
        return true;
    }

    /** All files of a project as relative paths, sorted. */
    public List<String> listFiles(String project) {
        List<String> out = new ArrayList<>();
        File base = new File(root, project);
        collect(base, base, out);
        Collections.sort(out);
        return out;
    }

    private void collect(File base, File dir, List<String> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            if (f.isDirectory()) {
                collect(base, f, out);
            } else {
                out.add(f.getAbsolutePath().substring(base.getAbsolutePath().length() + 1));
            }
        }
    }

    public String read(String project, String path) throws IOException {
        File file = resolve(project, path);
        if (file.length() > MAX_READ_BYTES) throw new IOException("File is too large to edit");
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    public void write(String project, String path, String content) throws IOException {
        File file = resolve(project, path);
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create folder");
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Text of the project's files, to give the AI context. Capped to keep requests small. */
    public String snapshot(String project, int maxChars) {
        List<String> files = listFiles(project);
        StringBuilder sb = new StringBuilder();
        sb.append("Current project: ").append(project).append("\nFiles:\n");
        if (files.isEmpty()) sb.append("(none yet)\n");
        for (String f : files) sb.append("- ").append(f).append('\n');

        boolean cut = false;
        for (String f : files) {
            String lower = f.toLowerCase();
            if (!lower.matches(".*\\.(html|htm|css|js|mjs|json|php|py|txt|md|xml|svg)$")) continue;
            String content;
            try {
                if (resolve(project, f).length() > 20000) continue;
                content = read(project, f);
            } catch (IOException e) {
                continue;
            }
            String block = "\n=== " + f + " ===\n" + content + "\n";
            if (sb.length() + block.length() > maxChars) {
                cut = true;
                break;
            }
            sb.append(block);
        }
        if (cut) sb.append("\n(Some files were left out because of size.)\n");
        return sb.toString();
    }

    /** Directory that holds the project's files. */
    public File projectDir(String project) {
        return new File(root, project);
    }

    public boolean exists(String project, String path) {
        try {
            return resolve(project, path).isFile();
        } catch (IOException e) {
            return false;
        }
    }

    public boolean delete(String project, String path) throws IOException {
        return resolve(project, path).delete();
    }

    /** Maps a relative path to a file inside the project, rejecting anything that escapes it. */
    private File resolve(String project, String path) throws IOException {
        if (!validFileName(path)) throw new IOException("Invalid file name");
        File base = new File(root, project).getCanonicalFile();
        File file = new File(base, path).getCanonicalFile();
        if (!file.getPath().startsWith(base.getPath() + File.separator)) {
            throw new IOException("Invalid file path");
        }
        return file;
    }
}

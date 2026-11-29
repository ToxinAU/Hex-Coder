package com.hex.coder;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Projects and their files. A project is either a private folder inside the app
 * (filesDir/projects/name) or a folder on the device that the user opened.
 */
public final class ProjectStore {

    private static final Pattern PROJECT_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,39}");
    private static final Pattern FILE_PATH =
            Pattern.compile("[\\p{L}\\p{N} ._/()\\[\\]+@#,~-]{1,200}");
    private static final long MAX_READ_BYTES = 1024 * 1024;
    private static final int MAX_FILES = 500;
    private static final int MAX_DEPTH = 8;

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

    // ---------- projects ----------

    public List<String> listProjects() {
        List<String> names = new ArrayList<>();
        File[] dirs = root.listFiles();
        if (dirs != null) {
            for (File d : dirs) {
                if (d.isDirectory()) names.add(d.getName());
            }
        }
        Collections.sort(names);
        List<String> external = new ArrayList<>();
        JSONObject map = externalMap();
        Iterator<String> keys = map.keys();
        while (keys.hasNext()) {
            String name = keys.next();
            if (new File(map.optString(name)).isDirectory()) external.add(name);
        }
        Collections.sort(external);
        names.addAll(external);
        return names;
    }

    public String current() {
        String name = prefs.getString("project", null);
        if (name == null || !dirOf(name).isDirectory()) {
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
        if (externalMap().has(name)) return false;
        File dir = new File(root, name);
        if (dir.exists() || !dir.mkdirs()) return false;
        setCurrent(name);
        return true;
    }

    public boolean isExternal(String project) {
        return externalMap().has(project);
    }

    /** Registers a folder from the device as a project and selects it. Returns its name. */
    public String addExternal(File folder) {
        String base = folder.getName().isEmpty() ? "folder" : folder.getName();
        JSONObject map = externalMap();
        String name = base;
        int n = 2;
        while (new File(root, name).exists()
                || (map.has(name) && !map.optString(name).equals(folder.getAbsolutePath()))) {
            name = base + "-" + n++;
        }
        try {
            map.put(name, folder.getAbsolutePath());
        } catch (JSONException e) {
            return null;
        }
        prefs.edit().putString("external", map.toString()).apply();
        setCurrent(name);
        return name;
    }

    /** Removes a device folder from the project list. The files are not touched. */
    public void forgetExternal(String project) {
        JSONObject map = externalMap();
        map.remove(project);
        prefs.edit().putString("external", map.toString()).apply();
        if (project.equals(prefs.getString("project", null))) {
            prefs.edit().remove("project").apply();
        }
    }

    private JSONObject externalMap() {
        try {
            return new JSONObject(prefs.getString("external", "{}"));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private File dirOf(String project) {
        String external = externalMap().optString(project, null);
        return external != null ? new File(external) : new File(root, project);
    }

    /** Directory that holds the project's files. */
    public File projectDir(String project) {
        return dirOf(project);
    }

    // ---------- files ----------

    /** Project files as relative paths, sorted. Skips hidden and build folders. */
    public List<String> listFiles(String project) {
        List<String> out = new ArrayList<>();
        File base = dirOf(project);
        collect(base, base, out, 0);
        Collections.sort(out);
        return out;
    }

    private void collect(File base, File dir, List<String> out, int depth) {
        if (depth > MAX_DEPTH || out.size() >= MAX_FILES) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            String name = f.getName();
            if (name.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (name.equals("node_modules") || name.equals("build") || name.equals("dist")) continue;
                collect(base, f, out, depth + 1);
            } else if (out.size() < MAX_FILES) {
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

    /** The file for a project path, checked to stay inside the project. */
    public File file(String project, String path) throws IOException {
        return resolve(project, path);
    }

    public OutputStream openWrite(String project, String path) throws IOException {
        File file = resolve(project, path);
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create folder");
        }
        return new FileOutputStream(file);
    }

    public long size(String project, String path) {
        try {
            return resolve(project, path).length();
        } catch (IOException e) {
            return 0;
        }
    }

    /** Creates a folder inside the project. */
    public void makeDir(String project, String path) throws IOException {
        File dir = resolve(project, path);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create folder");
    }

    /** Moves a file inside the project. Returns false if the target already exists. */
    public boolean rename(String project, String from, String to) throws IOException {
        File source = resolve(project, from);
        File target = resolve(project, to);
        if (target.exists()) return false;
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create folder");
        }
        if (source.renameTo(target)) return true;
        copy(project, from, to);
        return source.delete();
    }

    /** Copies a file inside the project (works for binary files too). */
    public void copy(String project, String from, String to) throws IOException {
        File source = resolve(project, from);
        try (InputStream in = new FileInputStream(source); OutputStream out = openWrite(project, to)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        }
    }

    /** Deletes an app-private project and its files. Not possible for device folders. */
    public boolean deleteProject(String name) {
        if (isExternal(name) || listProjects().size() <= 1) return false;
        deleteRecursively(new File(root, name));
        if (name.equals(prefs.getString("project", null))) prefs.edit().remove("project").apply();
        return true;
    }

    private static void deleteRecursively(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursively(c);
        }
        file.delete();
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

    /** Whether the file looks like text we can show to the AI or edit. */
    public static boolean isTextFile(String path) {
        return path.toLowerCase(Locale.ROOT).matches(
                ".*\\.(html|htm|css|js|mjs|ts|jsx|tsx|json|php|py|txt|md|xml|svg|yml|yaml|java|kt|"
                        + "gradle|sh|c|cpp|h|go|rs|rb|sql|csv|ini|toml|env|properties)$");
    }

    /** Text of the project's files, to give the AI context. Files named in hint come first. */
    public String snapshot(String project, int maxChars, String hint) {
        List<String> files = listFiles(project);
        StringBuilder sb = new StringBuilder();
        sb.append("Current project: ").append(project).append("\nFiles:\n");
        if (files.isEmpty()) sb.append("(none yet)\n");
        for (String f : files) sb.append("- ").append(f).append('\n');

        String h = hint == null ? "" : hint.toLowerCase(Locale.ROOT);
        List<String> ordered = new ArrayList<>();
        for (String f : files) {
            String base = f.substring(f.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
            if (h.contains(f.toLowerCase(Locale.ROOT)) || h.contains(base)) ordered.add(f);
        }
        for (String f : files) {
            if (!ordered.contains(f)) ordered.add(f);
        }

        boolean cut = false;
        for (String f : ordered) {
            if (!isTextFile(f)) continue;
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
                continue;
            }
            sb.append(block);
        }
        if (cut) {
            sb.append("\n(Some file contents were left out because of size. ")
                    .append("Ask with @read to see them.)\n");
        }
        return sb.toString();
    }

    /** Maps a relative path to a file inside the project, rejecting anything that escapes it. */
    private File resolve(String project, String path) throws IOException {
        if (!validFileName(path)) throw new IOException("Invalid file name");
        File base = dirOf(project).getCanonicalFile();
        File file = new File(base, path).getCanonicalFile();
        if (!file.getPath().startsWith(base.getPath() + File.separator)) {
            throw new IOException("Invalid file path");
        }
        return file;
    }
}

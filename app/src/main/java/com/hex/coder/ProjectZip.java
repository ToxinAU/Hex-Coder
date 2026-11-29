package com.hex.coder;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Export a project as a zip file and import a zip as a new project. */
final class ProjectZip {

    private static final int MAX_ENTRIES = 3000;
    private static final long MAX_TOTAL_BYTES = 150L * 1024 * 1024;
    private static final Pattern VALID_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,39}");

    private ProjectZip() {
    }

    static File export(ProjectStore store, String project, File outDir) throws IOException {
        if (!outDir.isDirectory() && !outDir.mkdirs()) throw new IOException("Cannot create folder");
        String safe = project.replaceAll("[^A-Za-z0-9._-]", "_");
        File zip = new File(outDir, safe + ".zip");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
            byte[] buf = new byte[16384];
            for (String path : store.listFiles(project)) {
                File file = store.file(project, path);
                if (!file.isFile()) continue;
                out.putNextEntry(new ZipEntry(path));
                try (InputStream in = new FileInputStream(file)) {
                    int n;
                    while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                }
                out.closeEntry();
            }
        }
        return zip;
    }

    /** Creates a new project from the zip. Returns its name; the project becomes the current one. */
    static String importZip(ProjectStore store, InputStream raw, String suggestedName,
                            File tempParent) throws IOException {
        File temp = new File(tempParent, "import-" + System.currentTimeMillis());
        if (!temp.mkdirs()) throw new IOException("Cannot create temp folder");
        try {
            extract(raw, temp);
            File base = temp;
            File[] top = temp.listFiles();
            if (top != null && top.length == 1 && top[0].isDirectory()) base = top[0];

            String name = uniqueName(store, suggestedName);
            if (!store.createProject(name)) throw new IOException("Cannot create project");
            List<String> paths = new ArrayList<>();
            collect(base, base, paths);
            int copied = 0;
            byte[] buf = new byte[16384];
            for (String path : paths) {
                if (!ProjectStore.validFileName(path)) continue;
                try (InputStream in = new FileInputStream(new File(base, path));
                     OutputStream out = store.openWrite(name, path)) {
                    int n;
                    while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                    copied++;
                }
            }
            if (copied == 0) throw new IOException("The zip has no usable files");
            return name;
        } finally {
            deleteRecursively(temp);
        }
    }

    private static void extract(InputStream raw, File dest) throws IOException {
        String base = dest.getCanonicalPath() + File.separator;
        long total = 0;
        int entries = 0;
        byte[] buf = new byte[16384];
        try (ZipInputStream in = new ZipInputStream(raw)) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES) throw new IOException("The zip has too many files");
                File out = new File(dest, entry.getName());
                if (!out.getCanonicalPath().startsWith(base)) continue; // unsafe path, skip
                if (entry.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                try (OutputStream os = new FileOutputStream(out)) {
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        total += n;
                        if (total > MAX_TOTAL_BYTES) throw new IOException("The zip is too large");
                        os.write(buf, 0, n);
                    }
                }
            }
        }
    }

    private static void collect(File base, File dir, List<String> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            if (f.getName().startsWith(".") || f.getName().equals("__MACOSX")) continue;
            if (f.isDirectory()) {
                collect(base, f, out);
            } else {
                out.add(f.getAbsolutePath().substring(base.getAbsolutePath().length() + 1));
            }
        }
    }

    private static String uniqueName(ProjectStore store, String suggested) {
        String base = suggested == null ? "imported" : suggested;
        if (base.toLowerCase().endsWith(".zip")) base = base.substring(0, base.length() - 4);
        base = base.replaceAll("[^A-Za-z0-9._-]", "-");
        if (base.isEmpty() || !Character.isLetterOrDigit(base.charAt(0))) base = "p" + base;
        if (base.length() > 36) base = base.substring(0, 36);
        List<String> existing = store.listProjects();
        String name = base;
        int n = 2;
        while (existing.contains(name) || !VALID_NAME.matcher(name).matches()) {
            name = base + "-" + n++;
            if (n > 500) return "imported-" + System.currentTimeMillis() % 100000;
        }
        return name;
    }

    private static void deleteRecursively(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursively(c);
        }
        file.delete();
    }
}

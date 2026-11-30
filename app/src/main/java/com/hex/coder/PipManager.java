package com.hex.coder;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * pip for the Python runtime. pip itself is a pure-Python wheel, so it is downloaded once from
 * PyPI and run straight from the zip ("python pip.whl/pip ..."). Packages are installed into
 * files/pylibs, which every Python run puts on PYTHONPATH. Only pure-Python packages install,
 * because the phone has no compiler.
 */
final class PipManager {

    interface Log {
        void line(String text);
    }

    private static final Pattern PACKAGE =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9._\\-\\[\\],<>=!~*]{0,79}");
    private static final Pattern ANSI = Pattern.compile("\u001B\\[[;\\d]*[A-Za-z]");
    private static final Pattern MISSING = Pattern.compile("No module named '([A-Za-z0-9_]+)");

    private PipManager() {
    }

    static boolean validPackage(String name) {
        return PACKAGE.matcher(name).matches();
    }

    static File pylibs(Context context) {
        File dir = new File(context.getFilesDir(), "pylibs");
        dir.mkdirs();
        return dir;
    }

    private static File pipWheel(Context context) {
        File dir = new File(context.getFilesDir(), "pytools");
        dir.mkdirs();
        return new File(dir, "pip.whl");
    }

    /** The module named in a "No module named 'x'" error, or null. */
    static String missingModule(String output) {
        Matcher m = MISSING.matcher(output);
        return m.find() ? m.group(1) : null;
    }

    /** Import names that differ from the pip package name. */
    static String pipNameFor(String module) {
        switch (module) {
            case "PIL":
                return "pillow";
            case "yaml":
                return "pyyaml";
            case "bs4":
                return "beautifulsoup4";
            case "sklearn":
                return "scikit-learn";
            case "dotenv":
                return "python-dotenv";
            case "jwt":
                return "PyJWT";
            case "dateutil":
                return "python-dateutil";
            case "serial":
                return "pyserial";
            case "Crypto":
                return "pycryptodome";
            case "docx":
                return "python-docx";
            case "telegram":
                return "python-telegram-bot";
            case "git":
                return "GitPython";
            case "cv2":
                return "opencv-python-headless";
            default:
                return module;
        }
    }

    // ---------- pip itself ----------

    /** Downloads the pip wheel from PyPI once (checked against PyPI's sha256). Blocks. */
    static void ensurePip(Context context, Log log) throws IOException {
        File wheel = pipWheel(context);
        if (wheel.isFile() && wheel.length() > 100000) return;
        log.line("Downloading pip from PyPI\u2026\n");
        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build();
        String wheelUrl = null;
        String sha256 = null;
        try (Response r = client.newCall(new Request.Builder()
                .url("https://pypi.org/pypi/pip/json").build()).execute()) {
            ResponseBody body = r.body();
            if (!r.isSuccessful() || body == null) throw new IOException("PyPI answered HTTP " + r.code());
            JSONArray urls = new JSONObject(body.string()).getJSONArray("urls");
            for (int i = 0; i < urls.length(); i++) {
                JSONObject u = urls.getJSONObject(i);
                if ("bdist_wheel".equals(u.optString("packagetype"))
                        && u.optString("filename").endsWith("-py3-none-any.whl")) {
                    wheelUrl = u.getString("url");
                    sha256 = u.getJSONObject("digests").getString("sha256");
                    break;
                }
            }
        } catch (JSONException e) {
            throw new IOException("Unexpected answer from PyPI");
        }
        if (wheelUrl == null || !wheelUrl.startsWith("https://")) {
            throw new IOException("No pip wheel found on PyPI");
        }
        File temp = new File(wheel.getParentFile(), "pip.download");
        try (Response r = client.newCall(new Request.Builder().url(wheelUrl).build()).execute()) {
            ResponseBody body = r.body();
            if (!r.isSuccessful() || body == null) throw new IOException("Download failed: HTTP " + r.code());
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = body.byteStream(); OutputStream out = new FileOutputStream(temp)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    digest.update(buf, 0, n);
                }
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) hex.append(String.format("%02x", b));
            if (!hex.toString().equalsIgnoreCase(sha256)) {
                throw new IOException("pip download did not match PyPI's checksum");
            }
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        } finally {
            if (!temp.renameTo(wheel)) temp.delete();
        }
        if (!wheel.isFile()) throw new IOException("Could not save pip");
    }

    static List<String> installArgs(Context context, List<String> specs, File requirementsFile) {
        List<String> args = new ArrayList<>();
        args.add("install");
        args.add("--target");
        args.add(pylibs(context).getAbsolutePath());
        args.add("--upgrade");
        args.add("--no-warn-script-location");
        args.add("--disable-pip-version-check");
        args.add("--no-color");
        if (requirementsFile != null) {
            args.add("-r");
            args.add(requirementsFile.getAbsolutePath());
        } else {
            args.addAll(specs);
        }
        return args;
    }

    /** Runs pip and streams its output to log. Returns the exit code. Blocks. */
    static int runPip(Context context, List<String> pipArgs, Log log,
                      AtomicReference<Process> holder) throws IOException {
        RuntimeManager runtimes = new RuntimeManager(context);
        File exe = runtimes.executable("python");
        if (exe == null) throw new IOException("Install the Python runtime first (More, Runtimes).");
        ensurePip(context, log);
        File home = runtimes.home("python");

        List<String> command = new ArrayList<>();
        command.add(exe.getAbsolutePath());
        command.add("-u");
        command.add(pipWheel(context).getAbsolutePath() + "/pip");
        command.addAll(pipArgs);
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(context.getFilesDir());
        pb.redirectErrorStream(true);
        Map<String, String> env = pb.environment();
        String libs = new File(home, "lib").getAbsolutePath();
        String old = env.get("LD_LIBRARY_PATH");
        env.put("LD_LIBRARY_PATH", old == null || old.isEmpty() ? libs : libs + ":" + old);
        env.put("PYTHONHOME", home.getAbsolutePath());
        env.put("PYTHONDONTWRITEBYTECODE", "1");
        env.put("HOME", context.getFilesDir().getAbsolutePath());
        env.put("PIP_CACHE_DIR", new File(context.getCacheDir(), "pip").getAbsolutePath());
        env.put("PIP_DISABLE_PIP_VERSION_CHECK", "1");
        env.put("PIP_NO_INPUT", "1");
        RuntimeEnv.common(env, context, home);

        Process process = pb.start();
        if (holder != null) holder.set(process);
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            char[] buf = new char[2048];
            int n;
            while ((n = in.read(buf)) != -1) {
                log.line(ANSI.matcher(new String(buf, 0, n)).replaceAll(""));
            }
        }
        try {
            return process.waitFor();
        } catch (InterruptedException e) {
            process.destroy();
            Thread.currentThread().interrupt();
            return -1;
        }
    }

    /** For the agent: installs packages and returns pip's output (the end of it). Blocks. */
    static String install(Context context, List<String> packages) {
        List<String> valid = new ArrayList<>();
        for (String p : packages) {
            if (validPackage(p) && valid.size() < 8) valid.add(p);
        }
        if (valid.isEmpty()) return "No valid package names.";
        StringBuilder out = new StringBuilder();
        try {
            int code = runPip(context, installArgs(context, valid, null), text -> {
                synchronized (out) {
                    out.append(text);
                }
            }, null);
            String text;
            synchronized (out) {
                text = out.toString();
            }
            if (text.length() > 3000) text = "(earlier output cut)\n" + text.substring(text.length() - 3000);
            return text + "\n[pip exit code " + code + "]";
        } catch (IOException e) {
            return "pip failed: " + e.getMessage();
        }
    }

    // ---------- installed packages ----------

    /** Installed packages as {name, version}, sorted by name. */
    static List<String[]> installed(Context context) {
        List<String[]> out = new ArrayList<>();
        File[] items = pylibs(context).listFiles((d, n) -> n.endsWith(".dist-info"));
        if (items == null) return out;
        for (File item : items) {
            String n = item.getName();
            n = n.substring(0, n.length() - ".dist-info".length());
            int dash = n.lastIndexOf('-');
            out.add(new String[]{(dash > 0 ? n.substring(0, dash) : n).replace('_', '-'),
                    dash > 0 ? n.substring(dash + 1) : ""});
        }
        Collections.sort(out, (a, b) -> a[0].compareToIgnoreCase(b[0]));
        return out;
    }

    /** Removes a package by deleting the files listed in its RECORD. */
    static boolean uninstall(Context context, String name) {
        File libs = pylibs(context);
        String key = name.toLowerCase(Locale.ROOT).replace('-', '_');
        File[] items = libs.listFiles((d, n) -> n.endsWith(".dist-info"));
        if (items == null) return false;
        for (File item : items) {
            String n = item.getName();
            n = n.substring(0, n.length() - ".dist-info".length());
            int dash = n.lastIndexOf('-');
            String pkg = (dash > 0 ? n.substring(0, dash) : n).toLowerCase(Locale.ROOT).replace('-', '_');
            if (!pkg.equals(key)) continue;
            try {
                String base = libs.getCanonicalPath() + File.separator;
                File record = new File(item, "RECORD");
                if (record.isFile()) {
                    try (BufferedReader in = new BufferedReader(new InputStreamReader(
                            new FileInputStream(record), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = in.readLine()) != null) {
                            String path = line.trim();
                            int comma = path.indexOf(',');
                            if (comma > 0) path = path.substring(0, comma);
                            if (path.isEmpty()) continue;
                            File f = new File(libs, path);
                            if (!f.getCanonicalPath().startsWith(base)) continue;
                            f.delete();
                            File parent = f.getParentFile();
                            while (parent != null && !parent.equals(libs)) {
                                String[] left = parent.list();
                                if (left == null || left.length > 0) break;
                                parent.delete();
                                parent = parent.getParentFile();
                            }
                        }
                    }
                }
                deleteRecursively(item);
                return true;
            } catch (IOException e) {
                return false;
            }
        }
        return false;
    }

    private static void deleteRecursively(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursively(c);
        }
        file.delete();
    }
}

package com.hex.coder;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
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
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Downloads, verifies and installs language runtimes (PHP, ...) listed in runtimes.json.
 * Every download is checked against the sha256 from the manifest before it is unpacked.
 */
public final class RuntimeManager {

    public static final String MANIFEST_URL =
            "https://raw.githubusercontent.com/ToxinAU/Hex-Coder/main/runtimes.json";

    /** A runtime build for this device's CPU architecture. */
    public static final class Info {
        public final String id;
        public final String name;
        public final String version;
        final String url;
        final String sha256;
        final String entry;

        Info(String id, String name, String version, String url, String sha256, String entry) {
            this.id = id;
            this.name = name;
            this.version = version;
            this.url = url;
            this.sha256 = sha256;
            this.entry = entry;
        }
    }

    public interface ManifestCallback {
        void onResult(List<Info> runtimes);

        void onError(String message);
    }

    public interface InstallListener {
        void onProgress(int percent);

        void onDone();

        void onError(String message);
    }

    private final File root;
    private final File cacheDir;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build();

    public RuntimeManager(Context context) {
        root = new File(context.getFilesDir(), "runtimes");
        cacheDir = context.getCacheDir();
    }

    // ---------- manifest ----------

    public void fetchManifest(ManifestCallback callback) {
        io.execute(() -> {
            try (Response response = client.newCall(new Request.Builder().url(MANIFEST_URL).build())
                    .execute()) {
                ResponseBody body = response.body();
                if (!response.isSuccessful() || body == null) {
                    throw new IOException("HTTP " + response.code());
                }
                List<Info> list = parse(body.string());
                main.post(() -> callback.onResult(list));
            } catch (Exception e) {
                main.post(() -> callback.onError(String.valueOf(e.getMessage())));
            }
        });
    }

    private static List<Info> parse(String json) throws Exception {
        List<Info> out = new ArrayList<>();
        JSONArray array = new JSONObject(json).optJSONArray("runtimes");
        if (array == null) return out;
        for (int i = 0; i < array.length(); i++) {
            JSONObject r = array.getJSONObject(i);
            JSONObject abis = r.optJSONObject("abis");
            if (abis == null) continue;
            JSONObject build = null;
            for (String abi : Build.SUPPORTED_ABIS) {
                build = abis.optJSONObject(abi);
                if (build != null) break;
            }
            if (build == null) continue;
            String id = r.getString("id");
            String sha = build.getString("sha256");
            String url = build.getString("url");
            if (!id.matches("[a-z0-9_-]{1,20}") || !url.startsWith("https://")) continue;
            out.add(new Info(id, r.optString("name", id), r.optString("version", ""),
                    url, sha, build.optString("entry", "bin/" + id)));
        }
        return out;
    }

    // ---------- installed state ----------

    public String installedVersion(String id) {
        String[] meta = readMeta(id);
        return meta == null ? null : meta[0];
    }

    /** The executable of an installed runtime, or null. */
    public File executable(String id) {
        String[] meta = readMeta(id);
        if (meta == null) return null;
        File file = new File(new File(root, id), meta[1]);
        return file.isFile() ? file : null;
    }

    public File home(String id) {
        return new File(root, id);
    }

    private String[] readMeta(String id) {
        File marker = new File(new File(root, id), ".installed");
        if (!marker.isFile()) return null;
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(new FileInputStream(marker), StandardCharsets.UTF_8))) {
            String version = in.readLine();
            String entry = in.readLine();
            return (version == null || entry == null) ? null : new String[]{version, entry};
        } catch (IOException e) {
            return null;
        }
    }

    public void uninstall(String id) {
        deleteRecursively(new File(root, id));
    }

    // ---------- install ----------

    public void install(Info info, InstallListener listener) {
        io.execute(() -> {
            File zip = null;
            try {
                zip = File.createTempFile("runtime-", ".zip", cacheDir);
                download(info, zip, listener);
                File dest = new File(root, info.id);
                deleteRecursively(dest);
                if (!dest.mkdirs()) throw new IOException("Cannot create runtime folder");
                unzip(zip, dest);

                File entry = new File(dest, info.entry);
                if (!entry.isFile()) throw new IOException("Runtime has no " + info.entry);
                makeExecutable(new File(dest, "bin"));
                entry.setExecutable(true, false);
                writeMarker(dest, info);
                main.post(listener::onDone);
            } catch (Exception e) {
                deleteRecursively(new File(root, info.id));
                main.post(() -> listener.onError(String.valueOf(e.getMessage())));
            } finally {
                if (zip != null) zip.delete();
            }
        });
    }

    private void download(Info info, File target, InstallListener listener) throws Exception {
        try (Response response = client.newCall(new Request.Builder().url(info.url).build()).execute()) {
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) {
                throw new IOException("Download failed: HTTP " + response.code());
            }
            long total = body.contentLength();
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream in = body.byteStream(); OutputStream out = new FileOutputStream(target)) {
                byte[] buf = new byte[32768];
                long done = 0;
                int lastPercent = -1;
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    sha.update(buf, 0, n);
                    done += n;
                    if (total > 0) {
                        int percent = (int) (done * 100 / total);
                        if (percent != lastPercent) {
                            lastPercent = percent;
                            main.post(() -> listener.onProgress(percent));
                        }
                    }
                }
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : sha.digest()) hex.append(String.format("%02x", b));
            if (!hex.toString().equalsIgnoreCase(info.sha256.trim())) {
                throw new IOException("Checksum mismatch, download rejected");
            }
        }
    }

    private static void unzip(File zip, File dest) throws IOException {
        String base = dest.getCanonicalPath() + File.separator;
        try (ZipInputStream in = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry entry;
            byte[] buf = new byte[32768];
            while ((entry = in.getNextEntry()) != null) {
                File out = new File(dest, entry.getName());
                if (!out.getCanonicalPath().startsWith(base)) {
                    throw new IOException("Unsafe path in archive");
                }
                if (entry.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                try (OutputStream os = new FileOutputStream(out)) {
                    int n;
                    while ((n = in.read(buf)) != -1) os.write(buf, 0, n);
                }
            }
        }
    }

    private static void makeExecutable(File dir) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            if (f.isDirectory()) {
                makeExecutable(f);
            } else {
                f.setExecutable(true, false);
            }
        }
    }

    private static void writeMarker(File dest, Info info) throws IOException {
        try (OutputStream out = new FileOutputStream(new File(dest, ".installed"))) {
            out.write((info.version + "\n" + info.entry + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void deleteRecursively(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursively(c);
        }
        file.delete();
    }
}

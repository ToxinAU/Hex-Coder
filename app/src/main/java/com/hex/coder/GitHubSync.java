package com.hex.coder;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Push a project to GitHub and pull a repository as a new project, through the GitHub REST API
 * (no git program needed). A push makes one commit with the files that differ from the branch;
 * files that only exist on GitHub are left alone.
 */
final class GitHubSync {

    static final class Config {
        final String token;
        final String repo;
        final String branch;

        Config(String token, String repo, String branch) {
            this.token = token;
            this.repo = repo;
            this.branch = branch;
        }
    }

    private static final MediaType JSON = MediaType.parse("application/json");
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .build();
    private static final int MAX_FILES = 300;
    private static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 30L * 1024 * 1024;
    private static final long MAX_ZIP_BYTES = 150L * 1024 * 1024;

    private GitHubSync() {
    }

    /** Commits the project's changed files to the branch. Returns a message for the person. */
    static String push(ProjectStore store, String project, Config c, String message)
            throws IOException {
        try {
            String repoPath = "/repos/" + c.repo;
            JSONObject ref = call(c, "GET", repoPath + "/git/ref/heads/" + c.branch, null, true);
            String parent;
            if (ref == null) {
                // The branch does not exist yet: start it from the default branch.
                String def = call(c, "GET", repoPath, null, false).optString("default_branch", "main");
                JSONObject defRef = call(c, "GET", repoPath + "/git/ref/heads/" + def, null, true);
                if (defRef == null) {
                    throw new IOException("The repository is empty. Add a first commit (for example "
                            + "a README) on GitHub, then push again.");
                }
                parent = defRef.getJSONObject("object").getString("sha");
                call(c, "POST", repoPath + "/git/refs", new JSONObject()
                        .put("ref", "refs/heads/" + c.branch).put("sha", parent), false);
            } else {
                parent = ref.getJSONObject("object").getString("sha");
            }

            String baseTree = call(c, "GET", repoPath + "/git/commits/" + parent, null, false)
                    .getJSONObject("tree").getString("sha");
            Map<String, String> remote = new HashMap<>();
            JSONArray remoteTree = call(c, "GET", repoPath + "/git/trees/" + baseTree + "?recursive=1",
                    null, false).optJSONArray("tree");
            if (remoteTree != null) {
                for (int i = 0; i < remoteTree.length(); i++) {
                    JSONObject item = remoteTree.getJSONObject(i);
                    if ("blob".equals(item.optString("type"))) {
                        remote.put(item.getString("path"), item.getString("sha"));
                    }
                }
            }

            List<String> files = store.listFiles(project);
            if (files.size() > MAX_FILES) {
                throw new IOException("The project has " + files.size() + " files; the limit is "
                        + MAX_FILES + ".");
            }
            JSONArray entries = new JSONArray();
            long total = 0;
            int changed = 0;
            for (String path : files) {
                File file = store.file(project, path);
                if (!file.isFile() || file.length() > MAX_FILE_BYTES) continue;
                byte[] data = readAll(file);
                total += data.length;
                if (total > MAX_TOTAL_BYTES) throw new IOException("The project is too large to push.");
                if (blobSha(data).equals(remote.get(path))) continue;
                String blob = call(c, "POST", repoPath + "/git/blobs", new JSONObject()
                        .put("content", Base64.encodeToString(data, Base64.NO_WRAP))
                        .put("encoding", "base64"), false).getString("sha");
                entries.put(new JSONObject().put("path", path).put("mode", "100644")
                        .put("type", "blob").put("sha", blob));
                changed++;
            }
            if (changed == 0) return "Nothing to push: GitHub already has these files.";

            String tree = call(c, "POST", repoPath + "/git/trees", new JSONObject()
                    .put("base_tree", baseTree).put("tree", entries), false).getString("sha");
            String commit = call(c, "POST", repoPath + "/git/commits", new JSONObject()
                    .put("message", message).put("tree", tree)
                    .put("parents", new JSONArray().put(parent)), false).getString("sha");
            call(c, "PATCH", repoPath + "/git/refs/heads/" + c.branch,
                    new JSONObject().put("sha", commit), false);
            return "Pushed " + changed + " file" + (changed == 1 ? "" : "s") + " to " + c.repo
                    + " (" + c.branch + "), commit " + commit.substring(0, 7) + ".";
        } catch (JSONException e) {
            throw new IOException("Unexpected answer from GitHub.");
        }
    }

    /** Downloads the branch as a zip file in cacheDir. */
    static File downloadZip(Config c, File cacheDir) throws IOException {
        Request request = new Request.Builder()
                .url("https://api.github.com/repos/" + c.repo + "/zipball/" + c.branch)
                .header("Authorization", "Bearer " + c.token)
                .header("Accept", "application/vnd.github+json")
                .build();
        try (Response response = CLIENT.newCall(request).execute()) {
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) {
                throw new IOException(describe(response.code(), body == null ? "" : body.string()));
            }
            File out = File.createTempFile("pull-", ".zip", cacheDir);
            long total = 0;
            try (InputStream in = body.byteStream(); OutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > MAX_ZIP_BYTES) {
                        out.delete();
                        throw new IOException("The repository is too large to download.");
                    }
                    os.write(buf, 0, n);
                }
            }
            return out;
        }
    }

    // ---------- helpers ----------

    private static JSONObject call(Config c, String method, String path, JSONObject body,
                                   boolean allow404) throws IOException, JSONException {
        RequestBody requestBody = null;
        if (!method.equals("GET")) {
            requestBody = RequestBody.create(body == null ? "{}" : body.toString(), JSON);
        }
        Request request = new Request.Builder()
                .url("https://api.github.com" + path)
                .header("Authorization", "Bearer " + c.token)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .method(method, requestBody)
                .build();
        try (Response response = CLIENT.newCall(request).execute()) {
            ResponseBody rb = response.body();
            String text = rb == null ? "" : rb.string();
            if (response.code() == 404 && allow404) return null;
            if (!response.isSuccessful()) throw new IOException(describe(response.code(), text));
            return text.isEmpty() ? new JSONObject() : new JSONObject(text);
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid repository or branch name.");
        }
    }

    private static String describe(int code, String body) {
        String message = "";
        try {
            message = new JSONObject(body).optString("message");
        } catch (JSONException ignored) {
            // not JSON
        }
        if (code == 401) return "GitHub rejected the token. Create a new one and save it again.";
        if (code == 403) {
            return "GitHub refused (HTTP 403). The token needs Contents: read and write for this "
                    + "repository. " + message;
        }
        if (code == 404) {
            return "Repository or branch not found. Check owner/name, and that the token can "
                    + "access it.";
        }
        return "GitHub error HTTP " + code + (message.isEmpty() ? "" : ": " + message);
    }

    private static byte[] readAll(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    /** The sha git itself would give this file content. */
    private static String blobSha(byte[] data) throws IOException {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-1");
            sha.update(("blob " + data.length + "\0").getBytes(StandardCharsets.UTF_8));
            sha.update(data);
            StringBuilder hex = new StringBuilder();
            for (byte b : sha.digest()) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}

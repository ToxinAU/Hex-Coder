package com.hex.coder;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Runs a project script once, waits for it and returns its output. Blocks, so use a thread. */
final class ScriptRunner {

    private static final int MAX_CHARS = 8000;

    private ScriptRunner() {
    }

    static String run(Context context, ProjectStore store, String project, String path,
                      int timeoutSeconds) {
        String lower = path.toLowerCase(Locale.ROOT);
        String id = lower.endsWith(".py") ? "python" : lower.endsWith(".js") ? "node"
                : lower.endsWith(".php") ? "php" : null;
        if (id == null) return "Cannot run this file type. Supported: .py, .js, .php";
        if (!ProjectStore.validFileName(path)) return "Invalid path";
        RuntimeManager runtimes = new RuntimeManager(context);
        File exe = runtimes.executable(id);
        if (exe == null) return "The " + id + " runtime is not installed (More, Runtimes).";
        File dir = store.projectDir(project);
        if (!new File(dir, path).isFile()) return "File not found: " + path;
        File home = runtimes.home(id);

        List<String> command = new ArrayList<>();
        command.add(exe.getAbsolutePath());
        if (id.equals("python")) command.add("-u");
        if (id.equals("php")) command.addAll(RuntimeEnv.phpFlags(context));
        if (id.equals("node")) {
            command.add("--openssl-config=" + RuntimeEnv.opensslConf(home).getAbsolutePath());
        }
        command.add(path);
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(dir);
        pb.redirectErrorStream(true);
        Map<String, String> env = pb.environment();
        String libs = new File(home, "lib").getAbsolutePath();
        String old = env.get("LD_LIBRARY_PATH");
        env.put("LD_LIBRARY_PATH", old == null || old.isEmpty() ? libs : libs + ":" + old);
        env.put("PYTHONHOME", home.getAbsolutePath());
        env.put("PYTHONDONTWRITEBYTECODE", "1");
        env.put("PYTHONPATH", PipManager.pylibs(context).getAbsolutePath());
        env.put("PHPRC", home.getAbsolutePath());
        env.put("HOME", dir.getAbsolutePath());
        RuntimeEnv.common(env, context, home);

        final Process process;
        try {
            process = pb.start();
        } catch (IOException e) {
            return "Could not start: " + e.getMessage();
        }
        final StringBuilder out = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = in.readLine()) != null) {
                    synchronized (out) {
                        out.append(line).append('\n');
                    }
                }
            } catch (IOException ignored) {
                // process ended
            }
        }, "hexcoder-script-output");
        reader.setDaemon(true);
        reader.start();

        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        boolean finished = false;
        int code = -1;
        while (System.currentTimeMillis() < deadline) {
            try {
                code = process.exitValue();
                finished = true;
                break;
            } catch (IllegalThreadStateException stillRunning) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        if (!finished) process.destroy();
        try {
            reader.join(500);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        String text;
        synchronized (out) {
            text = out.toString();
        }
        if (text.length() > MAX_CHARS) {
            text = "(earlier output cut)\n" + text.substring(text.length() - MAX_CHARS);
        }
        return text + (finished ? "[exit code " + code + "]"
                : "[stopped after " + timeoutSeconds + " seconds]");
    }
}

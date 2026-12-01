package com.hex.coder;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Settings that make Termux-built runtimes work from this app. They look for config and temp
 * folders under /data/data/com.termux, which this app cannot read, so everything is redirected
 * to folders it owns.
 */
final class RuntimeEnv {

    private RuntimeEnv() {
    }

    /** An (almost) empty OpenSSL config, so Node and Python do not try to read Termux's. */
    static File opensslConf(File home) {
        File conf = new File(home, "openssl.cnf");
        if (!conf.isFile()) {
            try (FileOutputStream out = new FileOutputStream(conf)) {
                out.write("# Hex Coder: empty OpenSSL configuration\n".getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {
                // the runtime will report the problem itself
            }
        }
        return conf;
    }

    /** Folder with small launcher scripts (php, node, python, pip) for the terminal's PATH. */
    static File shimDir(Context context) {
        File dir = new File(context.getFilesDir(), "bin");
        dir.mkdirs();
        return dir;
    }

    /**
     * Writes launcher scripts so that typing php, node, python or pip in the terminal runs the
     * installed runtime with the right library path, config and temp folders.
     */
    static void installShims(Context context) {
        RuntimeManager runtimes = new RuntimeManager(context);
        File dir = shimDir(context);
        String tmp = context.getCacheDir().getAbsolutePath();
        String pylibs = PipManager.pylibs(context).getAbsolutePath();

        File php = runtimes.executable("php");
        String phpFlags = android.text.TextUtils.join(" ", phpFlags(context));
        shim(new File(dir, "php"), php == null ? null
                : env(runtimes.home("php"), tmp) + "export PHPRC=\"" + runtimes.home("php") + "\"\n"
                + "exec \"" + php + "\" " + phpFlags + " \"$@\"\n");

        File node = runtimes.executable("node");
        shim(new File(dir, "node"), node == null ? null
                : env(runtimes.home("node"), tmp)
                + "exec \"" + node + "\" --openssl-config=\""
                + opensslConf(runtimes.home("node")).getAbsolutePath() + "\" \"$@\"\n");

        File python = runtimes.executable("python");
        String pythonBody = python == null ? null
                : env(runtimes.home("python"), tmp)
                + "export PYTHONHOME=\"" + runtimes.home("python") + "\"\n"
                + "export PYTHONPATH=\"" + pylibs + "\"\n"
                + "export PYTHONDONTWRITEBYTECODE=1\n"
                + "exec \"" + python + "\" \"$@\"\n";
        shim(new File(dir, "python"), pythonBody);
        shim(new File(dir, "python3"), pythonBody);

        String wheel = PipManager.pipWheel(context).getAbsolutePath();
        String pipBody = python == null ? null
                : "PY=\"" + new File(dir, "python").getAbsolutePath() + "\"\n"
                + "export PIP_CACHE_DIR=\"" + new File(context.getCacheDir(), "pip") + "\"\n"
                + "export PIP_DISABLE_PIP_VERSION_CHECK=1\nexport PIP_NO_INPUT=1\n"
                + "if [ \"$1\" = \"install\" ]; then\n  shift\n"
                + "  exec \"$PY\" \"" + wheel + "/pip\" install --target \"" + pylibs
                + "\" --upgrade --no-warn-script-location --no-color \"$@\"\nfi\n"
                + "exec \"$PY\" \"" + wheel + "/pip\" \"$@\"\n";
        shim(new File(dir, "pip"), pipBody);
        shim(new File(dir, "pip3"), pipBody);
    }

    private static String env(File home, String tmp) {
        return "export LD_LIBRARY_PATH=\"" + home + "/lib:$LD_LIBRARY_PATH\"\n"
                + "export TMPDIR=\"" + tmp + "\"\n"
                + "export OPENSSL_CONF=\"" + opensslConf(home).getAbsolutePath() + "\"\n";
    }

    /** Writes the script, or removes it when the runtime is not installed (body == null). */
    private static void shim(File file, String body) {
        if (body == null) {
            file.delete();
            return;
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(("#!/system/bin/sh\n" + body).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            return;
        }
        file.setExecutable(true, false);
    }

    static void common(Map<String, String> env, Context context, File home) {
        env.put("TMPDIR", context.getCacheDir().getAbsolutePath());
        env.put("OPENSSL_CONF", opensslConf(home).getAbsolutePath());
    }

    /** PHP: no opcache (it wants a lock file in Termux's folder) and app-owned temp folders. */
    static List<String> phpFlags(Context context) {
        String tmp = context.getCacheDir().getAbsolutePath();
        return Arrays.asList(
                "-d", "opcache.enable=0",
                "-d", "opcache.enable_cli=0",
                "-d", "opcache.lockfile_path=" + tmp,
                "-d", "sys_temp_dir=" + tmp,
                "-d", "upload_tmp_dir=" + tmp,
                "-d", "session.save_path=" + tmp);
    }
}

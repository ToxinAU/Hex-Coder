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

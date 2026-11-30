package com.hex.coder;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Owns the one local web server (static files, PHP or Node). It lives for the whole app process
 * and is kept alive by ServerService, so the page stays reachable from a browser after the
 * preview screen is closed.
 */
final class ServerHost {

    interface Listener {
        void onReady(String baseUrl);

        void onError(String message);

        void onLog(String line);
    }

    static final class Config {
        final String mode; // "static", "php" or "node"
        final File docRoot;
        final File exe;
        final File home;
        final String script;

        private Config(String mode, File docRoot, File exe, File home, String script) {
            this.mode = mode;
            this.docRoot = docRoot;
            this.exe = exe;
            this.home = home;
            this.script = script;
        }

        static Config staticSite(File docRoot) {
            return new Config("static", docRoot, null, null, null);
        }

        static Config php(File docRoot, File exe, File home) {
            return new Config("php", docRoot, exe, home, null);
        }

        static Config node(File docRoot, File exe, File home, String script) {
            return new Config("node", docRoot, exe, home, script);
        }

        String key() {
            return mode + "|" + docRoot + "|" + script + "|" + exe;
        }
    }

    private static final int MAX_LOG_LINES = 300;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<String> LOG = new ArrayList<>();

    private static Listener listener;
    private static LocalServer staticServer;
    private static RuntimeProcess process;
    private static String key = "";
    private static int port;
    private static boolean lan;
    private static boolean running;

    private ServerHost() {
    }

    /** Receives events on the main thread. Earlier log lines are replayed. */
    static synchronized void attach(Listener l) {
        listener = l;
        for (String line : new ArrayList<>(LOG)) l.onLog(line);
    }

    static synchronized void detach(Listener l) {
        if (listener == l) listener = null;
    }

    static synchronized boolean isRunning() {
        return running;
    }

    static synchronized String baseUrl() {
        return running ? "http://127.0.0.1:" + port : null;
    }

    /** Address other devices on the Wi-Fi can use, or null when sharing is off. */
    static synchronized String lanUrl() {
        if (!running || !lan) return null;
        String ip = lanAddress();
        return ip == null ? null : "http://" + ip + ":" + port;
    }

    static void start(Context context, Config config, int preferredPort, boolean lanShare) {
        Context app = context.getApplicationContext();
        String newKey = config.key() + "|" + lanShare;
        synchronized (ServerHost.class) {
            if (running && newKey.equals(key)) {
                if (listener != null) listener.onReady(baseUrl());
                return;
            }
        }
        stopServers();
        new Thread(() -> {
            try {
                int boundPort;
                LocalServer site = null;
                RuntimeProcess runtime = null;
                if (config.mode.equals("static")) {
                    site = new LocalServer(config.docRoot);
                    boundPort = site.start(preferredPort, lanShare);
                } else {
                    runtime = new RuntimeProcess();
                    Map<String, String> env = new HashMap<>();
                    RuntimeEnv.common(env, app, config.home);
                    RuntimeProcess.CommandBuilder command;
                    if (config.mode.equals("php")) {
                        env.put("PHPRC", config.home.getAbsolutePath());
                        command = (p, host) -> {
                            List<String> c = new ArrayList<>();
                            c.add(config.exe.getAbsolutePath());
                            c.addAll(RuntimeEnv.phpFlags(app));
                            c.addAll(Arrays.asList("-S", host + ":" + p, "-t",
                                    config.docRoot.getAbsolutePath()));
                            return c;
                        };
                    } else {
                        String conf = RuntimeEnv.opensslConf(config.home).getAbsolutePath();
                        command = (p, host) -> Arrays.asList(config.exe.getAbsolutePath(),
                                "--openssl-config=" + conf, config.script);
                    }
                    boundPort = runtime.start(config.home, config.docRoot, preferredPort, lanShare,
                            command, env, ServerHost::log);
                }
                synchronized (ServerHost.class) {
                    staticServer = site;
                    process = runtime;
                    port = boundPort;
                    lan = lanShare;
                    key = newKey;
                    running = true;
                }
                MAIN.post(() -> {
                    ServerService.start(app);
                    Listener l = currentListener();
                    if (l != null) l.onReady(baseUrl());
                });
            } catch (IOException e) {
                String message = String.valueOf(e.getMessage());
                MAIN.post(() -> {
                    Listener l = currentListener();
                    if (l != null) l.onError(message);
                });
            }
        }, "hexcoder-server-start").start();
    }

    /** Stops the server and its background service. */
    static void stop(Context context) {
        stopServers();
        Context app = context.getApplicationContext();
        app.stopService(new Intent(app, ServerService.class));
    }

    private static synchronized Listener currentListener() {
        return listener;
    }

    private static synchronized void stopServers() {
        if (staticServer != null) staticServer.stop();
        if (process != null) process.stop();
        staticServer = null;
        process = null;
        running = false;
        key = "";
    }

    private static void log(String line) {
        synchronized (ServerHost.class) {
            LOG.add(line);
            while (LOG.size() > MAX_LOG_LINES) LOG.remove(0);
        }
        MAIN.post(() -> {
            Listener l = currentListener();
            if (l != null) l.onLog(line);
        });
    }

    private static String lanAddress() {
        try {
            List<NetworkInterface> all = Collections.list(NetworkInterface.getNetworkInterfaces());
            for (NetworkInterface ni : all) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) return a.getHostAddress();
                }
            }
        } catch (SocketException ignored) {
            // no network
        }
        return null;
    }
}

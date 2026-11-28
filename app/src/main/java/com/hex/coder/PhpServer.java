package com.hex.coder;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.function.Consumer;

/** Runs PHP's built-in web server (php -S) on 127.0.0.1 for a project folder. */
public final class PhpServer {

    private Process process;

    /** Starts the server and returns its port. Blocks until it accepts connections. */
    public int start(File php, File phpHome, File docRoot, Consumer<String> log) throws IOException {
        int port;
        try (ServerSocket probe = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = probe.getLocalPort();
        }

        ProcessBuilder pb = new ProcessBuilder(
                php.getAbsolutePath(), "-S", "127.0.0.1:" + port, "-t", docRoot.getAbsolutePath());
        pb.directory(docRoot);
        pb.redirectErrorStream(true);
        Map<String, String> env = pb.environment();
        String libs = new File(phpHome, "lib").getAbsolutePath();
        String old = env.get("LD_LIBRARY_PATH");
        env.put("LD_LIBRARY_PATH", old == null || old.isEmpty() ? libs : libs + ":" + old);
        env.put("PHPRC", phpHome.getAbsolutePath());
        process = pb.start();

        Process p = process;
        Thread reader = new Thread(() -> {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = in.readLine()) != null) log.accept(line);
            } catch (IOException ignored) {
                // process ended
            }
        }, "hexcoder-php-log");
        reader.setDaemon(true);
        reader.start();

        long deadline = System.currentTimeMillis() + 6000;
        while (System.currentTimeMillis() < deadline) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress("127.0.0.1", port), 200);
                return port;
            } catch (IOException notYet) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        stop();
        throw new IOException("PHP did not start");
    }

    public void stop() {
        if (process != null) process.destroy();
    }
}

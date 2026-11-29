package com.hex.coder;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Starts a runtime (PHP, Node, ...) as a local web server on 127.0.0.1 and waits for it. */
public final class RuntimeProcess {

    public interface CommandBuilder {
        /** Full command line (executable first) for the chosen port and host address. */
        List<String> build(int port, String host);
    }

    private Process process;

    /** Returns the port once the server accepts connections. Blocks, so call off the UI thread. */
    public int start(File home, File workDir, int preferredPort, boolean lan, CommandBuilder command,
                     Map<String, String> extraEnv, Consumer<String> log) throws IOException {
        InetAddress address = lan ? null : InetAddress.getByName("127.0.0.1");
        int port = pickPort(preferredPort, address);
        String host = lan ? "0.0.0.0" : "127.0.0.1";

        ProcessBuilder pb = new ProcessBuilder(command.build(port, host));
        pb.directory(workDir);
        pb.redirectErrorStream(true);
        Map<String, String> env = pb.environment();
        String libs = new File(home, "lib").getAbsolutePath();
        String old = env.get("LD_LIBRARY_PATH");
        env.put("LD_LIBRARY_PATH", old == null || old.isEmpty() ? libs : libs + ":" + old);
        env.putAll(extraEnv);
        env.put("PORT", String.valueOf(port));
        env.put("HOST", host);
        process = pb.start();

        Process p = process;
        Thread reader = new Thread(() -> {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = in.readLine()) != null) log.accept(line);
            } catch (IOException ignored) {
                // process ended
            }
        }, "hexcoder-runtime-log");
        reader.setDaemon(true);
        reader.start();

        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline) {
            if (!alive(p)) break;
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
        throw new IOException("The server did not start. Check the console for details.");
    }

    /** The preferred port if it is free, otherwise any free port. */
    private static int pickPort(int preferred, InetAddress address) throws IOException {
        if (preferred > 0) {
            try (ServerSocket probe = new ServerSocket()) {
                probe.setReuseAddress(true);
                probe.bind(address == null ? new InetSocketAddress(preferred)
                        : new InetSocketAddress(address, preferred));
                return preferred;
            } catch (IOException busy) {
                // fall through to a random port
            }
        }
        try (ServerSocket probe = new ServerSocket()) {
            probe.bind(address == null ? new InetSocketAddress(0) : new InetSocketAddress(address, 0));
            return probe.getLocalPort();
        }
    }

    /** Process.isAlive needs API 26, so check through exitValue. */
    private static boolean alive(Process p) {
        try {
            p.exitValue();
            return false;
        } catch (IllegalThreadStateException running) {
            return true;
        }
    }

    public void stop() {
        if (process != null) process.destroy();
    }
}

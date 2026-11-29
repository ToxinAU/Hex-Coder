package com.hex.coder;

import android.net.Uri;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Tiny static file server bound to 127.0.0.1, used by the preview. */
public final class LocalServer {

    private final File root;
    private final ExecutorService pool = Executors.newFixedThreadPool(6);
    private ServerSocket socket;

    public LocalServer(File root) {
        this.root = root;
    }

    /**
     * Starts listening and returns the port. Tries the preferred port first and falls back to a
     * free one. With lan the server is reachable from other devices on the same network.
     */
    public int start(int preferredPort, boolean lan) throws IOException {
        InetAddress address = lan ? null : InetAddress.getByName("127.0.0.1");
        ServerSocket bound = null;
        if (preferredPort > 0) {
            try {
                bound = bind(preferredPort, address);
            } catch (IOException busy) {
                bound = null;
            }
        }
        socket = bound != null ? bound : bind(0, address);
        Thread thread = new Thread(this::acceptLoop, "hexcoder-http");
        thread.setDaemon(true);
        thread.start();
        return socket.getLocalPort();
    }

    private static ServerSocket bind(int port, InetAddress address) throws IOException {
        ServerSocket s = new ServerSocket();
        try {
            s.setReuseAddress(true);
            s.bind(address == null ? new InetSocketAddress(port) : new InetSocketAddress(address, port), 32);
        } catch (IOException e) {
            s.close();
            throw e;
        }
        return s;
    }

    public void stop() {
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
        }
        pool.shutdownNow();
    }

    private void acceptLoop() {
        while (!socket.isClosed()) {
            try {
                Socket client = socket.accept();
                pool.execute(() -> handle(client));
            } catch (IOException | RuntimeException e) {
                break;
            }
        }
    }

    private void handle(Socket client) {
        try (Socket c = client) {
            c.setSoTimeout(15000);
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(c.getInputStream(), StandardCharsets.ISO_8859_1));
            String request = in.readLine();
            if (request == null) return;
            String header;
            while ((header = in.readLine()) != null && !header.isEmpty()) {
                // headers are not needed
            }
            OutputStream out = c.getOutputStream();
            String[] parts = request.split(" ");
            if (parts.length < 2 || !(parts[0].equals("GET") || parts[0].equals("HEAD"))) {
                sendText(out, 405, "Method Not Allowed", "405 Method Not Allowed");
                return;
            }
            boolean headOnly = parts[0].equals("HEAD");
            String target = parts[1];
            int cut = target.indexOf('?');
            if (cut >= 0) target = target.substring(0, cut);
            cut = target.indexOf('#');
            if (cut >= 0) target = target.substring(0, cut);
            target = Uri.decode(target);

            File file = locate(target);
            if (file == null) {
                sendText(out, 404, "Not Found", "404 Not Found: " + target);
                return;
            }
            String head = "HTTP/1.1 200 OK\r\n"
                    + "Content-Type: " + mimeOf(file.getName()) + "\r\n"
                    + "Content-Length: " + file.length() + "\r\n"
                    + "Cache-Control: no-store\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.ISO_8859_1));
            if (!headOnly) {
                try (InputStream fileIn = new FileInputStream(file)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = fileIn.read(buf)) != -1) out.write(buf, 0, n);
                }
            }
            out.flush();
        } catch (IOException ignored) {
            // client went away
        }
    }

    /** Maps a URL path to a file inside the root, or null if missing or outside the root. */
    private File locate(String target) throws IOException {
        File base = root.getCanonicalFile();
        String rel = target.startsWith("/") ? target.substring(1) : target;
        File file = new File(base, rel).getCanonicalFile();
        boolean inside = file.equals(base) || file.getPath().startsWith(base.getPath() + File.separator);
        if (!inside) return null;
        if (file.isDirectory()) file = new File(file, "index.html");
        return file.isFile() ? file : null;
    }

    private void sendText(OutputStream out, int code, String reason, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + code + " " + reason + "\r\n"
                + "Content-Type: text/plain; charset=utf-8\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(bytes);
        out.flush();
    }

    private static String mimeOf(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        String ext = dot < 0 ? "" : n.substring(dot + 1);
        switch (ext) {
            case "html":
            case "htm":
                return "text/html; charset=utf-8";
            case "css":
                return "text/css; charset=utf-8";
            case "js":
            case "mjs":
                return "application/javascript; charset=utf-8";
            case "json":
                return "application/json; charset=utf-8";
            case "txt":
            case "md":
                return "text/plain; charset=utf-8";
            case "xml":
                return "application/xml; charset=utf-8";
            case "svg":
                return "image/svg+xml";
            case "png":
                return "image/png";
            case "jpg":
            case "jpeg":
                return "image/jpeg";
            case "gif":
                return "image/gif";
            case "webp":
                return "image/webp";
            case "ico":
                return "image/x-icon";
            case "woff":
                return "font/woff";
            case "woff2":
                return "font/woff2";
            case "mp3":
                return "audio/mpeg";
            case "mp4":
                return "video/mp4";
            case "wasm":
                return "application/wasm";
            default:
                return "application/octet-stream";
        }
    }
}

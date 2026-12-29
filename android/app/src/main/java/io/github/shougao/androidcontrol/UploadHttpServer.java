package io.github.shougao.androidcontrol;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

final class UploadHttpServer {
    interface Listener {
        void onLog(String message);

        void onImageSaved(boolean ok, String message);
    }

    private static final int MAX_BODY_BYTES = 20 * 1024 * 1024;
    private final Context context;
    private final Listener listener;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private ServerSocket serverSocket;

    UploadHttpServer(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    boolean isRunning() {
        return running.get();
    }

    synchronized void start(int port) throws Exception {
        if (running.get()) {
            return;
        }
        serverSocket = new ServerSocket(port);
        serverSocket.setReuseAddress(true);
        running.set(true);
        executor.execute(() -> acceptLoop(port));
    }

    synchronized void stop() {
        running.set(false);
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (Exception ignored) {
            }
            serverSocket = null;
        }
    }

    private void acceptLoop(int port) {
        log("listener state: ready(" + port + ")");
        while (running.get()) {
            try {
                Socket socket = serverSocket.accept();
                executor.execute(() -> handle(socket));
            } catch (Exception ex) {
                if (running.get()) {
                    log("accept error: " + ex.getMessage());
                }
            }
        }
        log("listener state: stopped");
    }

    private void handle(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(10000);
            HttpRequest request = readRequest(s.getInputStream());
            if (request == null) {
                respond(s.getOutputStream(), 400, "text/plain; charset=utf-8", "invalid request");
                return;
            }
            process(request, s.getOutputStream());
        } catch (Exception ex) {
            log("connection error: " + ex.getMessage());
        }
    }

    private void process(HttpRequest request, OutputStream out) throws Exception {
        log("request: " + request.method + " " + request.path + " content-type=" + request.contentType);
        if ("GET".equals(request.method) && "/health".equals(request.path)) {
            respond(out, 200, "application/json", "{\"ok\":true}");
            return;
        }
        if (!"POST".equals(request.method) || !"/upload".equals(request.path)) {
            respond(out, 404, "text/plain; charset=utf-8", "not found");
            return;
        }
        if (request.body.length == 0) {
            respond(out, 400, "text/plain; charset=utf-8", "empty body");
            return;
        }
        PhotoLibrarySaver.saveImageData(context, request.body, request.contentType, (ok, message) -> {
            listener.onImageSaved(ok, message);
            try {
                if (ok) {
                    respond(out, 200, "application/json", "{\"ok\":true,\"message\":\"" + escapeJson(message) + "\"}");
                } else {
                    respond(out, 500, "application/json", "{\"ok\":false,\"error\":\"" + escapeJson(message) + "\"}");
                }
            } catch (Exception ex) {
                log("send error: " + ex.getMessage());
            }
        });
    }

    private HttpRequest readRequest(InputStream in) throws Exception {
        ByteArrayOutputStream headerBuffer = new ByteArrayOutputStream();
        int matched = 0;
        int b;
        byte[] delimiter = new byte[]{'\r', '\n', '\r', '\n'};
        while ((b = in.read()) != -1) {
            headerBuffer.write(b);
            if (b == delimiter[matched]) {
                matched++;
                if (matched == delimiter.length) {
                    break;
                }
            } else {
                matched = b == delimiter[0] ? 1 : 0;
            }
            if (headerBuffer.size() > 8192) {
                throw new IllegalArgumentException("headers too large");
            }
        }
        if (matched != delimiter.length) {
            return null;
        }
        String headerText = headerBuffer.toString(StandardCharsets.UTF_8.name());
        String[] lines = headerText.split("\\r\\n");
        if (lines.length == 0) {
            return null;
        }
        String[] start = lines[0].split(" ");
        if (start.length < 2) {
            return null;
        }
        Map<String, String> headers = new HashMap<>();
        for (int i = 1; i < lines.length; i++) {
            int idx = lines[i].indexOf(':');
            if (idx > 0) {
                headers.put(lines[i].substring(0, idx).trim().toLowerCase(Locale.US), lines[i].substring(idx + 1).trim());
            }
        }
        int contentLength = 0;
        String lengthText = headers.get("content-length");
        if (lengthText != null && !lengthText.isEmpty()) {
            contentLength = Integer.parseInt(lengthText);
        }
        if (contentLength < 0 || contentLength > MAX_BODY_BYTES) {
            throw new IllegalArgumentException("payload too large");
        }
        byte[] body = new byte[contentLength];
        int offset = 0;
        while (offset < contentLength) {
            int n = in.read(body, offset, contentLength - offset);
            if (n < 0) {
                return null;
            }
            offset += n;
        }
        return new HttpRequest(start[0].toUpperCase(Locale.US), start[1], headers.getOrDefault("content-type", "application/octet-stream"), body);
    }

    private void respond(OutputStream out, int status, String contentType, String body) throws Exception {
        String statusText;
        switch (status) {
            case 200:
                statusText = "OK";
                break;
            case 400:
                statusText = "Bad Request";
                break;
            case 404:
                statusText = "Not Found";
                break;
            case 413:
                statusText = "Payload Too Large";
                break;
            case 500:
                statusText = "Internal Server Error";
                break;
            default:
                statusText = "Status";
        }
        byte[] bodyData = body.getBytes(StandardCharsets.UTF_8);
        String header = "HTTP/1.1 " + status + " " + statusText + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + bodyData.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        out.write(bodyData);
        out.flush();
    }

    private void log(String message) {
        listener.onLog(message);
    }

    private static String escapeJson(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }

    private static final class HttpRequest {
        final String method;
        final String path;
        final String contentType;
        final byte[] body;

        HttpRequest(String method, String path, String contentType, byte[] body) {
            this.method = method;
            this.path = path;
            this.contentType = contentType;
            this.body = body;
        }
    }
}

package com.termux.x11.sysint;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lightweight loopback-only (127.0.0.1) bridge exposing HTTP/1.1 + NDJSON RPC
 * for Termux and third-party Linux desktop environments such as XENUS.
 * Runs only when explicitly opted-in; never uses a background Android Service.
 */
public final class SysIntBridgeServer {
    private static final String TAG = "SysIntBridgeServer";
    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final int SOCKET_TIMEOUT_MS = 5000;

    private final SysIntTokenStore tokenStore;
    private final SysIntDispatcher dispatcher;
    private final AtomicBoolean running = new AtomicBoolean(false);

    private ServerSocket serverSocket;
    private Thread acceptThread;
    private ExecutorService workerPool;

    public SysIntBridgeServer(@NonNull SysIntTokenStore tokenStore, @NonNull SysIntDispatcher dispatcher) {
        this.tokenStore = tokenStore;
        this.dispatcher = dispatcher;
    }

    public synchronized void start(int port) throws IOException {
        if (running.get()) {
            return;
        }
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        serverSocket = new ServerSocket(port, 16, loopback);
        running.set(true);
        workerPool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "sysint-bridge-worker");
            t.setDaemon(true);
            return t;
        });
        acceptThread = new Thread(this::acceptLoop, "sysint-bridge-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        Log.i(TAG, "Started XENUS SysInt bridge on 127.0.0.1:" + serverSocket.getLocalPort());
    }

    public synchronized void stop() {
        running.set(false);
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {}
            serverSocket = null;
        }
        if (workerPool != null) {
            workerPool.shutdownNow();
            workerPool = null;
        }
        acceptThread = null;
    }

    public boolean isRunning() {
        return running.get() && serverSocket != null && !serverSocket.isClosed();
    }

    public int getListeningPort() {
        ServerSocket ss = serverSocket;
        return ss != null ? ss.getLocalPort() : -1;
    }

    private void acceptLoop() {
        while (running.get()) {
            try {
                ServerSocket ss = serverSocket;
                if (ss == null || ss.isClosed()) break;
                Socket client = ss.accept();
                ExecutorService pool = workerPool;
                if (pool != null && !pool.isShutdown()) {
                    pool.submit(() -> handleClient(client));
                } else {
                    client.close();
                }
            } catch (IOException e) {
                if (running.get()) {
                    Log.w(TAG, "Accept error: " + e.getMessage());
                }
                break;
            }
        }
    }

    private void handleClient(@NonNull Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(SOCKET_TIMEOUT_MS);
            BufferedInputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();

            String firstLine = readAsciiLine(in);
            if (firstLine == null || firstLine.isEmpty()) {
                return;
            }

            if (firstLine.trim().startsWith("{")) {
                handleNdjsonSession(firstLine, in, out);
            } else {
                handleHttpRequest(firstLine, in, out);
            }
        } catch (Exception e) {
            Log.d(TAG, "Client session ended: " + e.getMessage());
        }
    }

    private void handleNdjsonSession(
            @NonNull String firstLine,
            @NonNull BufferedInputStream in,
            @NonNull OutputStream out
    ) throws IOException {
        String line = firstLine;
        while (line != null) {
            if (!line.trim().isEmpty()) {
                JSONObject response = processNdjsonLine(line.trim());
                byte[] payload = (response.toString() + "\n").getBytes(StandardCharsets.UTF_8);
                out.write(payload);
                out.flush();
            }
            line = readAsciiLine(in);
        }
    }

    @NonNull
    private JSONObject processNdjsonLine(@NonNull String line) {
        String id = null;
        try {
            JSONObject req = new JSONObject(line);
            if (req.has("id") && !req.isNull("id")) {
                id = String.valueOf(req.opt("id"));
            }
            String token = req.optString("token", "");
            if (!tokenStore.isValidToken(token)) {
                return attachId(SysIntResult.error(SysIntStatus.UNAUTHORIZED, "Invalid or missing bearer token").toJson(), id);
            }
            String method = req.optString("method", "");
            JSONObject params = req.optJSONObject("params");
            SysIntResult result = dispatcher.dispatch(method, params);
            return attachId(result.toJson(), id);
        } catch (JSONException e) {
            return attachId(SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "Malformed JSON: " + e.getMessage()).toJson(), id);
        }
    }

    @NonNull
    private static JSONObject attachId(@NonNull JSONObject json, @Nullable String id) {
        if (id != null) {
            try {
                json.put("id", id);
            } catch (JSONException ignored) {}
        }
        return json;
    }

    private void handleHttpRequest(
            @NonNull String requestLine,
            @NonNull BufferedInputStream in,
            @NonNull OutputStream out
    ) throws IOException {
        String[] parts = requestLine.split(" ");
        if (parts.length < 2) {
            writeHttpResponse(out, 400, SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "Malformed HTTP request line").toJson());
            return;
        }
        String httpMethod = parts[0].toUpperCase(Locale.US);
        String rawPath = parts[1];

        Map<String, String> headers = new HashMap<>();
        String headerLine;
        while ((headerLine = readAsciiLine(in)) != null && !headerLine.isEmpty()) {
            int colon = headerLine.indexOf(':');
            if (colon > 0) {
                String name = headerLine.substring(0, colon).trim().toLowerCase(Locale.US);
                String val = headerLine.substring(colon + 1).trim();
                headers.put(name, val);
            }
        }

        int contentLength = 0;
        String clHeader = headers.get("content-length");
        if (clHeader != null) {
            try {
                contentLength = Integer.parseInt(clHeader);
            } catch (NumberFormatException e) {
                writeHttpResponse(out, 400, SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "Invalid Content-Length").toJson());
                return;
            }
        }
        if (contentLength < 0 || contentLength > MAX_BODY_BYTES) {
            writeHttpResponse(out, 413, SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "Request body too large").toJson());
            return;
        }

        byte[] bodyBytes = contentLength > 0 ? readExactBytes(in, contentLength) : new byte[0];

        if ("GET".equals(httpMethod) && "/v1/health".equals(stripQuery(rawPath))) {
            JSONObject health = new JSONObject();
            try {
                health.put("ok", true);
                health.put("apiVersion", SysIntResult.API_VERSION);
                health.put("service", "termux-x11-sysint");
            } catch (JSONException ignored) {}
            writeHttpResponse(out, 200, health);
            return;
        }

        String token = extractToken(headers);
        if (!tokenStore.isValidToken(token)) {
            writeHttpResponse(out, 401, SysIntResult.error(SysIntStatus.UNAUTHORIZED, "Missing or invalid Bearer token").toJson());
            return;
        }

        String cleanPath = stripQuery(rawPath);
        if ("POST".equals(httpMethod) && "/v1/rpc".equals(cleanPath)) {
            try {
                String bodyText = new String(bodyBytes, StandardCharsets.UTF_8);
                JSONObject req = bodyText.trim().isEmpty() ? new JSONObject() : new JSONObject(bodyText);
                String method = req.optString("method", "");
                JSONObject params = req.optJSONObject("params");
                SysIntResult res = dispatcher.dispatch(method, params);
                writeHttpResponse(out, res.status.httpCode, res.toJson());
            } catch (JSONException e) {
                writeHttpResponse(out, 400, SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "Malformed JSON body: " + e.getMessage()).toJson());
            }
            return;
        }

        String mappedMethod = SysIntDispatcher.mapHttpRouteToMethod(httpMethod, rawPath);
        if (mappedMethod == null) {
            writeHttpResponse(out, 404, SysIntResult.error(SysIntStatus.UNSUPPORTED, "Unknown endpoint: " + httpMethod + " " + cleanPath).toJson());
            return;
        }

        JSONObject params = parseQueryParams(rawPath);
        if (bodyBytes.length > 0) {
            try {
                JSONObject bodyJson = new JSONObject(new String(bodyBytes, StandardCharsets.UTF_8));
                java.util.Iterator<String> keys = bodyJson.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    params.put(k, bodyJson.get(k));
                }
            } catch (JSONException e) {
                writeHttpResponse(out, 400, SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "Malformed JSON body: " + e.getMessage()).toJson());
                return;
            }
        }

        SysIntResult res = dispatcher.dispatch(mappedMethod, params);
        writeHttpResponse(out, res.status.httpCode, res.toJson());
    }

    @Nullable
    private static String extractToken(@NonNull Map<String, String> headers) {
        String auth = headers.get("authorization");
        if (auth != null && auth.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return auth.substring(7).trim();
        }
        return headers.get("x-sysint-token");
    }

    @NonNull
    private static String stripQuery(@NonNull String path) {
        int q = path.indexOf('?');
        return q >= 0 ? path.substring(0, q) : path;
    }

    @NonNull
    private static JSONObject parseQueryParams(@NonNull String rawPath) {
        JSONObject params = new JSONObject();
        int q = rawPath.indexOf('?');
        if (q < 0 || q + 1 >= rawPath.length()) {
            return params;
        }
        String query = rawPath.substring(q + 1);
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            try {
                String k = URLDecoder.decode(eq >= 0 ? pair.substring(0, eq) : pair, StandardCharsets.UTF_8.name());
                String v = eq >= 0 ? URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8.name()) : "";
                params.put(k, v);
            } catch (Exception ignored) {}
        }
        return params;
    }

    private static void writeHttpResponse(@NonNull OutputStream out, int statusCode, @NonNull JSONObject body) throws IOException {
        byte[] jsonBytes = body.toString().getBytes(StandardCharsets.UTF_8);
        String reason;
        switch (statusCode) {
            case 200: reason = "OK"; break;
            case 400: reason = "Bad Request"; break;
            case 401: reason = "Unauthorized"; break;
            case 403: reason = "Forbidden"; break;
            case 404: reason = "Not Found"; break;
            case 413: reason = "Payload Too Large"; break;
            case 501: reason = "Not Implemented"; break;
            case 504: reason = "Gateway Timeout"; break;
            default: reason = "Internal Server Error"; break;
        }
        String headers = "HTTP/1.1 " + statusCode + " " + reason + "\r\n"
                + "Content-Type: application/json; charset=utf-8\r\n"
                + "Content-Length: " + jsonBytes.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(headers.getBytes(StandardCharsets.US_ASCII));
        out.write(jsonBytes);
        out.flush();
    }

    @Nullable
    private static String readAsciiLine(@NonNull InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        boolean any = false;
        while ((b = in.read()) != -1) {
            any = true;
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                buf.write(b);
                if (buf.size() > MAX_BODY_BYTES) {
                    throw new IOException("Line exceeded maximum size");
                }
            }
        }
        return any ? buf.toString(StandardCharsets.UTF_8.name()) : null;
    }

    @NonNull
    private static byte[] readExactBytes(@NonNull InputStream in, int length) throws IOException {
        byte[] data = new byte[length];
        int offset = 0;
        while (offset < length) {
            int read = in.read(data, offset, length - offset);
            if (read == -1) {
                throw new IOException("Unexpected EOF reading HTTP body");
            }
            offset += read;
        }
        return data;
    }
}

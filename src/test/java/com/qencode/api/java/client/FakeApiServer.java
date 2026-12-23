package com.qencode.api.java.client;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A small HTTP server on localhost that answers like the API and records what the client sent.
 */
class FakeApiServer implements HttpHandler {

    static class RecordedRequest {
        String method;
        String path;
        String userAgent;
        String contentType;
        Map<String, String> form;
    }

    private static class Reply {
        final int status;
        final String body;

        Reply(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    private final HttpServer server;
    private final Map<String, Reply> replies = new HashMap<String, Reply>();
    private final List<RecordedRequest> requests = new ArrayList<RecordedRequest>();

    FakeApiServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this);
        server.start();
        reply("/v1/access_token", 200,
                "{\"error\": 0, \"token\": \"session-1\", \"expire\": \"2030-08-02T13:42:23\"}");
        reply("/v1/create_task", 200,
                "{\"error\": 0, \"task_token\": \"task-1\", \"upload_url\": \"" + baseUrl() + "/v1/upload_file\"}");
        String started = "{\"error\": 0, \"status_url\": \"" + baseUrl() + "/v1/status\"}";
        reply("/v1/start_encode", 200, started);
        reply("/v1/start_encode2", 200, started);
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    String apiUrl() {
        return baseUrl() + "/v1";
    }

    synchronized void reply(String path, int status, String body) {
        replies.put(path, new Reply(status, body));
    }

    synchronized RecordedRequest lastRequest() {
        return requests.get(requests.size() - 1);
    }

    void stop() {
        server.stop(0);
    }

    @Override
    public synchronized void handle(HttpExchange exchange) throws IOException {
        RecordedRequest request = new RecordedRequest();
        request.method = exchange.getRequestMethod();
        request.path = exchange.getRequestURI().getPath();
        request.userAgent = exchange.getRequestHeaders().getFirst("User-Agent");
        request.contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        request.form = parseForm(readAll(exchange.getRequestBody()));
        requests.add(request);

        Reply reply = replies.get(request.path);
        if (reply == null) {
            reply = new Reply(404, "no such method: " + request.path);
        }
        byte[] body = reply.body.getBytes("UTF-8");
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(reply.status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) != -1) {
            out.write(buffer, 0, n);
        }
        return out.toString("UTF-8");
    }

    private static Map<String, String> parseForm(String body) throws UnsupportedEncodingException {
        Map<String, String> form = new HashMap<String, String>();
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                form.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"),
                        URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
            }
        }
        return form;
    }
}

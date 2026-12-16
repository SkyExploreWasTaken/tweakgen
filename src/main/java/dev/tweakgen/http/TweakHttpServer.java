/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.http;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.tweakgen.request.RequestManager;
import dev.tweakgen.request.RequestStatus;
import dev.tweakgen.request.TweakRequest;
import dev.tweakgen.runtime.TweakManager;
import dev.tweakgen.runtime.TweakMeta;
import dev.tweakgen.runtime.TweakOperationResult;
import dev.tweakgen.runtime.TweakSubmission;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Embedded HTTP REST API allowing AI CLIs (Claude Code, Antigravity CLI, etc.)
 * to receive tweak requests, submit Java tweaks, and inspect server logs/state.
 */
public class TweakHttpServer {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public interface ServerBridge {
        Map<String, Object> getServerInfo();
        void notifyPlayer(String playerUuid, String message);
        default void notifyActionBar(String playerUuid, String message) {}
    }

    private final String host;
    private final int port;
    private final String authToken;
    private final TweakManager tweakManager;
    private final RequestManager requestManager;
    private final LogBufferHandler logBuffer;
    private final ServerBridge serverBridge;
    private final Logger logger;
    private volatile boolean requireLoadApproval;

    private HttpServer server;
    private ExecutorService executor;

    public TweakHttpServer(
            String host,
            int port,
            String authToken,
            boolean requireLoadApproval,
            TweakManager tweakManager,
            RequestManager requestManager,
            LogBufferHandler logBuffer,
            ServerBridge serverBridge,
            Logger logger
    ) {
        this.host = host;
        this.port = port;
        this.authToken = authToken == null ? "" : authToken.trim();
        this.requireLoadApproval = requireLoadApproval;
        this.tweakManager = tweakManager;
        this.requestManager = requestManager;
        this.logBuffer = logBuffer;
        this.serverBridge = serverBridge;
        this.logger = logger;
    }

    public void setRequireLoadApproval(boolean requireLoadApproval) {
        this.requireLoadApproval = requireLoadApproval;
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(host, port), 0);
        executor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);

        server.createContext("/api/health", this::handleHealth);
        server.createContext("/api/requests", this::handleRequests);
        server.createContext("/api/tweaks", this::handleTweaks);
        server.createContext("/api/server/logs", this::handleLogs);
        server.createContext("/api/server/info", this::handleServerInfo);

        server.start();
        logger.info("TweakGen HTTP API listening on http://" + host + ":" + getBoundPort());
    }

    public int getBoundPort() {
        return server != null ? server.getAddress().getPort() : port;
    }

    public void stop() {
        if (server != null) {
            server.stop(1);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    private void handleHealth(HttpExchange ex) throws IOException {
        if (!authenticate(ex)) return;
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendError(ex, 405, "Method not allowed");
            return;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "ok");
        body.put("mode", requestManager.getMode().name());
        body.put("requireLoadApproval", requireLoadApproval);
        body.put("queuedRequests", requestManager.listRequests(RequestStatus.QUEUED).size());
        body.put("activeTweaks", tweakManager.listMetas().stream().filter(TweakMeta::isEnabled).count());
        sendJson(ex, 200, body);
    }

    private void handleRequests(HttpExchange ex) throws IOException {
        if (!authenticate(ex)) return;
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod().toUpperCase();

        if ("/api/requests".equals(path) && "GET".equals(method)) {
            Map<String, String> query = parseQuery(ex.getRequestURI().getRawQuery());
            RequestStatus filter = null;
            if (query.containsKey("status")) {
                try {
                    filter = RequestStatus.valueOf(query.get("status").toUpperCase());
                } catch (IllegalArgumentException e) {
                    sendError(ex, 400, "Invalid status filter");
                    return;
                }
            }
            sendJson(ex, 200, Map.of("requests", requestManager.listRequests(filter)));
            return;
        }

        if ("/api/requests/next".equals(path) && "GET".equals(method)) {
            Map<String, String> query = parseQuery(ex.getRequestURI().getRawQuery());
            long waitSec = 0;
            if (query.containsKey("wait")) {
                try {
                    waitSec = Math.min(60, Math.max(0, Long.parseLong(query.get("wait"))));
                } catch (NumberFormatException ignored) {
                }
            }
            try {
                Optional<TweakRequest> next = requestManager.nextQueued(waitSec);
                if (next.isPresent()) {
                    sendJson(ex, 200, Map.of("request", next.get()));
                } else {
                    sendJson(ex, 204, null);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                sendError(ex, 503, "Interrupted");
            }
            return;
        }

        String prefix = "/api/requests/";
        if (path.startsWith(prefix)) {
            String rest = path.substring(prefix.length());
            String[] parts = rest.split("/");
            if (parts.length == 1 && "GET".equals(method)) {
                Optional<TweakRequest> req = requestManager.getRequest(parts[0]);
                if (req.isPresent()) {
                    sendJson(ex, 200, req.get());
                } else {
                    sendError(ex, 404, "Request not found");
                }
                return;
            }
            if (parts.length == 2 && "POST".equals(method)) {
                String id = parts[0];
                String action = parts[1];
                if ("claim".equals(action)) {
                    if (requestManager.claim(id)) {
                        TweakRequest claimed = requestManager.getRequest(id).orElseThrow();
                        serverBridge.notifyActionBar(claimed.getRequesterUuid(),
                                "§e[TweakGen] AI is building your tweak (" + id + ")...");
                        sendJson(ex, 200, claimed);
                    } else {
                        sendError(ex, 409, "Request cannot be claimed");
                    }
                    return;
                }
                if ("reject".equals(action)) {
                    Map<?, ?> payload = readJsonBody(ex, Map.class);
                    String reason = payload != null && payload.get("reason") != null
                            ? payload.get("reason").toString()
                            : "Rejected by AI";
                    if (requestManager.deny(id, reason)) {
                        requestManager.getRequest(id).ifPresent(r ->
                                serverBridge.notifyPlayer(r.getRequesterUuid(),
                                        "§c[TweakGen] Request " + id + " rejected: " + reason));
                        sendJson(ex, 200, requestManager.getRequest(id).orElseThrow());
                    } else {
                        sendError(ex, 409, "Request cannot be rejected");
                    }
                    return;
                }
            }
        }

        sendError(ex, 404, "Not found");
    }

    private void handleTweaks(HttpExchange ex) throws IOException {
        if (!authenticate(ex)) return;
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod().toUpperCase();

        if ("/api/tweaks".equals(path)) {
            if ("GET".equals(method)) {
                sendJson(ex, 200, Map.of("tweaks", tweakManager.listMetas()));
                return;
            }
            if ("POST".equals(method)) {
                TweakSubmission sub;
                try {
                    sub = readJsonBody(ex, TweakSubmission.class);
                } catch (JsonSyntaxException e) {
                    sendError(ex, 400, "Invalid JSON: " + e.getMessage());
                    return;
                }
                if (sub == null) {
                    sendError(ex, 400, "Empty body");
                    return;
                }

                boolean autoEnable = true;
                if (requireLoadApproval && sub.requestId() != null) {
                    Optional<TweakRequest> req = requestManager.getRequest(sub.requestId());
                    if (req.isPresent() && !req.get().isRequesterIsOp()) {
                        autoEnable = false;
                    }
                }

                TweakOperationResult result = tweakManager.submitAndCompile(sub, autoEnable);
                if ("LOADED".equals(result.status()) || "PENDING_APPROVAL".equals(result.status())) {
                    if (sub.requestId() != null) {
                        requestManager.markCompleted(sub.requestId(), sub.id());
                        requestManager.getRequest(sub.requestId()).ifPresent(r -> {
                            String msg = "LOADED".equals(result.status())
                                    ? "§a[TweakGen] Your tweak '" + sub.id() + "' is now live!"
                                    : "§e[TweakGen] Tweak '" + sub.id() + "' compiled and awaits admin /tweak approve-load " + sub.id();
                            serverBridge.notifyPlayer(r.getRequesterUuid(), msg);
                        });
                    }
                    sendJson(ex, 200, result);
                } else {
                    sendJson(ex, 422, result);
                }
                return;
            }
        }

        String prefix = "/api/tweaks/";
        if (path.startsWith(prefix)) {
            String rest = path.substring(prefix.length());
            String[] parts = rest.split("/");
            String id = parts[0];

            if (parts.length == 1 && "GET".equals(method)) {
                TweakMeta meta = tweakManager.getMeta(id);
                if (meta == null) {
                    sendError(ex, 404, "Tweak not found");
                    return;
                }
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("meta", meta);
                body.put("files", tweakManager.getSourceFiles(id));
                sendJson(ex, 200, body);
                return;
            }

            if (parts.length == 1 && "DELETE".equals(method)) {
                TweakOperationResult res = tweakManager.delete(id);
                sendJson(ex, "NOT_FOUND".equals(res.status()) ? 404 : 200, res);
                return;
            }

            if (parts.length == 2 && "POST".equals(method)) {
                String action = parts[1];
                TweakOperationResult res = switch (action) {
                    case "enable" -> tweakManager.enable(id);
                    case "disable" -> tweakManager.disable(id);
                    case "rollback" -> tweakManager.rollback(id);
                    default -> null;
                };
                if (res == null) {
                    sendError(ex, 404, "Unknown action: " + action);
                } else {
                    sendJson(ex, "NOT_FOUND".equals(res.status()) ? 404 : 200, res);
                }
                return;
            }
        }

        sendError(ex, 404, "Not found");
    }

    private void handleLogs(HttpExchange ex) throws IOException {
        if (!authenticate(ex)) return;
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendError(ex, 405, "Method not allowed");
            return;
        }
        Map<String, String> query = parseQuery(ex.getRequestURI().getRawQuery());
        int lines = 50;
        if (query.containsKey("lines")) {
            try {
                lines = Integer.parseInt(query.get("lines"));
            } catch (NumberFormatException ignored) {
            }
        }
        sendJson(ex, 200, Map.of("lines", logBuffer.getRecent(lines)));
    }

    private void handleServerInfo(HttpExchange ex) throws IOException {
        if (!authenticate(ex)) return;
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendError(ex, 405, "Method not allowed");
            return;
        }
        sendJson(ex, 200, serverBridge.getServerInfo());
    }

    private boolean authenticate(HttpExchange ex) throws IOException {
        if (authToken.isEmpty()) {
            return true;
        }
        String header = ex.getRequestHeaders().getFirst("Authorization");
        if (header != null && header.equals("Bearer " + authToken)) {
            return true;
        }
        sendError(ex, 401, "Unauthorized");
        return false;
    }

    private <T> T readJsonBody(HttpExchange ex, Class<T> type) throws IOException {
        try (InputStream is = ex.getRequestBody()) {
            String raw = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            if (raw.isBlank()) {
                return null;
            }
            return GSON.fromJson(raw, type);
        }
    }

    private void sendJson(HttpExchange ex, int status, Object body) throws IOException {
        if (body == null || status == 204) {
            ex.sendResponseHeaders(status, -1);
            ex.close();
            return;
        }
        byte[] bytes = GSON.toJson(body).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        } catch (IOException e) {
            logger.log(Level.FINE, "Error writing HTTP response", e);
        }
    }

    private void sendError(HttpExchange ex, int status, String message) throws IOException {
        sendJson(ex, status, Map.of("error", message));
    }

    private Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> map = new HashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) {
            return map;
        }
        for (String pair : rawQuery.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                String k = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                map.put(k, v);
            }
        }
        return map;
    }
}

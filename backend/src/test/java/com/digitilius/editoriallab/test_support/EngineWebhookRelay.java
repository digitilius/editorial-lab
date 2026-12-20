// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.test_support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Stand-in webhook endpoint on a free host port: accepts POSTs from the engine container, optionally
 * forwards them to the Spring app on {@code /engine/webhooks}, and records deliveries for assertions.
 */
public final class EngineWebhookRelay implements HttpHandler {

    public record Delivery(
            Instant receivedAt,
            String eventId,
            String eventType,
            String taskId,
            String taskDefinitionKey,
            String processInstanceId,
            int appStatus,
            String rawBody) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Duration FORWARD_TIMEOUT = Duration.ofSeconds(5);

    private final CopyOnWriteArrayList<Delivery> deliveries = new CopyOnWriteArrayList<>();
    private final HttpServer server;
    private final HttpClient forwardClient;
    private volatile Integer targetPort;

    private EngineWebhookRelay(HttpServer server, HttpClient forwardClient) {
        this.server = server;
        this.forwardClient = forwardClient;
    }

    /** Binds a daemon {@link HttpServer} on a random port and registers {@code /engine/webhooks}. */
    public static EngineWebhookRelay start() throws IOException {
        HttpServer httpServer = HttpServer.create(new InetSocketAddress(0), 0);
        HttpClient client = HttpClient.newBuilder().connectTimeout(FORWARD_TIMEOUT).build();
        EngineWebhookRelay relay = new EngineWebhookRelay(httpServer, client);
        httpServer.createContext("/engine/webhooks", relay);
        Executor executor = Executors.newThreadPerTaskExecutor(r -> {
            Thread thread = new Thread(r, "webhook-relay");
            thread.setDaemon(true);
            return thread;
        });
        httpServer.setExecutor(executor);
        httpServer.start();
        return relay;
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public void setTarget(Integer appPort) {
        this.targetPort = appPort;
    }

    public void clearTarget() {
        this.targetPort = null;
    }

    public void clearRecordedDeliveries() {
        deliveries.clear();
    }

    public List<Delivery> recordedDeliveries() {
        return List.copyOf(deliveries);
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            respond(exchange, 405, "Method Not Allowed");
            return;
        }
        byte[] body = exchange.getRequestBody().readAllBytes();
        Integer forwardPort = targetPort;
        if (forwardPort == null) {
            respond(exchange, 204, "");
            return;
        }
        String signature = exchange.getRequestHeaders().getFirst("X-Webhook-Signature");
        String eventIdHeader = exchange.getRequestHeaders().getFirst("X-Webhook-Event-Id");
        try {
            HttpRequest.Builder forward = HttpRequest.newBuilder()
                    .uri(URI.create("http://127.0.0.1:" + forwardPort + "/engine/webhooks"))
                    .timeout(FORWARD_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body));
            if (signature != null) {
                forward.header("X-Webhook-Signature", signature);
            }
            if (eventIdHeader != null) {
                forward.header("X-Webhook-Event-Id", eventIdHeader);
            }
            HttpResponse<byte[]> response = forwardClient.send(forward.build(), HttpResponse.BodyHandlers.ofByteArray());
            recordDelivery(body, response.statusCode());
            respond(exchange, response.statusCode(), "");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            respond(exchange, 503, "Interrupted");
        } catch (IOException e) {
            respond(exchange, 503, "Forward failed");
        }
    }

    private void recordDelivery(byte[] body, int appStatus) {
        String raw = new String(body, StandardCharsets.UTF_8);
        JsonNode root;
        try {
            root = JSON.readTree(raw);
        } catch (Exception e) {
            root = JSON.createObjectNode();
        }
        deliveries.add(new Delivery(
                Instant.now(),
                text(root, "eventId"),
                text(root, "eventType"),
                text(root, "taskId"),
                text(root, "taskDefinitionKey"),
                text(root, "processInstanceId"),
                appStatus,
                raw));
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        return value.asString();
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        } else {
            exchange.close();
        }
    }
}
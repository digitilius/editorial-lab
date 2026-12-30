// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication.wordpress;

import com.digitilius.editoriallab.publication.PublicationOutboundProperties;
import com.digitilius.editoriallab.publication.adapter.PublicationAdapterException;
import com.digitilius.editoriallab.publication.adapter.PublicationRequest;
import com.digitilius.editoriallab.publication.adapter.PublicationResult;
import com.digitilius.editoriallab.sources.url.SafeJsonHttpClient;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class WordPressPublicationAdapterTest {

    @Autowired
    ObjectMapper objectMapper;

    HttpServer server;
    int port;
    AtomicReference<String> lastAuth = new AtomicReference<>();
    AtomicReference<String> lastBody = new AtomicReference<>();
    AtomicInteger categoryCreates = new AtomicInteger();
    AtomicInteger tagCreates = new AtomicInteger();
    AtomicReference<String> categorySearchResponse = new AtomicReference<>("[]");
    AtomicReference<String> tagSearchResponse = new AtomicReference<>("[]");

    WordPressPublicationAdapter adapter;

    @BeforeEach
    void startServer() throws IOException {
        categoryCreates.set(0);
        tagCreates.set(0);
        categorySearchResponse.set("[]");
        tagSearchResponse.set("[]");
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.createContext("/wp-json/wp/v2/posts", exchange -> {
            lastAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if (exchange.getRequestURI().getQuery() != null && exchange.getRequestURI().getQuery().contains("slug=")) {
                String body = "[]";
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            } else {
                String body = "{\"id\":42,\"link\":\"http://127.0.0.1:" + port + "/post/42\"}";
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(201, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.createContext("/wp-json/wp/v2/categories", this::handleCategoryExchange);
        server.createContext("/wp-json/wp/v2/tags", this::handleTagExchange);
        server.start();
        PublicationOutboundProperties properties = new PublicationOutboundProperties();
        SafeJsonHttpClient httpClient = new SafeJsonHttpClient(
                properties,
                new com.digitilius.editoriallab.sources.url.PermissivePublicAddressPolicy(),
                host -> java.net.InetAddress.getAllByName(host));
        WordPressRestClient restClient = new WordPressRestClient(httpClient, objectMapper);
        adapter = new WordPressPublicationAdapter(restClient, objectMapper);
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void publishesWithBasicAuth() throws Exception {
        PublicationResult result = adapter.publish(request());
        assertThat(result.externalId()).isEqualTo("42");
        assertThat(lastAuth.get()).startsWith("Basic ");
        assertThat(lastBody.get()).contains("\"status\":\"publish\"");
        assertThat(categoryCreates.get()).isZero();
        assertThat(tagCreates.get()).isZero();
    }

    @Test
    void createsCategoryWhenSearchMisses() throws Exception {
        PublicationRequest req = requestWithTerms(List.of("BPM"), List.of());
        adapter.publish(req);
        assertThat(categoryCreates.get()).isEqualTo(1);
        JsonNode post = objectMapper.readTree(lastBody.get());
        assertThat(post.get("categories").get(0).asInt()).isEqualTo(7);
    }

    @Test
    void reusesExistingCategoryWithoutCreate() throws Exception {
        categorySearchResponse.set("[{\"id\":3,\"name\":\"BPM\"}]");
        PublicationRequest req = requestWithTerms(List.of("BPM"), List.of());
        adapter.publish(req);
        assertThat(categoryCreates.get()).isZero();
        JsonNode post = objectMapper.readTree(lastBody.get());
        assertThat(post.get("categories").get(0).asInt()).isEqualTo(3);
    }

    @Test
    void matchesCategoryByDecodedHtmlEntityName() throws Exception {
        categorySearchResponse.set("[{\"id\":9,\"name\":\"News &amp; Analysis\"}]");
        PublicationRequest req = requestWithTerms(List.of("News & Analysis"), List.of());
        adapter.publish(req);
        assertThat(categoryCreates.get()).isZero();
        JsonNode post = objectMapper.readTree(lastBody.get());
        assertThat(post.get("categories").get(0).asInt()).isEqualTo(9);
    }

    @Test
    void includesTagIdsOnPost() throws Exception {
        PublicationRequest req = requestWithTerms(List.of(), List.of("kafka"));
        adapter.publish(req);
        assertThat(tagCreates.get()).isEqualTo(1);
        JsonNode post = objectMapper.readTree(lastBody.get());
        assertThat(post.get("tags").get(0).asInt()).isEqualTo(11);
    }

    @Test
    void missingCredentialsIsPermanent() {
        PublicationRequest bad = new PublicationRequest(
                "k", UUID.randomUUID(), "t", "<p>x</p>", "editlab-x", List.of(), List.of(),
                URI.create("http://127.0.0.1:" + port), Map.of(), null, null, false, null, null);
        assertThatThrownBy(() -> adapter.publish(bad)).isInstanceOf(PublicationAdapterException.class)
                .matches(ex -> !((PublicationAdapterException) ex).retryable());
    }

    private void handleCategoryExchange(com.sun.net.httpserver.HttpExchange exchange) throws IOException {
        if ("GET".equals(exchange.getRequestMethod())) {
            writeJson(exchange, 200, categorySearchResponse.get());
            return;
        }
        if ("POST".equals(exchange.getRequestMethod())) {
            categoryCreates.incrementAndGet();
            writeJson(exchange, 201, "{\"id\":7,\"name\":\"BPM\"}");
            return;
        }
        exchange.sendResponseHeaders(405, -1);
        exchange.close();
    }

    private void handleTagExchange(com.sun.net.httpserver.HttpExchange exchange) throws IOException {
        if ("GET".equals(exchange.getRequestMethod())) {
            writeJson(exchange, 200, tagSearchResponse.get());
            return;
        }
        if ("POST".equals(exchange.getRequestMethod())) {
            tagCreates.incrementAndGet();
            writeJson(exchange, 201, "{\"id\":11,\"name\":\"kafka\"}");
            return;
        }
        exchange.sendResponseHeaders(405, -1);
        exchange.close();
    }

    private static void writeJson(com.sun.net.httpserver.HttpExchange exchange, int status, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private PublicationRequest request() {
        return requestWithTerms(List.of(), List.of());
    }

    private PublicationRequest requestWithTerms(List<String> categories, List<String> tags) {
        return new PublicationRequest(
                "k",
                UUID.randomUUID(),
                "Title",
                "<p>Body</p>",
                "editlab-test",
                categories,
                tags,
                URI.create("http://127.0.0.1:" + port),
                Map.of("username", "editor", "applicationPassword", "app-pass"),
                null,
                null,
                false,
                null,
                null);
    }
}
// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication.wordpress;

import com.digitilius.editoriallab.publication.adapter.PublicationAdapterException;
import com.digitilius.editoriallab.publication.adapter.PublicationRequest;
import com.digitilius.editoriallab.publication.adapter.PublicationResult;
import com.digitilius.editoriallab.publication.PublicationOutboundProperties;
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
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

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

    WordPressPublicationAdapter adapter;

    @BeforeEach
    void startServer() throws IOException {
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
    }

    @Test
    void missingCredentialsIsPermanent() {
        PublicationRequest bad = new PublicationRequest(
                "k", UUID.randomUUID(), "t", "<p>x</p>", "editlab-x", List.of(), List.of(),
                URI.create("http://127.0.0.1:" + port), Map.of(), null, null, false, null, null);
        assertThatThrownBy(() -> adapter.publish(bad)).isInstanceOf(PublicationAdapterException.class)
                .matches(ex -> !((PublicationAdapterException) ex).retryable());
    }

    private PublicationRequest request() {
        return new PublicationRequest(
                "k",
                UUID.randomUUID(),
                "Title",
                "<p>Body</p>",
                "editlab-test",
                List.of(),
                List.of(),
                URI.create("http://127.0.0.1:" + port),
                Map.of("username", "editor", "applicationPassword", "app-pass"),
                null,
                null,
                false,
                null,
                null);
    }
}
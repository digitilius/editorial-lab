// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class SafeUrlFetcherRedirectTest {

    private HttpServer server;
    private int port;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void followsRelativeRedirectAndExtractsBody() {
        server.createContext("/a", exchange -> redirect(exchange, "/b"));
        server.createContext("/b", exchange -> text(exchange, 200, "text/plain", "hello"));
        SafeUrlFetcher fetcher = SafeUrlFetcherTestSupport.fetcher(
                new PermissivePublicAddressPolicy(), host -> InetAddress.getAllByName(host));
        UrlFetchResult result = fetcher.fetch("http://127.0.0.1:" + port + "/a");
        assertThat(result).isInstanceOf(UrlFetchResult.Success.class);
        assertThat(new String(((UrlFetchResult.Success) result).body(), StandardCharsets.UTF_8)).isEqualTo("hello");
    }

    @Test
    void redirectLoopFails() {
        server.createContext("/loop", exchange -> redirect(exchange, "/loop"));
        SafeUrlFetcher fetcher = SafeUrlFetcherTestSupport.fetcher(
                new PermissivePublicAddressPolicy(), host -> InetAddress.getAllByName(host));
        UrlFetchResult result = fetcher.fetch("http://127.0.0.1:" + port + "/loop");
        assertThat(result).isInstanceOf(UrlFetchResult.Failure.class);
        assertThat(((UrlFetchResult.Failure) result).reason()).isEqualTo(UrlFetchFailureReason.TOO_MANY_REDIRECTS);
    }

    @Test
    void loopbackIsBlockedWithProductionPolicy() {
        server.createContext("/x", exchange -> text(exchange, 200, "text/plain", "x"));
        SafeUrlFetcher fetcher = SafeUrlFetcherTestSupport.fetcher(
                new DefaultPublicAddressPolicy(), host -> InetAddress.getAllByName(host));
        UrlFetchResult result = fetcher.fetch("http://127.0.0.1:" + port + "/x");
        assertThat(result).isInstanceOf(UrlFetchResult.Failure.class);
        assertThat(((UrlFetchResult.Failure) result).reason()).isEqualTo(UrlFetchFailureReason.BLOCKED_ADDRESS);
    }

    private static void redirect(HttpExchange exchange, String location) throws IOException {
        exchange.getResponseHeaders().add("Location", location);
        exchange.sendResponseHeaders(302, -1);
        exchange.close();
    }

    private static void text(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}

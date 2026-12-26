// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetAddress;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Import(UrlFetchTestSupport.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SafeUrlFetcherIntegrationTest {

    @DynamicPropertySource
    static void fastUrlFetchTimeouts(DynamicPropertyRegistry registry) {
        registry.add("editorial.sources.url.read-timeout", () -> "1s");
        registry.add("editorial.sources.url.total-timeout", () -> "2s");
        registry.add("editorial.sources.url.connect-timeout", () -> "1s");
    }

    @Autowired
    SafeUrlFetcher safeUrlFetcher;

    @Autowired
    UrlSourceTextExtractor textExtractor;

    private HttpServer server;
    private int port;

    @BeforeAll
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        port = server.getAddress().getPort();
        server.createContext("/html", SafeUrlFetcherIntegrationTest::htmlPage);
        server.createContext("/plain", exchange -> plain(exchange, "plain words"));
        server.createContext("/redirect", exchange -> redirect(exchange, testUrl("/html")));
        server.createContext("/loop", exchange -> redirect(exchange, testUrl("/loop")));
        server.createContext("/huge", SafeUrlFetcherIntegrationTest::hugeBody);
        server.createContext("/chunked-huge", SafeUrlFetcherIntegrationTest::chunkedHuge);
        server.createContext("/gzip", SafeUrlFetcherIntegrationTest::gzipBody);
        server.createContext("/rss", exchange -> {
            String xml = """
                    <?xml version="1.0"?><rss version="2.0"><channel><title>t</title></channel></rss>""";
            byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/rss+xml; charset=utf-8");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.createContext("/pdf", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/pdf");
            exchange.sendResponseHeaders(200, 4);
            exchange.getResponseBody().write("%PDF".getBytes(StandardCharsets.UTF_8));
            exchange.close();
        });
        server.createContext("/missing", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.createContext("/to-private", exchange -> redirect(exchange, "http://10.0.0.1/"));
        server.createContext("/slow", exchange -> {
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            plain(exchange, "late");
        });
        server.start();
    }

    @AfterAll
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void htmlExtractionIncludesTitle() {
        UrlSourceTextExtractor.Outcome outcome = textExtractor.extract(testUrl("/html"));
        assertThat(outcome.failureReason()).isNull();
        assertThat(outcome.pageTitle()).isEqualTo("Page title");
        assertThat(outcome.text()).contains("Article body");
    }

    @Test
    void plainTextAndRedirect() {
        assertThat(textExtractor.extract(testUrl("/plain")).text()).isEqualTo("plain words");
        assertThat(textExtractor.extract(testUrl("/redirect")).text()).contains("Article body");
    }

    @Test
    void redirectToBlockedNetworkFails() throws Exception {
        PublicAddressPolicy loopbackOnly = address -> address.isLoopbackAddress();
        HostResolver testResolver = host -> {
            if (UrlFetchTestSupport.TEST_HOST.equalsIgnoreCase(host)) {
                return new InetAddress[] {
                    InetAddress.getByAddress(new byte[] {127, 0, 0, 1})
                };
            }
            return InetAddress.getAllByName(host);
        };
        SafeUrlFetcher fetcher = SafeUrlFetcherTestSupport.fetcher(loopbackOnly, testResolver);
        UrlFetchResult result = fetcher.fetch(testUrl("/to-private"));
        assertThat(result).isInstanceOf(UrlFetchResult.Failure.class);
        assertThat(((UrlFetchResult.Failure) result).reason()).isEqualTo(UrlFetchFailureReason.BLOCKED_ADDRESS);
    }

    @Test
    void failuresForOversizedWrongTypeNotFoundAndTimeout() {
        assertThat(textExtractor.extract(testUrl("/huge")).failureReason())
                .isEqualTo(UrlFetchFailureReason.RESPONSE_TOO_LARGE);
        assertThat(textExtractor.extract(testUrl("/chunked-huge")).failureReason())
                .isEqualTo(UrlFetchFailureReason.RESPONSE_TOO_LARGE);
        assertThat(textExtractor.extract(testUrl("/pdf")).failureReason())
                .isEqualTo(UrlFetchFailureReason.UNSUPPORTED_CONTENT_TYPE);
        assertThat(textExtractor.extract(testUrl("/missing")).failureReason()).isEqualTo(UrlFetchFailureReason.HTTP_ERROR);
        assertThat(safeUrlFetcher.fetch(testUrl("/loop"))).isInstanceOf(UrlFetchResult.Failure.class);
        assertThat(textExtractor.extract(testUrl("/slow")).failureReason()).isEqualTo(UrlFetchFailureReason.TIMEOUT);
    }

    @Test
    void rssContentTypeAccepted() {
        UrlFetchResult result = safeUrlFetcher.fetch(testUrl("/rss"));
        assertThat(result).isInstanceOf(UrlFetchResult.Success.class);
        assertThat(((UrlFetchResult.Success) result).contentType()).contains("application/rss+xml");
    }

    @Test
    void gzipDecompressionRespectsCap() {
        UrlSourceTextExtractor.Outcome outcome = textExtractor.extract(testUrl("/gzip"));
        assertThat(outcome.failureReason()).isIn(
                UrlFetchFailureReason.RESPONSE_TOO_LARGE, UrlFetchFailureReason.EMPTY_EXTRACTED_TEXT);
    }

    private String testUrl(String path) {
        return "http://" + UrlFetchTestSupport.TEST_HOST + ":" + port + path;
    }

    private static void htmlPage(HttpExchange exchange) throws IOException {
        String html = """
                <!DOCTYPE html><html><head><title>Page title</title></head>
                <body><nav>skip</nav><article><p>Article body</p></article></body></html>""";
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void plain(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void redirect(HttpExchange exchange, String location) throws IOException {
        exchange.getResponseHeaders().add("Location", location);
        exchange.sendResponseHeaders(302, -1);
        exchange.close();
    }

    private static void hugeBody(HttpExchange exchange) throws IOException {
        byte[] chunk = "x".repeat(64 * 1024).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "text/plain");
        exchange.sendResponseHeaders(200, chunk.length * 40);
        try (OutputStream out = exchange.getResponseBody()) {
            for (int index = 0; index < 40; index++) {
                out.write(chunk);
            }
        }
    }

    private static void chunkedHuge(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "text/plain");
        exchange.getResponseHeaders().add("Transfer-Encoding", "chunked");
        exchange.sendResponseHeaders(200, 0);
        try (OutputStream out = exchange.getResponseBody()) {
            byte[] chunk = "y".repeat(256 * 1024).getBytes(StandardCharsets.UTF_8);
            for (int index = 0; index < 12; index++) {
                out.write(String.format("%x\r\n", chunk.length).getBytes(StandardCharsets.UTF_8));
                out.write(chunk);
                out.write("\r\n".getBytes(StandardCharsets.UTF_8));
            }
            out.write("0\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void gzipBody(HttpExchange exchange) throws IOException {
        byte[] raw = "z".repeat(3 * 1024 * 1024).getBytes(StandardCharsets.UTF_8);
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(buffer)) {
            gzip.write(raw);
        }
        byte[] compressed = buffer.toByteArray();
        exchange.getResponseHeaders().add("Content-Type", "text/plain");
        exchange.getResponseHeaders().add("Content-Encoding", "gzip");
        exchange.sendResponseHeaders(200, compressed.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(compressed);
        }
    }
}

// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class SafeUrlFetcherPinningTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void usesFirstResolvedAddressOnlyPerHop() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        server.createContext("/ping", exchange -> {
            byte[] body = "pong".getBytes();
            exchange.getResponseHeaders().add("Content-Type", "text/plain");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        AtomicInteger calls = new AtomicInteger();
        InetAddress publicFirst = InetAddress.getByAddress(new byte[] {1, 2, 3, 4});
        InetAddress loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        HostResolver flipping = host -> {
            if (!"pinned.test".equalsIgnoreCase(host)) {
                throw new UnknownHostException(host);
            }
            if (calls.getAndIncrement() == 0) {
                return new InetAddress[] {publicFirst};
            }
            return new InetAddress[] {loopback};
        };

        SafeUrlFetcher fetcher =
                SafeUrlFetcherTestSupport.fetcher(new PermissivePublicAddressPolicy(), flipping);
        UrlFetchResult result = fetcher.fetch("http://pinned.test:" + port + "/ping");
        assertThat(calls.get()).isEqualTo(1);
        assertThat(result).isInstanceOf(UrlFetchResult.Failure.class);
    }

    @Test
    void productionPolicyBlocksRebindingResolverOutput() throws Exception {
        HostResolver alwaysLoopback = host -> new InetAddress[] {InetAddress.getByAddress(new byte[] {127, 0, 0, 1})};
        SafeUrlFetcher fetcher = SafeUrlFetcherTestSupport.fetcher(new DefaultPublicAddressPolicy(), alwaysLoopback);
        UrlFetchResult result = fetcher.fetch("http://example.com/");
        assertThat(result).isInstanceOf(UrlFetchResult.Failure.class);
        assertThat(((UrlFetchResult.Failure) result).reason()).isIn(
                UrlFetchFailureReason.BLOCKED_ADDRESS, UrlFetchFailureReason.DNS_FAILED);
    }
}

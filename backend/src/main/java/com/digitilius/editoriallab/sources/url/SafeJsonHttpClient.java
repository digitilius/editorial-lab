// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import com.digitilius.editoriallab.publication.PublicationOutboundProperties;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Set;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.util.Timeout;

/** JSON HTTP client with pinned DNS, SSRF policy and manual redirects. */
public class SafeJsonHttpClient {

    private static final Set<Integer> REDIRECT_STATUSES = Set.of(
            HttpStatus.SC_MOVED_PERMANENTLY,
            HttpStatus.SC_MOVED_TEMPORARILY,
            HttpStatus.SC_SEE_OTHER,
            HttpStatus.SC_TEMPORARY_REDIRECT,
            HttpStatus.SC_PERMANENT_REDIRECT);

    private final PublicationOutboundProperties properties;
    private final CloseableHttpClient httpClient;

    public SafeJsonHttpClient(
            PublicationOutboundProperties properties,
            PublicAddressPolicy addressPolicy,
            HostResolver hostResolver) {
        this.properties = properties;
        PinnedDnsResolver dnsResolver = new PinnedDnsResolver(hostResolver, addressPolicy);
        ConnectionConfig connectionConfig = ConnectionConfig.custom()
                .setConnectTimeout(Timeout.ofMilliseconds(properties.getConnectTimeout().toMillis()))
                .build();
        PoolingHttpClientConnectionManager connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(dnsResolver)
                .setDefaultConnectionConfig(connectionConfig)
                .build();
        this.httpClient = HttpClients.custom()
                .setConnectionManager(connectionManager)
                .disableRedirectHandling()
                .disableAutomaticRetries()
                .disableContentCompression()
                .evictExpiredConnections()
                .build();
    }

    public JsonHttpResponse get(URI url, String authorizationHeader) throws IOException {
        return exchange(url, "GET", null, authorizationHeader);
    }

    public JsonHttpResponse postJson(URI url, String jsonBody, String authorizationHeader) throws IOException {
        return exchange(url, "POST", jsonBody, authorizationHeader);
    }

    private JsonHttpResponse exchange(URI startUrl, String method, String jsonBody, String authorizationHeader)
            throws IOException {
        Instant deadline = Instant.now().plus(properties.getTotalTimeout());
        URI current;
        try {
            current = UrlSourceValidator.validateFetchTarget(startUrl);
        } catch (IllegalArgumentException exception) {
            throw new IOException("Blocked URL: " + exception.getMessage());
        }
        String authHost = current.getHost() == null ? null : current.getHost().toLowerCase();
        int redirects = 0;
        while (true) {
            if (Instant.now().isAfter(deadline)) {
                throw new IOException("request deadline exceeded");
            }
            ClassicHttpResponse response = execute(method, current, jsonBody, authorizationHeader, authHost, deadline);
            try {
                int status = response.getCode();
                if (REDIRECT_STATUSES.contains(status)) {
                    consumeQuietly(response);
                    Header locationHeader = response.getFirstHeader("Location");
                    if (locationHeader == null || locationHeader.getValue().isBlank()) {
                        throw new IOException("redirect without Location");
                    }
                    if (++redirects > properties.getMaxRedirects()) {
                        throw new IOException("too many redirects");
                    }
                    try {
                        current = UrlSourceValidator.resolveRedirect(current, locationHeader.getValue());
                    } catch (URISyntaxException | IllegalArgumentException exception) {
                        throw new IOException("invalid redirect: " + exception.getMessage());
                    }
                    continue;
                }
                byte[] body = readLimitedBody(response, deadline);
                return new JsonHttpResponse(status, new String(body, StandardCharsets.UTF_8));
            } finally {
                closeQuietly(response);
            }
        }
    }

    private ClassicHttpResponse execute(
            String method,
            URI uri,
            String jsonBody,
            String authorizationHeader,
            String authHost,
            Instant deadline) throws IOException {
        RequestConfig requestConfig = RequestConfig.custom()
                .setResponseTimeout(Timeout.ofMilliseconds(remainingMillis(deadline, properties.getReadTimeout())))
                .build();
        if ("POST".equals(method)) {
            HttpPost post = new HttpPost(uri);
            post.setConfig(requestConfig);
            post.setEntity(new StringEntity(jsonBody, ContentType.APPLICATION_JSON));
            applyHeaders(post, uri, authorizationHeader, authHost);
            try {
                return httpClient.executeOpen(null, post, null);
            } catch (UnknownHostException exception) {
                throw new IOException("blocked or unknown host", exception);
            }
        }
        HttpGet get = new HttpGet(uri);
        get.setConfig(requestConfig);
        applyHeaders(get, uri, authorizationHeader, authHost);
        try {
            return httpClient.executeOpen(null, get, null);
        } catch (UnknownHostException exception) {
            throw new IOException("blocked or unknown host", exception);
        }
    }

    private void applyHeaders(
            org.apache.hc.core5.http.ClassicHttpRequest request,
            URI uri,
            String authorizationHeader,
            String authHost) {
        request.addHeader("User-Agent", properties.getUserAgent());
        request.addHeader("Accept", "application/json");
        request.addHeader("Accept-Encoding", "identity");
        if (authorizationHeader != null && !authorizationHeader.isBlank()) {
            String requestHost = uri.getHost() == null ? null : uri.getHost().toLowerCase();
            if (authHost != null && authHost.equals(requestHost)) {
                request.addHeader("Authorization", authorizationHeader);
            }
        }
    }

    private byte[] readLimitedBody(ClassicHttpResponse response, Instant deadline) throws IOException {
        if (response.getEntity() == null) {
            return new byte[0];
        }
        long max = properties.getMaxResponseBytes().toBytes();
        try (InputStream in = response.getEntity().getContent()) {
            byte[] buffer = new byte[8192];
            int read;
            long total = 0;
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            while ((read = in.read(buffer)) >= 0) {
                if (Instant.now().isAfter(deadline)) {
                    throw new IOException("deadline while reading body");
                }
                total += read;
                if (total > max) {
                    throw new IOException("response too large");
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    private static void consumeQuietly(ClassicHttpResponse response) {
        try {
            EntityUtils.consume(response.getEntity());
        } catch (IOException ignored) {
            // best effort
        }
    }

    private static void closeQuietly(ClassicHttpResponse response) {
        try {
            response.close();
        } catch (IOException ignored) {
            // best effort
        }
    }

    private static long remainingMillis(Instant deadline, java.time.Duration cap) {
        long remaining = java.time.Duration.between(Instant.now(), deadline).toMillis();
        return Math.min(Math.max(remaining, 1), cap.toMillis());
    }

    public record JsonHttpResponse(int statusCode, String body) {}
}
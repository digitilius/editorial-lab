// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.util.Timeout;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.time.Instant;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/**
 * HTTP(S) GET with pinned DNS, manual redirects, size caps and content-type filtering.
 */
public class SafeUrlFetcher {

    private static final Set<Integer> REDIRECT_STATUSES = Set.of(
            HttpStatus.SC_MOVED_PERMANENTLY,
            HttpStatus.SC_MOVED_TEMPORARILY,
            HttpStatus.SC_SEE_OTHER,
            HttpStatus.SC_TEMPORARY_REDIRECT,
            HttpStatus.SC_PERMANENT_REDIRECT);

    private static final String ACCEPT =
            "text/html, application/xhtml+xml, text/plain;q=0.9, "
                    + "application/xml;q=0.8, text/xml;q=0.8, application/rss+xml;q=0.8, "
                    + "application/atom+xml;q=0.8, application/feed+xml;q=0.8, */*;q=0.1";

    private final SourcesUrlProperties properties;
    private final CloseableHttpClient httpClient;

    public SafeUrlFetcher(SourcesUrlProperties properties, PublicAddressPolicy addressPolicy, HostResolver hostResolver) {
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

    public UrlFetchResult fetch(String validatedUrl) {
        Instant deadline = Instant.now().plus(properties.getTotalTimeout());
        URI current;
        try {
            current = UrlSourceValidator.validateFetchTarget(new URI(validatedUrl));
        } catch (URISyntaxException exception) {
            return new UrlFetchResult.Failure(UrlFetchFailureReason.INVALID_REDIRECT, exception.getMessage());
        }
        int redirects = 0;
        while (true) {
            if (Instant.now().isAfter(deadline)) {
                return new UrlFetchResult.Failure(UrlFetchFailureReason.TIMEOUT, "deadline before hop");
            }
            HopResult hop = executeHop(current, deadline);
            if (hop.failure() != null) {
                return hop.failure();
            }
            ClassicHttpResponse response = hop.response();
            if (response == null) {
                return new UrlFetchResult.Failure(UrlFetchFailureReason.IO_ERROR, "no response");
            }
            try {
                int status = response.getCode();
                if (REDIRECT_STATUSES.contains(status)) {
                    consumeQuietly(response);
                    Header locationHeader = response.getFirstHeader("Location");
                    if (locationHeader == null || locationHeader.getValue().isBlank()) {
                        return new UrlFetchResult.Failure(UrlFetchFailureReason.INVALID_REDIRECT, "missing Location");
                    }
                    if (++redirects > properties.getMaxRedirects()) {
                        return new UrlFetchResult.Failure(UrlFetchFailureReason.TOO_MANY_REDIRECTS, null);
                    }
                    try {
                        current = UrlSourceValidator.resolveRedirect(current, locationHeader.getValue());
                    } catch (URISyntaxException | IllegalArgumentException exception) {
                        return new UrlFetchResult.Failure(UrlFetchFailureReason.INVALID_REDIRECT, exception.getMessage());
                    }
                    continue;
                }
                if (status < HttpStatus.SC_OK || status >= HttpStatus.SC_MULTIPLE_CHOICES) {
                    consumeQuietly(response);
                    return new UrlFetchResult.Failure(UrlFetchFailureReason.HTTP_ERROR, "status=" + status);
                }
                Header contentTypeHeader = response.getFirstHeader("Content-Type");
                if (contentTypeHeader == null || contentTypeHeader.getValue().isBlank()) {
                    consumeQuietly(response);
                    return new UrlFetchResult.Failure(UrlFetchFailureReason.MISSING_CONTENT_TYPE, null);
                }
                String rawContentType = contentTypeHeader.getValue();
                String mediaType = parseMediaType(rawContentType);
                if (!isAllowedMediaType(mediaType)) {
                    consumeQuietly(response);
                    return new UrlFetchResult.Failure(UrlFetchFailureReason.UNSUPPORTED_CONTENT_TYPE, mediaType);
                }
                byte[] body;
                try {
                    body = readBody(response, deadline);
                } catch (IOException exception) {
                    String message = exception.getMessage();
                    if (message != null && message.contains("too large")) {
                        return new UrlFetchResult.Failure(UrlFetchFailureReason.RESPONSE_TOO_LARGE, null);
                    }
                    if ((message != null && message.contains("deadline")) || isTimeout(exception)) {
                        return new UrlFetchResult.Failure(UrlFetchFailureReason.TIMEOUT, null);
                    }
                    if (message != null && message.contains("unsupported content encoding")) {
                        return new UrlFetchResult.Failure(UrlFetchFailureReason.UNSUPPORTED_CONTENT_ENCODING, null);
                    }
                    return new UrlFetchResult.Failure(UrlFetchFailureReason.IO_ERROR, message);
                }
                if (body.length == 0) {
                    return new UrlFetchResult.Failure(UrlFetchFailureReason.EMPTY_BODY, null);
                }
                return new UrlFetchResult.Success(body, rawContentType, current);
            } finally {
                closeQuietly(response);
            }
        }
    }

    private HopResult executeHop(URI uri, Instant deadline) {
        RequestConfig requestConfig = RequestConfig.custom()
                .setResponseTimeout(Timeout.ofMilliseconds(remainingMillis(deadline, properties.getReadTimeout())))
                .build();
        HttpGet request = new HttpGet(uri);
        request.setConfig(requestConfig);
        request.addHeader("User-Agent", properties.getUserAgent());
        request.addHeader("Accept", ACCEPT);
        request.addHeader("Accept-Encoding", "identity");
        try {
            ClassicHttpResponse response = httpClient.executeOpen(null, request, null);
            return new HopResult(response, null);
        } catch (UnknownHostException exception) {
            return new HopResult(null, new UrlFetchResult.Failure(UrlFetchFailureReason.BLOCKED_ADDRESS, exception.getMessage()));
        } catch (IOException exception) {
            if (deadlinePassed(deadline) || isTimeout(exception)) {
                return new HopResult(null, new UrlFetchResult.Failure(UrlFetchFailureReason.TIMEOUT, exception.getMessage()));
            }
            return new HopResult(null, new UrlFetchResult.Failure(UrlFetchFailureReason.IO_ERROR, exception.getMessage()));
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

    private byte[] readBody(ClassicHttpResponse response, Instant deadline) throws IOException {
        Header encodingHeader = response.getFirstHeader("Content-Encoding");
        InputStream raw = response.getEntity().getContent();
        InputStream decoded = raw;
        if (encodingHeader != null && !encodingHeader.getValue().isBlank()) {
            String encoding = encodingHeader.getValue().trim().toLowerCase();
            if (encoding.equals("gzip")) {
                decoded = new GZIPInputStream(raw);
            } else if (!encoding.equals("identity")) {
                throw new IOException("unsupported content encoding");
            }
        }
        try (InputStream limited = new LimitedInputStream(decoded, properties.getMaxBytes().toBytes(), deadline)) {
            return limited.readAllBytes();
        } catch (IOException exception) {
            if ("unsupported content encoding".equals(exception.getMessage())) {
                throw exception;
            }
            throw exception;
        }
    }

    private static long remainingMillis(Instant deadline, java.time.Duration cap) {
        long remaining = java.time.Duration.between(Instant.now(), deadline).toMillis();
        return Math.min(Math.max(remaining, 1), cap.toMillis());
    }

    private static boolean isTimeout(Throwable exception) {
        for (Throwable current = exception; current != null; current = current.getCause()) {
            if (current instanceof java.net.SocketTimeoutException
                    || current instanceof org.apache.hc.core5.http.ConnectionRequestTimeoutException
                    || current instanceof java.io.InterruptedIOException) {
                return true;
            }
        }
        return false;
    }

    private static boolean deadlinePassed(Instant deadline) {
        return Instant.now().isAfter(deadline);
    }

    static String parseMediaType(String contentType) {
        int semi = contentType.indexOf(';');
        String base = semi >= 0 ? contentType.substring(0, semi) : contentType;
        return base.strip().toLowerCase();
    }

    static boolean isAllowedMediaType(String mediaType) {
        if (mediaType.equals("text/html")
                || mediaType.equals("application/xhtml+xml")
                || mediaType.equals("text/plain")) {
            return true;
        }
        if (mediaType.endsWith("+xml")) {
            return true;
        }
        return mediaType.equals("application/xml")
                || mediaType.equals("text/xml")
                || mediaType.equals("application/rss+xml")
                || mediaType.equals("application/atom+xml")
                || mediaType.equals("application/rdf+xml");
    }

    private record HopResult(ClassicHttpResponse response, UrlFetchResult.Failure failure) {}
}

// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import com.digitilius.editoriallab.sources.url.UrlSourceValidator;
import org.springframework.lang.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Canonical URLs for digest item deduplication. */
public final class DigestUrlNormalizer {

    public static final int MAX_STORED_URL_LENGTH = 2048;

    private DigestUrlNormalizer() {}

    /**
     * Returns a normalized absolute URL for deduplication, or {@code null} if the link cannot be stored (too long).
     */
    @Nullable
    public static String normalizeForDedup(String rawUrl, URI fetchBaseUri) {
        String absolute = toAbsolute(rawUrl, fetchBaseUri);
        if (absolute == null) {
            return null;
        }
        String normalized = canonicalize(absolute);
        if (normalized.length() > MAX_STORED_URL_LENGTH) {
            return null;
        }
        return normalized;
    }

    @Nullable
    private static String toAbsolute(String rawUrl, URI fetchBaseUri) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return null;
        }
        try {
            URI resolved = fetchBaseUri.resolve(rawUrl.strip());
            if (!"http".equalsIgnoreCase(resolved.getScheme()) && !"https".equalsIgnoreCase(resolved.getScheme())) {
                return null;
            }
            return resolved.toString();
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    static String canonicalize(String url) {
        try {
            URI uri = new URI(url.strip());
            String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            int port = uri.getPort();
            int defaultPort = "https".equals(scheme) ? 443 : 80;
            if (port == defaultPort) {
                port = -1;
            }
            String path = uri.getPath();
            if (path == null || path.isEmpty()) {
                path = "/";
            } else if (path.length() > 1 && path.endsWith("/")) {
                path = path.substring(0, path.length() - 1);
            }
            String query = stripTrackingParams(uri.getRawQuery());
            // Rebuild textually: the multi-argument URI constructor would re-encode '%' in an already encoded query.
            StringBuilder rebuilt = new StringBuilder(scheme).append("://");
            if (host.indexOf(':') >= 0 && !host.startsWith("[")) {
                rebuilt.append('[').append(host).append(']');
            } else {
                rebuilt.append(host);
            }
            if (port != -1) {
                rebuilt.append(':').append(port);
            }
            rebuilt.append(encodePath(path));
            if (query != null) {
                rebuilt.append('?').append(query);
            }
            return rebuilt.toString();
        } catch (URISyntaxException exception) {
            try {
                return UrlSourceValidator.validateAndNormalize(url);
            } catch (RuntimeException ignored) {
                int hash = url.indexOf('#');
                return hash >= 0 ? url.substring(0, hash).strip() : url.strip();
            }
        }
    }

    private static String encodePath(String path) {
        StringBuilder out = new StringBuilder(path.length());
        for (byte b : path.getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            boolean unreserved = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == '_' || c == '~'
                    || c == '/' || c == '%' || c == ':' || c == '@'
                    || c == '!' || c == '$' || c == '&' || c == '\'' || c == '(' || c == ')'
                    || c == '*' || c == '+' || c == ',' || c == ';' || c == '=';
            if (unreserved) {
                out.append((char) c);
            } else {
                out.append('%').append(String.format(Locale.ROOT, "%02X", c));
            }
        }
        return out.toString();
    }

    @Nullable
    private static String stripTrackingParams(@Nullable String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return null;
        }
        String[] parts = rawQuery.split("&");
        List<String> kept = new ArrayList<>();
        for (String part : parts) {
            if (part.isBlank()) {
                continue;
            }
            String name = part;
            int eq = part.indexOf('=');
            if (eq >= 0) {
                name = part.substring(0, eq);
            }
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.startsWith("utm_") || lower.equals("fbclid") || lower.equals("gclid")) {
                continue;
            }
            kept.add(part);
        }
        if (kept.isEmpty()) {
            return null;
        }
        return String.join("&", kept);
    }
}
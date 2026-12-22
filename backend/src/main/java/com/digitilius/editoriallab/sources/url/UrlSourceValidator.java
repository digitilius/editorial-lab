// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;

/**
 * Validates user-supplied URL strings before fetch (syntax, scheme, host, length).
 */
public final class UrlSourceValidator {

    static final int MAX_URL_LENGTH = 2048;

    private UrlSourceValidator() {
    }

  /**
   * Returns the stored URL (stripped, fragment removed). Throws {@link ApiException} on invalid input.
   */
    public static String validateAndNormalize(@Nullable String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw validation("url is required");
        }
        String stripped = rawUrl.strip();
        if (stripped.length() > MAX_URL_LENGTH) {
            throw validation("url is not valid");
        }
        URI uri = parseUri(stripped);
        if (!uri.isAbsolute() || uri.isOpaque()) {
            throw validation("url is not valid");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
            throw validation("url is not valid");
        }
        String authority = uri.getRawAuthority();
        if (authority == null || authority.isBlank() || authority.contains("@")) {
            throw validation("url is not valid");
        }
        if (uri.getUserInfo() != null) {
            throw validation("url is not valid");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw validation("url is not valid");
        }
        if (isBlockedHostname(host)) {
            throw validation("url is not valid");
        }
        if (isNumericHost(host)) {
            try {
                InetAddress literal = InetAddress.getByName(host);
                DefaultPublicAddressPolicy policy = new DefaultPublicAddressPolicy();
                if (!policy.isAllowed(literal)) {
                    throw validation("url is not valid");
                }
            } catch (UnknownHostException exception) {
                throw validation("url is not valid");
            }
        }
        return withoutFragment(stripped, uri);
    }

    /**
     * Validates a redirect or fetch target URI (already resolved absolute).
     */
    public static URI validateFetchTarget(URI uri) {
        if (!uri.isAbsolute() || uri.isOpaque()) {
            throw new IllegalArgumentException("not absolute");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
            throw new IllegalArgumentException("bad scheme");
        }
        if (uri.getUserInfo() != null) {
            throw new IllegalArgumentException("userinfo");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank() || isBlockedHostname(host)) {
            throw new IllegalArgumentException("bad host");
        }
        return uri;
    }

    public static URI resolveRedirect(URI current, String location) throws URISyntaxException {
        URI target = current.resolve(location.strip());
        return validateFetchTarget(target);
    }

    public static String displayHost(URI uri) {
        String host = uri.getHost();
        int port = uri.getPort();
        if (port == -1) {
            return host;
        }
        int defaultPort = "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
        if (port == defaultPort) {
            return host;
        }
        return host + ":" + port;
    }

    static boolean isBlockedHostname(String host) {
        String lower = host.toLowerCase();
        if (lower.equals("localhost") || lower.equals("metadata") || lower.equals("metadata.google.internal")) {
            return true;
        }
        return lower.endsWith(".localhost");
    }

    private static boolean isNumericHost(String host) {
        if (host.startsWith("[") && host.endsWith("]")) {
            return true;
        }
        if (host.contains(":")) {
            return true;
        }
        return host.chars().allMatch(character -> Character.isDigit(character) || character == '.');
    }

    private static String withoutFragment(String original, URI parsed) {
        if (parsed.getFragment() == null) {
            return original;
        }
        try {
            URI cleaned = new URI(
                    parsed.getScheme(),
                    parsed.getAuthority(),
                    parsed.getPath(),
                    parsed.getQuery(),
                    null);
            return cleaned.toString();
        } catch (URISyntaxException exception) {
            int hash = original.indexOf('#');
            return hash >= 0 ? original.substring(0, hash) : original;
        }
    }

    private static URI parseUri(String value) {
        try {
            return new URI(value);
        } catch (URISyntaxException exception) {
            throw validation("url is not valid");
        }
    }

    private static ApiException validation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, message);
    }
}

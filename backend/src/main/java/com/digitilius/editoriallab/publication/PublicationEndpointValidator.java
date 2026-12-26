// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import java.net.URI;
import java.net.URISyntaxException;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;

/** Syntax validation for publication target base URLs (no SSRF policy at storage time). */
public final class PublicationEndpointValidator {

    static final int MAX_LENGTH = 2048;

    private PublicationEndpointValidator() {
    }

    public static String validateAndNormalize(@Nullable String rawEndpoint) {
        if (rawEndpoint == null || rawEndpoint.isBlank()) {
            throw validation("endpoint is required");
        }
        String stripped = rawEndpoint.strip();
        if (stripped.length() > MAX_LENGTH) {
            throw validation("endpoint is not valid");
        }
        URI uri;
        try {
            uri = new URI(stripped);
        } catch (URISyntaxException exception) {
            throw validation("endpoint is not valid");
        }
        if (!uri.isAbsolute() || uri.isOpaque()) {
            throw validation("endpoint is not valid");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
            throw validation("endpoint is not valid");
        }
        if (uri.getUserInfo() != null) {
            throw validation("endpoint is not valid");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw validation("endpoint is not valid");
        }
        if (uri.getRawAuthority() != null && uri.getRawAuthority().contains("@")) {
            throw validation("endpoint is not valid");
        }
        return stripTrailingSlash(stripped, uri);
    }

    private static String stripTrailingSlash(String original, URI uri) {
        String path = uri.getPath();
        if (path == null || path.isEmpty() || path.equals("/")) {
            try {
                URI normalized = new URI(uri.getScheme(), uri.getAuthority(), "", uri.getQuery(), null);
                return normalized.toString();
            } catch (URISyntaxException exception) {
                return original.replaceAll("/$", "");
            }
        }
        return original.endsWith("/") ? original.replaceAll("/+$", "") : original;
    }

    private static ApiException validation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, message);
    }
}
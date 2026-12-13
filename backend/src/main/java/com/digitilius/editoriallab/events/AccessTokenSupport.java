// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.events;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.lang.Nullable;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Optional;

/**
 * Reads the Bearer access token from an HTTP request and looks up its expiry in the OAuth2 authorization store
 * (reference tokens).
 */
@Component("editlab_AccessTokenSupport")
public class AccessTokenSupport {

    private final OAuth2AuthorizationService authorizationService;

    public AccessTokenSupport(OAuth2AuthorizationService authorizationService) {
        this.authorizationService = authorizationService;
    }

    public Optional<Instant> findAccessTokenExpiresAt(HttpServletRequest request) {
        return resolveBearerToken(request).flatMap(this::findAccessTokenExpiresAt);
    }

    public Optional<Instant> findAccessTokenExpiresAt(String accessToken) {
        OAuth2Authorization authorization = authorizationService.findByToken(accessToken, OAuth2TokenType.ACCESS_TOKEN);
        if (authorization == null || authorization.getAccessToken() == null) {
            return Optional.empty();
        }
        Instant expiresAt = authorization.getAccessToken().getToken().getExpiresAt();
        return Optional.ofNullable(expiresAt);
    }

    private Optional<String> resolveBearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (!StringUtils.hasText(header) || !header.startsWith("Bearer ")) {
            return Optional.empty();
        }
        String token = header.substring("Bearer ".length()).trim();
        return StringUtils.hasText(token) ? Optional.of(token) : Optional.empty();
    }
}
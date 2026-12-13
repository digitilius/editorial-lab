// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security.oauth2;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.lang.Nullable;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Decorates the Jmix {@link OAuth2AuthorizationService} with refresh token reuse detection.
 * <p>
 * Refresh tokens of the public SPA client are rotated on every use, and the authorization store keeps
 * only the current refresh token. A rotated (already used) refresh token is therefore unknown to the
 * store and would only be rejected with {@code invalid_grant}, while the current tokens of the same
 * authorization would keep working. To detect a stolen token, the SHA-256 hash of every refresh token
 * that a rotation replaces is remembered in {@code EDITLAB_ROTATED_REFRESH_TOKEN}. When such a token is
 * presented again, the whole authorization is removed, so the current access and refresh tokens of
 * that session stop working as well, and the request fails with {@code invalid_grant}.
 */
public class RefreshTokenReuseDetectingAuthorizationService implements OAuth2AuthorizationService {

    static final String TABLE = "EDITLAB_ROTATED_REFRESH_TOKEN";

    private final OAuth2AuthorizationService delegate;
    private final JdbcOperations jdbcOperations;

    public RefreshTokenReuseDetectingAuthorizationService(OAuth2AuthorizationService delegate,
                                                          JdbcOperations jdbcOperations) {
        this.delegate = delegate;
        this.jdbcOperations = jdbcOperations;
    }

    @Override
    public void save(OAuth2Authorization authorization) {
        OAuth2Authorization previous = delegate.findById(authorization.getId());
        String previousRefreshToken = refreshTokenValue(previous);
        delegate.save(authorization);
        String currentRefreshToken = refreshTokenValue(authorization);
        if (previousRefreshToken != null && !Objects.equals(previousRefreshToken, currentRefreshToken)) {
            rememberRotatedToken(previousRefreshToken, previous);
        }
    }

    @Override
    public void remove(OAuth2Authorization authorization) {
        delegate.remove(authorization);
        forgetRotatedTokens(authorization.getId());
    }

    @Override
    @Nullable
    public OAuth2Authorization findById(String id) {
        return delegate.findById(id);
    }

    @Override
    @Nullable
    public OAuth2Authorization findByToken(String token, @Nullable OAuth2TokenType tokenType) {
        OAuth2Authorization authorization = delegate.findByToken(token, tokenType);
        if (authorization != null) {
            return authorization;
        }
        if (tokenType == null || OAuth2TokenType.REFRESH_TOKEN.equals(tokenType)) {
            revokeAuthorizationOfReusedToken(token);
        }
        return null;
    }

    private void rememberRotatedToken(String rotatedToken, OAuth2Authorization previous) {
        OAuth2Authorization.Token<OAuth2RefreshToken> token = previous.getRefreshToken();
        Instant expiresAt = token != null && token.getToken().getExpiresAt() != null
                ? token.getToken().getExpiresAt()
                : Instant.now();
        jdbcOperations.update("delete from " + TABLE + " where EXPIRES_AT < ?", Timestamp.from(Instant.now()));
        jdbcOperations.update("insert into " + TABLE + " (TOKEN_HASH, AUTHORIZATION_ID, EXPIRES_AT) values (?, ?, ?)",
                hash(rotatedToken), previous.getId(), Timestamp.from(expiresAt));
    }

    private void revokeAuthorizationOfReusedToken(String token) {
        List<String> authorizationIds = jdbcOperations.queryForList(
                "select AUTHORIZATION_ID from " + TABLE + " where TOKEN_HASH = ?", String.class, hash(token));
        for (String authorizationId : authorizationIds) {
            OAuth2Authorization authorization = delegate.findById(authorizationId);
            if (authorization != null) {
                delegate.remove(authorization);
            }
            forgetRotatedTokens(authorizationId);
        }
    }

    private void forgetRotatedTokens(String authorizationId) {
        jdbcOperations.update("delete from " + TABLE + " where AUTHORIZATION_ID = ?", authorizationId);
    }

    @Nullable
    private static String refreshTokenValue(@Nullable OAuth2Authorization authorization) {
        if (authorization == null || authorization.getRefreshToken() == null) {
            return null;
        }
        return authorization.getRefreshToken().getToken().getTokenValue();
    }

    private static String hash(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}

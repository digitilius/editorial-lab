// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.config;

import org.springframework.core.env.Environment;

/**
 * Validates configuration required when the {@code prod} Spring profile is active.
 * Invoked before application beans (including {@link com.digitilius.editoriallab.files.SignedUrlService})
 * are instantiated.
 */
public final class ProdDeploymentRequirements {

    /** Same minimum as {@code SignedUrlService.MIN_SECRET_LENGTH}. */
    private static final int MIN_SIGNING_SECRET_LENGTH = 32;

    private static final int MIN_ENCRYPTION_PASSWORD_LENGTH = 32;

    static final String SIGNING_SECRET_PROPERTY = "editorial.files.signing-secret";
    static final String LLM_ENCRYPTION_PASSWORD_PROPERTY = "digitilius.llm.encryption-password";
    static final String REDIRECT_URIS_PROPERTY =
            "spring.security.oauth2.authorizationserver.client.editorial-lab-spa.registration.redirect-uris";
    static final String POST_LOGOUT_REDIRECT_URIS_PROPERTY =
            "spring.security.oauth2.authorizationserver.client.editorial-lab-spa.registration.post-logout-redirect-uris";

    private ProdDeploymentRequirements() {
    }

    public static void validate(Environment environment) {
        validateSigningSecret(environment.getProperty(SIGNING_SECRET_PROPERTY));
        validateEncryptionPassword(environment.getProperty(LLM_ENCRYPTION_PASSWORD_PROPERTY));
        validateHttpsRedirectList(
                environment.getProperty(REDIRECT_URIS_PROPERTY),
                "EDITORIAL_SPA_REDIRECT_URIS");
        validateHttpsRedirectList(
                environment.getProperty(POST_LOGOUT_REDIRECT_URIS_PROPERTY),
                "EDITORIAL_SPA_POST_LOGOUT_REDIRECT_URIS");
    }

    private static void validateSigningSecret(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "prod profile: set EDITORIAL_FILES_SIGNING_SECRET to at least "
                            + MIN_SIGNING_SECRET_LENGTH + " characters");
        }
        if (secret.length() < MIN_SIGNING_SECRET_LENGTH) {
            throw new IllegalStateException(
                    "prod profile: EDITORIAL_FILES_SIGNING_SECRET must be at least "
                            + MIN_SIGNING_SECRET_LENGTH + " characters");
        }
    }

    private static void validateEncryptionPassword(String password) {
        if (password == null || password.isBlank()) {
            throw new IllegalStateException(
                    "prod profile: set EDITORIAL_LLM_ENCRYPTION_PASSWORD to at least "
                            + MIN_ENCRYPTION_PASSWORD_LENGTH + " characters");
        }
        if (looksLikeUnresolvedPlaceholder(password)) {
            throw new IllegalStateException(
                    "prod profile: EDITORIAL_LLM_ENCRYPTION_PASSWORD is not set");
        }
        if (password.length() < MIN_ENCRYPTION_PASSWORD_LENGTH) {
            throw new IllegalStateException(
                    "prod profile: EDITORIAL_LLM_ENCRYPTION_PASSWORD must be at least "
                            + MIN_ENCRYPTION_PASSWORD_LENGTH + " characters");
        }
    }

    private static void validateHttpsRedirectList(String rawValue, String envVarName) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new IllegalStateException(
                    "prod profile: set " + envVarName + " to HTTPS callback URL(s), comma-separated if several");
        }
        if (looksLikeUnresolvedPlaceholder(rawValue)) {
            throw new IllegalStateException(
                    "prod profile: " + envVarName + " is not set (expected HTTPS callback URL(s))");
        }
        boolean foundUri = false;
        for (String uri : rawValue.split(",")) {
            String trimmed = uri.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            foundUri = true;
            if (!trimmed.startsWith("https://")) {
                throw new IllegalStateException(
                        "prod profile: " + envVarName + " must list HTTPS callback URLs only (got: " + trimmed + ")");
            }
        }
        if (!foundUri) {
            throw new IllegalStateException(
                    "prod profile: set " + envVarName + " to HTTPS callback URL(s), comma-separated if several");
        }
    }

    static boolean looksLikeUnresolvedPlaceholder(String value) {
        return value.startsWith("${") && value.endsWith("}");
    }
}
// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static com.digitilius.editoriallab.config.ProdDeploymentRequirements.LLM_ENCRYPTION_PASSWORD_PROPERTY;
import static com.digitilius.editoriallab.config.ProdDeploymentRequirements.POST_LOGOUT_REDIRECT_URIS_PROPERTY;
import static com.digitilius.editoriallab.config.ProdDeploymentRequirements.REDIRECT_URIS_PROPERTY;
import static com.digitilius.editoriallab.config.ProdDeploymentRequirements.SIGNING_SECRET_PROPERTY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProdDeploymentRequirementsTest {

    private static final String VALID_SECRET = "test-signing-secret-of-at-least-32-chars";
    private static final String VALID_LLM_ENCRYPTION_PASSWORD = "test-llm-encryption-password-32chars-min";
    private static final String HTTPS_CALLBACK = "https://app.example.com/oauth2/callback";
    private static final String HTTPS_LOGOUT = "https://app.example.com/";

    @Test
    void validConfigurationPasses() {
        assertThatCode(() -> ProdDeploymentRequirements.validate(validEnv()))
                .doesNotThrowAnyException();
    }

    @Test
    void commaSeparatedHttpsUrisPass() {
        MockEnvironment env = validEnv();
        env.setProperty(
                REDIRECT_URIS_PROPERTY,
                "https://a.example.com/oauth2/callback, https://b.example.com/oauth2/callback");
        assertThatCode(() -> ProdDeploymentRequirements.validate(env))
                .doesNotThrowAnyException();
    }

    @Test
    void missingSigningSecretFails() {
        MockEnvironment env = validEnv();
        env.setProperty(SIGNING_SECRET_PROPERTY, "");
        assertThatThrownBy(() -> ProdDeploymentRequirements.validate(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("EDITORIAL_FILES_SIGNING_SECRET")
                .hasMessageContaining("32");
    }

    @Test
    void missingLlmEncryptionPasswordFails() {
        MockEnvironment env = validEnv();
        env.setProperty(LLM_ENCRYPTION_PASSWORD_PROPERTY, "");
        assertThatThrownBy(() -> ProdDeploymentRequirements.validate(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("EDITORIAL_LLM_ENCRYPTION_PASSWORD")
                .hasMessageContaining("32");
    }

    @Test
    void shortLlmEncryptionPasswordFails() {
        MockEnvironment env = validEnv();
        env.setProperty(LLM_ENCRYPTION_PASSWORD_PROPERTY, "too-short");
        assertThatThrownBy(() -> ProdDeploymentRequirements.validate(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("EDITORIAL_LLM_ENCRYPTION_PASSWORD")
                .hasMessageContaining("32");
    }

    @Test
    void shortSigningSecretFails() {
        MockEnvironment env = validEnv();
        env.setProperty(SIGNING_SECRET_PROPERTY, "x".repeat(31));
        assertThatThrownBy(() -> ProdDeploymentRequirements.validate(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32");
    }

    @Test
    void blankRedirectUrisFail() {
        MockEnvironment env = validEnv();
        env.setProperty(REDIRECT_URIS_PROPERTY, "");
        assertThatThrownBy(() -> ProdDeploymentRequirements.validate(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("EDITORIAL_SPA_REDIRECT_URIS");
    }

    @Test
    void missingPostLogoutRedirectUrisFail() {
        MockEnvironment withoutLogout = new MockEnvironment();
        withoutLogout.setProperty(SIGNING_SECRET_PROPERTY, VALID_SECRET);
        withoutLogout.setProperty(LLM_ENCRYPTION_PASSWORD_PROPERTY, VALID_LLM_ENCRYPTION_PASSWORD);
        withoutLogout.setProperty(REDIRECT_URIS_PROPERTY, HTTPS_CALLBACK);
        assertThatThrownBy(() -> ProdDeploymentRequirements.validate(withoutLogout))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("EDITORIAL_SPA_POST_LOGOUT_REDIRECT_URIS");
    }

    @Test
    void unresolvedPlaceholderSyntaxIsDetected() {
        assertThat(ProdDeploymentRequirements.looksLikeUnresolvedPlaceholder("${EDITORIAL_SPA_REDIRECT_URIS}"))
                .isTrue();
        assertThat(ProdDeploymentRequirements.looksLikeUnresolvedPlaceholder("https://app.example.com/"))
                .isFalse();
    }

    @Test
    void httpRedirectUriFails() {
        MockEnvironment env = validEnv();
        env.setProperty(REDIRECT_URIS_PROPERTY, "http://app.example.com/oauth2/callback");
        assertThatThrownBy(() -> ProdDeploymentRequirements.validate(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HTTPS");
    }

    private static MockEnvironment validEnv() {
        MockEnvironment env = new MockEnvironment();
        env.setProperty(SIGNING_SECRET_PROPERTY, VALID_SECRET);
        env.setProperty(LLM_ENCRYPTION_PASSWORD_PROPERTY, VALID_LLM_ENCRYPTION_PASSWORD);
        env.setProperty(REDIRECT_URIS_PROPERTY, HTTPS_CALLBACK);
        env.setProperty(POST_LOGOUT_REDIRECT_URIS_PROPERTY, HTTPS_LOGOUT);
        return env;
    }
}
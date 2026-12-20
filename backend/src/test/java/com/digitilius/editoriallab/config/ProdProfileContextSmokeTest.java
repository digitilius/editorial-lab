// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles({"prod", "test"})
@TestPropertySource(properties = {
        "editorial.files.signing-secret=test-signing-secret-of-at-least-32-chars",
        "digitilius.llm.encryption-password=test-llm-encryption-password-32chars-min",
        "spring.security.oauth2.authorizationserver.client.editorial-lab-spa.registration.redirect-uris=https://app.example.test/oauth2/callback",
        "spring.security.oauth2.authorizationserver.client.editorial-lab-spa.registration.post-logout-redirect-uris=https://app.example.test/"
})
class ProdProfileContextSmokeTest {

    @Autowired
    private Environment environment;

    @Test

    void contextLoadsWithProdProfile() {
        // The main application-prod.properties must apply in tests too.
        assertThat(environment.getProperty("ui.login.defaultUsername")).isEmpty();
        assertThat(environment.getProperty("ui.login.defaultPassword")).isEmpty();
        assertThat(environment.getProperty("editorial.seed.enabled", Boolean.class)).isFalse();
    }
}
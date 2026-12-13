// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.webhook;

import com.digitilius.editoriallab.process.EngineProperties;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class WebhookSignatureVerifierTest {

    private static final byte[] BODY = "{\"eventId\":\"e-1\"}".getBytes(StandardCharsets.UTF_8);

    @Test
    void acceptsSignatureOfTheRawBody() {
        WebhookSignatureVerifier verifier = verifier("shared-secret");
        String signature = WebhookSignatureVerifier.sign("shared-secret", BODY);

        assertThat(signature).matches("sha256=[0-9a-f]{64}");
        assertThat(verifier.verify(BODY, signature)).isTrue();
        assertThat(verifier.verify(BODY, signature.toUpperCase().replace("SHA256=", "sha256="))).isTrue();
    }

    @Test
    void rejectsOtherBodySecretOrMalformedHeader() {
        WebhookSignatureVerifier verifier = verifier("shared-secret");
        String signature = WebhookSignatureVerifier.sign("shared-secret", BODY);

        assertThat(verifier.verify("{}".getBytes(StandardCharsets.UTF_8), signature)).isFalse();
        assertThat(verifier.verify(BODY, WebhookSignatureVerifier.sign("other", BODY))).isFalse();
        assertThat(verifier.verify(BODY, null)).isFalse();
        assertThat(verifier.verify(BODY, signature.substring("sha256=".length()))).isFalse();
        assertThat(verifier.verify(BODY, "sha256=xyz")).isFalse();
        assertThat(verifier.verify(BODY, "sha256=")).isFalse();
    }

    @Test
    void rejectsEverythingWithoutSecret() {
        assertThat(verifier("").verify(BODY, WebhookSignatureVerifier.sign("any-secret", BODY))).isFalse();
    }

    private static WebhookSignatureVerifier verifier(String secret) {
        EngineProperties properties = new EngineProperties();
        properties.setWebhookSecret(secret);
        return new WebhookSignatureVerifier(properties);
    }
}

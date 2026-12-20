// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import online.digitilius.llmconnection.LlmConnectionException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class LlmErrorClassifierTest {

    private final LlmErrorClassifier classifier = new LlmErrorClassifier();

    @Test
    void classifies429AsTransientWithRetryAfter() {
        RestClientResponseException http = response(429, "rate limited", headers("Retry-After", "45"));
        RuntimeException wrapped = new LlmConnectionException("chatFailed", "failed", http);
        LlmErrorClassifier.Outcome outcome = classifier.classify(wrapped, false);
        assertThat(outcome.kind()).isEqualTo(LlmErrorClassifier.OutcomeKind.TRANSIENT);
        assertThat(outcome.retryAfter().getSeconds()).isEqualTo(45);
    }

    @Test
    void classifies401ByokAsByokAuth() {
        RestClientResponseException http = response(401, "unauthorized", new HttpHeaders());
        LlmErrorClassifier.Outcome outcome = classifier.classify(http, true);
        assertThat(outcome.kind()).isEqualTo(LlmErrorClassifier.OutcomeKind.BYOK_AUTH);
    }

    @Test
    void classifies401PlatformAsPlatformFailed() {
        RestClientResponseException http = response(401, "unauthorized", new HttpHeaders());
        LlmErrorClassifier.Outcome outcome = classifier.classify(http, false);
        assertThat(outcome.kind()).isEqualTo(LlmErrorClassifier.OutcomeKind.PLATFORM_AUTH);
    }

    @Test
    void classifiesContextLength400() {
        RestClientResponseException http = response(400, "maximum context length exceeded", new HttpHeaders());
        LlmErrorClassifier.Outcome outcome = classifier.classify(http, false);
        assertThat(outcome.kind()).isEqualTo(LlmErrorClassifier.OutcomeKind.CONTEXT_TOO_LONG);
    }

    private static RestClientResponseException response(int status, String body, HttpHeaders headers) {
        return new RestClientResponseException(
                "error", status, HttpStatus.valueOf(status).getReasonPhrase(), headers, body.getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8);
    }

    private static HttpHeaders headers(String name, String value) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(name, value);
        return headers;
    }
}